package com.kzaller.parlor.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import com.kzaller.parlor.data.GameTheme
import com.kzaller.parlor.data.ImportState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kzaller.parlor.R
import com.kzaller.parlor.data.DiscordState
import com.kzaller.parlor.data.Source

data class SetupState(
    val welcome: Boolean,
    val textsAllowed: Boolean,
    val notificationsAllowed: Boolean,
    val sources: Set<Source>,
    val clearOriginals: Boolean,
    val theme: GameTheme = GameTheme.VAPOR,
    val alertsAllowed: Boolean = false,
    val alerts: Boolean = true,
    val hideOriginals: Boolean = false,
    val history: ImportState = ImportState.Idle,
    val extras: Boolean = true,
    val discord: DiscordState = DiscordState(),
)

class SetupActions(
    val done: () -> Unit = {},
    val allowTexts: () -> Unit = {},
    val allowNotifications: () -> Unit = {},
    val appInfo: () -> Unit = {},
    val setSource: (Source, Boolean) -> Unit = { _, _ -> },
    val setClearOriginals: (Boolean) -> Unit = {},
    val forget: () -> Unit = {},
    val setTheme: (GameTheme) -> Unit = {},
    val allowAlerts: () -> Unit = {},
    val setAlerts: (Boolean) -> Unit = {},
    val setHideOriginals: (Boolean) -> Unit = {},
    val setExtras: (Boolean) -> Unit = {},
    val testAlert: () -> Unit = {},
    /** Android's page about the Android Auto app. */
    val autoInfo: () -> Unit = {},
    val pickHistory: () -> Unit = {},
    val discord: DiscordActions = DiscordActions(),
    val dismissHistory: () -> Unit = {},
)

