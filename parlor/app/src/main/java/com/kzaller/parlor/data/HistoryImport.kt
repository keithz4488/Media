package com.kzaller.parlor.data

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

sealed interface ImportState {
    data object Idle : ImportState
    data class Running(val messages: Int) : ImportState
    data class Done(val chats: Int, val messages: Int, val skipped: Int, val oneSided: Boolean, val unknownMe: Boolean) : ImportState
    data class Failed(val why: String) : ImportState
}

/**
 * Reads the history files Messenger and Discord let you download, zipped or not. Nothing leaves the phone.
 *
 * Every file is read twice: who and where first (Facebook puts a chat's title after its messages, and
 * which person is you only shows across chats), then the messages, a few hundred at a time.
 */
class HistoryImport(private val context: Context, private val store: MessageStore, private val prefs: Prefs) {
    private val dao = store.dao
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state

    enum class Kind(val source: Source) {
        /** Facebook's "export your information". */ FACEBOOK(Source.MESSENGER),
        /** Messenger's own download of encrypted chats. */ ENCRYPTED(Source.MESSENGER),
        /** Discord's data package: only what you wrote yourself. */ PACKAGE(Source.DISCORD),
        /** A channel saved as JSON by DiscordChatExporter. */ EXPORTER(Source.DISCORD),
    }

    private class Head(val kind: Kind, val key: String, val title: String, val group: Boolean, val people: Set<String>, val names: Map<String, String> = emptyMap())
    private class Line(val who: String, val name: String?, val text: String, val at: Long, val id: String? = null)

