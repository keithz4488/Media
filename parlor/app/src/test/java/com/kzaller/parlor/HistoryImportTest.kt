package com.kzaller.parlor

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.HistoryImport
import com.kzaller.parlor.data.ImportState
import com.kzaller.parlor.data.Message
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HistoryImportTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(db)
    private val prefs = Prefs(context)
    private val alerts = Alerts(context, store, prefs)
    private val inbox = NotificationInbox(context, store, SmsSync(context, store, Contacts(context), prefs), prefs, alerts)
    private val history = HistoryImport(context, store, prefs)

    @After fun close() = db.close()

    private fun zip(vararg files: Pair<String, String>): () -> InputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((n, t) in files) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        return { out.toByteArray().inputStream() }
    }
    private fun raw(text: String): () -> InputStream = { text.byteInputStream() }
    private suspend fun rows() = store.dao.inbox().first()
    private suspend fun messages(id: String) = store.dao.watchMessages(id, 1000).first().reversed()

    private fun facebook(other: String, path: String, vararg m: Triple<String, String, Long>) = """{"participants":[{"name":"$other"},{"name":"Alex Doe"}],
        "messages":[${m.joinToString { (who, text, at) -> """{"sender_name":"$who","timestamp_ms":$at,"content":"$text","is_geoblocked_for_viewer":false}""" }}],
        "title":"$other","is_still_participant":true,"thread_path":"inbox/$path","magic_words":[]}"""
    private val messages = "your_facebook_activity/messages"

    @Test fun `brings in facebook's export, knows who you are, and does not double up`() = runBlocking {
        val file = zip(
            "$messages/inbox/sam_1/message_1.json" to facebook("Sam", "sam_1", Triple("Alex Doe", "me too", 2_000), Triple("Sam", "caf\\u00c3\\u00a9?", 1_000)),
            "$messages/inbox/kim_2/message_1.json" to facebook("Kim", "kim_2", Triple("Kim", "hey", 5_000)),
            "$messages/message_requests/spam_3/message_1.json" to facebook("Spam", "spam_3", Triple("Spam", "buy", 5_000)),
            "$messages/inbox/sam_1/photos/1.jpg" to "x",
        )
        assertEquals(ImportState.Done(2, 3, 0, false, false), history.run(listOf(file)))
        val sam = rows().single { it.conversation.title == "Sam" }
        assertEquals("Old messages should not look new", 0, sam.unread)
        assertEquals(listOf("café?" to false, "me too" to true), messages(sam.conversation.id).map { it.text to it.fromMe })
        assertEquals(0, (history.run(listOf(file)) as ImportState.Done).messages)
        assertEquals(2, rows().size)
    }

    @Test fun `encrypted chats join the older half of the same chat`() = runBlocking {
        val old = zip("$messages/inbox/sam_1/message_1.json" to facebook("Sam", "sam_1", Triple("Sam", "one", 1_000), Triple("Alex Doe", "both", 2_000)))
        val new = zip("Sam_77.json" to """{"participants":["Sam","Alex Doe"],"threadName":"Sam_77","messages":[
            {"isUnsent":false,"media":[],"reactions":[],"senderName":"Alex Doe","text":"both","timestamp":2000,"type":"text"},
            {"isUnsent":true,"media":[],"senderName":"Sam","text":"","timestamp":2500,"type":"text"},
            {"isUnsent":false,"media":[{"uri":"./media/a.jpeg"}],"senderName":"Sam","text":"","timestamp":3000,"type":"media"}]}""")
        history.run(listOf(old, new))
        assertEquals(listOf("one", "both", "[Attachment]"), messages(rows().single().conversation.id).map { it.text })
    }

    @Test fun `two people with the same name stay two people`() = runBlocking {
        history.run(listOf(zip(
            "$messages/inbox/sam_1/message_1.json" to facebook("Sam", "sam_1", Triple("Sam", "one", 1_000)),
            "$messages/inbox/sam_2/message_1.json" to facebook("Sam", "sam_2", Triple("Sam", "two", 1_000)),
        )))
        assertEquals(2, rows().size)
    }

    @Test fun `discord's package gives your side of direct chats only`() = runBlocking {
        val r = history.run(listOf(zip(
            "messages/index.json" to """{"111":"Direct Message with jules#0","222":"general in Guild","333":null}""",
            "messages/c111/channel.json" to """{"id":"111","type":"DM","recipients":["1","2"]}""",
            "messages/c111/messages.json" to """[{"ID":9001,"Timestamp":"2024-01-02 03:04:05","Contents":"hi","Attachments":""}]""",
            "messages/c222/channel.json" to """{"id":"222","type":"GUILD_TEXT","name":"general","guild":{"id":"5","name":"Guild"}}""",
            "messages/c222/messages.json" to """[{"ID":9002,"Timestamp":"2024-01-02 03:04:05","Contents":"nope","Attachments":""}]""",
            "account/user.json" to """{"id":"42","username":"alex"}""",
        )))
        assertEquals(ImportState.Done(1, 1, 0, true, false), r)
        val m = messages(rows().single().conversation.id).single()
        assertTrue(m.fromMe)
        assertEquals(java.time.Instant.parse("2024-01-02T03:04:05Z").toEpochMilli(), m.at)
    }

    private val channel = "123456789012345678"
    private val exported = """{"guild":{"id":"0","name":"Direct Messages","iconUrl":"x"},"channel":{"id":"$channel","type":"DirectTextChat","categoryId":null,"name":"Jules","topic":null},
        "dateRange":{"after":null,"before":null},"messages":[
        {"id":"1","type":"Default","timestamp":"2024-01-02T03:04:05.123+00:00","content":"yo","author":{"id":"7","name":"jules_x","nickname":"Jules"},"attachments":[]},
        {"id":"2","type":"Call","timestamp":"2024-01-02T03:05:05+00:00","content":"Started a call","author":{"id":"7","name":"jules_x","nickname":"Jules"},"attachments":[]},
        {"id":"3","type":"Reply","timestamp":"2024-01-02T03:06:05+00:00","content":"","author":{"id":"42","name":"alex","nickname":"Alex"},"attachments":[{"id":"1"}]}],"messageCount":3}"""

    @Test fun `a saved discord chat comes in both sided, and live messages carry it on`() = runBlocking {
        history.run(listOf(raw(exported)))
        assertEquals(listOf("yo" to false, "[Attachment]" to true), messages(rows().single().conversation.id).map { it.text to it.fromMe })

        val jules = Person.Builder().setName("Jules").setKey("j").build()
        val n = NotificationCompat.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setShortcutId("dm-9")
            .setStyle(NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build()).addMessage("back again", System.currentTimeMillis(), jules)).build()
        inbox.receive("k", Source.DISCORD, n, 1)
        val row = rows().single()
        assertEquals("DISCORD:chat:dm-9", row.conversation.id)
        assertEquals(1, row.unread)
        assertEquals(3, messages(row.conversation.id).size)
    }

    @Test fun `what was waiting to be read stays unread, and nothing else becomes so`() = runBlocking {
        val now = System.currentTimeMillis()
        store.dao.insert(Conversation("MESSENGER:chat:t1", Source.MESSENGER, "Sam"))
        store.ingest(Message(conversationId = "MESSENGER:chat:t1", sender = "Sam", text = "new", at = now, notifKey = "n"))
        history.run(listOf(zip("$messages/inbox/sam_1/message_1.json" to facebook("Sam", "sam_1", Triple("Sam", "old", 1_000), Triple("Sam", "new", now)))))
        val row = rows().single()
        assertEquals(1, row.unread)
        assertEquals(listOf("old", "new"), messages(row.conversation.id).map { it.text })
    }

    @Test fun `says so when the file is no use, and survives one broken chat`() = runBlocking {
        assertTrue(history.run(listOf(raw("<html></html>"))) is ImportState.Failed)
        assertTrue(history.run(listOf(zip("$messages/inbox/a_1/message_1.html" to "<html>"))) is ImportState.Failed)
        val r = history.run(listOf(zip(
            "$messages/inbox/bad_1/message_1.json" to """{"participants":[{"name":"Ba""",
            "$messages/inbox/sam_1/message_1.json" to facebook("Sam", "sam_1", Triple("Sam", "one", 1_000)),
        ))) as ImportState.Done
        assertEquals(1, r.messages)
        assertEquals(1, r.skipped)
    }

    /** As https://developer.android.com/training/cars/communication/notification-messaging lists it. */
    @Test @Config(sdk = [34]) fun `alerts are what Android Auto asks for`() = runBlocking {
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val now = System.currentTimeMillis()
        fun post(text: String, at: Long) = NotificationCompat.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle("Sam").setContentText(text).setWhen(at).build()
        inbox.receive("k", Source.MESSENGER, post("read already", now - 60_000), now)
        store.dao.markRead("MESSENGER:chat:Sam", now - 50_000)
        inbox.receive("k", Source.MESSENGER, post("on my way", now), now)
        fun check(n: android.app.Notification) {
            val compat = (0 until NotificationCompat.getActionCount(n)).map { NotificationCompat.getAction(n, it)!! } + NotificationCompat.getInvisibleActions(n)
            val reply = compat.single { it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY }
            val read = compat.single { it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ }
            assertEquals(1, reply.remoteInputs!!.size)
            assertEquals(null, read.remoteInputs)
            for (a in listOf(reply, read)) {
                assertEquals(false, a.showsUserInterface)
                assertEquals(true, a.actionIntent!!.isService)
            }
            assertEquals(false, reply.actionIntent!!.isImmutable)
        }
        val n = manager.activeNotifications.single().notification
        check(n)
        // Only what is new is read out.
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!
        assertEquals(listOf("on my way"), style.messages.map { it.text.toString() })
        assertEquals("Sam", style.messages.single().person!!.name)
        manager.cancelAll()
        assertEquals(true, alerts.test())
        check(manager.activeNotifications.single().notification)
        val info = context.packageManager.getApplicationInfo(context.packageName, android.content.pm.PackageManager.GET_META_DATA)
        assertEquals(R.xml.automotive_app_desc, info.metaData.getInt("com.google.android.gms.car.application"))
    }

    @Test @Config(sdk = [34]) fun `announces a new message once, and never the chat you are looking at`() = runBlocking {
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        fun post(text: String, at: Long) = NotificationCompat.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Sam").setContentText(text).setWhen(at).build()
        val now = System.currentTimeMillis()
        inbox.receive("k", Source.DISCORD, post("old news", now - 3_600_000), now)
        assertEquals(0, manager.activeNotifications.size)
        inbox.receive("k", Source.DISCORD, post("hi", now), now)
        val shown = manager.activeNotifications.single()
        assertEquals("DISCORD", shown.notification.channelId)
        assertNotNull(shown.notification.contentIntent)
        inbox.readElsewhere("k")
        assertEquals(0, manager.activeNotifications.size)
        // The same notification again is not news.
        inbox.receive("k", Source.DISCORD, post("hi", now), now)
        alerts.watching = "DISCORD:chat:Sam"
        inbox.receive("k", Source.DISCORD, post("you there?", now + 1), now)
        alerts.watching = null
        prefs.setAlerts(false)
        inbox.receive("k", Source.DISCORD, post("hello?", now + 2), now)
        assertNull(manager.activeNotifications.firstOrNull())
    }
}
