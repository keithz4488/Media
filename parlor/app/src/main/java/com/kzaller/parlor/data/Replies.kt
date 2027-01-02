package com.kzaller.parlor.data

/** [quote] is what is being answered, cut short if long; [text] is the answer. */
data class Reply(val quote: String, val text: String)

/**
 * A notification's reply box only takes words, so an answer to one message carries a line of it along the way email
 * always has: "> their words", then yours. Discord draws that as a proper quote, and Textris does everywhere.
 */
object Replies {
    private const val PHOTO = "Photo"
    private val space = Regex("\\s+")

    fun write(text: String, to: Message): String {
        val words = body(to.text).replace(space, " ").trim().ifEmpty { to.label }
        return "> ${if (words.length <= ROOM) words else words.take(ROOM - 1).trimEnd() + "\u2026"}\n${text.trim()}"
    }

    fun read(text: String): Reply? {
        if (!text.startsWith("> ")) return null
        val lines = text.lines()
        val quoted = lines.takeWhile { it.startsWith("> ") }
        val rest = lines.drop(quoted.size).joinToString("\n").trim()
        return if (rest.isEmpty()) null else Reply(quoted.joinToString(" ") { it.drop(2) }.trim(), rest)
    }

    fun body(text: String) = read(text)?.text ?: text

    /** The message [reply], sitting at [from] in [messages], answers. Newest first. */
    fun target(reply: Reply, messages: List<Message>, from: Int): Message? = (from + 1 until messages.size).map { messages[it] }.firstOrNull { m ->
        val words = body(m.text).replace(space, " ").trim()
        if (words.isEmpty()) (reply.quote == m.label && m.parts.isNotEmpty()) || (m.attachment != null && reply.quote == PHOTO)
        else words == reply.quote || (reply.quote.endsWith("\u2026") && reply.quote.length > 8 && words.startsWith(reply.quote.dropLast(1).trimEnd()))
    }

    private const val ROOM = 100
}
