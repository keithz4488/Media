package com.kzaller.parlor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.sameEmoji
import com.kzaller.parlor.data.muted
import com.kzaller.parlor.data.name
import kotlinx.coroutines.delay
import me.saket.swipe.SwipeAction
import me.saket.swipe.SwipeableActionsBox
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
import com.kzaller.parlor.data.Mic
import com.kzaller.parlor.data.Part
import com.kzaller.parlor.data.label
import com.kzaller.parlor.data.parts
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Source
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

class ChatActions(
    /** Null when the inbox is showing alongside. */
    val back: (() -> Unit)? = null,
    val send: (String) -> Unit = {},
    val react: (Message, String) -> Unit = { _, _ -> },
    val attach: suspend (Uri) -> Attached? = { null },
    val sendFile: (String, Attached) -> Unit = { _, _ -> },
    val retry: (Long) -> Unit = {},
    val openOriginal: () -> Unit = {},
    /** The same, in the other half of an unfolded screen. Null on a narrow one. */
    val openBeside: (() -> Unit)? = null,
    val seen: () -> Unit = {},
    val favorite: (Boolean) -> Unit = {},
    val loadOlder: () -> Unit = {},
    val draft: (String) -> Unit = {},
    /** A picture forwarded from another chat, handed over once. */
    val carried: () -> Attached? = { null },
    val find: suspend (String) -> List<Message> = { emptyList() },
    /** Loads back as far as this message. */
    val reach: (Message) -> Unit = {},
    val pictures: suspend () -> List<Message> = { emptyList() },
    val targets: suspend () -> List<Conversation> = { emptyList() },
    val forward: (Conversation, Message) -> Unit = { _, _ -> },
    val share: (Message) -> Unit = {},
    val save: (String) -> Unit = {},
    val delete: (Long) -> Unit = {},
    val mute: (Long) -> Unit = {},
    val rename: (String?) -> Unit = {},
    /** Null when there is no number to call. */
    val call: (() -> Unit)? = null,
    /** Opens one message in Discord. Null unless this is a channel the bot reads. */
    val inDiscord: ((Message) -> Unit)? = null,
    /** Whether the bot may react in this channel, and where to let it if not. */
    val botReacts: Boolean = false,
    val letBotReact: () -> Unit = {},
    /** Opens a contact card or file in whichever app handles it. */
    val openPart: (Part) -> Unit = {},
    val mic: Mic? = null,
    /** Null where messages cannot be scheduled. */
    val later: LaterActions? = null,
)

private enum class Asking { PHOTOS, NAME, MUTE }

private const val GROUP_GAP_MS = 5 * 60_000L

