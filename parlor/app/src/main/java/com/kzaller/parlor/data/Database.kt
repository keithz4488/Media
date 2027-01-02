package com.kzaller.parlor.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations", indices = [Index("smsThreadId"), Index("lastAt")])
data class Conversation(
    @PrimaryKey val id: String,
    val source: Source,
    val title: String,
    val isGroup: Boolean = false,
    /** Phone number, for one-to-one texts only. An RCS group has its code here instead; see [isRcsGroup]. */
    val address: String? = null,
    val smsThreadId: Long? = null,
    /** A content:// or file:// picture. */
    val avatar: String? = null,
    val lastText: String = "",
    val lastSender: String? = null,
    val lastFromMe: Boolean = false,
    val lastAt: Long = 0,
    val readAt: Long = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    /** What you call this chat, whatever its app says. */
    val nickname: String? = null,
    /** No alerts before this time. */
    @ColumnInfo(defaultValue = "0") val mutedUntil: Long = 0,
    /** Typed but not sent. */
    @ColumnInfo(defaultValue = "") val draft: String = "",
    /** Discord's id for it, if this is a channel your bot reads. */
    val channel: String? = null,
)

val Conversation.name get() = nickname ?: title
fun Conversation.muted(now: Long = System.currentTimeMillis()) = mutedUntil > now

enum class Delivery { RECEIVED, SENDING, SENT, FAILED }

/**
 * The same text message can reach us twice: from the phone's SMS store and from a notification.
 * Each route has its own key, so one row can carry both and never show up double.
 */
@Entity(
    tableName = "messages",
    indices = [
        Index("conversationId", "at"),
        Index("providerKey", unique = true),
        Index("notifKey", unique = true),
    ],
)
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: String,
    val sender: String? = null,
    val text: String,
    val at: Long,
    val fromMe: Boolean = false,
    val delivery: Delivery = Delivery.RECEIVED,
    val attachment: String? = null,
    val providerKey: String? = null,
    val notifKey: String? = null,
    /** Deleted here. The row stays, because its keys are what stop the same message from coming back. */
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    /** Set when this is only an emoji you hung on another message: that message's id. */
    val reactsTo: Long? = null,
    /** Everything in the message besides words, when there is more to it than the one picture in [attachment]. See [parts]. */
    val media: String? = null,
    /** How many of each, where only that is known. See [tallies]. */
    val reactions: String? = null,
)

enum class Stage { WAITING, SENDING, /** Its time came and it could not go. */ MISSED, /** Textris was stopped halfway, so it may have gone. */ UNSURE }

/** Written now, to go out around [at]. */
@Entity(tableName = "scheduled")
data class Scheduled(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: String,
    val text: String,
    val at: Long,
    val stage: Stage = Stage.WAITING,
)

data class InboxRow(
    @Embedded val conversation: Conversation,
    @ColumnInfo(name = "unread") val unread: Int,
)

/** One message found both in an RCS group from the phone's store and in a chat known from notifications. */
data class SameMessage(val groupChat: String, val groupMessage: Long, val seenChat: String, val seenMessage: Long)

private const val ROW = """SELECT c.*, (SELECT COUNT(*) FROM messages m
    WHERE m.conversationId = c.id AND m.fromMe = 0 AND m.hidden = 0 AND m.at > c.readAt) AS unread
    FROM conversations c """

@Dao
interface ParlorDao {
    @Query("$ROW WHERE c.lastAt > 0 ORDER BY c.lastAt DESC")
    fun inbox(): Flow<List<InboxRow>>

    /** [pattern] is a LIKE pattern whose wildcards are escaped with a backslash. */
    @Query(
        """$ROW WHERE c.title LIKE :pattern ESCAPE '\' OR c.nickname LIKE :pattern ESCAPE '\' OR EXISTS (SELECT 1 FROM messages m
        WHERE m.conversationId = c.id AND m.hidden = 0 AND m.text LIKE :pattern ESCAPE '\')
        ORDER BY c.lastAt DESC LIMIT 100""",
    )
    fun search(pattern: String): Flow<List<InboxRow>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun watchConversation(id: String): Flow<Conversation?>

    @Query("SELECT * FROM messages WHERE conversationId = :id AND hidden = 0 ORDER BY at DESC, id DESC LIMIT :limit")
    fun watchMessages(id: String, limit: Int): Flow<List<Message>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun conversation(id: String): Conversation?

