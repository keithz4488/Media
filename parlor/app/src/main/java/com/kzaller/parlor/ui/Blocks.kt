package com.kzaller.parlor.ui

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import com.kzaller.parlor.data.GameTheme
import kotlin.random.Random
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** How far each row of a stepped corner is set in, by number of steps. Each one is symmetrical. */
private val Steps = listOf(
    intArrayOf(), intArrayOf(1), intArrayOf(2, 1), intArrayOf(3, 1, 1), intArrayOf(4, 2, 1, 1), intArrayOf(5, 3, 2, 1, 1),
)

/** A rectangle with stair-stepped corners. The pixel is [cell], or a fraction of the width if [across] is set. */
class PixelShape(
    private val topStart: Int, private val topEnd: Int, private val bottomEnd: Int, private val bottomStart: Int,
    private val cell: Dp = 3.dp, private val across: Int = 0,
) : Shape {
    constructor(steps: Int, cell: Dp = 3.dp, across: Int = 0) : this(steps, steps, steps, steps, cell, across)

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val px = if (across > 0) size.width / across else with(density) { cell.toPx() }
        val w = size.width
        val h = size.height
        val path = Path()
        var first = true
        fun to(x: Float, y: Float) {
            if (first) path.moveTo(x, y) else path.lineTo(x, y)
            first = false
        }
        // Each corner as it would be at the top left, walked from its side edge up to its top edge.
        fun corner(steps: Int): List<Offset> {
            val rows = Steps[steps]
            return buildList {
                add(Offset(0f, rows.size * px))
                for (k in rows.indices.reversed()) {
                    add(Offset(rows[k] * px, (k + 1) * px))
                    add(Offset(rows[k] * px, k * px))
                }
            }
        }
        val rtl = layoutDirection == LayoutDirection.Rtl
        corner(if (rtl) topEnd else topStart).forEach { to(it.x, it.y) }
        corner(if (rtl) topStart else topEnd).reversed().forEach { to(w - it.x, it.y) }
        corner(if (rtl) bottomStart else bottomEnd).forEach { to(w - it.x, h - it.y) }
        corner(if (rtl) bottomEnd else bottomStart).reversed().forEach { to(it.x, h - it.y) }
        path.close()
        return Outline.Generic(path)
    }
}

/** The stepped, notched, rounded or sliced version of the same corner, whichever the theme calls for. */
@Composable
fun gameShape(topStart: Int, topEnd: Int, bottomEnd: Int, bottomStart: Int, cell: Dp = 3.dp, across: Int = 0): Shape {
    val corners = LocalLook.current.corners
    return remember(corners, topStart, topEnd, bottomEnd, bottomStart, cell, across) {
        fun size(steps: Int, by: Float) = if (across > 0) CornerSize((steps * 100f * by / across).coerceAtMost(50f).toInt()) else CornerSize(cell * steps * by)
        when (corners) {
            Corners.PIXEL -> PixelShape(topStart, topEnd, bottomEnd, bottomStart, cell, across)
            Corners.NOTCH -> PixelShape(topStart.coerceAtMost(1), topEnd.coerceAtMost(1), bottomEnd.coerceAtMost(1), bottomStart.coerceAtMost(1), cell, across)
            Corners.ROUND -> RoundedCornerShape(size(topStart, 1.7f), size(topEnd, 1.7f), size(bottomEnd, 1.7f), size(bottomStart, 1.7f))
            Corners.CUT -> CutCornerShape(size(topStart, 1f), size(topEnd, 1f), size(bottomEnd, 1f), size(bottomStart, 1f))
        }
    }
}

@Composable
fun gameShape(steps: Int, cell: Dp = 3.dp, across: Int = 0): Shape = gameShape(steps, steps, steps, steps, cell, across)

/** Light catching the top and left edges, as on an arcade block. Goes after the background. */
@Composable
fun Modifier.bevel(width: Dp = 3.dp): Modifier = if (LocalLook.current.corners != Corners.PIXEL) this else drawWithContent {
    val w = width.toPx()
    drawRect(Color.White.copy(alpha = 0.34f), Offset.Zero, Size(size.width, w))
    drawRect(Color.White.copy(alpha = 0.34f), Offset(0f, w), Size(w, size.height - w))
    drawRect(Color.Black.copy(alpha = 0.18f), Offset(w, size.height - w), Size(size.width - w, w))
    drawContent()
}

private val Bubble = listOf("IIIIOO", "STTTOO", "SSTZQQ", "USZZQQ", "UUZ...", "U.....")
/** In the order they land. */
private val Pieces = listOf('U' to 1, 'Z' to 4, 'S' to 2, 'Q' to 5, 'T' to 3, 'O' to 1, 'I' to 0)

