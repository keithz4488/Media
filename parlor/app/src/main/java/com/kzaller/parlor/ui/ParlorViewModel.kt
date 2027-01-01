package com.kzaller.parlor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.data.Conversation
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

data class InboxState(
    val loading: Boolean = true,
    val sources: List<Source> = emptyList(),
    val filter: Source? = null,
    val query: String = "",
    val showArchived: Boolean = false,
    val pinned: List<InboxRow> = emptyList(),
    val rows: List<InboxRow> = emptyList(),
    val archivedCount: Int = 0,
    val unread: Map<Source, Int> = emptyMap(),
)

data class ChatState(
    val conversation: Conversation,
    val messages: List<Message>, // newest first
    val route: Route,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ParlorViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ParlorApplication
    private val dao = app.store.dao
    val prefs = app.prefs

    private val filter = MutableStateFlow<Source?>(null)
    private val query = MutableStateFlow("")
    private val showArchived = MutableStateFlow(false)
    val openChat = MutableStateFlow<String?>(null)

    private val rows: Flow<List<InboxRow>> = query.flatMapLatest {
        if (it.isBlank()) dao.inbox() else dao.search(MessageStore.likePattern(it))
    }

    val inbox = combine(rows, filter, query, showArchived, prefs.sources) { all, filter, query, archivedToo, enabled ->
        buildInbox(all, filter, query, archivedToo, enabled)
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
                ChatState(it, messages, routeFor(it, handles[id], app.sender.smsAllowed(), newest != null && newest.providerKey == null))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setFilter(source: Source?) { filter.value = source }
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

    fun markRead(id: String) = viewModelScope.launch {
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
        if (!on && filter.value == source) filter.value = null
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

    fun contentIntentFor(id: String) = app.notifications.handles.value[id]?.open

    private companion object { const val PAGE = 80 }
}

internal fun buildInbox(
    all: List<InboxRow>, filter: Source?, query: String, showArchived: Boolean, enabled: Set<Source>,
): InboxState {
    val visible = all.filter { it.conversation.source in enabled }
    val current = visible.filter { !it.conversation.archived }
    val inFilter = { r: InboxRow -> filter == null || r.conversation.source == filter }
    val searching = query.isNotBlank()
    val listed = (if (searching) visible else visible.filter { it.conversation.archived == showArchived }).filter(inFilter)
    val (pinned, rest) = if (searching || showArchived) emptyList<InboxRow>() to listed else listed.partition { it.conversation.pinned }
    return InboxState(
        loading = false,
        sources = Source.entries.filter { it in enabled },
        filter = filter,
        query = query,
        showArchived = showArchived,
        pinned = pinned,
        rows = rest,
        archivedCount = visible.count { it.conversation.archived && inFilter(it) },
        unread = current.groupBy { it.conversation.source }.mapValues { (_, r) -> r.count { it.unread > 0 } },
    )
}
