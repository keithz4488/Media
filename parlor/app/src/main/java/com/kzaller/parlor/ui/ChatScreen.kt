package com.kzaller.parlor.ui

import android.util.Patterns
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import com.kzaller.parlor.data.Attached
import com.kzaller.parlor.data.isStandIn
import kotlinx.coroutines.launch
import java.io.File
import android.view.ContextThemeWrapper
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import com.kzaller.parlor.data.Reaction
import com.kzaller.parlor.data.Reactions
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Source
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

class ChatActions(
    /** Null when the inbox is showing alongside. */
    val back: (() -> Unit)? = null,
    val send: (String) -> Unit = {},
    val attach: suspend (Uri) -> Attached? = { null },
    val sendFile: (String, Attached) -> Unit = { _, _ -> },
    val retry: (Long) -> Unit = {},
    val openOriginal: () -> Unit = {},
    val seen: () -> Unit = {},
    val favorite: (Boolean) -> Unit = {},
    val loadOlder: () -> Unit = {},
)

private const val GROUP_GAP_MS = 5 * 60_000L

@Composable
fun ChatScreen(state: ChatState, actions: ChatActions) {
    val c = state.conversation
    val folded = remember(state.messages) { Reactions.fold(state.messages) }
    val messages = folded.messages
    var pickFor by remember { mutableStateOf<Message?>(null) }
    val react = { m: Message, emoji: String -> actions.send(Reactions.write(emoji, m, if (state.route == Route.SMS) 140 else 60)) }
    val haze = remember { HazeState() }
    val list = rememberLazyListState()
    val density = LocalDensity.current
    var bottomPx by remember { mutableIntStateOf(0) }

    // Of everything, so that a reaction still counts as seen.
    val newest = state.messages.firstOrNull()
    LaunchedEffect(newest?.id) {
        if (newest == null) return@LaunchedEffect
        actions.seen()
        // Follow the conversation, unless you have scrolled up to read.
        if (newest.fromMe || list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0)
    }
    val nearTop by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 10 } }
    LaunchedEffect(nearTop, state.messages.size) { if (nearTop) actions.loadOlder() }

    Banded(
        LocalRoom.current.band(c.source),
        header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                actions.back?.let { IconButton(it) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }
                Avatar(c, 46.dp, Modifier.padding(start = if (actions.back == null) 12.dp else 2.dp), badge = false)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(c.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.source.label, style = MaterialTheme.typography.labelMedium)
                }
                IconButton({ actions.favorite(!c.pinned) }) {
                    Icon(if (c.pinned) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (c.pinned) "Remove from favorites" else "Add to favorites")
                }
                IconButton(actions.openOriginal) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in ${appName(c.source)}", Modifier.size(20.dp)) }
            }
        },
    ) {
        LazyColumn(
            Modifier.fillMaxSize().hazeSource(haze), state = list, reverseLayout = true,
            contentPadding = with(density) { PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = bottomPx.toDp() + 8.dp) },
        ) {
            itemsIndexed(messages, key = { _, m -> m.id }) { i, m ->
                val older = messages.getOrNull(i + 1)
                val newer = messages.getOrNull(i - 1)
                val newDay = older == null || !sameDay(older.at, m.at)
                Column(Modifier.animateItem()) {
                    if (newDay) Text(
                        dayName(m.at), Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp),
                        style = MaterialTheme.typography.labelMedium, color = LocalRoom.current.quiet, textAlign = TextAlign.Center,
                    )
                    Bubble(
                        m, c.source, c.isGroup,
                        joinsOlder = !newDay && together(older, m),
                        joinsNewer = newer != null && sameDay(m.at, newer.at) && together(m, newer),
                        reactions = folded.reactions[m.id].orEmpty(),
                        onReact = if (state.route == Route.NONE) null else ({ react(m, it) }),
                        onMore = { pickFor = m },
                        onRetry = { actions.retry(m.id) },
                        onOpen = actions.openOriginal,
                    )
                }
            }
        }

        Box(
            Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomPx = it.height }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 10.dp, vertical = 8.dp)
                .fillMaxWidth().glass(haze, gameShape(4, 4.dp)),
        ) {
            if (state.route == Route.NONE) CannotReply(c.source, c.isGroup, actions.openOriginal)
            else Composer(c.id, c.source, state.route, state.takes, actions)
        }
    }
    pickFor?.let { m -> EmojiSheet({ pickFor = null }) { react(m, it); pickFor = null } }
}