internal fun DrawScope.block(x: Float, y: Float, cell: Float, color: Color) {
    val s = cell * 0.94f
    val edge = cell * 0.15f
    drawRect(color, Offset(x, y), Size(s, s))
    drawRect(Color.White.copy(alpha = 0.4f), Offset(x, y), Size(s, edge))
    drawRect(Color.White.copy(alpha = 0.4f), Offset(x, y + edge), Size(edge, s - edge))
}

/** The logo: a speech bubble that stacks itself up, one piece at a time. */
@Composable
fun BlockBubble(size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalLook.current.pieces
    val fall = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fall.animateTo(Pieces.size.toFloat(), tween(Pieces.size * 260, easing = LinearEasing)) }
    Canvas(modifier.size(size)) {
        val rim = this.size.width * 0.025f
        val cell = (this.size.width - rim * 2) / 6
        clipRect {
            Pieces.forEachIndexed { i, (name, color) ->
                val done = (fall.value - i).coerceIn(0f, 1f)
                if (done == 0f) return@forEachIndexed
                // Whole cells at a time, the way they always fell.
                val above = Math.round((1f - done) * 7) * cell
                // A dark rim first, so a yellow piece still shows on the yellow band.
                for (rimPass in listOf(true, false)) Bubble.forEachIndexed { r, row ->
                    row.forEachIndexed { c, ch ->
                        val x = rim + c * cell
                        val y = rim + r * cell - above
                        if (ch == name) {
                            if (rimPass) drawRect(Color(0xFF121216), Offset(x - rim, y - rim), Size(cell + rim * 2, cell + rim * 2))
                            else block(x, y, cell, colors[color])
                        }
                    }
                }
            }
        }
    }
}

/** Everything read: a full row that flashes and clears, in the manner of whichever game this is. */
@Composable
fun LineClear(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val room = LocalRoom.current
    val look = LocalLook.current
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        time.animateTo(1f, tween(1900, easing = LinearEasing))
        onDone()
    }
    val sprite = look.sprite?.let { painterResource(it) }
    Box(modifier.fillMaxWidth().height(46.dp).background(room.ground), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val cell = size.width / 10
            val top = (size.height - cell) / 2
            if (look.theme == GameTheme.MAZE) {
                // Eaten left to right.
                val mouth = (time.value / 0.55f) * size.width
                for (i in 0 until 10) if ((i + 0.5f) * cell > mouth) drawCircle(room.ink, cell * 0.12f, Offset((i + 0.5f) * cell, size.height / 2))
                if (time.value < 0.55f) muncher(Offset(mouth, size.height / 2), cell * 0.44f, (time.value * 24).toInt() % 2 == 0, room.home.bubble)
                return@Canvas
            }
            val cleared = ((time.value - 0.3f) / 0.25f * 5).toInt()
            val flash = time.value < 0.3f && (time.value * 20).toInt() % 2 == 1
            for (i in 0 until 10) {
                val fromMiddle = if (i < 5) 4 - i else i - 5
                if (fromMiddle < cleared) continue
                val color = if (flash) room.ink else look.pieces[i % 5]
                if (sprite == null) block(i * cell, top, cell, color)
                else translate(i * cell + cell * 0.12f, top + cell * 0.12f) { with(sprite) { draw(Size(cell * 0.76f, cell * 0.76f), colorFilter = ColorFilter.tint(color)) } }
            }
        }
        if (time.value > 0.5f) Text(look.cleared, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
    }
}

internal fun DrawScope.muncher(at: Offset, r: Float, open: Boolean, color: Color) =
    drawArc(color, if (open) 38f else 8f, if (open) 284f else 344f, true, Offset(at.x - r, at.y - r), Size(r * 2, r * 2))

/** What is going on behind the title. Kept faint where words sit on top of it. */
@Composable
fun BandArt(band: Band, modifier: Modifier, sunAt: Float = 0.59f) {
    val look = LocalLook.current
    val room = LocalRoom.current
    val sprite = look.sprite?.let { painterResource(it) }
    Canvas(modifier.clipToBounds()) {
        when (look.theme) {
            GameTheme.VAPOR -> sunset(band, sunAt)
            GameTheme.BLOCKS -> Unit
            GameTheme.MAZE -> maze(room)
            GameTheme.RAID -> raid(band, sprite!!)
            GameTheme.HANDHELD -> {
                val step = 4.dp.toPx()
                val line = band.ink.copy(alpha = 0.07f)
                var x = 0f
                while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                var y = 0f
                while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1f); y += step }
            }
            GameTheme.QUEST -> {
                drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.25f))))
                val rnd = Random(7)
                repeat((size.width / 14.dp.toPx()).toInt()) {
                    val s = (if (it % 4 == 0) 3 else 2).dp.toPx()
                    drawRect(Color.White.copy(alpha = 0.35f), Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height), Size(s, s))
                }
            }
            else -> scene(look.theme, band, sunAt, sprite)
        }
    }
}

/**
 * A striped sun going down over a grid that runs to the horizon. The grid is Magic UI's Retro Grid
 * (MIT): square tiles on a floor tipped back 65 degrees and seen from 200 away.
 */
