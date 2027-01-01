package com.kzaller.parlor.notify

import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.data.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class ParlorListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One at a time, in order: a chat's messages must not race each other. */
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val inbox get() = (application as ParlorApplication).notifications

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            for (job in work) {
                try {
                    job()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // One odd notification must not stop the rest.
                    Log.w("Parlor", "Skipped a notification", e)
                }
            }
        }
    }

    override fun onListenerConnected() {
        live = this
        runCatching { activeNotifications }.getOrNull()?.sortedBy { it.postTime }?.forEach(::take)
    }

    override fun onListenerDisconnected() {
        if (live === this) live = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = take(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification, ranking: RankingMap?, reason: Int) {
        if (reason == REASON_APP_CANCEL || reason == REASON_CLICK) {
            val key = sbn.key
            work.trySend { inbox.readElsewhere(key) }
        }
    }

    private fun take(sbn: StatusBarNotification) {
        val source = Source.ofPackage(sbn.packageName, Telephony.Sms.getDefaultSmsPackage(this)) ?: return
        work.trySend { inbox.receive(sbn.key, source, sbn.notification, sbn.postTime) }
    }

    override fun onDestroy() {
        if (live === this) live = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile private var live: ParlorListenerService? = null

        fun dismiss(key: String) {
            runCatching { live?.cancelNotification(key) }
        }

        /** Re-reads what is showing, for when a source has just been switched on. */
        fun rescan() {
            live?.onListenerConnected()
        }
    }
}
