package com.kzaller.parlor.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.notify.Alerts
import com.kzaller.parlor.notify.NotificationInbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Messages written now to go out later. Whoever wants to send one, be it an alarm, a restart or your finger, has to
 * [claim][ParlorDao.claim] it in the database first, and only one claim can succeed, so none goes out twice. One that
 * was claimed but never finished may have gone, so it is left for you to decide.
 */
class Scheduler(
    private val context: Context, private val store: MessageStore, private val inbox: NotificationInbox, private val sender: Sender, private val alerts: Alerts,
    /** How long a chat's notification gets to turn up after Android has started Textris for an alarm. */
    private val patience: Long = 8_000,
) {
    private val dao = store.dao
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val starting = Mutex()
    private var started = false

    suspend fun add(conversationId: String, text: String, at: Long) {
        dao.insert(Scheduled(conversationId = conversationId, text = text.trim(), at = at))
        arm()
    }

    /** False if it has just gone. */
    suspend fun change(id: Long, text: String, at: Long): Boolean = (dao.reschedule(id, text.trim(), at) == 1).also { arm() }

    suspend fun cancel(id: Long) {
        dao.unschedule(id)
        arm()
    }

    /** Sends whatever is due, and sets the alarm for the next one. */
    suspend fun sendDue(now: Long = System.currentTimeMillis()) {
        recover()
        val due = dao.scheduled(Stage.WAITING, now)
        for (s in due) {
            if (now - s.at > TOO_LATE) {
                // The phone was off, most likely. "Good morning" at five in the afternoon helps nobody.
                if (claim(s, Stage.MISSED)) alerts.scheduledNotSent(s.conversationId, s.text, "The phone could not send it in time. Open the chat to send it now.")
            } else deliver(s)
        }
        arm()
    }

    /** False when only the other app can send this, and it was left as it is. */
    suspend fun sendNow(id: Long): Boolean {
        recover()
        val s = dao.scheduled(id) ?: return true
        val c = dao.conversation(s.conversationId) ?: return true
        if (sender.route(c) == Route.HAND_OVER) return false
        send(s)
        arm()
        return true
    }

    private suspend fun deliver(s: Scheduled) {
        val c = dao.conversation(s.conversationId) ?: return dao.deleteScheduled(s.id)
        if (sender.route(c) == Route.HAND_OVER) withTimeoutOrNull(patience) { inbox.handles.first { it[c.id]?.action != null } }
        if (sender.route(c) != Route.HAND_OVER) send(s)
        else if (claim(s, Stage.MISSED)) alerts.scheduledNotSent(
            c.id, s.text, if (c.source == Source.TEXTS) "This chat can only be answered from your texting app right now. Open it to finish." else "${c.source.label} chats can only be answered while their last notification is around. Open it to finish.",
        )
    }

    /** One that somebody else is already sending cannot be claimed for sending again. */
    private suspend fun claim(s: Scheduled, to: Stage) = s.stage != to && dao.claim(s.id, s.text, s.at, s.stage, to) == 1

    private suspend fun send(s: Scheduled) {
        if (!claim(s, Stage.SENDING)) return
        // Its chat may have been joined with another one since.
        val chat = dao.scheduled(s.id)?.conversationId ?: return
        val sent = sender.send(chat, s.text)
        // From here on it is an ordinary message, with its own "Not sent" if need be.
        dao.deleteScheduled(s.id)
        if (!sent) alerts.scheduledNotSent(chat, s.text, "Open the chat to try again.")
    }

    /** Anything still being sent when Textris starts was cut off. */
    private suspend fun recover() = starting.withLock {
        if (started) return@withLock
        for (s in dao.scheduled(Stage.SENDING, Long.MAX_VALUE)) {
            claim(s, Stage.UNSURE)
            alerts.scheduledNotSent(s.conversationId, s.text, "Textris was stopped while sending it, so it may or may not have gone. Open the chat to check.")
        }
        started = true
    }

    /**
     * Two inexact alarms, which need no special permission: one within ten minutes while the phone is in use, and one
     * that may take up to an hour but also comes while the phone lies asleep. Whichever is second finds nothing to do.
     */
    private suspend fun arm() {
        val next = dao.nextScheduled()
        val soon = alarm("soon")
        val asleep = alarm("asleep")
        if (next == null) {
            alarms.cancel(soon); alarms.cancel(asleep)
        } else {
            alarms.setWindow(AlarmManager.RTC_WAKEUP, next, 10 * 60_000L, soon)
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, asleep)
        }
    }

    private fun alarm(which: String) = PendingIntent.getBroadcast(
        context, 0, Intent(context, ScheduleReceiver::class.java).setData(Uri.parse("parlor://scheduled/$which")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        /** Longer than Android ever holds an alarm back by itself. */
        const val TOO_LATE = 2 * 60 * 60_000L
    }
}

/** An alarm went off, or the phone or Textris restarted, which clears alarms. */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as ParlorApplication
        val pending = goAsync()
        app.scope.launch {
            try {
                app.scheduler.sendDue()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("Parlor", "Scheduled messages not looked at", e)
            } finally {
                pending.finish()
            }
        }
    }
}
