package com.kzaller.parlor

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Reactions
import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.Reply
import com.kzaller.parlor.data.Scheduled
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.Stage
import com.kzaller.parlor.data.name
import com.kzaller.parlor.data.parts
import com.kzaller.parlor.ui.discord
import com.kzaller.parlor.ui.justEmoji
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ParityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun memory() = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()

    @Test fun `an update keeps every chat and message`() = runBlocking {
        // Exactly what the first version of the app created.
        val file = context.getDatabasePath("old.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE conversations (id TEXT NOT NULL, source TEXT NOT NULL, title TEXT NOT NULL, isGroup INTEGER NOT NULL, address TEXT, smsThreadId INTEGER, avatar TEXT, lastText TEXT NOT NULL, lastSender TEXT, lastFromMe INTEGER NOT NULL, lastAt INTEGER NOT NULL, readAt INTEGER NOT NULL, pinned INTEGER NOT NULL, archived INTEGER NOT NULL, PRIMARY KEY(id))")
            db.execSQL("CREATE INDEX index_conversations_smsThreadId ON conversations (smsThreadId)")
            db.execSQL("CREATE INDEX index_conversations_lastAt ON conversations (lastAt)")
            db.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversationId TEXT NOT NULL, sender TEXT, text TEXT NOT NULL, at INTEGER NOT NULL, fromMe INTEGER NOT NULL, delivery TEXT NOT NULL, attachment TEXT, providerKey TEXT, notifKey TEXT)")
            db.execSQL("CREATE INDEX index_messages_conversationId_at ON messages (conversationId, at)")
            db.execSQL("CREATE UNIQUE INDEX index_messages_providerKey ON messages (providerKey)")
            db.execSQL("CREATE UNIQUE INDEX index_messages_notifKey ON messages (notifKey)")
            db.execSQL("INSERT INTO conversations VALUES ('a','TEXTS','Ana',0,NULL,NULL,NULL,'hi',NULL,0,5,0,1,0)")
            db.execSQL("INSERT INTO messages VALUES (1,'a','Ana','hi',5,0,'RECEIVED',NULL,'sms:1',NULL)")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, ParlorDatabase::class.java, "old.db").addMigrations(ParlorDatabase.TO_2, ParlorDatabase.TO_3, ParlorDatabase.TO_4, ParlorDatabase.TO_5).allowMainThreadQueries().build()
        val row = db.dao().inbox().first().single()
        assertEquals("Ana", row.conversation.name); assertTrue(row.conversation.pinned); assertEquals(1, row.unread)
        assertEquals("hi", db.dao().watchMessages("a", 10).first().single().text)
        assertNull(db.dao().message(1)!!.media)
        // What is new works on the old data.
        val later = db.dao().insert(Scheduled(conversationId = "a", text = "later", at = 9))
        assertEquals(Stage.WAITING, db.dao().scheduled(later)!!.stage)
        db.close()
    }

    @Test fun `an update from the last version keeps everything too`() = runBlocking {
        val name = "three.db"
        // Made by today's code, then put back to what version 3 looked like.
        Room.databaseBuilder(context, ParlorDatabase::class.java, name).allowMainThreadQueries().build().apply {
            dao().insert(Conversation("a", Source.TEXTS, "Ana", draft = "half a", lastAt = 5))
            dao().insert(Message(1, "a", "Ana", "", 5, attachment = "content://mms/part/7", providerKey = "mms:3"))
            dao().insert(Message(2, "a", null, "\u2764\uFE0F", 6, true, reactsTo = 1))
            close()
        }
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("DROP TABLE scheduled")
            db.execSQL("CREATE TABLE m (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversationId TEXT NOT NULL, sender TEXT, text TEXT NOT NULL, at INTEGER NOT NULL, fromMe INTEGER NOT NULL, delivery TEXT NOT NULL, attachment TEXT, providerKey TEXT, notifKey TEXT, hidden INTEGER NOT NULL DEFAULT 0, reactsTo INTEGER)")
            db.execSQL("INSERT INTO m SELECT id, conversationId, sender, text, at, fromMe, delivery, attachment, providerKey, notifKey, hidden, reactsTo FROM messages")
            db.execSQL("DROP TABLE messages"); db.execSQL("ALTER TABLE m RENAME TO messages")
            db.execSQL("CREATE INDEX index_messages_conversationId_at ON messages (conversationId, at)")
            db.execSQL("CREATE UNIQUE INDEX index_messages_providerKey ON messages (providerKey)")
            db.execSQL("CREATE UNIQUE INDEX index_messages_notifKey ON messages (notifKey)")
            val made = db.rawQuery("SELECT sql FROM sqlite_master WHERE name = 'conversations'", null).use { it.moveToFirst(); it.getString(0) }
            val columns = db.rawQuery("SELECT * FROM conversations LIMIT 0", null).use { it.columnNames.filter { c -> c != "channel" }.joinToString() }
            db.execSQL(made.replace("conversations", "c").replace(", `channel` TEXT", ""))
            db.execSQL("INSERT INTO c SELECT $columns FROM conversations")
            db.execSQL("DROP TABLE conversations")
            db.execSQL("ALTER TABLE c RENAME TO conversations")
            db.execSQL("CREATE INDEX index_conversations_smsThreadId ON conversations (smsThreadId)")
            db.execSQL("CREATE INDEX index_conversations_lastAt ON conversations (lastAt)")
            db.version = 3
        }
        val db = Room.databaseBuilder(context, ParlorDatabase::class.java, name).addMigrations(ParlorDatabase.TO_2, ParlorDatabase.TO_3, ParlorDatabase.TO_4, ParlorDatabase.TO_5).allowMainThreadQueries().build()
        assertEquals("half a", db.dao().conversation("a")!!.draft)
        assertEquals(listOf("content://mms/part/7"), db.dao().message(1)!!.parts.map { it.uri })
        assertEquals(1L, db.dao().message(2)!!.reactsTo)
        db.close()
    }

    @Test fun `a deleted message stays deleted, and its words go`() = runBlocking {
        val db = memory(); val store = MessageStore(db); val dao = store.dao
        dao.insert(Conversation("a", Source.TEXTS, "Ana"))
        store.ingest(Message(conversationId = "a", text = "first", at = 1_000, providerKey = "sms:1"))
        val second = Message(conversationId = "a", text = "second", at = 2_000, providerKey = "sms:2")
        store.ingest(second)
        store.delete(dao.latest("a")!!.id)
        assertEquals("first", dao.conversation("a")!!.lastText)
        assertEquals("", dao.byProviderKey("sms:2")!!.text)
        assertFalse(store.ingest(second))
        assertEquals(listOf("first"), dao.watchMessages("a", 9).first().map { it.text })
        assertEquals(1, dao.inbox().first().single().unread)
        // Just arrived by notification: its copy from the phone's store must not bring it back.
        val now = System.currentTimeMillis()
        store.ingest(Message(conversationId = "a", text = "third", at = now, notifKey = "n"))
        store.delete(dao.latest("a")!!.id)
        store.ingest(Message(conversationId = "a", text = "third", at = now + 500, providerKey = "sms:3"))
        assertEquals(listOf("first"), dao.watchMessages("a", 9).first().map { it.text })
        store.deleteChat("a")
        assertTrue(dao.inbox().first().isEmpty())
        store.ingest(Message(conversationId = "a", text = "hello again", at = now + 900, providerKey = "sms:4"))
        assertEquals("hello again", dao.inbox().first().single().conversation.lastText)
        db.close()
    }

    @Test fun `unread, nickname, search inside a chat`() = runBlocking {
        val db = memory(); val store = MessageStore(db); val dao = store.dao
        dao.insert(Conversation("a", Source.TEXTS, "Ana"))
        store.ingest(Message(conversationId = "a", text = "100% sure", at = 1_000, providerKey = "sms:1"))
        store.ingest(Message(conversationId = "a", text = "1000 things", at = 2_000, providerKey = "sms:2"))
        dao.markRead("a", 3_000)
        assertEquals(0, dao.inbox().first().single().unread)
        dao.markUnread("a")
        assertEquals(1, dao.inbox().first().single().unread)
        assertEquals(listOf("100% sure"), dao.find("a", MessageStore.likePattern("100%")).map { it.text })
        dao.setNickname("a", "Annie")
        assertEquals("Annie", dao.search(MessageStore.likePattern("anni")).first().single().conversation.name)
        db.close()
    }

    @Test fun `a reply carries what it answers, and finds it again`() {
        val asked = Message(1, "a", "Ana", "dinner\nat 7?", 1)
        val sent = Replies.write(" yes! ", asked)
        assertEquals("> dinner at 7?\nyes!", sent)
        val answer = Message(2, "a", null, sent, 2, true)
        assertEquals(1L, Replies.target(Replies.read(sent)!!, listOf(answer, asked), 0)!!.id)
        // Answering or reacting to an answer uses its own words.
        assertEquals(Reply("yes!", "great"), Replies.read(Replies.write("great", answer)))
        val heart = Message(3, "a", "Ana", "Loved \u201Cyes!\u201D", 3)
        assertEquals(setOf(2L), Reactions.fold(listOf(heart, answer, asked)).reactions.keys)
        val long = Message(4, "a", "Ana", "word ".repeat(60), 1)
        assertEquals(4L, Replies.target(Replies.read(Replies.write("ok", long))!!, listOf(answer, long), 0)!!.id)
        for (s in listOf("> only a quote", "5 > 3", ">not one\nx")) assertNull(s, Replies.read(s))
    }

    @Test fun `your reaction is only the emoji, hung on the right message`() = runBlocking {
        val db = memory(); val store = MessageStore(db); val dao = store.dao
        dao.insert(Conversation("a", Source.TEXTS, "Ana"))
        val now = System.currentTimeMillis()
        store.ingest(Message(conversationId = "a", text = "ok", at = now - 9_000, providerKey = "sms:1"))
        store.ingest(Message(conversationId = "a", text = "ok", at = now - 5_000, providerKey = "sms:2"))
        val first = dao.byProviderKey("sms:1")!!
        val sent = store.addOutgoing("a", "\uD83D\uDC4D", now, reactsTo = first.id)
        dao.moveDelivery(sent, com.kzaller.parlor.data.Delivery.SENDING, com.kzaller.parlor.data.Delivery.SENT)
        // The phone's own copy of it joins the same row.
        store.ingest(Message(conversationId = "a", text = "\uD83D\uDC4D", at = now + 900, fromMe = true, providerKey = "sms:3"))
        val folded = Reactions.fold(dao.watchMessages("a", 9).first())
        assertEquals(2, folded.messages.size)
        assertEquals("\uD83D\uDC4D", folded.reactions.getValue(first.id).single().emoji)
        // The same emoji sent as a message stays one.
        assertEquals(1, Reactions.fold(listOf(Message(9, "a", null, "\uD83D\uDC4D", 9, true), first)).messages.count { it.fromMe })
        db.close()
    }

    @Test fun `a slow picture message is not shown twice, and a lost one can be retried`() = runBlocking {
        val db = memory(); val store = MessageStore(db); val dao = store.dao
        dao.insert(Conversation("a", Source.TEXTS, "Ana"))
        val now = System.currentTimeMillis()
        val id = store.addOutgoing("a", "look", now - 5 * 60_000)
        // Filed by Android five minutes after the tap, and imported before we hear about it.
        store.ingest(Message(conversationId = "a", text = "look", at = now, fromMe = true, providerKey = "mms:9"))
        assertEquals(2, dao.watchMessages("a", 9).first().size)
        store.filed(id, "mms:9")
        val only = dao.watchMessages("a", 9).first().single()
        assertEquals(id, only.id); assertEquals(com.kzaller.parlor.data.Delivery.SENT, only.delivery)
        val lost = store.addOutgoing("a", "gone", now - 40 * 60_000); val fresh = store.addOutgoing("a", "going", now)
        store.settle()
        assertEquals(com.kzaller.parlor.data.Delivery.FAILED, dao.message(lost)!!.delivery)
        assertEquals(com.kzaller.parlor.data.Delivery.SENDING, dao.message(fresh)!!.delivery)
        assertEquals(1, dao.moveDelivery(lost, com.kzaller.parlor.data.Delivery.FAILED, com.kzaller.parlor.data.Delivery.SENDING))
        assertEquals(0, dao.moveDelivery(lost, com.kzaller.parlor.data.Delivery.FAILED, com.kzaller.parlor.data.Delivery.SENDING))
        db.close()
    }

    @Test fun `discord words`() {
        var shown = false
        val t = discord("**hi** ||secret|| `a*b*c` <:pog:12345> 2*3*4 snake_case_name https://x.com/a_b_c", Color.White) { shown = true }
        assertEquals("hi secret a*b*c :pog: 2*3*4 snake_case_name https://x.com/a_b_c", t.text)
        assertEquals(FontWeight.Bold, t.spanStyles.first { it.start == 0 }.item.fontWeight)
        assertEquals(2, t.getLinkAnnotations(0, t.length).size)
        assertFalse(shown)
        assertEquals(1, discord("||secret|| https://x.com", Color.White, null).let { it.getLinkAnnotations(0, it.length).size })
    }

    @Test fun `only a few emoji alone are drawn big`() {
        for (s in listOf("\uD83D\uDE02", "\u2764\uFE0F", "\uD83D\uDE02 \uD83D\uDE02", "\uD83D\uDC4D\uD83C\uDFFD")) assertTrue(s, justEmoji(s))
        for (s in listOf("ok \uD83D\uDE02", "", "123", "...", "\uD83D\uDE02".repeat(5))) assertFalse(s, justEmoji(s))
    }
}
