package com.kzaller.parlor

import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import androidx.room.Room
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.HistoryImport
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Sender
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.notify.Alerts
import com.kzaller.parlor.notify.NotificationInbox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ParlorApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Prefs(this) }
    val store by lazy { MessageStore(Room.databaseBuilder(this, ParlorDatabase::class.java, "parlor.db").build()) }
    val contacts by lazy { Contacts(this) }
    val sms by lazy { SmsSync(this, store, contacts, prefs) }
    val notifications by lazy { NotificationInbox(this, store, sms, prefs, alerts) }
    val alerts by lazy { Alerts(this, store, prefs) }
    val history by lazy { HistoryImport(this, store, prefs) }
    val sender by lazy { Sender(this, store, notifications) }

    private var observing = false
    private var pendingSync: Job? = null

    override fun onCreate() {
        super.onCreate()
        // Makes its channels exist, so Android lets you switch them on.
        alerts
        startTexts()
    }

    /** Safe to call again once permission arrives. */
    fun startTexts() {
        if (!sms.permitted()) return
        if (!observing) {
            observing = true
            contentResolver.registerContentObserver(
                Uri.parse("content://mms-sms/"), true,
                object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) = syncSoon()
                },
            )
        }
        syncSoon(0)
    }

    /** The phone's store reports one text as several changes; wait for it to settle. */
    @Synchronized
    private fun syncSoon(wait: Long = 400) {
        pendingSync?.cancel()
        pendingSync = scope.launch {
            delay(wait)
            var tries = 0
            while (!sms.sync() && tries++ < 6) delay(5_000)
        }
    }

    suspend fun forgetEverything() {
        store.clear()
        notifications.clear()
        prefs.lastSmsId = -1
        prefs.lastMmsId = -1
        startTexts()
    }
}
