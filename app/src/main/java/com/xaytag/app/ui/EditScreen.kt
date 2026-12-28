package com.xaytag.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private enum class Pick { START_DATE, START_TIME, END_DATE, END_TIME, REPEAT, UNTIL, REMIND, CALENDAR }

@Composable
fun EditScreen(model: CalendarModel, s: Screen.Edit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val d = s.draft
    val new = s.old == null
    var pick by remember { mutableStateOf<Pick?>(null) }
    var discard by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val title = remember { FocusRequester() }
    fun close() { if (d != s.first && (d.title.isNotBlank() || d.notes.isNotBlank() || !new)) discard = true else model.back() }
    fun save() { focus.clearFocus(); if (s.old?.repeats == true && s.old.kind != Kind.BIRTHDAY) ask = true else model.save(s, Scope.ALL) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { save() }
    fun check() {
        if (d.remind.isNotEmpty() && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else save()
    }
    BackHandler { close() }
    LaunchedEffect(Unit) { if (new && s.draft.title.isBlank()) title.requestFocus() }

    /** Verschiebt man den Beginn, wandert das Ende mit. */
    fun start(at: LocalDateTime) { s.draft = d.copy(start = at, end = at.plus(d.length)) }

    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader(if (new) "New" else "Edit", null, ::close)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
            if (new) Row(Modifier.clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow).padding(4.dp)) {
                fun on(id: String) = model.store.calendars.any { it.id == id && it.shown }
                listOfNotNull(Kind.EVENT to "Event", (Kind.TASK to "Task").takeIf { on(TASKS) }, (Kind.BIRTHDAY to "Birthday").takeIf { on(BIRTHDAYS) }).forEach { (k, name) ->
                    val now = k == d.kind
                    Text(
                        name, Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (now) colors.primaryContainer else Color.Transparent).clickable { if (!now) s.draft = model.asKind(d, k) }.semantics { selected = now }.padding(vertical = 11.dp),
                        color = if (now) colors.onPrimaryContainer else colors.onSurface, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Card { Field(d.title, if (d.kind == Kind.BIRTHDAY) "Name" else "Title", MaterialTheme.typography.titleLarge, true, Modifier.focusRequester(title)) { s.draft = s.draft.copy(title = it) } }
            Card {
                if (d.kind != Kind.BIRTHDAY) Row(
                    Modifier.fillMaxWidth().toggleable(!d.allDay, role = Role.Switch) { timed ->
                        val times = d.remind.isNotEmpty()
                        val standard = if (timed) model.store.remindTimed else model.store.remindDay
                        // Minuten vor dem Beginn und Tage davor passen nicht zueinander.
                        val remind = if (times || new) listOf(standard).filter { it >= 0 } else emptyList()
                        s.draft = if (timed) d.day.atTime(if (d.start.hour > 0) d.start.hour else 9, 0).let { d.copy(allDay = false, start = it, end = if (d.kind == Kind.TASK) it else d.end.toLocalDate().atTime(it.toLocalTime()).plusHours(1), remind = remind) }
                        else d.copy(allDay = true, remind = remind)
                    }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("With time", Modifier.weight(1f).padding(start = 40.dp), style = MaterialTheme.typography.titleMedium)
                    Switch(!d.allDay, null)
                }
                val year = d.start.year != NO_YEAR
                When(R.drawable.clock, if (d.kind == Kind.EVENT) "Starts" else if (d.kind == Kind.BIRTHDAY) "Born" else "On", dateText(d.day, year), if (d.allDay) null else clock(context, d.start), { pick = Pick.START_DATE }) { pick = Pick.START_TIME }
                if (d.kind == Kind.EVENT) When(null, "Ends", dateText(d.end.toLocalDate(), true), if (d.allDay) null else clock(context, d.end), { pick = Pick.END_DATE }) { pick = Pick.END_TIME }
                if (d.kind == Kind.BIRTHDAY) Row(
                    Modifier.fillMaxWidth().toggleable(year, role = Role.Switch) { on ->
                        val at = if (on) minOf(model.today.year, 2000).let { d.start.withYear(it) } else LocalDate.of(NO_YEAR, d.start.monthValue, d.start.dayOfMonth).atStartOfDay()
                        s.draft = d.copy(start = at, end = at)
                    }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Year is known", Modifier.weight(1f).padding(start = 40.dp), style = MaterialTheme.typography.titleMedium)
                    Switch(year, null)
                }
                if (d.end < d.start && d.kind == Kind.EVENT) Text("The end is before the start.", Modifier.padding(start = 56.dp, bottom = 10.dp), color = colors.error, style = MaterialTheme.typography.bodySmall)
            }
            Card {
                if (d.kind != Kind.BIRTHDAY) {
                    Line(R.drawable.repeat, repeatName(d.repeat), onClick = { pick = Pick.REPEAT })
                    if (d.repeats) Line(null, "Ends", d.until?.let { dateText(it, true) } ?: "Never", onClick = { pick = Pick.UNTIL }) { if (d.until != null) IconButton({ s.draft = d.copy(until = null) }) { Icon(painterResource(R.drawable.close), "No end") } }
                }
                d.remind.sorted().forEachIndexed { i, m ->
                    Line(if (i == 0) R.drawable.bell else null, remindName(m, d.allDay)) { IconButton({ s.draft = d.copy(remind = d.remind - m) }) { Icon(painterResource(R.drawable.close), "Remove reminder") } }
                }
                if (d.remind.size < 5) Line(if (d.remind.isEmpty()) R.drawable.bell else null, "Add reminder", onClick = { pick = Pick.REMIND })
            }
            if (d.kind != Kind.BIRTHDAY) Card {
                if (d.kind == Kind.EVENT) (model.store.calendars.firstOrNull { it.id == d.calendar } ?: model.store.calendars.first { !it.fixed }).let { c -> Line(null, c.name, "Calendar", stroke = accent(model, c.color), onClick = { pick = Pick.CALENDAR }) }
                Field(d.place, "Place", icon = R.drawable.place) { s.draft = s.draft.copy(place = it) }
            }
            Card { Field(d.notes, "Note", one = false, icon = R.drawable.text) { s.draft = s.draft.copy(notes = it) } }
        }
        Actions {
            Action(R.drawable.close, "Cancel") { close() }
            val ok = d.kind != Kind.EVENT || d.end >= d.start
            Action(R.drawable.check, "Save", if (ok) colors.primary else colors.outline) { if (ok) check() }
        }
    }

    val done = { pick = null }
    when (pick) {
        Pick.START_DATE -> PickDate(d.day, onDismiss = done) { v ->
            val at = (if (d.kind == Kind.BIRTHDAY && d.start.year == NO_YEAR) LocalDate.of(NO_YEAR, v.monthValue, v.dayOfMonth) else v).atTime(d.start.toLocalTime())
            start(at)
        }
        Pick.START_TIME -> PickTime(d.start.toLocalTime(), done) { start(d.day.atTime(it)) }
        Pick.END_DATE -> PickDate(d.end.toLocalDate(), onDismiss = done) { s.draft = d.copy(end = it.atTime(d.end.toLocalTime())) }
        Pick.END_TIME -> PickTime(d.end.toLocalTime(), done) { t ->
            // Ein Ende vor dem Beginn am selben Tag heißt: über Mitternacht.
            val end = d.end.toLocalDate().atTime(t)
            s.draft = d.copy(end = if (end < d.start && d.end.toLocalDate() == d.day) end.plusDays(1) else end)
        }
        Pick.REPEAT -> Choice("Repeat", REPEATS, d.repeat, done) { s.draft = d.copy(repeat = it, until = d.until.takeIf { _ -> it.isNotEmpty() }) }
        Pick.UNTIL -> PickDate(d.until ?: d.day.plusMonths(3), onDismiss = done) { s.draft = d.copy(until = maxOf(it, d.day)) }
        Pick.REMIND -> Choice("Reminder", (if (d.allDay) REMIND_DAY else REMIND_TIMED).filter { it !in d.remind }.map { it to remindName(it, d.allDay) }, null, done) { s.draft = d.copy(remind = (d.remind + it).sorted()) }
        Pick.CALENDAR -> Choice("Calendar", model.store.calendars.filter { !it.fixed }.map { it.id to it.name }, d.calendar, done) { s.draft = d.copy(calendar = it) }
        null -> {}
    }
    if (discard) ConfirmDialog("Discard changes?", "What you entered is lost.", "Discard", true, { discard = false }) { model.back() }
    if (ask) ScopeDialog("Change", 1, { ask = false }) { model.save(s, it) }
}

fun dateText(d: LocalDate, year: Boolean): String {
    val f = java.time.format.DateTimeFormatter.ofPattern(if (!year) "MMMM d" else if (d.year == LocalDate.now().year) "EEE, MMM d" else "EEE, MMM d, yyyy", java.util.Locale.ENGLISH)
    return d.format(f)
}

@Composable
fun When(icon: Int?, name: String, date: String, time: String?, onDate: () -> Unit, onTime: () -> Unit) = Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 8.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.width(24.dp)) { if (icon != null) Icon(painterResource(icon), null, tint = colors.onSurfaceVariant) }
    Text(name, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.titleMedium)
    Text(date, Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onDate).padding(10.dp, 12.dp), color = colors.primary, fontWeight = FontWeight.SemiBold)
    if (time != null) Text(time, Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onTime).padding(10.dp, 12.dp), color = colors.primary, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Field(value: String, hint: String, style: TextStyle = MaterialTheme.typography.bodyLarge, one: Boolean = true, modifier: Modifier = Modifier, icon: Int? = null, onChange: (String) -> Unit) = TextField(
    value, onChange, modifier.fillMaxWidth(), textStyle = style, placeholder = { Text(hint, style = style) }, singleLine = one, minLines = if (one) 1 else 3,
    leadingIcon = icon?.let { { Icon(painterResource(it), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (one) ImeAction.Done else ImeAction.Default),
    colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant, unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ),
)