@Composable
fun ChatScreen(state: ChatState, actions: ChatActions) {
    val c = state.conversation
    val folded = remember(state.messages) { Reactions.fold(state.messages) }
    val messages = folded.messages
    var pickFor by remember { mutableStateOf<Message?>(null) }
    var replyTo by remember { mutableStateOf<Message?>(null) }
    var viewing by remember { mutableStateOf<Message?>(null) }
    var forwarding by remember { mutableStateOf<Message?>(null) }
    var deleting by remember { mutableStateOf<Message?>(null) }
    var asking by remember { mutableStateOf<Asking?>(null) }
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<Long?>(null) }
    var flash by remember { mutableStateOf<Long?>(null) }
    // Where you had read up to when you came in, if anything was waiting.
    val readUpTo = remember { c.readAt.takeIf { at -> messages.any { !it.fromMe && it.at > at } } }
    val firstNew = readUpTo?.let { at -> messages.lastOrNull { !it.fromMe && it.at > at }?.id }
    val scope = rememberCoroutineScope()
    BackHandler(search != null) { search = null }
    StopListening()
    val haze = remember { HazeState() }
    val list = rememberLazyListState()
    val density = LocalDensity.current
    var bottomPx by remember { mutableIntStateOf(0) }

    // Whatever comes after this one arrived while you were looking.
    var startedAt by remember { mutableStateOf(messages.maxOfOrNull { it.id }) }
    if (startedAt == null && messages.isNotEmpty()) startedAt = messages.maxOf { it.id }
    var treat by remember { mutableStateOf<Treat?>(null) }
    val playful = playful()
    val latest = messages.firstOrNull()
    LaunchedEffect(latest?.id) {
        if (latest != null && playful && System.currentTimeMillis() - latest.at < 10 * 60_000) {
            val found = Treat.of(Replies.body(latest.text))
            if (found != null && firstTime(latest.id)) treat = found
        }
    }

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

    LaunchedEffect(target, messages) {
        val i = messages.indexOfFirst { it.id == target }
        if (i < 0) return@LaunchedEffect
        // The scheduled messages come first.
        list.scrollToItem(i + 1, -with(density) { 200.dp.roundToPx() })
        flash = target
        target = null
    }
    LaunchedEffect(flash) { if (flash != null) { delay(1_400); flash = null } }
    val faraway by remember { derivedStateOf { list.firstVisibleItemIndex > 4 } }

    Banded(
        LocalRoom.current.band(c.source),
        header = {
            search?.let { words -> SearchField(words, { search = it }, { search = null }, "Search this chat") } ?: Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                actions.back?.let { IconButton(it) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }
                Avatar(c, 46.dp, Modifier.padding(start = if (actions.back == null) 12.dp else 2.dp), badge = false)
                Column(Modifier.weight(1f).clip(gameShape(2, 4.dp)).clickable(onClickLabel = if (c.isGroup) "Rename group" else "Nickname") { asking = Asking.NAME }.padding(horizontal = 12.dp)) {
                    Text(c.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.source.label, style = MaterialTheme.typography.labelMedium)
                }
                IconButton(actions.openOriginal) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in ${appName(c.source)}", Modifier.size(20.dp)) }
                ChatMenu(c, actions, { search = "" }) { asking = it }
            }
        },
    ) {
        LazyColumn(
            Modifier.fillMaxSize().hazeSource(haze), state = list, reverseLayout = true,
            contentPadding = with(density) { PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = bottomPx.toDp() + 8.dp) },
        ) {
            // Always there, if empty, so that a new message does not push what you are looking at.
            item(key = "scheduled") { ScheduledList(state.scheduled, c.source, state.route, actions.later ?: LaterActions()) }
            itemsIndexed(messages, key = { _, m -> m.id }) { i, m ->
                val older = messages.getOrNull(i + 1)
                val newer = messages.getOrNull(i - 1)
                val newDay = older == null || !sameDay(older.at, m.at)
                val fresh = remember { i < 3 && startedAt != null && m.id > startedAt!! && System.currentTimeMillis() - m.at < 60_000 }
                Column(Modifier.animateItem().arriving(fresh, m.fromMe)) {
                    if (m.id == firstNew) Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        val light = LocalRoom.current.lamp(c.source).light
                        Box(Modifier.weight(1f).height(1.dp).background(light))
                        Text("New", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium, color = light)
                        Box(Modifier.weight(1f).height(1.dp).background(light))
                    }
                    if (newDay) Text(
                        dayName(m.at), Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp),
                        style = MaterialTheme.typography.labelMedium, color = LocalRoom.current.quiet, textAlign = TextAlign.Center,
                    )
                    val quoted = remember(m.text, messages) { Replies.read(m.text)?.let { Replies.target(it, messages, i) } }
                    SwipeToReply({ replyTo = m }) { Bubble(
                        m, c.source, c.isGroup,
                        joinsOlder = !newDay && together(older, m),
                        joinsNewer = newer != null && sameDay(m.at, newer.at) && together(m, newer),
                        reactions = folded.reactions[m.id].orEmpty(),
                        onReact = if (if (actions.inDiscord != null) !actions.botReacts else state.route == Route.HAND_OVER) null else ({ actions.react(m, it) }),
                        onMore = { pickFor = m },
                        onReactThere = actions.inDiscord?.let { { it(m) } },
                        onLetReact = actions.letBotReact,
                        onRetry = { actions.retry(m.id) },
                        onOpen = actions.openOriginal,
                        flash = m.id == flash,
                        onReply = { replyTo = m },
                        onQuote = quoted?.let { q -> { target = q.id } },
                        onView = { viewing = it },
                        onOpenPart = actions.openPart,
                        onForward = { forwarding = m },
                        onDelete = { deleting = m },
                    ) }
                }
            }
        }

        if (faraway) Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = with(density) { bottomPx.toDp() } + 10.dp).size(48.dp)
                .clip(CircleShape).background(LocalRoom.current.raised).border(1.dp, LocalRoom.current.line, CircleShape)
                .clickable(role = Role.Button) { scope.launch { list.scrollToItem(0) } },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.KeyboardArrowDown, "Jump to the newest message") }

        Box(
            Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomPx = it.height }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 10.dp, vertical = 8.dp)
                .fillMaxWidth().glass(haze, gameShape(4, 4.dp)),
        ) {
            Composer(c, state.route, state.takes, actions, replyTo) { replyTo = null }
        }
        search?.let { words ->
            Found(words, actions.find) { m -> actions.reach(m); target = m.id; search = null }
        }
    }
    treat?.let { Shower(it) { treat = null } }
    viewing?.let { m -> Viewer(m, { viewing = null }, { actions.save(m.attachment!!) }) { actions.share(m) } }
    forwarding?.let { m -> ForwardSheet(actions.targets, { forwarding = null }, { forwarding = null; actions.share(m) }) { forwarding = null; actions.forward(it, m) } }
    deleting?.let { m ->
        ConfirmDelete("Delete from Textris?", "It only goes from here. ${appName(c.source).replaceFirstChar(Char::uppercase)} and the other person still have it.", { deleting = null }) { actions.delete(m.id) }
    }
    when (asking) {
        Asking.PHOTOS -> Gallery(actions.pictures, { asking = null }) { viewing = it }
        Asking.NAME -> NameDialog(c, { asking = null }, actions.rename)
        Asking.MUTE -> MuteDialog({ asking = null }, actions.mute)
        null -> {}
    }
    pickFor?.let { m -> EmojiSheet({ pickFor = null }) { actions.react(m, it); pickFor = null } }
}

