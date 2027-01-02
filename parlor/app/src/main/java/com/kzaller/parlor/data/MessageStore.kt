package com.kzaller.parlor.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.math.abs

/** The one place messages are written, whichever route they arrived by. */
class MessageStore(private val db: ParlorDatabase) {
    val dao = db.dao()

    /** Chats whose id has changed, old to new, so an open one can be followed. */
    val moved = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8)

    /** An imported chat has just shown up live: from here on it goes by its live id. */
    suspend fun adopt(c: Conversation, id: String): Conversation {
        dao.renameConversation(c.id, id)
        dao.moveMessages(c.id, id)
        dao.moveScheduled(c.id, id)
        moved.tryEmit(c.id to id)
        return c.copy(id = id)
    }

    /**
     * Folds [group], a group or a person from the phone's store, into [seen], which notifications started. [seen] keeps its id, because
     * replies and alerts already go by it.
     */
    suspend fun merge(group: Conversation, seen: Conversation): Conversation {
        moveTwins(from = seen, to = group, keepKeys = true)
        dao.moveMessages(group.id, seen.id)
        dao.moveScheduled(group.id, seen.id)
        val now = dao.conversation(group.id) ?: group
        val joined = (if (now.lastAt > seen.lastAt) now else seen).copy(
            id = seen.id, title = if (group.isGroup) seen.title else group.title, isGroup = group.isGroup, address = group.address, smsThreadId = group.smsThreadId,
            avatar = group.avatar?.takeIf { !group.isGroup } ?: seen.avatar ?: group.avatar, readAt = maxOf(seen.readAt, now.readAt), pinned = seen.pinned || now.pinned,
            archived = seen.archived && now.archived, nickname = seen.nickname ?: now.nickname,
            mutedUntil = maxOf(seen.mutedUntil, now.mutedUntil), draft = seen.draft.ifEmpty { now.draft },
        )
        dao.deleteConversation(group.id)
        dao.update(joined)
        moved.tryEmit(group.id to seen.id)
        return joined
    }

    /** [channel], read by the bot, goes on as [seen], which notifications started and replies go by. */
    suspend fun join(channel: Conversation, seen: Conversation): Conversation {
        for (m in dao.onlyNotified(seen.id)) {
            val twin = sameOnDiscord(channel.id, m.fromMe, m.text, m.at, fromNotification = true) ?: continue
            dao.deleteMessage(m.id)
            dao.update(twin.copy(notifKey = m.notifKey, hidden = twin.hidden || m.hidden))
        }
        dao.moveMessages(channel.id, seen.id)
        dao.moveScheduled(channel.id, seen.id)
        val one = seen.copy(
            title = channel.title, isGroup = true, channel = channel.channel, readAt = maxOf(seen.readAt, channel.readAt), pinned = seen.pinned || channel.pinned,
            archived = seen.archived && channel.archived, nickname = seen.nickname ?: channel.nickname, mutedUntil = maxOf(seen.mutedUntil, channel.mutedUntil), draft = seen.draft.ifEmpty { channel.draft },
        )
        dao.deleteConversation(channel.id)
        dao.update(one)
        refreshLast(one.id)
        moved.tryEmit(channel.id to seen.id)
        return dao.conversation(one.id)!!
    }

    /**
     * The same Discord message, come the other way. A notification leaves out formatting and describes pictures in
     * words, so failing the same words, the same second will do.
     */
    suspend fun sameOnDiscord(id: String, fromMe: Boolean, text: String, at: Long, fromNotification: Boolean): Message? {
        val near = dao.near(id, fromMe, at - MATCH_WINDOW_MS, at + MATCH_WINDOW_MS).filter { (if (fromNotification) it.notifKey else it.providerKey) == null }
        val words = plain(text)
        return near.filter { plain(it.text) == words }.minByOrNull { abs(it.at - at) } ?: near.filter { !fromMe && abs(it.at - at) < 1_000 }.minByOrNull { abs(it.at - at) }
    }

    /** Drops messages in [from] that [to] also has, keeping the sender's name, which only notifications know. */
    suspend fun moveTwins(from: Conversation, to: Conversation, keepKeys: Boolean) {
        for (m in dao.onlyNotified(from.id)) {
            val twin = dao.claimForNotif(to.id, m.fromMe, m.text, m.at, m.at - MATCH_WINDOW_MS, m.at + MATCH_WINDOW_MS) ?: continue
            if (twin.providerKey == null) continue
            dao.deleteMessage(m.id)
            dao.update(twin.copy(sender = twin.sender ?: m.sender, attachment = twin.attachment ?: m.attachment, media = twin.media ?: m.media, reactsTo = twin.reactsTo ?: m.reactsTo, notifKey = if (keepKeys) m.notifKey else null))
        }
        for (c in listOf(from, to)) refreshLast(c.id)
    }

    suspend fun refreshLast(id: String) {
        val c = dao.conversation(id) ?: return
        val m = dao.latest(id)
        dao.update(
            if (m == null) c.copy(lastText = "", lastSender = null, lastFromMe = false, lastAt = 0)
            else c.copy(lastText = m.text.ifEmpty { m.label }, lastSender = m.sender, lastFromMe = m.fromMe, lastAt = m.at),
        )
    }

    /** Takes a message out of Textris only; its own app still has it. */
    suspend fun delete(messageId: Long) = db.withTransaction {
        val m = dao.message(messageId) ?: return@withTransaction
        dao.hide(m.id)
        refreshLast(m.conversationId)
        wipe()
    }

    suspend fun deleteChat(id: String) = db.withTransaction {
        dao.hideAll(id)
        dao.setDraft(id, "")
        dao.unscheduleAll(id)
        refreshLast(id)
        wipe()
    }

    /** Android has filed its own copy of a message sent from here. It may have been imported already, if sending was slow. */
    suspend fun filed(id: Long, providerKey: String) = db.withTransaction {
        val mine = dao.message(id) ?: return@withTransaction
        dao.byProviderKey(providerKey)?.takeIf { it.id != id }?.let { dao.deleteMessage(it.id) }
        dao.update(mine.copy(providerKey = providerKey, delivery = Delivery.SENT))
        refreshLast(mine.conversationId)
    }

    /** Past the half hour Android itself keeps trying for. */
    suspend fun settle() = dao.settle(System.currentTimeMillis() - 35 * 60_000L)

    suspend fun wipe() = dao.wipeHidden(System.currentTimeMillis() - 2 * MATCH_WINDOW_MS)

    suspend fun <T> transaction(block: suspend () -> T): T = db.withTransaction { block() }

    /**
     * Saves [message] unless we already have it. Returns true when a new row was added.
     *
     * "Already have it" means the same key, or a matching row that arrived by the *other* route
     * close in time. A row is only matched once per route, so two genuine "ok"s stay two messages.
     */
    suspend fun ingest(message: Message): Boolean = db.withTransaction {
        val m = message.copy(text = message.text.trim())
        if (m.text.isEmpty() && m.attachment == null && m.media == null) return@withTransaction false
        if (m.providerKey?.let { dao.byProviderKey(it) } != null) return@withTransaction false
        if (m.notifKey?.let { dao.byNotifKey(it) } != null) return@withTransaction false

        val from = m.at - MATCH_WINDOW_MS
        val to = m.at + MATCH_WINDOW_MS
        val twin = when {
            m.providerKey != null -> dao.claimForProvider(m.conversationId, m.fromMe, m.text, m.at, from, to)
            m.notifKey != null -> dao.claimForNotif(m.conversationId, m.fromMe, m.text, m.at, from, to)
            else -> null
        }
        if (twin != null) {
            dao.update(
                twin.copy(
                    providerKey = twin.providerKey ?: m.providerKey,
                    notifKey = twin.notifKey ?: m.notifKey,
                    attachment = twin.attachment ?: m.attachment,
                    media = twin.media ?: m.media,
                    sender = twin.sender ?: m.sender,
                    delivery = if (twin.delivery == Delivery.SENDING && m.delivery == Delivery.SENT) Delivery.SENT else twin.delivery,
                ),
            )
            return@withTransaction false
        }
        dao.insert(m)
        touch(m)
        true
    }

    /** Adds a message typed here, before we know whether it went out. */
    suspend fun addOutgoing(conversationId: String, text: String, now: Long, attachment: String? = null, reactsTo: Long? = null, media: String? = null): Long = db.withTransaction {
        val m = Message(conversationId = conversationId, text = text.trim(), at = now, fromMe = true, delivery = Delivery.SENDING, attachment = attachment, reactsTo = reactsTo, media = media)
        val id = dao.insert(m)
        touch(m)
        dao.markRead(conversationId, now)
        id
    }

    private suspend fun touch(m: Message) {
        val c = dao.conversation(m.conversationId) ?: return
        if (m.at < c.lastAt) return
        dao.update(
            c.copy(
                lastText = m.text.ifEmpty { m.label },
                lastSender = m.sender,
                lastFromMe = m.fromMe,
                lastAt = m.at,
                // Something new pulls a chat back out of the archive.
                archived = c.archived && m.fromMe,
            ),
        )
    }

    suspend fun clear() = db.withTransaction {
        dao.deleteMessages()
        dao.deleteScheduled()
        dao.deleteConversations()
    }

    companion object {
        const val MATCH_WINDOW_MS = 2 * 60_000L

        private val dressing = Regex("[*_~`|>\\s]+")
        /** Just the words, without formatting or what is being answered. */
        fun plain(text: String) = Replies.body(text).replace(dressing, " ").trim().lowercase()

        fun likePattern(query: String): String =
            "%" + query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    }
}
