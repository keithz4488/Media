package com.kzaller.parlor.data

const val UNNAMED_GROUP = "Group chat"
private const val NAMED_BY_SENDERS = "Group with "

/**
 * Google Messages files RCS group chats in the phone's store under a made-up "number": a long code, sometimes
 * ending in @rcs.google.com. It holds your own number and a random tag, so it says nothing about who is in the group.
 */
fun isRcsGroup(address: String?): Boolean {
    if (address == null) return false
    if (address.substringAfter('@', "").startsWith("rcs", ignoreCase = true)) return true
    // Real lettered senders, like a bank's, stop at 11 characters.
    return address.length >= 20 && address.any { it in 'a'..'z' || it in 'A'..'Z' } && address.all { it.isLetterOrDigit() || it == '=' }
}

/** Gives RCS groups their names, and joins each with the copy of it that notifications started. */
class RcsGroups(private val store: MessageStore) {
    private val dao = store.dao

    suspend fun tidy() = store.transaction {
        for (c in groups()) if (!c.isGroup || isRcsGroup(c.title)) {
            dao.forgetSender(c.id, c.title)
            c.address?.let { dao.forgetSender(c.id, it) }
            dao.update(c.copy(title = UNNAMED_GROUP, isGroup = true, lastSender = null))
        }
        join()
        for (c in groups()) if (c.title == UNNAMED_GROUP || c.title.startsWith(NAMED_BY_SENDERS)) {
            val who = dao.senders(c.id)
            val title = if (who.isEmpty()) UNNAMED_GROUP else NAMED_BY_SENDERS + who.joinToString(", ")
            if (title != c.title) dao.update(c.copy(title = title))
        }
    }

    /** The group from the phone's store that already holds this very message, if exactly one does. */
    suspend fun holding(text: String, fromMe: Boolean, at: Long): Conversation? {
        if (text.isBlank()) return null
        return dao.smsConversations().filter { it.isGroup || isRcsGroup(it.address) }.filter { dao.holds(it.id, text.trim(), fromMe, at - WINDOW_MS, at + WINDOW_MS) }.singleOrNull()
    }

    private suspend fun groups() = dao.smsConversations().filter { isRcsGroup(it.address) }

    private suspend fun join() {
        val ids = groups().map { it.id }
        if (ids.isEmpty()) return
        val pairs = dao.sameMessages(ids, WINDOW_MS)
        // "Happy New Year!" can land in several groups at once, so only messages with a single match count.
        val seenIn = pairs.groupBy { it.seenMessage }.mapValues { (_, p) -> p.map { it.groupChat }.toSet() }
        val foundIn = pairs.groupBy { it.groupMessage }.mapValues { (_, p) -> p.map { it.seenChat }.toSet() }
        val sure = pairs.filter { seenIn.getValue(it.seenMessage).size == 1 && foundIn.getValue(it.groupMessage).size == 1 }
        for ((groupId, matches) in sure.groupBy { it.groupChat }) {
            val seenId = matches.map { it.seenChat }.toSet().singleOrNull() ?: continue
            val group = dao.conversation(groupId) ?: continue
            val seen = dao.conversation(seenId) ?: continue
            if (seen.smsThreadId == null) store.merge(group, seen)
            else {
                // The same people also have an older picture-message thread. Keep both, each with its own messages.
                store.moveTwins(from = seen, to = group, keepKeys = false)
                dao.conversation(groupId)?.let { dao.update(it.copy(title = seen.title)) }
            }
        }
    }

    private companion object { const val WINDOW_MS = 30_000L }
}
