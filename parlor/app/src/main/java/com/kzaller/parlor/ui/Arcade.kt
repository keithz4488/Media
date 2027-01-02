package com.kzaller.parlor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.abs
import kotlinx.coroutines.delay

/*
 * The hidden game. Its rules (pieces, turning, clearing, scoring) are adapted from compose-tetris by fundroid,
 * https://github.com/vitaviva/compose-tetris (MIT, see licenses/ComposeTetris-MIT.txt).
 */
data class Cell(val x: Int, val y: Int, val kind: Int)

data class Falling(val kind: Int, val shape: List<Pair<Int, Int>>, val x: Int, val y: Int) {
    val cells get() = shape.map { (dx, dy) -> Cell(x + dx, y + dy, kind) }
    fun turned() = copy(shape = shape.map { (dx, dy) -> dy to -dx })
}

data class Board(
    val cells: List<Cell> = emptyList(), val falling: Falling? = null, val queue: List<Int> = emptyList(),
    /** Full rows, shown for one more beat before they go. */
    val full: Set<Int> = emptySet(),
    val score: Int = 0, val lines: Int = 0, val over: Boolean = false,
) {
    val level get() = minOf(10, 1 + lines / 10)
    val beat get() = if (full.isNotEmpty()) 260L else 620L - level * 52

    private fun fits(p: Falling) = p.cells.none { c -> c.x !in 0 until WIDE || c.y >= TALL || cells.any { it.x == c.x && it.y == c.y } }
    private fun with(p: Falling) = if (fits(p)) copy(falling = p) else null

    fun move(dx: Int): Board = falling?.let { with(it.copy(x = it.x + dx)) } ?: this

    /** Against a wall, it is nudged back in. */
    fun turn(): Board = falling?.turned()?.let { t -> listOf(0, -1, 1, -2, 2).firstNotNullOfOrNull { with(t.copy(x = t.x + it)) } } ?: this

    fun landing(): Falling? = falling?.let { p -> generateSequence(p) { it.copy(y = it.y + 1).takeIf(::fits) }.last() }
    fun drop(): Board = landing()?.let { copy(falling = it).tick() } ?: this

    /** One beat: fall, or land, or clear, or bring on the next piece. */
    fun tick(): Board {
        if (over) return this
        if (full.isNotEmpty()) return copy(
            cells = cells.filter { it.y !in full }.map { c -> c.copy(y = c.y + full.count { it > c.y }) },
            full = emptySet(), lines = lines + full.size, score = score + POINTS[full.size.coerceAtMost(4)],
        ).next()
        val p = falling ?: return next()
        with(p.copy(y = p.y + 1))?.let { return it }
        val down = copy(cells = cells + p.cells, falling = null, score = score + 12)
        val rows = down.cells.groupBy { it.y }.filter { it.value.size == WIDE }.keys
        return if (rows.isEmpty()) down.next() else down.copy(full = rows)
    }

    private fun next(): Board {
        val line = queue.ifEmpty { SHAPES.indices.shuffled() }
        val p = Falling(line[0], SHAPES[line[0]], WIDE / 2 - 1, 1)
        val rest = line.drop(1).ifEmpty { SHAPES.indices.shuffled() }
        return if (fits(p)) copy(falling = p, queue = rest) else copy(falling = null, over = true)
    }

    companion object {
        const val WIDE = 10
        const val TALL = 18
        private val POINTS = listOf(0, 100, 300, 700, 1500)
        val SHAPES = listOf(
            listOf(1 to -1, 1 to 0, 0 to 0, 0 to 1), listOf(0 to -1, 0 to 0, 1 to 0, 1 to 1), listOf(0 to -1, 0 to 0, 0 to 1, 0 to 2),
            listOf(0 to 1, 0 to 0, 0 to -1, 1 to 0), listOf(1 to 0, 0 to 0, 1 to -1, 0 to -1), listOf(0 to -1, 1 to -1, 1 to 0, 1 to 1),
            listOf(1 to -1, 0 to -1, 0 to 0, 0 to 1),
        )
    }
}

