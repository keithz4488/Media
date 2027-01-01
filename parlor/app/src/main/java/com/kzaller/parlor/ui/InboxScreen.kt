package com.kzaller.parlor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInbox
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kzaller.parlor.data.InboxRow
import com.kzaller.parlor.data.Source
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

class InboxActions(
    val open: (String) -> Unit = {},
    val filter: (Source?) -> Unit = {},
    val query: (String) -> Unit = {},
    val showArchived: (Boolean) -> Unit = {},
    val pin: (String, Boolean) -> Unit = { _, _ -> },
    val archive: (String, Boolean) -> Unit = { _, _ -> },
    val markRead: (String) -> Unit = {},
    val settings: () -> Unit = {},
    /** Null when texts are off or not permitted. */
    val newText: (() -> Unit)? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InboxScreen(state: InboxState, actions: InboxActions, selected: String? = null) {
    val haze = remember { HazeState() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var held by remember { mutableStateOf<InboxRow?>(null) }
    val stopSearch = { searching = false; actions.query("") }
    BackHandler(searching) { stopSearch() }
    BackHandler(state.showArchived && !searching) { actions.showArchived(false) }

    LitRoom(state.filter) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        LazyColumn(
            Modifier.fillMaxSize().hazeSource(haze),
            contentPadding = PaddingValues(top = insets.calculateTopPadding() + 12.dp, bottom = insets.calculateBottomPadding() + 104.dp),
        ) {
            item(key = "header") {
                if (searching) SearchField(state.query, actions.query, stopSearch)
                else Header(state, onSearch = { searching = true }, onSettings = actions.settings)
            }
            if (state.pinned.isNotEmpty()) item(key = "pinned") {
                LazyRow(
                    Modifier.padding(bottom = 12.dp).animateItem(),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(state.pinned, key = { it.conversation.id }) { row ->
                        PinnedChat(row, Modifier.animateItem(), { actions.open(row.conversation.id) }, { held = row })
                    }
                }
            }
            items(state.rows, key = { it.conversation.id }) { row ->
                ChatRow(
                    row, selected == row.conversation.id, Modifier.animateItem(),
                    onClick = { actions.open(row.conversation.id) }, onHold = { held = row },
                )
            }
            if (!state.loading && state.rows.isEmpty() && state.pinned.isEmpty()) item(key = "empty") { Empty(state) }
            if (state.query.isBlank() && (state.archivedCount > 0 || state.showArchived)) item(key = "archive") {
                Text(
                    if (state.showArchived) "Back to inbox" else "Archived (${state.archivedCount})",
                    Modifier.fillMaxWidth().clickable { actions.showArchived(!state.showArchived) }.padding(20.dp),
                    style = MaterialTheme.typography.labelLarge, color = LocalRoom.current.quiet, textAlign = TextAlign.Center,
                )
            }
        }

        Row(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Dock(state, actions.filter, Modifier.glass(haze, CircleShape))
            actions.newText?.let { start ->
                val lamp = LocalRoom.current.lamp(Source.TEXTS)
                Box(
                    Modifier.size(60.dp).clip(CircleShape).background(lamp.bubble).clickable(role = Role.Button, onClick = start),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Edit, "New text", tint = lamp.onBubble) }
            }
        }
    }
    held?.let { HeldSheet(it, actions) { held = null } }
}

