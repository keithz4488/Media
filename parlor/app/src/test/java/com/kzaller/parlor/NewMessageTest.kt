package com.kzaller.parlor

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Person
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.everyone
import com.kzaller.parlor.data.routeFor
import com.kzaller.parlor.data.sameNumber
import com.kzaller.parlor.data.typedNumber
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Stands in for the phone's message store: one thread for each set of people. */
class FakeThreads : ContentProvider() {
    val threads = mutableListOf<Set<String>>()
    var forgetful = false
    override fun onCreate() = true
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
        val known = threads.flatten().distinct()
        return when (uri.pathSegments.first()) {
            "threadID" -> {
                val who = uri.getQueryParameters("recipient").toSet()
                val at = threads.indexOfFirst { t -> t.size == who.size && t.all { x -> who.any { sameNumber(x, it) } } }
                MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf(if (at >= 0) at + 1 else { threads += who; threads.size })) }
            }
            "canonical-addresses" -> MatrixCursor(arrayOf("_id", "address")).apply { known.forEachIndexed { i, n -> addRow(arrayOf(i, n)) } }
            else -> MatrixCursor(arrayOf("_id", "recipient_ids")).apply {
                if (!forgetful) threads.forEachIndexed { i, t -> addRow(arrayOf(i + 1, t.joinToString(" ") { "${known.indexOf(it)}" })) }
            }
        }
    }
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, v: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