/** Swipe a message either way to answer it. */
@Composable
private fun SwipeToReply(onReply: () -> Unit, content: @Composable () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val reply = SwipeAction(
        onSwipe = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onReply() },
        icon = { Icon(Icons.AutoMirrored.Rounded.Reply, null, Modifier.padding(horizontal = 14.dp), tint = LocalRoom.current.ink) },
        background = Color.Transparent,
    )
    SwipeableActionsBox(startActions = listOf(reply), endActions = listOf(reply), swipeThreshold = 56.dp, backgroundUntilSwipeThreshold = Color.Transparent) { content() }
}

@Composable
private fun ChatMenu(c: Conversation, actions: ChatActions, onSearch: () -> Unit, ask: (Asking) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val room = LocalRoom.current
    Box {
        IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Chat options") }
        DropdownMenu(open, { open = false }, shape = gameShape(3, 4.dp), containerColor = room.ground, border = BorderStroke(1.dp, room.line)) {
            @Composable fun item(icon: ImageVector, label: String, act: () -> Unit) =
                DropdownMenuItem({ Text(label) }, { open = false; act() }, leadingIcon = { Icon(icon, null) })
            actions.openBeside?.let { item(Icons.AutoMirrored.Rounded.OpenInNew, "Open ${appName(c.source)} beside", it) }
            item(Icons.Rounded.Search, "Search this chat", onSearch)
            item(Icons.Rounded.Image, "Photos") { ask(Asking.PHOTOS) }
            item(if (c.pinned) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (c.pinned) "Remove from favorites" else "Add to favorites") { actions.favorite(!c.pinned) }
            if (c.muted()) item(Icons.Rounded.Notifications, "Unmute") { actions.mute(0) } else item(Icons.Rounded.NotificationsOff, "Mute") { ask(Asking.MUTE) }
            item(Icons.Rounded.Edit, if (c.isGroup) "Rename group" else "Nickname") { ask(Asking.NAME) }
            actions.call?.let { item(Icons.Rounded.Call, "Call", it) }
        }
    }
}

fun appName(source: Source) = if (source == Source.TEXTS) "your texting app" else source.label

