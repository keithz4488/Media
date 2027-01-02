package com.kzaller.parlor.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.kzaller.parlor.data.Replies
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Scheduled
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.Stage
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

class LaterActions(
    val add: (String, Long) -> Unit = { _, _ -> },
    val change: (Long, String, Long) -> Unit = { _, _, _ -> },
    val cancel: (Long) -> Unit = {},
    val sendNow: (Scheduled) -> Unit = {},
)

/** Times worth one tap, soonest first. */
internal fun quickTimes(now: ZonedDateTime): List<Pair<String, ZonedDateTime>> {
    val evening = now.with(LocalTime.of(18, 0))
    val tomorrow = now.toLocalDate().plusDays(1)
    return listOfNotNull(
        "In an hour" to now.plusHours(1).truncatedTo(ChronoUnit.MINUTES),
        ("This evening" to evening).takeIf { now.plusMinutes(90) < evening },
        "Tomorrow morning" to tomorrow.atTime(9, 0).atZone(now.zone),
        "Tomorrow evening" to tomorrow.atTime(18, 0).atZone(now.zone),
    )
}

/** "9:00 AM tomorrow" */
internal fun whenWords(context: Context, at: Long, now: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    fun day(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
    val time = clock(context, at)
    return when (ChronoUnit.DAYS.between(day(now), day(at))) {
        0L -> "$time today"
        1L -> "$time tomorrow"
        -1L -> "$time yesterday"
        else -> "$time, " + DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEMMMd"), at)
    }
}

/** Held Send: when should it go? */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LaterSheet(source: Source, route: Route, onClose: () -> Unit, onPick: (Long) -> Unit) {
    val room = LocalRoom.current
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    val times = remember { quickTimes(ZonedDateTime.now()) }
    if (picking) WhenDialog(System.currentTimeMillis() + 60 * 60_000L, { picking = false }) { onPick(it) }
    else ModalBottomSheet(onClose, containerColor = room.ground) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Send later", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
            for ((name, at) in times) Choice(Icons.Rounded.Schedule, name, "Around ${whenWords(context, at.toInstant().toEpochMilli())}") { onPick(at.toInstant().toEpochMilli()) }
            Choice(Icons.Rounded.CalendarMonth, "Pick a day and time", null) { picking = true }
            Text(honestly(source, route, remember { NotificationManagerCompat.from(context).areNotificationsEnabled() }), Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet)
        }
    }
}

/** What can be promised, and what cannot. */
private fun honestly(source: Source, route: Route, alerts: Boolean) = buildString {
    append("Android sends it close to the time you pick, usually within ten minutes, but it can take up to an hour while the phone is lying unused.")
    if (source != Source.TEXTS || route == Route.APP_REPLY || route == Route.HAND_OVER) {
        append(" ${if (source == Source.TEXTS) "This chat" else "A ${source.label} chat"} can only be answered while its last notification is still there. If it is gone by then, ")
        append(if (alerts) "Textris tells you instead." else "the message waits here, unsent. Allow Textris to show notifications and it will tell you.")
    }
}

@Composable
private fun Choice(icon: ImageVector, name: String, below: String?, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onPick).heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = LocalRoom.current.quiet)
        Column(Modifier.padding(start = 18.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            if (below != null) Text(below, style = MaterialTheme.typography.bodySmall, color = LocalRoom.current.quiet)
        }
    }
}