    @Query("SELECT * FROM conversations WHERE smsThreadId = :threadId LIMIT 1")
    suspend fun byThread(threadId: Long): Conversation?

    @Query("SELECT * FROM conversations WHERE smsThreadId IS NOT NULL")
    suspend fun smsConversations(): List<Conversation>

    @Query("SELECT * FROM conversations WHERE source = :source AND title = :title")
    suspend fun byTitle(source: Source, title: String): List<Conversation>

    /** Chats that came from an export file and have not been seen live yet. */
    @Query("SELECT * FROM conversations WHERE source = :source AND id LIKE :source || ':import:%'")
    suspend fun imported(source: Source): List<Conversation>

    @Query("UPDATE conversations SET id = :to WHERE id = :from")
    suspend fun renameConversation(from: String, to: String)

    @Query("UPDATE messages SET conversationId = :to WHERE conversationId = :from")
    suspend fun moveMessages(from: String, to: String)

    /** CROSS JOIN keeps SQLite starting from the few notified messages rather than the whole history. */
    @Query(
        """SELECT p.conversationId AS groupChat, p.id AS groupMessage, n.conversationId AS seenChat, n.id AS seenMessage
        FROM conversations s CROSS JOIN messages n ON n.conversationId = s.id CROSS JOIN conversations g CROSS JOIN messages p ON p.conversationId = g.id
        WHERE s.source = 'TEXTS' AND s.isGroup = 1 AND n.notifKey IS NOT NULL AND n.providerKey IS NULL AND n.text != ''
        AND g.id IN (:groups) AND s.id NOT IN (:groups) AND p.at BETWEEN n.at - :window AND n.at + :window
        AND p.providerKey IS NOT NULL AND p.fromMe = n.fromMe AND p.text = n.text""",
    )
    suspend fun sameMessages(groups: List<String>, window: Long): List<SameMessage>

    @Query(
        """SELECT EXISTS (SELECT 1 FROM messages WHERE conversationId = :id AND providerKey IS NOT NULL
        AND fromMe = :fromMe AND text = :text AND at BETWEEN :from AND :to)""",
    )
    suspend fun holds(id: String, text: String, fromMe: Boolean, from: Long, to: Long): Boolean

    @Query("SELECT * FROM messages WHERE conversationId = :id AND (notifKey IS NOT NULL OR fromMe = 1) AND providerKey IS NULL ORDER BY at")
    suspend fun onlyNotified(id: String): List<Message>

    @Query("SELECT * FROM messages WHERE conversationId = :id AND hidden = 0 ORDER BY at DESC, id DESC LIMIT 1")
    suspend fun latest(id: String): Message?

    @Query("SELECT sender FROM messages WHERE conversationId = :id AND fromMe = 0 AND sender IS NOT NULL GROUP BY sender ORDER BY COUNT(*) DESC LIMIT 4")
    suspend fun senders(id: String): List<String>

    @Query("UPDATE messages SET sender = NULL WHERE conversationId = :id AND sender = :name")
    suspend fun forgetSender(id: String, name: String)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("SELECT MIN(at) FROM messages WHERE conversationId = :id")
    suspend fun oldest(id: String): Long?

    @Query("SELECT MIN(m.at) FROM messages m JOIN conversations c ON c.id = m.conversationId WHERE c.id = :id AND m.fromMe = 0 AND m.hidden = 0 AND m.at > c.readAt")
    suspend fun oldestUnread(id: String): Long?

    @Query("UPDATE conversations SET readAt = MAX(readAt, :at) WHERE id = :id")
    suspend fun readUpTo(id: String, at: Long)

    @Insert suspend fun insert(conversation: Conversation)
    @Update suspend fun update(conversation: Conversation)

    @Insert suspend fun insert(message: Message): Long
    @Update suspend fun update(message: Message)

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun message(id: Long): Message?

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessage(id: Long)

    @Query("SELECT * FROM messages WHERE providerKey = :key")
    suspend fun byProviderKey(key: String): Message?

    @Query("SELECT * FROM messages WHERE notifKey = :key")
    suspend fun byNotifKey(key: String): Message?

