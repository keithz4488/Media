package com.kzaller.parlor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Everyone
import com.kzaller.parlor.data.Person
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.name
import com.kzaller.parlor.data.prettyNumber
import com.kzaller.parlor.data.sameNumber
import com.kzaller.parlor.data.typedNumber
import java.io.File

class NewMessageActions(
    val back: () -> Unit = {},
    val load: suspend () -> Everyone = { Everyone() },
    /** Starts a text to these numbers. Null when texts are off or not permitted. */
    val start: ((List<String>) -> Unit)? = null,
    /** Sends what was shared into a chat you already have. */
    val chat: (Conversation) -> Unit = {},
)

private val PeopleSaver = listSaver<List<Person>, List<String?>>(
    save = { all -> all.map { listOf(it.name, it.number, it.kind, it.photo, it.chat) } },
    restore = { all -> all.map { (name, number, kind, photo, chat) -> Person(name!!, number!!, kind, photo, chat) } },
)

private const val RECENT = 8

/** Who to write to. With [shared], where to send what another app handed over. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NewMessageScreen(shared: Shared?, actions: NewMessageActions) {
    val room = LocalRoom.current
    val everyone by produceState<Everyone?>(null) { value = actions.load() }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable(stateSaver = PeopleSaver) { mutableStateOf(emptyList()) }
    val list = rememberLazyListState()
    BackHandler(onBack = actions.back)
    BackHandler(group) { group = false; chosen = emptyList() }
    LaunchedEffect(query) { list.scrollToItem(0) }

    fun on(p: Person) = chosen.any { sameNumber(it.number, p.number) }
    val toggle = { p: Person -> chosen = if (on(p)) chosen.filterNot { sameNumber(it.number, p.number) } else chosen + p; query = "" }
    // One tap is enough for one person; a group gathers them first.
    val tap = { p: Person -> if (group) toggle(p) else actions.start?.invoke(listOf(p.number)) ?: Unit }
    val hold = { p: Person -> if (group) toggle(p) else { group = true; toggle(p) } }

    val all = everyone
    val found = remember(all, query) { if (query.isBlank()) emptyList() else all?.find(query).orEmpty() }
    val chats = remember(all, query, group) {
        if (shared == null || group) emptyList()
        else if (query.isBlank()) all?.chats.orEmpty().take(RECENT)
        else all?.chats.orEmpty().filter { Person(it.name, it.address.orEmpty()).matches(query) }
    }
    val typed = typedNumber(query)?.takeIf { n -> found.none { sameNumber(it.number, n) } }?.let { Person(prettyNumber(it), it) }

    Banded(
        room.band(Source.TEXTS),
        header = {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(actions.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text(
                    if (group) "New group" else if (shared != null) "Send to" else "New message",
                    Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                )
            }
            ToField(chosen, query, { query = it }, toggle) {
                // The keyboard's own button takes the number you typed, or the only person left.
                (typed ?: found.singleOrNull())?.let(tap)
            }
        },
    ) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 10.dp, bottom = insets.calculateBottomPadding() + 96.dp)) {
            if (shared != null) item(key = "shared") { SharedStrip(shared) }
            if (typed != null && actions.start != null) item(key = "typed") {
                Choice(Icons.Rounded.Sms, if (group) "Add ${typed.name}" else "Text ${typed.name}") { tap(typed) }
            }
            if (query.isBlank() && !group && actions.start != null) item(key = "group") { Choice(Icons.Rounded.GroupAdd, "New group text") { group = true } }
            if (chats.isNotEmpty()) {
                item(key = "chats") { Title("Chats") }
                items(chats, key = { "chat:" + it.id }) { c -> Line(c, c.source.label, false, { actions.chat(c) }) }
            }
            // Someone whose chat is already listed above need not be listed again.
            val above = chats.mapTo(HashSet()) { it.id }
            fun LazyListScope.people(part: String, them: List<Person>) = items(them.filter { it.chat == null || it.chat !in above }, key = { "$part:${it.name}:${it.number}" }) { p ->
                val face = remember(p) { Conversation(p.chat ?: p.number, Source.TEXTS, p.name, avatar = p.photo) }
                Line(face, listOfNotNull(p.kind, prettyNumber(p.number).takeIf { it != p.name }).joinToString(" \u00B7 ").ifEmpty { null }, on(p), { tap(p) }) { hold(p) }
            }
            if (actions.start != null && all != null) {
                if (query.isNotBlank()) {
                    if (chats.isNotEmpty() && found.any { it.chat == null || it.chat !in above }) item(key = "others") { Title("People") }
                    people("found", found)
                } else {
                    if (chats.isEmpty() && all.recent.isNotEmpty()) {
                        item(key = "recent") { Title("Recent") }
                        people("recent", all.recent.take(RECENT))
                    }
                    for ((letter, them) in all.people.groupBy { it.letter }) {
                        stickyHeader(key = "letter:$letter") { Title(letter, Modifier.fillMaxWidth().background(room.ground)) }
                        people("all", them)
                    }
                }
            }
            val nothing = when {
                all == null || typed != null -> null
                query.isNotBlank() && chats.isEmpty() && (found.isEmpty() || actions.start == null) -> "Nobody by that name. You can also type a whole phone number."
                query.isBlank() && all.people.isEmpty() && all.recent.isEmpty() && chats.isEmpty() -> "No contacts on this phone yet. Type a phone number to text it."
                else -> null
            }
            if (nothing != null) item(key = "nothing") { Text(nothing, Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = room.quiet) }
        }
        if (group && chosen.isNotEmpty()) {
            val lamp = room.lamp(Source.TEXTS)
            val press = remember { MutableInteractionSource() }
            Box(
                Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(20.dp).bouncy(press)
                    .clip(gameShape(1, 6.dp)).background(lamp.bubble).bevel(4.dp)
                    .clickable(press, indication = null, role = Role.Button) { actions.start?.invoke(chosen.map { it.number }) }
                    .heightIn(min = 60.dp).padding(horizontal = 26.dp),
                contentAlignment = Alignment.Center,
            ) { Text(if (chosen.size == 1) "Start chat" else "Start group with ${chosen.size}", style = MaterialTheme.typography.labelLarge, color = lamp.onBubble) }
        }
    }
}

/** The people picked so far, and the box to find more in. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToField(chosen: List<Person>, query: String, onQuery: (String) -> Unit, onRemove: (Person) -> Unit, onGo: () -> Unit) {
    val room = LocalRoom.current
    val lamp = room.lamp(Source.TEXTS)
    val focus = remember { FocusRequester() }
    var dial by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(chosen.size, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(
        Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp).fillMaxWidth().clip(gameShape(1)).background(room.ground).padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Gives way to the people once there are any.
        if (chosen.isEmpty()) Text("To", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge, color = room.quiet)
        FlowRow(
            Modifier.weight(1f).padding(end = 6.dp, top = 2.dp, bottom = 2.dp).heightIn(max = 150.dp).verticalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center,
        ) {
            for (p in chosen) InputChip(
                true, { onRemove(p) }, { Text(p.name, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                Modifier.semantics { contentDescription = "Remove ${p.name}" },
                trailingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(18.dp)) }, shape = gameShape(1), border = null,
                colors = InputChipDefaults.inputChipColors(selectedContainerColor = lamp.bubble, selectedLabelColor = lamp.onBubble, selectedTrailingIconColor = lamp.onBubble),
            )
            val hint = if (chosen.isEmpty()) "Name or number" else "Add someone"
            Box(Modifier.weight(1f).widthIn(min = 110.dp).heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = room.quiet, maxLines = 1)
                BasicTextField(
                    query, onQuery,
                    Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint }.onPreviewKeyEvent {
                        // Backspace with nothing typed takes the last person off again.
                        val undo = it.key == Key.Backspace && it.type == KeyEventType.KeyDown && query.isEmpty() && chosen.isNotEmpty()
                        if (undo) onRemove(chosen.last())
                        undo
                    },
                    singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = room.ink), cursorBrush = SolidColor(room.ink),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, keyboardType = if (dial) KeyboardType.Phone else KeyboardType.Text, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onGo() }),
                )
            }
        }
        IconButton({ dial = !dial; focus.requestFocus() }) {
            Icon(if (dial) Icons.Rounded.Keyboard else Icons.Rounded.Dialpad, if (dial) "Type letters" else "Type a number", tint = room.ink)
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(horizontal = 22.dp, vertical = 6.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)

@Composable
private fun Choice(icon: ImageVector, label: String, onClick: () -> Unit) {
    val lamp = LocalRoom.current.lamp(Source.TEXTS)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(gameShape(3, 4.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(gameShape(1, 4.dp)).background(lamp.bubble).bevel(4.dp), contentAlignment = Alignment.Center) { Icon(icon, null, tint = lamp.onBubble) }
        Text(label, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Line(face: Conversation, below: String?, on: Boolean, onClick: () -> Unit, onHold: (() -> Unit)? = null) {
    val room = LocalRoom.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(gameShape(3, 4.dp)).background(if (on) room.raised else room.ground)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onHold, onLongClickLabel = "Start a group")
            .semantics { selected = on }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(face, 48.dp)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(face.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (below != null) Text(below, style = MaterialTheme.typography.bodyMedium, color = room.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (on) Icon(Icons.Rounded.Check, null, tint = room.lamp(Source.TEXTS).light)
    }
}

/** What is about to be sent, so you know it came along. */
@Composable
private fun SharedStrip(shared: Shared) {
    val room = LocalRoom.current
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth().background(room.raised, gameShape(3, 4.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        shared.file?.let { f ->
            Box(Modifier.size(52.dp).clip(gameShape(2, 4.dp)).background(room.line), contentAlignment = Alignment.Center) {
                if (f.isImage) AsyncImage(File(f.path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, null)
            }
        }
        Text(shared.text.ifBlank { shared.file?.name ?: "Getting the file\u2026" }, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