/** A day, then a time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhenDialog(start: Long, onClose: () -> Unit, onPick: (Long) -> Unit) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val from = remember { Instant.ofEpochMilli(maxOf(start, System.currentTimeMillis())).atZone(zone) }
    val today = remember { LocalDate.now(zone) }
    // The picker counts days in UTC whatever the phone's time zone is.
    fun day(utc: Long) = Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate()
    val date = rememberDatePickerState(
        from.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = remember { object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = day(utcTimeMillis) >= today
            override fun isSelectableYear(year: Int) = year in today.year..today.year + 1
        } },
    )
    val time = rememberTimePickerState(from.hour, from.minute, DateFormat.is24HourFormat(context))
    var onTime by remember { mutableStateOf(false) }
    if (!onTime) DatePickerDialog(
        onClose, { TextButton({ onTime = true }, enabled = date.selectedDateMillis != null) { Text("Next") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } },
    ) { DatePicker(date, Modifier.verticalScroll(rememberScrollState())) }
    else {
        val at = day(date.selectedDateMillis!!).atTime(time.hour, time.minute).atZone(zone).toInstant().toEpochMilli()
        val ahead = at > System.currentTimeMillis()
        AlertDialog(
            onClose, { TextButton({ onPick(at) }, enabled = ahead) { Text("Set") } }, dismissButton = { TextButton({ onTime = false }) { Text("Back") } },
            title = { Text(if (ahead) "Around ${whenWords(context, at)}" else "That has already passed") },
            text = { Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) { TimePicker(time) } },
        )
    }
}

/** What is still to go out, below the newest message. Outlined rather than filled, since nobody has it yet. */
@Composable
internal fun ScheduledList(all: List<Scheduled>, source: Source, route: Route, actions: LaterActions) {
    var editing by remember { mutableStateOf<Scheduled?>(null) }
    // Newest last, like everything else in a chat.
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) { for (s in all.reversed()) Waiting(s, source, route, actions) { editing = s } }
    editing?.let { s -> EditScheduled(s, { editing = null }) { text, at -> actions.change(s.id, text, at); editing = null } }
}

@Composable
private fun Waiting(s: Scheduled, source: Source, route: Route, actions: LaterActions, onEdit: () -> Unit) {
    val room = LocalRoom.current
    val lamp = room.lamp(source)
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val shape = gameShape(3, 3, 3, 3)
    val stuck = s.stage == Stage.MISSED || s.stage == Stage.UNSURE
    Box(Modifier.padding(start = 52.dp, top = 12.dp)) {
        Column(
            Modifier.widthIn(max = 440.dp).clip(shape).border(1.5.dp, if (stuck) room.danger else lamp.light, shape)
                .clickable(s.stage != Stage.SENDING, onClickLabel = "Change or cancel", role = Role.Button) { menu = true }.padding(horizontal = 15.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (stuck) Icons.Rounded.ErrorOutline else Icons.Rounded.Schedule, null, Modifier.size(16.dp), tint = if (stuck) room.danger else lamp.light)
                Text(
                    when (s.stage) {
                        Stage.WAITING -> "Scheduled, around ${whenWords(context, s.at)}"
                        Stage.SENDING -> "Sending\u2026"
                        Stage.MISSED -> "Not sent at ${whenWords(context, s.at)}"
                        Stage.UNSURE -> "May not have been sent"
                    },
                    Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = if (stuck) room.danger else lamp.light,
                )
            }
            Text(Replies.read(s.text)?.text ?: s.text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, color = room.ink)
            if (stuck) Text(
                if (s.stage == Stage.UNSURE) "Textris was stopped while sending it. Check in ${appName(source)}, then tap." else "Tap to send it now or pick another time.",
                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = room.quiet,
            )
        }
        DropdownMenu(menu, { menu = false }, shape = gameShape(3, 4.dp), containerColor = room.ground, border = BorderStroke(1.dp, room.line)) {
            DropdownMenuItem({ Text(if (route == Route.HAND_OVER) "Finish in ${appName(source)}" else "Send now") }, { menu = false; actions.sendNow(s) })
            DropdownMenuItem({ Text("Edit") }, { menu = false; onEdit() })
            DropdownMenuItem({ Text("Cancel message") }, { menu = false; actions.cancel(s.id) })
        }
    }
}

@Composable
private fun EditScheduled(s: Scheduled, onClose: () -> Unit, onSave: (String, Long) -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(s.text) }
    // A time that has passed is no use any more.
    var at by remember { mutableLongStateOf(if (s.at > System.currentTimeMillis()) s.at else System.currentTimeMillis() + 60 * 60_000L) }
    var picking by remember { mutableStateOf(false) }
    if (picking) WhenDialog(at, { picking = false }) { at = it; picking = false }
    else AlertDialog(
        onClose, { TextButton({ onSave(text, at) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Close") } }, title = { Text("Scheduled message") },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), maxLines = 6)
                TextButton({ picking = true }, Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp))
                    Text("Around ${whenWords(context, at)}", Modifier.padding(start = 8.dp))
                }
            }
        },
    )
}
