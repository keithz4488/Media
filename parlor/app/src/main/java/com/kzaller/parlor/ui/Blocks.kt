package com.kzaller.parlor.ui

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

/** Light catching the top and left edges, as on an arcade block. Goes after the background. */
fun Modifier.bevel(width: Dp = 3.dp): Modifier = drawWithContent {
    val w = width.toPx()
    drawRect(Color.White.copy(alpha = 0.34f), Offset.Zero, Size(size.width, w))
    drawRect(Color.White.copy(alpha = 0.34f), Offset(0f, w), Size(w, size.height - w))
    drawRect(Color.Black.copy(alpha = 0.18f), Offset(w, size.height - w), Size(size.width - w, w))
    drawContent()
}

private val Yellow = Color(0xFFFFC93C)
private val Blue = Color(0xFF1A6DF0)
private val Green = Color(0xFF3DDC97)
private val Plum = Color(0xFFB23FA8)
private val Violet = Color(0xFF5865F2)
private val Coral = Color(0xFFFF6B5E)

private val Bubble = listOf("IIIIOO", "STTTOO", "SSTZQQ", "USZZQQ", "UUZ...", "U.....")
/** In the order they land. */
private val Pieces = listOf('U' to Yellow, 'Z' to Violet, 'S' to Green, 'Q' to Coral, 'T' to Plum, 'O' to Yellow, 'I' to Blue)

private fun DrawScope.block(x: Float, y: Float, cell: Float, color: Color) {
    val s = cell * 0.94f
    val edge = cell * 0.15f
    drawRect(color, Offset(x, y), Size(s, s))
    drawRect(Color.White.copy(alpha = 0.4f), Offset(x, y), Size(s, edge))
    drawRect(Color.White.copy(alpha = 0.4f), Offset(x, y + edge), Size(edge, s - edge))
}

/** The logo: a speech bubble that stacks itself up, one piece at a time. */
@Composable
fun BlockBubble(size: Dp, modifier: Modifier = Modifier) {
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
                            else block(x, y, cell, color)
                        }
                    }
                }
            }
        }
    }
}

/** A full row that flashes and clears from the middle out. */
@Composable
fun LineClear(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val room = LocalRoom.current
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        time.animateTo(1f, tween(1900, easing = LinearEasing))
        onDone()
    }
    val colors = listOf(Blue, Yellow, Green, Plum, Coral)
    Box(modifier.fillMaxWidth().height(46.dp).background(room.ground), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val cell = size.width / 10
            val cleared = ((time.value - 0.3f) / 0.25f * 5).toInt()
            val flash = time.value < 0.3f && (time.value * 20).toInt() % 2 == 1
            for (i in 0 until 10) {
                val fromMiddle = if (i < 5) 4 - i else i - 5
                if (fromMiddle >= cleared) block(i * cell, (size.height - cell) / 2, cell, if (flash) room.ink else colors[i % 5])
            }
        }
        if (time.value > 0.5f) Text(
            "Line clear! All caught up", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.headlineSmall,
        )
    }
}
