package com.kzaller.parlor.ui

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.kzaller.parlor.data.Card
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Part
import com.kzaller.parlor.data.only
import com.kzaller.parlor.data.parts
import com.kzaller.parlor.data.readCard
import com.kzaller.parlor.data.views
import android.view.LayoutInflater
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.kzaller.parlor.ParlorApplication
import com.kzaller.parlor.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Everything in a message that is not words: one picture or clip large, several as tiles, then recordings, cards and files. */
@Composable
internal fun MediaParts(m: Message, ink: Color, accent: Color, onMenu: () -> Unit, onLove: (() -> Unit)?, onView: (Message) -> Unit, onOpen: (Part) -> Unit) {
    val views = remember(m.media, m.attachment) { m.views }
    val rest = remember(m.media) { m.parts.filter { !it.isImage && !it.isVideo } }
    val single = views.singleOrNull()
    if (single != null) Tile(m, single, Modifier.widthIn(min = 160.dp, max = 300.dp).heightIn(min = 120.dp, max = 340.dp), 1, 1, onMenu, onLove, onView)
    else if (views.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        // An odd one goes first, across the whole width.
        val odd = views.size % 2
        if (odd == 1) Tile(m, views[0], Modifier.size(299.dp, 200.dp), 1, views.size, onMenu, onLove, onView)
        views.drop(odd).chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                pair.forEachIndexed { i, p -> Tile(m, p, Modifier.size(148.dp), odd + row * 2 + i + 1, views.size, onMenu, onLove, onView) }
            }
        }
    }
    for (p in rest) when {
        p.isAudio -> AudioBar(p.uri, ink, accent, Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
        p.isCard -> CardBar(p, ink, accent) { onOpen(p) }
        else -> OpenBar({ Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = accent) }, "File", p.type.substringAfter('/').uppercase(), ink) { onOpen(p) }
    }
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(m: Message, p: Part, modifier: Modifier, n: Int, of: Int, onMenu: () -> Unit, onLove: (() -> Unit)?, onView: (Message) -> Unit) {
    val what = if (p.isGif) "GIF" else if (p.isVideo) "Video" else "Photo"
    val name = (if (m.fromMe) "$what you sent" else "$what from ${m.sender ?: "them"}") + if (of > 1) ", $n of $of" else ""
    Box(
        modifier.then(if (p.isVideo) Modifier.background(Color(0xFF1B1B20)) else Modifier)
            .combinedClickable(onLongClickLabel = "Message options", onLongClick = onMenu, onDoubleClick = onLove, onClickLabel = if (p.isVideo) "Play" else "View photo") { onView(m.only(p)) },
        contentAlignment = Alignment.Center, propagateMinConstraints = true,
    ) {
        if (p.isGif && playful()) Loop(p.uri, name) else AsyncImage(p.still, name, contentScale = ContentScale.Crop)
        // Its own box, or it would be stretched to the size of the picture.
        if (p.isVideo && !(p.isGif && playful())) Box(contentAlignment = Alignment.Center) {
            Box(Modifier.size(56.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(34.dp), tint = Color.White)
            }
        }
    }
}

/** The one recording being listened to, wherever it was started. Starting another stops it. */
internal object Listening {
    var address by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var at by mutableLongStateOf(0L); private set
    private var player: ExoPlayer? = null

    fun toggle(context: Context, uri: String) {
        val now = player
        if (now != null && address == uri) {
            if (now.isPlaying) now.pause() else {
                if (now.playbackState == Player.STATE_ENDED) now.seekTo(0)
                now.play()
            }
            return
        }
        stop()
        val app = context.applicationContext
        address = uri
        player = player(app, uri, C.AUDIO_CONTENT_TYPE_SPEECH).apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlayerError(error: PlaybackException) {
                    this@Listening.stop()
                    Toast.makeText(app, "This phone cannot play that recording", Toast.LENGTH_SHORT).show()
                }
            })
        }
    }

    fun tick() { player?.let { at = it.currentPosition } }

    fun seek(uri: String, to: Long) {
        if (uri == address) { player?.seekTo(to); at = to }
    }

    fun stop() {
        player?.release()
        player = null
        address = null
        playing = false
        at = 0
    }
}

/** A video on Discord gets its first picture made there, which beats fetching the whole thing for one. */
internal val Part.still get() = if (isVideo && uri.startsWith(CDN)) uri.replaceFirst(CDN, "https://media.discordapp.net/attachments/").replaceFirst("#", "?format=webp#") else uri
private const val CDN = "https://cdn.discordapp.com/attachments/"

/** Plays what is on the phone, or on Discord. */
@OptIn(UnstableApi::class)
private fun film(context: Context) = ExoPlayer.Builder(context).apply {
    (context.applicationContext as? ParlorApplication)?.let { app ->
        setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(app, OkHttpDataSource.Factory { app.discord.api.http.newCall(it) })))
    }
}

