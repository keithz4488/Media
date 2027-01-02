package com.kzaller.parlor

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.DiscordApi
import com.kzaller.parlor.data.DiscordServer
import com.kzaller.parlor.data.GIF
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Reactions
import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.Secrets
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.parts
import com.kzaller.parlor.data.readDiscord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DiscordTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = System.currentTimeMillis()
    private fun id(minutesAgo: Int, n: Int = 0) = (((now - minutesAgo * 60_000L - 1_420_070_400_000) shl 22) + n).toString()

    private val db = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val web = MockWebServer()
    private val asked = CopyOnWriteArrayList<RecordedRequest>()
    private val rooms = mapOf(GENERAL to CopyOnWriteArrayList<JSONObject>(), STAFF to CopyOnWriteArrayList())
    @Volatile private var line: WebSocket? = null
    private val heard = CopyOnWriteArrayList<JSONObject>()
    private var flags = 1L shl 19

    private val discord by lazy {
        DiscordServer(context, store, Prefs(context), scope, object : Secrets(context) { override var token: String? = null }) { DiscordApi(it, web.url("/api/")) }
    }

    @Before fun open() {
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request
                val path = request.requestUrl!!.encodedPath
                if (path == "/") return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { line = webSocket; webSocket.send("""{"op":10,"d":{"heartbeat_interval":200}}""") }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val e = JSONObject(text)
                        heard += e
                        if (e.getInt("op") == 1) webSocket.send("""{"op":11}""")
                        if (e.getInt("op") == 2) webSocket.send("""{"op":0,"s":1,"t":"READY","d":{}}""")
                    }
                })
                if (request.getHeader("Authorization") != "Bot good") return MockResponse().setResponseCode(401)
                if (request.method != "GET") return MockResponse().setResponseCode(204)
                val body: Any = when (val p = path.removePrefix("/api/")) {
                    "applications/@me" -> JSONObject().put("id", "77").put("flags", flags).put("owner", JSONObject().put("id", ME)).put("bot", JSONObject().put("id", "77"))
                    "users/@me/guilds" -> JSONArray().put(JSONObject().put("id", "5").put("name", "Arcade").put("permissions", "66624"))
                    "guilds/5" -> JSONObject("""{"roles":[{"id":"31","name":"Mods"}]}""")
                    "guilds/5/channels" -> JSONArray("""[{"id":"$GENERAL","type":0,"name":"general","position":1,"last_message_id":"9"},{"id":"$STAFF","type":0,"name":"staff","position":2,"last_message_id":"9"},{"id":"3","type":4,"name":"Stuff"}]""")
                    "guilds/5/threads/active" -> JSONObject("""{"threads":[]}""")
                    "gateway" -> JSONObject().put("url", "ws://${web.hostName}:${web.port}")
                    else -> {
                        val channel = p.split('/')[1]
                        if (channel == STAFF) return MockResponse().setResponseCode(403).setBody("{}")
                        val before = request.requestUrl!!.queryParameter("before")?.toLong() ?: Long.MAX_VALUE
                        JSONArray(rooms.getValue(channel).filter { it.getString("id").toLong() < before }.sortedByDescending { it.getString("id").toLong() }.take(100))
                    }
                }
                return MockResponse().setBody("$body")
            }
        }
    }

    @After fun close() { discord.live(false, now = true); scope.cancel(); line?.close(1000, null); Thread.sleep(200); web.shutdown(); db.close() }

    private fun said(id: String, text: String, who: String = "42", name: String = "Ozzie", channel: String = GENERAL) =
        JSONObject().put("id", id).put("type", 0).put("channel_id", channel).put("content", text).put("author", JSONObject().put("id", who).put("username", name.lowercase()).put("global_name", name))

    private suspend fun until(what: String, test: suspend () -> Boolean) = assertTrue(what, withTimeoutOrNull(8_000) { while (!test()) delay(20); true } == true)
    private suspend fun chat() = store.dao.byChannel(GENERAL)!!
    private suspend fun shown() = store.dao.watchMessages(chat().id, 500).first()
    private fun tell(what: String, d: JSONObject) = line!!.send(JSONObject().put("op", 0).put("s", 2).put("t", what).put("d", d.put("guild_id", "5")).toString())

    private suspend fun connect() {
        discord.connect(" Bot good ").join()
        discord.live(true)
        until("live") { discord.state.value.live && store.dao.byChannel(GENERAL) != null }
    }

    @Test fun `history, then live messages, edits, reactions and deletions`() = runBlocking {
        val first = id(30)
        rooms.getValue(GENERAL) += listOf(said(first, "morning"), said(id(20), "mine", ME, "Kay"))
        connect()
        assertEquals("#general", chat().title)
        assertEquals(listOf("mine", "morning"), shown().map { it.text })
        assertEquals(listOf(true, false), shown().map { it.fromMe })
        // History is not news.
        assertEquals(0, store.dao.inbox().first().single().unread)
        until("the staff room is known to be shut") { discord.state.value.rooms.map { it.open } == listOf(true, false) }

        tell("MESSAGE_CREATE", said(id(-1), "hello there"))
        until("arrived") { shown().first().text == "hello there" }
        assertEquals(1, store.dao.inbox().first().single().unread)
        tell("MESSAGE_UPDATE", said(id(-1), "hello there, friends"))
        until("edited") { shown().first().text == "hello there, friends" }
        assertEquals(3, shown().size)

        fun reaction(who: String) = JSONObject().put("message_id", first).put("channel_id", GENERAL).put("user_id", who).put("emoji", JSONObject().put("name", "\uD83D\uDD25"))
        tell("MESSAGE_REACTION_ADD", reaction("42"))
        tell("MESSAGE_REACTION_ADD", reaction(ME))
        until("both reactions") { shown().last().reactions == "2+ \uD83D\uDD25" }
        assertEquals(2, Reactions.fold(shown()).reactions.values.single().single().count)
        tell("MESSAGE_REACTION_REMOVE", reaction(ME))
        until("one left") { shown().last().reactions == "1 \uD83D\uDD25" }

        tell("MESSAGE_DELETE", JSONObject().put("id", id(-1)))
        until("gone") { shown().size == 2 }
        assertEquals("mine", chat().lastText)

        // Something from another server is not ours to show.
        line!!.send(JSONObject().put("op", 0).put("s", 3).put("t", "MESSAGE_CREATE").put("d", said(id(-1, 9), "elsewhere").put("guild_id", "6")).toString())
        until("the heart beats") { heard.count { it.getInt("op") == 1 } >= 2 }
        assertEquals(2, shown().size)
        assertTrue(asked.all { it.method == "GET" })
    }

    @Test fun `what changed while away is caught up, however much`() = runBlocking {
        rooms.getValue(GENERAL) += listOf(said(id(900), "old"), said(id(890), "will go"))
        connect()
        discord.live(false, now = true)
        val room = rooms.getValue(GENERAL)
        room.removeAt(1)
        room[0] = said(id(900), "old, edited")
        for (i in 1..230) room += said(id(800 - i), "n$i")
        discord.catchUp(GENERAL)
        assertEquals(231, shown().size)
        assertEquals("old, edited", shown().last().text)
    }

    @Test fun `scrolling up fetches what came before`() = runBlocking {
        for (i in 1..250) rooms.getValue(GENERAL) += said(id(800 - i), "n$i")
        connect()
        assertEquals(100, shown().size)
        repeat(4) { discord.older(chat().id) }
        assertEquals(250, shown().size)
        assertEquals("n250", chat().lastText)
    }

    @Test fun `what you send and what notifications bring is not doubled`() = runBlocking {
        // Under a name of Discord's own, as its notifications might have it.
        val seen = Conversation("DISCORD:chat:whatever", Source.DISCORD, "general (Arcade)", isGroup = true, nickname = "The gang")
        store.dao.insert(seen)
        store.ingest(Message(conversationId = seen.id, sender = "Ozzie", text = "who is bold", at = now - 10 * 60_000L, notifKey = "n1"))
        store.ingest(Message(conversationId = seen.id, sender = "Ozzie", text = "Sent an image", at = now - 9 * 60_000L, notifKey = "n2"))
        store.addOutgoing(seen.id, "me", now - 8 * 60_000L)
        val picture = said(id(9), "").put("attachments", JSONArray().put(JSONObject().put("url", "https://cdn.discordapp.com/attachments/1/2/a.png?ex=1&is=2&hm=3").put("content_type", "image/png")))
        rooms.getValue(GENERAL) += listOf(said(id(10), "who is **bold**"), picture, said(id(8), "me", ME))
        connect()
        assertEquals(seen.id, chat().id)
        assertEquals("The gang", chat().nickname)
        assertEquals(3, shown().size)
        assertEquals("https://cdn.discordapp.com/attachments/1/2/a.png#$GENERAL/${id(9)}", shown()[1].attachment)
        // The other order: the bot had it first.
        tell("MESSAGE_CREATE", said(id(0), "_late_"))
        until("arrived") { shown().size == 4 }
        assertEquals("_late_", store.sameOnDiscord(seen.id, false, "late", now + 400, fromNotification = true)?.text)
        assertEquals("https://discord.com/channels/5/$GENERAL/${id(0)}", discord.link(chat(), shown().first()))
    }

    @Test fun `only the chosen server shows, and only the channels left on`() = runBlocking {
        rooms.getValue(GENERAL) += listOf(said(id(10), "hi **all**"), said(id(3), "newer"))
        // Kept by notifications from before the bot: this server under its full title, and somewhere else.
        val ours = Conversation("DISCORD:chat:zz", Source.DISCORD, "Arcade #general", isGroup = true)
        val other = Conversation("DISCORD:chat:yy", Source.DISCORD, "Elsewhere #general", isGroup = true)
        store.dao.insert(ours); store.dao.insert(other)
        store.ingest(Message(conversationId = ours.id, sender = "Ozzie", text = "hi all", at = now - 10 * 60_000L, notifKey = "n1"))
        store.ingest(Message(conversationId = other.id, sender = "Wren", text = "hey", at = now - 10 * 60_000L, notifKey = "n2"))
        connect()
        until("caught up") { shown().size == 2 }
        assertEquals(ours.id, chat().id)
        fun shows(c: Conversation) = discord.state.value.shows(c)
        assertTrue(shows(chat())); assertFalse(shows(other)); assertTrue(shows(Conversation("t", Source.TEXTS, "Ana")))
        assertTrue(discord.wants("zz", "Arcade #general", null)); assertTrue(discord.wants("new", "Arcade #brand-new", null))
        assertFalse(discord.wants("yy", "Elsewhere #general", other)); assertFalse(discord.wants("dm", "Wren", null))
        discord.setRooms(false).join()
        assertFalse(shows(chat())); assertFalse(discord.wants("zz", "Arcade #general", chat()))
        discord.setRoom(GENERAL, true).join()
        assertTrue(shows(chat())); assertEquals(listOf(true, false), discord.state.value.rooms.map { it.on })
        discord.setOnly(false)
        assertTrue(shows(other)); assertTrue(discord.wants("dm", "Wren", null))
    }

    @Test fun `the bot reacts for you, and takes it back`() = runBlocking {
        val id = id(5)
        rooms.getValue(GENERAL) += said(id, "look").put("reactions", JSONArray("""[{"count":3,"me":false,"emoji":{"id":"55","name":"pog"}}]"""))
        connect()
        assertTrue(discord.state.value.canReact)
        until("here") { shown().isNotEmpty() }
        val m = shown().single().id
        fun told(what: String, emoji: JSONObject) = tell(what, JSONObject().put("message_id", id).put("channel_id", GENERAL).put("user_id", "77").put("emoji", emoji))
        val heart = "\u2764\uFE0F"
        assertNull(discord.react(m, heart))
        told("MESSAGE_REACTION_ADD", JSONObject().put("name", heart))
        until("counted once") { shown().single().reactions == "3 :pog:55\n1+ $heart" }
        assertNull(discord.react(m, heart))
        assertNull(discord.react(m, ":pog:55"))
        assertEquals(listOf("PUT", "DELETE", "PUT"), asked.filter { it.method != "GET" }.map { it.method })
        assertEquals("/api/channels/$GENERAL/messages/$id/reactions/%E2%9D%A4%EF%B8%8F/@me", asked.first { it.method == "PUT" }.requestUrl!!.encodedPath)
        assertEquals("pog:55", asked.last { it.method == "PUT" }.requestUrl!!.pathSegments[6])
        assertEquals(":pog:", Reactions.fold(shown()).reactions.getValue(m).first().emoji)
    }

    @Test fun `a wrong token is not kept, and a missing switch is noticed`() = runBlocking {
        discord.connect("bad").join()
        assertFalse(discord.state.value.connected)
        assertTrue(discord.state.value.problem!!.contains("token"))
        flags = 0
        discord.connect("good").join()
        assertTrue(discord.state.value.connected)
        assertFalse(discord.state.value.canRead)
        assertTrue("permissions=66624" in discord.state.value.invite!!)
    }

    @Test fun `messages are read the way Discord shows them`() {
        val names = mapOf("31" to "Mods", GENERAL to "#general")
        val m = said("9000000000000", "hey <@7> and <@&31>, see <#$GENERAL> <:pog:55>").put("mentions", JSONArray().put(JSONObject().put("id", "7").put("username", "wren")))
        assertEquals("hey @wren and @Mods, see #general :pog:", readDiscord(m, GENERAL, names)!!.text)
        val reply = said("9000000000001", "yes").put("type", 19).put("referenced_message", m)
        assertEquals("hey @wren and @Mods, see #general :pog:", Replies.read(readDiscord(reply, GENERAL, names)!!.text)!!.quote)
        val gif = said("9000000000002", "https://tenor.com/x").put("embeds", JSONArray("""[{"type":"gifv","url":"https://tenor.com/x","video":{"url":"https://media.tenor.com/x.mp4","proxy_url":"https://images-ext-1.discordapp.net/x.mp4"}}]"""))
        readDiscord(gif, GENERAL, names)!!.let { assertEquals("", it.text); assertEquals(GIF, it.media.single().type) }
        assertNull(readDiscord(said("9000000000003", "").put("type", 6), GENERAL, names))
    }

    @Test fun `only reads, and only from Discord`() {
        val http = DiscordApi({ "t" }).http
        for (bad in listOf("https://example.com/", "https://discord.com.example.com/", "https://notdiscord.com/", "http://discord.com/")) {
            val e = runCatching { http.newCall(Request.Builder().url(bad).build()).execute() }.exceptionOrNull()
            assertTrue(bad, e is IOException && "only reads and reacts" in e.message!!)
        }
        val e = runCatching { http.newCall(Request.Builder().url("https://discord.com/api/v10/channels/1/messages").post("{}".toRequestBody()).build()).execute() }.exceptionOrNull()
        assertTrue("only reads and reacts" in e!!.message!!)
        for ((method, path) in listOf("PUT" to "channels/1/pins/2", "DELETE" to "channels/1/messages/2", "DELETE" to "channels/1/messages/2/reactions/x/99", "PATCH" to "channels/1/messages/2/reactions/x/@me")) {
            val no = runCatching { http.newCall(Request.Builder().url("https://discord.com/api/v10/$path").method(method, "{}".toRequestBody()).build()).execute() }.exceptionOrNull()
            assertTrue(path, "only reads and reacts" in no!!.message!!)
        }
        assertTrue(DiscordApi.allowed("https://images-ext-1.discordapp.net/x".toHttpUrl()))
    }

    /** Asks Android's own reader of network_security.xml whom it would trust. */
    @Test fun `Android itself trusts nobody but Discord`() {
        val source = Class.forName("android.security.net.config.XmlConfigSource").getConstructor(Context::class.java, Int::class.java, ApplicationInfo::class.java)
            .newInstance(context, R.xml.network_security, context.applicationInfo)
        val config = Class.forName("android.security.net.config.ApplicationConfig").getConstructor(Class.forName("android.security.net.config.ConfigSource")).newInstance(source)
        fun trusted(host: String): Int {
            val c = config.javaClass.getMethod("getConfigForHostname", String::class.java).invoke(config, host)!!
            return (c.javaClass.getDeclaredField("mCertificatesEntryRefs").apply { isAccessible = true }.get(c) as List<*>).size
        }
        for (yes in listOf("discord.com", "gateway.discord.gg", "cdn.discordapp.com", "media.discordapp.net")) assertEquals(yes, 1, trusted(yes))
        for (no in listOf("example.com", "google.com", "notdiscord.com", "discord.com.example.com")) assertEquals(no, 0, trusted(no))
        assertFalse(config.javaClass.getMethod("isCleartextTrafficPermitted", String::class.java).invoke(config, "discord.com") as Boolean)
    }

    private companion object { const val GENERAL = "100200300400500601"; const val STAFF = "100200300400500602"; const val ME = "4488" }
}
