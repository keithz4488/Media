package com.kzaller.parlor

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.android.mms.pdu_alt.PduParser
import com.google.android.mms.pdu_alt.SendReq
import com.kzaller.parlor.data.Card
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.Mms
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Part
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.label
import com.kzaller.parlor.data.packed
import com.kzaller.parlor.data.parts
import com.kzaller.parlor.data.readCard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** The phone's message store, as far as Textris reads it, on a real database so its queries are really run. */
class FakePhone : ContentProvider() {
    val db: SQLiteDatabase = SQLiteDatabase.create(null).apply {
        execSQL("CREATE TABLE pdu (_id INTEGER, thread_id INTEGER, date INTEGER, msg_box INTEGER, m_type INTEGER)")
        execSQL("CREATE TABLE part (_id INTEGER, mid INTEGER, ct TEXT, text TEXT)")
        execSQL("CREATE TABLE addr (address TEXT, type INTEGER)")
        execSQL("INSERT INTO addr VALUES ('+15550100', 137)")
    }
    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor? = when {
        uri.path == "/part" -> db.query("part", columns, where, args, null, null, order)
        uri.path.orEmpty().endsWith("/addr") -> db.query("addr", columns, where, args, null, null, order)
        uri.authority == "mms" -> db.query("pdu", columns, where, args, null, null, order)
        else -> null
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MediaTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val room = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(room)
    private val prefs = Prefs(context)
    private val sync = SmsSync(context, store, Contacts(context), prefs)
    private lateinit var phone: FakePhone

    @Before fun set() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.READ_SMS)
        phone = Robolectric.buildContentProvider(FakePhone::class.java).create("mms").get()
    }
    @After fun close() = room.close()

    private fun mms(id: Int, vararg parts: Pair<String, String?>) {
        phone.db.execSQL("INSERT INTO pdu VALUES ($id, 1, ${1_000 + id}, 1, 132)")
        parts.forEachIndexed { i, (type, text) -> phone.db.execSQL("INSERT INTO part VALUES (${id * 10 + i}, $id, ?, ?)", arrayOf(type, text)) }
    }
    private suspend fun all() = store.dao.watchMessages("TEXTS:thread:1", 50).first().reversed()

    @Test fun `every part of a picture message comes in`() = runBlocking {
        mms(1, "application/smil" to "<smil/>", "image/jpeg" to null, "image/png" to null, "text/plain" to "the lake", "image/jpeg" to null)
        mms(2, "application/smil" to "<smil/>", "video/3gpp" to null)
        mms(3, "audio/amr" to null)
        mms(4, "text/x-vCard" to null)
        mms(5, "image/jpeg" to null)
        assertTrue(sync.sync())
        val (lake, clip, sound, card, one) = all()
        assertEquals("the lake", lake.text)
        assertEquals(listOf(11, 12, 14).map { "content://mms/part/$it" }, lake.parts.map { it.uri })
        assertEquals("content://mms/part/11", lake.attachment)
        assertEquals(Part("video/3gpp", "content://mms/part/21"), clip.parts.single())
        assertEquals("", clip.text); assertNull(clip.attachment)
        assertEquals(listOf("3 photos", "Video", "Audio message", "Contact card", "Photo"), listOf(lake, clip, sound, card, one).map { it.label })
        assertNull(one.media)
        assertEquals("Photo", store.dao.conversation("TEXTS:thread:1")!!.lastText)
        assertEquals(3, store.dao.pictures("TEXTS:thread:1").size)
    }

    @Test fun `messages copied by an earlier version gain what was left out, once`() = runBlocking {
        mms(1, "image/jpeg" to null, "image/jpeg" to null)
        mms(2, "text/plain" to "listen", "audio/amr" to null, "application/smil" to "")
        mms(3, "video/mp4" to null)
        store.dao.insert(Conversation("TEXTS:thread:1", Source.TEXTS, "Ana", address = "+15550100", smsThreadId = 1))
        // As version 3 saved them.
        store.ingest(Message(conversationId = "TEXTS:thread:1", text = "", attachment = "content://mms/part/10", at = 1, providerKey = "mms:1"))
        store.ingest(Message(conversationId = "TEXTS:thread:1", text = "listen\n[Audio]", at = 2, providerKey = "mms:2"))
        store.ingest(Message(conversationId = "TEXTS:thread:1", text = "[Video]", at = 3, providerKey = "mms:3"))
        prefs.lastSmsId = 0; prefs.lastMmsId = 3
        assertTrue(sync.sync())
        assertEquals(listOf("" to 2, "listen" to 1, "" to 1), all().map { it.text to it.parts.size })
        assertEquals("Video", store.dao.conversation("TEXTS:thread:1")!!.lastText)
        assertTrue(prefs.mediaFilledIn)
        assertEquals(3, all().size)
    }

    @Test fun `a sent recording and the phone's copy of it are one message`() = runBlocking {
        store.dao.insert(Conversation("a", Source.TEXTS, "Ana"))
        val now = System.currentTimeMillis()
        val id = store.addOutgoing("a", "", now, media = listOf(Part("audio/3gpp", "file:///x/voice.3gp")).packed())
        assertEquals("Audio message", store.dao.conversation("a")!!.lastText)
        assertFalse(store.ingest(Message(conversationId = "a", text = "", at = now + 900, fromMe = true, delivery = Delivery.SENT, media = "audio/3gpp content://mms/part/9", providerKey = "mms:9")))
        assertEquals("file:///x/voice.3gp", store.dao.message(id)!!.parts.single().uri)
        val said = store.dao.message(id)!!
        val answer = Replies.read(Replies.write("ha", said))!!
        assertEquals(id, Replies.target(answer, listOf(said), -1)!!.id)
    }

    @Test fun `a recording is packed as sound, and one too big is not taken`() {
        val mms = Mms(context)
        val file = File(context.cacheDir, "voice.3gp").apply { writeBytes(ByteArray(4_000) { it.toByte() }) }
        assertTrue(mms.carries(file, "audio/3gpp", 10_000)); assertFalse(mms.carries(file, "audio/3gpp", 3_000)); assertFalse(mms.carries(file, "application/pdf", 10_000))
        val packed = mms.pack(listOf("+15550100"), "", mms.fit(file, "audio/3gpp", 10_000))
        val body = (PduParser(packed, true).parse() as SendReq).body
        assertEquals(listOf("application/smil", "audio/3gpp"), (0 until body.partsNum).map { String(body.getPart(it).contentType) })
        assertTrue(String(body.getPart(0).data).contains("""<audio src="audio.3gp"/>"""))
        assertEquals(4_000, body.getPart(1).data.size)
    }

    @Test fun `reads contact cards old and new`() {
        assertEquals(Card("Nora Whitfield", listOf("+1 555-0100", "555-0101")), readCard("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Whitfield;Nora;;;\r\nFN:Nora Whit\r\n field\r\nitem1.TEL;type=CELL:+1 555-0100\r\nTEL:555-0101\r\nEND:VCARD"))
        assertEquals("Zo\u00EB Marsh", readCard("BEGIN:VCARD\nVERSION:2.1\nFN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=5A=6F=\n=C3=AB=20Marsh\nPHOTO;ENCODING=BASE64:AAA=\nTEL:5550100\nEND:VCARD").name)
        assertEquals(listOf("5550100"), readCard("N:Marsh;Theo\nPHOTO:AAA=\nTEL:5550100").phones)
        assertEquals(Card("Theo Marsh", emptyList()), readCard("N:Marsh;Theo;;;"))
        assertEquals("Contact card", readCard("nonsense").name)
    }
}