class FakeContacts : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
        val names = mapOf("5550100101" to "Nora Whitfield", "5550100102" to "Theo Marsh")
        if ("phone_lookup" in uri.pathSegments) return MatrixCursor(p!!).apply {
            names.entries.firstOrNull { sameNumber(it.key, uri.lastPathSegment!!) }?.let { addRow(arrayOf(it.value, null)) }
        }
        return MatrixCursor(p!!).apply {
            addRow(arrayOf("Nora Whitfield", "(555) 010-0101", "+15550100101", Phone.TYPE_MOBILE, null, null))
            addRow(arrayOf("Nora Whitfield", "555-010-0101", "+15550100101", Phone.TYPE_MOBILE, null, null))
            addRow(arrayOf("Nora Whitfield", "(555) 010-0109", null, Phone.TYPE_CUSTOM, "Studio", null))
            addRow(arrayOf("Theo Marsh", null, null, 0, null, null))
        }
    }
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, v: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NewMessageTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(db)
    private val contacts = Contacts(context)
    private val prefs = Prefs(context)
    private val sms = SmsSync(context, store, contacts, prefs)
    private lateinit var phone: FakeThreads

    @Before fun open() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS, Manifest.permission.SEND_SMS)
        phone = Robolectric.buildContentProvider(FakeThreads::class.java).create("mms-sms").get()
        Robolectric.buildContentProvider(FakeContacts::class.java).create("com.android.contacts")
    }
    @After fun close() = db.close()

    @Test fun `a new group opens empty, can be written in, and is the same one next time`() = runBlocking {
        val id = sms.open(listOf("(555) 010-0101", "5550100102"))!!
        val c = store.dao.conversation(id)!!
        assertEquals("Nora Whitfield, Theo Marsh", c.title)
        assertTrue(c.isGroup); assertNull(c.address)
        assertEquals(Route.MMS, routeFor(c, null, smsAllowed = true, newestIsRcs = false))
        assertEquals(setOf("5550100101", "5550100102"), sms.recipients(c.smsThreadId!!).toSet())
        // Any order, any way of writing the numbers.
        assertEquals(id, sms.open(listOf("555-010-0102", "+1 555 010 0101")))
        assertEquals(1, store.dao.smsConversations().size)
        // Not in the inbox until something is said.
        assertTrue(store.dao.inbox().first().isEmpty())
        assertNotEquals(id, sms.open(listOf("5550100101", "5550100102", "5550100103")))
    }

    @Test fun `a group can still be sent to if the phone dropped its empty thread`() = runBlocking {
        val thread = store.dao.conversation(sms.open(listOf("5550100101", "5550100102"))!!)!!.smsThreadId!!
        phone.forgetful = true
        assertEquals(listOf("5550100101", "5550100102"), sms.recipients(thread))
        assertTrue(sms.recipients(99).isEmpty())
        prefs.forgetStarted()
        assertTrue(sms.recipients(thread).isEmpty())
    }

    @Test fun `one person is a normal text, even picked twice`() = runBlocking {
        val id = sms.open(listOf("(555) 010-0101", "+15550100101"))!!
        val c = store.dao.conversation(id)!!
        assertFalse(c.isGroup)
        assertEquals("5550100101", c.address)
        assertEquals(Route.SMS, routeFor(c, null, smsAllowed = true, newestIsRcs = false))
        assertEquals(id, sms.open(listOf("5550100101")))
        assertNull(sms.open(emptyList()))
    }

    @Test fun `finds the chat that is already there`() = runBlocking {
        phone.threads += setOf("+15550100102")
        store.dao.insert(Conversation("old", Source.TEXTS, "Theo Marsh", address = "+15550100102", smsThreadId = 1))
        store.ingest(Message(conversationId = "old", text = "hi", at = 5, providerKey = "sms:1"))
        assertEquals("old", sms.open(listOf("(555) 010-0102")))
        // And one that only notifications know about so far.
        store.dao.insert(Conversation("seen", Source.TEXTS, "Nora Whitfield"))
        assertEquals("seen", sms.open(listOf("5550100101")))
        assertEquals(2L, store.dao.conversation("seen")!!.smsThreadId)
    }

    @Test fun `contacts come with every number once`() {
        assertEquals(listOf("(555) 010-0101" to "Mobile", "(555) 010-0109" to "Studio"), contacts.people().map { it.number to it.kind })
    }

    @Test fun `searching people`() {
        val jose = Person("Jos\u00E9 \u00C1lvarez-Ruiz", "+1 (555) 010-0142")
        for (q in listOf("", "jose", "ruiz jo", "ALV", "0142", "555 010", "(555) 010-0142", "+1555010")) assertTrue(q, jose.matches(q))
        for (q in listOf("ose", "jose b", "0143", "j5", "1")) assertFalse(q, jose.matches(q))
        assertEquals("J", jose.letter); assertEquals("#", Person("(555) 010-0142", "5550100142").letter); assertEquals("A", Person("\u00C1gnes", "1").letter)
    }

    @Test fun `typed numbers`() {
        assertEquals("5550100142", typedNumber(" (555) 010-0142"))
        assertEquals("+15550100142", typedNumber("+1 555.010.0142"))
        assertEquals("76079", typedNumber("76079"))
        for (no in listOf("", "12", "Nora", "555-CALL", "5+5501", "1234567890123456")) assertNull(no, typedNumber(no))
    }

    @Test fun `recent people are the ones you text, newest first, each once`() {
        fun chat(id: String, title: String, address: String?, group: Boolean = false, s: Source = Source.TEXTS) = Conversation(id, s, title, group, address, lastAt = 1)
        val book = listOf(Person("Nora Whitfield", "(555) 010-0101", "Mobile"), Person("Theo Marsh", "(555) 010-0102"))
        val all = everyone(book, listOf(
            chat("g", "Nora, Theo", null, true), chat("b", "76079", "76079"), chat("a", "AMAZON", "AMAZON"), chat("m", "Priya", null, s = Source.MESSENGER),
            chat("u", "(555) 010-0177", "+15550100177"), chat("u2", "(555) 010-0177", "+15550100177"), chat("t", "Theo Marsh", "+15550100102").copy(nickname = "Teddy"),
        ))
        assertEquals(listOf("(555) 010-0177", "Teddy"), all.recent.map { it.name })
        assertEquals(listOf(null, "t"), all.people.map { it.chat })
        assertEquals(listOf("Teddy"), all.find("ted").map { it.name })
        assertEquals(listOf("(555) 010-0177", "Teddy", "Nora Whitfield"), all.find("").map { it.name })
        assertEquals(7, all.chats.size)
    }
}
