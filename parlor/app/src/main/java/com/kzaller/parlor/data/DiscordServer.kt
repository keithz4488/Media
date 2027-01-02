package com.kzaller.parlor.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

data class Room(val id: String, val name: String, val on: Boolean = true, /** False where the bot has not been let in. */ val open: Boolean = true)

data class DiscordState(
    val connected: Boolean = false,
    val busy: Boolean = false,
    /** Discord's page for adding the bot to a server, asking only to see channels and read their history. */
    val invite: String? = null,
    val servers: List<Pair<String, String>> = emptyList(),
    val server: Pair<String, String>? = null,
    val rooms: List<Room> = emptyList(),
    /** False when the bot gets its messages with the words left out. */
    val canRead: Boolean = true,
    /** Whether the bot has been allowed to add reactions. */
    val canReact: Boolean = false,
    val live: Boolean = false,
    val problem: String? = null,
    /** Whether the rest of Discord, other servers and direct messages alike, is left out of Textris. */
    val only: Boolean = true,
    /** Channels switched off, and the threads in them. */
    val hidden: Set<String> = emptySet(),
) {
    fun shows(c: Conversation) = c.source != Source.DISCORD || if (c.channel == null) !only || server == null else c.channel !in hidden
}

/**
 * One Discord server, read by your own bot: history, pictures, edits and reactions, and new messages as they are
 * written while Textris is open. It can add a reaction when you ask it to, and never writes. What you send goes out through Discord's own app, as you.
 */
