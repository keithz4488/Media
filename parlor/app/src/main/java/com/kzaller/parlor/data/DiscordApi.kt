package com.kzaller.parlor.data

import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.text.DateFormat
import java.util.Collections
import java.util.Date

/** Discord said no: 401 is a wrong token, 403 a channel the bot may not see, 404 something that is gone. */
class Refused(val code: Int) : IOException("Discord answered $code")

/**
 * The only thing in Textris that goes online, and only to Discord. It can ask for things, and add or take back the
 * bot's own reactions; anything else is turned down here, writing messages included. Written
 * from https://github.com/discord/discord-api-docs.
 */
class DiscordApi(private val token: () -> String?, private val base: HttpUrl = "https://discord.com/api/v10/".toHttpUrl()) {
    private val test = base.takeIf { it.host != "discord.com" }

    private val lock = Interceptor { chain ->
        val r = chain.request()
        if (!harmless(r) || !(allowed(r.url) || (test != null && r.url.host == test.host))) throw IOException("Textris only reads and reacts, and only on Discord")
        chain.proceed(r)
    }

    /** Links to attachments work for a day. This swaps in a working one. */
    private val signer = Interceptor { chain ->
        val r = chain.request()
        val url = r.url
        val from = url.fragment?.split('/')
        if (from?.size != 2 || url.pathSegments.first() != "attachments") return@Interceptor chain.proceed(r)
        val signature = synchronized(signing) {
            working(url) ?: run {
                runCatching { runBlocking { messages(from[0], "around=${from[1]}&limit=50") } }
                working(url)
            }
        }
        val signedUrl = url.newBuilder().encodedQuery(listOfNotNull(url.encodedQuery, signature).joinToString("&").ifEmpty { null }).fragment(null).build()
        chain.proceed(r.newBuilder().url(signedUrl).build())
    }

    // Followed anywhere else, a redirect would leave Discord.
    val http: OkHttpClient = OkHttpClient.Builder().addInterceptor(signer).addInterceptor(lock).followRedirects(false).build()

    private val signed: MutableMap<String, String> = Collections.synchronizedMap(object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 3000
    })

    private fun working(url: HttpUrl): String? = signed[url.encodedPath]?.takeIf { query ->
        val until = query.split('&').firstOrNull { it.startsWith("ex=") }?.drop(3)?.toLongOrNull(16) ?: return@takeIf true
        until * 1000 > System.currentTimeMillis() + 60_000
    }

    private val signing = Any()
    private val turn = Mutex()

    /** One question at a time, at the pace Discord asks for. */
    suspend fun get(path: String): String = call("GET", path)

    /** [emoji] is the character itself, or name:id for one of a server's own. */
    suspend fun react(channel: String, message: String, emoji: String, on: Boolean) {
        call(if (on) "PUT" else "DELETE", "channels/$channel/messages/$message/reactions/${URLEncoder.encode(emoji, "UTF-8")}/@me")
    }

    private suspend fun call(method: String, path: String): String = withContext(Dispatchers.IO) {
        turn.withLock {
            var tries = 0
            while (true) {
                val request = Request.Builder().url(base.resolve(path)!!)
                    .method(method, if (method == "PUT") ByteArray(0).toRequestBody() else null)
                    .header("User-Agent", "DiscordBot (private, 1.0)").header("Authorization", "Bot ${token().orEmpty()}").build()
                val wait = http.newCall(request).execute().use { r ->
                    val body = r.body!!.string()
                    if (r.isSuccessful) {
                        if (r.header("X-RateLimit-Remaining") == "0") delay(seconds(r.header("X-RateLimit-Reset-After")).coerceAtMost(10_000))
                        return@withContext body
                    }
                    if (++tries > 4 || (r.code != 429 && r.code < 500)) throw Refused(r.code)
                    if (r.code == 429) seconds(runCatching { JSONObject(body).getString("retry_after") }.getOrNull() ?: r.header("Retry-After")) else 1000L * tries
                }
                delay(wait.coerceIn(250, 60_000))
            }
            @Suppress("UNREACHABLE_CODE") error("")
        }
    }

    private fun seconds(s: String?) = ((s?.toDoubleOrNull() ?: 1.0) * 1000).toLong() + 50

    suspend fun messages(channel: String, query: String): List<JSONObject> = JSONArray(get("channels/$channel/messages?$query")).objects().onEach(::note)

    /** Remembers the links in a message while they work. */
    fun note(m: JSONObject) {
        for (a in m.optJSONArray("attachments").objects()) {
            val url = a.text("url")?.toHttpUrlOrNull() ?: continue
            url.encodedQuery?.let { signed[url.encodedPath] = it }
        }
    }

    /** Saves what is at [address] to [to]. */
    suspend fun download(address: String, to: File) = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(address).build()).execute().use { r ->
            if (!r.isSuccessful) throw Refused(r.code)
            to.outputStream().use { r.body!!.byteStream().copyTo(it) }
        }
    }

    companion object {
        private val reaction = Regex(".*/channels/\\d+/messages/\\d+/reactions/[^/]+/@me")
        private fun harmless(r: Request) = r.method == "GET" || (r.method in setOf("PUT", "DELETE") && reaction.matches(r.url.encodedPath))

        private val hosts = listOf("discord.com", "discord.gg", "discordapp.com", "discordapp.net")
        fun allowed(url: HttpUrl) = url.isHttps && hosts.any { url.host == it || url.host.endsWith(".$it") }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }

/** A message on Discord, put the way Textris keeps them. */
data class Said(val id: String, val author: String, val sender: String, val text: String, val media: List<Part>, val reactions: String?) {
    val at get() = timeOf(id)
    val key get() = keyOf(id)