fun appName(source: Source) = if (source == Source.TEXTS) "your texting app" else source.label

private fun together(a: Message, b: Message) = a.fromMe == b.fromMe && a.sender == b.sender && b.at - a.at < GROUP_GAP_MS

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(m: Message, source: Source, group: Boolean, joinsOlder: Boolean, joinsNewer: Boolean, reactions: List<Reaction>, onReact: ((String) -> Unit)?, onMore: () -> Unit, onRetry: () -> Unit, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    val above = if (joinsOlder) 1 else 3
    val below = if (joinsNewer) 1 else 3
    val shape = if (m.fromMe) gameShape(3, above, below, 3) else gameShape(above, 3, 3, below)
    Column(
        Modifier.fillMaxWidth().padding(top = if (joinsOlder) 3.dp else 12.dp),
        horizontalAlignment = if (m.fromMe) Alignment.End else Alignment.Start,
    ) {
        if (group && !m.fromMe && !joinsOlder && m.sender != null) {
            Text(m.sender, Modifier.padding(start = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = lamp.light)
        }
        Box(Modifier.padding(start = if (m.fromMe) 52.dp else 0.dp, end = if (m.fromMe) 0.dp else 52.dp, bottom = if (reactions.isEmpty()) 0.dp else 20.dp)) {
        Column(
            Modifier.widthIn(max = 440.dp).clip(shape).background(if (m.fromMe) lamp.bubble else room.raised)
                .then(if (selecting) Modifier else Modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "React or copy", onLongClick = { menu = true }) {}),
        ) {
            if (m.attachment != null) AsyncImage(
                m.attachment, if (m.fromMe) "Photo you sent" else "Photo from ${m.sender ?: "them"}",
                Modifier.widthIn(min = 160.dp, max = 300.dp).heightIn(min = 120.dp, max = 340.dp), contentScale = ContentScale.Crop,
            )
            if (m.text.isNotEmpty()) {
                val words = @Composable {
                    Text(
                        remember(m.text) { linked(m.text) }, Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodyLarge, color = if (m.fromMe) lamp.onBubble else room.ink,
                    )
                }
                if (selecting) SelectionContainer { words() } else words()
                if (source != Source.TEXTS && !m.fromMe && m.attachment == null && isStandIn(m.text)) Row(
                    Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp).clip(gameShape(2, 4.dp)).background(lamp.bubble)
                        .clickable(role = Role.Button, onClick = onOpen).heightIn(min = 48.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Image, null, Modifier.size(20.dp), tint = lamp.onBubble)
                    Text("See it in ${source.label}", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = lamp.onBubble)
                }
            }
        }
        if (reactions.isNotEmpty()) Row(
            Modifier.align(if (m.fromMe) Alignment.BottomStart else Alignment.BottomEnd).offset(x = if (m.fromMe) 8.dp else (-8).dp, y = 20.dp)
                .background(room.ground, CircleShape).padding(2.dp).background(room.raised, CircleShape).border(1.dp, room.line, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp)
                .clearAndSetSemantics { contentDescription = reactions.joinToString { "${if (it.mine) "You" else it.who ?: "They"} reacted ${it.emoji}" } },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for ((emoji, n) in reactions.groupingBy { it.emoji }.eachCount()) Text(if (n > 1) "$emoji $n" else emoji, style = MaterialTheme.typography.bodyMedium, color = room.ink)
        }
        MessageMenu(menu, { menu = false }, m, reactions.firstOrNull { it.mine }?.emoji, source, onReact, onMore, onSelect = { selecting = true })
        }
        if (m.delivery == Delivery.FAILED) {
            Text(
                "Not sent. Tap to try again.",
                Modifier.clip(gameShape(2, 4.dp)).clickable(role = Role.Button, onClick = onRetry).padding(horizontal = 12.dp, vertical = 14.dp),
                style = MaterialTheme.typography.labelMedium, color = room.danger,
            )
        } else if (!joinsNewer) {
            Text(
                if (m.delivery == Delivery.SENDING) "Sending…" else clock(LocalContext.current, m.at),
                Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
            )
        }
    }
}