private fun together(a: Message, b: Message) = a.fromMe == b.fromMe && a.sender == b.sender && b.at - a.at < GROUP_GAP_MS

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(m: Message, source: Source, group: Boolean, joinsOlder: Boolean, joinsNewer: Boolean, reactions: List<Reaction>, onReact: ((String) -> Unit)?, onMore: () -> Unit, onReactThere: (() -> Unit)?, onLetReact: () -> Unit, onRetry: () -> Unit, onOpen: () -> Unit,
    flash: Boolean, onReply: () -> Unit, onQuote: (() -> Unit)?, onView: (Message) -> Unit, onOpenPart: (Part) -> Unit, onForward: () -> Unit, onDelete: () -> Unit,
) {
    // Ones that can be tapped are bigger, so they hang lower to leave the words clear.
    val hang = if (onReactThere != null) 28.dp else 20.dp
    var timed by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    val reply = remember(m.text) { Replies.read(m.text) }
    val said = reply?.text ?: m.text
    val big = m.parts.isEmpty() && reply == null && remember(m.text) { justEmoji(m.text) }
    val love = onReact?.takeIf { reactions.none { it.mine && it.emoji == HEART } }?.let { { it(HEART) } }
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
        Box(Modifier.padding(start = if (m.fromMe) 52.dp else 0.dp, end = if (m.fromMe) 0.dp else 52.dp, bottom = if (reactions.isEmpty()) 0.dp else hang)) {
        Column(
            Modifier.widthIn(max = 440.dp).clip(shape).background(if (big) Color.Transparent else if (m.fromMe) lamp.bubble else room.raised)
                .then(if (flash) Modifier.border(2.dp, lamp.light, shape) else Modifier)
                .then(if (selecting) Modifier else Modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "Message options", onLongClick = { menu = true }, onDoubleClick = love) { timed = !timed }),
        ) {
            if (reply != null) Quote(
                reply.quote, if (m.fromMe) lamp.onBubble else room.ink, if (m.fromMe) lamp.onBubble else lamp.light,
                Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp).then(if (onQuote != null) Modifier.clickable(onClickLabel = "Go to that message", onClick = onQuote) else Modifier),
            )
            MediaParts(m, if (m.fromMe) lamp.onBubble else room.ink, if (m.fromMe) lamp.onBubble else lamp.light, { menu = true }, love, onView, onOpenPart)
            if (m.text.isNotEmpty()) {
                val words = @Composable {
                    Text(
                        words(said, source, if (m.fromMe) lamp.onBubble else room.ink, if (revealed) null else ({ revealed = true })),
                        if (big) Modifier.padding(horizontal = 4.dp) else Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        style = if (big) MaterialTheme.typography.bodyLarge.copy(fontSize = 44.sp, lineHeight = 54.sp) else MaterialTheme.typography.bodyLarge,
                        color = if (m.fromMe && !big) lamp.onBubble else room.ink,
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
            Modifier.align(if (m.fromMe) Alignment.BottomStart else Alignment.BottomEnd).offset(x = if (m.fromMe) 8.dp else (-8).dp, y = hang).pops(reactions.sumOf { it.count })
                .background(room.ground, CircleShape).padding(2.dp).background(room.raised, CircleShape).border(1.dp, room.line, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp)
                .then(if (onReactThere != null && onReact != null) Modifier else Modifier.clearAndSetSemantics { contentDescription = reactions.joinToString { "${if (it.mine) "You" else it.who ?: "They"} reacted ${it.emoji}" } }),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for ((emoji, n) in reactions.groupingBy { it.emoji }.fold(0) { n, r -> n + r.count }) {
                val mine = reactions.any { it.emoji == emoji && it.mine }
                // On Discord, tapping one joins in, or takes yours back.
                val tap = if (onReactThere == null || onReact == null) Modifier else Modifier.clip(CircleShape).background(if (mine) lamp.bubble else Color.Transparent)
                    .clickable(onClickLabel = if (mine) "Take yours back" else "Add yours", role = Role.Button) { onReact(reactions.first { it.emoji == emoji }.key) }.padding(horizontal = 7.dp, vertical = 2.dp)
                Text(if (n > 1) "$emoji $n" else emoji, tap, style = MaterialTheme.typography.bodyMedium, color = if (mine && onReactThere != null && onReact != null) lamp.onBubble else room.ink)
            }
        }
        MessageMenu(menu, { menu = false }, m, reactions.filter { it.mine }.map { it.emoji }, source, onReact, onMore, onReactThere, onLetReact, onSelect = { selecting = true }, onReply, onForward, onDelete)
        }
        if (m.delivery == Delivery.FAILED) {
            Text(
                "Not sent. Tap to try again.",
                Modifier.clip(gameShape(2, 4.dp)).clickable(role = Role.Button, onClick = onRetry).padding(horizontal = 12.dp, vertical = 14.dp),
                style = MaterialTheme.typography.labelMedium, color = room.danger,
            )
        } else if (!joinsNewer || timed) {
            Text(
                if (m.delivery == Delivery.SENDING) "Sending…" else clock(LocalContext.current, m.at),
                Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
            )
        }
    }
}

