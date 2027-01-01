package com.kzaller.parlor.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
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

/** The backdrop. Light falls from the top in the colour of whichever source you are looking at. */
@Composable
fun LitRoom(source: Source?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val room = LocalRoom.current
    val light by animateColorAsState(room.lamp(source).bubble, tween(700), label = "room light")
    Box(
        modifier.fillMaxSize().drawBehind {
            drawRect(room.ground)
            val strength = if (room.dark) 0.26f else 0.34f
            drawRect(
                Brush.radialGradient(
                    0f to light.copy(alpha = strength), 0.45f to light.copy(alpha = strength * 0.35f), 1f to Color.Transparent,
                    center = Offset(size.width * 0.82f, -size.width * 0.12f),
                    radius = size.width.coerceAtMost(size.height) * 1.15f,
                ),
            )
        },
        content = content,
    )
}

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
        val shape = RoundedCornerShape(percent = 36)
        val fill = lerp(room.raised, lamp.bubble, if (room.dark) 0.30f else 0.24f)
        Box(Modifier.fillMaxSize().clip(shape).background(fill), contentAlignment = Alignment.Center) {
            val initials = initials(c.title)
            if (initials == null) {
                Icon(if (c.isGroup) Icons.Rounded.Group else Icons.Rounded.Person, null, Modifier.size(size * 0.46f), tint = room.ink)
            } else {
                Text(initials, style = MaterialTheme.typography.headlineSmall, fontSize = (size.value * 0.36f).sp, color = room.ink)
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