/** What holding a message offers. [onReact] is null while this chat cannot be answered. */
@Composable
private fun MessageMenu(
    open: Boolean, close: () -> Unit, m: Message, mine: String?, source: Source, onReact: ((String) -> Unit)?, onMore: () -> Unit, onSelect: () -> Unit,
) {
    val room = LocalRoom.current
    val clipboard = LocalClipboardManager.current
    DropdownMenu(open, close, shape = gameShape(3, 4.dp), containerColor = room.ground, border = BorderStroke(1.dp, room.line)) {
        if (onReact != null) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                for (emoji in Reactions.quick) Box(
                    Modifier.size(44.dp).clip(CircleShape).background(if (emoji == mine) room.lamp(source).bubble else Color.Transparent)
                        .clickable(onClickLabel = "React", role = Role.Button) { close(); if (emoji != mine) onReact(emoji) },
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, fontSize = 24.sp) }
                IconButton({ close(); onMore() }, Modifier.size(44.dp)) { Icon(Icons.Rounded.Add, "More emoji") }
            }
            Text(
                "${appName(source).replaceFirstChar(Char::uppercase)} gets it as a short reply.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
            )
        } else Text(
            "You can react once this chat can be answered here.",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 260.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
        )
        if (m.text.isNotEmpty()) {
            DropdownMenuItem({ Text("Copy") }, { clipboard.setText(AnnotatedString(m.text)); close() })
            DropdownMenuItem({ Text("Select part of it") }, { onSelect(); close() })
        }
    }
}

