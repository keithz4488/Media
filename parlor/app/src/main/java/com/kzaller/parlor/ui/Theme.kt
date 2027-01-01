package com.kzaller.parlor.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kzaller.parlor.R
import com.kzaller.parlor.data.Source

/** Each source is a lamp: [light] tints the room and its marks, [bubble] is what you say in it. */
@Immutable
data class Lamp(val light: Color, val bubble: Color, val onBubble: Color)

@Immutable
data class Room(
    val dark: Boolean,
    val ground: Color,
    val raised: Color,
    val line: Color,
    val ink: Color,
    val quiet: Color,
    val danger: Color,
    val lamps: Map<Source, Lamp>,
) {
    fun lamp(source: Source?): Lamp = lamps.getValue(source ?: Source.TEXTS)
}

private val Night = Room(
    dark = true,
    ground = Color(0xFF0C1412), raised = Color(0xFF18231F), line = Color(0xFF2A3833),
    ink = Color(0xFFEAF1ED), quiet = Color(0xFF9DB0A8), danger = Color(0xFFFF8A7A),
    lamps = mapOf(
        Source.TEXTS to Lamp(Color(0xFFFFB547), Color(0xFFFFB547), Color(0xFF2B1B00)),
        Source.MESSENGER to Lamp(Color(0xFF5CB3FF), Color(0xFF1469D6), Color.White),
        Source.DISCORD to Lamp(Color(0xFF98A1FF), Color(0xFF5059DB), Color.White),
        Source.TEAMS to Lamp(Color(0xFFE08BD0), Color(0xFF96408A), Color.White),
    ),
)

private val Day = Room(
    dark = false,
    ground = Color(0xFFE9F0ED), raised = Color(0xFFFBFDFC), line = Color(0xFFCFDBD6),
    ink = Color(0xFF10201B), quiet = Color(0xFF52665E), danger = Color(0xFFB3261E),
    lamps = mapOf(
        Source.TEXTS to Lamp(Color(0xFF8F5600), Color(0xFFFFC163), Color(0xFF2B1B00)),
        Source.MESSENGER to Lamp(Color(0xFF0B5CC4), Color(0xFF1469D6), Color.White),
        Source.DISCORD to Lamp(Color(0xFF4049C4), Color(0xFF5059DB), Color.White),
        Source.TEAMS to Lamp(Color(0xFF8A3380), Color(0xFF96408A), Color.White),
    ),
)

val LocalRoom = staticCompositionLocalOf { Night }

// Fixed weights cut from the variable originals, so every phone draws them the same.
private val Display = FontFamily(
    Font(R.font.bricolage_grotesque_600, FontWeight(600)),
    Font(R.font.bricolage_grotesque_700, FontWeight(700)),
)
private val Body = FontFamily(
    Font(R.font.instrument_sans_400, FontWeight(400)),
    Font(R.font.instrument_sans_500, FontWeight(500)),
    Font(R.font.instrument_sans_600, FontWeight(600)),
)

private val Type = Typography().run {
    fun TextStyle.body(size: Int, line: Int, weight: Int = 400) =
        copy(fontFamily = Body, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = 0.sp)
    Typography(
        displaySmall = displaySmall.copy(fontFamily = Display, fontWeight = FontWeight(700), fontSize = 42.sp, lineHeight = 46.sp, letterSpacing = (-1).sp),
        headlineSmall = headlineSmall.copy(fontFamily = Display, fontWeight = FontWeight(600), fontSize = 24.sp, lineHeight = 29.sp, letterSpacing = (-0.3).sp),
        titleMedium = titleMedium.body(17, 22, 600),
        bodyLarge = bodyLarge.body(16, 22),
        bodyMedium = bodyMedium.body(15, 20),
        bodySmall = bodySmall.body(13, 17),
        labelLarge = labelLarge.body(15, 20, 600),
        labelMedium = labelMedium.body(13, 16, 500),
        labelSmall = labelSmall.body(12, 15, 600),
    )
}

@Composable
fun ParlorTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val room = if (dark) Night else Day
    val lamp = room.lamp(Source.TEXTS)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = lamp.light, onPrimary = if (dark) lamp.onBubble else Color.White,
        background = room.ground, onBackground = room.ink,
        surface = room.ground, onSurface = room.ink, onSurfaceVariant = room.quiet,
        surfaceContainerLow = room.raised, surfaceContainer = room.raised, surfaceContainerHigh = room.raised,
        surfaceContainerHighest = room.line, outline = room.quiet, outlineVariant = room.line,
        error = room.danger,
    )
    MaterialTheme(colorScheme = scheme, typography = Type) {
        CompositionLocalProvider(LocalRoom provides room, LocalContentColor provides room.ink, content = content)
    }
}