private const val HEART = "\u2764\uFE0F"

@Composable
private fun words(text: String, source: Source, ink: Color, onReveal: (() -> Unit)?): AnnotatedString = remember(text, source, ink, onReveal == null) {
    if (source == Source.DISCORD) discord(text, ink, onReveal) else linked(text)
}

/** What holding a message offers. [onReact] is null while this chat cannot be answered. */
@Composable
private fun MessageMenu(
    open: Boolean, close: () -> Unit, m: Message, mine: List<String>, source: Source, onReact: ((String) -> Unit)?, onMore: () -> Unit, onReactThere: (() -> Unit)?, onLetReact: () -> Unit, onSelect: () -> Unit,
    onReply: () -> Unit, onForward: () -> Unit, onDelete: () -> Unit,
) {
    val room = LocalRoom.current
    val clipboard = LocalClipboardManager.current
    DropdownMenu(open, close, shape = gameShape(3, 4.dp), containerColor = room.ground, border = BorderStroke(1.dp, room.line)) {
        if (onReact != null) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                for (emoji in Reactions.quick) Box(
                    Modifier.size(44.dp).clip(CircleShape).background(if (mine.any { sameEmoji(it, emoji) }) room.lamp(source).bubble else Color.Transparent)
                        .clickable(onClickLabel = "React", role = Role.Button) { close(); if (onReactThere != null || emoji !in mine) onReact(emoji) },
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, fontSize = 24.sp) }
                IconButton({ close(); onMore() }, Modifier.size(44.dp)) { Icon(Icons.Rounded.Add, "More emoji") }
            }
            Text(
                if (onReactThere != null) "Your bot adds it. Tap it again to take it back." else "${appName(source).replaceFirstChar(Char::uppercase)} gets just the emoji.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
            )
        } else if (onReactThere != null) DropdownMenuItem({ Text("Turn on reactions here") }, { close(); onLetReact() })
        else Text(
            "You can react from here once their next message arrives.",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 260.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
        )
        if (onReactThere != null) DropdownMenuItem({ Text("React in Discord as you") }, { close(); onReactThere() })
        DropdownMenuItem({ Text("Reply") }, { close(); onReply() })
        DropdownMenuItem({ Text("Forward or share") }, { close(); onForward() })
        if (m.text.isNotEmpty()) {
            DropdownMenuItem({ Text("Copy") }, { clipboard.setText(AnnotatedString(Replies.body(m.text))); close() })
            DropdownMenuItem({ Text("Select part of it") }, { onSelect(); close() })
        }
        DropdownMenuItem({ Text("Delete from Textris") }, { close(); onDelete() })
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

