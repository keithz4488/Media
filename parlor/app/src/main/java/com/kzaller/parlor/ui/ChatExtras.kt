package com.kzaller.parlor.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.name
import com.kzaller.parlor.data.parts
import me.saket.telephoto.zoomable.coil.ZoomableAsyncImage

/** One picture or video, the whole screen. Pinch or double-tap a picture to zoom. */
@Composable
internal fun Viewer(m: Message, onClose: () -> Unit, onSave: () -> Unit, onShare: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (m.parts.first().isVideo) Film(m.attachment!!, Modifier.fillMaxSize().safeDrawingPadding())
            else ZoomableAsyncImage(m.attachment, if (m.fromMe) "Photo you sent" else "Photo from ${m.sender ?: "them"}", Modifier.fillMaxSize())
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).safeDrawingPadding().padding(6.dp)) {
                IconButton(onClose) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
                Box(Modifier.weight(1f))
                if (Build.VERSION.SDK_INT >= 29) IconButton(onSave) { Icon(Icons.Rounded.Download, "Save to gallery", tint = Color.White) }
                IconButton(onShare) { Icon(Icons.Rounded.Share, "Share", tint = Color.White) }
            }
        }
    }
}

/** Every picture in a chat. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Gallery(load: suspend () -> List<Message>, onClose: () -> Unit, onOpen: (Message) -> Unit) {
    val room = LocalRoom.current
    val all by produceState<List<Message>?>(null) { value = load() }
    ModalBottomSheet(onClose, containerColor = room.ground) {
        Text("Photos", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        val found = all ?: return@ModalBottomSheet
        if (found.isEmpty()) Text("No photos in this chat yet.", Modifier.padding(start = 24.dp, end = 24.dp, bottom = 40.dp), color = room.quiet)
        else LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.navigationBarsPadding().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(found, key = { "${it.id} ${it.attachment}" }) { m ->
                AsyncImage(
                    m.parts.first().still, "Photo from ${if (m.fromMe) "you" else m.sender ?: "them"}, ${dayName(m.at)}",
                    Modifier.aspectRatio(1f).clip(gameShape(2, 4.dp)).background(room.raised).clickable(role = Role.Button) { onOpen(m) }, contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

/** Where to forward a message. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ForwardSheet(load: suspend () -> List<Conversation>, onClose: () -> Unit, onOther: () -> Unit, onPick: (Conversation) -> Unit) {
    val room = LocalRoom.current
    val chats by produceState(emptyList<Conversation>()) { value = load() }
    ModalBottomSheet(onClose, containerColor = room.ground) {
        Text("Forward to", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        LazyColumn(Modifier.navigationBarsPadding()) {
            item(key = "other") {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOther).padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Share, null) }
                    Text("Someone else, in any app", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
            items(chats, key = { it.id }) { c ->
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(c) }.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c, 44.dp)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.source.label, style = MaterialTheme.typography.bodySmall, color = room.quiet)
                    }
                }
            }
        }
    }
}

/** What a search inside one chat found, over the chat itself. */
@Composable
internal fun Found(words: String, load: suspend (String) -> List<Message>, onPick: (Message) -> Unit) {
    val room = LocalRoom.current
    val context = LocalContext.current
    val hits by produceState<List<Message>?>(null, words) { value = if (words.isBlank()) null else load(words) }
    LazyColumn(Modifier.fillMaxSize().background(room.ground)) {
        val found = hits
        if (found == null || found.isEmpty()) item {
            Text(if (found == null) "Search every message in this chat." else "Nothing found.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = room.quiet)
        }
        items(found.orEmpty(), key = { it.id }) { m ->
            Column(Modifier.fillMaxWidth().clickable { onPick(m) }.padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text("${if (m.fromMe) "You" else m.sender ?: "Them"}, ${shortTime(context, m.at)}", style = MaterialTheme.typography.labelMedium, color = room.quiet)
                Text(Replies.body(m.text), style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The line of another message that a reply carries. */
@Composable
internal fun Quote(words: String, ink: Color, bar: Color, modifier: Modifier = Modifier, who: String? = null) {
    Row(modifier.clip(gameShape(1)).background(ink.copy(alpha = 0.1f)).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = if (who == null) 20.dp else 34.dp).background(bar))
        Column(Modifier.padding(start = 9.dp)) {
            if (who != null) Text(who, style = MaterialTheme.typography.labelMedium, color = bar)
            Text(words, style = MaterialTheme.typography.bodyMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ConfirmDelete(title: String, body: String, onClose: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onClose, { TextButton({ onDelete(); onClose() }) { Text("Delete", color = LocalRoom.current.danger) } },
        dismissButton = { TextButton(onClose) { Text("Keep") } }, title = { Text(title) }, text = { Text(body) },
    )
}

@Composable
internal fun MuteDialog(onClose: () -> Unit, onMute: (Long) -> Unit) {
    AlertDialog(
        onClose, {}, dismissButton = { TextButton(onClose) { Text("Cancel") } }, title = { Text("Mute alerts") },
        text = {
            Column {
                for ((label, hours) in listOf("For 1 hour" to 1L, "For 8 hours" to 8L, "For 24 hours" to 24L, "Until I turn them back on" to null)) Box(
                    Modifier.fillMaxWidth().clip(gameShape(2, 4.dp)).clickable(role = Role.Button) {
                        onMute(if (hours == null) Long.MAX_VALUE else System.currentTimeMillis() + hours * 60 * 60_000L); onClose()
                    }.heightIn(min = 48.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart,
                ) { Text(label, style = MaterialTheme.typography.bodyLarge) }
            }
        },
    )
}

@Composable
internal fun NameDialog(c: Conversation, onClose: () -> Unit, onName: (String?) -> Unit) {
    var name by remember { mutableStateOf(c.name) }
    AlertDialog(
        onClose, { TextButton({ onName(name.takeIf { it.isNotBlank() && it.trim() != c.title }); onClose() }) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } }, title = { Text(if (c.isGroup) "Rename group" else "Nickname") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true)
                Text("Only you see this. Clear it to go back to ${c.title}.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = LocalRoom.current.quiet)
            }
        },
    )
}
