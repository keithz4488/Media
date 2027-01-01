package com.kzaller.parlor.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import com.kzaller.parlor.data.GameTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * Backdrops for the title band. The name sits top left, buttons top right and tabs along the bottom, so the
 * detail goes around [at] across the top, and whatever runs under the tabs stays close to the band's own colour.
 */
internal fun DrawScope.scene(theme: GameTheme, band: Band, at: Float, sprite: Painter?) {
    val w = size.width
    val h = size.height
    val u = 1.dp.toPx()
    val x = w * at
    when (theme) {
        GameTheme.PADDLE -> {
            val c = band.ink.copy(alpha = 0.5f)
            drawLine(c.copy(alpha = 0.28f), Offset(x, 0f), Offset(x, h), 3 * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7 * u, 7 * u)))
            drawRect(c, Offset(x - 38 * u, h * 0.10f), Size(5 * u, 24 * u))
            drawRect(c, Offset(x + 33 * u, h * 0.24f), Size(5 * u, 24 * u))
            drawRect(band.ink.copy(alpha = 0.85f), Offset(x + 14 * u, h * 0.20f), Size(5 * u, 5 * u))
        }
        GameTheme.LADDER -> {
            val steel = Color(0xFFFF4D6D)
            for ((i, y) in listOf(0.14f, 0.48f, 0.90f).withIndex()) {
                val a = if (i == 0) 0.55f else 0.34f
                val tilt = (if (i % 2 == 0) 5 else -5) * u
                val from = if (i == 0) x - 60 * u else 0f
                val deep = 8 * u
                for (edge in listOf(0f, deep)) drawLine(steel.copy(alpha = a), Offset(from, h * y + edge - tilt), Offset(w, h * y + edge + tilt), 1.6f * u)
                var p = from
                var up = true
                while (p < w) {
                    val s = (p - from) / (w - from) * 2 * tilt - tilt
                    drawLine(steel.copy(alpha = a * 0.7f), Offset(p, h * y + s + if (up) deep else 0f), Offset(p + deep, h * y + s + if (up) 0f else deep), 1.2f * u)
                    p += deep; up = !up
                }
            }
            val rail = Color(0xFF2EE6E6).copy(alpha = 0.5f)
            for (dx in listOf(0f, 10 * u)) drawLine(rail, Offset(x + dx, h * 0.2f), Offset(x + dx, h * 0.48f), 1.6f * u)
            for (k in 0..3) drawLine(rail, Offset(x, h * (0.24f + k * 0.065f)), Offset(x + 10 * u, h * (0.24f + k * 0.065f)), 1.6f * u)
            drawCircle(Color(0xFFFFA23E).copy(alpha = 0.75f), 6 * u, Offset(x + 30 * u, h * 0.40f), style = Stroke(3 * u))
        }
        GameTheme.LIGHTS -> {
            val step = 22 * u
            val line = Color(0xFF27E0FF).copy(alpha = 0.10f)
            var p = 0f
            while (p < w) { drawLine(line, Offset(p, 0f), Offset(p, h), u); p += step }
            p = 0f
            while (p < h) { drawLine(line, Offset(0f, p), Offset(w, p), u); p += step }
            fun trail(c: Color, pts: List<Offset>) {
                val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                for ((wide, a) in listOf(9f to 0.14f, 5f to 0.22f, 2f to 0.9f)) drawPath(path, c.copy(alpha = a), style = Stroke(wide * u))
                drawCircle(Color.White, 2.4f * u, pts.last())
            }
            trail(Color(0xFF27E0FF), listOf(Offset(x - 50 * u, 0f), Offset(x - 50 * u, h * 0.20f), Offset(x + 8 * u, h * 0.20f), Offset(x + 8 * u, h * 0.36f)))
            trail(Color(0xFFFF8A1F), listOf(Offset(w, h * 0.52f), Offset(x + 34 * u, h * 0.52f), Offset(x + 34 * u, h * 0.12f), Offset(x + 20 * u, h * 0.12f)))
        }
        GameTheme.PLUMBER -> {
            fun cloud(cx: Float, cy: Float, s: Float) {
                val c = Color.White.copy(alpha = 0.34f)
                val puff = Path().apply {
                    for ((dx, dy, r) in listOf(Triple(-12f, 2f, 7f), Triple(0f, -3f, 10f), Triple(12f, 2f, 7f))) addOval(Rect(Offset(cx + dx * s * u, cy + dy * s * u), r * s * u))
                }
                drawPath(puff, c)
            }
            cloud(x - 26 * u, h * 0.20f, 0.9f); cloud(x + 34 * u, h * 0.34f, 0.7f)
            val hill = lerp(band.fill, Color(0xFF12813A), 0.75f)
            drawOval(lerp(hill, Color.Black, 0.12f), Offset(w * 0.02f, h * 0.66f), Size(w * 0.42f, h * 0.7f))
            val pipe = lerp(band.fill, Color(0xFF0E7A32), 0.9f)
            drawRect(pipe, Offset(x - 11 * u, h * 0.52f), Size(22 * u, h * 0.4f))
            drawRect(pipe, Offset(x - 15 * u, h * 0.44f), Size(30 * u, 10 * u))
            drawRect(Color.White.copy(alpha = 0.22f), Offset(x - 11 * u, h * 0.44f), Size(4 * u, 10 * u))
            val top = h * 0.84f
            drawRect(Color(0xFF8A3F16), Offset(0f, top), Size(w, h - top))
            val brick = 14 * u
            var row = 0
            var y = top
            while (y < h) {
                drawLine(Color(0xFF5A260B), Offset(0f, y), Offset(w, y), 1.5f * u)
                var bx = if (row % 2 == 0) 0f else brick / 2
                while (bx < w) { drawLine(Color(0xFF5A260B), Offset(bx, y), Offset(bx, y + 8 * u), 1.5f * u); bx += brick }
                y += 8 * u; row++
            }
        }
        GameTheme.RINGS -> {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.16f)), endY = h * 0.55f), size = Size(w, h * 0.55f))
            for (i in 0..4) {
                val t = i / 4f
                drawOval(Color(0xFFFFCB1F).copy(alpha = 0.85f), Offset(x - 62 * u + t * 112 * u, h * (0.34f - 0.22f * sin(t * PI).toFloat())), Size(11 * u, 13 * u), style = Stroke(3 * u))
            }
            val land = Path().apply {
                moveTo(-9 * u, h * 0.62f)
                cubicTo(w * 0.25f, h * 0.44f, w * 0.38f, h * 0.80f, w * 0.6f, h * 0.62f)
                cubicTo(w * 0.75f, h * 0.50f, w * 0.9f, h * 0.58f, w + 9 * u, h * 0.50f)
                lineTo(w + 9 * u, h + 9 * u); lineTo(-9 * u, h + 9 * u); close()
            }
            clipPath(land) {
                drawRect(Color(0xFF7A4316))
                val c = 13 * u
                for (r in 0..(h / c).toInt()) for (k in 0..(w / c).toInt()) if ((r + k) % 2 == 0) drawRect(Color(0xFF61330E), Offset(k * c, r * c), Size(c, c))
            }
            drawPath(land, Color(0xFF35C25A), style = Stroke(6 * u))
        }
        GameTheme.FIGHTER -> {
            val center = Offset(x, h * 0.36f)
            val far = w + h
            for (k in 0 until 24 step 2) {
                val a = k * PI / 12
                val b = (k + 1) * PI / 12
                drawPath(Path().apply {
                    moveTo(center.x, center.y)
                    lineTo(center.x + far * cos(a).toFloat(), center.y + far * sin(a).toFloat())
                    lineTo(center.x + far * cos(b).toFloat(), center.y + far * sin(b).toFloat()); close()
                }, Color.Black.copy(alpha = 0.13f))
            }
            drawPath(Path().apply {
                for (k in 0 until 20) {
                    val r = (if (k % 2 == 0) 33 else 19) * u
                    val a = k * PI / 10
                    val p = Offset(center.x + r * 1.25f * cos(a).toFloat(), center.y + r * sin(a).toFloat() * 0.85f)
                    if (k == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                }
                close()
            }, Brush.radialGradient(listOf(Color(0xFFFFE07A), Color(0xFFFF8A1F)), center, 36 * u), alpha = 0.8f)
            sprite?.at(center.x - 12 * u, center.y - 12 * u, 24 * u, this, Color(0xFF5A120B))
        }
        GameTheme.DEMON -> {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF7A1606).copy(alpha = 0.8f))))
            val rnd = Random(5)
            for ((tall, c) in listOf(0.60f to Color(0xFF6B1405), 0.40f to Color(0xFF8C2206))) {
                drawPath(Path().apply {
                    moveTo(0f, h)
                    var p = 0f
                    while (p < w) {
                        val s = (14 + rnd.nextFloat() * 16) * u
                        val peak = h - h * tall * (0.55f + rnd.nextFloat() * 0.45f)
                        quadraticTo(p + s * 0.45f, h - h * tall * 0.35f, p + s * 0.55f, peak)
                        quadraticTo(p + s * 0.6f, h - h * tall * 0.35f, p + s, h - h * tall * 0.22f)
                        p += s
                    }
                    lineTo(w, h); close()
                }, c.copy(alpha = 0.75f))
            }
            repeat(26) { drawCircle(Color(0xFFFF9A3D).copy(alpha = 0.3f + rnd.nextFloat() * 0.5f), (0.8f + rnd.nextFloat()) * u, Offset(w * (0.4f + rnd.nextFloat() * 0.6f), rnd.nextFloat() * h * 0.5f)) }
        }
        GameTheme.MONSTERS -> {
            val r = minOf(h * 0.25f, 46 * u)
            val center = Offset(x, h * 0.27f)
            rotate(-16f, center) {
                drawArc(Color.White.copy(alpha = 0.16f), 180f, 180f, true, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r))
                drawArc(Color.Black.copy(alpha = 0.22f), 0f, 180f, true, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r))
                val rim = Color(0xFF2A0B10).copy(alpha = 0.55f)
                drawCircle(rim, r, center, style = Stroke(4 * u))
                drawLine(rim, Offset(center.x - r, center.y), Offset(center.x + r, center.y), 5 * u)
                drawCircle(rim.copy(alpha = 1f), r * 0.30f, center)
                drawCircle(Color.White.copy(alpha = 0.9f), r * 0.18f, center)
            }
        }
        GameTheme.STEALTH -> {
            val center = Offset(x, h * 0.27f)
            val c = Color(0xFF8BE0A4)
            val r = h * 0.25f
            drawArc(Brush.sweepGradient(0f to Color.Transparent, 0.75f to Color.Transparent, 0.92f to c.copy(alpha = 0.5f), 0.921f to Color.Transparent, center = center), 0f, 360f, true, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r))
            for (k in 1..3) drawCircle(c.copy(alpha = 0.45f), r * k / 3, center, style = Stroke(1.2f * u))
            drawLine(c.copy(alpha = 0.35f), Offset(center.x - r, center.y), Offset(center.x + r, center.y), u)
            drawLine(c.copy(alpha = 0.35f), Offset(center.x, center.y - r), Offset(center.x, center.y + r), u)
            for ((dx, dy) in listOf(0.4f to -0.5f, -0.55f to -0.1f, 0.2f to 0.45f)) drawCircle(c, 2.2f * u, Offset(center.x + dx * r, center.y + dy * r))
            var y = 0f
            while (y < h) { drawRect(Color.Black.copy(alpha = 0.12f), Offset(0f, y), Size(w, u)); y += 3 * u }
        }
        GameTheme.HALO -> {
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)))
            stars(band, 40, 0.7f)
            // The ring's far side climbs out of the horizon and over your head.
            val arch = Rect(x - 62 * u, h * 0.06f, x + 62 * u, h * 2.1f)
            drawArc(Color(0xFFCDEFF5).copy(alpha = 0.60f), 180f, 180f, false, arch.topLeft, arch.size, style = Stroke(7 * u))
            drawArc(Color(0xFF3E8F5C).copy(alpha = 0.85f), 180f, 180f, false, arch.topLeft, arch.size, style = Stroke(3 * u))
            val land = lerp(band.fill, Color(0xFF0E3B33), 0.7f)
            drawPath(Path().apply {
                moveTo(0f, h * 0.74f)
                for ((px, py) in listOf(0.12f to 0.58f, 0.22f to 0.70f, 0.36f to 0.54f, 0.5f to 0.72f, 0.66f to 0.62f, 0.8f to 0.72f, 0.92f to 0.56f, 1f to 0.66f)) lineTo(w * px, h * py)
                lineTo(w, h); lineTo(0f, h); close()
            }, land)
        }
        GameTheme.PORTAL -> {
            val seam = band.ink.copy(alpha = 0.10f)
            val c = 34 * u
            var p = 0f
            while (p < w) { drawLine(seam, Offset(p, 0f), Offset(p, h), 1.5f * u); p += c }
            p = 0f
            while (p < h) { drawLine(seam, Offset(0f, p), Offset(w, p), 1.5f * u); p += c }
            for ((dx, col) in listOf(-22f to Color(0xFF1583D8), 24f to Color(0xFFF58A1E))) {
                val box = Rect(Offset(x + dx * u, h * 0.28f), 1f).let { Rect(it.center.x - 13 * u, h * 0.06f, it.center.x + 13 * u, h * 0.50f) }
                for ((wide, a) in listOf(11f to 0.16f, 7f to 0.28f, 3.5f to 1f)) drawOval(col.copy(alpha = a), box.topLeft, box.size, style = Stroke(wide * u))
                drawOval(Brush.radialGradient(listOf(Color(0xFF101418), lerp(Color(0xFF101418), col, 0.5f)), box.center, 22 * u), box.topLeft, box.size)
            }
        }
        GameTheme.MINER -> {
            val c = 9 * u
            val cols = (w / c).toInt() + 1
            drawRect(Color(0xFFFFE9A0).copy(alpha = 0.8f), Offset(x + 12 * u, h * 0.09f), Size(2.4f * c, 2.4f * c))
            for ((cx, cy, n) in listOf(Triple(x - 52 * u, 0.20f, 5), Triple(x - 43 * u, 0.20f - c / h, 3))) drawRect(Color.White.copy(alpha = 0.32f), Offset(cx, h * cy), Size(n * c, c))
            val rnd = Random(11)
            for (k in 0 until cols) {
                val top = h - c * (5.2f + Math.round(1.5 * sin(k * 0.31) + 0.8 * sin(k * 0.13)))
                drawRect(Color(0xFF3C7A2A), Offset(k * c, top), Size(c + 1, c))
                var y = top + c
                var deep = 0
                while (y < h) {
                    val shade = rnd.nextFloat() * 0.18f
                    drawRect(lerp(if (deep < 2) Color(0xFF6B4526) else Color(0xFF55555A), Color.Black, shade), Offset(k * c, y), Size(c + 1, c + 1))
                    y += c; deep++
                }
            }
        }
        GameTheme.FARM -> {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFFFFB04A).copy(alpha = 0.30f)), endY = h * 0.6f), size = Size(w, h * 0.6f))
            drawCircle(Color(0xFFFFD98A).copy(alpha = 0.75f), 19 * u, Offset(x, h * 0.34f))
            drawOval(Color(0xFF6C5A2C), Offset(-w * 0.1f, h * 0.50f), Size(w * 0.75f, h * 0.8f))
            drawOval(Color(0xFF53662B), Offset(w * 0.35f, h * 0.46f), Size(w * 0.85f, h * 0.9f))
            val field = h * 0.68f
            drawRect(Color(0xFF5A3A1E), Offset(0f, field), Size(w, h - field))
            val rows = (w / (26 * u)).toInt()
            for (k in -rows..rows * 2) drawLine(Color(0xFF452A13), Offset(x + (k - rows / 2) * 16 * u, field), Offset(x + (k - rows / 2) * 44 * u, h), 3 * u)
        }
        GameTheme.ROYALE -> {
            drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0xFF9A2BD8).copy(alpha = 0.6f)), Offset(w * 0.3f, 0f), Offset(w, h)))
            val eye = Offset(x, h * 1.05f)
            for (k in 1..3) drawCircle(Color(0xFFE08BFF).copy(alpha = 0.22f), h * (0.35f + k * 0.28f), eye, style = Stroke(2 * u))
            for ((dx, dy, s) in listOf(Triple(-46f, 0.24f, 22f), Triple(-4f, 0.08f, 32f), Triple(38f, 0.30f, 18f))) sprite?.at(x + dx * u, h * dy, s * u, this, Color.White.copy(alpha = 0.4f + s / 80))
        }
        GameTheme.NEON -> {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFFFF2A6D).copy(alpha = 0.34f)), endY = h * 0.75f), size = Size(w, h * 0.75f))
            val rnd = Random(9)
            for ((tall, c) in listOf(0.84f to Color(0xFF2B1B3D), 0.62f to Color(0xFF17101F))) {
                var p = 0f
                while (p < w) {
                    val wide = (16 + rnd.nextInt(20)) * u
                    val centred = 1f - 0.45f * minOf(1f, kotlin.math.abs(p - x) / (w * 0.45f))
                    val top = h - h * tall * (0.55f + rnd.nextFloat() * 0.45f) * centred
                    drawRect(c, Offset(p, top), Size(wide, h - top))
                    if (tall < 0.7f || top < h * 0.45f) {
                        val glow = listOf(Color(0xFFFCEE21), Color(0xFF1FE5D0), Color(0xFFFF2A6D))[rnd.nextInt(3)]
                        for (r in 0..3) for (k in 0 until (wide / (7 * u)).toInt()) if (rnd.nextFloat() < 0.45f && top + (6 + r * 7) * u < h * 0.62f) drawRect(glow.copy(alpha = 0.55f), Offset(p + (3 + k * 7) * u, top + (5 + r * 7) * u), Size(2.5f * u, 2.5f * u))
                    }
                    p += wide + 2 * u
                }
            }
        }
        GameTheme.EMBER -> {
            val root = Offset(x, h * 0.66f)
            val gold = Color(0xFFF2C75C)
            drawRect(Brush.radialGradient(listOf(gold.copy(alpha = 0.50f), Color.Transparent), Offset(x, h * 0.26f), h * 0.75f))
            fun branch(from: Offset, angle: Double, length: Float, deep: Int) {
                val to = Offset(from.x + length * cos(angle).toFloat(), from.y + length * sin(angle).toFloat())
                drawLine(gold.copy(alpha = 0.35f + 0.08f * deep), from, to, (0.5f + deep * 0.55f) * u, StrokeCap.Round)
                if (deep > 0) for (turn in listOf(-0.55, -0.12, 0.42)) branch(to, angle + turn, length * 0.72f, deep - 1)
            }
            branch(root, -PI / 2, h * 0.20f, 4)
            val rnd = Random(4)
            repeat(34) { drawCircle(gold.copy(alpha = 0.25f + rnd.nextFloat() * 0.5f), (0.6f + rnd.nextFloat()) * u, Offset(x + (rnd.nextFloat() - 0.5f) * w * 0.9f, rnd.nextFloat() * h)) }
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, band.fill), h * 0.45f, h * 0.9f))
        }
        else -> Unit
    }
}

private fun Painter.at(x: Float, y: Float, side: Float, on: DrawScope, tint: Color) =
    with(on) { translate(x, y) { with(this@at) { draw(Size(side, side), colorFilter = ColorFilter.tint(tint)) } } }

private fun DrawScope.stars(band: Band, count: Int, down: Float) {
    val rnd = Random(3)
    repeat(count) { drawCircle(band.ink.copy(alpha = 0.2f + rnd.nextFloat() * 0.5f), (0.5f + rnd.nextFloat() * 0.6f).dp.toPx(), Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height * down)) }
}