@Composable
private fun Header(state: InboxState, onSearch: () -> Unit, onSettings: () -> Unit) {
    val room = LocalRoom.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 18.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                if (state.showArchived) "Archived" else state.filter?.label ?: "Parlor",
                Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, maxLines = 1,
            )
            val waiting = state.filter?.let { state.unread[it] ?: 0 } ?: state.unread.values.sum()
            if (!state.loading && !state.showArchived) Text(
                when (waiting) { 0 -> "All caught up"; 1 -> "1 unread chat"; else -> "$waiting unread chats" },
                style = MaterialTheme.typography.bodyMedium, color = room.quiet,
            )
        }
        IconButton(onSearch) { Icon(Icons.Rounded.Search, "Search") }
        IconButton(onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val room = LocalRoom.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp).fillMaxWidth().clip(CircleShape).background(room.raised).padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = room.quiet)
        Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (query.isEmpty()) Text("Search people and messages", style = MaterialTheme.typography.bodyLarge, color = room.quiet, maxLines = 1)
            BasicTextField(
                query, onQuery, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search people and messages" },
                singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = room.ink), cursorBrush = SolidColor(room.ink),
            )
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Close search") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedChat(row: InboxRow, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    val room = LocalRoom.current
    val c = row.conversation
    Column(
        modifier.width(88.dp).clip(RoundedCornerShape(24.dp))
            .combinedClickable(onClick = onClick, onLongClick = onHold, onLongClickLabel = "Chat options").padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(c, 68.dp)
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (row.unread > 0) {
                Box(Modifier.size(7.dp).background(room.lamp(c.source).light, CircleShape).semantics { contentDescription = "Unread" })
                Spacer(Modifier.width(5.dp))
            }
            Text(
                if (c.isGroup) c.title else c.title.substringBefore(' '), Modifier.widthIn(max = 70.dp),
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(row: InboxRow, selected: Boolean, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    val room = LocalRoom.current
    val c = row.conversation
    val unread = row.unread > 0
    val fill by animateColorAsState(if (selected) room.raised else Color.Transparent, label = "selected")
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(24.dp)).background(fill)
            .combinedClickable(onClick = onClick, onLongClick = onHold, onLongClickLabel = "Chat options")
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(c, 54.dp)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    shortTime(LocalContext.current, c.lastAt), Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.labelMedium, color = if (unread) room.lamp(c.source).light else room.quiet,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val who = when {
                    c.lastFromMe -> "You: "
                    c.isGroup && c.lastSender != null -> c.lastSender.substringBefore(' ') + ": "
                    else -> ""
                }
                Text(
                    who + c.lastText.replace('\n', ' '), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = if (unread) room.ink else room.quiet, fontWeight = if (unread) FontWeight(500) else null,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (unread) {
                    val lamp = room.lamp(c.source)
                    Box(
                        Modifier.padding(start = 10.dp).heightIn(min = 22.dp).widthIn(min = 22.dp).background(lamp.bubble, CircleShape)
                            .padding(horizontal = 6.dp).semantics { contentDescription = "${row.unread} unread" },
                        contentAlignment = Alignment.Center,
                    ) { Text(if (row.unread > 99) "99+" else "${row.unread}", style = MaterialTheme.typography.labelSmall, color = lamp.onBubble) }
                }
            }
        }
    }
}

@Composable
private fun Dock(state: InboxState, onFilter: (Source?) -> Unit, modifier: Modifier) {
    Row(modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        DockItem("All", rememberVectorPainter(Icons.Rounded.AllInbox), null, state.filter == null, false) { onFilter(null) }
        for (s in state.sources) {
            DockItem(s.label, painterResource(s.mark), s, state.filter == s, (state.unread[s] ?: 0) > 0) { onFilter(s) }
        }
    }
}

@Composable
private fun DockItem(label: String, icon: Painter, source: Source?, selected: Boolean, unread: Boolean, onClick: () -> Unit) {
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    val fill by animateColorAsState(
        when { !selected -> Color.Transparent; source == null -> room.ink; else -> lamp.bubble }, label = "dock fill",
    )
    val tint by animateColorAsState(
        when { !selected -> room.quiet; source == null -> room.ground; else -> lamp.onBubble }, label = "dock tint",
    )
    Box {
        Row(
            Modifier.height(48.dp).widthIn(min = 48.dp).clip(CircleShape).background(fill)
                .selectable(selected, role = Role.Tab, onClick = onClick)
                .semantics { contentDescription = if (unread) "$label, unread" else label }
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
            AnimatedVisibility(selected, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                Text(label, Modifier.padding(start = 8.dp, end = 3.dp), style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1, softWrap = false)
            }
        }
        if (unread && !selected) Box(Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 9.dp).size(8.dp).background(lamp.light, CircleShape))
    }
}

@Composable
private fun Empty(state: InboxState) {
    val (title, body) = when {
        state.query.isNotBlank() -> "Nothing found" to "No names or messages match \"${state.query.trim()}\"."
        state.showArchived -> "Nothing archived" to "Hold a chat in your inbox to archive it."
        state.filter == null || state.filter == Source.TEXTS -> "No messages yet" to "New messages show up here as they arrive. If you expected some already, check what is connected in Settings."
        else -> "Nothing from ${state.filter.label} yet" to "${state.filter.label} chats appear here from the next message you receive."
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 48.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = LocalRoom.current.quiet)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HeldSheet(row: InboxRow, actions: InboxActions, onDone: () -> Unit) {
    val c = row.conversation
    ModalBottomSheet(onDone) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(c.title, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SheetAction(Icons.Rounded.PushPin, if (c.pinned) "Unpin" else "Pin to top") { actions.pin(c.id, !c.pinned); onDone() }
            if (row.unread > 0) SheetAction(Icons.Rounded.DoneAll, "Mark as read") { actions.markRead(c.id); onDone() }
            SheetAction(if (c.archived) Icons.Rounded.Unarchive else Icons.Rounded.Archive, if (c.archived) "Move to inbox" else "Archive") {
                actions.archive(c.id, !c.archived); onDone()
            }
        }
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Text(label, Modifier.padding(start = 18.dp), style = MaterialTheme.typography.bodyLarge)
    }
}
