package com.kzaller.parlor.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import android.Manifest
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kzaller.parlor.data.Attached
import com.kzaller.parlor.data.Mic
import kotlinx.coroutines.delay

/** A voice message in the making. [onMade] gets it once recording stops, to be listened to before it is sent. */
internal class Voice(private val mic: Mic, private val context: Context, private val ask: () -> Unit, private val onMade: (Attached) -> Unit) {
    var recording by mutableStateOf(false); private set
    var ms by mutableLongStateOf(0L); private set
    val levels = mutableStateListOf<Float>()
    private var since = 0L

    fun begin(): Boolean {
        if (!mic.allowed()) { ask(); return false }
        Listening.stop()
        levels.clear()
        ms = 0
        since = SystemClock.elapsedRealtime()
        recording = mic.start { if (recording) { finish(); say("That is as long as a text can carry") } }
        if (!recording) say("The microphone is busy")
        return recording
    }

    fun tick() {
        ms = SystemClock.elapsedRealtime() - since
        levels += mic.level()
        if (levels.size > BARS) levels.removeAt(0)
    }

    fun finish() {
        if (!recording) return
        recording = false
        mic.stop()?.let(onMade) ?: say("Too short. Hold the mic while you talk, or tap it to start and again to stop.")
    }

    fun cancel() {
        if (recording) mic.cancel()
        recording = false
    }

    private fun say(words: String) = Toast.makeText(context, words, Toast.LENGTH_SHORT).show()

    companion object { const val BARS = 28 }
}

/** Null where there is no microphone to use. */
@Composable
internal fun rememberVoice(mic: Mic?, onMade: (Attached) -> Unit): Voice? {
    if (mic == null) return null
    val context = LocalContext.current
    val made by rememberUpdatedState(onMade)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Android stops asking after two refusals, so say where else to go.
        Toast.makeText(context, if (ok) "Now hold or tap the mic to record" else "To record, allow the microphone in Settings > Apps > Textris > Permissions", Toast.LENGTH_LONG).show()
    }
    val voice = remember(mic) { Voice(mic, context, { ask.launch(Manifest.permission.RECORD_AUDIO) }) { made(it) } }
    // Android silences the microphone for apps you are not looking at.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.finish() }
    DisposableEffect(voice) { onDispose { voice.cancel() } }
    val view = LocalView.current
    LaunchedEffect(voice.recording) {
        view.keepScreenOn = voice.recording
        while (voice.recording) { voice.tick(); delay(90) }
    }
    return voice
}

/** Takes the place of the message box while recording. */
@Composable
internal fun RecordingBar(voice: Voice, modifier: Modifier = Modifier) {
    val room = LocalRoom.current
    Row(modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(voice::cancel, Modifier.size(48.dp)) { Icon(Icons.Rounded.Delete, "Throw the recording away", tint = room.quiet) }
        Box(Modifier.size(10.dp).background(room.danger, gameShape(1)))
        Text(minutes(voice.ms), Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.titleMedium, color = room.ink)
        Canvas(Modifier.weight(1f).height(32.dp).padding(end = 12.dp)) {
            val step = size.width / Voice.BARS
            voice.levels.forEachIndexed { i, level ->
                // Loudness is heard by proportion, so quiet talk still shows.
                val h = (kotlin.math.sqrt(level) * size.height).coerceIn(3.dp.toPx(), size.height)
                drawRect(room.danger, Offset(size.width - (voice.levels.size - i) * step, (size.height - h) / 2), Size(step * 0.6f, h))
            }
        }
    }
}

private const val HOLD_MS = 450L

/** Send, or with nothing to send, the microphone: hold it while you talk, or tap to start and tap to stop. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SendButton(ready: Boolean, lamp: Lamp, voice: Voice?, onLater: (() -> Unit)?, onSend: () -> Unit) {
    val room = LocalRoom.current
    val recording = voice?.recording == true
    // Takes off with the message, and the next one comes up from below.
    val fly = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val playful = playful()
    val send = {
        onSend()
        if (playful) scope.launch { fly.animateTo(-1f, tween(160)); fly.snapTo(1f); fly.animateTo(0f, spring(0.6f, Spring.StiffnessMedium)) }
        Unit
    }
    val fill by animateColorAsState(if (recording) room.danger else if (ready) lamp.bubble else room.line, label = "send")
    val act = when {
        voice != null && (recording || !ready) -> Modifier.pointerInput(voice) {
            awaitEachGesture {
                val down = awaitFirstDown().also { it.consume() }
                val stopping = voice.recording
                if (!stopping && !voice.begin()) return@awaitEachGesture
                var at = down.uptimeMillis
                do {
                    val e = awaitPointerEvent()
                    at = e.changes.maxOf { it.uptimeMillis }
                } while (e.changes.any { it.pressed })
                if (stopping || at - down.uptimeMillis > HOLD_MS) voice.finish()
            }
        }.semantics { role = Role.Button; onClick { if (voice.recording) voice.finish() else voice.begin(); true } }
        ready && onLater != null -> Modifier.combinedClickable(role = Role.Button, onLongClickLabel = "Send later", onLongClick = onLater, onClick = send)
        else -> Modifier.clickable(ready, role = Role.Button, onClick = send)
    }
    Box(Modifier.size(48.dp).clip(gameShape(2, 4.dp)).background(fill).then(act), contentAlignment = Alignment.Center) {
        if (recording) Icon(Icons.Rounded.Stop, "Stop recording", tint = room.ground)
        else if (!ready && voice != null) Icon(Icons.Rounded.Mic, "Record a voice message", tint = lamp.light)
        else Icon(Icons.Rounded.ArrowUpward, "Send", Modifier.graphicsLayer { translationY = fly.value * size.height * 2 }, tint = if (ready) lamp.onBubble else room.quiet)
    }
}
