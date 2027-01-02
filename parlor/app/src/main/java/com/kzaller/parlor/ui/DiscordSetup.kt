package com.kzaller.parlor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kzaller.parlor.data.DiscordState

class DiscordActions(
    val connect: (String) -> Unit = {},
    val disconnect: () -> Unit = {},
    val check: () -> Unit = {},
    val choose: (String) -> Unit = {},
    val setRoom: (String, Boolean) -> Unit = { _, _ -> },
    val setRooms: (Boolean) -> Unit = {},
    val setOnly: (Boolean) -> Unit = {},
    /** Opens a web page. */
    val open: (String) -> Unit = {},
)

private const val PORTAL = "https://discord.com/developers/applications"
private const val FEW = 6

@Composable
internal fun DiscordSetup(state: DiscordState, actions: DiscordActions) {
    val room = LocalRoom.current
    @Composable fun quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = room.quiet)
    @Composable fun link(text: String, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(vertical = 12.dp)) { Text(text) }
    Column {
        state.problem?.let { Text(it, Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = room.danger) }
        if (state.busy) Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            Text("Talking to Discord…", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleMedium)
        }
        val server = state.server
        if (!state.connected) {
            if (state.busy) return@Column
            // Not saved anywhere by Android, unlike most fields: this is a password.
            var token by remember { mutableStateOf("") }
            quiet(
                "Shows one server's channels here, with their history, pictures, edits and reactions. It works through a bot of your own that reads, and adds reactions for you. What you send still comes from you.\n\n" +
                    "1. Make a bot on Discord's developer page.\n2. On its Bot page, turn on Message Content Intent.\n3. Tap Reset Token there, copy the token, and paste it here. Never share it with anyone.",
            )
            link("Open Discord's developer page") { actions.open(PORTAL) }
            OutlinedTextField(
                token, { token = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp), label = { Text("Bot token") }, singleLine = true, shape = gameShape(2, 4.dp),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            Pill("Connect") { if (token.isNotBlank()) { actions.connect(token); token = "" } }
            return@Column
        }
        if (!state.canRead) {
            Text("Messages are coming through blank.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, color = room.danger)
            quiet("On Discord's developer page, open your bot's Bot page, turn on Message Content Intent and save. Then check again.")
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                link("Open the page") { actions.open(PORTAL) }
                link("Check again", actions.check)
            }
        }
        if (server == null && !state.busy && state.invite != null) {
            if (state.servers.isEmpty()) {
                quiet("Your bot works. Now add it to your server, then come back here. You need to be allowed to manage that server.", Modifier.padding(bottom = 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Pill("Add to a server") { actions.open(state.invite) }
                    link("Check again", actions.check)
                }
            } else {
                quiet("Your bot is in more than one server. Which one do you want here?")
                for ((id, name) in state.servers) link(name) { actions.choose(id) }
            }
        } else if (server == null && !state.busy) link("Check again", actions.check)
        if (server != null) {
            Text(server.second, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
            quiet(if (state.live) "Connected. New messages show up as they are written." else "Connects when $APP is open.")
            if (!state.canReact && state.invite != null && !state.busy) {
                quiet("To react from here, your bot needs one more permission: Add Reactions. Approve it on Discord's page, then come back.", Modifier.padding(top = 10.dp, bottom = 10.dp))
                Pill("Turn on reactions") { actions.open(state.invite) }
            } else if (state.canReact) quiet("Your reactions show under your bot's name. Give it your name and picture on its Bot page, and friends will know it is you.", Modifier.padding(top = 6.dp))
            Toggle("Only show this server", "Leaves your other servers and direct messages out of $APP. Discord still alerts you to them itself.", state.only, null, actions.setOnly)
            val on = state.rooms.count { it.on }
            if (state.rooms.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Channels, $on of ${state.rooms.size} on", style = MaterialTheme.typography.titleMedium)
                link(if (on > 0) "Switch all off" else "Switch all on") { actions.setRooms(on == 0) }
            }
            val many = state.rooms.size > FEW + 2
            var all by rememberSaveable { mutableStateOf(false) }
            for (r in if (many && !all) state.rooms.take(FEW) else state.rooms) Toggle(
                r.name, if (r.open) null else "Your bot is not allowed in this one. Give it a role that is, in Discord's channel settings.", r.on, null,
            ) { actions.setRoom(r.id, it) }
            if (many) link(if (all) "Show fewer channels" else "Show all ${state.rooms.size} channels") { all = !all }
        }
        link("Disconnect", actions.disconnect)
    }
}

private const val APP = "Textris"
