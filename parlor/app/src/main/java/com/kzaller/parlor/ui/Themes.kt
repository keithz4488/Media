package com.kzaller.parlor.ui

import androidx.annotation.DrawableRes
import androidx.annotation.FontRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.kzaller.parlor.R
import com.kzaller.parlor.data.GameTheme
import com.kzaller.parlor.data.Source

enum class Corners { PIXEL, NOTCH, ROUND, CUT }

/** What makes each game look like itself. Message text stays in the same plain font in all of them. */
@Immutable
data class Look(
    val theme: GameTheme,
    val night: Room,
    /** Null for games that only ever had a black screen. */
    val day: Room?,
    @FontRes val font: Int,
    /** Title fonts differ a lot in width; this evens them out. */
    val scale: Float,
    val corners: Corners,
    /** The glow behind big titles, if any. */
    val glow: Color? = null,
    /** I, O, S, T, Z and square pieces of the logo. */
    val pieces: List<Color>,
    @DrawableRes val sprite: Int? = null,
    val cleared: String,
)

private fun lamp(light: Long, bubble: Long, on: Long) = Lamp(Color(light), Color(bubble), Color(on))
private fun lamps(texts: Lamp, messenger: Lamp, discord: Lamp, teams: Lamp) =
    mapOf(Source.TEXTS to texts, Source.MESSENGER to messenger, Source.DISCORD to discord, Source.TEAMS to teams)
private fun same(bubble: Long, on: Long) = lamp(bubble, bubble, on)
private fun colors(vararg c: Long) = c.map { Color(it) }

private val DarkRoom = Room(
    dark = true, ground = Color(0xFF121216), raised = Color(0xFF24242B), line = Color(0xFF363640),
    ink = Color(0xFFF6F4FA), quiet = Color(0xFFACA9B8), danger = Color(0xFFFF8A7A),
    home = same(0xFFFFC93C, 0xFF1D1B20),
    lamps = lamps(same(0xFF3DDC97, 0xFF06281A), lamp(0xFF6DADFF, 0xFF1A6DF0, 0xFFFFFFFF), lamp(0xFFA0A8FF, 0xFF5865F2, 0xFFFFFFFF), lamp(0xFFF08FE4, 0xFFB23FA8, 0xFFFFFFFF)),
    // Yellow turned down is brown, so the night-time home band stays neutral.
    bandFor = { l, home -> Band(if (home) raised else lerp(ground, l.bubble, 0.34f), ink, l.bubble, l.onBubble) },
)

private val Blocks = Look(
    GameTheme.BLOCKS, DarkRoom,
    Room(
        dark = false, ground = Color.White, raised = Color(0xFFF1F0F5), line = Color(0xFFDEDCE6),
        ink = Color(0xFF1D1B20), quiet = Color(0xFF625F6D), danger = Color(0xFFB3261E),
        home = lamp(0xFF7A5600, 0xFFFFC93C, 0xFF1D1B20),
        lamps = lamps(lamp(0xFF00734A, 0xFF3DDC97, 0xFF06281A), lamp(0xFF0B5CD6, 0xFF1A6DF0, 0xFFFFFFFF), lamp(0xFF4450DC, 0xFF5865F2, 0xFFFFFFFF), lamp(0xFF9A2F91, 0xFFB23FA8, 0xFFFFFFFF)),
        bandFor = { l, _ -> Band(l.bubble, l.onBubble, l.onBubble, l.bubble) },
    ),
    R.font.pixelify_sans_700, 1f, Corners.PIXEL,
    pieces = colors(0xFF1A6DF0, 0xFFFFC93C, 0xFF3DDC97, 0xFFB23FA8, 0xFF5865F2, 0xFFFF6B5E),
    cleared = "Line clear! All caught up",
)

// The sky over the grid is the same night sky whether or not the page below is light.
private val dusk: Room.(Lamp, Boolean) -> Band = { l, _ -> Band(lerp(Color(0xFF1E0B47), l.bubble, 0.30f), Color.White, l.bubble, l.onBubble) }

