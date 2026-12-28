package com.xaytag.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xaytag.app.BuildConfig
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.Contacts
import com.xaytag.app.data.plural

private enum class Pref { START, WEEK, COUNTRY, TIMED, DAY, TRASH }

private fun ago(time: Long): String {
    val m = ((System.currentTimeMillis() - time) / 60_000).toInt()
    return when { m < 1 -> "just now"; m < 60 -> "${plural(m, "minute")} ago"; m < 1440 -> "${plural(m / 60, "hour")} ago"; else -> "${plural(m / 1440, "day")} ago" }
}

@Composable
fun SettingsScreen(model: CalendarModel) {
    val store = model.store
    val colors = MaterialTheme.colorScheme
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) store.chooseBackup(it) }
    val context = LocalContext.current
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) store.readContacts(true) else model.message = Message("Allow contacts in Android's app settings first") }
    var password by remember { mutableStateOf(false) }
    var noPassword by remember { mutableStateOf(false) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) model.import(it) }
    var pick by remember { mutableStateOf<Pref?>(null) }
    var stop by remember { mutableStateOf(false) }
    fun open(launch: () -> Unit) = try { launch() } catch (_: ActivityNotFoundException) { model.message = Message("Android's file picker is not available") }
    val views = listOf("last" to "Last used") + View.entries.map { it.id to it.label }
    val none = -1 to "None"
    val timed = listOf(none) + REMIND_TIMED.map { it to remindName(it, false) }
    val daily = listOf(none) + REMIND_DAY.map { it to remindName(it, true) }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Settings", null, model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 80.dp)) {
            item { SectionTitle("Appearance") }
            item {
                Card {
                    Line(R.drawable.month, "Start view", views.first { it.first == store.startView }.second, onClick = { pick = Pref.START })
                    Line(null, "Week starts on", if (store.weekStart == 7) "Sunday" else "Monday", onClick = { pick = Pref.WEEK })
                    Line(null, "Color accents", "Colored strokes for each calendar. Turn off to keep everything grey.", Modifier.toggleable(store.accents, role = Role.Switch, onValueChange = store::showAccents)) { Switch(store.accents, null, Modifier.padding(start = 12.dp)) }
                    val icon = rememberAppIcon("com.xaytag.app.MainActivity", "com.xaytag.app.Icon")
                    var now by remember { mutableStateOf(icon.current) }
                    IconPicker("App icon", R.drawable.ic_fg, icon, now) { now = it }
                }
            }
            item { SectionTitle("Content") }
            item {
                Card {
                    Line(R.drawable.agenda, "Calendars", "Names, colors, and switches for tasks, birthdays, holidays and weekly hours", onClick = { model.open(Screen.Calendars) })
                    if (store.free.timetable) Line(R.drawable.day, "Weekly hours", "Fixed hours for work or school, with breaks", onClick = { model.open(Screen.Timetable) })
                    val contacts = { on: Boolean -> if (!on || Contacts.allowed(context)) store.readContacts(on) else askContacts.launch(Manifest.permission.READ_CONTACTS) }
                    Line(R.drawable.cake, "Birthdays from contacts", if (store.useContacts && Contacts.allowed(context)) "${plural(store.contacts.size, "birthday")} found. Only read, never copied." else "Off", Modifier.toggleable(store.useContacts, role = Role.Switch, onValueChange = contacts)) { Switch(store.useContacts, null, Modifier.padding(start = 12.dp)) }
                    Line(R.drawable.flag, "Holidays", COUNTRIES.firstOrNull { it.first == store.country }?.second ?: "Off", onClick = { pick = Pref.COUNTRY })
                    if (store.holidayChanges.isNotEmpty()) Line(null, "Reset changed holidays", "${plural(store.holidayChanges.size, "holiday")} moved or hidden", onClick = {
                        val before = store.holidayChanges
                        store.saveHolidays(emptyMap())
                        model.message = Message("Reset") { store.saveHolidays(before) }
                    })
                }
            }
            item { SectionTitle("Reminders for new entries") }
            item {
                Card {
                    Line(R.drawable.bell, "With time", timed.firstOrNull { it.first == store.remindTimed }?.second, onClick = { pick = Pref.TIMED })
                    Line(null, "All day", daily.firstOrNull { it.first == store.remindDay }?.second, onClick = { pick = Pref.DAY })
                }
            }
            item { SectionTitle("Quick settings tiles") }
            item { TileList { model.message = Message(it) } }
            item { SectionTitle("Backup") }
            item {
                Card {
                    val status = when {
                        store.backupFolder == null -> "Off. Your calendar is only on this phone."
                        store.backupError != null -> "Problem: ${store.backupError}"
                        store.backingUp -> "Saving…"
                        else -> "${store.backupFolder!!.lastPathSegment?.substringAfter(':').orEmpty().ifEmpty { "Chosen folder" }}. " + if (store.lastBackup > 0) "Last backup ${ago(store.lastBackup)}" else "Not saved yet"
                    }
                    Line(R.drawable.copy, if (store.backupFolder == null) "Choose backup folder" else "Backup folder", status, onClick = { open { folder.launch(null) } })
                    if (store.backupFolder != null) {
                        Line(null, "Back up now", "Also happens every time you leave the app after a change", onClick = { store.backup(true) })
                        Line(null, "Turn off backup", onClick = { stop = true })
                    }
                    val locked = store.all.orEmpty().count { it.locked && it.trashed == null }
                    Line(R.drawable.lock, "Password for locked events", if (store.secret != null) "Set. Locked events are saved encrypted." else if (locked > 0) "Not set. $locked locked, not in the backup." else "Not set. Locked events stay out of the backup.", onClick = { password = true }) {
                        if (store.secret != null) TextButton({ noPassword = true }) { Text("Remove") }
                    }
                    Line(R.drawable.restore, "Restore or import", "Any .ics calendar file, also from another app, or your .nfdlock file", onClick = { open { file.launch(arrayOf("text/calendar", "application/ics", "application/octet-stream", "text/plain")) } })
                }
            }
            item { Text("One .ics file per day, the last 14 are kept. Copy the folder to a computer now and then, because it is on the same phone.", Modifier.padding(8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            item { SectionTitle("Trash") }
            item { Card { Line(R.drawable.trash, "Empty trash automatically", if (store.trashDays == 0) "Never" else "After ${store.trashDays} days", onClick = { pick = Pref.TRASH }) } }
            item { SectionTitle("About") }
            item { Card { Line(null, "NFD Calendar ${BuildConfig.VERSION_NAME}", "No internet, no Google services.") } }
        }
    }
    val done = { pick = null }
    when (pick) {
        Pref.START -> Choice("Start view", views, store.startView, done, store::startWith)
        Pref.WEEK -> Choice("Week starts on", listOf(1 to "Monday", 7 to "Sunday"), store.weekStart, done, store::startWeek)
        Pref.COUNTRY -> Choice("Holidays", listOf("" to "Off") + COUNTRIES, store.country, done, store::chooseCountry)
        Pref.TIMED -> Choice("With time", timed, store.remindTimed, done) { store.remindDefault(it, store.remindDay) }
        Pref.DAY -> Choice("All day", daily, store.remindDay, done) { store.remindDefault(store.remindTimed, it) }
        Pref.TRASH -> Choice("Empty trash", listOf(7, 30, 90, 0).map { it to if (it == 0) "Never" else "After $it days" }, store.trashDays, done, store::keepTrash)
        null -> {}
    }
    if (password) PasswordDialog(
        if (store.secret == null) "Set a password" else "Change the password",
        "Locked events are saved encrypted with it. Write it down: without it they can't be restored from the backup. On this phone you keep using your fingerprint or PIN.", "Save", true, { password = false },
    ) { p -> store.setPassword(p); model.message = Message("Password saved"); null }
    if (noPassword) ConfirmDialog("Remove password?", "Locked events are no longer in the backup. They stay on this phone.", "Remove", true, { noPassword = false }) { store.removePassword() }
    if (stop) ConfirmDialog("Turn off backup?", "The files already in the folder stay there.", "Turn off", onDismiss = { stop = false }) { store.chooseBackup(null) }
}

