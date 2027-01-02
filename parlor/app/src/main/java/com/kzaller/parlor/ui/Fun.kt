package com.kzaller.parlor.ui

import android.animation.ValueAnimator
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import com.kzaller.parlor.data.GameTheme
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.compose.OnParticleSystemUpdateListener
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.PartySystem
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.Rotation
import nl.dionsegijn.konfetti.core.emitter.Emitter
import nl.dionsegijn.konfetti.core.models.Shape
import nl.dionsegijn.konfetti.core.models.Size as Bit
import nl.dionsegijn.konfetti.xml.image.DrawableImage

/** Whether the extras are wanted, and the hidden game's high score. */
class Play(val on: Boolean = true, val best: Int = 0, val scored: (Int) -> Unit = {})

val LocalPlay = compositionLocalOf { Play() }

/** What rains down when certain words are said. An empty list means confetti in the theme's own colours. */
internal enum class Treat(val words: Regex?, vararg val emoji: String) {
    NEW_YEAR("happy new year", "🎆", "🥳", "✨"),
    BIRTHDAY("happy (\\w+ )?(birthday|bday|b-day)|hbd", "🎂", "🎈", "🎉"),
    CONGRATS("congrats|congratulations|we did it|you did it"),
    WINTER("merry christmas|happy holidays|snow day|let it snow", "❄️", "🎄", "⛄"),
    SPOOKY("happy halloween|trick or treat", "🎃", "👻", "🦇"),
    LOVE("i love you|love you|love u|ily", "❤️", "💖", "💕"),
    NIGHT("good ?night|sweet dreams", "🌙", "⭐", "💤"),
    WINNER("gg|good game|high score", "🏆", "🎮", "🕹️"),
    INVADERS("pew pew( pew)*", "👾", "💥", "🚀"),
    PIZZA("pizza (night|time|party)", "🍕"),
    TACOS("taco (tuesday|night|time)", "🌮"),
    BLOCKS("textris|tetris"),
    // Only from the search box.
    LIVES(null as String?, "🍄", "⭐", "👾", "🕹️"),
    CAKE(null as String?, "🍰");

    constructor(words: String?, vararg emoji: String) : this(words?.let { Regex("(?<![\\w'])($it)(?![\\w'])", RegexOption.IGNORE_CASE) }, *emoji)

    companion object {
        fun of(text: String): Treat? = entries.firstOrNull { it.words?.containsMatchIn(text) == true }
    }
}

/** Codes for the search box. */
internal enum class Cheat { LIVES, ROLL, CAKE, GAME;
    companion object {
        fun of(typed: String): Cheat? = when (typed.trim().lowercase().replace(Regex("[^a-z ]"), "")) {
            "konami", "konami code", "uuddlrlrba", "up up down down left right left right b a" -> LIVES
            "do a barrel roll", "barrel roll" -> ROLL
            "the cake is a lie" -> CAKE
            "textris", "tetris" -> GAME
            else -> null
        }
    }
}

/** Android's own "remove animations" switch counts as a no. */
@Composable
internal fun playful() = LocalPlay.current.on && remember { ValueAnimator.areAnimatorsEnabled() }

private fun picture(emoji: String): Shape {
    val side = (Resources.getSystem().displayMetrics.density * 30).toInt()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = side * 0.78f; textAlign = Paint.Align.CENTER }
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    Canvas(bitmap).drawText(emoji, side / 2f, side / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    return Shape.DrawableShape(DrawableImage(BitmapDrawable(Resources.getSystem(), bitmap), side, side), tint = false, applyAlpha = true)
}

/** Falls over the top of everything, and lets every touch through. The particles are Konfetti's. */
@Composable
internal fun Shower(treat: Treat, modifier: Modifier = Modifier, onDone: () -> Unit) {
    val pieces = LocalLook.current.pieces
    val parties = remember(treat) {
        val shapes = treat.emoji.map(::picture).ifEmpty { listOf(Shape.Square) }
        val plain = treat.emoji.isEmpty()
        listOf(Party(
            angle = 90, spread = 40, speed = 0f, maxSpeed = 14f, damping = 0.9f,
            size = if (plain) listOf(Bit(8), Bit(12), Bit(16)) else listOf(Bit(22), Bit(30)),
            colors = pieces.map { it.toArgb() }, shapes = shapes, timeToLive = 3_200,
            // Turned edge-on, a cake is hard to make out.
            rotation = if (plain) Rotation.enabled() else Rotation.disabled(),
            position = Position.Relative(0.0, -0.05).between(Position.Relative(1.0, -0.05)),
            emitter = Emitter(1_600, TimeUnit.MILLISECONDS).perSecond(if (plain) 70 else 26),
        ))
    }
    KonfettiView(modifier.fillMaxSize(), parties, object : OnParticleSystemUpdateListener {
        override fun onParticleSystemEnded(system: PartySystem, activeSystems: Int) { if (activeSystems == 0) onDone() }
    })
}

