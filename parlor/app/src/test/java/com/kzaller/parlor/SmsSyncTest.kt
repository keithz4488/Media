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
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.sameLine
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
class FakeTexts : ContentProvider() {
    class Known(val id: Long, val name: String, val number: String)
    class Sms(val id: Long, val thread: Long, val address: String, val body: String, val at: Long, val type: Int = 1)

    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
        val c = MatrixCursor(columns)
        fun add(row: Map<String, Any?>) = c.addRow(columns!!.map { row[it] })
        if (uri.authority == "com.android.contacts") {
            if (uri.path!!.startsWith("/phone_lookup")) contacts.filter { sameLine(it.number, uri.lastPathSegment!!) }.forEach { add(mapOf("display_name" to it.name)) }
            else if (uri.path == "/data/phones") contacts.forEach { add(mapOf("contact_id" to it.id, "display_name" to it.name, "data1" to it.number)) }
            else if (uri.path!!.startsWith("/contacts/")) add(mapOf("_id" to uri.lastPathSegment!!.toLong()))
            return c
        }
        if (uri.authority == "sms" && where == "thread_id = ?") {
            texts.filter { it.thread == args!![0].toLong() }.sortedByDescending { it.id }
                .forEach { add(mapOf("_id" to it.id, "thread_id" to it.thread, "address" to it.address, "body" to it.body, "date" to it.at, "type" to it.type)) }
            return c
        }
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
        val contacts = mutableListOf<Known>()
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
        for (authority in listOf("sms", "mms", "mms-sms", "com.android.contacts")) Robolectric.buildContentProvider(FakeTexts::class.java).create(authority)
        FakeTexts.contacts.clear(); FakeTexts.texts.clear(); FakeTexts.people.clear(); FakeTexts.threads.clear()
        FakeTexts.people += mapOf(1L to "+15550100101", 2L to "+15550100102")
        FakeTexts.threads += mapOf(1L to "1", 2L to "1 2")
    }

    @After fun close() = db.close()

    private suspend fun words(id: String) = store.dao.watchMessages(id, 50).first().map { it.text }

    @Test fun `a message that was still on its way out is picked up later`() = runBlocking {
        FakeTexts.texts += FakeTexts.Sms(51, 1, "+15550100101", "reply", now)
        sync.sync()
        FakeTexts.texts += FakeTexts.Sms(50, 1, "+15550100101", "slow one", now - 1_000, type = 2)
        sync.sync(); sync.sync()
        assertEquals(listOf("reply", "slow one"), words("TEXTS:thread:1"))
    }

    @Test fun `a new text that got a deleted one's number still arrives`() = runBlocking {
        FakeTexts.texts += FakeTexts.Sms(7, 1, "+15550100101", "old", now - 5 * hour)
        sync.sync()
        FakeTexts.texts.clear(); FakeTexts.texts += FakeTexts.Sms(7, 1, "+15550100101", "new", now)
        sync.sync(); sync.sync()
        assertEquals(listOf("new", "old"), words("TEXTS:thread:1"))
        assertTrue(store.dao.watchMessages("TEXTS:thread:1", 9).first().all { it.providerKey != null })
    }

    @Test fun `groups know everyone in them, and one missing number is no excuse`() = runBlocking {
        FakeTexts.texts += FakeTexts.Sms(1, 2, "+15550100101", "hi all", now)
        sync.sync()
        assertTrue(store.dao.conversation("TEXTS:thread:2")!!.isGroup)
        assertEquals(listOf("+15550100101", "+15550100102"), sync.recipients(2))
        FakeTexts.people.remove(2)
        assertEquals(emptyList<String>(), sync.recipients(2))
        FakeTexts.threads[3] = "1 2"
        FakeTexts.texts += FakeTexts.Sms(2, 3, "+15550100101", "hello", now)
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

    private fun from(name: String, text: String, at: Long, link: String? = null): Notification {
        val me = Person.Builder().setName("Me").setKey("me").build()
        val style = NotificationCompat.MessagingStyle(me).addMessage(text, at, Person.Builder().setName(name).setUri(link).build())
        return NotificationCompat.Builder(context as Context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setStyle(style).build()
    }
    private suspend fun chats() = store.dao.inbox().first()
    private fun known(name: String, number: String, id: Long = FakeTexts.contacts.size + 1L) { FakeTexts.contacts += FakeTexts.Known(id, name, number) }

    @Test fun `a chat message the phone does not file still joins the person's thread, older texts and all`() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        known("Ana Di\u00e1z", "+15550100101")
        // Past the first import's reach, so Textris has never seen this thread.
        prefs.lastSmsId = 5_000
        FakeTexts.texts += listOf(FakeTexts.Sms(1, 1, "+15550100101", "long ago", now - 900 * hour), FakeTexts.Sms(2, 1, "+15550100101", "hello", now - 800 * hour, type = 2))
        inbox.receive("k", Source.TEXTS, from("Ana Diaz", "look at this", now), now)
        val one = chats().single()
        assertEquals(listOf("look at this", "hello", "long ago"), words(one.conversation.id))
        assertEquals(1, one.unread)
        assertEquals("+15550100101", one.conversation.address)
        inbox.receive("k", Source.TEXTS, from("Ana Diaz", "and this", now + 1), now)
        assertEquals(4, words(chats().single().conversation.id).size)
    }

    @Test fun `a chat already split off is folded back in`() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        FakeTexts.texts += FakeTexts.Sms(1, 1, "+15550100101", "before", now - 50 * hour)
        sync.sync()
        // Named only now, so the thread is still under its number.
        known("Ana", "+15550100101")
        store.dao.insert(Conversation("TEXTS:chat:Ana", Source.TEXTS, "Ana"))
        store.ingest(Message(conversationId = "TEXTS:chat:Ana", sender = "Ana", text = "link", at = now - hour, notifKey = "n"))
        store.addOutgoing("TEXTS:chat:Ana", "Lol", now)
        assertEquals(2, chats().size)
        sync.recheckNames(); sync.sync()
        val one = chats().single().conversation
        assertEquals(listOf("Lol", "link", "before"), words(one.id))
        assertEquals("Ana" to false, one.title to one.isGroup)
        assertEquals(1L, one.smsThreadId)
    }

    @Test fun `two people with one name are kept apart unless the notification says which`() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        known("Ana", "+15550100101"); known("Ana", "+15550100102")
        FakeTexts.threads[2] = "2"
        FakeTexts.texts += listOf(FakeTexts.Sms(1, 1, "+15550100101", "one", now - 9 * hour), FakeTexts.Sms(2, 2, "+15550100102", "two", now - 8 * hour))
        sync.sync()
        inbox.receive("k", Source.TEXTS, from("Ana", "which?", now), now)
        assertEquals(3, chats().size)
        inbox.receive("k2", Source.TEXTS, from("Ana", "me", now + 1, "tel:+15550100101"), now)
        assertTrue("me" in words(chats().single { it.conversation.smsThreadId == 1L }.conversation.id))
        assertEquals(listOf("two"), words(chats().single { it.conversation.smsThreadId == 2L }.conversation.id))
    }

    @Test fun `numbers that only end alike are different people`() {
        assertTrue(sameLine("+1 555-010-0101", "5550100101"))
        assertFalse(sameLine("+15550100101", "+12120100101"))
    }
}
