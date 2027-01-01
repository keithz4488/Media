package com.kzaller.parlor.notify

import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.muted
import com.kzaller.parlor.data.name
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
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

    /** Returns true if it is now showing. */
    suspend fun show(chatId: String, canReply: Boolean): Boolean {
        if (!allowed() || watching == chatId) return false
        val c = store.dao.conversation(chatId)?.takeIf { !it.muted() } ?: return false
        val recent = store.dao.watchMessages(chatId, 6).first().reversed()
        val me = Person.Builder().setName("You").build()
        val style = NotificationCompat.MessagingStyle(me).setGroupConversation(c.isGroup)
        if (c.isGroup) style.conversationTitle = c.name
        for (m in recent) style.addMessage(
            Replies.body(m.text).ifEmpty { "Photo" }, m.at, if (m.fromMe) null else Person.Builder().setName(m.sender ?: c.name).build(),
        )
        val n = NotificationCompat.Builder(context, c.source.name)
            .setSmallIcon(R.drawable.ic_alert).setStyle(style).setSubText(c.source.label)
            .setContentIntent(open(chatId)).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE)
        if (canReply) n.addAction(
            NotificationCompat.Action.Builder(0, "Reply", reply(chatId)).addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Reply").build())
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).build(),
        )
        n.addAction(
            NotificationCompat.Action.Builder(0, "Mark as read", read(chatId)).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false).build(),
        )
        return post(chatId, n)
    }

    fun notSent(chatId: String, source: Source, text: String) {
        if (!allowed()) return
        post(chatId, NotificationCompat.Builder(context, source.name).setSmallIcon(R.drawable.ic_alert)
            .setContentTitle("Your reply was not sent").setContentText(text).setContentIntent(open(chatId)).setAutoCancel(true))
    }

    private fun post(chatId: String, n: NotificationCompat.Builder): Boolean = try {
        manager.notify(chatId, ID, n.build())
        true
    } catch (e: SecurityException) {
        false
    }

    fun cancel(chatId: String) = manager.cancel(chatId, ID)
    fun cancelAll() = manager.cancelAll()

    // The address in each intent keeps one chat's button from being reused for another.
    private fun open(chatId: String) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(address(chatId)).putExtra(CHAT, chatId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun reply(chatId: String) = PendingIntent.getBroadcast(
        context, 0, Intent(context, AlertReplyReceiver::class.java).setData(address(chatId)).putExtra(CHAT, chatId),
        // Android writes what you typed into this one, so it has to be changeable.
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
    )

    private fun read(chatId: String) = PendingIntent.getBroadcast(
        context, 0, Intent(context, AlertReplyReceiver::class.java).setAction(READ).setData(address(chatId)).putExtra(CHAT, chatId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun address(chatId: String) = Uri.fromParts("parlor", "chat/$chatId", null)

    companion object {
        const val CHAT = "chat"
        const val REPLY = "reply"
        const val READ = "read"
        private const val ID = 1
    }
}

class AlertReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val chat = intent.getStringExtra(Alerts.CHAT) ?: return
        if (intent.action == Alerts.READ) {
            val app = context.applicationContext as ParlorApplication
            val pending = goAsync()
            app.scope.launch { try { app.markRead(chat) } finally { pending.finish() } }
            return
        }
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Alerts.REPLY)?.toString()?.takeIf { it.isNotBlank() } ?: return
        val app = context.applicationContext as ParlorApplication
        val pending = goAsync()
        app.scope.launch {
            try {
                val sent = app.sender.send(chat, text)
                app.alerts.cancel(chat)
                if (!sent) app.store.dao.conversation(chat)?.let { app.alerts.notSent(chat, it.source, text) }
            } finally {
                pending.finish()
            }
        }
    }
}