/** Messages that have had their moment, so that coming back to a chat does not set it off again. */
private val enjoyed = HashSet<Long>()
internal fun firstTime(id: Long) = enjoyed.add(id)

/** Pops into place when it has only just arrived, and is simply there otherwise. */
@Composable
internal fun Modifier.arriving(fresh: Boolean, fromRight: Boolean): Modifier {
    val play = playful()
    val grow = remember { Animatable(if (fresh && play) 0.6f else 1f) }
    LaunchedEffect(Unit) { if (grow.value != 1f) grow.animateTo(1f, spring(0.5f, Spring.StiffnessMedium)) }
    return graphicsLayer { scaleX = grow.value; scaleY = grow.value; transformOrigin = TransformOrigin(if (fromRight) 1f else 0f, 1f) }
}

/** Jumps whenever [count] goes up. */
@Composable
internal fun Modifier.pops(count: Int): Modifier {
    val play = playful()
    val scale = remember { Animatable(1f) }
    var before by remember { mutableIntStateOf(count) }
    LaunchedEffect(count) {
        if (count > before && play) { scale.snapTo(1.5f); scale.animateTo(1f, spring(0.35f, Spring.StiffnessMedium)) }
        before = count
    }
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** The app's name. Tap it and the letters hop while the theme's hero runs past; five quick taps, or a hold, open the game. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Title(name: String, modifier: Modifier, onRun: () -> Unit, onGame: () -> Unit) {
    val play = playful()
    val hop = remember { Animatable(1f) }
    var taps by remember { mutableIntStateOf(0) }
    var last by remember { mutableLongStateOf(0L) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val tap = {
        val now = System.currentTimeMillis()
        taps = if (now - last < 600) taps + 1 else 1
        last = now
        if (taps >= 5) { taps = 0; onGame() }
        else if (play) { onRun(); scope.launch { hop.snapTo(0f); hop.animateTo(1f, tween(750, easing = LinearEasing)) } }
    }
    Row(
        modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = onGame, onClick = { tap() })
            .clearAndSetSemantics { heading(); text = AnnotatedString(name); onClick { tap(); true } },
    ) {
        name.forEachIndexed { i, letter ->
            Text("$letter", Modifier.graphicsLayer {
                val t = (hop.value * 1.6f - i * 0.6f / name.length).coerceIn(0f, 1f)
                translationY = -sin(t * PI).toFloat() * 12.dp.toPx()
            }, style = MaterialTheme.typography.displaySmall, maxLines = 1)
        }
    }
}

/** Whoever stars in this theme's game, running across the top once for every change of [go]. */
@Composable
internal fun Runner(go: Int, band: Band, modifier: Modifier) {
    val look = LocalLook.current
    val sprite = look.sprite?.let { painterResource(it) }
    val at = remember { Animatable(1f) }
    val play = playful()
    LaunchedEffect(go) { if (play && go > 0) { at.snapTo(0f); at.animateTo(1f, tween(1_500, easing = LinearEasing)) } }
    androidx.compose.foundation.Canvas(modifier) {
        if (at.value >= 1f) return@Canvas
        val side = 28.dp.toPx()
        val x = -side + at.value * (size.width + side * 2)
        val y = size.height - side - 2.dp.toPx() - kotlin.math.abs(sin(at.value * 9 * PI)).toFloat() * 9.dp.toPx()
        when {
            look.theme == GameTheme.MAZE -> muncher(Offset(x, y + side / 2), side / 2, (at.value * 24).toInt() % 2 == 0, look.pieces[1])
            sprite != null -> translate(x, y) { with(sprite) { draw(Size(side, side), colorFilter = ColorFilter.tint(band.chip)) } }
            else -> for ((dx, dy) in listOf(0 to 1, 1 to 1, 2 to 1, 1 to 0)) block(x + dx * side / 3, y + dy * side / 3, side / 3, look.pieces[3 % look.pieces.size])
        }
    }
}

/** A line of text that says its piece and goes. */
@Composable
internal fun Shout(words: String, color: Color, modifier: Modifier, onDone: () -> Unit) {
    val up = remember { Animatable(0f) }
    LaunchedEffect(words) { up.animateTo(1f, spring(0.45f, Spring.StiffnessMediumLow)); delay(1_600); onDone() }
    Text(words, modifier.graphicsLayer { scaleX = up.value; scaleY = up.value }, style = MaterialTheme.typography.displaySmall, color = color)
}
