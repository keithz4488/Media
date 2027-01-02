package com.kzaller.parlor

import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.GameTheme
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Reactions
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.ui.contrast
import com.kzaller.parlor.ui.look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LooksAndReactionsTest {
    @Test fun `every theme can be read, day and night`() {
        val bad = mutableListOf<String>()
        for (t in GameTheme.entries) for (room in listOfNotNull(t.look.night, t.look.day)) {
            fun check(what: String, a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color, least: Float = 4.5f) {
                if (contrast(a, b) < least) bad += "$t ${if (room.dark) "night" else "day"} $what ${contrast(a, b)}"
            }
            check("ink", room.ink, room.ground, 7f); check("ink on raised", room.ink, room.raised)
            check("quiet", room.quiet, room.ground); check("quiet on raised", room.quiet, room.raised); check("danger", room.danger, room.ground)
            for (s in Source.entries + null) {
                val l = room.lamp(s); val b = room.band(s)
                check("$s light", l.light, room.ground); check("$s bubble", l.onBubble, l.bubble, 4.2f); check("$s band", b.ink, b.fill, 4.2f)
            }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    private fun m(id: Long, text: String, mine: Boolean = false, who: String? = "Ana", d: Delivery = Delivery.RECEIVED, photo: String? = null) =
        Message(id, "x", if (mine) null else who, text, id, mine, d, photo)

    @Test fun `reads what phones send in place of a reaction`() {
        assertEquals("\u2764\uFE0F" to "see you", Reactions.read("Loved \u201Csee you\u201D"))
        assertEquals("\uD83D\uDE02" to "see you", Reactions.read("\u200A\u200B\uD83D\uDE02\u200B to \u201C\u200Asee you\u200A\u201D\u200A"))
        assertEquals("\uD83D\uDC4D" to null, Reactions.read("Liked an image"))
        assertEquals("\u2764\uFE0F" to null, Reactions.read("\u753B\u50CF\u306B\u300C\u30CF\u30FC\u30C8\u300D\u3068\u5FDC\u7B54"))
        for (ordinary in listOf("Loved it", "I went to \u201CLantern\u201D", "5 to \"six\"", ":) to \"you\"", "\uD83D\uDE02")) assertNull(ordinary, Reactions.read(ordinary))
    }

    @Test fun `reactions land on their message, latest per person`() {
        val long = "word ".repeat(60).trim()
        val target = m(1, long)
        val f = Reactions.fold(listOf(
            m(6, "\uD83D\uDC4D", mine = true, d = Delivery.FAILED).copy(reactsTo = 1),
            m(5, "\u2764\uFE0F", mine = true).copy(reactsTo = 1), m(4, "\uD83D\uDE2E to \u201C${long.take(59).trimEnd()}\u2026\u201D", mine = true),
            m(3, "Loved \u201Cnot loaded\u201D"), m(2, "", photo = "file:x"), target,
        ))
        // A failed one stays visible so it can be tried again, and one about nothing we have stays a message.
        assertEquals(listOf(6L, 3L, 2L, 1L), f.messages.map { it.id })
        assertEquals(listOf("\u2764\uFE0F"), f.reactions.getValue(1).map { it.emoji })
    }
}
