package com.kzaller.parlor

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import com.kzaller.parlor.ui.Shower
import com.kzaller.parlor.ui.Play
import com.kzaller.parlor.ui.LocalPlay
import androidx.compose.ui.test.hasText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.ui.ArcadeCabinet
import com.kzaller.parlor.ui.Board
import com.kzaller.parlor.ui.Cell
import com.kzaller.parlor.ui.ChatActions
import com.kzaller.parlor.ui.ChatScreen
import com.kzaller.parlor.ui.ChatState
import com.kzaller.parlor.ui.Cheat
import com.kzaller.parlor.ui.Falling
import com.kzaller.parlor.ui.ParlorTheme
import com.kzaller.parlor.ui.Treat
import com.kzaller.parlor.ui.initials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w400dp-h860dp-xhdpi")
class FunTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalRoborazziApi::class)
    private fun save(name: String) = compose.onRoot().captureRoboImage("build/screens/$name.png", roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))

    @Test fun `only whole words set it off`() {
        assertEquals(Treat.NEW_YEAR, Treat.of("HAPPY NEW YEAR!!"))
        assertEquals(Treat.BIRTHDAY, Treat.of("happy 30th birthday Em"))
        assertEquals(Treat.WINNER, Treat.of("gg"))
        assertEquals(Treat.LOVE, Treat.of("ok love you"))
        for (plain in listOf("eggs", "the family", "we had a good time", "", "goodness", "pizza")) assertNull(plain, Treat.of(plain))
        assertEquals(Cheat.LIVES, Cheat.of(" UUDDLRLRBA ")); assertNull(Cheat.of("mom"))
    }

    @Test fun `groups without a name show their people`() {
        assertEquals("ML", initials("Group with Megan, Lena, Scott")); assertEquals("E", initials("Group with Em")); assertNull(initials("Group chat")); assertEquals("GW", initials("Gina West"))
    }

    @Test fun `the game clears a full row and ends when it is full`() {
        val floor = (0 until 9).map { Cell(it, Board.TALL - 1, 0) } + Cell(0, Board.TALL - 2, 1)
        // A bar standing in the gap.
        var g = Board(cells = floor, falling = Falling(2, Board.SHAPES[2], 9, 5))
        assertEquals(g, g.move(1))
        g = g.drop()
        assertEquals(setOf(Board.TALL - 1), g.full)
        g = g.tick()
        assertEquals(1, g.lines); assertEquals(112, g.score)
        assertTrue(Cell(0, Board.TALL - 1, 1) in g.cells)
        assertEquals(4, g.cells.size)
        repeat(200) { g = g.drop().let { n -> if (n.full.isNotEmpty()) n.tick() else n } }
        assertTrue(g.over); assertEquals(g, g.tick())
        // Turning against the wall never leaves the board.
        var w = Board(falling = Falling(2, Board.SHAPES[2], 0, 5))
        repeat(4) { w = w.turn(); assertTrue(w.falling!!.cells.all { it.x in 0 until Board.WIDE }) }
    }

    @Test fun cabinet() {
        var g = Board().tick()
        for (dx in listOf(-4, 3, 0, -2, 4, 1, -4, 3)) { repeat(kotlin.math.abs(dx)) { g = g.move(if (dx < 0) -1 else 1) }; g = g.drop() }
        compose.setContent { ParlorTheme(true) { ArcadeCabinet(g, false, 4200, {}, {}, {}, {}) } }
        save("arcade")
    }

    private fun chat(named: (String?) -> Unit = {}, on: Boolean = true) = compose.setContent {
        CompositionLocalProvider(LocalPlay provides Play(on)) {
            ParlorTheme(true) {
                ChatScreen(
                    ChatState(Conversation("x", Source.TEXTS, "Group with Lena, Em", true, smsThreadId = 1), listOf(Message(77, "x", "Lena", "Happy New Year!", System.currentTimeMillis(), false)), Route.MMS),
                    ChatActions(back = {}, rename = named),
                )
            }
        }
    }

    /** Only as far as the dialog: a text box inside one never settles under Robolectric. */
    @Test fun `a group is renamed by tapping its title`() {
        chat(on = false)
        compose.onNode(hasText("Group with Lena, Em") and SemanticsMatcher("renames") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Rename group" }).assertExists()
    }
}

/** Without the test clock, which holds back endless animations. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w400dp-h860dp-xhdpi")
class RainTest {
    @Test fun `it really rains`() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        val activity = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
        var done = false
        activity.setContent { ParlorTheme(true) { Shower(Treat.NEW_YEAR) { done = true } } }
        val view = activity.window.decorView
        org.robolectric.shadows.ShadowLooper.idleMainLooper(40, java.util.concurrent.TimeUnit.MILLISECONDS)
        val picture = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        var most = 0
        val until = System.currentTimeMillis() + 20_000
        var turns = 0
        while (!done && System.currentTimeMillis() < until) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS)
            Thread.sleep(4)
            if (++turns == 110) {
                picture.eraseColor(0); view.draw(android.graphics.Canvas(picture))
                most = 0
val all = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
                most = all.count { it != all.last() }
                java.io.File("build/screens/treat.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        println("RAIN $turns")
        assertTrue("finished after $turns", done)
        assertTrue("$most in $turns", most > 50)
    }
}
