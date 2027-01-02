package com.kzaller.parlor.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.canMms
import com.kzaller.parlor.data.DiscordServer
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.RcsGroups
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.Source
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest

/** Turns other apps' notifications into messages, and remembers how to answer them. */
class NotificationInbox(
    private val context: Context,
    private val store: MessageStore,
    private val sms: SmsSync,
    private val prefs: Prefs,
    private val alerts: Alerts,
    private val discord: DiscordServer? = null,
    private val canText: () -> Boolean = { false },
) {
    private val dao = store.dao
    private val groups = RcsGroups(store)

    /** Android will not let these be saved, so after a restart they refill from what is still showing. */
    private val _handles = MutableStateFlow<Map<String, ReplyHandle>>(emptyMap())
    val handles: StateFlow<Map<String, ReplyHandle>> = _handles

    suspend fun receive(key: String, source: Source, n: Notification, postTime: Long) {
        if (source !in prefs.sources.value) return
        val parsed = NotificationParser.parse(n, source, postTime) ?: return
        // Let the phone's own copy land first so a text joins its existing thread.
        if (source == Source.TEXTS) sms.sync()

        if (source == Source.DISCORD && discord?.wants(parsed.chatKey, parsed.title, dao.conversation("$source:chat:${parsed.chatKey}")) == false) return
        val home = if (source == Source.TEXTS && !parsed.isGroup) homeOf(parsed) else null
        val conversation = (home ?: store.transaction { conversationFor(source, parsed) }).let { if (source == Source.DISCORD && discord != null) discord.tie(it, parsed.chatKey) else it }
        val handle = NotificationParser.replyHandle(key, n)
        _handles.update { all ->
            val old = all[conversation.id]
            // Some updates come without a reply box. The last one for the same chat still works.
            if (handle.action == null && old?.action != null && old.chatId == handle.chatId) all else all + (conversation.id to handle)
        }
        saveAvatar(conversation, parsed.avatar)

        // The bot's copy is the better one: whole, and with its pictures.
        if (conversation.channel != null) withTimeoutOrNull(8_000) { runCatching { discord?.catchUp(conversation.channel) } }

        val fresh = mutableListOf<ParsedMessage>()
        for (m in parsed.messages) {
            val notifKey = digest(conversation.id, m.at.toString(), m.sender.orEmpty(), m.text)
            val known = dao.byNotifKey(notifKey)
            if (known != null) {
                // Apps often post the words first and add the picture once it has loaded.
                if (known.attachment == null && !known.hidden) keepImage(m, notifKey)?.let { dao.update(known.copy(attachment = it)) }
                continue
            }
            fresh += m
            if (conversation.channel != null) {
                val same = store.sameOnDiscord(conversation.id, m.fromMe, m.text, m.at, fromNotification = true)
                if (same != null) { dao.update(same.copy(notifKey = notifKey)); continue }
            }
            store.ingest(
                Message(
                    conversationId = conversation.id,
                    sender = m.sender,
                    text = m.text.ifBlank { "" },
                    at = m.at,
                    fromMe = m.fromMe,
                    delivery = if (m.fromMe) Delivery.SENT else Delivery.RECEIVED,
                    attachment = keepImage(m, notifKey),
                    notifKey = notifKey,
                ),
            )
        }
        // Counted by what this notification added, since a text is often already here by the other route.
        if (fresh.any { !it.fromMe && System.currentTimeMillis() - it.at < FRESH_MS }) {
            val shown = alerts.show(conversation.id, handles.value[conversation.id]?.action != null || canMms(conversation, canText()))
            if (shown && prefs.hideOriginals.value) ParlorListenerService.dismiss(key)
        }
        if (conversation.smsThreadId != null) sms.fill(conversation.id)
    }

    /** The phone's own thread with this person, unless it goes by this very name and needs no looking for. */
    private suspend fun homeOf(p: ParsedNotification): Conversation? {
        val named = dao.byTitle(Source.TEXTS, p.title).filter { !it.isGroup }
        if (named.size == 1 && named[0].smsThreadId != null) return null
        val last = p.messages.last()
        return sms.home(p.title, p.links) { dao.holds(it.id, last.text.trim(), last.fromMe, last.at - 30_000, last.at + 30_000) }
    }

    /** The owning app withdrew its notification, which it does when you read the chat there. */
    suspend fun readElsewhere(key: String) {
        val id = _handles.value.entries.firstOrNull { it.value.notificationKey == key }?.key ?: return
        dao.markRead(id, System.currentTimeMillis())
        alerts.cancel(id)
    }

    private suspend fun conversationFor(source: Source, p: ParsedNotification): Conversation {
        if (source == Source.TEXTS) {
            val sameName = dao.byTitle(source, p.title)
            val last = p.messages.last()
            if (p.isGroup) groups.holding(last.text, last.fromMe, last.at)?.let { group ->
                sameName.singleOrNull { it.smsThreadId == null && it.isGroup }?.let { return store.merge(group, it) }
                return if (group.title == p.title) group else group.copy(title = p.title).also { dao.update(it) }
            }
            // Two threads can share a name; pick the one that already holds this very message.
            sameName.sortedByDescending { it.isGroup == p.isGroup }.firstOrNull { c ->
                val w = MessageStore.MATCH_WINDOW_MS
                dao.claimForNotif(c.id, last.fromMe, last.text.trim(), last.at, last.at - w, last.at + w) != null
            }?.let { return it }
            // A person and a group can go by the same name too, and a reply must never reach the wrong one.
            sameName.filter { it.isGroup == p.isGroup }.singleOrNull()?.let { return it }
        }
        val named = "$source:chat:${p.chatKey}"
        // Texts go by name here, so the other kind of chat with this name needs an id of its own.
        val id = if (source == Source.TEXTS && dao.conversation(named)?.let { it.isGroup != p.isGroup } == true) "$named:${if (p.isGroup) "group" else "person"}" else named
        val existing = dao.conversation(id)
        if (existing != null) {
            // A channel keeps the name the server gives it.
            if (existing.title == p.title || existing.channel != null || (!existing.isGroup && existing.smsThreadId != null)) return existing
            return existing.copy(title = p.title).also { dao.update(it) }
        }
        // History brought in from a file: matched by the chat's own number, or else by a name only it has.
        val imported = dao.imported(source)
        val known = imported.firstOrNull { c -> c.id.substringAfterLast(':').let { it.length >= 15 && it.all(Char::isDigit) && it in p.chatKey } }
            ?: imported.filter { it.title == p.title }.singleOrNull()
        if (known != null) return store.adopt(known, id)
        return Conversation(id = id, source = source, title = p.title, isGroup = p.isGroup).also { dao.insert(it) }
    }

    private suspend fun saveAvatar(c: Conversation, icon: Icon?) {
        if (icon == null || c.avatar?.startsWith("content:") == true) return
        runCatching {
            val bitmap = icon.loadDrawable(context)?.toBitmap(192, 192) ?: return
            val bytes = java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            // Named by content, so a changed picture gets a new address and is not served from cache.
            val name = digest(c.id) + "-" + digest(bytes) + ".png"
            val dir = File(context.filesDir, "avatars").apply { mkdirs() }
            val file = File(dir, name)
            if (file.exists() && c.avatar != null) return
            file.writeBytes(bytes)
            dir.listFiles { f -> f.name.startsWith(digest(c.id) + "-") && f.name != name }?.forEach { it.delete() }
            dao.conversation(c.id)?.let { dao.update(it.copy(avatar = Uri.fromFile(file).toString())) }
        }.onFailure { Log.w("Parlor", "Could not keep a chat picture", it) }
    }

    private fun keepImage(m: ParsedMessage, name: String): String? = m.image?.let { copyImage(it, name) } ?: m.picture?.let { icon ->
        runCatching {
            val file = File(File(context.filesDir, "images").apply { mkdirs() }, name)
            file.outputStream().use { icon.loadDrawable(context)!!.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    /** Our access to the picture ends with the notification, so take a copy. */
    private fun copyImage(uri: Uri, name: String): String? = runCatching {
        val file = File(File(context.filesDir, "images").apply { mkdirs() }, name)
        context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        Uri.fromFile(file).toString()
    }.getOrNull()

    /** Types [text] into the original app's own inline reply. Returns false if it is no longer possible. */
    fun reply(conversationId: String, text: String, file: Uri? = null, type: String? = null): Boolean {
        val handle = _handles.value[conversationId] ?: return false
        val action = handle.action ?: return false
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        val results = Bundle()
        handle.inputs.filter { it.allowFreeFormInput }.forEach { results.putCharSequence(it.resultKey, text) }
        RemoteInput.addResultsToIntent(handle.inputs, intent, results)
        if (file != null && type != null) {
            val input = handle.inputs.firstOrNull { i -> i.allowedDataTypes.orEmpty().any { ClipDescription.compareMimeTypes(type, it) } } ?: return false
            action.creatorPackage?.let { context.grantUriPermission(it, file, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            RemoteInput.addDataResultToIntent(input, intent, mapOf(type to file))
        }
        RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return try {
            action.send(context, 0, intent)
            true
        } catch (e: PendingIntent.CanceledException) {
            _handles.update { it - conversationId }
            false
        }
    }

    private companion object { const val FRESH_MS = 5 * 60_000L }

    fun clear() {
        alerts.cancelAll()
        _handles.value = emptyMap()
        File(context.filesDir, "avatars").deleteRecursively()
        File(context.filesDir, "images").deleteRecursively()
    }

    private fun digest(vararg parts: String) = digest(parts.joinToString("\u0000").toByteArray())
    private fun digest(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).take(16).joinToString("") { "%02x".format(it) }
}
