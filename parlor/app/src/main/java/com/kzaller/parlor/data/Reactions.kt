package com.kzaller.parlor.data

data class Reaction(val emoji: String, val who: String?, val mine: Boolean)

/** Messages newest first, with the ones that only react to another taken out and hung on it instead. */
data class Folded(val messages: List<Message>, val reactions: Map<Long, List<Reaction>>)

/**
 * Only the app that owns a chat can attach a real reaction. What can be sent from outside is the sentence phones
 * have always fallen back to, like \u2018\u2764\uFE0F to \u201Cmessage\u201D\u2019, so that is written here, and read wherever it turns up.
 */
object Reactions {
    val quick = listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE21")

    private val verbs = mapOf(
        "Loved" to "\u2764\uFE0F", "Liked" to "\uD83D\uDC4D", "Disliked" to "\uD83D\uDC4E", "Laughed at" to "\uD83D\uDE02",
        "Emphasized" to "\u203C\uFE0F", "Emphasised" to "\u203C\uFE0F", "Questioned" to "\u2753",
    )
    private val photo = "(?:an?|the) (?:photo|image|picture)"
    private val byVerb = Regex("^(${verbs.keys.joinToString("|")}) (?:[\u201C\"](.+)[\u201D\"]|$photo)$", RegexOption.DOT_MATCHES_ALL)
    private val byEmoji = Regex("^(?:Reacted )?([^\\s\\p{L}\\p{N}\\p{Punct}]{1,16}) to (?:[\u201C\"](.+)[\u201D\"]|$photo)$", RegexOption.DOT_MATCHES_ALL)
    // Google Messages pads its version with these.
    private val padding = Regex("[\u200A\u200B\u2060\uFEFF]")
    private val space = Regex("\\s+")

    private fun plain(text: String) = text.replace(padding, "").replace(space, " ").trim()

    fun write(emoji: String, to: Message, room: Int): String {
        val text = plain(Replies.body(to.text))
        if (text.isEmpty()) return "$emoji to a photo"
        return "$emoji to \u201C${if (text.length <= room) text else text.take(room - 1).trimEnd() + "\u2026"}\u201D"
    }

    /** The emoji, and what it was about: null for a photo. */
    fun read(text: String): Pair<String, String?>? {
        val t = plain(text)
        byVerb.find(t)?.let { m -> return verbs.getValue(m.groupValues[1]) to m.groupValues[2].trim().ifEmpty { null } }
        byEmoji.find(t)?.let { m -> return m.groupValues[1] to m.groupValues[2].trim().ifEmpty { null } }
        return null
    }

    private fun about(quote: String?, m: Message): Boolean {
        if (quote == null) return m.attachment != null
        return setOf(plain(m.text), plain(Replies.body(m.text))).any { text ->
            text == quote || (quote.endsWith("\u2026") && quote.length > 8 && text.startsWith(quote.dropLast(1).trimEnd()))
        }
    }

    fun fold(messages: List<Message>): Folded {
        val read = messages.map { if (it.delivery == Delivery.FAILED) null else read(it.text) }
        if (read.all { it == null }) return Folded(messages, emptyMap())
        val hung = HashMap<Long, MutableList<Reaction>>()
        val gone = HashSet<Long>()
        messages.forEachIndexed { i, m ->
            val (emoji, quote) = read[i] ?: return@forEachIndexed
            // Not loaded, or never here: leave it as the message it came as.
            val target = (i + 1 until messages.size).firstOrNull { read[it] == null && about(quote, messages[it]) }?.let { messages[it] } ?: return@forEachIndexed
            gone += m.id
            val list = hung.getOrPut(target.id) { mutableListOf() }
            // Newest first, so a changed mind replaces the older reaction.
            if (list.none { it.mine == m.fromMe && it.who == m.sender }) list += Reaction(emoji, m.sender, m.fromMe)
        }
        return Folded(messages.filter { it.id !in gone }, hung)
    }
}