private val Vapor = Look(
    GameTheme.VAPOR,
    Room(
        dark = true, ground = Color(0xFF150A2B), raised = Color(0xFF2B1854), line = Color(0xFF472C80),
        ink = Color(0xFFFCF2FF), quiet = Color(0xFFBDA8DF), danger = Color(0xFFFF8FA3),
        home = lamp(0xFFFF7AC8, 0xFFFF4FB4, 0xFF1C0633),
        lamps = lamps(same(0xFF2DE2E6, 0xFF06263A), lamp(0xFF7FB4FF, 0xFF2F6BFF, 0xFFFFFFFF), lamp(0xFFBBA2FF, 0xFF7B4DFF, 0xFFFFFFFF), lamp(0xFFFFB27A, 0xFFFF9A56, 0xFF2E1004)),
        bandFor = dusk,
    ),
    Room(
        dark = false, ground = Color(0xFFFDF7FF), raised = Color(0xFFF0E2FC), line = Color(0xFFDCC6F3),
        ink = Color(0xFF25104B), quiet = Color(0xFF6A4D92), danger = Color(0xFFB3204B),
        home = lamp(0xFFB0146F, 0xFFFF4FB4, 0xFF1C0633),
        lamps = lamps(lamp(0xFF00707A, 0xFF2DE2E6, 0xFF06263A), lamp(0xFF1F55DE, 0xFF2F6BFF, 0xFFFFFFFF), lamp(0xFF6433E6, 0xFF7B4DFF, 0xFFFFFFFF), lamp(0xFF9C4A10, 0xFFFF9A56, 0xFF2E1004)),
        bandFor = dusk,
    ),
    R.font.audiowide, 0.94f, Corners.ROUND, glow = Color(0xFFFF2FA8),
    pieces = colors(0xFF2DE2E6, 0xFFFF4FB4, 0xFF7B4DFF, 0xFFFFB347, 0xFF2F6BFF, 0xFFFF7E67),
    sprite = R.drawable.sprite_sun, cleared = "Stage clear! All caught up",
)

private val Maze = Look(
    GameTheme.MAZE,
    Room(
        dark = true, ground = Color.Black, raised = Color(0xFF12123F), line = Color(0xFF2B2BD0),
        ink = Color.White, quiet = Color(0xFFB4B4DC), danger = Color(0xFFFF8585),
        home = same(0xFFFFE433, 0xFF221C00),
        lamps = lamps(same(0xFF3FF0F0, 0xFF002B2B), lamp(0xFF86A8FF, 0xFF2F5BFF, 0xFFFFFFFF), same(0xFFFFB3DC, 0xFF3A0722), same(0xFFFFB24D, 0xFF2E1800)),
        bandFor = { l, _ -> Band(Color(0xFF05051F), Color.White, l.bubble, l.onBubble) },
    ), null,
    R.font.press_start_2p, 0.66f, Corners.ROUND,
    pieces = colors(0xFF2F5BFF, 0xFFFFE433, 0xFF3FF0F0, 0xFFFFB3DC, 0xFFFF4D4D, 0xFFFFB24D),
    cleared = "Maze clear! All read",
)

private val Raid = Look(
    GameTheme.RAID,
    Room(
        dark = true, ground = Color(0xFF040A06), raised = Color(0xFF10251A), line = Color(0xFF1E4A30),
        ink = Color(0xFFD9FFE3), quiet = Color(0xFF8FC7A2), danger = Color(0xFFFF8A7A),
        home = same(0xFF45FF8F, 0xFF02200E),
        lamps = lamps(same(0xFF45FF8F, 0xFF02200E), same(0xFF5FD8FF, 0xFF03222E), same(0xFFC4A3FF, 0xFF1C0A3D), same(0xFFFF9A7A, 0xFF320D02)),
        bandFor = { l, _ -> Band(lerp(Color(0xFF020503), l.bubble, 0.10f), l.light, l.bubble, l.onBubble) },
    ), null,
    R.font.vt323, 1.22f, Corners.CUT, glow = Color(0xFF1FD36A),
    pieces = colors(0xFF5FD8FF, 0xFF45FF8F, 0xFFC4A3FF, 0xFFFF9A7A, 0xFFB8FFCF, 0xFFFFE66B),
    sprite = R.drawable.sprite_alien, cleared = "Wave cleared! All caught up",
)