@Composable
fun CalendarsScreen(model: CalendarModel) {
    val store = model.store
    var edit by remember { mutableStateOf<Cal?>(null) }
    var delete by remember { mutableStateOf<Cal?>(null) }
    fun replace(c: Cal) = store.saveCalendars(if (store.calendars.any { it.id == c.id }) store.calendars.map { if (it.id == c.id) c else it } else store.calendars.filter { !it.fixed } + c + store.calendars.filter { it.fixed })
    Column(Modifier.fillMaxSize()) {
        BackHeader("Calendars", "Tap to change, switch to show or hide", model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 16.dp)) {
            for ((name, list) in listOf("My calendars" to store.calendars.filter { !it.fixed }, "Extras" to store.calendars.filter { it.fixed })) {
                item(name) { SectionTitle(name) }
                items(list, { it.id }) { c ->
                    Card(Modifier.padding(bottom = 8.dp)) {
                        Line(null, c.name, null, stroke = accent(model, c.color), onClick = if (c.id == TASKS || c.id == TIMETABLE) null else { { edit = c } }) {
                            Switch(c.shown, { replace(c.copy(shown = it)) }, Modifier.semantics { contentDescription = "Show ${c.name}" })
                        }
                    }
                }
            }
        }
        Actions { Action(R.drawable.plus, "New calendar") { edit = Cal("", "", COLORS[store.calendars.size % COLORS.size]) } }
    }
    edit?.let { c ->
        var name by remember(c) { mutableStateOf(c.name) }
        var color by remember(c) { mutableStateOf(c.color) }
        AlertDialog(
            { edit = null },
            { TextButton({ if (name.isNotBlank()) { edit = null; replace(c.copy(id = c.id.ifEmpty { newId() }, name = name.trim(), color = color)) } }) { Text("Save") } },
            dismissButton = { TextButton({ edit = null }) { Text("Cancel") } },
            title = { Text(if (c.id.isEmpty()) "New calendar" else c.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (!c.fixed) OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text("Name") })
                    Swatches(color) { color = it }
                    if (c.id.isNotEmpty() && !c.fixed && c.id != PERSONAL) TextButton({ edit = null; delete = c }) { Text("Delete calendar", color = MaterialTheme.colorScheme.error) }
                }
            },
        )
    }
    delete?.let { c ->
        val mine = store.all.orEmpty().filter { it.calendar == c.id }
        val target = store.calendars.firstOrNull { it.id == PERSONAL }?.name ?: "Personal"
        ConfirmDialog("Delete \"${c.name}\"?", if (mine.isEmpty()) "It is empty." else "Its ${plural(mine.size, "event")} move to \"$target\".", "Delete", true, { delete = null }) {
            store.put(mine.map { it.copy(calendar = PERSONAL) })
            store.saveCalendars(store.calendars.filter { it.id != c.id })
        }
    }
}
