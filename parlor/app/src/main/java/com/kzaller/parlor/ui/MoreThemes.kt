package com.kzaller.parlor.ui

import androidx.annotation.DrawableRes
import androidx.annotation.FontRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.kzaller.parlor.R
import com.kzaller.parlor.data.GameTheme
import com.kzaller.parlor.data.Source

internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

private const val READABLE = 4.6f

/** [this], moved towards white or black only as far as it takes to read on all of [on]. */
private fun Color.readable(towards: Color, on: List<Color>): Color {
    var t = 0f
    while (t < 1f) {
        val c = lerp(this, towards, t)
        if (on.all { contrast(c, it) >= READABLE }) return c
        t += 0.04f
    }
    return towards
}

private class Paper(ground: Long, raised: Long, ink: Long) {
    val ground = Color(ground)
    val raised = Color(raised)
    val ink = Color(ink)
}

private fun Paper.room(sky: Color, home: Color, sources: List<Color>): Room {
    val dark = ground.luminance() < 0.2f
    val end = if (dark) Color.White else Color.Black
    fun lamp(c: Color) = Lamp(c.readable(end, listOf(ground, raised)), c, if (contrast(Color.White, c) >= READABLE) Color.White else lerp(c, Color.Black, 0.85f).readable(Color.Black, listOf(c)))
    return Room(
        dark = dark, ground = ground, raised = raised, line = lerp(raised, ink, 0.16f), ink = ink,
        quiet = lerp(ink, ground, 0.38f).readable(end, listOf(ground, raised)),
        danger = Color(0xFFE5484D).readable(end, listOf(ground, raised)),
        home = lamp(home), lamps = Source.entries.zip(sources.map(::lamp)).toMap(),
        bandFor = { l, isHome ->
            val light = contrast(Color.White, sky) < READABLE
            val tinted = if (isHome) sky else lerp(sky, l.bubble, 0.22f)
            val fill = if (light) tinted.readable(Color.White, listOf(Color(0xFF15171A))) else tinted.readable(Color.Black, listOf(Color.White))
            Band(fill, if (light) Color(0xFF15171A) else Color.White, l.bubble, l.onBubble)
        },
    )
}

/** [sources] are texts, Messenger, Discord, Teams. Everything else about legibility is worked out from the colours. */
private fun game(
    theme: GameTheme, @FontRes font: Int, scale: Float, corners: Corners, sky: Long, home: Long, sources: List<Long>,
    night: Paper, day: Paper?, @DrawableRes sprite: Int, cleared: String, glow: Long? = null, nightSky: Long? = null,
): Look {
    val s = sources.map { Color(it) }
    val dusk = nightSky?.let { Color(it) } ?: if (day == null) Color(sky) else lerp(Color(sky), Color.Black, 0.38f)
    return Look(
        theme, night.room(dusk, Color(home), s), day?.room(Color(sky), Color(home), s), font, scale, corners, glow?.let { Color(it) },
        pieces = s + listOf(Color(home), lerp(Color(home), s[0], 0.5f)), sprite = sprite, cleared = cleared,
    )
}

