package com.kzaller.parlor.ui

import android.util.Patterns
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val messages = state.messages
    val haze = remember { HazeState() }
    val list = rememberLazyListState()
    val density = LocalDensity.current
    var bottomPx by remember { mutableIntStateOf(0) }

    val newest = messages.firstOrNull()
    LaunchedEffect(newest?.id) {
        if (newest == null) return@LaunchedEffect
        actions.seen()
        // Follow the conversation, unless you have scrolled up to read.
        if (newest.fromMe || list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0)
    }
    val nearTop by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 10 } }
    LaunchedEffect(nearTop, messages.size) { if (nearTop) actions.loadOlder() }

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
                        onRetry = { actions.retry(m.id) },
                    )
                }
            }
        }

        Box(
            Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomPx = it.height }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 10.dp, vertical = 8.dp)
                .fillMaxWidth().glass(haze, RoundedCornerShape(28.dp)),
        ) {
            if (state.route == Route.NONE) CannotReply(c.source, c.isGroup, actions.openOriginal)
            else Composer(c.id, c.source, state.route, actions.send)
        }
    }
}

fun appName(source: Source) = if (source == Source.TEXTS) "your texting app" else source.label

private fun together(a: Message, b: Message) = a.fromMe == b.fromMe && a.sender == b.sender && b.at - a.at < GROUP_GAP_MS

@Composable
private fun Bubble(m: Message, source: Source, group: Boolean, joinsOlder: Boolean, joinsNewer: Boolean, onRetry: () -> Unit) {
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    val big = 24.dp
    val small = 7.dp
    val shape = if (m.fromMe) RoundedCornerShape(big, if (joinsOlder) small else big, if (joinsNewer) small else big, big)
    else RoundedCornerShape(if (joinsOlder) small else big, big, big, if (joinsNewer) small else big)
    Column(
        Modifier.fillMaxWidth().padding(top = if (joinsOlder) 3.dp else 12.dp),
        horizontalAlignment = if (m.fromMe) Alignment.End else Alignment.Start,
    ) {
        if (group && !m.fromMe && !joinsOlder && m.sender != null) {
            Text(m.sender, Modifier.padding(start = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = lamp.light)
        }
        Column(
            Modifier.padding(start = if (m.fromMe) 52.dp else 0.dp, end = if (m.fromMe) 0.dp else 52.dp).widthIn(max = 440.dp)
                .clip(shape).background(if (m.fromMe) lamp.bubble else room.raised),
        ) {
            if (m.attachment != null) AsyncImage(
                m.attachment, if (m.fromMe) "Photo you sent" else "Photo from ${m.sender ?: "them"}",
                Modifier.widthIn(min = 160.dp, max = 300.dp).heightIn(min = 120.dp, max = 340.dp), contentScale = ContentScale.Crop,
            )
            if (m.text.isNotEmpty()) SelectionContainer {
                Text(
                    remember(m.text) { linked(m.text) }, Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyLarge, color = if (m.fromMe) lamp.onBubble else room.ink,
                )
            }
        }
        if (m.delivery == Delivery.FAILED) {
            Text(
                "Not sent. Tap to try again.",
                Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onRetry).padding(horizontal = 12.dp, vertical = 14.dp),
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

private val linkStyle = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))

internal fun linked(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    val m = Patterns.WEB_URL.matcher(text)
    while (m.find()) {
        // Skip the domain half of an email address.
        if (m.start() > 0 && text[m.start() - 1] == '@') continue
        val url = m.group()
        val full = if (url.contains("://")) url else "https://$url"
        addLink(LinkAnnotation.Url(full, linkStyle), m.start(), m.end())
    }
}

@Composable
private fun Composer(chatId: String, source: Source, route: Route, onSend: (String) -> Unit) {
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    var draft by rememberSaveable(chatId) { mutableStateOf("") }
    val hint = if (route == Route.SMS) "Text message" else "Reply in ${if (source == Source.TEXTS) "Messages" else source.label}"
    Row(Modifier.padding(6.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = room.quiet)
            BasicTextField(
                draft, { draft = it }, Modifier.fillMaxWidth().semantics { contentDescription = hint }, maxLines = 6,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = room.ink), cursorBrush = SolidColor(lamp.light),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        }
        val ready = draft.isNotBlank()
        val fill by animateColorAsState(if (ready) lamp.bubble else room.line, label = "send")
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(fill).clickable(ready, role = Role.Button) { onSend(draft); draft = "" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.ArrowUpward, "Send", tint = if (ready) lamp.onBubble else room.quiet) }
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
            Modifier.heightIn(min = 48.dp).clip(CircleShape).background(lamp.bubble).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Text(if (source == Source.TEXTS) "Open app" else "Open ${source.label}", style = MaterialTheme.typography.labelLarge, color = lamp.onBubble) }
    }
}
