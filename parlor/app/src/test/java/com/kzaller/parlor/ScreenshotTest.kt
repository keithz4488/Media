package com.kzaller.parlor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import com.kzaller.parlor.ui.LocalRoom
import com.kzaller.parlor.ui.DiscordActions
import com.kzaller.parlor.ui.DiscordSetup
import com.kzaller.parlor.data.Room
import com.kzaller.parlor.data.DiscordState
import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.GameTheme
import com.kzaller.parlor.data.ImportState
import com.kzaller.parlor.data.InboxRow
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Person
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.everyone
import com.kzaller.parlor.data.name
import com.kzaller.parlor.ui.ChatActions
import com.kzaller.parlor.ui.ChatScreen
import com.kzaller.parlor.ui.ChatState
import com.kzaller.parlor.ui.InboxActions
import com.kzaller.parlor.ui.InboxScreen
import com.kzaller.parlor.ui.NewMessageActions
import com.kzaller.parlor.ui.NewMessageScreen
import com.kzaller.parlor.ui.ParlorTheme
import com.kzaller.parlor.ui.SetupActions
import com.kzaller.parlor.ui.SetupScreen
import com.kzaller.parlor.ui.SetupState
import com.kzaller.parlor.ui.Shared
import com.kzaller.parlor.ui.buildInbox
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the real screens with made-up people, into build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w400dp-h860dp-xhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val now = System.currentTimeMillis()
    private fun ago(minutes: Int) = now - minutes * 60_000L

    private fun row(id: String, s: Source, name: String, text: String, minutes: Int, unread: Int = 0, pinned: Boolean = false, group: Boolean = false, from: String? = null, mine: Boolean = false) =
        InboxRow(Conversation(id, s, name, group, lastText = text, lastAt = ago(minutes), lastSender = from, lastFromMe = mine, pinned = pinned), unread)

    private val people = listOf(
        row("1", Source.TEXTS, "Nora Whitfield", "", 5, 1, pinned = true),
        row("2", Source.DISCORD, "Jules", "", 9, pinned = true),
        row("3", Source.MESSENGER, "Family", "", 9, 2, pinned = true, group = true),
        row("4", Source.TEXTS, "Theo Marsh", "", 9, pinned = true),
        row("5", Source.MESSENGER, "Priya Raman", "Found the charger, it was in the blue bag the whole time", 3, 2),
        row("6", Source.DISCORD, "Saturday raid", "who's tanking this week", 14, 5, group = true, from = "Ozzie"),
        row("7", Source.TEXTS, "Marcus Bell", "Sounds good, see you at 6", 52, mine = true),
        row("8", Source.TEXTS, "(555) 010-0142", "Your table for 4 is confirmed for Friday at 7:30 PM", 200),
        row("9", Source.DISCORD, "Wren", "that soundtrack is unreal", 1500),
        row("10", Source.MESSENGER, "Book club", "Chapter 12 by Thursday?", 2900, group = true, from = "Helen"),
        row("11", Source.TEXTS, "Dr. Alvarez Office", "Reply C to confirm your visit", 9000),
        row("12", Source.MESSENGER, "Sofia Lindqvist", "Happy birthday!", 30000, mine = true),
    )
    private val enabled = setOf(Source.TEXTS, Source.MESSENGER, Source.DISCORD)

    private fun chat(s: Source, route: Route): ChatState {
        fun m(id: Long, text: String, minutes: Int, mine: Boolean = false, d: Delivery = if (mine) Delivery.SENT else Delivery.RECEIVED) =
            Message(id, "x", if (mine) null else "Priya Raman", text, ago(minutes), mine, d)
        return ChatState(
            Conversation("x", s, "Priya Raman", lastAt = now),
            listOf(
                m(9, "Perfect", 1, true, if (route == Route.SMS) Delivery.FAILED else Delivery.SENT),
                m(8, "Found the charger, it was in the blue bag the whole time", 3), m(7, "ok crisis over", 4),
                m(6, "Check under the seat too", 31, true), m(5, "Probably! I'll look when I get home", 32, true),
                m(4, "Did I leave my charger in your car?", 40), m(3, "The place is called Lantern, menu is at example.com/menu", 1500),
                m(2, "Yes please, somewhere with outdoor seating", 1502, true), m(1, "Dinner Thursday?", 1510),
            ),
            route,
        )
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(name: String, dark: Boolean = true, theme: GameTheme = GameTheme.VAPOR, content: @Composable () -> Unit) {
        compose.setContent { ParlorTheme(dark, theme) { content() } }
        save(name)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun save(name: String) {
        compose.onRoot().captureRoboImage("build/screens/$name.png", roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
    }

    @Composable private fun Inbox() = InboxScreen(buildInbox(people, "", false, enabled), InboxActions(newText = {}))

    @Test fun inboxDark() = shoot("inbox-dark") { Inbox() }
    @Test fun inboxLight() = shoot("inbox-light", dark = false) { Inbox() }
    @Test fun tappingATabShowsOnlyThatApp() {
        compose.setContent { ParlorTheme(false) { Inbox() } }
        compose.onNodeWithText("Marcus Bell").assertExists()
        compose.onNodeWithContentDescription("Discord, 1 unread").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Saturday raid").assertIsDisplayed()
        compose.onNodeWithText("Jules").assertIsDisplayed()
        compose.onNodeWithText("Marcus Bell").assertDoesNotExist()
        save("inbox-discord")
    }
    @Test fun inboxNoFavorites() = shoot("inbox-hint") {
        InboxScreen(buildInbox(people.map { it.copy(conversation = it.conversation.copy(pinned = false, lastText = it.conversation.lastText.ifEmpty { "See you then" })) }, "", false, enabled), InboxActions(newText = {}))
    }
    @Test fun readingTheLastUnreadChatClearsTheLine() {
        var rows by mutableStateOf(people)
        compose.setContent { ParlorTheme(true) { InboxScreen(buildInbox(rows, "", false, enabled), InboxActions(newText = {})) } }
        compose.onNodeWithText("All caught up", substring = true).assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { rows = people.map { it.copy(unread = 0) } }
        repeat(14) { compose.mainClock.advanceTimeBy(100); compose.waitForIdle() }
        compose.onNodeWithText("All caught up", substring = true).assertIsDisplayed()
        save("line-clear")
        repeat(20) { compose.mainClock.advanceTimeBy(100); compose.waitForIdle() }
        compose.onNodeWithText("All caught up", substring = true).assertDoesNotExist()
    }
    @Test fun inboxEmpty() = shoot("inbox-empty") { InboxScreen(buildInbox(emptyList(), "", false, Source.entries.toSet()), InboxActions(newText = {})) }
    @Test fun chatMessenger() = shoot("chat-messenger") { ChatScreen(chat(Source.MESSENGER, Route.APP_REPLY), ChatActions(back = {})) }
    @Test fun chatTextLight() = shoot("chat-text-light", dark = false) { ChatScreen(chat(Source.TEXTS, Route.SMS), ChatActions(back = {})) }
    @Test fun chatNoReply() = shoot("chat-noreply") { ChatScreen(chat(Source.DISCORD, Route.HAND_OVER), ChatActions(back = {})) }
    @Config(qualifiers = "w800dp-h890dp-xhdpi")
    @Test fun welcomeUnfolded() = shoot("welcome-unfolded", dark = false) { SetupScreen(SetupState(true, false, false, enabled, false), SetupActions()) }
    @Test fun everyNewTheme() {
        var theme by mutableStateOf(GameTheme.PADDLE)
        var dark by mutableStateOf(false)
        compose.setContent { androidx.compose.runtime.key(theme, dark) { ParlorTheme(dark, theme) { Inbox() } } }
        for (t in GameTheme.entries) for (d in listOf(false, true)) {
            theme = t; dark = d
            compose.waitForIdle()
            save("all-${t.ordinal + 10}-${if (d) "dark" else "light"}")
        }
    }
    @Config(qualifiers = "w400dp-h3300dp-xhdpi")
    @Test fun allThemes() {
        compose.setContent { ParlorTheme(false) { SetupScreen(SetupState(false, true, true, enabled, false), SetupActions()) } }
        compose.onNodeWithText("Show all 22 themes", substring = true).performClick()
        compose.waitForIdle()
        save("all-themes")
    }
    @OptIn(ExperimentalRoborazziApi::class)
    @Test fun holdingAMessageReacts() {
        val sent = mutableListOf<String>()
        val base = chat(Source.MESSENGER, Route.APP_REPLY)
        var state by mutableStateOf(base)
        compose.setContent { ParlorTheme { ChatScreen(state, ChatActions(back = {}, react = { m, e -> val it = "$e on ${m.text}"; sent += it })) } }
        compose.onNodeWithText("ok crisis over").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onAllNodes(isRoot())[1].captureRoboImage("build/screens/react-menu.png", roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        compose.onNodeWithText("\u2764\uFE0F").performClick()
        compose.waitForIdle()
        org.junit.Assert.assertEquals(listOf("\u2764\uFE0F on ok crisis over"), sent)
        state = base.copy(messages = listOf(
            Message(21, "x", "Priya Raman", "Laughed at \u201CCheck under the seat too\u201D", ago(0), false),
            Message(20, "x", null, "\u2764\uFE0F", ago(0), true, Delivery.SENT, reactsTo = 7),
        ) + base.messages)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("You reacted \u2764\uFE0F").assertIsDisplayed()
        compose.onNodeWithText("\u2764\uFE0F").assertDoesNotExist()
        save("reactions")
    }
    @Test fun addingAPicture() {
        val picture = java.io.File.createTempFile("beach", ".png").apply {
            val b = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3FA7D6.toInt()) }
            outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val sent = mutableListOf<Pair<String, com.kzaller.parlor.data.Attached>>()
        val base = chat(Source.MESSENGER, Route.APP_REPLY)
        val state = base.copy(messages = listOf(Message(30, "x", "Priya Raman", "Sent a GIF.", ago(0))) + base.messages)
        var opened = 0
        val picked = com.kzaller.parlor.data.Attached(picture.path, "beach.png", "image/png")
        val registry = object : androidx.activity.result.ActivityResultRegistry() {
            override fun <I, O> onLaunch(code: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) {
                dispatchResult(code, android.net.Uri.fromFile(picture) as O)
            }
        }
        val owner = object : androidx.activity.result.ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner) {
                ParlorTheme { ChatScreen(state, ChatActions(back = {}, attach = { picked }, sendFile = { t, a -> sent += t to a }, openOriginal = { opened++ })) }
            }
        }
        compose.onNodeWithText("See it in Messenger").performClick()
        org.junit.Assert.assertEquals(1, opened)
        compose.onNodeWithContentDescription("Add a photo or file").performClick()
        compose.onNodeWithText("Photo, video or GIF").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Opens Messenger to finish sending").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reply in Messenger").performTextInput("look!")
        save("attach")
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitForIdle()
        org.junit.Assert.assertEquals(listOf("look!" to picked), sent)
        compose.onNodeWithText("beach.png").assertDoesNotExist()
    }
    @Test fun swipingAMessageAnswersIt() {
        val sent = mutableListOf<String>()
        val base = chat(Source.MESSENGER, Route.APP_REPLY)
        val reply = Message(40, "x", null, "> Found the charger, it was in the blue bag the whole time\nmystery solved", ago(0), true, Delivery.SENT)
        compose.setContent { ParlorTheme { ChatScreen(base.copy(messages = listOf(Message(41, "x", "Priya Raman", "\uD83D\uDE02", ago(0)), reply) + base.messages), ChatActions(back = {}, send = { sent += it }, react = { m, e -> sent += "$e on ${m.text}" })) } }
        compose.onNodeWithText("mystery solved").assertIsDisplayed()
        compose.onNodeWithText("ok crisis over").performTouchInput { swipeRight(startX = left, endX = left + 400f, durationMillis = 300) }
        compose.waitForIdle()
        compose.onNodeWithText("Replying to Priya Raman").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reply in Messenger").performTextInput("phew")
        save("reply")
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitForIdle()
        org.junit.Assert.assertEquals(listOf("> ok crisis over\nphew"), sent)
        compose.onNodeWithText("Replying to Priya Raman").assertDoesNotExist()
        compose.onNodeWithText("ok crisis over").performTouchInput { doubleClick() }
        compose.waitForIdle()
        org.junit.Assert.assertEquals("\u2764\uFE0F on ok crisis over", sent.last())
        compose.onNodeWithText("ok crisis over").performTouchInput { longClick() }
        compose.onNodeWithText("Forward or share").assertExists()
        compose.onNodeWithText("Delete from Textris").assertExists()
    }
    @Test fun searchingAChatAndItsMenu() {
        val base = chat(Source.DISCORD, Route.APP_REPLY)
        val fancy = Message(50, "x", "Priya Raman", "**big** news, *really*: ||we won|| `gg` ~~gl~~", ago(0))
        compose.setContent { ParlorTheme { ChatScreen(base.copy(conversation = base.conversation.copy(nickname = "Pri"), messages = listOf(fancy) + base.messages), ChatActions(back = {}, find = { w -> base.messages.filter { w in it.text } })) } }
        compose.onNodeWithText("Pri").assertIsDisplayed()
        compose.onNodeWithText("big news, really: we won gg gl").assertExists()
        compose.onNodeWithContentDescription("Chat options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Nickname").assertExists()
        compose.onNodeWithText("Search this chat").performClick()
        compose.onNodeWithContentDescription("Search this chat").performTextInput("seating")
        compose.waitForIdle()
        save("chat-search")
        compose.onAllNodesWithText("Yes please, somewhere with outdoor seating").onLast().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Search this chat").assertDoesNotExist()
        compose.onNodeWithText("Yes please, somewhere with outdoor seating").assertIsDisplayed()
    }
    @Test fun discordFormatting() = shoot("discord-words") {
        val base = chat(Source.DISCORD, Route.APP_REPLY)
        ChatScreen(base.copy(messages = listOf(Message(50, "x", "Priya Raman", "**big** news, *really*: ||we won|| `gg` ~~gl~~", ago(0))) + base.messages), ChatActions(back = {}))
    }
    @Test fun inboxMarks() = shoot("inbox-marks") {
        InboxScreen(buildInbox(people.map { r -> r.copy(conversation = r.conversation.let { if (it.id == "7") it.copy(draft = "running la") else if (it.id == "6") it.copy(mutedUntil = Long.MAX_VALUE) else it }) }, "", false, enabled), InboxActions(newText = {}))
    }
    @Test fun groupTextsCanAlwaysBeAnswered() {
        val sent = mutableListOf<String>()
        val base = chat(Source.TEXTS, Route.MMS)
        compose.setContent { ParlorTheme { ChatScreen(base.copy(conversation = base.conversation.copy(isGroup = true, title = "Nora, Theo")), ChatActions(back = {}, send = { sent += it })) } }
        compose.onNodeWithContentDescription("Group message").performTextInput("on our way")
        save("group-text")
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitForIdle()
        org.junit.Assert.assertEquals(listOf("on our way"), sent)
    }
    private val book = everyone(
        listOf("Ada Okafor" to "0111", "Ben Castellano" to "0112", "Jules Moreau" to "0113", "Marcus Bell" to "0107", "Nora Whitfield" to "0101", "Priya Raman" to "0105", "Theo Marsh" to "0102")
            .map { (name, last) -> Person(name, "(555) 010-$last", "Mobile") } + Person("Nora Whitfield", "(555) 010-0121", "Work"),
        people.map { r -> r.conversation.copy(address = mapOf("1" to "5550100101", "4" to "5550100102", "7" to "5550100107", "8" to "5550100142")[r.conversation.id]) },
    )
    @Test fun startingAGroupText() {
        val started = mutableListOf<List<String>>()
        compose.setContent { ParlorTheme { NewMessageScreen(null, NewMessageActions(load = { book }, start = { started += it })) } }
        compose.onNodeWithText("Recent").assertIsDisplayed()
        save("new-message")
        compose.onNodeWithText("Ada Okafor").performClick()
        org.junit.Assert.assertEquals(listOf(listOf("(555) 010-0111")), started)
        started.clear()
        compose.onNodeWithText("New group text").performClick()
        compose.onAllNodesWithText("Theo Marsh").onFirst().performClick()
        compose.onNodeWithContentDescription("Add someone").performTextInput("whit")
        compose.waitForIdle()
        compose.onNodeWithText("Ada Okafor").assertDoesNotExist()
        compose.onNodeWithText("Mobile \u00B7 (555) 010-0101").performClick()
        compose.onNodeWithContentDescription("Add someone").performTextInput("5550100199")
        compose.onNodeWithText("Add (555) 010-0199").performClick()
        compose.waitForIdle()
        save("new-group")
        compose.onNodeWithContentDescription("Remove Theo Marsh").performClick()
        compose.onNodeWithText("Start group with 2").performClick()
        org.junit.Assert.assertEquals(listOf(listOf("(555) 010-0101", "5550100199")), started)
    }
    @Test fun textingANumber() {
        val started = mutableListOf<List<String>>()
        compose.setContent { ParlorTheme(false) { NewMessageScreen(null, NewMessageActions(load = { book }, start = { started += it })) } }
        compose.onNodeWithContentDescription("Name or number").performTextInput("555 010-0199")
        compose.onNodeWithText("Text (555) 010-0199").assertIsDisplayed()
        save("new-number")
        compose.onNodeWithContentDescription("Name or number").performImeAction()
        org.junit.Assert.assertEquals(listOf(listOf("5550100199")), started)
    }
    @Test fun sharingIntoAChat() {
        val picked = mutableListOf<String>()
        compose.setContent { ParlorTheme(false) { NewMessageScreen(Shared("Lantern has a new menu: example.com/menu"), NewMessageActions(load = { book }, start = {}, chat = { picked += it.name })) } }
        compose.waitForIdle()
        save("share-into")
        compose.onNodeWithText("Saturday raid").performClick()
        compose.onNodeWithContentDescription("Name or number").performTextInput("marc")
        compose.waitForIdle()
        // Their chat, and not a second time as a contact.
        compose.onAllNodesWithText("Marcus Bell").assertCountEquals(1)
        compose.onNodeWithText("Marcus Bell").performClick()
        org.junit.Assert.assertEquals(listOf("Saturday raid", "Marcus Bell"), picked)
    }
    @Test fun aNewEmptyChatCanBeWrittenIn() {
        val sent = mutableListOf<String>()
        compose.setContent { ParlorTheme { ChatScreen(ChatState(Conversation("x", Source.TEXTS, "Nora Whitfield, Theo Marsh", true, smsThreadId = 3, draft = "hello you two"), emptyList(), Route.MMS), ChatActions(back = {}, send = { sent += it })) } }
        save("new-empty")
        compose.onNodeWithContentDescription("Send").performClick()
        org.junit.Assert.assertEquals(listOf("hello you two"), sent)
    }
    @Test fun welcome() = shoot("welcome") { SetupScreen(SetupState(true, true, false, enabled, false), SetupActions()) }

    @Test fun blocksInbox() = shoot("theme-blocks", dark = false, theme = GameTheme.BLOCKS) { Inbox() }
    @Test fun blocksChat() = shoot("theme-blocks-chat", dark = false, theme = GameTheme.BLOCKS) { ChatScreen(chat(Source.DISCORD, Route.APP_REPLY), ChatActions(back = {})) }
    @Test fun mazeInbox() = shoot("theme-maze", dark = true, theme = GameTheme.MAZE) { Inbox() }
    @Test fun mazeChat() = shoot("theme-maze-chat", dark = true, theme = GameTheme.MAZE) { ChatScreen(chat(Source.DISCORD, Route.APP_REPLY), ChatActions(back = {})) }
    @Test fun raidInbox() = shoot("theme-raid", dark = true, theme = GameTheme.RAID) { Inbox() }
    @Test fun raidChat() = shoot("theme-raid-chat", dark = true, theme = GameTheme.RAID) { ChatScreen(chat(Source.DISCORD, Route.APP_REPLY), ChatActions(back = {})) }
    @Test fun handheldInbox() = shoot("theme-handheld", dark = false, theme = GameTheme.HANDHELD) { Inbox() }
    @Test fun handheldChat() = shoot("theme-handheld-chat", dark = false, theme = GameTheme.HANDHELD) { ChatScreen(chat(Source.DISCORD, Route.APP_REPLY), ChatActions(back = {})) }
    @Test fun questInbox() = shoot("theme-quest", dark = true, theme = GameTheme.QUEST) { Inbox() }
    @Test fun questChat() = shoot("theme-quest-chat", dark = true, theme = GameTheme.QUEST) { ChatScreen(chat(Source.DISCORD, Route.APP_REPLY), ChatActions(back = {})) }
    @Config(qualifiers = "w400dp-h3400dp-xhdpi")
    @Test fun settings() = shoot("settings", dark = false) {
        SetupScreen(SetupState(false, true, true, enabled, false, alertsAllowed = true, history = ImportState.Done(38, 21406, 0, true, false)), SetupActions())
    }
    @Config(qualifiers = "w800dp-h890dp-xhdpi")
    @Test fun settingsUnfolded() = shoot("settings-unfolded", dark = false) { SetupScreen(SetupState(false, true, true, enabled, false), SetupActions()) }

    private fun server(d: DiscordState) = @androidx.compose.runtime.Composable {
        Box(Modifier.background(LocalRoom.current.ground).padding(20.dp).fillMaxSize()) { DiscordSetup(d, DiscordActions()) }
    }
    @Test fun discordReactions() = shoot("discord-reactions") {
        fun m(id: Long, text: String, tallies: String?, mine: Boolean = false) = Message(id, "x", if (mine) null else "Ozzie", text, ago(id.toInt()), mine, if (mine) Delivery.SENT else Delivery.RECEIVED, providerKey = "file:discord:$id", reactions = tallies)
        ChatScreen(
            ChatState(Conversation("x", Source.DISCORD, "#general", isGroup = true, channel = "9", lastAt = now), listOf(m(1, "on my way", "1 \uD83D\uDE02", true), m(2, "raid at 8?", "3+ \uD83D\uDD25\n2 :pog:55\n1 \u2764\uFE0F")), Route.APP_REPLY),
            ChatActions(back = {}, inDiscord = {}, botReacts = true),
        )
    }
    @Test fun discordNew() = shoot("discord-new") { server(DiscordState())() }
    @Test fun discordInvite() = shoot("discord-invite") { server(DiscordState(connected = true, invite = "x"))() }
    @Test fun discordOn() = shoot("discord-on") {
        server(DiscordState(connected = true, invite = "x", server = "5" to "Arcade", live = true, canRead = false, rooms = listOf(Room("1", "#general"), Room("2", "#memes", on = false), Room("3", "#staff", open = false))))()
    }

    @Config(qualifiers = "w840dp-h720dp-xhdpi")
    @Test fun unfolded() = shoot("unfolded") {
        Row {
            Box(Modifier.width(380.dp).fillMaxHeight()) { InboxScreen(buildInbox(people, "", false, enabled), InboxActions(newText = {}), "5") }
            Box(Modifier.weight(1f)) { ChatScreen(chat(Source.MESSENGER, Route.APP_REPLY), ChatActions()) }
        }
    }
}
