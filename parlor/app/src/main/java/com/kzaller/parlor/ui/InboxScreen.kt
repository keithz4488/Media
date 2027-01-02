package com.kzaller.parlor.ui

import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.muted
import com.kzaller.parlor.data.name
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kzaller.parlor.R
import com.kzaller.parlor.data.InboxRow
import com.kzaller.parlor.data.Source
import kotlin.math.ceil
import kotlinx.coroutines.launch

class InboxActions(
    val open: (String) -> Unit = {},
    val query: (String) -> Unit = {},
    val showArchived: (Boolean) -> Unit = {},
    val favorite: (String, Boolean) -> Unit = { _, _ -> },
    val archive: (String, Boolean) -> Unit = { _, _ -> },
    val markRead: (String) -> Unit = {},
    val markUnread: (String) -> Unit = {},
    /** Until when; 0 turns alerts back on. */
    val mute: (String, Long) -> Unit = { _, _ -> },
    val rename: (String, String?) -> Unit = { _, _ -> },
    val delete: (String) -> Unit = {},
    val settings: () -> Unit = {},
    /** Null when texts are off or not permitted. */
    val newText: (() -> Unit)? = null,
)

@Composable
fun InboxScreen(state: InboxState, actions: InboxActions, selected: String? = null) {
    val room = LocalRoom.current
    val tabs = state.tabs
    val pager = rememberPagerState { tabs.size }
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var held by remember { mutableStateOf<InboxRow?>(null) }
    val stopSearch = { searching = false; actions.query("") }
    BackHandler(searching) { stopSearch() }
    BackHandler(state.showArchived && !searching) { actions.showArchived(false) }
    BackHandler(pager.currentPage != 0 && !searching && !state.showArchived) { scope.launch { pager.animateScrollToPage(0) } }

    // The band mixes the two neighbouring colours as you drag from one tab to the next.
    val at = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, tabs.lastIndex.toFloat())
    val single = searching || state.showArchived
    val from = room.band(if (single) null else tabs[at.toInt()])
    val to = room.band(if (single) null else tabs[ceil(at).toInt()])
    val part = at - at.toInt()
    val band = Band(
        lerp(from.fill, to.fill, part), if (part < 0.5f) from.ink else to.ink,
        if (part < 0.5f) from.chip else to.chip, if (part < 0.5f) from.onChip else to.onChip,
    )

    var runs by rememberSaveable { mutableIntStateOf(0) }
    // Once on opening, to say hello.
    LaunchedEffect(Unit) { if (runs == 0) runs = 1 }
    var gaming by rememberSaveable { mutableStateOf(false) }
    var treat by remember { mutableStateOf<Treat?>(null) }
    val roll = remember { Animatable(0f) }
    val playful = playful()
    val cheat = if (searching) remember(state.query) { Cheat.of(state.query) } else null
    LaunchedEffect(cheat) {
        if (playful) when (cheat) {
            Cheat.LIVES -> treat = Treat.LIVES
            Cheat.CAKE -> treat = Treat.CAKE
            Cheat.ROLL -> { roll.snapTo(0f); roll.animateTo(360f, tween(1_100)); roll.snapTo(0f) }
            else -> {}
        }
    }

    Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = roll.value }) {
    Banded(
        band,
        header = {
            when {
                searching -> SearchField(state.query, actions.query, stopSearch)
                state.showArchived -> Row(Modifier.padding(start = 6.dp, end = 20.dp, top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ actions.showArchived(false) }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to inbox") }
                    Text("Archived", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                }
                else -> {
                    Box(contentAlignment = Alignment.BottomStart) {
                    Runner(runs, band, Modifier.matchParentSize())
                    Row(Modifier.padding(start = 22.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Title(stringResource(R.string.app_name), Modifier, { runs++ }) { gaming = true }
                        Spacer(Modifier.weight(1f))
                        IconButton({ searching = true }) { Icon(Icons.Rounded.Search, "Search") }
                        IconButton(actions.settings) { Icon(Icons.Rounded.Settings, "Settings") }
                    }
                    }
                    Tabs(state, pager.targetPage, band) { scope.launch { pager.animateScrollToPage(it) } }
                }
            }
        },
    ) {
        val hold = { row: InboxRow -> held = row }
        if (single) {
            val rows = if (searching) state.rows else state.archived
            ChatList(emptyList(), rows, selected, actions, hold) {
                if (cheat == Cheat.GAME) item(key = "coin") {
                    val lamp = room.home
                    Text(
                        "Insert coin", Modifier.padding(24.dp).fillMaxWidth().clip(gameShape(2, 4.dp)).background(lamp.bubble).bevel(4.dp).clickable(role = Role.Button) { gaming = true }.padding(20.dp),
                        style = MaterialTheme.typography.headlineSmall, color = lamp.onBubble, textAlign = TextAlign.Center,
                    )
                } else if (!state.loading && rows.isEmpty()) item(key = "empty") {
                    if (searching) Empty(null, "Nothing found", "No names or messages match \"${state.query.trim()}\".")
                    else Empty(null, "Nothing archived", "Hold a chat in your inbox to archive it.")
                }
            }
        } else {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { tabs.getOrNull(it)?.name ?: "ALL" }) { page ->
                val tab = tabs.getOrNull(page)
                val favorites = remember(state, tab) { state.favorites(tab) }
                val chats = remember(state, tab) { state.chats(tab) }
                val hint = tab == null && state.chats(null).isNotEmpty() && state.favorites(null).isEmpty()
                ChatList(favorites, chats, selected, actions, hold, hint) {
                    if (!state.loading && favorites.isEmpty() && chats.isEmpty()) item(key = "empty") {
                        if (tab == null || tab == Source.TEXTS) Empty(tab, "No messages yet", "New ones land here as they arrive. Expecting some already? Check what is connected in Settings.")
                        else Empty(tab, "Quiet in here", if (tab == Source.TEAMS) "Teams chats show up from the next message you get." else "New ${tab.label} chats show up as messages arrive. To bring in older ones, open Settings and look for Older messages.")
                    }
                    if (tab == null && state.archived.isNotEmpty()) item(key = "archive") {
                        Text(
                            "Archived (${state.archived.size})",
                            Modifier.fillMaxWidth().clickable { actions.showArchived(true) }.padding(20.dp),
                            style = MaterialTheme.typography.labelLarge, color = room.quiet, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            // Reading the last unread chat clears the line.
            val waiting = state.unreadChats(null)
            var before by rememberSaveable { mutableIntStateOf(0) }
            var clearing by remember { mutableStateOf(false) }
            LaunchedEffect(waiting, state.loading) {
                if (state.loading) return@LaunchedEffect
                if (waiting > 0) clearing = false else if (before > 0) clearing = true
                before = waiting
            }
            if (clearing) LineClear({ clearing = false }, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))

            actions.newText?.let { start ->
                val lamp = room.lamp(Source.TEXTS)
                val press = remember { MutableInteractionSource() }
                Box(
                    Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp).size(68.dp).bouncy(press)
                        .clickable(press, indication = null, role = Role.Button, onClick = start),
                    contentAlignment = Alignment.Center,
                ) {
                    // Turns a quarter with each tab you swipe past, like a piece in play.
                    Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = at * 90f }.clip(gameShape(1, 6.dp)).background(lamp.bubble).bevel(6.dp))
                    Icon(Icons.Rounded.Edit, "New text", tint = lamp.onBubble)
                }
            }
        }
    }
    treat?.let { Shower(it) { treat = null } }
    if (treat == Treat.LIVES) Shout("+30 lives", room.home.light, Modifier.align(Alignment.Center)) {}
    }
    if (gaming) Arcade { gaming = false }
    held?.let { HeldSheet(it, actions) { held = null } }
}