private val AttachedSaver = listSaver<MutableState<Attached?>, String>(
    save = { it.value?.run { listOf(path, name, type) }.orEmpty() },
    restore = { mutableStateOf(it.takeIf { it.size == 3 }?.let { (path, name, type) -> Attached(path, name, type) }) },
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Composer(c: Conversation, route: Route, takes: (Attached) -> Boolean, actions: ChatActions, replyTo: Message?, doneReplying: () -> Unit) {
    val chatId = c.id
    val source = c.source
    val focus = remember { FocusRequester() }
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    val app = appName(source)
    val draft = rememberSaveable(chatId, saver = TextFieldState.Saver) { TextFieldState(c.draft) }
    var file by rememberSaveable(chatId, saver = AttachedSaver) { mutableStateOf(actions.carried()) }
    var menu by remember { mutableStateOf(false) }
    val keep = { actions.draft(draft.text.toString()) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keep() }
    DisposableEffect(chatId) { onDispose { keep() } }
    LaunchedEffect(replyTo?.id) { if (replyTo != null) focus.requestFocus() }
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
    val voice = rememberVoice(actions.mic) { file = it }
    var timing by remember { mutableStateOf(false) }
    val hint = if (route == Route.SMS) "Text message" else if (route == Route.MMS) "Group message" else "Reply in ${if (source == Source.TEXTS) "Messages" else source.label}"
    Column(Modifier.padding(6.dp)) {
        replyTo?.let { m ->
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Quote(Replies.body(m.text).ifEmpty { m.label }, room.ink, lamp.light, Modifier.weight(1f), "Replying to ${if (m.fromMe) "yourself" else m.sender ?: c.name}")
                IconButton(doneReplying) { Icon(Icons.Rounded.Close, "Cancel reply") }
            }
        }
        file?.let { f ->
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (f.isImage) AsyncImage(File(f.path), null, Modifier.size(64.dp).clip(gameShape(2, 4.dp)), contentScale = ContentScale.Crop)
                else if (!f.isAudio) Box(Modifier.size(64.dp).clip(gameShape(2, 4.dp)).background(room.raised), contentAlignment = Alignment.Center) {
                    Icon(if (f.type.startsWith("video/")) Icons.Rounded.Movie else Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = lamp.light)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (f.isAudio) AudioBar(Uri.fromFile(File(f.path)).toString(), room.ink, lamp.light)
                    else Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (takes(f)) "Ready to send" else "Opens $app to finish sending",
                        style = MaterialTheme.typography.bodySmall, color = room.quiet,
                    )
                }
                IconButton({ file = null }) { Icon(Icons.Rounded.Close, "Remove ${f.name}") }
            }
        }
        if (route == Route.HAND_OVER && file == null && draft.text.isNotBlank()) Text(
            "Opens $app to finish sending", Modifier.padding(start = 12.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            if (voice?.recording == true) RecordingBar(voice, Modifier.weight(1f))
            else Box {
                IconButton({ menu = true }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Add, "Add a photo or file", tint = lamp.light) }
                DropdownMenu(menu, { menu = false }, shape = gameShape(3, 4.dp), containerColor = room.ground, border = BorderStroke(1.dp, room.line)) {
                    DropdownMenuItem({ Text("Photo, video or GIF") }, {
                        menu = false; pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    }, leadingIcon = { Icon(Icons.Rounded.Image, null) })
                    DropdownMenuItem({ Text("File") }, { menu = false; pickFile.launch(arrayOf("*/*")) }, leadingIcon = { Icon(Icons.Rounded.AttachFile, null) })
                }
            }
            if (voice?.recording != true) Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = room.quiet, maxLines = 1)
                BasicTextField(
                    draft,
                    // GIFs and stickers from the keyboard, and pasted pictures.
                    Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint }.contentReceiver { content ->
                        if (!content.hasMediaType(MediaType.Image)) content
                        else content.consume { item -> item.uri?.let { take(it) } != null }
                    },
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = room.ink), cursorBrush = SolidColor(lamp.light),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            val ready = draft.text.isNotBlank() || file != null
            val compose = { val typed = draft.text.toString(); if (replyTo != null && typed.isNotBlank()) Replies.write(typed, replyTo) else typed }
            val done = { draft.clearText(); file = null; doneReplying(); actions.draft("") }
            val later = actions.later?.let { { if (file == null) timing = true else Toast.makeText(context, "Only words can be sent later, not files", Toast.LENGTH_SHORT).show() } }
            SendButton(ready, lamp, voice, later) {
                val f = file
                if (f == null) actions.send(compose()) else actions.sendFile(compose(), f)
                done()
            }
            if (timing) LaterSheet(source, route, { timing = false }) { at -> actions.later?.add?.invoke(compose(), at); done(); timing = false }
        }
    }
}
