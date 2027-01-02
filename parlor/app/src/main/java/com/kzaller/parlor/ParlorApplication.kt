package com.kzaller.parlor

import com.kzaller.parlor.notify.ParlorListenerService
import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import coil.decode.VideoFrameDecoder
import com.kzaller.parlor.data.Attachments
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.DiscordServer
import com.kzaller.parlor.data.HistoryImport
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Scheduler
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

class ParlorApplication : Application(), ImageLoaderFactory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Prefs(this) }
    val store by lazy { MessageStore(Room.databaseBuilder(this, ParlorDatabase::class.java, "parlor.db").addMigrations(ParlorDatabase.TO_2, ParlorDatabase.TO_3, ParlorDatabase.TO_4, ParlorDatabase.TO_5).build()) }
    val contacts by lazy { Contacts(this) }
    val sms by lazy { SmsSync(this, store, contacts, prefs) }
    val notifications: NotificationInbox by lazy { NotificationInbox(this, store, sms, prefs, alerts, discord) { sender.smsAllowed() } }
    val discord by lazy { DiscordServer(this, store, prefs, scope) }
    val alerts by lazy { Alerts(this, store, prefs) }
    val history by lazy { HistoryImport(this, store, prefs) }
    val sender by lazy { Sender(this, store, notifications, files, sms::recipients) }
    val scheduler by lazy { Scheduler(this, store, notifications, sender, alerts) }
    val files by lazy { Attachments(this) { address, to -> discord.api.download(address, to) } }

    /** So GIFs move, and videos show a frame of themselves. */
    override fun newImageLoader() = ImageLoader.Builder(this).components { add(ImageDecoderDecoder.Factory()); add(VideoFrameDecoder.Factory()) }
        // Discord's pictures, and nothing else, come from the internet.
        .callFactory { discord.api.http }.respectCacheHeaders(false).build()

    private var observing = false
    private var pendingSync: Job? = null

    override fun onCreate() {
        super.onCreate()
        // Makes its channels exist, so Android lets you switch them on.
        alerts
        startTexts()
        scope.launch(Dispatchers.IO) { files.tidy(); store.wipe() }
        scope.launch { scheduler.sendDue() }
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
            store.settle()
            while (!sms.sync() && tries++ < 6) delay(5_000)
        }
    }

    suspend fun markRead(id: String) {
        alerts.cancel(id)
        store.dao.markRead(id, System.currentTimeMillis())
        if (prefs.clearOriginals.value) notifications.handles.value[id]?.let { ParlorListenerService.dismiss(it.notificationKey) }
    }

    suspend fun forgetEverything() {
        store.clear()
        notifications.clear()
        files.clear()
        prefs.forgetThreads()
        prefs.lastSmsId = -1
        prefs.lastMmsId = -1
        startTexts()
        discord.again()
    }
}
