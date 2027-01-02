package com.kzaller.parlor

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.notify.Alerts
import com.kzaller.parlor.notify.NotificationInbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Just enough of the phone's own message store. */
class FakePhone : ContentProvider() {
    class Sms(val id: Long, val thread: Long, val address: String, val body: String, val at: Long, val type: Int = 1)

    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
        val c = MatrixCursor(columns)
        when {
            uri.authority == "sms" -> texts.filter { it.id > args!![0].toLong() }.sortedByDescending { it.id }
                .forEach { c.addRow(arrayOf<Any?>(it.id, it.thread, it.address, it.body, it.at, it.type)) }
            uri.path == "/canonical-addresses" -> people.forEach { (id, address) -> c.addRow(arrayOf<Any?>(id, address)) }
            uri.path == "/conversations" -> threads.forEach { (id, who) -> c.addRow(arrayOf<Any?>(id, who)) }
        }
        return c
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

    companion object {
        val texts = mutableListOf<Sms>()
        val people = mutableMapOf<Long, String>()
        val threads = mutableMapOf<Long, String>()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SmsSyncTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(db)
    private val prefs = Prefs(context)
    private val sync = SmsSync(context, store, Contacts(context), prefs)
    private val inbox = NotificationInbox(context, store, sync, prefs, Alerts(context, store, prefs))
    private val now = System.currentTimeMillis()
    private val hour = 60 * 60_000L

    @Before fun phone() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_SMS)
        for (authority in listOf("sms", "mms", "mms-sms")) Robolectric.buildContentProvider(FakePhone::class.java).create(authority)
        FakePhone.texts.clear(); FakePhone.people.clear(); FakePhone.threads.clear()
        FakePhone.people += mapOf(1L to "+15550100101", 2L to "+15550100102")
        FakePhone.threads += mapOf(1L to "1", 2L to "1 2")
    }

    @After fun close() = db.close()

    private suspend fun words(id: String) = store.dao.watchMessages(id, 50).first().map { it.text }

    @Test fun `a message that was still on its way out is picked up later`() = runBlocking {
        FakePhone.texts += FakePhone.Sms(51, 1, "+15550100101", "reply", now)
        sync.sync()
        FakePhone.texts += FakePhone.Sms(50, 1, "+15550100101", "slow one", now - 1_000, type = 2)
        sync.sync(); sync.sync()
        assertEquals(listOf("reply", "slow one"), words("TEXTS:thread:1"))
    }

    @Test fun `a new text that got a deleted one's number still arrives`() = runBlocking {
        FakePhone.texts += FakePhone.Sms(7, 1, "+15550100101", "old", now - 5 * hour)
        sync.sync()
        FakePhone.texts.clear(); FakePhone.texts += FakePhone.Sms(7, 1, "+15550100101", "new", now)
        sync.sync(); sync.sync()
        assertEquals(listOf("new", "old"), words("TEXTS:thread:1"))
        assertTrue(store.dao.watchMessages("TEXTS:thread:1", 9).first().all { it.providerKey != null })
    }

    @Test fun `groups know everyone in them, and one missing number is no excuse`() = runBlocking {
        FakePhone.texts += FakePhone.Sms(1, 2, "+15550100101", "hi all", now)
        sync.sync()
        assertTrue(store.dao.conversation("TEXTS:thread:2")!!.isGroup)
        assertEquals(listOf("+15550100101", "+15550100102"), sync.recipients(2))
        FakePhone.people.remove(2)
        assertEquals(emptyList<String>(), sync.recipients(2))
        FakePhone.threads[3] = "1 2"
        FakePhone.texts += FakePhone.Sms(2, 3, "+15550100101", "hello", now)
        sync.sync()
        assertTrue(store.dao.conversation("TEXTS:thread:3")!!.let { it.isGroup && it.address == null })
    }

    @Test fun `a group never shares a chat with a person of the same name`() = runBlocking {
        // The first pass looks names up, which would undo the one below.
        sync.sync()
        store.dao.insert(Conversation("TEXTS:thread:9", Source.TEXTS, "Alex", address = "+15550100109", smsThreadId = 9))
        val reply = PendingIntent.getBroadcast(context, 0, Intent("r").setPackage(context.packageName), PendingIntent.FLAG_MUTABLE)
        fun note(group: Boolean, text: String): Notification {
            val me = Person.Builder().setName("Me").setKey("me").build()
            val style = NotificationCompat.MessagingStyle(me).addMessage(text, now, Person.Builder().setName("Alex").build())
            if (group) style.setConversationTitle("Alex").setGroupConversation(true)
            return NotificationCompat.Builder(context as Context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setStyle(style)
                .addAction(NotificationCompat.Action.Builder(0, "Reply", reply).addRemoteInput(RemoteInput.Builder("t").build()).build()).build()
        }
        inbox.receive("group", Source.TEXTS, note(true, "to everyone"), now)
        inbox.receive("person", Source.TEXTS, note(false, "just you"), now)
        assertEquals(listOf("just you"), words("TEXTS:thread:9"))
        assertEquals("person", inbox.handles.value.getValue("TEXTS:thread:9").notificationKey)
        val group = store.dao.inbox().first().map { it.conversation }.single { it.isGroup }
        assertFalse(group.id == "TEXTS:thread:9")
        assertEquals("group", inbox.handles.value.getValue(group.id).notificationKey)
    }
}
