package com.kzaller.parlor.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

/** [HAND_OVER]: only the other app can send to this chat right now, so it is opened with the message ready. */
enum class Route { SMS, MMS, APP_REPLY, HAND_OVER }

/**
 * Which way a reply can go. One-to-one texts go out as SMS, except a chat whose newest message only
 * ever appeared as a notification: that is RCS, and answering in the original app keeps it RCS. Group texts go
 * through the notification while there is one, and as a group MMS when there is not.
 */
fun routeFor(c: Conversation, handle: ReplyHandle?, smsAllowed: Boolean, newestIsRcs: Boolean): Route {
    val canReply = handle?.action != null
    val canSms = !c.isGroup && canMms(c, smsAllowed)
    return when {
        canSms && !(newestIsRcs && canReply) -> Route.SMS
        canReply -> Route.APP_REPLY
        canMms(c, smsAllowed) -> Route.MMS
        else -> Route.HAND_OVER
    }
}

/** Anyone with a number, and any group except RCS ones, whose members are not in the phone's store. */
fun canMms(c: Conversation, smsAllowed: Boolean) = c.source == Source.TEXTS && smsAllowed && (c.address == null || !isRcsGroup(c.address)) &&
    (if (c.isGroup) c.smsThreadId != null else c.address != null)

class Sender(private val context: Context, private val store: MessageStore, private val inbox: NotificationInbox, private val files: Attachments,
    /** The numbers in one of the phone's threads. */
    private val recipients: suspend (Long) -> List<String> = { emptyList() },
) {
    private val mms = Mms(context)

    private val dao = store.dao

    fun smsAllowed() = context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    suspend fun route(c: Conversation): Route {
        val newest = dao.latestInbound(c.id)
        return routeFor(c, inbox.handles.value[c.id], smsAllowed(), newest != null && newest.providerKey == null)
    }

    /** How large a recording for [c] may get, or null if only the other app sets a limit. */
    fun voiceRoom(c: Conversation): Long? = if (c.source != Source.TEXTS) null else runCatching { mms.room(smsManager()) }.getOrDefault(280 * 1024).toLong()

    /** False when it is already known not to have gone out. */
    suspend fun send(conversationId: String, text: String, reactsTo: Long? = null): Boolean {
        val c = dao.conversation(conversationId) ?: return false
        val route = route(c)
        val id = store.addOutgoing(c.id, text, System.currentTimeMillis(), reactsTo = reactsTo)
        when (route) {
            Route.SMS -> try {
                sendSms(id, c.address!!, text.trim())
            } catch (e: Exception) {
                Log.w("Parlor", "Text not sent", e)
                dao.markFailed(id)
            }
            Route.APP_REPLY ->
                if (inbox.reply(c.id, text.trim())) dao.moveDelivery(id, Delivery.SENDING, Delivery.SENT)
                // The notification has gone stale, but a group text does not depend on it.
                else if (c.isGroup && canMms(c, smsAllowed())) sendMms(id, c, text.trim(), null)
                else dao.markFailed(id)
            Route.MMS -> sendMms(id, c, text.trim(), null)
            Route.HAND_OVER -> dao.markFailed(id)
        }
        return dao.message(id)?.delivery != Delivery.FAILED
    }

    private fun smsManager() = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
    else @Suppress("DEPRECATION") SmsManager.getDefault()

    /** Whether [a] can go out to [c] without the other app being opened. */
    fun takes(c: Conversation, a: Attached) = inbox.handles.value[c.id]?.takes(a) == true || (canMms(c, smsAllowed()) && runCatching {
        if (a.type == "image/gif") mms.fit(File(a.path), a.type, smsManager()) != null
        else a.isImage || mms.carries(File(a.path), a.type, mms.room(smsManager()))
    }.getOrDefault(false))

    private suspend fun sendMms(id: Long, c: Conversation, text: String, picture: Pair<File, String>?) {
        try {
            val to = if (c.isGroup) recipients(c.smsThreadId!!) else listOf(c.address!!)
            check(to.isNotEmpty()) { "Nobody to send to" }
            val sms = smsManager()
            withContext(Dispatchers.IO) {
                val fitted = picture?.let { (file, type) -> mms.fit(file, type, sms) ?: error("Too big") }
                val packed = files.parcel(mms.pack(to, text, fitted))
                val sent = Intent(context, SmsSentReceiver::class.java).setData(Uri.parse("parlor://sent/$id/0")).putExtra("last", true)
                // Android writes the carrier's answer and where it filed the message into this one.
                val open = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                mms.send(sms, packed, PendingIntent.getBroadcast(context, 0, sent, open or PendingIntent.FLAG_ONE_SHOT))
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("Parlor", "Group text or picture not sent", e)
            dao.markFailed(id)
        }
    }

    /** A picture or recording, for a chat that [takes] it. */
    suspend fun sendFile(conversationId: String, text: String, a: Attached) {
        val kept = files.keep(a)
        val address = Uri.fromFile(kept).toString()
        val id = store.addOutgoing(
            conversationId, text, System.currentTimeMillis(), address.takeIf { a.isImage }, media = if (a.isImage) null else listOf(Part(a.type, address)).packed(),
        )
        deliver(id, conversationId, text, kept, a.type)
    }

    private suspend fun deliver(id: Long, conversationId: String, text: String, kept: File, type: String) {
        val c = dao.conversation(conversationId) ?: return
        val went = runCatching { inbox.reply(c.id, text.trim(), files.share(kept.path), type) }.onFailure { Log.w("Parlor", "Picture not sent", it) }.getOrDefault(false)
        if (went) dao.moveDelivery(id, Delivery.SENDING, Delivery.SENT)
        else if (canMms(c, smsAllowed())) sendMms(id, c, text.trim(), kept to type)
        else dao.markFailed(id)
    }

    suspend fun retry(messageId: Long) {
        // Claims it, so that two quick taps cannot send it twice.
        if (dao.moveDelivery(messageId, Delivery.FAILED, Delivery.SENDING) == 0) return
        val m = dao.message(messageId) ?: return
        val part = m.parts.firstOrNull()
        val kept = part?.uri?.let { Uri.parse(it).path }?.let(::File)?.takeIf { it.exists() }
        if (kept != null) {
            val type = part.type.takeIf { it != "image/*" } ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(kept.extension.lowercase()) ?: "image/*"
            dao.update(m.copy(delivery = Delivery.SENDING, at = System.currentTimeMillis()))
            deliver(m.id, m.conversationId, m.text, kept, type)
            return
        }
        dao.deleteMessage(messageId)
        send(m.conversationId, m.text, m.reactsTo)
    }

    private fun sendSms(id: Long, address: String, text: String) {
        val sms = smsManager()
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
                val filed = intent.getStringExtra("uri")?.let(Uri::parse)?.takeIf { it.authority == "mms" }?.lastPathSegment?.toLongOrNull()
                if (!ok || Mms(app).refused(intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA))) {
                    val m = app.store.dao.message(id)
                    app.store.dao.markFailed(id)
                    // Said once, though every piece of a long text reports back.
                    if (m != null && m.delivery != Delivery.FAILED && app.alerts.watching != m.conversationId) app.store.dao.conversation(m.conversationId)?.let {
                        app.alerts.notSent(it.id, it.source, m.text.ifEmpty { m.label })
                    }
                } else if (filed != null) app.store.filed(id, "mms:$filed")
                else if (last) app.store.dao.moveDelivery(id, Delivery.SENDING, Delivery.SENT)
            } finally {
                pending.finish()
            }
        }
    }
}
