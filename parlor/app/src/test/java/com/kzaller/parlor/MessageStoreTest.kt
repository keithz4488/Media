package com.kzaller.parlor

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Source
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MessageStoreTest {
    private lateinit var db: ParlorDatabase
    private lateinit var store: MessageStore

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ParlorDatabase::class.java).allowMainThreadQueries().build()
        store = MessageStore(db)
        store.dao.insert(Conversation("a", Source.TEXTS, "Ana"))
    }

    @After fun close() = db.close()

    private fun msg(text: String, at: Long, provider: String? = null, notif: String? = null, mine: Boolean = false) =
        Message(conversationId = "a", text = text, at = at, providerKey = provider, notifKey = notif, fromMe = mine)

    private suspend fun all() = store.dao.watchMessages("a", 100).first()

    @Test fun `a text arriving by both routes is kept once`() = runBlocking {
        assertTrue(store.ingest(msg("hello ", 1_000_000, notif = "n1")))
        assertFalse(store.ingest(msg("hello", 1_003_000, provider = "sms:1")))
        val only = all().single()
        assertEquals("sms:1", only.providerKey)
        assertEquals("n1", only.notifKey)
    }

    @Test fun `saying the same thing twice stays two messages`() = runBlocking {
        store.ingest(msg("ok", 1_000_000, provider = "sms:1"))
        store.ingest(msg("ok", 1_005_000, provider = "sms:2"))
        store.ingest(msg("ok", 1_000_000, notif = "n1"))
        store.ingest(msg("ok", 1_005_000, notif = "n2"))
        assertEquals(2, all().size)
        store.ingest(msg("ok", 1_009_000, notif = "n3"))
        assertEquals(3, all().size)
    }

    @Test fun `a reposted notification adds nothing`() = runBlocking {
        assertTrue(store.ingest(msg("hi", 1_000_000, notif = "n1")))
        assertFalse(store.ingest(msg("hi", 1_000_000, notif = "n1")))
        assertEquals(1, all().size)
    }

    @Test fun `my reply is not repeated when the app echoes it`() = runBlocking {
        val id = store.addOutgoing("a", "on my way", 1_000_000)
        store.ingest(msg("on my way", 1_001_000, notif = "n1", mine = true))
        assertEquals(id, all().single().id)
        assertEquals(Delivery.SENDING, all().single().delivery)
    }

    @Test fun `unread counts only what came after reading, and new messages unarchive`() = runBlocking {
        store.ingest(msg("one", 1_000, notif = "n1"))
        assertEquals(1, store.dao.inbox().first().single().unread)
        store.dao.markRead("a", 2_000)
        store.dao.setArchived("a", true)
        assertEquals(0, store.dao.inbox().first().single().unread)
        store.ingest(msg("two", 3_000, notif = "n2"))
        val row = store.dao.inbox().first().single()
        assertEquals(1, row.unread)
        assertFalse(row.conversation.archived)
        assertEquals("two", row.conversation.lastText)
    }

    @Test fun `search treats wildcards as plain text`() = runBlocking {
        store.ingest(msg("50% off", 1_000, notif = "n1"))
        assertEquals(1, store.dao.search(MessageStore.likePattern("50%")).first().size)
        assertEquals(0, store.dao.search(MessageStore.likePattern("5_% o")).first().size)
    }
}