/** First run and Settings are the same page, so what you set up is always where you left it. */
@Composable
fun SetupScreen(state: SetupState, actions: SetupActions) {
    val room = LocalRoom.current
    var confirmForget by remember { mutableStateOf(false) }
    val name = stringResource(R.string.app_name)
    Banded(
        room.band(null),
        // Clear of the words on the welcome page.
        sunAt = if (state.welcome) 0.88f else 0.72f,
        header = {
            if (state.welcome) Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 32.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                BlockBubble(104.dp)
                Column(Modifier.padding(start = 20.dp)) {
                    Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                    Text("All your chats, neatly stacked", style = MaterialTheme.typography.titleMedium)
                }
            } else Row(Modifier.padding(start = 6.dp, end = 20.dp, top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(actions.done) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Settings", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
            }
        },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 20.dp)) {
                if (state.welcome) Text(
                    "$name gathers your texts, Messenger and Discord into one inbox. Your messages stay on this phone: it only ever goes online to read from Discord, if you set that up.",
                    Modifier.padding(top = 24.dp), style = MaterialTheme.typography.bodyLarge, color = room.quiet,
                )

                if (!state.welcome) {
                    Section("Game theme")
                    ThemePicker(state.theme, actions.setTheme)
                }

                Section("Connect")
                Access("Texts and contacts", "Reads your text history, and sends replies as normal texts.", state.textsAllowed, actions.allowTexts)
                Access("Notification access", "How Messenger, Discord, Teams and RCS chats get here, and how replies go back.", state.notificationsAllowed, actions.allowNotifications)
                Access("Alerts from $name", "Optional. Lets $name tell you about new messages itself, with a reply box. Your other apps already do.", state.alertsAllowed, actions.allowAlerts)
                if (!state.textsAllowed || !state.notificationsAllowed) Column(Modifier.padding(top = 10.dp)) {
                    Text("Blocked or greyed out?", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Android locks these for apps from outside the Play Store. To unlock them:\n" +
                            "1. Tap Allow above once, and close the warning.\n" +
                            "2. Tap Open App info below.\n" +
                            "3. Tap the three dots in the top corner, then Allow restricted settings.\n" +
                            "4. Come back here and tap Allow again.",
                        Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = room.quiet,
                    )
                    TextButton(actions.appInfo, contentPadding = PaddingValues(vertical = 12.dp)) { Text("Open App info") }
                }

                Section("Show messages from")
                for (s in Source.entries) Toggle(s.label, null, s in state.sources, s) { actions.setSource(s, it) }

                if (!state.welcome) {
                    Section("Your Discord server")
                    DiscordSetup(state.discord, actions.discord)
                    Section("Older messages")
                    History(state.history, actions)
                    Section("Alerts")
                    Toggle("Alert me from $name", if (state.alertsAllowed) null else "Needs \"Alerts from $name\" allowed above.", state.alerts && state.alertsAllowed, null) {
                        if (state.alertsAllowed) actions.setAlerts(it) else actions.allowAlerts()
                    }
                    if (state.alerts && state.alertsAllowed) Toggle(
                        "Hide the original alert", "So each message shows once. To stop double sounds, set the other app's alerts to Silent. Do not turn them off, or $name stops getting its messages.",
                        state.hideOriginals, null, actions.setHideOriginals,
                    )
                    Section("In the car")
                    Text(
                        "Android Auto can show $name's alerts, read them out and take your answer by voice. " + (if (state.alerts && state.alertsAllowed) "" else "Switch on \"Alert me from $name\" above first. ") +
                            "It ignores apps from outside the Play Store until you tell it not to, once:\n" +
                            "1. Open Android Auto's settings: on a Samsung, in Settings > Connected devices.\n" +
                            "2. At the bottom, tap Version, then tap Version and permission info 10 times. Say OK to developer settings.\n" +
                            "3. Tap the three dots at the top, then Developer settings, and switch on Unknown sources.\n" +
                            "4. Unplug and reconnect the car, and send a test while parked.",
                        style = MaterialTheme.typography.bodyMedium, color = room.quiet,
                    )
                    TextButton(actions.autoInfo, contentPadding = PaddingValues(vertical = 12.dp)) { Text("Open Android Auto's app info") }
                    Pill("Send a test alert", onClick = if (state.alerts && state.alertsAllowed) actions.testAlert else actions.allowAlerts)
                    Section("Reading")
                    Toggle(
                        "Clear the original notification", "When you read a chat here. Replying may stop working sooner for cleared chats.",
                        state.clearOriginals, null, actions.setClearOriginals,
                    )
                    Section("Fun")
                    Toggle("Playful extras", "Confetti for certain words, hopping letters and a few secrets.", state.extras, null, actions.setExtras)
                    Section("Storage")
                    Text(
                        "Clear saved messages",
                        Modifier.fillMaxWidth().clip(gameShape(2, 4.dp)).clickable { confirmForget = true }.padding(vertical = 16.dp),
                        style = MaterialTheme.typography.titleMedium, color = room.danger,
                    )
                    // The release's number; each one's version code is one more.
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val build = remember { runCatching { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)) - 1 }.getOrDefault(0) }
                    if (build > 0) Text("$name build $build", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = room.quiet)
                } else {
                    Spacer(Modifier.height(28.dp))
                    Pill("Press start", Modifier.fillMaxWidth(), actions.done)
                }
            }
        }
    }
    if (confirmForget) AlertDialog(
        onDismissRequest = { confirmForget = false },
        title = { Text("Clear saved messages?") },
        text = { Text("Messenger, Discord and Teams history kept in $name is deleted for good, along with favorites. Texts are copied in again from your phone. Nothing changes in the original apps.") },
        confirmButton = { TextButton({ confirmForget = false; actions.forget() }) { Text("Clear messages", color = room.danger) } },
        dismissButton = { TextButton({ confirmForget = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Section(title: String) =
    Text(title, Modifier.padding(top = 30.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)

@Composable
private fun Access(title: String, body: String, allowed: Boolean, onAllow: () -> Unit) {
    val room = LocalRoom.current
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = room.quiet)
        }
        if (allowed) Icon(Icons.Rounded.CheckCircle, "Allowed", Modifier.padding(end = 12.dp).size(28.dp), tint = room.home.light)
        else Pill("Allow", onClick = onAllow)
    }
}

@Composable
internal fun Pill(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val lamp = LocalRoom.current.home
    Box(
        modifier.heightIn(min = 48.dp).clip(gameShape(2, 4.dp)).background(lamp.bubble).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = lamp.onBubble) }
}

@Composable
internal fun Toggle(title: String, body: String?, on: Boolean, source: Source?, onChange: (Boolean) -> Unit) {
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    Row(
        Modifier.fillMaxWidth().clip(gameShape(2, 4.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (source != null) Box(Modifier.padding(end = 14.dp).size(36.dp).background(lamp.bubble, gameShape(2, across = 12)), contentAlignment = Alignment.Center) {
            Icon(painterResource(source.mark), null, Modifier.size(19.dp), tint = lamp.onBubble)
        }
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = room.quiet)
        }
        Switch(
            on, null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = lamp.bubble, checkedThumbColor = lamp.onBubble,
                uncheckedTrackColor = room.raised, uncheckedThumbColor = room.quiet, uncheckedBorderColor = room.quiet,
            ),
        )
    }
}

private const val FIRST_THEMES = 6