    @Query(
        """SELECT * FROM messages WHERE conversationId = :conversationId AND providerKey IS NULL
        AND fromMe = :fromMe AND text = :text AND at BETWEEN :from AND :to ORDER BY ABS(at - :at) LIMIT 1""",
    )
    suspend fun claimForProvider(conversationId: String, fromMe: Boolean, text: String, at: Long, from: Long, to: Long): Message?

    @Query(
        """SELECT * FROM messages WHERE conversationId = :conversationId AND notifKey IS NULL
        AND fromMe = :fromMe AND text = :text AND at BETWEEN :from AND :to ORDER BY ABS(at - :at) LIMIT 1""",
    )
    suspend fun claimForNotif(conversationId: String, fromMe: Boolean, text: String, at: Long, from: Long, to: Long): Message?

    @Query("SELECT * FROM messages WHERE conversationId = :id AND fromMe = 0 ORDER BY at DESC, id DESC LIMIT 1")
    suspend fun latestInbound(id: String): Message?

    @Query("UPDATE conversations SET readAt = MAX(:now, lastAt) WHERE id = :id")
    suspend fun markRead(id: String, now: Long)

    @Query("UPDATE conversations SET readAt = MAX(:now, lastAt) WHERE source = :source")
    suspend fun markSourceRead(source: Source, now: Long)

    @Query("UPDATE conversations SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("UPDATE conversations SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: String, archived: Boolean)

    @Query("UPDATE messages SET delivery = :to WHERE id = :id AND delivery = :from")
    suspend fun moveDelivery(id: Long, from: Delivery, to: Delivery): Int

    /** Sends whose outcome never came back: the phone's own copy proves it went, and silence this long means it did not. */
    @Query(
        """UPDATE messages SET delivery = CASE WHEN providerKey IS NOT NULL THEN 'SENT' ELSE 'FAILED' END
        WHERE delivery = 'SENDING' AND (providerKey IS NOT NULL OR at < :before)""",
    )
    suspend fun settle(before: Long)

    @Query("UPDATE messages SET delivery = 'FAILED' WHERE id = :id")
    suspend fun markFailed(id: Long)

    @Query("SELECT * FROM conversations WHERE lastAt > 0 ORDER BY lastAt DESC")
    suspend fun recent(): List<Conversation>

    @Query("SELECT * FROM messages WHERE conversationId = :id AND hidden = 0 AND text LIKE :pattern ESCAPE '\\' ORDER BY at DESC, id DESC LIMIT 200")
    suspend fun find(id: String, pattern: String): List<Message>

    @Query("SELECT * FROM messages WHERE conversationId = :id AND hidden = 0 AND (attachment IS NOT NULL OR media LIKE '%video/%') ORDER BY at DESC, id DESC LIMIT 500")
    suspend fun pictures(id: String): List<Message>

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :id AND hidden = 0 AND at >= :at")
    suspend fun countSince(id: String, at: Long): Int

    /** Back to just before their newest message. */
    @Query("UPDATE conversations SET readAt = COALESCE((SELECT MAX(at) FROM messages WHERE conversationId = :id AND fromMe = 0 AND hidden = 0) - 1, readAt) WHERE id = :id")
    suspend fun markUnread(id: String)

    @Query("UPDATE conversations SET nickname = :name WHERE id = :id")
    suspend fun setNickname(id: String, name: String?)

    @Query("UPDATE conversations SET mutedUntil = :until WHERE id = :id")
    suspend fun setMuted(id: String, until: Long)

    @Query("UPDATE conversations SET draft = :text WHERE id = :id")
    suspend fun setDraft(id: String, text: String)

    @Query("UPDATE messages SET hidden = 1 WHERE id = :id")
    suspend fun hide(id: Long)

    @Query("UPDATE messages SET hidden = 1 WHERE conversationId = :id")
    suspend fun hideAll(id: String)

    /** Empties deleted messages once their other copy, matched by its words, can no longer be on the way. */
    @Query("UPDATE messages SET text = '', attachment = NULL, media = NULL, sender = NULL WHERE hidden = 1 AND at < :before")
    suspend fun wipeHidden(before: Long)

    @Query("SELECT * FROM conversations WHERE channel = :channel LIMIT 1")
    suspend fun byChannel(channel: String): Conversation?

