package com.kzaller.parlor.data

import kotlin.math.abs
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import android.telephony.PhoneNumberUtils
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Copies SMS and MMS out of the phone's own message store. Read-only: your normal texting app
 * stays the default and keeps working exactly as before.
 */
class SmsSync(
    private val context: Context,
    private val store: MessageStore,
    private val contacts: Contacts,
    private val prefs: Prefs,
) {
    private val dao = store.dao
    private val lock = Mutex()
    private val groups = RcsGroups(store)
    private var namesChecked = false

    fun permitted() = context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun recheckNames() {
        contacts.forget()
        namesChecked = false
    }

    /** Returns false if an MMS was still being written and another pass is needed shortly. */
    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        if (!permitted() || Source.TEXTS !in prefs.sources.value) return@withContext true
        lock.withLock {
            try {
                val firstTime = prefs.lastSmsId < 0
                val check = !namesChecked
                if (check) {
                    refreshNames()
                    namesChecked = true
                }
                if (firstTime) prefs.mediaFilledIn = true
                else if (!prefs.mediaFilledIn) {
                    // Once only, even if it fails: the messages themselves are all there without it.
                    try {
                        fillInMedia()
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        Log.w("Parlor", "Could not look for older videos", e)
                    }
                    prefs.mediaFilledIn = true
                }
                val recipients = lazy { loadRecipients() }
                val (lastSms, lastMms, complete) = store.transaction {
                    val sms = importSms(recipients)
                    val (mms, done) = importMms(recipients)
                    if (firstTime) dao.markSourceRead(Source.TEXTS, System.currentTimeMillis())
                    Triple(sms, mms, done)
                }
                groups.tidy()
                // Chats that notifications started apart from the phone's own thread with the same person.
                if (check) for (c in dao.recent()) if (c.source == Source.TEXTS && !c.isGroup && c.smsThreadId == null) runCatching { homeOf(c.title, emptyList(), null, recipients) }
                prefs.lastSmsId = lastSms
                prefs.lastMmsId = lastMms
                complete
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // Some manufacturers' stores are missing columns; keep the app usable regardless.
                Log.w("Parlor", "Could not read texts", e)
                true
            }
        }
    }

    /** Everyone in a group text. Empty if any of them is unknown, rather than leave someone out. */
    suspend fun recipients(threadId: Long): List<String> = withContext(Dispatchers.IO) {
        if (!permitted()) return@withContext emptyList()
        runCatching { loadRecipients()[threadId].orEmpty() }.getOrDefault(emptyList()).ifEmpty { prefs.startedWith(threadId) }
            .takeIf { all -> all.none { it.isBlank() || isRcsGroup(it) } }.orEmpty()
    }

    /** Finds or starts the chat with these phone numbers: a group text if there are several. Returns its id. */
    suspend fun open(numbers: List<String>): String? = withContext(Dispatchers.IO) {
        // Without what a contact may carry after a pause, such as an extension.
        val people = numbers.map { PhoneNumberUtils.extractNetworkPortion(it).ifEmpty { it } }
            .fold(emptyList<String>()) { all, n -> if (all.any { sameNumber(it, n) }) all else all + n }
        if (!permitted() || people.isEmpty()) return@withContext null
        lock.withLock {
            runCatching {
                // The phone knows its threads by who is in them, so this never starts a second one.
                val thread = Telephony.Threads.getOrCreateThreadId(context, people.toSet())
                if (people.size > 1) prefs.setStartedWith(thread, people)
                store.transaction { conversationFor(thread, lazy { mapOf(thread to people) }, null) }?.id
            }.onFailure { Log.w("Parlor", "Could not start a chat", it) }.getOrNull()
        }
    }

    /**
     * The phone's thread with the person a notification is about, which may know them by another name than the
     * notification does. A chat that was started apart from it is folded in. Null if there is none, or no telling.
     */
    suspend fun home(title: String, links: List<String>, holds: suspend (Conversation) -> Boolean): Conversation? = withContext(Dispatchers.IO) {
        if (!permitted()) return@withContext null
        lock.withLock { runCatching { homeOf(title, links, holds, lazy { loadRecipients() }) }.onFailure { Log.w("Parlor", "Could not match a chat", it) }.getOrNull() }
    }

    private suspend fun homeOf(title: String, links: List<String>, holds: (suspend (Conversation) -> Boolean)?, recipients: Lazy<Map<Long, List<String>>>): Conversation? {
        val numbers = contacts.numbers(title, links)
        val threads = if (numbers.isEmpty()) emptyList() else recipients.value.filterValues { all -> all.singleOrNull()?.let { one -> one.isNotBlank() && numbers.any { sameLine(it, one) } } == true }.keys
        // Someone with two numbers has two threads; the one in use is the one meant.
        val thread = if (threads.size < 2) threads.firstOrNull() else threads.maxByOrNull { newestIn(it) }
        return store.transaction {
            val found = (if (thread != null) conversationFor(thread, recipients, null) else null)
                ?: holds?.let { has -> dao.smsConversations().filter { !it.isGroup && alike(it.title, title) && has(it) }.singleOrNull() } ?: return@transaction null
            val apart = dao.byTitle(Source.TEXTS, title).filter { !it.isGroup && it.smsThreadId == null && it.id != found.id }.singleOrNull()
            if (apart != null) store.merge(found, apart) else found
        }
    }

    /** "Ana" and "Ana Diaz". */
    private fun alike(a: String, b: String): Boolean {
        val (x, y) = listOf(a, b).map { plain(it).split(' ').filter(String::isNotEmpty) }
        return x.isNotEmpty() && y.isNotEmpty() && x.zip(y).all { (p, q) -> p == q }
    }

    private fun newestIn(thread: Long): Long = context.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("date"), "thread_id = ?", arrayOf("$thread"), "date DESC")
        ?.use { if (it.moveToFirst()) it.getLong(0) else 0 } ?: 0

    /** The first import stops at the newest few thousand texts, so the rest of a chat is brought in when it comes up. */
    suspend fun fill(conversationId: String) = withContext(Dispatchers.IO) {
        if (!permitted()) return@withContext
        lock.withLock {
            val thread = dao.conversation(conversationId)?.smsThreadId?.takeIf { !prefs.filled(it) } ?: return@withLock
            runCatching {
                store.transaction {
                    // Old messages are not news.
                    dao.readUpTo(conversationId, (dao.oldest(conversationId) ?: System.currentTimeMillis()) - 1)
                    val recipients = lazy { loadRecipients() }
                    importSms(recipients, thread)
                    importMms(recipients, thread)
                }
                prefs.setFilled(thread)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Log.w("Parlor", "Could not bring in older texts", it) }
        }
    }

    /** What is new, or all of one [thread]. */
    private suspend fun importSms(recipients: Lazy<Map<Long, List<String>>>, thread: Long? = null): Long {
        val after = prefs.lastSmsId
        var highest = maxOf(after, 0)
        val columns = arrayOf("_id", "thread_id", "address", "body", "date", "type")
        context.contentResolver.query(Telephony.Sms.CONTENT_URI, columns, if (thread == null) "_id > ?" else "thread_id = ?", arrayOf("${thread ?: (after - OVERLAP)}"), "_id DESC")?.use { c ->
            var count = 0
            while (c.moveToNext() && count++ < IMPORT_LIMIT) {
                val id = c.getLong(0)
                highest = maxOf(highest, id)
                val known = dao.byProviderKey("sms:$id")
                if (known != null) {
                    if (abs(known.at - c.getLong(4)) < REUSED_MS) continue
                    // The phone gives a deleted text's number to the next one. Set the old key aside, still marked as from the store.
                    dao.update(known.copy(providerKey = "gone:sms:$id:${known.id}"))
                }
                val type = c.getInt(5)
                if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
                val address = c.getString(2)
                val conversation = conversationFor(c.getLong(1), recipients, address) ?: continue
                val mine = type != Telephony.Sms.MESSAGE_TYPE_INBOX
                store.ingest(
                    Message(
                        conversationId = conversation.id,
                        sender = address?.takeIf { !mine && !isRcsGroup(it) }?.let { contacts.lookup(it).name },
                        text = c.getString(3).orEmpty(),
                        at = c.getLong(4),
                        fromMe = mine,
                        delivery = when {
                            !mine -> Delivery.RECEIVED
                            type == Telephony.Sms.MESSAGE_TYPE_FAILED -> Delivery.FAILED
                            else -> Delivery.SENT
                        },
                        providerKey = "sms:$id",
                    ),
                )
            }
        }
        return highest
    }

    private suspend fun importMms(recipients: Lazy<Map<Long, List<String>>>, thread: Long? = null): Pair<Long, Boolean> {
        val after = prefs.lastMmsId
        var highest = maxOf(after, 0)
        var stillArriving = Long.MAX_VALUE
        // 128 = sent, 132 = downloaded. Anything else is a "you have a picture" stub.
        val where = (if (thread == null) "_id > ?" else "thread_id = ?") + " AND m_type IN (128, 132) AND msg_box != ${Telephony.Mms.MESSAGE_BOX_DRAFTS}"
        val columns = arrayOf("_id", "thread_id", "date", "msg_box")
        context.contentResolver.query(Telephony.Mms.CONTENT_URI, columns, where, arrayOf("${thread ?: (after - OVERLAP)}"), "_id DESC")?.use { c ->
            var count = 0
            while (c.moveToNext() && count++ < IMPORT_LIMIT / 4) {
                val id = c.getLong(0)
                highest = maxOf(highest, id)
                if (dao.byProviderKey("mms:$id") != null) continue
                val at = c.getLong(2) * 1000 // MMS dates are in seconds
                val mine = c.getInt(3) != Telephony.Mms.MESSAGE_BOX_INBOX
                val (text, parts) = readParts(id)
                if (text.isBlank() && parts.isEmpty()) {
                    if (System.currentTimeMillis() - at < 60_000) stillArriving = minOf(stillArriving, id)
                    continue
                }
                val from = if (mine) null else senderOf(id)
                val conversation = conversationFor(c.getLong(1), recipients, from) ?: continue
                store.ingest(
                    Message(
                        conversationId = conversation.id,
                        sender = from?.takeIf { !isRcsGroup(it) }?.let { contacts.lookup(it).name },
                        text = text,
                        at = at,
                        fromMe = mine,
                        delivery = if (mine) Delivery.SENT else Delivery.RECEIVED,
                        attachment = parts.picture(),
                        media = parts.more(),
                        providerKey = "mms:$id",
                    ),
                )
            }
        }
        // Stop just short of a half-written message so the next pass looks at it again.
        val complete = stillArriving == Long.MAX_VALUE
        return (if (complete) highest else minOf(highest, stillArriving - 1)) to complete
    }

    private fun readParts(id: Long): Pair<String, List<Part>> {
        val text = StringBuilder()
        val parts = mutableListOf<Part>()
        context.contentResolver.query(PARTS, arrayOf("_id", "ct", "text"), "mid = ?", arrayOf("$id"), null)?.use { c ->
            while (c.moveToNext()) {
                val type = typeOf(c.getString(1))
                if (type == "text/plain") c.getString(2)?.takeIf { it.isNotBlank() }?.let { text.append(if (text.isEmpty()) it else "\n$it") }
                else if (type != null) parts += Part(type, "$PARTS/${c.getLong(0)}")
            }
        }
        return text.toString() to parts
    }

    /** Null for the running order, which is not something to show. */
    private fun typeOf(ct: String?) = ct.orEmpty().substringBefore(';').trim().lowercase().takeIf { '/' in it && ' ' !in it && it != "application/smil" }

    private fun List<Part>.picture() = firstOrNull { it.isImage }?.uri

    /** One picture is said by the attachment alone. */
    private fun List<Part>.more() = takeUnless { it.size == 1 && it[0].isImage }?.packed()

    /** Earlier versions kept the first picture and the words "[Video]" or "[Audio]". One pass over the phone's list of parts mends that. */
    private suspend fun fillInMedia() {
        val found = LinkedHashMap<Long, MutableList<Part>>()
        context.contentResolver.query(PARTS, arrayOf("_id", "mid", "ct"), "ct NOT LIKE 'text/plain%' AND ct != 'application/smil'", null, null)?.use { c ->
            while (c.moveToNext()) typeOf(c.getString(2))?.let { found.getOrPut(c.getLong(1)) { mutableListOf() } += Part(it, "$PARTS/${c.getLong(0)}") }
        }
        store.transaction {
            val chats = mutableSetOf<String>()
            for ((id, parts) in found) {
                val media = parts.more() ?: continue
                val m = dao.byProviderKey("mms:$id")?.takeIf { !it.hidden && it.media == null } ?: continue
                val stand = listOfNotNull("[Video]".takeIf { parts.any(Part::isVideo) }, "[Audio]".takeIf { parts.any { it.type.startsWith("audio/") } })
                dao.update(m.copy(text = m.text.lines().filter { it !in stand }.joinToString("\n"), media = media))
                chats += m.conversationId
            }
            for (id in chats) store.refreshLast(id)
        }
    }

    /** 137 is the PDU header for "From". */
    private fun senderOf(id: Long): String? = context.contentResolver.query(
        Uri.parse("content://mms/$id/addr"), arrayOf("address"), "type = 137", null, null,
    )?.use { c -> if (c.moveToFirst()) c.getString(0)?.takeIf { it != "insert-address-token" } else null }

    private suspend fun conversationFor(threadId: Long, recipients: Lazy<Map<Long, List<String>>>, fallback: String?): Conversation? {
        dao.byThread(threadId)?.let { return it }
        val all = recipients.value[threadId].orEmpty()
        val people = all.filter { it.isNotBlank() }.ifEmpty { listOfNotNull(fallback) }
        if (people.isEmpty()) return null
        people.firstOrNull(::isRcsGroup)?.let { code ->
            return Conversation(
                id = "TEXTS:thread:$threadId", source = Source.TEXTS, title = UNNAMED_GROUP, isGroup = true, address = code, smsThreadId = threadId,
            ).also { dao.insert(it) }
        }
        val title = titleFor(people)
        val single = people.singleOrNull()?.takeIf { all.size <= 1 }
        val photo = single?.let { contacts.lookup(it).photo }
        // A notification may have opened this chat before the phone stored the message.
        val waiting = dao.byTitle(Source.TEXTS, title).filter { it.isGroup == (single == null) }.singleOrNull()?.takeIf { it.smsThreadId == null }
        if (waiting != null) {
            val adopted = waiting.copy(smsThreadId = threadId, address = single, isGroup = single == null, avatar = photo ?: waiting.avatar)
            dao.update(adopted)
            return adopted
        }
        return Conversation(
            id = "TEXTS:thread:$threadId", source = Source.TEXTS, title = title, isGroup = single == null,
            address = single, smsThreadId = threadId, avatar = photo,
        ).also { dao.insert(it) }
    }

    private fun titleFor(people: List<String>) = people.joinToString(", ") { contacts.lookup(it).name }

    /** Picks up renamed contacts and new photos. */
    private suspend fun refreshNames() {
        for (c in dao.smsConversations()) {
            val address = c.address?.takeIf { !isRcsGroup(it) } ?: continue
            val contact = contacts.lookup(address)
            if (contact.name != c.title || contact.photo != c.avatar) {
                dao.update(c.copy(title = contact.name, avatar = contact.photo ?: c.avatar))
            }
        }
    }

    /** A blank stands for someone the phone could not name, so that a group never passes for one person. */
    private fun loadRecipients(): Map<Long, List<String>> {
        val resolver = context.contentResolver
        val addresses = HashMap<String, String>()
        resolver.query(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address"), null, null, null)?.use { c ->
            while (c.moveToNext()) addresses[c.getString(0)] = c.getString(1).orEmpty()
        }
        val threads = HashMap<Long, List<String>>()
        resolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "recipient_ids"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                threads[c.getLong(0)] = c.getString(1).orEmpty().split(' ')
                    .filter { it.isNotBlank() }.map { addresses[it].orEmpty() }
            }
        }
        return threads
    }

    private companion object {
        const val IMPORT_LIMIT = 4000
        val PARTS: Uri = Uri.parse("content://mms/part")

        /** A message still on its way out is hidden from us, and turns up later under its old number. */
        const val OVERLAP = 200
        const val REUSED_MS = 10 * 60_000L
    }
}
