package com.kzaller.parlor.ui

import com.kzaller.parlor.data.Reactions
import com.kzaller.parlor.data.Replies
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.data.Attached
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.InboxRow
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.Mic
import com.kzaller.parlor.data.Recorder
import com.kzaller.parlor.data.Scheduled
import com.kzaller.parlor.data.only
import com.kzaller.parlor.data.parts
import com.kzaller.parlor.data.views
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.routeFor
import com.kzaller.parlor.notify.ParlorListenerService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [rows] is newest first and already limited to sources that are switched on. */
data class InboxState(
    val loading: Boolean = true,
    val sources: List<Source> = emptyList(),
    val query: String = "",
    val showArchived: Boolean = false,
    val rows: List<InboxRow> = emptyList(),
) {
    /** One per tab; null is everything together. */
    val tabs: List<Source?> = listOf(null) + sources
    val archived = rows.filter { it.conversation.archived }
    private val current = rows.filter { !it.conversation.archived }

    private fun on(tab: Source?) = current.filter { tab == null || it.conversation.source == tab }
    fun favorites(tab: Source?) = on(tab).filter { it.conversation.pinned }
    fun chats(tab: Source?) = on(tab).filter { !it.conversation.pinned }
    fun unreadChats(tab: Source?) = on(tab).count { it.unread > 0 }
}

