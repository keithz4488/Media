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
import com.kzaller.parlor.data.GameTheme
import com.kzaller.parlor.data.Source
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Shadow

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
    private val bandFor: Room.(Lamp, home: Boolean) -> Band,
) {
    fun lamp(source: Source?): Lamp = if (source == null) home else lamps.getValue(source)
    fun band(source: Source?): Band = bandFor(lamp(source), source == null)
}

val LocalLook = staticCompositionLocalOf { GameTheme.VAPOR.look }
val LocalRoom = staticCompositionLocalOf { GameTheme.VAPOR.look.night }

// Fixed weights cut from the variable originals, so every phone draws them the same.
private val Body = FontFamily(
    Font(R.font.instrument_sans_400, FontWeight(400)),
    Font(R.font.instrument_sans_500, FontWeight(500)),
    Font(R.font.instrument_sans_600, FontWeight(600)),
)

private fun typeFor(look: Look) = Typography().run {
    val display = FontFamily(Font(look.font))
    fun big(size: Int, line: Int) = TextStyle(fontFamily = display, fontSize = (size * look.scale).sp, lineHeight = (line * look.scale).sp)
    fun TextStyle.body(size: Int, line: Int, weight: Int = 400) =
        copy(fontFamily = Body, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = 0.sp)
    Typography(
        displaySmall = big(36, 40).copy(shadow = look.glow?.let { Shadow(it, blurRadius = 22f) }),
        headlineSmall = big(22, 27),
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
fun ParlorTheme(dark: Boolean = isSystemInDarkTheme(), theme: GameTheme = GameTheme.VAPOR, content: @Composable () -> Unit) {
    val look = theme.look
    val room = if (dark) look.night else look.day ?: look.night
    val lamp = room.home
    val type = remember(look) { typeFor(look) }
    val scheme = (if (room.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = lamp.light, onPrimary = if (room.dark) lamp.onBubble else Color.White,
        background = room.ground, onBackground = room.ink,
        surface = room.ground, onSurface = room.ink, onSurfaceVariant = room.quiet,
        surfaceContainerLow = room.raised, surfaceContainer = room.raised, surfaceContainerHigh = room.raised,
        surfaceContainerHighest = room.line, outline = room.quiet, outlineVariant = room.line,
        error = room.danger,
    )
    MaterialTheme(colorScheme = scheme, typography = type) {
        CompositionLocalProvider(LocalRoom provides room, LocalLook provides look, LocalContentColor provides room.ink, content = content)
    }
}