private fun DrawScope.sunset(band: Band, sunAt: Float) {
    val pink = Color(0xFFFF2FA8)
    val horizon = size.height * 0.52f
    drawRect(Brush.verticalGradient(0f to band.fill, 1f to lerp(band.fill, pink, 0.55f), endY = horizon), size = Size(size.width, horizon))
    val r = minOf(horizon * 0.72f, 64.dp.toPx())
    val center = Offset(size.width * sunAt, horizon - r * 0.30f)
    drawCircle(Brush.radialGradient(listOf(pink.copy(alpha = 0.55f), Color.Transparent), center, r * 1.9f), r * 1.9f, center)
    clipRect(bottom = horizon) {
        val disc = Path().apply { addOval(Rect(center, r)) }
        clipPath(disc) {
            val sun = Brush.verticalGradient(listOf(Color(0xFFFFB347), Color(0xFFFF4F9A)), center.y - r, center.y + r)
            // Cut into bands that thin out towards the bottom.
            var y = center.y - r
            var i = 0
            while (y < horizon) {
                val t = ((y - (center.y - r)) / (2 * r)).coerceIn(0f, 1f)
                val solid = r * (if (i == 0) 0.62f else 0.20f * (1f - t * 0.45f))
                drawRect(sun, Offset(center.x - r, y), Size(2 * r, solid), alpha = 0.66f)
                y += solid + r * 0.07f * (0.5f + t)
                i++
            }
        }
    }
    drawRect(Brush.verticalGradient(listOf(lerp(band.fill, pink, 0.35f), band.fill), horizon, size.height), Offset(0f, horizon), Size(size.width, size.height - horizon))
    val line = lerp(Color(0xFF2DE2E6), band.chip, 0.25f).copy(alpha = 0.36f)
    val w = 1.dp.toPx()
    val tile = 60.dp.toPx()
    val eye = 200.dp.toPx()
    val sin = 0.906f
    val cos = 0.423f
    val floor = size.height - horizon
    // How far down the screen a line [d] along the tipped floor lands, scaled so the nearest reaches the edge.
    fun depth(d: Float) = eye / (eye + d * sin)
    for (k in 0..26) {
        val y = horizon + floor * (depth(k * tile * cos) - depth(27 * tile * cos)) / (1f - depth(27 * tile * cos))
        drawLine(line, Offset(0f, y), Offset(size.width, y), w)
    }
    val middle = size.width / 2
    val far = depth(27 * tile * cos)
    val half = (size.width / tile / far).toInt() + 2
    for (k in -half..half) drawLine(line, Offset(middle + k * tile * far, horizon), Offset(middle + k * tile * 1.9f, size.height), w)
    drawLine(pink.copy(alpha = 0.9f), Offset(0f, horizon), Offset(size.width, horizon), w * 1.5f)
}

private fun DrawScope.maze(room: Room) {
    val inset = 7.dp.toPx()
    val wall = Color(0xFF3A46FF)
    for (k in 0..1) {
        val g = inset + k * 4.dp.toPx()
        drawRoundRect(wall.copy(alpha = 0.85f), Offset(g, g - 40.dp.toPx()), Size(size.width - 2 * g, size.height - 2 * g + 40.dp.toPx()), CornerRadius(16.dp.toPx() - k * 4.dp.toPx()), style = Stroke(1.5.dp.toPx()))
    }
    // The dots share the bottom of the band with its walls, clear of any words.
    val y = size.height - inset - 2.dp.toPx()
    drawRect(Color(0xFF05051F), Offset(size.width * 0.3f, y - 7.dp.toPx()), Size(size.width * 0.4f, 14.dp.toPx()))
    for (i in 1..7) drawCircle(Color(0xFFFFD9B8), 1.8.dp.toPx(), Offset(size.width * (0.36f + i * 0.045f), y))
    muncher(Offset(size.width * 0.345f, y), 6.dp.toPx(), true, room.home.bubble)
}

private fun DrawScope.raid(band: Band, alien: Painter) {
    val rnd = Random(3)
    repeat(70) {
        val s = (if (it % 9 == 0) 2f else 1.2f).dp.toPx()
        drawRect(band.ink.copy(alpha = 0.15f + rnd.nextFloat() * 0.4f), Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height), Size(s, s))
    }
    val cell = 30.dp.toPx()
    val n = ((size.width * 0.28f) / cell).toInt()
    for (i in 0 until n) translate(size.width * 0.48f + i * cell, size.height * 0.30f) {
        with(alien) { draw(Size(20.dp.toPx(), 20.dp.toPx()), alpha = 0.22f, colorFilter = ColorFilter.tint(band.ink)) }
    }
    // The gaps between the lines of an old screen.
    var y = 0f
    while (y < size.height) { drawRect(Color.Black.copy(alpha = 0.28f), Offset(0f, y), Size(size.width, 1.dp.toPx())); y += 3.dp.toPx() }
}
