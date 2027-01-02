package com.kzaller.parlor.data

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import android.webkit.MimeTypeMap
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.notify.NotificationInbox
import com.kzaller.parlor.notify.ReplyHandle
import kotlinx.coroutines.launch
import java.io.File

enum class Route { SMS, APP_REPLY, NONE }

/**
 * Which way a reply can go. One-to-one texts go out as SMS, except a chat whose newest message only
 * ever appeared as a notification: that is RCS, and answering in the original app keeps it RCS.
 */
fun routeFor(c: Conversation, handle: ReplyHandle?, smsAllowed: Boolean, newestIsRcs: Boolean): Route {
    val canReply = handle?.action != null
    val canSms = c.source == Source.TEXTS && !c.isGroup && c.address != null && !isRcsGroup(c.address) && smsAllowed
    return when {
        canSms && !(newestIsRcs && canReply) -> Route.SMS
        canReply -> Route.APP_REPLY
        else -> Route.NONE
    }
}

class Sender(private val context: Context, private val store: MessageStore, private val inbox: NotificationInbox, private val files: Attachments) {
    private val dao = store.dao

    fun smsAllowed() = context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    /** False when it is already known not to have gone out. */
    suspend fun send(conversationId: String, text: String, reactsTo: Long? = null): Boolean {
        val c = dao.conversation(conversationId) ?: return false
        val newest = dao.latestInbound(c.id)
        val route = routeFor(c, inbox.handles.value[c.id], smsAllowed(), newest != null && newest.providerKey == null)
        val id = store.addOutgoing(c.id, text, System.currentTimeMillis(), reactsTo = reactsTo)
        when (route) {
            Route.SMS -> try {
                sendSms(id, c.address!!, text.trim())
            } catch (e: Exception) {
                Log.w("Parlor", "Text not sent", e)
                dao.markFailed(id)
            }
            Route.APP_REPLY ->
                if (inbox.reply(c.id, text.trim())) dao.moveDelivery(id, Delivery.SENDING, Delivery.SENT) else dao.markFailed(id)
            Route.NONE -> dao.markFailed(id)
        }
        return dao.message(id)?.delivery != Delivery.FAILED
    }

    /** A picture, through the other app's own reply box. Only for a chat whose handle [takes] it. */
    suspend fun sendFile(conversationId: String, text: String, a: Attached) {
        val kept = files.keep(a)
        val id = store.addOutgoing(conversationId, text, System.currentTimeMillis(), Uri.fromFile(kept).toString())
        val went = runCatching { inbox.reply(conversationId, text.trim(), files.share(kept.path), a.type) }.onFailure { Log.w("Parlor", "Picture not sent", it) }.getOrDefault(false)
        if (went) dao.moveDelivery(id, Delivery.SENDING, Delivery.SENT) else dao.markFailed(id)
    }

    suspend fun retry(messageId: Long) {
        val m = dao.message(messageId)?.takeIf { it.delivery == Delivery.FAILED } ?: return
        val kept = m.attachment?.let { Uri.parse(it).path }?.let(::File)?.takeIf { it.exists() }
        if (kept != null) {
            val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(kept.extension.lowercase()) ?: "image/*"
            if (inbox.reply(m.conversationId, m.text, files.share(kept.path), type)) dao.update(m.copy(delivery = Delivery.SENT, at = System.currentTimeMillis()))
            return
        }
        dao.deleteMessage(messageId)
        send(m.conversationId, m.text, m.reactsTo)
    }

    private fun sendSms(id: Long, address: String, text: String) {
        val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()
        val parts = sms.divideMessage(text)
        val sent = ArrayList(parts.indices.map { part ->
            val intent = Intent(context, SmsSentReceiver::class.java)
                .setData(Uri.parse("parlor://sent/$id/$part"))
                .putExtra("last", part == parts.lastIndex)
            PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
        })
        sms.sendMultipartTextMessage(address, null, parts, sent, null)
    }
}

class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.pathSegments?.firstOrNull()?.toLongOrNull() ?: return
        val ok = resultCode == Activity.RESULT_OK
        val last = intent.getBooleanExtra("last", true)
        val app = context.applicationContext as ParlorApplication
        val pending = goAsync()
        app.scope.launch {
            try {
                if (!ok) app.store.dao.markFailed(id)
                else if (last) app.store.dao.moveDelivery(id, Delivery.SENDING, Delivery.SENT)
            } finally {
                pending.finish()
            }
        }
    }
}
