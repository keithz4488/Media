package com.kzaller.parlor

import android.app.Application
import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.RcsGroups
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.isRcsGroup
import com.kzaller.parlor.data.routeFor
import com.kzaller.parlor.notify.Alerts
import com.kzaller.parlor.notify.NotificationInbox
import com.kzaller.parlor.notify.ReplyHandle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RcsGroupsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(db)
    private val prefs = Prefs(context)
    private val inbox = NotificationInbox(context, store, SmsSync(context, store, Contacts(context), prefs), prefs, Alerts(context, store, prefs))
    private val groups = RcsGroups(store)
    private val code = "d4vtcnjvguydcmbqge2aabcdefgh"
    private val other = "d4vtcnjvguydcmbqge2aqrstuvwx"

    @After fun close() = db.close()

    private suspend fun chat(id: String, title: String, address: String?, thread: Long?, group: Boolean) =
        store.dao.insert(Conversation(id, Source.TEXTS, title, group, address, thread))
    private suspend fun say(chat: String, text: String, at: Long, provider: String? = null, notif: String? = null, sender: String? = null) =
        store.ingest(Message(conversationId = chat, text = text, at = at, sender = sender, providerKey = provider, notifKey = notif))
    private suspend fun rows() = store.dao.inbox().first()
    private suspend fun messages(id: String) = store.dao.watchMessages(id, 100).first()

    @Test fun `tells a group code from real senders`() {
        assertTrue(isRcsGroup(code))
        assertTrue(isRcsGroup("$code@rcs.google.com"))
        for (real in listOf("+15550100123", "76079", "AMAZON", "MYBANKALERT", "ana.maria.long.address@example.com", null)) assertFalse("$real", isRcsGroup(real))
    }

    @Test fun `joins the coded copy with the named one already on the phone`() = runBlocking {
        // As earlier versions saved them.
        chat("t1", code, code, 1, false); chat("n1", "Em, Mom Z", null, null, true)
        say("t1", "older", 1_000, provider = "sms:1", sender = code)
        say("t1", "On our way with food", 1_000_000, provider = "sms:2", sender = code)
        say("n1", "On our way with food", 1_000_400, notif = "k", sender = "Mom")
        store.dao.setPinned("t1", true)
        groups.tidy()
        val only = rows().single().conversation
        assertEquals("n1", only.id)
        assertEquals("Em, Mom Z", only.title)
        assertEquals(1L, only.smsThreadId)
        assertTrue(only.isGroup && only.pinned)
        assertEquals(listOf("On our way with food" to "Mom", "older" to null), messages("n1").map { it.text to it.sender })
        groups.tidy()
        assertEquals(2, messages("n1").size)
    }

    @Test fun `a greeting sent to several groups never names the wrong one`() = runBlocking {
        chat("t1", code, code, 1, false); chat("t2", other, other, 2, false); chat("n1", "Family", null, null, true)
        say("t1", "Happy New Year!", 1_000_000, provider = "sms:1")
        say("t2", "Happy New Year!", 1_004_000, provider = "sms:2")
        say("n1", "Happy New Year!", 1_000_100, notif = "k", sender = "Em")
        groups.tidy()
        assertEquals(setOf("Group chat", "Family"), rows().map { it.conversation.title }.toSet())
        assertEquals(3, rows().size)
        // The next message settles it.
        say("t2", "who has the cooler", 2_000_000, provider = "sms:3"); say("n1", "who has the cooler", 2_000_000, notif = "k2", sender = "Em")
        groups.tidy()
        assertEquals(2, rows().size)
        assertEquals(2L, store.dao.conversation("n1")!!.smsThreadId)
    }

    @Test fun `an older picture-message thread with the same people stays separate`() = runBlocking {
        chat("t1", code, code, 1, false); chat("t2", "Em, Mom Z", null, 2, true)
        say("t2", "last year", 500, provider = "mms:1"); say("t2", "Dinner?", 1_000_000, notif = "k", sender = "Mom")
        say("t1", "Dinner?", 1_000_000, provider = "sms:1")
        groups.tidy()
        assertEquals("Em, Mom Z", store.dao.conversation("t1")!!.title)
        assertEquals("last year", store.dao.conversation("t2")!!.lastText)
        assertEquals("Mom", messages("t1").single().sender)
    }

    @Test fun `groups nobody has written in yet are named by who wrote before`() = runBlocking {
        chat("t1", code, code, 1, false); chat("t2", other, other, 2, false)
        say("t1", "hi", 1_000, provider = "mms:1", sender = "Em"); say("t2", "hi", 90_000_000, provider = "sms:1", sender = other)
        groups.tidy()
        assertEquals("Group with Em", store.dao.conversation("t1")!!.title)
        assertEquals("Group chat", store.dao.conversation("t2")!!.title)
        assertNull(messages("t2").single().sender)
    }

    @Test fun `a new notification lands in its coded thread and names it`() = runBlocking {
        chat("t1", "Group chat", code, 1, true)
        val now = System.currentTimeMillis()
        say("t1", "Here!", now, provider = "sms:1")
        val me = Person.Builder().setName("Me").setKey("me").build()
        fun note(title: String, text: String, at: Long) = NotificationCompat.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setStyle(
            NotificationCompat.MessagingStyle(me).setConversationTitle(title).setGroupConversation(true).addMessage(text, at, Person.Builder().setName("Em").build()),
        ).build()
        inbox.receive("k", Source.TEXTS, note("Lake trip", "Here!", now + 200), now)
        inbox.receive("k", Source.TEXTS, note("Lake trip", "Here!", now + 200), now)
        assertEquals("Lake trip", rows().single().conversation.title)
        assertEquals("Em", messages("t1").single().sender)
    }

    @Test fun `never texts a group code`() {
        val c = Conversation("a", Source.TEXTS, "x", isGroup = false, address = code)
        assertEquals(Route.HAND_OVER, routeFor(c, null, smsAllowed = true, newestIsRcs = false))
        val pi = PendingIntent.getBroadcast(context, 0, Intent("r").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
        assertEquals(Route.APP_REPLY, routeFor(c, ReplyHandle("k", pi, emptyArray(), null), smsAllowed = true, newestIsRcs = false))
    }
}
