package com.kzaller.parlor.data

/** A short silent clip that plays by itself, which is what a GIF on Discord really is. */
const val GIF = "video/x-gif"

/** A picture, video, recording, contact card or file inside a message. */
data class Part(val type: String, val uri: String) {
    val isImage get() = type.startsWith("image/")
    val isVideo get() = type.startsWith("video/")
    val isGif get() = type == GIF
    val isAudio get() = type.startsWith("audio/") || type == "application/ogg"
    val isCard get() = type == "text/x-vcard" || type == "text/vcard"
}

// One per line. Neither a type nor an address can hold a space.
fun List<Part>.packed(): String? = takeIf { it.isNotEmpty() }?.joinToString("\n") { "${it.type} ${it.uri}" }

val Message.parts: List<Part>
    get() = media?.lines()?.mapNotNull { line -> line.split(' ', limit = 2).takeIf { it.size == 2 }?.let { (type, uri) -> Part(type, uri) } }
        ?: listOfNotNull(attachment?.let { Part("image/*", it) })

/** What can be looked at full screen. */
val Message.views get() = parts.filter { it.isImage || it.isVideo }

/** The same message with only this in it, for looking at, saving or sharing by itself. */
fun Message.only(p: Part) = copy(attachment = p.uri, media = listOf(p).packed())

/** Stands for a message that has no words. */
val Message.label: String
    get() {
        val first = parts.firstOrNull() ?: return "Photo"
        return when {
            parts.size > 1 && parts.all { it.isImage } -> "${parts.size} photos"
            first.isImage -> "Photo"
            first.isGif -> "GIF"
            first.isVideo -> "Video"
            first.isAudio -> "Audio message"
            first.isCard -> "Contact card"
            else -> "File"
        }
    }

data class Card(val name: String, val phones: List<String>)

/** The name and numbers in a contact card, old style or new. Opening it properly is the contacts app's job. */
fun readCard(text: String): Card {
    // Long lines are continued on the next one, after "=" or before a space.
    val lines = text.replace("\r\n", "\n").replace(Regex("=\n(?==)"), "").replace(Regex("\n[ \t]"), "").lines()
    fun values(key: String) = lines.mapNotNull { line ->
        val head = line.substringBefore(':', "").substringAfter('.').uppercase()
        if (head.substringBefore(';') != key) return@mapNotNull null
        val raw = line.substringAfter(':').trim()
        (if ("QUOTED-PRINTABLE" in head) quotedPrintable(raw) else raw).takeIf { it.isNotBlank() }
    }
    fun plain(s: String) = s.replace("\\,", ",").replace("\\;", ";").replace("\\n", " ")
    // N is family;given;middle;prefix;suffix.
    val name = values("FN").firstOrNull() ?: values("N").firstOrNull()?.split(';')?.let { n -> listOfNotNull(n.getOrNull(3), n.getOrNull(1), n.getOrNull(2), n.getOrNull(0)).filter { it.isNotBlank() }.joinToString(" ") }
    return Card(name?.let(::plain).orEmpty().ifEmpty { values("ORG").firstOrNull()?.let { plain(it.trim(';')) } ?: "Contact card" }, values("TEL").map { it.removePrefix("tel:") })
}

private fun quotedPrintable(s: String): String {
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < s.length) {
        val code = if (s[i] == '=' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (code != null) { out.write(code); i += 3 } else { out.write(s[i].toString().toByteArray()); i++ }
    }
    return out.toString("UTF-8")
}
