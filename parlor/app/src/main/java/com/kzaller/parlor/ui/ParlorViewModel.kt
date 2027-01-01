package com.kzaller.parlor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.data.Attached
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.takes
import com.kzaller.parlor.data.InboxRow
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.MessageStore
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
        ) { c, messages, handles ->
            c?.let {
                val newest = messages.firstOrNull { m -> !m.fromMe }
                ChatState(it, messages, routeFor(it, handles[id], app.sender.smsAllowed(), newest != null && newest.providerKey == null)) { a -> handles[id]?.takes(a) == true }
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

    fun markRead(id: String) = viewModelScope.launch {
        app.alerts.cancel(id)
        dao.markRead(id, System.currentTimeMillis())
        if (prefs.clearOriginals.value) {
            app.notifications.handles.value[id]?.let { ParlorListenerService.dismiss(it.notificationKey) }
        }
    }

    fun setPinned(id: String, on: Boolean) = viewModelScope.launch { dao.setPinned(id, on) }
    fun setArchived(id: String, on: Boolean) = viewModelScope.launch { dao.setArchived(id, on) }

    // On the app's scope, so leaving the screen cannot cut a send short.
    fun send(id: String, text: String) = app.scope.launch { app.sender.send(id, text) }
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

    suspend fun attach(uri: android.net.Uri) = app.files.take(uri)

    /** Sends [a] from here if the other app allows it. Otherwise returns how to open that app with it. */
    fun sendFile(c: Conversation, text: String, a: Attached): android.content.Intent? {
        val handle = app.notifications.handles.value[c.id]
        if (handle == null || !handle.takes(a)) return app.files.handOver(c, handle, a, text)
        app.scope.launch { app.sender.sendFile(c.id, text, a) }
        return null
    }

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