@Composable
private fun ThemePicker(current: GameTheme, onPick: (GameTheme) -> Unit) {
    val outer = LocalRoom.current
    var all by rememberSaveable { mutableStateOf(current.ordinal >= FIRST_THEMES) }
    BoxWithConstraints(Modifier.padding(top = 6.dp).selectableGroup()) {
        val columns = if (maxWidth >= 440.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (line in GameTheme.entries.take(if (all) GameTheme.entries.size else FIRST_THEMES).chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (t in line) Column(Modifier.weight(1f).selectable(t == current, role = Role.RadioButton) { onPick(t) }) {
                    // Each one drawn in its own style.
                    ParlorTheme(outer.dark, t) {
                        val room = LocalRoom.current
                        val band = room.band(null)
                        val shape = gameShape(3, 4.dp)
                        Column(
                            Modifier.fillMaxWidth().border(if (t == current) 3.dp else 1.dp, if (t == current) outer.home.light else outer.line, shape)
                                .padding(if (t == current) 5.dp else 1.dp).clip(shape).background(room.ground),
                        ) {
                            Box(Modifier.fillMaxWidth().height(58.dp).background(band.fill), contentAlignment = Alignment.CenterStart) {
                                BandArt(band, Modifier.matchParentSize(), 0.80f)
                                Text(stringResource(R.string.app_name), Modifier.padding(start = 12.dp, bottom = 4.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.headlineSmall, color = band.ink, maxLines = 1)
                            }
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(64.dp, 16.dp).background(room.raised, gameShape(2, 2.dp)))
                                Box(Modifier.align(Alignment.End).size(52.dp, 16.dp).background(room.lamp(Source.TEXTS).bubble, gameShape(2, 2.dp)))
                                Box(Modifier.align(Alignment.End).size(76.dp, 16.dp).background(room.lamp(Source.DISCORD).bubble, gameShape(2, 2.dp)))
                            }
                        }
                    }
                    Text(t.label, Modifier.padding(top = 6.dp, start = 2.dp), style = MaterialTheme.typography.labelLarge, color = if (t == current) outer.home.light else outer.ink)
                    Text(t.year?.toString() ?: "The default", Modifier.padding(start = 2.dp), style = MaterialTheme.typography.bodySmall, color = outer.quiet)
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
            TextButton({ all = !all }, contentPadding = PaddingValues(vertical = 12.dp)) {
                Text(if (all) "Show fewer themes" else "Show all ${GameTheme.entries.size} themes, up to ${GameTheme.entries.last().year}")
            }
        }
    }
}

@Composable
private fun History(state: ImportState, actions: SetupActions) {
    val room = LocalRoom.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val name = stringResource(R.string.app_name)
    @Composable fun quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = room.quiet)
    Column {
        quiet("Messenger and Discord only hand over past chats as a file you request from them. Get the file, then choose it here. It stays on this phone.")
        for ((title, steps) in historySteps) {
            val on = open == title
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { open = if (on) null else title }.semantics { stateDescription = if (on) "Expanded" else "Collapsed" }.padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(if (on) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            if (on) SelectionContainer { quiet(steps, Modifier.padding(bottom = 10.dp)) }
        }
        when (state) {
            is ImportState.Running -> Row(Modifier.padding(vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Text(if (state.messages == 0) "Reading the file…" else "Brought in ${"%,d".format(state.messages)} messages so far", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleMedium)
            }
            else -> {
                val result = when (state) {
                    is ImportState.Done -> buildString {
                        append(if (state.messages == 0) "Nothing new in there; you already have it all." else "Brought in ${"%,d".format(state.messages)} messages from ${"%,d".format(state.chats)} chats.")
                        if (state.oneSided) append(" Discord's own file only holds what you wrote, so those chats are one-sided.")
                        if (state.unknownMe) append(" Some chats were left out because $name could not tell which person is you. Include at least one one-to-one chat and try again.")
                        if (state.skipped > 0) append(" ${state.skipped} damaged files were skipped.")
                    }
                    is ImportState.Failed -> state.why
                    else -> null
                }
                if (result != null) Row(
                    Modifier.padding(vertical = 10.dp).fillMaxWidth().background(room.raised, gameShape(3, 4.dp)).padding(start = 16.dp, top = 4.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(result, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = if (state is ImportState.Failed) room.danger else room.ink)
                    IconButton(actions.dismissHistory) { Icon(Icons.Rounded.Close, "Dismiss") }
                }
                Pill("Choose files", Modifier.padding(top = 6.dp), actions.pickHistory)
            }
        }
    }
}