class DiscordServer(
    context: Context, private val store: MessageStore, private val prefs: Prefs, private val scope: CoroutineScope,
    private val secrets: Secrets = Secrets(context), private val make: (() -> String?) -> DiscordApi = { DiscordApi(it) },
) {
    private val dao = store.dao
    private val kept = context.getSharedPreferences("discord", Context.MODE_PRIVATE)
    @Volatile private var token: String? = secrets.token
    val api by lazy { make { token } }

    private val _state = MutableStateFlow(
        DiscordState(connected = token != null, server = kept.getString("server", null)?.let { it to kept.getString("serverName", "").orEmpty() },
            only = kept.getBoolean("only", true), hidden = kept.getStringSet("off", null).orEmpty()),
    )
    val state: StateFlow<DiscordState> = _state

    /** Whoever made the bot, which is you. */
    private val me get() = prefs.me(Source.DISCORD)

    /** One job at a time, so the same page is not saved twice over. */
    private val one = Mutex()

    private data class Info(val name: String, /** Whose switch it follows: a thread's is its channel's. */ val under: String, val newest: String?)
    private var rooms = emptyMap<String, Info>()
    private var names = emptyMap<String, String>()
    private var off: Set<String>
        get() = kept.getStringSet("off", null).orEmpty()
        set(v) = kept.edit { putStringSet("off", v) }
    private val shut = HashSet<String>()
    private val ended = HashSet<String>()

    fun connect(typed: String) = scope.launch {
        val new = typed.trim().removePrefix("Bot ").trim()
        if (new.isEmpty()) return@launch
        token = new
        _state.value = DiscordState(busy = true, only = state.value.only)
        val fine = try {
            look()
            true
        } catch (e: IOException) {
            _state.value = DiscordState(problem = if (e is Refused && e.code == 401) "Discord does not know that token. Copy it again from the Bot page." else why(e))
            false
        }
        if (!fine) { token = null; return@launch }
        runCatching { secrets.token = new }.onFailure { Log.w("Parlor", "Could not keep the token", it) }
        if (visible) live(true)
    }

    fun disconnect() = scope.launch {
        live(false, now = true)
        one.withLock {
            token = null
            secrets.token = null
            kept.edit { clear() }
            rooms = emptyMap()
            shut.clear(); ended.clear()
            _state.value = DiscordState()
        }
    }

    /** Checks again, such as on the way back from adding the bot. */
    fun check() = scope.launch {
        if (token == null) return@launch
        _state.update { it.copy(busy = true, problem = null) }
        try {
            look()
            if (visible) live(true)
        } catch (e: IOException) {
            _state.update { it.copy(busy = false, problem = why(e)) }
        }
    }

    fun choose(server: String) = scope.launch {
        live(false, now = true)
        kept.edit { putString("server", server); remove("off") }
        check()
    }

    fun setRoom(id: String, on: Boolean) = scope.launch { switch(setOf(id), on) }
    fun setRooms(on: Boolean) = scope.launch { switch(rooms.values.mapTo(HashSet()) { it.under }, on) }

    private suspend fun switch(ids: Set<String>, on: Boolean) {
        off = if (on) off - ids else off + ids
        showRooms()
        if (on) for ((room, info) in rooms) if (info.under in ids) {
            dao.byChannel(room)?.let { dao.setArchived(it.id, false) }
            if (info.newest != null && room !in shut) attempt { catchUp(room) }
        }
    }

    fun setOnly(on: Boolean) {
        kept.edit { putBoolean("only", on) }
        _state.update { it.copy(only = on) }
    }

    /** Which channel one of Discord's notifications is about. They are titled "Server #channel". */
    private fun roomOf(chatKey: String, title: String): String? {
        rooms.keys.firstOrNull { it in chatKey }?.let { return it }
        val server = state.value.server?.second?.ifEmpty { null } ?: return null
        return rooms.entries.singleOrNull { same(title, "$server ${it.value.name}") }?.key
    }

    private fun same(a: String, b: String) = a.filterNot(Char::isWhitespace).equals(b.filterNot(Char::isWhitespace), ignoreCase = true)

    /** Whether a notification belongs in Textris. [known] is the chat it would go to, if there is one. */
    fun wants(chatKey: String, title: String, known: Conversation?): Boolean {
        val s = state.value
        if (token == null || s.server == null) return true
        val room = known?.channel ?: roomOf(chatKey, title)
        if (room != null) return room !in s.hidden
        // The channels may not have been fetched yet; the server's name is enough to go by.
        return !s.only || (s.server.second.isNotEmpty() && title.trim().startsWith(s.server.second, ignoreCase = true))
    }

    /** Makes one chat of what notifications and the bot each have of a channel. */
    suspend fun tie(c: Conversation, chatKey: String): Conversation = if (c.channel != null || token == null) c else store.transaction {
        val room = roomOf(chatKey, c.title) ?: return@transaction c
        dao.byChannel(room)?.let { return@transaction store.join(it, c) }
        c.copy(channel = room, title = rooms.getValue(room).name, isGroup = true).also { dao.update(it) }
    }

    private fun why(e: IOException) = when ((e as? Refused)?.code) {
        401 -> "Discord no longer accepts this token. Disconnect, then paste a new one."
        null -> "Could not reach Discord. Check your connection and try again."
        else -> "Discord answered with an error. Try again in a minute."
    }

    private suspend fun look() = one.withLock {
        val app = JSONObject(api.get("applications/@me"))
        val flags = app.optLong("flags")
        val owner = app.optJSONObject("team")?.text("owner_user_id") ?: app.optJSONObject("owner")?.text("id")
        if (owner != null) prefs.setMe(Source.DISCORD, owner)
        app.optJSONObject("bot")?.text("id")?.let { bot -> kept.edit { putString("bot", bot) } }
        val guilds = JSONArray(api.get("users/@me/guilds")).objects()
        val servers = guilds.map { it.getString("id") to it.text("name").orEmpty() }
        val chosen = kept.getString("server", null).let { was -> servers.firstOrNull { it.first == was } } ?: servers.singleOrNull()
        // Add Reactions, or Administrator, which covers it.
        val may = (guilds.firstOrNull { it.text("id") == chosen?.first }?.text("permissions")?.toLongOrNull() ?: 0) and (64L or 8L) != 0L
        kept.edit { putString("server", chosen?.first); putString("serverName", chosen?.second) }
        _state.update {
            it.copy(
                connected = true, busy = chosen != null, servers = servers, server = chosen, problem = null, canRead = flags and (3L shl 18) != 0L, canReact = may,
                invite = "https://discord.com/oauth2/authorize?client_id=${app.getString("id")}&scope=bot&permissions=66624" + chosen?.let { "&guild_id=${it.first}&disable_guild_select=true" }.orEmpty(),
            )
        }
        if (chosen != null) {
            loadRooms(chosen.first)
            // From before the bot was here.
            for (c in dao.recent()) if (c.source == Source.DISCORD && c.channel == null) tie(c, c.id)
            _state.update { it.copy(busy = false) }
        }
    }

    private suspend fun loadRooms(server: String) {
        val all = JSONArray(api.get("guilds/$server/channels")).objects()
        val threads = JSONObject(api.get("guilds/$server/threads/active")).optJSONArray("threads").objects()
        val roles = JSONObject(api.get("guilds/$server")).optJSONArray("roles").objects()
        // Text, voice (which has a chat of its own), announcements, forums and media.
        val places = all.filter { it.optInt("type") in setOf(0, 2, 5, 15, 16) }.sortedBy { it.optInt("position") }
        val found = LinkedHashMap<String, Info>()
        for (c in places) c.getString("id").let { found[it] = Info("#" + c.text("name"), it, c.text("last_message_id").takeIf { _ -> c.optInt("type") < 15 }) }
        for (t in threads) {
            val under = t.text("parent_id") ?: continue
            found[t.getString("id")] = Info("${t.text("name")} (${found[under]?.name ?: continue})", under, t.text("last_message_id"))
        }
        rooms = found
        names = found.mapValues { it.value.name } + roles.associate { it.getString("id") to it.text("name").orEmpty().removePrefix("@") }
        showRooms()
    }

    private fun showRooms() = _state.update { s -> s.copy(rooms = rooms.filter { it.key == it.value.under }.map { (id, r) -> Room(id, r.name, id !in off, id !in shut) }, hidden = off + rooms.filterValues { it.under in off }.keys) }

    private fun on(channel: String) = rooms[channel]?.let { it.under !in off } == true

    /** Quietly: the next try is never far away. */
    private suspend fun attempt(work: suspend () -> Unit) = try {
        work()
    } catch (e: IOException) {
        Log.w("Parlor", "Discord: ${e.message}")
    }

    /** Fetches whatever was written since last time, however that was. Returns quickly if Discord cannot be reached. */
    suspend fun catchUp(channel: String) {
        if (token == null) return
        one.withLock {
            val known = dao.byChannel(channel)?.let { dao.newestFrom(it.id) }?.let { Said.idOf(it) }?.toLong()
            var before: String? = null
            for (page in 1..5) {
                val asked = System.currentTimeMillis()
                val got = try {
                    api.messages(channel, "limit=100" + before?.let { "&before=$it" }.orEmpty())
                } catch (e: Refused) {
                    if (e.code == 403 && shut.add(channel)) showRooms()
                    throw e
                }
                if (shut.remove(channel)) showRooms()
                save(channel, got, upTo = if (before == null) asked - 5_000 else null)
                before = got.lastOrNull()?.text("id") ?: break
                if (got.size < 100 || known == null || before.toLong() <= known) break
            }
        }
    }

    /** The chat was opened: pick up edits and reactions too. */
    suspend fun refresh(conversation: String) {
        val channel = dao.conversation(conversation)?.channel ?: return
        attempt { catchUp(channel) }
    }

    /** Goes further back than what is here. */
    suspend fun older(conversation: String) {
        if (token == null) return
        val channel = dao.conversation(conversation)?.channel ?: return
        attempt {
            one.withLock {
                if (channel in ended) return@withLock
                val first = dao.oldestFrom(conversation)?.let { Said.idOf(it) } ?: return@withLock
                val got = api.messages(channel, "limit=100&before=$first")
                if (got.size < 100) ended += channel
                save(channel, got)
            }
        }
    }

    /** [got] is an unbroken run of messages, newest first, so any of ours missing from it has been deleted. */
    private suspend fun save(channel: String, got: List<JSONObject>, upTo: Long? = null, unbroken: Boolean = true) {
        val said = got.mapNotNull { readDiscord(it, channel, names) }.sortedBy { it.id.toLong() }
        if (got.isEmpty()) return
        store.transaction {
            var c = if (said.isEmpty()) dao.byChannel(channel) ?: return@transaction else conversationFor(channel)
            for (s in said) {
                val mine = s.author == me
                val fresh = Message(
                    conversationId = c.id, sender = if (mine) null else s.sender, text = s.text, at = s.at, fromMe = mine, delivery = if (mine) Delivery.SENT else Delivery.RECEIVED,
                    attachment = s.media.firstOrNull { it.isImage }?.uri, media = s.media.packed(), providerKey = s.key, reactions = s.reactions,
                )
                val here = dao.byProviderKey(s.key)
                if (here == null) c = joined(c, channel, s)
                val same = here ?: store.sameOnDiscord(c.id, mine, s.text, s.at, fromNotification = false)
                if (same == null) store.ingest(fresh.copy(conversationId = c.id))
                else if (!same.hidden) {
                    val now = same.copy(
                        conversationId = c.id, sender = fresh.sender, text = s.text, at = s.at, fromMe = mine, attachment = fresh.attachment, media = fresh.media, providerKey = s.key,
                        delivery = fresh.delivery, reactions = s.reactions.keepingMine(same),
                    )
                    if (now != same) dao.update(now)
                }
            }
            if (unbroken) {
                val ids = got.mapTo(HashSet()) { Said.keyOf(it.getString("id")) }
                val from = Said.timeOf(got.last().getString("id"))
                val to = upTo?.coerceAtLeast(Said.timeOf(got.first().getString("id"))) ?: Said.timeOf(got.first().getString("id"))
                for (m in dao.fromDiscord(c.id, from, to)) if (m.providerKey !in ids) dao.hide(m.id)
            }
            store.refreshLast(c.id)
        }
    }

    /** A list of messages does not say which reactions are yours. */
    private fun String?.keepingMine(was: Message): String? {
        val mine = was.tallies.filter { it.mine }.map { it.emoji }
        return if (mine.isEmpty() || this == null) this else was.copy(reactions = this).tallies.map { it.copy(mine = it.mine || it.emoji in mine) }.packed()
    }

    private suspend fun conversationFor(channel: String): Conversation {
        val title = rooms[channel]?.name
        val now = System.currentTimeMillis()
        val c = dao.byChannel(channel)
        if (c != null) return if (title == null || c.title == title) c else c.copy(title = title).also { dao.update(it) }
        // Discord's notifications and export files name a chat by the same id.
        val known = dao.discordNamed(channel)
        if (known != null) {
            dao.readUpTo(known.id, dao.oldestUnread(known.id)?.minus(1) ?: now)
            return dao.conversation(known.id)!!.copy(channel = channel, title = title ?: known.title, isGroup = true).also { dao.update(it) }
        }
        // History is not news.
        return Conversation("DISCORD:import:SERVER:$channel", Source.DISCORD, title ?: "#channel", isGroup = true, channel = channel, readAt = now).also { dao.insert(it) }
    }

    /** If notifications already keep this channel under another name, [s] gives it away, and the two become one. */
    private suspend fun joined(c: Conversation, channel: String, s: Said): Conversation {
        val name = rooms[channel]?.name?.removePrefix("#") ?: return c
        val words = MessageStore.plain(s.text)
        val other = dao.discordNotified(s.at - MessageStore.MATCH_WINDOW_MS, s.at + MessageStore.MATCH_WINDOW_MS)
            .filter { it.conversationId != c.id && words.isNotEmpty() && MessageStore.plain(it.text) == words }
            .mapNotNull { dao.conversation(it.conversationId) }.distinctBy { it.id }.singleOrNull { it.channel == null && name in it.title } ?: return c
        return store.join(c, other)
    }

    private var listening: Job? = null
    private var leaving: Job? = null
    @Volatile private var visible = false

    /** New messages come as they are written while Textris is on screen, and for a moment after. */
    @Synchronized
    fun live(on: Boolean, now: Boolean = false) {
        if (!now) visible = on
        leaving?.cancel()
        if (on) {
            if (token == null || Source.DISCORD !in prefs.sources.value || listening?.isActive == true) return
            listening = scope.launch { listen() }
        } else if (now) listening?.cancel()
        else leaving = scope.launch { delay(20_000); listening?.cancel() }
    }

    private suspend fun listen() {
        var wait = 1_000L
        try {
            while (true) {
                try {
                    if (rooms.isEmpty()) look()
                    val server = state.value.server?.first ?: return
                    val code = session(server) { wait = 1_000L }
                    if (code == 4004) return _state.update { it.copy(problem = why(Refused(401))) }
                    if (code == 4014) return _state.update { it.copy(canRead = false) }
                } catch (e: IOException) {
                    if (e is Refused && e.code == 401) return _state.update { it.copy(busy = false, problem = why(e)) }
                    Log.w("Parlor", "Discord: ${e.message}")
                }
                _state.update { it.copy(live = false, busy = false) }
                delay(wait + Random.nextLong(500))
                wait = (wait * 2).coerceAtMost(60_000)
            }
        } finally {
            _state.update { it.copy(live = false) }
        }
    }

    /** One connection, until it ends. Returns the code it was closed with. */
    private suspend fun session(server: String, ready: () -> Unit): Int = coroutineScope {
        val address = JSONObject(api.get("gateway")).getString("url").trimEnd('/')
        val events = Channel<JSONObject>(Channel.UNLIMITED)
        var code = 0
        val answered = AtomicBoolean(true)
        val socket = api.http.newWebSocket(
            Request.Builder().url("$address/?v=10&encoding=json").build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val e = JSONObject(text)
                    // Noted at once: the rest may be queued behind a long catching up.
                    if (e.optInt("op") == 11) answered.set(true) else events.trySend(e)
                }
                override fun onClosing(webSocket: WebSocket, c: Int, reason: String) { code = c; webSocket.close(1000, null); events.close() }
                override fun onClosed(webSocket: WebSocket, c: Int, reason: String) { code = c; events.close() }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { events.close() }
            },
        )
        var last: Int? = null
        fun beat() { answered.set(false); socket.send(JSONObject().put("op", 1).put("d", last ?: JSONObject.NULL).toString()) }
        var heart: Job? = null
        try {
            for (e in events) {
                if (!e.isNull("s")) last = e.getInt("s")
                when (e.getInt("op")) {
                    10 -> {
                        val every = e.getJSONObject("d").getLong("heartbeat_interval")
                        heart?.cancel()
                        heart = launch {
                            delay((every * Random.nextDouble()).toLong())
                            while (true) {
                                // No answer to the last one: the line is dead.
                                if (!answered.get()) { events.close(); break }
                                beat()
                                delay(every)
                            }
                        }
                        // Servers, their messages and reactions, and the words in them.
                        socket.send(JSONObject().put("op", 2).put("d", JSONObject().put("token", token).put("intents", 1 or (1 shl 9) or (1 shl 10) or (1 shl 15))
                            .put("properties", JSONObject().put("os", "android").put("browser", "textris").put("device", "textris"))).toString())
                    }
                    1 -> beat()
                    7, 9 -> break
                    0 -> {
                        if (e.text("t") == "READY") {
                            ready()
                            _state.update { it.copy(live = true, problem = null) }
                            // Everything since last time. What is written meanwhile waits its turn here.
                            for ((id, r) in rooms) if (on(id) && r.newest != null && id !in shut) attempt { catchUp(id) }
                        } else try {
                            heard(server, e.text("t").orEmpty(), e.getJSONObject("d"))
                        } catch (x: CancellationException) {
                            throw x
                        } catch (x: Exception) {
                            Log.w("Parlor", "Skipped something from Discord", x)
                        }
                    }
                }
            }
        } finally {
            heart?.cancel()
            socket.close(1000, null)
        }
        code
    }

    private suspend fun heard(server: String, what: String, d: JSONObject) {
        if (d.text("guild_id") != server) return
        val channel = d.text("channel_id")
        when (what) {
            "MESSAGE_CREATE", "MESSAGE_UPDATE" -> if (channel != null && on(channel) && d.optJSONObject("author") != null) {
                api.note(d)
                one.withLock { save(channel, listOf(d), unbroken = false) }
            }
            "MESSAGE_DELETE" -> forget(listOf(d.getString("id")))
            "MESSAGE_DELETE_BULK" -> forget(d.getJSONArray("ids").let { a -> List(a.length()) { a.getString(it) } })
            "MESSAGE_REACTION_ADD" -> tally(d) { all, emoji, mine ->
                if (all.any { it.emoji == emoji }) all.map { if (it.emoji == emoji) it.copy(count = it.count + 1, mine = it.mine || mine) else it } else all + Tally(emoji, 1, mine)
            }
            "MESSAGE_REACTION_REMOVE" -> tally(d) { all, emoji, mine -> all.map { if (it.emoji == emoji) it.copy(count = it.count - 1, mine = it.mine && !mine) else it } }
            "MESSAGE_REACTION_REMOVE_EMOJI" -> tally(d) { all, emoji, _ -> all.filter { it.emoji != emoji } }
            "MESSAGE_REACTION_REMOVE_ALL" -> tally(d) { _, _, _ -> emptyList() }
            "CHANNEL_CREATE", "CHANNEL_UPDATE", "CHANNEL_DELETE", "THREAD_CREATE", "THREAD_DELETE" -> one.withLock { loadRooms(server) }
        }
    }

    private suspend fun forget(ids: List<String>) = store.transaction {
        for (id in ids) dao.byProviderKey(Said.keyOf(id))?.let { dao.hide(it.id); store.refreshLast(it.conversationId) }
    }

    private suspend fun tally(d: JSONObject, change: (List<Tally>, String, Boolean) -> List<Tally>) = store.transaction {
        val m = dao.byProviderKey(Said.keyOf(d.getString("message_id"))) ?: return@transaction
        dao.update(m.copy(reactions = change(m.tallies, emojiOf(d.optJSONObject("emoji")), d.text("user_id").let { it != null && (it == me || it == kept.getString("bot", null)) }).packed()))
    }

    /** Adds the bot's reaction to a message, or takes it back if it is there. Returns what went wrong, if anything did. */
    suspend fun react(messageId: Long, emoji: String): String? {
        val m = dao.message(messageId) ?: return null
        val id = Said.idOf(m.providerKey) ?: return "That message is still on its way. Try again in a moment."
        val channel = dao.conversation(m.conversationId)?.channel ?: return null
        val there = m.tallies.firstOrNull { sameEmoji(it.emoji, emoji) }
        val on = there?.mine != true
        return try {
            api.react(channel, id, (there?.emoji ?: emoji).removePrefix(":"), on)
            // Otherwise Discord is about to tell us itself.
            if (!state.value.live) attempt { one.withLock { save(channel, api.messages(channel, "around=$id&limit=1"), unbroken = false) } }
            null
        } catch (e: Refused) {
            when (e.code) {
                403 -> "Your bot is not allowed to react here"
                404 -> "That reaction can only be taken back in Discord"
                else -> why(e)
            }
        } catch (e: IOException) {
            why(e)
        }
    }

    /** After everything saved has been cleared. */
    fun again() {
        ended.clear()
        if (token == null) return
        live(false, now = true)
        if (visible) live(true)
    }

    /** Discord's own address for a chat, or for one message in it. */
    fun link(c: Conversation, m: Message? = null): String? {
        val server = state.value.server?.first ?: return null
        return listOfNotNull("https://discord.com/channels/$server", c.channel ?: return null, Said.idOf(m?.providerKey)).joinToString("/")
    }
}