/** A GIF: silent, and round and round. */
@OptIn(UnstableApi::class)
@Composable
private fun Loop(uri: String, name: String) {
    val context = LocalContext.current
    val film = remember(uri) {
        film(context.applicationContext).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ALL
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { film.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { film.play() }
    DisposableEffect(film) { onDispose { film.release() } }
    AndroidView(
        { (LayoutInflater.from(it).inflate(R.layout.loop, null) as PlayerView).apply { player = film } },
        Modifier.size(260.dp, 200.dp).semantics { contentDescription = name },
    )
}

/** Pauses for calls and other apps, and when the earphones come out. */
private fun player(context: Context, uri: String, kind: Int) = film(context).build().apply {
    setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(kind).build(), true)
    setHandleAudioBecomingNoisy(true)
    setMediaItem(MediaItem.fromUri(uri))
    prepare()
    playWhenReady = true
}

/** Nothing goes on playing once its chat is closed or Textris is left. */
@Composable
internal fun StopListening() {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { Listening.stop() }
    DisposableEffect(Unit) { onDispose { Listening.stop() } }
}

private suspend fun lengthOf(context: Context, uri: String): Long = withContext(Dispatchers.IO) {
    if (uri.startsWith("https:")) return@withContext 0
    val reader = MediaMetadataRetriever()
    try {
        val address = Uri.parse(uri)
        if (address.scheme == "file") reader.setDataSource(address.path) else reader.setDataSource(context, address)
        reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
    } catch (e: RuntimeException) {
        0
    } finally {
        reader.release()
    }
}

internal fun minutes(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

/** A recording: play or pause, how far along it is, and how long it lasts. */
@Composable
internal fun AudioBar(uri: String, ink: Color, accent: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val length by produceState(0L, uri) { value = lengthOf(context, uri) }
    val mine = Listening.address == uri
    val playing = mine && Listening.playing
    LaunchedEffect(playing) { while (playing) { Listening.tick(); delay(80) } }
    AudioTrack(playing, if (mine) Listening.at else 0, length, ink, accent, modifier, { Listening.toggle(context, uri) }) { Listening.seek(uri, it) }
}

@Composable
internal fun AudioTrack(playing: Boolean, at: Long, length: Long, ink: Color, accent: Color, modifier: Modifier, onToggle: () -> Unit, onSeek: (Long) -> Unit) {
    val done = if (length > 0) (at.toFloat() / length).coerceIn(0f, 1f) else 0f
    Row(modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(gameShape(2, 4.dp)).clickable(role = Role.Button, onClick = onToggle), contentAlignment = Alignment.Center) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", Modifier.size(32.dp), tint = accent)
        }
        Box(
            Modifier.padding(horizontal = 6.dp).width(136.dp).height(40.dp).progressSemantics(done)
                .pointerInput(length) { if (length > 0) detectTapGestures { onSeek((it.x / size.width * length).toLong().coerceIn(0, length)) } }
                .drawBehind {
                    // Blocks that fill up, as on a power bar.
                    val n = 17
                    val step = size.width / n
                    val h = 12.dp.toPx()
                    for (i in 0 until n) drawRect(if ((i + 0.5f) / n <= done) accent else ink.copy(alpha = 0.26f), Offset(i * step, (size.height - h) / 2), Size(step * 0.66f, h))
                },
        )
        Text(if (length > 0) minutes(if (at > 0) at else length) else "Audio", Modifier.padding(start = 4.dp, end = 8.dp), style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1)
    }
}

@Composable
private fun CardBar(p: Part, ink: Color, accent: Color, onOpen: () -> Unit) {
    val context = LocalContext.current
    val card by produceState(Card("Contact card", emptyList()), p.uri) {
        value = withContext(Dispatchers.IO) {
            // A card can hold a photo; the name and number come well before this much.
            runCatching { context.contentResolver.openInputStream(Uri.parse(p.uri))!!.use { readCard(it.readBytes().decodeToString(0, throwOnInvalidSequence = false)) } }.getOrNull()
        } ?: value
    }
    OpenBar({ Icon(Icons.Rounded.Person, null, tint = accent) }, card.name, card.phones.firstOrNull() ?: "Tap to open", ink, onOpen)
}

@Composable
private fun OpenBar(icon: @Composable () -> Unit, title: String, below: String, ink: Color, onOpen: () -> Unit) {
    Row(
        Modifier.widthIn(min = 200.dp).clickable(onClickLabel = "Open in another app", role = Role.Button, onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(gameShape(2, 4.dp)).background(ink.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { icon() }
        Column(Modifier.padding(start = 12.dp, end = 6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(below, style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A clip, the whole screen, with Android's usual controls. */
@OptIn(UnstableApi::class)
@Composable
internal fun Film(uri: String, modifier: Modifier) {
    val context = LocalContext.current
    val film = remember(uri) {
        Listening.stop()
        player(context.applicationContext, uri, C.AUDIO_CONTENT_TYPE_MOVIE)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { film.pause() }
    DisposableEffect(film) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = Toast.makeText(context, "This phone cannot play that video. Try sharing it to another app.", Toast.LENGTH_LONG).show()
        }
        film.addListener(listener)
        onDispose { film.release() }
    }
    AndroidView({ PlayerView(it).apply { player = film; setShowNextButton(false); setShowPreviousButton(false); keepScreenOn = true } }, modifier)
}