@Composable
private fun Tabs(state: InboxState, selected: Int, band: Band, onSelect: (Int) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(selected) { list.animateScrollToItem((selected - 1).coerceAtLeast(0)) }
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup().padding(top = 6.dp, bottom = 14.dp), list,
        contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(state.tabs, key = { _, tab -> tab?.name ?: "ALL" }) { i, tab ->
            val on = i == selected
            val unread = state.unreadChats(tab)
            val grow by animateFloatAsState(if (on) 1f else 0f, spring(0.55f, Spring.StiffnessMediumLow), label = "tab")
            val label = tab?.label ?: "All"
            Row(
                Modifier.height(48.dp).clip(gameShape(2, 4.dp))
                    // Drops in from above.
                    .drawBehind { if (grow > 0.01f) drawRect(band.chip, Offset(0f, size.height * (grow - 1f)), size) }
                    .selectable(on, role = Role.Tab) { onSelect(i) }
                    .semantics { contentDescription = if (unread > 0) "$label, $unread unread" else label }
                    .padding(horizontal = if (on) 15.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = if (on) band.onChip else band.ink
                if (tab != null) Icon(painterResource(tab.mark), null, Modifier.padding(end = 7.dp).size(19.dp), tint = ink)
                Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
                if (unread > 0 && !on) Box(Modifier.padding(start = 5.dp, bottom = 10.dp).size(7.dp).background(ink))
                if (unread > 0 && on) Box(
                    Modifier.padding(start = 7.dp).heightIn(min = 20.dp).widthIn(min = 20.dp).background(ink, gameShape(1)).padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("$unread", style = MaterialTheme.typography.labelSmall, color = band.chip) }
            }
        }
    }
}