/** Every emoji, in AndroidX's own picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmojiSheet(onClose: () -> Unit, onPick: (String) -> Unit) {
    val dark = LocalRoom.current.dark
    ModalBottomSheet(onClose, containerColor = LocalRoom.current.raised) {
        AndroidView(
            { context ->
                EmojiPickerView(ContextThemeWrapper(context, if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light))
                    .apply { setOnEmojiPickedListener { onPick(it.emoji) } }
            },
            Modifier.fillMaxWidth().height(380.dp),
        )
    }
}

private val linkStyle = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))

internal fun linked(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    val m = Patterns.WEB_URL.matcher(text)
    while (m.find()) {
        // Skip the domain half of an email address.
        if (m.start() > 0 && text[m.start() - 1] == '@') continue
        val url = m.group()
        // Android counts "kiss.\uD83D\uDE18" as an address.
        val ending = url.substringBefore('/').substringBefore('?').substringBefore(':').substringAfterLast('.')
        if ("://" !in url && !ending.all { it.isLetterOrDigit() }) continue
        val full = if (url.contains("://")) url else "https://$url"
        addLink(LinkAnnotation.Url(full, linkStyle), m.start(), m.end())
    }
}

private val AttachedSaver = listSaver<MutableState<Attached?>, String>(
    save = { it.value?.run { listOf(path, name, type) }.orEmpty() },
    restore = { mutableStateOf(it.takeIf { it.size == 3 }?.let { (path, name, type) -> Attached(path, name, type) }) },
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Composer(chatId: String, source: Source, route: Route, takes: (Attached) -> Boolean, actions: ChatActions) {
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    val app = appName(source)
    val draft = rememberSaveable(chatId, saver = TextFieldState.Saver) { TextFieldState() }
    var file by rememberSaveable(chatId, saver = AttachedSaver) { mutableStateOf(null) }
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val take = { uri: Uri? ->
        if (uri != null) scope.launch {
            val taken = actions.attach(uri)
            if (taken != null) file = taken else Toast.makeText(context, "Could not read that file", Toast.LENGTH_SHORT).show()
        }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { take(it) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { take(it) }
    val hint = if (route == Route.SMS) "Text message" else "Reply in ${if (source == Source.TEXTS) "Messages" else source.label}"
    Column(Modifier.padding(6.dp)) {
        file?.let { f ->
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (f.isImage) AsyncImage(File(f.path), null, Modifier.size(64.dp).clip(gameShape(2, 4.dp)), contentScale = ContentScale.Crop)
                else Box(Modifier.size(64.dp).clip(gameShape(2, 4.dp)).background(room.raised), contentAlignment = Alignment.Center) {
                    Icon(if (f.type.startsWith("video/")) Icons.Rounded.Movie else Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = lamp.light)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (takes(f)) "Ready to send" else "Opens $app to finish sending",
                        style = MaterialTheme.typography.bodySmall, color = room.quiet,
                    )
                }
                IconButton({ file = null }) { Icon(Icons.Rounded.Close, "Remove ${f.name}") }
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Box {
                IconButton({ menu = true }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Add, "Add a photo or file", tint = lamp.light) }
                DropdownMenu(menu, { menu = false }, shape = gameShape(3, 4.dp), containerColor = room.ground, border = BorderStroke(1.dp, room.line)) {
                    DropdownMenuItem({ Text("Photo, video or GIF") }, {
                        menu = false; pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    }, leadingIcon = { Icon(Icons.Rounded.Image, null) })
                    DropdownMenuItem({ Text("File") }, { menu = false; pickFile.launch(arrayOf("*/*")) }, leadingIcon = { Icon(Icons.Rounded.AttachFile, null) })
                }
            }
            Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = room.quiet, maxLines = 1)
                BasicTextField(
                    draft,
                    // GIFs and stickers from the keyboard, and pasted pictures.
                    Modifier.fillMaxWidth().semantics { contentDescription = hint }.contentReceiver { content ->
                        if (!content.hasMediaType(MediaType.Image)) content
                        else content.consume { item -> item.uri?.let { take(it) } != null }
                    },
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = room.ink), cursorBrush = SolidColor(lamp.light),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            val ready = draft.text.isNotBlank() || file != null
            val fill by animateColorAsState(if (ready) lamp.bubble else room.line, label = "send")
            Box(
                Modifier.size(48.dp).clip(gameShape(2, 4.dp)).background(fill).clickable(ready, role = Role.Button) {
                    val words = draft.text.toString()
                    val f = file
                    if (f == null) actions.send(words) else actions.sendFile(words, f)
                    draft.clearText(); file = null
                },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ArrowUpward, "Send", tint = if (ready) lamp.onBubble else room.quiet) }
        }
    }
}

@Composable
private fun CannotReply(source: Source, group: Boolean, onOpen: () -> Unit) {
    val lamp = LocalRoom.current.lamp(source)
    Row(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                source != Source.TEXTS -> "You can reply here once their next message arrives."
                group -> "Group texts can only be answered here just after a message arrives."
                else -> "Allow sending texts in Settings to reply here."
            },
            Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = LocalRoom.current.quiet,
        )
        Box(
            Modifier.heightIn(min = 48.dp).clip(gameShape(2, 4.dp)).background(lamp.bubble).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Text(if (source == Source.TEXTS) "Open app" else "Open ${source.label}", style = MaterialTheme.typography.labelLarge, color = lamp.onBubble) }
    }
}