@Composable
internal fun Arcade(onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    var game by remember { mutableStateOf(Board().tick()) }
    var paused by remember { mutableStateOf(false) }
    val play = LocalPlay.current
    val haptic = LocalHapticFeedback.current
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { paused = true }
    LaunchedEffect(paused, game.over) {
        while (!paused && !game.over) { delay(game.beat); game = game.tick() }
        if (game.over) play.scored(game.score)
    }
    LaunchedEffect(game.full) { if (game.full.isNotEmpty()) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    ArcadeCabinet(game, paused, play.best, { if (!paused) game = it(game) }, { paused = !paused }, { game = Board().tick(); paused = false }, onClose)
}

@Composable
internal fun ArcadeCabinet(
    game: Board, paused: Boolean, best: Int, act: ((Board) -> Board) -> Unit, onPause: () -> Unit, onAgain: () -> Unit, onClose: () -> Unit,
) {
    val room = LocalRoom.current
    val colors = LocalLook.current.pieces
    Box(Modifier.fillMaxSize().background(room.ground)) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth().widthIn(max = 560.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${game.score}", style = MaterialTheme.typography.displaySmall, color = room.home.light)
                    Text("Level ${game.level}, best ${maxOf(best, game.score)}", style = MaterialTheme.typography.labelMedium, color = room.quiet)
                }
                game.queue.firstOrNull()?.let { kind ->
                    Canvas(Modifier.size(56.dp).semantics { contentDescription = "Next piece" }) {
                        val cell = size.width / 4
                        for ((x, y) in Board.SHAPES[kind]) block((x + 1) * cell, (y + 1) * cell, cell, colors[kind % colors.size])
                    }
                }
                IconButton(onClose) { Icon(Icons.Rounded.Close, "Back to your messages", tint = room.ink) }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(Modifier.aspectRatio(Board.WIDE.toFloat() / Board.TALL, matchHeightConstraintsFirst = true).background(room.raised).border(2.dp, room.line)) {
                    Canvas(
                        Modifier.fillMaxSize().semantics { contentDescription = "Falling blocks" }.pointerInput(Unit) {
                            val cell = size.width / Board.WIDE.toFloat()
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                var moved = 0
                                var fell = false
                                while (true) {
                                    val c = awaitPointerEvent().changes.first()
                                    val d = c.position - down.position
                                    val to = (d.x / cell).toInt()
                                    while (moved != to) { val step = if (to > moved) 1 else -1; act { it.move(step) }; moved += step }
                                    if (!fell && moved == 0 && d.y > cell * 3 && d.y > abs(d.x) * 2) { fell = true; act { it.drop() } }
                                    if (!c.pressed) { if (!fell && moved == 0 && d.getDistance() < cell / 2) act { it.turn() }; break }
                                }
                            }
                        },
                    ) {
                        val cell = size.width / Board.WIDE
                        for (x in 1 until Board.WIDE) drawLine(room.line.copy(alpha = 0.4f), androidx.compose.ui.geometry.Offset(x * cell, 0f), androidx.compose.ui.geometry.Offset(x * cell, size.height))
                        fun paint(c: Cell, color: Color) { if (c.y >= 0) block(c.x * cell, c.y * cell, cell, color) }
                        for (c in game.cells) paint(c, if (c.y in game.full) room.ink else colors[c.kind % colors.size])
                        game.landing()?.cells?.forEach { if (it.y >= 0) drawRect(colors[it.kind % colors.size].copy(alpha = 0.25f), androidx.compose.ui.geometry.Offset(it.x * cell, it.y * cell), androidx.compose.ui.geometry.Size(cell * 0.94f, cell * 0.94f)) }
                        game.falling?.cells?.forEach { paint(it, colors[it.kind % colors.size]) }
                    }
                    if (game.over) Curtain("Game over", if (game.score > 0 && game.score >= best) "New high score! Tap to play again" else "Tap to play again", onAgain)
                    else if (paused) Curtain("Paused", "Tap to go on", onPause)
                }
            }
            Row(Modifier.fillMaxWidth().widthIn(max = 420.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Key(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Left") { act { it.move(-1) } }
                Key(Icons.Rounded.Refresh, "Turn") { act { it.turn() } }
                Key(Icons.Rounded.KeyboardDoubleArrowDown, "Drop") { act { it.drop() } }
                Key(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Right") { act { it.move(1) } }
            }
        }
    }
}

@Composable
private fun BoxScope.Curtain(title: String, body: String, onTap: () -> Unit) = Column(
    Modifier.matchParentSize().background(LocalRoom.current.ground.copy(alpha = 0.82f)).clickable(onClick = onTap).padding(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
) {
    Text(title, style = MaterialTheme.typography.headlineSmall, color = LocalRoom.current.ink)
    Text(body, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = LocalRoom.current.quiet, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
private fun Key(icon: ImageVector, label: String, onClick: () -> Unit) {
    val lamp = LocalRoom.current.home
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(68.dp).bouncy(press).clip(gameShape(2, 4.dp)).background(lamp.bubble).bevel(5.dp).clickable(press, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(34.dp), tint = lamp.onBubble) }
}
