package com.kzaller.parlor.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.MutableSharedFlow

/** The one place messages are written, whichever route they arrived by. */
class MessageStore(private val db: ParlorDatabase) {
    val dao = db.dao()

    /** Chats whose id has changed, old to new, so an open one can be followed. */
    val moved = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8)

    /** An imported chat has just shown up live: from here on it goes by its live id. */
    suspend fun adopt(c: Conversation, id: String): Conversation {
        dao.renameConversation(c.id, id)
        dao.moveMessages(c.id, id)
        moved.tryEmit(c.id to id)
        return c.copy(id = id)
    }

    suspend fun <T> transaction(block: suspend () -> T): T = db.withTransaction { block() }

    /**
     * Saves [message] unless we already have it. Returns true when a new row was added.
     *
     * "Already have it" means the same key, or a matching row that arrived by the *other* route
     * close in time. A row is only matched once per route, so two genuine "ok"s stay two messages.
     */
    suspend fun ingest(message: Message): Boolean = db.withTransaction {
        val m = message.copy(text = message.text.trim())
        if (m.text.isEmpty() && m.attachment == null) return@withTransaction false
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
                    sender = twin.sender ?: m.sender,
                ),
            )
            return@withTransaction false
        }
        dao.insert(m)
        touch(m)
        true
    }

    /** Adds a message typed here, before we know whether it went out. */
    suspend fun addOutgoing(conversationId: String, text: String, now: Long): Long = db.withTransaction {
        val m = Message(conversationId = conversationId, text = text.trim(), at = now, fromMe = true, delivery = Delivery.SENDING)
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
                lastText = m.text.ifEmpty { "Photo" },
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
        dao.deleteConversations()
    }

    companion object {
        const val MATCH_WINDOW_MS = 2 * 60_000L

        fun likePattern(query: String): String =
            "%" + query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    }
}