    suspend fun import(files: List<Uri>) {
        if (_state.value is ImportState.Running || files.isEmpty()) return
        _state.value = ImportState.Running(0)
        _state.value = try {
            withContext(Dispatchers.IO) { run(files.map { uri -> { context.contentResolver.openInputStream(uri) ?: throw IOException("No stream") } }) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Parlor", "Import stopped", e)
            ImportState.Failed("That file could not be read all the way through. Download it again and retry; messages already brought in will not double up.")
        }
    }

    fun dismiss() {
        if (_state.value !is ImportState.Running) _state.value = ImportState.Idle
    }

    internal suspend fun run(files: List<() -> InputStream>): ImportState {
        val heads = HashMap<String, Head>()
        val names = HashMap<String, String>()
        var discordMe: String? = null
        val unreadable = each(files) { place, name, input ->
            when {
                name.endsWith("messages/index.json") -> names += reader(input).strings()
                name.endsWith("account/user.json") -> discordMe = reader(input).strings()["id"]
                else -> head(name, input)?.let { heads[place] = it }
            }
        }
        // Discord's package keeps a chat's description and its messages in two files next to each other.
        for ((place, h) in heads.toMap()) if (h.kind == Kind.PACKAGE) {
            heads.remove(place)
            val title = (names[h.key] ?: h.title).removePrefix("Direct Message with ").substringBeforeLast('#').trim()
            if (title.isNotEmpty() && title != "None" && title != "Unknown channel") {
                heads[place.replace("channel.json", "messages.json")] = Head(h.kind, h.key, title, h.group, h.people)
            }
        }
        if (heads.isEmpty()) return ImportState.Failed(
            "No chats found in there. Messenger exports need to be in JSON format, not HTML.",
        )

        val facebookMe = meOnFacebook(heads.values.filter { it.kind.source == Source.MESSENGER }) ?: prefs.me(Source.MESSENGER)
        val exporterMe = discordMe ?: meOnDiscord(heads.values.filter { it.kind == Kind.EXPORTER }) ?: prefs.me(Source.DISCORD)
        facebookMe?.let { prefs.setMe(Source.MESSENGER, it) }
        exporterMe?.let { prefs.setMe(Source.DISCORD, it) }

        val shared = heads.values.groupBy { Triple(it.kind, it.title, null) }.filterValues { all -> all.map { it.key }.toSet().size > 1 }.keys
        val targets = HashMap<String, String>()
        var added = 0
        var unknownMe = false
        val skipped = each(files) { place, _, input ->
            val h = heads[place] ?: return@each
            val me = when (h.kind) {
                Kind.PACKAGE -> ""
                Kind.EXPORTER -> exporterMe
                else -> facebookMe?.takeIf { it in h.people }
            }
            if (me == null) {
                unknownMe = true
                return@each
            }
            val target = targets.getOrPut("${h.kind}/${h.key}") {
                store.transaction { conversationFor(h, unique = Triple(h.kind, h.title, null) !in shared) }
            }
            val batch = ArrayList<Line>()
            suspend fun flush() {
                added += save(target, h, me, batch)
                batch.clear()
                _state.value = ImportState.Running(added)
            }
            lines(h, input) {
                batch += it
                if (batch.size >= 400) flush()
            }
            flush()
        }
        return ImportState.Done(targets.size, added, unreadable + skipped, heads.values.any { it.kind == Kind.PACKAGE }, unknownMe)
    }

    private suspend fun save(target: String, h: Head, me: String, batch: List<Line>): Int = store.transaction {
        batch.count { l ->
            val mine = l.who == me
            val key = "file:" + (l.id?.let { "discord:$it" } ?: digest(h.title, l.at.toString(), l.who, l.text))
            store.ingest(
                Message(
                    conversationId = target, sender = if (mine) null else l.name ?: l.who, text = l.text, at = l.at, fromMe = mine,
                    delivery = if (mine) Delivery.SENT else Delivery.RECEIVED, providerKey = key,
                ),
            )
        }
    }

    private suspend fun conversationFor(h: Head, unique: Boolean): String {
        val source = h.kind.source
        val own = "$source:import:${h.kind}:"
        val c = dao.conversation("$source:chat:${h.key}")
            ?: dao.conversation(own + h.key)
            // The same name in the same kind of file is a different person, so only join across kinds.
            ?: dao.byTitle(source, h.title).singleOrNull()?.takeIf { unique && !it.id.startsWith(own) }
            ?: Conversation(own + h.key, source, h.title, h.group).also { dao.insert(it) }
        // Old messages are not news: only what was already waiting stays unread.
        dao.readUpTo(c.id, dao.oldestUnread(c.id)?.minus(1) ?: System.currentTimeMillis())
        return c.id
    }

    /** You are whoever is in a two-person chat and is not the person it is named after. */
    private fun meOnFacebook(heads: List<Head>): String? {
        val votes = heads.filter { it.people.size == 2 && it.title in it.people }.groupingBy { h -> h.people.first { it != h.title } }.eachCount()
        votes.maxByOrNull { it.value }?.let { return it.key }
        // Failing that, whoever turns up in every chat, if that is only one person.
        return heads.map { it.people }.reduceOrNull { a, b -> a intersect b }?.singleOrNull()
    }

    private fun meOnDiscord(heads: List<Head>): String? = heads.filter { !it.group }
        .mapNotNull { h -> h.people.filter { h.names[it] != h.title }.singleOrNull() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    /** Runs [use] on each JSON file, looking inside zips. Returns how many could not be read. */
    private suspend fun each(files: List<() -> InputStream>, use: suspend (place: String, name: String, input: InputStream) -> Unit): Int {
        var bad = 0
        suspend fun one(place: String, name: String, input: InputStream) = try {
            use(place, name, input)
        } catch (e: Exception) {
            // One damaged chat should not cost you the rest. A failing disk or download should stop it.
            if (e is CancellationException || e !is android.util.MalformedJsonException && e !is IllegalStateException && e !is java.time.DateTimeException && e !is NumberFormatException && e !is java.io.EOFException) throw e
            Log.w("Parlor", "Skipped a file in an export", e)
            bad++
            Unit
        }
        files.forEachIndexed { i, open ->
            PushbackInputStream(open().buffered(), 2).use { raw ->
                val a = raw.read()
                val b = raw.read()
                if (b >= 0) raw.unread(b)
                if (a >= 0) raw.unread(a)
                if (a == 'P'.code && b == 'K'.code) {
                    val zip = ZipInputStream(raw)
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name.lowercase().replace('\\', '/')
                        // Strangers' requests, and Instagram's identically shaped files, are not your Messenger chats.
                        if (!entry.isDirectory && name.endsWith(".json") && listOf("message_requests/", "filtered_threads/", "instagram").none { it in name }) {
                            one("$i/$name", name, object : FilterInputStream(zip) { override fun close() {} })
                        }
                    }
                } else one("$i/", "", raw)
            }
        }
        return bad
    }

    private fun reader(input: InputStream) = JsonReader(input.reader())

    private fun head(name: String, input: InputStream): Head? {
        val r = reader(input)
        if (r.peek() != JsonToken.BEGIN_OBJECT) return null
        if (name.endsWith("/channel.json")) {
            var id: String? = null
            var title = ""
            var type = ""
            var server = false
            r.fields { when (it) { "id" -> id = r.text(); "name" -> title = r.text().orEmpty(); "type" -> type = r.text().orEmpty(); "guild" -> { server = true; r.skipValue() } else -> r.skipValue() } }
            // Half of a busy server channel makes no sense on its own; direct chats still do.
            return id?.takeIf { !server }?.let { Head(Kind.PACKAGE, it, title, type == "3" || type == "GROUP_DM", emptySet()) }
        }
        val people = LinkedHashSet<String>()
        val names = HashMap<String, String>()
        var title: String? = null
        var threadName: String? = null
        var path: String? = null
        var channel: Map<String, String> = emptyMap()
        var guild: Map<String, String> = emptyMap()
        var hasMessages = false
        r.fields { field ->
            when (field) {
                "participants" -> r.items {
                    if (r.peek() == JsonToken.BEGIN_OBJECT) r.fields { if (it == "name") r.text()?.let { n -> people += fix(n) } else r.skipValue() }
                    else r.text()?.let { people += fix(it) }
                }
                "title" -> title = r.text()?.let(::fix)
                "threadName" -> threadName = r.text()?.let(::fix)
                "thread_path" -> path = r.text()
                "guild" -> guild = r.strings()
                "channel" -> channel = r.strings()
                "messages" -> {
                    hasMessages = true
                    // Only Discord's files leave the people to be found in the messages.
                    if (channel.isEmpty()) r.skipValue() else r.items {
                        r.fields { f ->
                            if (f == "author") r.strings().let { a -> a["id"]?.let { id -> people += id; names[id] = a["nickname"] ?: a["name"].orEmpty() } }
                            else r.skipValue()
                        }
                    }
                }
                else -> r.skipValue()
            }
        }
        if (!hasMessages) return null
        val id = channel["id"]
        if (id != null) {
            val direct = channel["type"] == "DirectTextChat"
            val room = channel["name"] ?: return null
            val server = guild["name"].takeIf { channel["type"]?.startsWith("Direct") != true }
            return Head(Kind.EXPORTER, id, if (server != null) "#$room ($server)" else room, !direct, people, names)
        }
        if (people.isEmpty()) return null
        val encrypted = threadName
        if (encrypted != null) return Head(Kind.ENCRYPTED, encrypted, encrypted.replace(Regex("_\\d+$"), ""), people.size > 2, people)
        val t = title?.takeIf { it.isNotBlank() } ?: return null
        return Head(Kind.FACEBOOK, path?.substringAfterLast('/') ?: t, t, people.size > 2, people)
    }

    private suspend fun lines(h: Head, input: InputStream, take: suspend (Line) -> Unit) {
        val r = reader(input)
        if (h.kind == Kind.PACKAGE) {
            r.items { message(h, r)?.let { take(it) } }
            return
        }
        r.fields { if (it == "messages") r.items { message(h, r)?.let { m -> take(m) } } else r.skipValue() }
    }

    private fun message(h: Head, r: JsonReader): Line? {
        var who = ""
        var name: String? = null
        var text = ""
        var at = 0L
        var id: String? = null
        var media: String? = null
        var keep = true
        r.fields { f ->
            when (f) {
                "sender_name", "senderName" -> who = fix(r.text().orEmpty())
                "content" -> text = r.text().orEmpty().let { if (h.kind == Kind.FACEBOOK) fix(it) else it }
                "text" -> text = fix(r.text().orEmpty())
                "Contents" -> text = r.text().orEmpty()
                "timestamp_ms" -> at = r.text()?.toLong() ?: 0
                "timestamp", "Timestamp" -> at = r.text()?.let(::time) ?: 0
                "id", "ID" -> id = r.text()
                "isUnsent", "is_unsent" -> if (r.text() == "true") keep = false
                // Joins, pins and calls are not messages.
                "type" -> r.text().let { if (h.kind == Kind.EXPORTER && it != "Default" && it != "Reply") keep = false }
                "author" -> r.strings().let { a -> who = a["id"].orEmpty(); name = a["nickname"] ?: a["name"] }
                "photos" -> media = r.some("Photo") ?: media
                "gifs" -> media = r.some("GIF") ?: media
                "videos" -> media = r.some("Video") ?: media
                "audio_files" -> media = r.some("Voice message") ?: media
                "files" -> media = r.some("File") ?: media
                "sticker" -> { r.skipValue(); media = "Sticker" }
                "attachments", "media" -> media = r.some("Attachment") ?: media
                "Attachments" -> if (!r.text().isNullOrBlank()) media = "Attachment"
                else -> r.skipValue()
            }
        }
        val body = text.ifBlank { media?.let { "[$it]" } ?: "" }
        if (!keep || at <= 0 || body.isBlank()) return null
        return Line(who, name, body, at, id.takeIf { h.kind.source == Source.DISCORD })
    }

    private fun time(s: String): Long {
        s.toLongOrNull()?.let { return it }
        val iso = s.trim().replaceFirst(' ', 'T')
        // Discord writes UTC without saying so.
        return if (iso.endsWith("Z") || Regex("[+-]\\d\\d:\\d\\d$").containsMatchIn(iso)) OffsetDateTime.parse(iso).toInstant().toEpochMilli()
        else LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC).toEpochMilli()
    }

