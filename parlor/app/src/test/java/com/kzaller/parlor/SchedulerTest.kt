package com.kzaller.parlor

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Attachments
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Scheduled
import com.kzaller.parlor.data.Scheduler
import com.kzaller.parlor.data.Sender
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.Stage
import com.kzaller.parlor.notify.Alerts
import com.kzaller.parlor.notify.NotificationInbox
import com.kzaller.parlor.ui.quickTimes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SchedulerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(db)
    private val dao = store.dao
    private val prefs = Prefs(context)
    private val alerts = Alerts(context, store, prefs)
    private val inbox = NotificationInbox(context, store, SmsSync(context, store, Contacts(context), prefs), prefs, alerts)
    private val sender = Sender(context, store, inbox, Attachments(context))
    private fun scheduler(patience: Long = 50) = Scheduler(context, store, inbox, sender, alerts, patience)
    private val now = System.currentTimeMillis()
    private val chat = "MESSENGER:chat:t42"

    @After fun close() = db.close()

    private suspend fun theyWrite() = inbox.receive(
        "0|com.facebook.orca|1|x|1", Source.MESSENGER, Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle("Sam").setContentText("hey").setShortcutId("t42")
            .addAction(Notification.Action.Builder(null, "Reply", PendingIntent.getBroadcast(context, 0, Intent("reply").setPackage(context.packageName), PendingIntent.FLAG_MUTABLE))
                .addRemoteInput(RemoteInput.Builder("text").build()).build()).build(), now,
    )
    private fun replies(): List<String> {
        shadowOf(Looper.getMainLooper()).idle()
        return shadowOf(context as Application).broadcastIntents.filter { it.action == "reply" }.map { RemoteInput.getResultsFromIntent(it).getCharSequence("text").toString() }
    }
    private fun told() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE).orEmpty() }.filter { "was not sent" in it }
    private fun alarms() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtMs }
    private suspend fun waiting() = dao.watchScheduled(chat).first()

    @Test fun `goes out once however many ask for it`() = runBlocking {
        theyWrite()
        val s = scheduler()
        s.add(chat, "good morning", now - 1_000)
        List(12) { async(Dispatchers.Default) { if (it % 3 == 0) s.sendNow(1) else s.sendDue(now) } }.awaitAll()
        // And a restarted Textris finds nothing left.
        scheduler().sendDue(now)
        assertEquals(listOf("good morning"), replies())
        val mine = dao.watchMessages(chat, 9).first().filter { it.fromMe }
        assertEquals(listOf("good morning" to Delivery.SENT), mine.map { it.text to it.delivery })
        assertTrue(waiting().isEmpty()); assertTrue(told().isEmpty()); assertTrue(alarms().isEmpty())
    }

    @Test fun `waits for its time, and follows a change of it`() = runBlocking {
        theyWrite()
        val s = scheduler()
        s.add(chat, "later", now + 50_000); s.add(chat, "much later", now + 90_000)
        s.sendDue(now)
        assertTrue(replies().isEmpty())
        // One for a phone in use, one for a phone asleep, both for the nearest message.
        assertEquals(listOf(now + 50_000, now + 50_000), alarms())
        assertTrue(s.change(1, "later still", now + 99_000))
        assertEquals(setOf(now + 90_000), alarms().toSet())
        s.sendDue(now + 90_000)
        assertEquals(listOf("much later"), replies())
        s.cancel(1)
        assertTrue(waiting().isEmpty()); assertTrue(alarms().isEmpty())
        s.sendDue(now + 200_000)
        assertEquals(1, replies().size)
    }

    @Test fun `says so when the chat can no longer be answered, and sends it once asked again`() = runBlocking {
        dao.insert(Conversation(chat, Source.MESSENGER, "Sam", lastAt = 1))
        prefs.setAlerts(false)
        val s = scheduler()
        s.add(chat, "happy birthday", now - 1_000)
        s.sendDue(now); s.sendDue(now)
        assertEquals(Stage.MISSED, waiting().single().stage)
        assertEquals(listOf("Scheduled message to Sam was not sent"), told())
        assertTrue(dao.watchMessages(chat, 9).first().isEmpty())
        assertFalse(s.sendNow(1))
        assertEquals(1, waiting().size)
        theyWrite()
        // Being answerable again is not a reason to send by itself.
        s.sendDue(now)
        assertTrue(replies().isEmpty())
        assertTrue(s.sendNow(1))
        assertEquals(listOf("happy birthday"), replies())
    }

    @Test fun `gives the notification time to arrive when Android has only just started Textris`() = runBlocking {
        dao.insert(Conversation(chat, Source.MESSENGER, "Sam", lastAt = 1))
        val s = scheduler(patience = 5_000)
        s.add(chat, "on my way", now - 1_000)
        launch(Dispatchers.Default) { delay(200); theyWrite() }
        s.sendDue(now)
        assertEquals(listOf("on my way"), replies())
    }

    @Test fun `one cut off halfway is never sent again by itself`() = runBlocking {
        theyWrite()
        dao.insert(Scheduled(1, chat, "did this go?", now - 1_000, Stage.SENDING))
        scheduler().sendDue(now)
        assertTrue(replies().isEmpty())
        assertEquals(Stage.UNSURE, waiting().single().stage)
        assertEquals(1, told().size)
    }

    @Test fun `hours late is too late`() = runBlocking {
        theyWrite()
        val s = scheduler()
        s.add(chat, "good morning", now - Scheduler.TOO_LATE - 1)
        s.sendDue(now)
        assertTrue(replies().isEmpty())
        assertEquals(Stage.MISSED, waiting().single().stage)
        assertEquals(1, told().size)
    }

    @Test fun `a text the phone refuses becomes an ordinary message to try again`() = runBlocking {
        // This make-believe phone has no texting, so every text fails.
        shadowOf(context as Application).grantPermissions(Manifest.permission.SEND_SMS)
        dao.insert(Conversation("TEXTS:thread:1", Source.TEXTS, "Ana", address = "+15550100", smsThreadId = 1, lastAt = 1))
        val s = scheduler()
        s.add("TEXTS:thread:1", "see you at 6", now - 1)
        s.sendDue(now); s.sendDue(now)
        assertEquals(listOf("see you at 6" to Delivery.FAILED), dao.watchMessages("TEXTS:thread:1", 9).first().map { it.text to it.delivery })
        assertTrue(dao.watchScheduled("TEXTS:thread:1").first().isEmpty())
        assertEquals(1, told().size)
    }

    @Test fun `follows its chat, and goes when the chat is deleted`() = runBlocking {
        dao.insert(Conversation("MESSENGER:import:1", Source.MESSENGER, "Sam", lastAt = 1))
        scheduler().add("MESSENGER:import:1", "hi", now + 9_000)
        store.adopt(dao.conversation("MESSENGER:import:1")!!, chat)
        assertEquals(1, waiting().size)
        store.deleteChat(chat)
        assertNull(dao.nextScheduled())
    }

    @Test fun `offers sensible times`() {
        fun at(hour: Int) = quickTimes(ZonedDateTime.of(2030, 12, 31, hour, 20, 30, 0, ZoneId.of("America/New_York")))
        assertEquals(listOf("In an hour", "This evening", "Tomorrow morning", "Tomorrow evening"), at(8).map { it.first })
        assertFalse(at(17).any { it.first == "This evening" })
        assertEquals("2031-01-01T09:00", at(23).first { it.first == "Tomorrow morning" }.second.toLocalDateTime().toString())
        for (h in 0..23) assertEquals(at(h).map { it.second }, at(h).map { it.second }.sorted())
    }
}
