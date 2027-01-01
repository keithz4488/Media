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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kzaller.parlor.R
import com.kzaller.parlor.data.Source

/** [bubble] is a source's own colour; [light] is the version that reads as text on the background. */
@Immutable
data class Lamp(val light: Color, val bubble: Color, val onBubble: Color)

/** The coloured band across the top of a screen. */
@Immutable
data class Band(val fill: Color, val ink: Color, val chip: Color, val onChip: Color)

@Immutable
data class Room(
    val dark: Boolean,
    val ground: Color,
    val raised: Color,
    val line: Color,
    val ink: Color,
    val quiet: Color,
    val danger: Color,
    /** For everything at once, when no single source is showing. */
    val home: Lamp,
    val lamps: Map<Source, Lamp>,
) {
    fun lamp(source: Source?): Lamp = if (source == null) home else lamps.getValue(source)

    /** Full colour by day; by night the same colour turned down, so it does not glare. */
    fun band(source: Source?): Band = lamp(source).let {
        // Yellow turned down is brown, so the night-time home band stays neutral.
        if (dark) Band(if (source == null) raised else lerp(ground, it.bubble, 0.34f), ink, it.bubble, it.onBubble)
        else Band(it.bubble, it.onBubble, it.onBubble, it.bubble)
    }
}

private val Ink = Color(0xFF1D1B20)

private val Night = Room(
    dark = true,
    ground = Color(0xFF121216), raised = Color(0xFF24242B), line = Color(0xFF363640),
    ink = Color(0xFFF6F4FA), quiet = Color(0xFFACA9B8), danger = Color(0xFFFF8A7A),
    home = Lamp(Color(0xFFFFC93C), Color(0xFFFFC93C), Ink),
    lamps = mapOf(
        Source.TEXTS to Lamp(Color(0xFF3DDC97), Color(0xFF3DDC97), Color(0xFF06281A)),
        Source.MESSENGER to Lamp(Color(0xFF6DADFF), Color(0xFF1A6DF0), Color.White),
        Source.DISCORD to Lamp(Color(0xFFA0A8FF), Color(0xFF5865F2), Color.White),
        Source.TEAMS to Lamp(Color(0xFFF08FE4), Color(0xFFB23FA8), Color.White),
    ),
)

private val Day = Room(
    dark = false,
    ground = Color.White, raised = Color(0xFFF1F0F5), line = Color(0xFFDEDCE6),
    ink = Ink, quiet = Color(0xFF625F6D), danger = Color(0xFFB3261E),
    home = Lamp(Color(0xFF7A5600), Color(0xFFFFC93C), Ink),
    lamps = mapOf(
        Source.TEXTS to Lamp(Color(0xFF00734A), Color(0xFF3DDC97), Color(0xFF06281A)),
        Source.MESSENGER to Lamp(Color(0xFF0B5CD6), Color(0xFF1A6DF0), Color.White),
        Source.DISCORD to Lamp(Color(0xFF4450DC), Color(0xFF5865F2), Color.White),
        Source.TEAMS to Lamp(Color(0xFF9A2F91), Color(0xFFB23FA8), Color.White),
    ),
)

val LocalRoom = staticCompositionLocalOf { Night }

// Fixed weights cut from the variable originals, so every phone draws them the same.
private val Display = FontFamily(
    Font(R.font.unbounded_500, FontWeight(500)),
    Font(R.font.unbounded_700, FontWeight(700)),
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
        displaySmall = displaySmall.copy(fontFamily = Display, fontWeight = FontWeight(700), fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = (-0.8).sp),
        headlineSmall = headlineSmall.copy(fontFamily = Display, fontWeight = FontWeight(500), fontSize = 18.sp, lineHeight = 25.sp, letterSpacing = (-0.3).sp),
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
    val lamp = room.home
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