    companion object {
        /** The same key an export file gives the message, so that it is never here twice. */
        fun keyOf(id: String) = "file:discord:$id"
        fun idOf(key: String?) = key?.takeIf { it.startsWith("file:discord:") }?.substringAfterLast(':')
        /** Discord's ids begin with the time. */
        fun timeOf(id: String) = (id.toLong() shr 22) + 1_420_070_400_000
    }
}

private val mention = Regex("<@!?(\\d+)>|<@&(\\d+)>|<#(\\d+)>|<a?(:\\w+:)\\d+>|<t:(-?\\d+)(?::\\w)?>")

/** [names] holds the server's channels and roles by id. Null for the notes Discord itself leaves, such as "pinned a message". */
fun readDiscord(m: JSONObject, channel: String, names: Map<String, String>): Said? {
    val author = m.optJSONObject("author") ?: return null
    val id = m.text("id") ?: return null
    fun nameOf(u: JSONObject) = u.text("global_name") ?: u.text("username") ?: "Someone"
    fun plain(from: JSONObject): String {
        val people = from.optJSONArray("mentions").objects().associate { it.text("id") to nameOf(it) }
        return mention.replace(from.text("content").orEmpty()) { r ->
            val (person, role, room, emoji, time) = r.destructured
            when {
                person.isNotEmpty() -> "@" + (people[person] ?: "someone")
                role.isNotEmpty() -> "@" + (names[role] ?: "role")
                room.isNotEmpty() -> (names[room] ?: "#channel")
                emoji.isNotEmpty() -> emoji
                else -> time.toLongOrNull()?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it * 1000)) } ?: r.value
            }
        }.trim()
    }

    // A forwarded message arrives inside the one that forwards it.
    val body = m.optJSONArray("message_snapshots").objects().firstOrNull()?.optJSONObject("message") ?: m
    val media = mutableListOf<Part>()
    var text = plain(body)
    for (a in body.optJSONArray("attachments").objects()) {
        val url = a.text("url")?.toHttpUrlOrNull() ?: continue
        val type = a.text("content_type")?.substringBefore(';')?.trim()
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(a.text("filename").orEmpty().substringAfterLast('.').lowercase()) ?: "application/octet-stream"
        media += Part(type, url.newBuilder().query(null).fragment("$channel/$id").build().toString())
    }
    fun proxied(o: JSONObject?) = o?.text("proxy_url")?.toHttpUrlOrNull()?.takeIf(DiscordApi::allowed)?.toString()
    for (e in body.optJSONArray("embeds").objects()) {
        val film = if (e.text("type") == "gifv") proxied(e.optJSONObject("video")) else null
        val still = when (e.text("type")) {
            "gifv", "image" -> proxied(e.optJSONObject("thumbnail")) ?: proxied(e.optJSONObject("image"))
            "rich" -> proxied(e.optJSONObject("image"))
            else -> null
        }
        if (film != null) media += Part(GIF, film) else if (still != null) media += Part("image/*", still)
        // The link is only how the picture got there.
        if ((film ?: still) != null && text == e.text("url")) text = ""
        if (text.isEmpty() && media.isEmpty()) text = listOfNotNull(e.text("title"), e.text("description")).joinToString("\n")
    }
    for (s in body.optJSONArray("sticker_items").objects()) when (s.optInt("format_type")) {
        1, 2 -> media += Part("image/*", "https://cdn.discordapp.com/stickers/${s.text("id")}.png")
        4 -> media += Part("image/gif", "https://media.discordapp.net/stickers/${s.text("id")}.gif")
        else -> if (text.isEmpty()) text = ":${s.text("name")}:"
    }
    when (val type = m.optInt("type")) {
        0, 20, 23 -> {}
        19 -> m.optJSONObject("referenced_message")?.let { to ->
            val about = readDiscord(to, channel, names) ?: return@let
            if (text.isNotEmpty()) text = Replies.write(text, Message(conversationId = "", text = about.text, at = 0, media = about.media.packed()))
        }
        7 -> text = "joined the server"
        else -> if (type in 8..11) text = "boosted the server" else return null
    }
    if (text.isEmpty() && media.isEmpty()) return null
    val reactions = m.optJSONArray("reactions").objects().map { r -> Tally(emojiOf(r.optJSONObject("emoji")), r.optInt("count"), r.optBoolean("me")) }
    return Said(id, author.text("id").orEmpty(), nameOf(author), text, media, reactions.packed())
}

internal fun emojiOf(e: JSONObject?): String {
    val name = e?.text("name") ?: return "\u2753"
    return e.text("id")?.let { ":$name:$it" } ?: name
}

/** Discord counts reactions rather than saying whose they are. One of a server's own emoji is ":name:id". */
data class Tally(val emoji: String, val count: Int, val mine: Boolean) {
    val shown get() = if (emoji.length > 2 && emoji.startsWith(":")) emoji.substringBeforeLast(':') + ":" else emoji
}

/** A red heart can come with or without a mark that says "in colour". */
internal fun sameEmoji(a: String, b: String) = a.replace("\uFE0F", "") == b.replace("\uFE0F", "")

@JvmName("packedTallies")
fun List<Tally>.packed(): String? = filter { it.count > 0 }.takeIf { it.isNotEmpty() }?.joinToString("\n") { "${it.count}${if (it.mine) "+" else ""} ${it.emoji}" }

val Message.tallies: List<Tally>
    get() = reactions?.lines()?.mapNotNull { line ->
        val (n, emoji) = line.split(' ', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        n.removeSuffix("+").toIntOrNull()?.let { Tally(emoji, it, n.endsWith("+")) }
    }.orEmpty()