private val Handheld = Look(
    GameTheme.HANDHELD,
    Room(
        dark = true, ground = Color(0xFF0A260A), raised = Color(0xFF1B431B), line = Color(0xFF306230),
        ink = Color(0xFFCDE26A), quiet = Color(0xFF9BBC0F), danger = Color(0xFFE8F5A8),
        home = same(0xFF9BBC0F, 0xFF0A260A),
        lamps = Source.entries.associateWith { same(0xFF9BBC0F, 0xFF0A260A) },
        bandFor = { l, _ -> Band(Color(0xFF1B431B), ink, l.bubble, l.onBubble) },
    ),
    Room(
        dark = false, ground = Color(0xFFB4CC3C), raised = Color(0xFF9BBC0F), line = Color(0xFF7C9A10),
        ink = Color(0xFF0F380F), quiet = Color(0xFF1F4A1F), danger = Color(0xFF0F380F),
        home = lamp(0xFF0F380F, 0xFF306230, 0xFFE0F0A0),
        lamps = Source.entries.associateWith { lamp(0xFF0F380F, 0xFF306230, 0xFFE0F0A0) },
        bandFor = { _, _ -> Band(Color(0xFF8BAC0F), ink, Color(0xFF0F380F), Color(0xFFC8DE5C)) },
    ),
    R.font.silkscreen, 0.86f, Corners.NOTCH,
    pieces = colors(0xFF306230, 0xFF9BBC0F, 0xFF5E8A2A, 0xFF8BAC0F, 0xFF417541, 0xFFC8DE5C),
    sprite = R.drawable.sprite_gamepad, cleared = "You win! All caught up",
)

private val window: Room.(Lamp, Boolean) -> Band = { l, home -> Band(if (home) Color(0xFF2536A0) else lerp(Color(0xFF1A2678), l.bubble, 0.22f), Color.White, l.bubble, l.onBubble) }

private val Quest = Look(
    GameTheme.QUEST,
    Room(
        dark = true, ground = Color(0xFF0E1440), raised = Color(0xFF212C7A), line = Color(0xFF4655B8),
        ink = Color.White, quiet = Color(0xFFB6C0F2), danger = Color(0xFFFF9C8F),
        home = same(0xFFFFD34D, 0xFF2B1C00),
        lamps = lamps(same(0xFF6BE58A, 0xFF05290F), lamp(0xFF8CC4FF, 0xFF2A70DA, 0xFFFFFFFF), lamp(0xFFC9B2FF, 0xFF7A55E0, 0xFFFFFFFF), lamp(0xFFFF9FB4, 0xFFC23A5E, 0xFFFFFFFF)),
        bandFor = window,
    ),
    Room(
        dark = false, ground = Color(0xFFFFF8E3), raised = Color(0xFFF3E4BC), line = Color(0xFFDCC48C),
        ink = Color(0xFF38230F), quiet = Color(0xFF6E5433), danger = Color(0xFFA32A1C),
        home = lamp(0xFF7D5200, 0xFFFFD34D, 0xFF2B1C00),
        lamps = lamps(lamp(0xFF1C6E34, 0xFF6BE58A, 0xFF05290F), lamp(0xFF1D5CBC, 0xFF2A70DA, 0xFFFFFFFF), lamp(0xFF5D38C4, 0xFF7A55E0, 0xFFFFFFFF), lamp(0xFFA02648, 0xFFC23A5E, 0xFFFFFFFF)),
        bandFor = window,
    ),
    R.font.jersey_10, 1.25f, Corners.PIXEL,
    pieces = colors(0xFF2A70DA, 0xFFFFD34D, 0xFF6BE58A, 0xFF7A55E0, 0xFFC23A5E, 0xFFFF9C5A),
    sprite = R.drawable.sprite_sword, cleared = "Quest complete! All read",
)

private val looks = (listOf(Vapor, Blocks, Maze, Raid, Handheld, Quest) + moreLooks).associateBy { it.theme }
val GameTheme.look: Look get() = looks.getValue(this)