    @Query("SELECT * FROM conversations WHERE source = 'DISCORD' AND channel IS NULL AND id LIKE '%' || :channel || '%' ORDER BY id LIKE '%:chat:%' DESC LIMIT 1")
    suspend fun discordNamed(channel: String): Conversation?

    @Query("SELECT providerKey FROM messages WHERE conversationId = :id AND providerKey LIKE 'file:discord:%' ORDER BY at DESC LIMIT 1")
    suspend fun newestFrom(id: String): String?

    @Query("SELECT providerKey FROM messages WHERE conversationId = :id AND providerKey LIKE 'file:discord:%' ORDER BY at LIMIT 1")
    suspend fun oldestFrom(id: String): String?

    @Query("SELECT * FROM messages WHERE conversationId = :id AND providerKey LIKE 'file:discord:%' AND hidden = 0 AND at BETWEEN :from AND :to")
    suspend fun fromDiscord(id: String, from: Long, to: Long): List<Message>

    @Query("SELECT * FROM messages WHERE conversationId = :id AND fromMe = :fromMe AND at BETWEEN :from AND :to")
    suspend fun near(id: String, fromMe: Boolean, from: Long, to: Long): List<Message>

    /** Seen only in Discord's notifications. */
    @Query("""SELECT m.* FROM conversations c CROSS JOIN messages m ON m.conversationId = c.id WHERE c.source = 'DISCORD' AND c.channel IS NULL
        AND m.notifKey IS NOT NULL AND m.providerKey IS NULL AND m.at BETWEEN :from AND :to""")
    suspend fun discordNotified(from: Long, to: Long): List<Message>

    @Insert suspend fun insert(scheduled: Scheduled): Long

    @Query("SELECT * FROM scheduled WHERE conversationId = :id ORDER BY at DESC, id DESC")
    fun watchScheduled(id: String): Flow<List<Scheduled>>

    @Query("SELECT * FROM scheduled WHERE id = :id")
    suspend fun scheduled(id: Long): Scheduled?

    @Query("SELECT * FROM scheduled WHERE stage = :stage AND at <= :by ORDER BY at, id")
    suspend fun scheduled(stage: Stage, by: Long): List<Scheduled>

    @Query("SELECT MIN(at) FROM scheduled WHERE stage = 'WAITING'")
    suspend fun nextScheduled(): Long?

    /** Returns 1 to only one caller, and only if nothing was changed since it was read: what keeps a message from going out twice. */
    @Query("UPDATE scheduled SET stage = :to WHERE id = :id AND stage = :from AND text = :text AND at = :at")
    suspend fun claim(id: Long, text: String, at: Long, from: Stage, to: Stage): Int

    @Query("UPDATE scheduled SET text = :text, at = :at, stage = 'WAITING' WHERE id = :id AND stage != 'SENDING'")
    suspend fun reschedule(id: Long, text: String, at: Long): Int

    @Query("DELETE FROM scheduled WHERE id = :id AND stage != 'SENDING'")
    suspend fun unschedule(id: Long): Int

    @Query("DELETE FROM scheduled WHERE id = :id")
    suspend fun deleteScheduled(id: Long)

    @Query("UPDATE scheduled SET conversationId = :to WHERE conversationId = :from")
    suspend fun moveScheduled(from: String, to: String)

    @Query("DELETE FROM scheduled WHERE conversationId = :id")
    suspend fun unscheduleAll(id: String)

    @Query("DELETE FROM scheduled") suspend fun deleteScheduled()
    @Query("DELETE FROM messages") suspend fun deleteMessages()
    @Query("DELETE FROM conversations") suspend fun deleteConversations()
}

@Database(entities = [Conversation::class, Message::class, Scheduled::class], version = 5, exportSchema = false)
abstract class ParlorDatabase : RoomDatabase() {
    abstract fun dao(): ParlorDao

    companion object {
        val TO_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN channel TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN reactions TEXT")
            }
        }
        val TO_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN media TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS scheduled (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversationId TEXT NOT NULL, text TEXT NOT NULL, at INTEGER NOT NULL, stage TEXT NOT NULL)")
            }
        }
        val TO_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE messages ADD COLUMN reactsTo INTEGER")
        }
        val TO_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN nickname TEXT")
                db.execSQL("ALTER TABLE conversations ADD COLUMN mutedUntil INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN draft TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