internal val moreLooks: List<Look> = listOf(
    game(
        GameTheme.PADDLE, R.font.press_start_2p, 0.66f, Corners.NOTCH, 0xFF000000, 0xFFF2F2F2, listOf(0xFFE8E8E8, 0xFFBFD4FF, 0xFFD5C8FF, 0xFFFFD9B8),
        Paper(0xFF000000, 0xFF1F1F1F, 0xFFFFFFFF), null, R.drawable.sprite_paddle, "Match point! All read",
    ),
    game(
        GameTheme.LADDER, R.font.bungee, 0.80f, Corners.PIXEL, 0xFF14062E, 0xFFFF4D6D, listOf(0xFF2EE6E6, 0xFF3E7BFF, 0xFF9A6BFF, 0xFFFFA23E),
        Paper(0xFF0B0418, 0xFF26123F, 0xFFFFF3F6), Paper(0xFFFFF6F4, 0xFFFBE0DF, 0xFF2C0B1E), R.drawable.sprite_ladder, "Top floor! All caught up", nightSky = 0xFF14062E,
    ),
    game(
        GameTheme.LIGHTS, R.font.zen_dots, 0.78f, Corners.CUT, 0xFF020A14, 0xFF27E0FF, listOf(0xFF27E0FF, 0xFF4D8DFF, 0xFFA68BFF, 0xFFFF8A1F),
        Paper(0xFF01060D, 0xFF0B2233, 0xFFE2FAFF), null, R.drawable.sprite_bike, "Grid clear! All read", glow = 0xFF16B9E0,
    ),
    game(
        GameTheme.PLUMBER, R.font.press_start_2p, 0.66f, Corners.PIXEL, 0xFF2C6BD8, 0xFFFFD23F, listOf(0xFF3CC463, 0xFF1F5FD0, 0xFF6B4FD8, 0xFFE0422F),
        Paper(0xFF0D1733, 0xFF1E2F5E, 0xFFFFFFFF), Paper(0xFFFFFAF0, 0xFFF6E6CC, 0xFF33190A), R.drawable.sprite_mushroom, "Course clear! All read",
    ),
    game(
        GameTheme.RINGS, R.font.racing_sans_one, 1.12f, Corners.ROUND, 0xFF1656C8, 0xFFFFCB1F, listOf(0xFF35C25A, 0xFF2268F0, 0xFF6E5BF2, 0xFFE8432F),
        Paper(0xFF071637, 0xFF14306B, 0xFFFFFFFF), Paper(0xFFF4FAFF, 0xFFDCEBFB, 0xFF0C2147), R.drawable.sprite_ring, "Act clear! All caught up",
    ),
    game(
        GameTheme.FIGHTER, R.font.bangers, 1.14f, Corners.CUT, 0xFFB3261A, 0xFFFFC21A, listOf(0xFF2FB56B, 0xFF1F63D6, 0xFF6A48D0, 0xFFF26A1B),
        Paper(0xFF1A0B08, 0xFF3B1A13, 0xFFFFF4E8), Paper(0xFFFFF7EA, 0xFFFCE3C2, 0xFF35100A), R.drawable.sprite_karate, "Perfect! All read",
    ),
    game(
        GameTheme.DEMON, R.font.metal_mania, 1.14f, Corners.NOTCH, 0xFF2B0705, 0xFFFF5A1F, listOf(0xFF8FBF3F, 0xFF5B8DD9, 0xFFA07BE0, 0xFFE0A13A),
        Paper(0xFF100504, 0xFF321511, 0xFFFFE9DC), null, R.drawable.sprite_flame, "Area secured! All read", glow = 0xFFE03A10,
    ),
    game(
        GameTheme.MONSTERS, R.font.lilita_one, 1.10f, Corners.ROUND, 0xFFC42B3A, 0xFFFFD84A, listOf(0xFF3FB56A, 0xFF2D6CDF, 0xFF7A5AE0, 0xFFF0863A),
        Paper(0xFF16171F, 0xFF2B2D3B, 0xFFFFFFFF), Paper(0xFFFCFCFF, 0xFFE9EBF4, 0xFF22242F), R.drawable.sprite_ball, "Caught 'em! All read",
    ),
    game(
        GameTheme.STEALTH, R.font.quantico_700, 1.02f, Corners.CUT, 0xFF26382E, 0xFF8BE0A4, listOf(0xFF8BE0A4, 0xFF6FB3D9, 0xFFA9A2E0, 0xFFE0B36A),
        Paper(0xFF0C1310, 0xFF1F2D26, 0xFFE0F2E6), Paper(0xFFF0F3EC, 0xFFDBE2D6, 0xFF17231C), R.drawable.sprite_radar, "Undetected. All read",
    ),
    game(
        GameTheme.HALO, R.font.michroma, 0.78f, Corners.CUT, 0xFF1D5A70, 0xFFB6E34B, listOf(0xFF7FC24A, 0xFF2F7FC4, 0xFF7C6BD6, 0xFFD9913A),
        Paper(0xFF08151B, 0xFF17323E, 0xFFE8F7FA), Paper(0xFFF2F8F8, 0xFFD9E8EA, 0xFF102A33), R.drawable.sprite_planet, "Objective complete",
    ),
    game(
        GameTheme.PORTAL, R.font.chakra_petch_700, 1.06f, Corners.ROUND, 0xFFDDE2E6, 0xFF1583D8, listOf(0xFF2FA876, 0xFF1583D8, 0xFF6A5BE0, 0xFFF58A1E),
        Paper(0xFF14171A, 0xFF2A2F34, 0xFFF3F6F8), Paper(0xFFFFFFFF, 0xFFEBEEF1, 0xFF1C2126), R.drawable.sprite_cube, "Test complete. All read", nightSky = 0xFF23282D,
    ),
    game(
        GameTheme.MINER, R.font.silkscreen, 0.86f, Corners.NOTCH, 0xFF3467B4, 0xFF6CC04A, listOf(0xFF6CC04A, 0xFF35A7D9, 0xFF8A62D0, 0xFFD88A3A),
        Paper(0xFF15120F, 0xFF332B24, 0xFFFBF5EC), Paper(0xFFF7F1E6, 0xFFE6DAC5, 0xFF2D2117), R.drawable.sprite_pick, "All mined out! All read",
    ),
    game(
        GameTheme.FARM, R.font.sniglet, 1.10f, Corners.ROUND, 0xFF9A4A3C, 0xFFFFC95C, listOf(0xFF7DB84A, 0xFF4A8BC9, 0xFF9673CC, 0xFFE57F4F),
        Paper(0xFF1C140F, 0xFF3A2A20, 0xFFFFF3DF), Paper(0xFFFFF8E8, 0xFFF5E5C3, 0xFF43270F), R.drawable.sprite_carrot, "Chores done! All read", nightSky = 0xFF4A2850,
    ),
    game(
        GameTheme.ROYALE, R.font.luckiest_guy, 0.96f, Corners.CUT, 0xFF3A4FD0, 0xFFFFE03D, listOf(0xFF3BD16F, 0xFF2B7BF5, 0xFF8C4DF0, 0xFFFF7A3D),
        Paper(0xFF10123A, 0xFF262A6B, 0xFFFFFFFF), Paper(0xFFF6F6FF, 0xFFE0E2FB, 0xFF171A4A), R.drawable.sprite_chute, "Victory! All caught up",
    ),
    game(
        GameTheme.NEON, R.font.chakra_petch_700, 1.06f, Corners.CUT, 0xFF14101C, 0xFFFCEE21, listOf(0xFF1FE5D0, 0xFF3D8BFF, 0xFFB46BFF, 0xFFFF3D71),
        Paper(0xFF0A080F, 0xFF241C33, 0xFFFBF7E0), null, R.drawable.sprite_tower, "Gig done. All read", glow = 0xFFFF2A6D,
    ),
    game(
        GameTheme.EMBER, R.font.marcellus_sc, 1.10f, Corners.ROUND, 0xFF231A0C, 0xFFE8BF5A, listOf(0xFF9DB66A, 0xFF7C9DC4, 0xFFAB94CF, 0xFFD98A55),
        Paper(0xFF0F0C07, 0xFF2B2214, 0xFFF7EBCF), null, R.drawable.sprite_crown, "Foe vanquished. All read", glow = 0xFFB07A1C,
    ),
)
