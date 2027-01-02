package com.kzaller.parlor

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.viewModels
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.notify.Alerts
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app, from another app's share menu to a filled message box. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ParlorApplication::class, qualifiers = "w400dp-h860dp-xhdpi")
class ShareTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: ParlorApplication = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS)
        Robolectric.buildContentProvider(FakeThreads::class.java).create("mms-sms")
        Robolectric.buildContentProvider(FakeContacts::class.java).create("com.android.contacts")
        app.prefs.finishOnboarding()
        runBlocking {
            app.store.dao.insert(Conversation("raid", Source.DISCORD, "Saturday raid", true, draft = "wait"))
            app.store.ingest(Message(conversationId = "raid", text = "who's in", at = System.currentTimeMillis()))
        }
    }

    private fun shows(text: String) = compose.waitUntil(10_000) { runCatching { compose.onNodeWithText(text, substring = true).assertExists() }.isSuccess }
    private fun share() = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "example.com/menu")

    @Test fun `shared words wait in the chat you pick, after what was already typed`() {
        ActivityScenario.launch<MainActivity>(share()).use { scenario ->
            shows("Send to"); shows("Saturday raid")
            scenario.recreate()
            shows("Send to"); shows("Saturday raid")
            compose.onNodeWithText("Saturday raid").performClick()
            shows("wait\nexample.com/menu")
            // Turning the phone does not ask again.
            scenario.recreate()
            shows("wait\nexample.com/menu")
        }
    }

    @Test fun `a shared picture waits in a new text`() {
        val picture = Uri.parse("content://gallery/1")
        shadowOf(app.contentResolver).registerInputStream(picture, byteArrayOf(1, 2, 3).inputStream())
        ActivityScenario.launch<MainActivity>(share().setType("image/png").putExtra(Intent.EXTRA_STREAM, picture)).use {
            shows("Mobile")
            compose.onNodeWithText("Mobile", substring = true).performClick()
            compose.waitUntil(10_000) { runCatching { compose.onNodeWithContentDescription("Remove file", substring = true).assertExists() }.isSuccess }
            shows("example.com/menu")
            compose.onNodeWithContentDescription("Text message").assertIsDisplayed()
        }
    }

    @Test fun `the pencil, a typed number, and an empty chat to write in`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            shows("Saturday raid")
            compose.onNodeWithContentDescription("New text").performClick()
            shows("New group text")
            compose.onNodeWithContentDescription("Name or number").performTextInput("5550100177")
            compose.onNodeWithText("Text (555) 010-0177").performClick()
            compose.waitUntil(10_000) { runCatching { compose.onNodeWithContentDescription("Text message").assertExists() }.isSuccess }
            compose.onNodeWithContentDescription("Text message").performTextInput("hi")
        }
    }

    @Test fun `our own alerts still open their chat, and a file path is not taken`() {
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(Alerts.CHAT, "raid")).use { shows("who's in") }
        val path = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, Uri.parse("file://${app.getDatabasePath("parlor.db")}"))
        ActivityScenario.launch<MainActivity>(path).use {
            shows("Textris")
            compose.onNodeWithText("Send to").assertDoesNotExist()
        }
    }
}
