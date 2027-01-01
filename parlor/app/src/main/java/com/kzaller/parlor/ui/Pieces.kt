package com.kzaller.parlor.ui

import android.app.Activity
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kzaller.parlor.R
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Source
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import java.util.Calendar
import java.util.Date

val Source.mark: Int
    get() = when (this) {
        Source.TEXTS -> R.drawable.brand_texts
        Source.MESSENGER -> R.drawable.brand_messenger
        Source.DISCORD -> R.drawable.brand_discord
        Source.TEAMS -> R.drawable.brand_teams
    }

/** A band of colour with the page sitting on it as a rounded sheet. */
@Composable
fun Banded(band: Band, header: @Composable ColumnScope.() -> Unit, sheet: @Composable BoxScope.() -> Unit) {
    val room = LocalRoom.current
    StatusIcons(dark = band.ink.luminance() < 0.5f)
    Column(Modifier.fillMaxSize().background(band.fill)) {
        CompositionLocalProvider(LocalContentColor provides band.ink) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)), content = header)
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).background(room.ground),
            content = sheet,
        )
    }
}

/** Keeps the clock and battery readable over whatever colour is behind them. */
@Composable
private fun StatusIcons(dark: Boolean) {
    val view = LocalView.current
    LaunchedEffect(dark) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = dark
    }
}

/** Shrinks under your finger and bounces back. */
@Composable
fun Modifier.bouncy(source: InteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(0.35f, Spring.StiffnessMedium), label = "bounce")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Rounded polygons from Google's graphics-shapes library, used as avatar outlines. */
class PolygonShape(polygon: RoundedPolygon) : Shape {
    private val path = polygon.normalized().toPath()
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val scaled = android.graphics.Path(path)
        scaled.transform(android.graphics.Matrix().apply { setScale(size.width, size.height) })
        return Outline.Generic(scaled.asComposePath())
    }
}

val Cookie = PolygonShape(RoundedPolygon.star(9, innerRadius = 0.86f, rounding = CornerRounding(0.5f)))
private val Clover = PolygonShape(RoundedPolygon.star(4, innerRadius = 0.72f, rounding = CornerRounding(0.42f)))
private val Flower = PolygonShape(RoundedPolygon.star(6, innerRadius = 0.80f, rounding = CornerRounding(0.5f)))
private val Scallop = PolygonShape(RoundedPolygon.star(12, innerRadius = 0.90f, rounding = CornerRounding(0.5f)))
private val people = listOf(CircleShape, Cookie, RoundedCornerShape(percent = 34), Flower, Scallop, Clover)

/** Everyone keeps the same shape for good, which makes them quicker to spot. */
private fun shapeFor(c: Conversation): Shape = people[Math.floorMod(c.id.hashCode(), people.size)]

@Composable
fun Modifier.glass(haze: HazeState, shape: Shape): Modifier {
    val room = LocalRoom.current
    return clip(shape)
        .hazeEffect(haze, HazeStyle(backgroundColor = room.ground, tint = HazeTint(room.raised.copy(alpha = 0.72f)), blurRadius = 24.dp))
        .border(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = if (room.dark) 0.16f else 0.9f), room.line.copy(alpha = 0.5f)),
            ),
            shape,
        )
}

@Composable
fun Avatar(c: Conversation, size: Dp, modifier: Modifier = Modifier, badge: Boolean = true) {
    val room = LocalRoom.current
    val lamp = room.lamp(c.source)
    Box(modifier.size(size)) {
        val shape = shapeFor(c)
        // Without a badge it is sitting on a band of its own colour, and needs to stand off it.
        val fill = if (badge) lerp(room.ground, lamp.bubble, if (room.dark) 0.42f else 0.26f) else room.ground
        Box(Modifier.fillMaxSize().clip(shape).background(fill), contentAlignment = Alignment.Center) {
            val initials = initials(c.title)
            if (initials == null) {
                Icon(if (c.isGroup) Icons.Rounded.Group else Icons.Rounded.Person, null, Modifier.size(size * 0.46f), tint = room.ink)
            } else {
                Text(initials, style = MaterialTheme.typography.headlineSmall, fontSize = (size.value * 0.29f).sp, color = room.ink)
            }
            if (c.avatar != null) AsyncImage(c.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (badge) {
            Box(
                Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(size * 0.40f)
                    .background(room.ground, CircleShape).padding(2.dp).background(lamp.bubble, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(c.source.mark), null, Modifier.size(size * 0.20f), tint = lamp.onBubble) }
        }
    }
}

/** Null when a name has no letters to show, such as a bare phone number. */
internal fun initials(title: String): String? {
    val words = title.split(' ', ',').filter { it.firstOrNull()?.isLetter() == true }
    return when (words.size) {
        0 -> null
        1 -> words[0].take(1)
        else -> words[0].take(1) + words[1].take(1)
    }?.uppercase()
}

private fun daysAgo(at: Long, now: Long): Int {
    fun midnight(t: Long) = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return Math.round((midnight(now) - midnight(at)) / 86_400_000.0).toInt()
}

fun clock(context: Context, at: Long): String = DateFormat.getTimeFormat(context).format(Date(at))

private fun date(pattern: String, at: Long) =
    DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), pattern), at).toString()

fun shortTime(context: Context, at: Long, now: Long = System.currentTimeMillis()): String = when (daysAgo(at, now)) {
    in Int.MIN_VALUE..0 -> clock(context, at)
    1 -> "Yesterday"
    in 2..6 -> date("EEE", at)
    in 7..300 -> date("MMMd", at)
    else -> date("MMMy", at)
}

fun dayName(at: Long, now: Long = System.currentTimeMillis()): String = when (daysAgo(at, now)) {
    in Int.MIN_VALUE..0 -> "Today"
    1 -> "Yesterday"
    in 2..6 -> date("EEEE", at)
    in 7..300 -> date("EEEEMMMMd", at)
    else -> date("MMMMdy", at)
}

fun sameDay(a: Long, b: Long) = daysAgo(a, b) == 0
