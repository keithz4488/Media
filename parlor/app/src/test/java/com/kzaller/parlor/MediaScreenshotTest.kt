package com.kzaller.parlor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.kzaller.parlor.data.Attached
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.GameTheme
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Mic
import com.kzaller.parlor.data.Part
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Scheduled
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.Stage
import com.kzaller.parlor.data.packed
import com.kzaller.parlor.ui.ChatActions
import com.kzaller.parlor.ui.ChatScreen
import com.kzaller.parlor.ui.ChatState
import com.kzaller.parlor.ui.LaterActions
import com.kzaller.parlor.ui.ParlorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import java.io.File
import java.util.Calendar

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w400dp-h860dp-xhdpi")
class MediaScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val now = System.currentTimeMillis()
    private fun ago(minutes: Int) = now - minutes * 60_000L
    private val dir = File.createTempFile("media", "").parentFile!!

    private fun sky(name: String, top: Long, bottom: Long) = File(dir, "$name.png").apply {
        val b = Bitmap.createBitmap(300, 220, Bitmap.Config.ARGB_8888)
        Canvas(b).drawRect(0f, 0f, 300f, 220f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 220f, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP) })
        outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.let { Part("image/png", Uri.fromFile(it).toString()) }
    private val voice = File(dir, "voice.3gp").apply { writeText("sound") }
    private val card = File(dir, "nora.vcf").apply { writeText("BEGIN:VCARD\nVERSION:3.0\nFN:Nora Whitfield\nTEL:(555) 010-0100\nEND:VCARD") }

    @Before fun lengths() = ShadowMediaMetadataRetriever.addMetadata(voice.path, MediaMetadataRetriever.METADATA_KEY_DURATION, "14300")

    private fun m(id: Long, text: String, minutes: Int, mine: Boolean = false, vararg parts: Part) =
        Message(id, "x", if (mine) null else "Priya Raman", text, ago(minutes), mine, if (mine) Delivery.SENT else Delivery.RECEIVED, parts.firstOrNull { it.isImage }?.uri, media = parts.toList().packed())
    private fun state(s: Source, route: Route, messages: List<Message>, scheduled: List<Scheduled> = emptyList()) =
        ChatState(Conversation("x", s, "Priya Raman", lastAt = now), messages, route, { true }, scheduled)
    private val words = listOf(m(3, "Perfect", 20, true), m(2, "Dinner Thursday?", 25), m(1, "Found the charger", 30))

    private fun save(name: String, all: Boolean = false) {
        val root = if (all) compose.onAllNodes(isRoot()).onLast() else compose.onNode(isRoot())
        root.captureRoboImage("build/screens/$name.png", roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
    }

    private val a = sky("a", 0xFF3FA7D6, 0xFFF9E0A2); private val b = sky("b", 0xFF7B4FA0, 0xFFFF9F68); private val c = sky("c", 0xFF1F6F5C, 0xFFB7E3C0)
    private val media = listOf(
        m(13, "", 1, true, Part("audio/3gpp", Uri.fromFile(voice).toString())),
        m(12, "", 2, false, Part("text/x-vcard", Uri.fromFile(card).toString())),
        m(11, "", 3, false, Part("audio/amr", Uri.fromFile(voice).toString())),
        m(10, "From the lake", 5, false, a, b, c),
        m(9, "", 9, false, Part("video/mp4", "content://mms/part/1")),
    )

    @Test fun everythingAMessageCanHold() {
        val opened = mutableListOf<String>()
        compose.setContent { ParlorTheme { ChatScreen(state(Source.TEXTS, Route.SMS, media), ChatActions(back = {}, openPart = { opened += it.type })) } }
        compose.waitForIdle()
        compose.onNodeWithText("Nora Whitfield").performClick()
        assertEquals(listOf("text/x-vcard"), opened)
        save("media")
        compose.onNodeWithContentDescription("Photo from Priya Raman, 2 of 3").performClick()
        // It waits to see whether a second tap makes it a heart.
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close").assertExists()
    }
    @Test fun videosHaveAPlayButton() {
        compose.setContent { ParlorTheme { ChatScreen(state(Source.TEXTS, Route.SMS, listOf(m(2, "first steps!", 2, false, a, Part("video/mp4", "content://mms/part/2")), m(1, "", 9, true, Part("video/mp4", "content://mms/part/1")))), ChatActions(back = {})) } }
        compose.onNodeWithContentDescription("Video you sent").assertIsDisplayed()
        save("media-video")
    }
    @Test fun mediaInAnotherTheme() {
        compose.setContent { ParlorTheme(false, GameTheme.BLOCKS) { ChatScreen(state(Source.TEXTS, Route.SMS, media), ChatActions(back = {})) } }
        save("media-blocks")
    }

    private class FakeMic(private val file: File) : Mic {
        var on = false
        var full: () -> Unit = {}
        private var n = 0
        override fun allowed() = true
        override fun start(onFull: () -> Unit): Boolean { on = true; full = onFull; return true }
        override fun level() = listOf(0.02f, 0.3f, 0.7f, 0.15f, 0.5f, 0.05f)[n++ % 6]
        override fun stop(): Attached { on = false; return Attached(file.path, "Voice message.3gp", "audio/3gpp") }
        override fun cancel() { on = false }
    }

    @Test fun recordingAVoiceMessage() {
        val mic = FakeMic(voice)
        val sent = mutableListOf<Attached>()
        compose.setContent { ParlorTheme { ChatScreen(state(Source.TEXTS, Route.SMS, words), ChatActions(back = {}, mic = mic, sendFile = { _, f -> sent += f })) } }
        save("voice-mic")
        // A tap leaves it running.
        compose.onNodeWithContentDescription("Record a voice message").performClick()
        assertTrue(mic.on)
        compose.mainClock.advanceTimeBy(3_000)
        save("voice-recording")
        compose.onNodeWithContentDescription("Throw the recording away").performClick()
        compose.waitForIdle()
        assertTrue(!mic.on && sent.isEmpty())
        // Holding records until you let go.
        compose.onNodeWithContentDescription("Record a voice message").performTouchInput { down(center) }
        assertTrue(mic.on)
        compose.onNodeWithContentDescription("Stop recording").performTouchInput { advanceEventTime(900); move(); up() }
        compose.waitForIdle()
        assertTrue(!mic.on)
        compose.onNodeWithText("Ready to send").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play").assertIsDisplayed()
        save("voice-preview")
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitForIdle()
        assertEquals("audio/3gpp", sent.single().type)
        // The most a text can carry ends it too.
        compose.onNodeWithContentDescription("Record a voice message").performClick()
        compose.runOnUiThread { mic.full() }
        compose.waitForIdle()
        compose.onNodeWithText("Ready to send").assertIsDisplayed()
    }

    @Test fun schedulingAMessage() {
        val later = mutableListOf<Pair<String, Long>>()
        var s by mutableStateOf(state(Source.MESSENGER, Route.APP_REPLY, words))
        val log = mutableListOf<String>()
        val actions = LaterActions({ t, at -> later += t to at }, { id, t, _ -> log += "$id $t" }, { log += "cancel $it" }, { log += "now ${it.id}" })
        compose.setContent { ParlorTheme { ChatScreen(s, ChatActions(back = {}, later = actions)) } }
        compose.onNodeWithContentDescription("Reply in Messenger").performTextInput("good morning!")
        compose.onNodeWithContentDescription("Send").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Send later").assertExists()
        save("schedule-pick", all = true)
        compose.onNodeWithText("Tomorrow morning").performClick()
        compose.waitForIdle()
        assertEquals("good morning!", later.single().first)
        assertEquals(9, Calendar.getInstance().apply { timeInMillis = later.single().second }.get(Calendar.HOUR_OF_DAY))
        compose.onNodeWithText("good morning!").assertDoesNotExist()
        s = s.copy(scheduled = listOf(
            Scheduled(1, "x", "good morning!", later.single().second), Scheduled(2, "x", "are you home yet?", later.single().second - 86_400_000, Stage.MISSED),
        ))
        compose.waitForIdle()
        compose.onNodeWithText("Scheduled, around", substring = true).assertIsDisplayed()
        save("scheduled")
        compose.onNodeWithText("good morning!").performClick()
        compose.waitForIdle()
        save("scheduled-menu", all = true)
        // A text box inside a dialog never settles under Robolectric, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Edit").performClick()
        compose.mainClock.advanceTimeBy(600)
        save("scheduled-edit", all = true)
        compose.onNodeWithText("Save").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("are you home yet?").performClick()
        compose.onNodeWithText("Send now").performClick()
        compose.onNodeWithText("good morning!").performClick()
        compose.onNodeWithText("Cancel message").performClick()
        assertEquals(listOf("1 good morning!", "now 2", "cancel 1"), log)
    }

    @Test fun pickingADay() {
        compose.setContent { ParlorTheme { ChatScreen(state(Source.TEXTS, Route.SMS, words), ChatActions(back = {}, later = LaterActions())) } }
        compose.onNodeWithContentDescription("Text message").performTextInput("hi")
        compose.onNodeWithContentDescription("Send").performTouchInput { longClick() }
        compose.onNodeWithText("Pick a day and time").performClick()
        compose.waitForIdle()
        save("schedule-day", all = true)
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle()
        save("schedule-time", all = true)
        compose.onNodeWithText("Set").assertExists()
    }
}