@Composable
private fun ChatList(
    favorites: List<InboxRow>, chats: List<InboxRow>, selected: String?, actions: InboxActions,
    onHold: (InboxRow) -> Unit, hint: Boolean = false, footer: LazyListScope.() -> Unit,
) {
    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = (maxWidth / 90.dp).toInt().coerceIn(3, 6)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 14.dp, bottom = bottom + 110.dp)) {
            if (hint) item(key = "hint") {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).fillMaxWidth().background(LocalRoom.current.raised, gameShape(3, 4.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Star, null, tint = LocalRoom.current.home.light)
                    Text("Hold any chat and add it to favorites to keep it up here.", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (favorites.isNotEmpty()) {
                item(key = "favorites") { Heading("Favorites", Modifier.animateItem()) }
                items(favorites.chunked(columns), key = { "fav:" + it.first().conversation.id }) { line ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).animateItem()) {
                        for (row in line) Favorite(row, Modifier.weight(1f), { actions.open(row.conversation.id) }, { onHold(row) })
                        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (chats.isNotEmpty()) item(key = "chats") { Heading("Chats", Modifier.padding(top = 10.dp).animateItem()) }
            }
            items(chats, key = { it.conversation.id }) { row ->
                ChatRow(
                    row, selected == row.conversation.id, Modifier.animateItem(),
                    onClick = { actions.open(row.conversation.id) }, onHold = { onHold(row) },
                )
            }
            footer()
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier) = Text(
    text, modifier.padding(horizontal = 22.dp, vertical = 6.dp).semantics { heading() },
    style = MaterialTheme.typography.headlineSmall,
)

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit, hint: String = "Search people and messages") {
    val room = LocalRoom.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 16.dp).fillMaxWidth().clip(gameShape(1)).background(room.ground).padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = room.quiet)
        Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = room.quiet, maxLines = 1)
            BasicTextField(
                query, onQuery, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint },
                singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = room.ink), cursorBrush = SolidColor(room.ink),
            )
        }
        IconButton(onClose) { Icon(Icons.Rounded.Close, "Close search", tint = room.ink) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Favorite(row: InboxRow, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    val room = LocalRoom.current
    val c = row.conversation
    val lamp = room.lamp(c.source)
    val press = remember { MutableInteractionSource() }
    Column(
        modifier.bouncy(press).combinedClickable(press, null, onClick = onClick, onLongClick = onHold, onLongClickLabel = "Chat options").padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Avatar(c, 72.dp)
            if (row.unread > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(6.dp, (-4).dp).background(room.ground, gameShape(1)).padding(3.dp)
                    .heightIn(min = 24.dp).widthIn(min = 24.dp).background(lamp.bubble, gameShape(1)).padding(horizontal = 6.dp)
                    .semantics { contentDescription = "${row.unread} unread" },
                contentAlignment = Alignment.Center,
            ) { Text(if (row.unread > 99) "99+" else "${row.unread}", style = MaterialTheme.typography.labelSmall, color = lamp.onBubble) }
        }
        Text(
            if (c.isGroup) c.name else c.name.substringBefore(' '), Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Empty(tab: Source?, title: String, body: String) {
    val lamp = LocalRoom.current.lamp(tab)
    Column(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // Something to fiddle with while you wait.
        var turns by remember { mutableIntStateOf(0) }
        val angle by animateFloatAsState(turns * 90f, spring(0.45f, Spring.StiffnessMediumLow), label = "turn")
        Box(
            Modifier.size(120.dp).clickable(remember { MutableInteractionSource() }, null) { turns++ }.graphicsLayer { rotationZ = angle }.clip(gameShape(1, 10.dp)).background(lamp.bubble).bevel(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource((tab ?: Source.TEXTS).mark), null, Modifier.size(54.dp), tint = lamp.onBubble)
        }
        Text(title, Modifier.padding(top = 26.dp, bottom = 8.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = LocalRoom.current.quiet, textAlign = TextAlign.Center)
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
        modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(gameShape(3, 4.dp)).background(fill)
            .combinedClickable(onClick = onClick, onLongClick = onHold, onLongClickLabel = "Chat options")
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(c, 54.dp)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (c.muted()) Icon(Icons.Rounded.NotificationsOff, "Muted", Modifier.padding(start = 6.dp).size(16.dp), tint = room.quiet)
                Text(
                    shortTime(LocalContext.current, c.lastAt), Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.labelMedium, color = if (unread) room.lamp(c.source).light else room.quiet,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val drafted = c.draft.isNotBlank()
                val who = when {
                    drafted -> "Draft: "
                    c.lastFromMe -> "You: "
                    c.isGroup && c.lastSender != null -> c.lastSender.substringBefore(' ') + ": "
                    else -> ""
                }
                Text(
                    who + (if (drafted) c.draft else Replies.body(c.lastText)).replace('\n', ' '), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = if (unread) room.ink else room.quiet, fontWeight = if (unread) FontWeight(500) else null,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (unread) {
                    val lamp = room.lamp(c.source)
                    Box(
                        Modifier.padding(start = 10.dp).pops(row.unread).heightIn(min = 22.dp).widthIn(min = 22.dp).background(lamp.bubble, gameShape(1))
                            .padding(horizontal = 6.dp).semantics { contentDescription = "${row.unread} unread" },
                        contentAlignment = Alignment.Center,
                    ) { Text(if (row.unread > 99) "99+" else "${row.unread}", style = MaterialTheme.typography.labelSmall, color = lamp.onBubble) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HeldSheet(row: InboxRow, actions: InboxActions, onDone: () -> Unit) {
    val c = row.conversation
    var deleting by remember { mutableStateOf(false) }
    var muting by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    if (naming) return NameDialog(c, onDone) { actions.rename(c.id, it) }
    if (deleting) {
        ConfirmDelete("Delete this chat from Textris?", "${appName(c.source).replaceFirstChar(Char::uppercase)} still has it, and new messages will start it again here.", onDone) { actions.delete(c.id) }
        return
    }
    if (muting) {
        MuteDialog(onDone) { actions.mute(c.id, it) }
        return
    }
    ModalBottomSheet(onDone) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(c.name, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SheetAction(if (c.pinned) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (c.pinned) "Remove from favorites" else "Add to favorites") { actions.favorite(c.id, !c.pinned); onDone() }
            SheetAction(Icons.Rounded.Edit, if (c.isGroup) "Rename group" else "Nickname") { naming = true }
            if (row.unread > 0) SheetAction(Icons.Rounded.DoneAll, "Mark as read") { actions.markRead(c.id); onDone() }
            else SheetAction(Icons.Rounded.MarkChatUnread, "Mark as unread") { actions.markUnread(c.id); onDone() }
            if (c.muted()) SheetAction(Icons.Rounded.Notifications, "Unmute") { actions.mute(c.id, 0); onDone() }
            else SheetAction(Icons.Rounded.NotificationsOff, "Mute") { muting = true }
            SheetAction(if (c.archived) Icons.Rounded.Unarchive else Icons.Rounded.Archive, if (c.archived) "Move to inbox" else "Archive") {
                actions.archive(c.id, !c.archived); onDone()
            }
            SheetAction(Icons.Rounded.Delete, "Delete from Textris") { deleting = true }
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
