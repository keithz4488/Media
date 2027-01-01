package com.kzaller.parlor.ui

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
import com.kzaller.parlor.data.Source

data class SetupState(
    val welcome: Boolean,
    val textsAllowed: Boolean,
    val notificationsAllowed: Boolean,
    val sources: Set<Source>,
    val clearOriginals: Boolean,
)

class SetupActions(
    val done: () -> Unit = {},
    val allowTexts: () -> Unit = {},
    val allowNotifications: () -> Unit = {},
    val appInfo: () -> Unit = {},
    val setSource: (Source, Boolean) -> Unit = { _, _ -> },
    val setClearOriginals: (Boolean) -> Unit = {},
    val forget: () -> Unit = {},
)

/** First run and Settings are the same page, so what you set up is always where you left it. */
@Composable
fun SetupScreen(state: SetupState, actions: SetupActions) {
    val room = LocalRoom.current
    var confirmForget by remember { mutableStateOf(false) }
    val name = stringResource(R.string.app_name)
    Banded(
        room.band(null),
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
                    "$name gathers your texts, Messenger and Discord into one inbox. It has no internet access, so your messages stay on this phone.",
                    Modifier.padding(top = 24.dp), style = MaterialTheme.typography.bodyLarge, color = room.quiet,
                )

                Section("Connect")
                Access("Texts and contacts", "Reads your text history, and sends replies as normal texts.", state.textsAllowed, actions.allowTexts)
                Access("Notification access", "How Messenger, Discord, Teams and RCS chats get here, and how replies go back.", state.notificationsAllowed, actions.allowNotifications)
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
                    Section("Behaviour")
                    Toggle(
                        "Clear the original notification", "When you read a chat here. Replying may stop working sooner for cleared chats.",
                        state.clearOriginals, null, actions.setClearOriginals,
                    )
                    Section("Storage")
                    Text(
                        "Clear saved messages",
                        Modifier.fillMaxWidth().clip(PixelShape(2, 4.dp)).clickable { confirmForget = true }.padding(vertical = 16.dp),
                        style = MaterialTheme.typography.titleMedium, color = room.danger,
                    )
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
private fun Pill(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val lamp = LocalRoom.current.home
    Box(
        modifier.heightIn(min = 48.dp).clip(PixelShape(2, 4.dp)).background(lamp.bubble).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = lamp.onBubble) }
}

@Composable
private fun Toggle(title: String, body: String?, on: Boolean, source: Source?, onChange: (Boolean) -> Unit) {
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    Row(
        Modifier.fillMaxWidth().clip(PixelShape(2, 4.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (source != null) Box(Modifier.padding(end = 14.dp).size(36.dp).background(lamp.bubble, PixelShape(2, across = 12)), contentAlignment = Alignment.Center) {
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
