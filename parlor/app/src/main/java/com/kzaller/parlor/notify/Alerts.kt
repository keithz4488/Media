package com.kzaller.parlor.notify

import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.muted
import com.kzaller.parlor.data.name
import com.kzaller.parlor.data.label
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.drawable.IconCompat
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.kzaller.parlor.MainActivity
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.R
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Source
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Textris's own notifications: one per chat, which you can open or answer. */
class Alerts(private val context: Context, private val store: MessageStore, private val prefs: Prefs) {
    private val manager = NotificationManagerCompat.from(context)

    /** The chat on screen right now, which needs no announcing. */
    @Volatile var watching: String? = null

    init {
        // One channel per app, so Android's settings can give each its own sound.
        for (s in Source.entries) manager.createNotificationChannel(
            NotificationChannel(s.name, s.label, NotificationManager.IMPORTANCE_HIGH),
        )
    }

    private fun allowed() = prefs.alerts.value && manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /**
     * Returns true if it is now showing. Made to what Android Auto asks of a message, so that it is read out in the car:
     * only what is new, both actions always there, and neither opening anything.
     */
    suspend fun show(chatId: String, canReply: Boolean): Boolean {
        if (!allowed() || watching == chatId) return false
        val c = store.dao.conversation(chatId)?.takeIf { !it.muted() } ?: return false
        val recent = store.dao.watchMessages(chatId, 10).first().reversed()
        val new = recent.filter { !it.fromMe && it.at > c.readAt }.ifEmpty { recent.takeLast(1) }
        val face = c.avatar?.let { picture(it) }
        val style = NotificationCompat.MessagingStyle(me)
        if (c.isGroup) style.conversationTitle = c.name
        style.setGroupConversation(c.isGroup)
        for (m in recent) {
            val who = if (m.fromMe) null else (if (c.isGroup) m.sender ?: c.name else c.name).let { name ->
                Person.Builder().setName(name).setKey(m.sender ?: chatId).apply { if (!c.isGroup && face != null) setIcon(IconCompat.createWithBitmap(face)) }.build()
            }
            val line = NotificationCompat.MessagingStyle.Message(Replies.body(m.text).ifEmpty { m.label }, m.at, who)
            if (m in new) style.addMessage(line) else if (m.at < new.first().at) style.addHistoricMessage(line)
        }
        return post(chatId, message(chatId, c.source, style, canReply).apply { if (face != null) setLargeIcon(face) })
    }

    /** A pretend message, for trying this out in the car. */
    fun test(): Boolean {
        if (!allowed()) return false
        val from = Person.Builder().setName("Textris").setKey(TEST).build()
        val style = NotificationCompat.MessagingStyle(me).setGroupConversation(false)
            .addMessage("This is a test. If you can hear me, Textris works in your car.", System.currentTimeMillis(), from)
        return post(TEST, message(TEST, Source.TEXTS, style, true))
    }

    private val me = Person.Builder().setName("You").setKey("me").build()

    private fun message(chatId: String, source: Source, style: NotificationCompat.MessagingStyle, canReply: Boolean) =
        NotificationCompat.Builder(context, source.name)
            .setSmallIcon(R.drawable.ic_alert).setStyle(style).setSubText(source.label)
            .setContentIntent(open(chatId)).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE).apply {
                val reply = NotificationCompat.Action.Builder(0, "Reply", reply(chatId)).addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Reply").build())
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).build()
                // A car wants to see one even if it may fail, in which case you are told.
                if (canReply) addAction(reply) else addInvisibleAction(reply)
                addAction(
                    NotificationCompat.Action.Builder(0, "Mark as read", read(chatId)).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                        .setShowsUserInterface(false).build(),
                )
            }

    private fun picture(address: String): Bitmap? = runCatching {
        context.contentResolver.openInputStream(Uri.parse(address))!!.use(BitmapFactory::decodeStream)?.let { if (it.width > 256) Bitmap.createScaledBitmap(it, 256, 256 * it.height / it.width, true) else it }
    }.getOrNull()

    fun notSent(chatId: String, source: Source, text: String) {
        if (!allowed()) return
        post(chatId, NotificationCompat.Builder(context, source.name).setSmallIcon(R.drawable.ic_alert)
            .setContentTitle("Your reply was not sent").setContentText(text).setContentIntent(open(chatId)).setAutoCancel(true))
    }

    /** Said even when alerts for new messages are off: you are not looking, and believe it went. */
    suspend fun scheduledNotSent(chatId: String, text: String, why: String) {
        val c = store.dao.conversation(chatId) ?: return
        if (watching == chatId) return
        post(chatId, NotificationCompat.Builder(context, c.source.name).setSmallIcon(R.drawable.ic_alert)
            .setContentTitle("Scheduled message to ${c.name} was not sent").setContentText(why)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$why\n\u201C$text\u201D")).setSubText(c.source.label)
            .setContentIntent(open(chatId)).setAutoCancel(true), UNSENT)
    }

    private fun post(chatId: String, n: NotificationCompat.Builder, id: Int = ID): Boolean = try {
        manager.notify(chatId, id, n.build())
        true
    } catch (e: SecurityException) {
        false
    }

    fun cancel(chatId: String) {
        manager.cancel(chatId, ID)
        manager.cancel(chatId, UNSENT)
    }
    fun cancelAll() = manager.cancelAll()

    // The address in each intent keeps one chat's button from being reused for another.
    private fun open(chatId: String) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(address(chatId)).putExtra(CHAT, chatId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun reply(chatId: String) = PendingIntent.getService(
        context, 0, Intent(context, AlertService::class.java).setData(address(chatId)).putExtra(CHAT, chatId),
        // Android writes what you typed into this one, so it has to be changeable.
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
    )

    private fun read(chatId: String) = PendingIntent.getService(
        context, 0, Intent(context, AlertService::class.java).setAction(READ).setData(address(chatId)).putExtra(CHAT, chatId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun address(chatId: String) = Uri.fromParts("parlor", "chat/$chatId", null)

    companion object {
        const val CHAT = "chat"
        const val REPLY = "reply"
        const val READ = "read"
        const val TEST = "test"
        private const val ID = 1
        private const val UNSENT = 2
    }
}

/** Carries out what was said or tapped on an alert, on the phone or in the car, without opening anything. */
class AlertService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as ParlorApplication
        app.scope.launch { try { intent?.let { act(app, it) } } finally { stopSelf(startId) } }
        return START_NOT_STICKY
    }

    private suspend fun act(app: ParlorApplication, intent: Intent) {
        val chat = intent.getStringExtra(Alerts.CHAT) ?: return
        if (chat == Alerts.TEST) return app.alerts.cancel(chat)
        if (intent.action == Alerts.READ) return app.markRead(chat)
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Alerts.REPLY)?.toString()?.takeIf { it.isNotBlank() } ?: return
        val sent = app.sender.send(chat, text)
        app.alerts.cancel(chat)
        if (!sent) app.store.dao.conversation(chat)?.let { app.alerts.notSent(chat, it.source, text) }
    }
}