data class ChatState(
    val conversation: Conversation,
    val messages: List<Message>, // newest first
    val route: Route,
    /** Whether this can go out without leaving for the other app. */
    val takes: (Attached) -> Boolean = { false },
    val scheduled: List<Scheduled> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class ParlorViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ParlorApplication
    private val dao = app.store.dao
    val prefs = app.prefs
    val history = app.history

    private val query = MutableStateFlow("")
    private val showArchived = MutableStateFlow(false)
    val openChat = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch { app.store.moved.collect { (from, to) -> if (openChat.value == from) openChat.value = to } }
    }

    private val rows: Flow<List<InboxRow>> = query.flatMapLatest {
        if (it.isBlank()) dao.inbox() else dao.search(MessageStore.likePattern(it))
    }

    val inbox = combine(rows, query, showArchived, prefs.sources) { all, query, archived, enabled ->
        buildInbox(all, query, archived, enabled)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxState())

    /** How far back the open chat is loaded; grows as you scroll up. */
    private val depth = MutableStateFlow(PAGE)

    val chat = openChat.flatMapLatest { id ->
        if (id == null) return@flatMapLatest flowOf(null)
        combine(
            dao.watchConversation(id),
            depth.flatMapLatest { dao.watchMessages(id, it) },
            app.notifications.handles,
            dao.watchScheduled(id),
        ) { c, messages, handles, scheduled ->
            c?.let {
                val newest = messages.firstOrNull { m -> !m.fromMe }
                ChatState(it, messages, routeFor(it, handles[id], app.sender.smsAllowed(), newest != null && newest.providerKey == null), { a -> app.sender.takes(it, a) }, scheduled)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setQuery(text: String) { query.value = text }
    fun setShowArchived(on: Boolean) { showArchived.value = on }

    fun open(id: String?) {
        depth.value = PAGE
        openChat.value = id
    }

    fun loadOlder() {
        val loaded = chat.value?.messages?.size ?: return
        if (loaded >= depth.value) depth.value += PAGE
    }

    /** The chat on screen needs no alert. */
    fun watching(id: String?) { app.alerts.watching = id }

    fun importHistory(files: List<android.net.Uri>) = app.scope.launch { app.history.import(files) }

    fun markRead(id: String) = viewModelScope.launch { app.markRead(id) }
    fun markUnread(id: String) = viewModelScope.launch { dao.markUnread(id) }
    fun mute(id: String, until: Long) = viewModelScope.launch {
        dao.setMuted(id, until)
        if (until > 0) app.alerts.cancel(id)
    }
    fun rename(id: String, name: String?) = viewModelScope.launch { dao.setNickname(id, name?.trim()?.ifEmpty { null }) }
    fun delete(messageId: Long) = app.scope.launch { app.store.delete(messageId) }
    fun deleteChat(id: String) = app.scope.launch {
        if (openChat.value == id) openChat.value = null
        app.alerts.cancel(id)
        app.store.deleteChat(id)
    }

    // On the app's scope, since it is saved as the chat closes.
    fun saveDraft(id: String, text: String) = app.scope.launch { dao.setDraft(id, text) }

    suspend fun find(id: String, words: String): List<Message> =
        if (words.isBlank()) emptyList() else dao.find(id, MessageStore.likePattern(words)).filter { it.reactsTo == null && Reactions.read(it.text) == null }
    /** One for each picture and video, though several may have come together. */
    suspend fun pictures(id: String) = dao.pictures(id).flatMap { m -> m.views.map(m::only) }
    suspend fun picture(address: String) = app.files.picture(address)
    suspend fun saveToGallery(address: String) = app.files.saveToGallery(address)
    fun lend(a: Attached) = app.files.share(a.path)

    /** Loads the open chat back as far as [m]. */
    fun reach(m: Message) = viewModelScope.launch { depth.value = maxOf(depth.value, dao.countSince(m.conversationId, m.at) + PAGE) }

    /** Every other chat. */
    suspend fun targets(from: String): List<Conversation> = dao.recent().filter {
        it.id != from && it.source in prefs.sources.value
    }

    private var carried: Pair<String, Attached>? = null
    fun carriedTo(id: String): Attached? = carried?.takeIf { it.first == id }?.second.also { if (it != null) carried = null }

    /** Opens [to] with [m] waiting in its message box, to be looked over and sent. */
    fun forward(to: Conversation, m: Message) = viewModelScope.launch {
        m.parts.firstOrNull()?.let { app.files.picture(it.uri) }?.let { carried = to.id to it }
        if (m.text.isNotEmpty()) dao.setDraft(to.id, Replies.body(m.text))
        open(to.id)
    }

    fun setPinned(id: String, on: Boolean) = viewModelScope.launch { dao.setPinned(id, on) }
    fun setArchived(id: String, on: Boolean) = viewModelScope.launch { dao.setArchived(id, on) }

    // On the app's scope, so leaving the screen cannot cut a send short.
    fun send(id: String, text: String) = app.scope.launch { app.sender.send(id, text) }
    fun react(id: String, to: Message, emoji: String) = app.scope.launch { app.sender.send(id, emoji, to.id) }
    fun retry(messageId: Long) = app.scope.launch { app.sender.retry(messageId) }

    fun startText(number: String) = viewModelScope.launch { app.sms.open(number)?.let(::open) }

    fun setSource(source: Source, on: Boolean) {
        prefs.setSource(source, on)
        if (on) {
            app.startTexts()
            ParlorListenerService.rescan()
        }
    }

    fun permissionsChanged() {
        app.sms.recheckNames()
        app.startTexts()
    }

    fun forgetEverything() = app.scope.launch {
        openChat.value = null
        app.forgetEverything()
        ParlorListenerService.rescan()
    }

    fun mic(c: Conversation): Mic = Recorder(app, app.files, c.source == Source.TEXTS, app.sender.voiceRoom(c))

    // On the app's scope, like any other send.
    fun schedule(id: String, text: String, at: Long) = app.scope.launch { app.scheduler.add(id, text, at) }
    fun reschedule(id: Long, text: String, at: Long) = app.scope.launch { app.scheduler.change(id, text, at) }
    fun unschedule(id: Long) = app.scope.launch { app.scheduler.cancel(id) }
    fun sendNow(id: Long) = app.scope.launch { app.scheduler.sendNow(id) }

    suspend fun attach(uri: android.net.Uri) = app.files.take(uri)

    /** Sends [a] from here if that can be done. Otherwise returns how to open the other app with it. */
    fun sendFile(c: Conversation, text: String, a: Attached): android.content.Intent? {
        if (!app.sender.takes(c, a)) return handOver(c, text, a)
        app.scope.launch { app.sender.sendFile(c.id, text, a) }
        return null
    }

    fun handOver(c: Conversation, text: String, a: Attached? = null) = app.files.handOver(c, app.notifications.handles.value[c.id], a, text)

    fun contentIntentFor(id: String) = app.notifications.handles.value[id]?.open

    private companion object { const val PAGE = 80 }
}

internal fun buildInbox(all: List<InboxRow>, query: String, showArchived: Boolean, enabled: Set<Source>) = InboxState(
    loading = false,
    sources = Source.entries.filter { it in enabled },
    query = query,
    showArchived = showArchived,
    rows = all.filter { it.conversation.source in enabled },
)
