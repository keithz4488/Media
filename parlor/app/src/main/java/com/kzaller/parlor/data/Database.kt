package com.kzaller.parlor.data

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
)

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
)

data class InboxRow(
    @Embedded val conversation: Conversation,
    @ColumnInfo(name = "unread") val unread: Int,
)

/** One message found both in an RCS group from the phone's store and in a chat known from notifications. */
data class SameMessage(val groupChat: String, val groupMessage: Long, val seenChat: String, val seenMessage: Long)

private const val ROW = """SELECT c.*, (SELECT COUNT(*) FROM messages m
    WHERE m.conversationId = c.id AND m.fromMe = 0 AND m.at > c.readAt) AS unread
    FROM conversations c """

@Dao
interface ParlorDao {
    @Query("$ROW WHERE c.lastAt > 0 ORDER BY c.lastAt DESC")
    fun inbox(): Flow<List<InboxRow>>

    /** [pattern] is a LIKE pattern whose wildcards are escaped with a backslash. */
    @Query(
        """$ROW WHERE c.title LIKE :pattern ESCAPE '\' OR EXISTS (SELECT 1 FROM messages m
        WHERE m.conversationId = c.id AND m.text LIKE :pattern ESCAPE '\')
        ORDER BY c.lastAt DESC LIMIT 100""",
    )
    fun search(pattern: String): Flow<List<InboxRow>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun watchConversation(id: String): Flow<Conversation?>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY at DESC, id DESC LIMIT :limit")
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

    @Query("SELECT * FROM messages WHERE conversationId = :id AND notifKey IS NOT NULL AND providerKey IS NULL ORDER BY at")
    suspend fun onlyNotified(id: String): List<Message>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY at DESC, id DESC LIMIT 1")
    suspend fun latest(id: String): Message?

    @Query("SELECT sender FROM messages WHERE conversationId = :id AND fromMe = 0 AND sender IS NOT NULL GROUP BY sender ORDER BY COUNT(*) DESC LIMIT 4")
    suspend fun senders(id: String): List<String>

    @Query("UPDATE messages SET sender = NULL WHERE conversationId = :id AND sender = :name")
    suspend fun forgetSender(id: String, name: String)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("SELECT MIN(m.at) FROM messages m JOIN conversations c ON c.id = m.conversationId WHERE c.id = :id AND m.fromMe = 0 AND m.at > c.readAt")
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
    suspend fun moveDelivery(id: Long, from: Delivery, to: Delivery)

    @Query("UPDATE messages SET delivery = 'FAILED' WHERE id = :id")
    suspend fun markFailed(id: Long)

    @Query("DELETE FROM messages") suspend fun deleteMessages()
    @Query("DELETE FROM conversations") suspend fun deleteConversations()
}

@Database(entities = [Conversation::class, Message::class], version = 1, exportSchema = false)
abstract class ParlorDatabase : RoomDatabase() {
    abstract fun dao(): ParlorDao
}