    private fun digest(vararg parts: String) = MessageDigest.getInstance("SHA-256")
        .digest(parts.joinToString("\u0000").toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    companion object {
        private val latin: Charset = Charsets.ISO_8859_1

        /** Facebook writes each byte of an accent or emoji as its own letter; put them back together. */
        internal fun fix(s: String): String {
            if (s.all { it.code < 0x80 } || s.any { it.code > 0xFF }) return s
            return try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(s.toByteArray(latin))).toString()
            } catch (e: CharacterCodingException) {
                s
            }
        }
    }
}

private inline fun JsonReader.fields(each: (String) -> Unit) {
    beginObject()
    while (hasNext()) each(nextName())
    endObject()
}

private inline fun JsonReader.items(each: () -> Unit) {
    beginArray()
    while (hasNext()) each()
    endArray()
}

/** A plain value as text, or null for anything else. */
private fun JsonReader.text(): String? = when (peek()) {
    JsonToken.STRING, JsonToken.NUMBER -> nextString()
    JsonToken.BOOLEAN -> nextBoolean().toString()
    else -> { skipValue(); null }
}

private fun JsonReader.strings(): Map<String, String> {
    val out = HashMap<String, String>()
    if (peek() != JsonToken.BEGIN_OBJECT) { skipValue(); return out }
    fields { name -> text()?.let { out[name] = it } }
    return out
}

/** [label] if the list here has anything in it. */
private fun JsonReader.some(label: String): String? {
    if (peek() != JsonToken.BEGIN_ARRAY) { skipValue(); return null }
    var any = false
    items { any = true; skipValue() }
    return label.takeIf { any }
}
