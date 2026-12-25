package com.xaytag.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.plural
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

private fun DayOfWeek.full() = getDisplayName(TextStyle.FULL, Locale.ENGLISH)

/** Alle Stunden nach Wochentagen, darunter die Ferien. */
@Composable
fun TimetableScreen(model: CalendarModel) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val lessons = model.lessons
    val breaks = model.breaks
    val span = term(lessons)
    var pick by remember { mutableStateOf(0) }
    var clear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Weekly hours", "Repeats every week, off on holidays", model::back) { if (lessons.isNotEmpty()) TextButton({ clear = true }) { Text("Clear") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 16.dp)) {
            if (lessons.isEmpty()) item { Text("Add your work or school hours. They appear on each day, but without strokes in the month, so your real events stand out.", Modifier.padding(8.dp), color = colors.onSurfaceVariant) }
            else item {
                Card {
                    When(R.drawable.clock, "From", dateText(span!!.first, true), null, { pick = 1 }) {}
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { When(null, "Until", span.second?.let { dateText(it, true) } ?: "No end", null, { pick = 2 }) {} }
                        if (span.second != null) IconButton({ model.setTerm(span.first, null) }) { Icon(painterResource(R.drawable.close), "No end") }
                    }
                }
            }
            for (w in weekDays(model)) {
                val list = lessons.filter { it.start.dayOfWeek == w }.sortedBy { it.start.toLocalTime() }
                if (list.isEmpty()) continue
                item(w.name) { SectionTitle(w.full()) }
                item(w.name + "list") {
                    Card {
                        list.forEach { l ->
                            Row(Modifier.fillMaxWidth().clickable { model.open(Screen.Lesson(l, l)) }.padding(16.dp, 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.width(if (android.text.format.DateFormat.is24HourFormat(context)) 56.dp else 74.dp)) {
                                    Text(clock(context, l.start), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Stroke(accent(model, model.store.calendars.firstOrNull { it.id == l.calendar }?.color.orEmpty()), Modifier.padding(top = 5.dp))
                                }
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(l.heading, style = MaterialTheme.typography.titleMedium)
                                    Text(listOf(l.place, "until ${clock(context, l.end)}").filter { it.isNotBlank() }.joinToString(", "), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
            if (breaks.isNotEmpty()) {
                item("breaks") { SectionTitle("Breaks") }
                item("breakslist") { Card { breaks.forEach { b -> Line(null, b.heading, if (b.day == b.end.toLocalDate()) dateText(b.day, true) else "${dateText(b.day, true)} to ${dateText(b.end.toLocalDate(), true)}", onClick = { model.open(Screen.Break(b, b)) }) } } }
            }
        }
        Actions {
            Action(R.drawable.plus, "Entry", colors.primary) { model.newLesson() }
            Action(R.drawable.flag, "Break") { model.newBreak() }
        }
    }
    if (pick == 1 && span != null) PickDate(span.first, onDismiss = { pick = 0 }) { model.setTerm(it, span.second?.let { u -> maxOf(u, it) }) }
    if (pick == 2 && span != null) PickDate(span.second ?: span.first.plusMonths(6), onDismiss = { pick = 0 }) { model.setTerm(span.first, maxOf(it, span.first)) }
    if (clear) ConfirmDialog("Clear all weekly hours?", "${plural(lessons.size, "entry", "entries")} move to the trash. Breaks stay.", "Clear", true, { clear = false }) { model.trashAll(lessons) }
}

@Composable
fun LessonScreen(model: CalendarModel, s: Screen.Lesson) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val d = s.draft
    var pick by remember { mutableStateOf(0) }
    var discard by remember { mutableStateOf(false) }
    val title = remember { FocusRequester() }
    fun close() { if (d != s.first || s.days != setOf(s.first.start.dayOfWeek)) discard = true else model.back() }
    BackHandler { close() }
    LaunchedEffect(Unit) { if (s.old == null) title.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader(if (s.old == null) "New entry" else "Edit entry", null, ::close)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
            Card { Field(d.title, "Title", MaterialTheme.typography.titleLarge, true, Modifier.focusRequester(title)) { s.draft = s.draft.copy(title = it) } }
            Row(Modifier.clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow).padding(4.dp), Arrangement.spacedBy(3.dp)) {
                weekDays(model).forEach { w ->
                    val on = w in s.days
                    Text(
                        w.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) colors.primaryContainer else Color.Transparent)
                            .clickable { s.days = if (!on) s.days + w else if (s.days.size > 1) s.days - w else s.days }.semantics { selected = on; contentDescription = w.full() }.padding(vertical = 11.dp),
                        color = if (on) colors.onPrimaryContainer else colors.onSurface, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    )
                }
            }
            Card {
                When(R.drawable.clock, "Starts", clock(context, d.start), null, { pick = 1 }) {}
                When(null, "Ends", clock(context, d.end), null, { pick = 2 }) {}
            }
            Card {
                val c = model.store.calendars.firstOrNull { it.id == d.calendar } ?: model.store.calendars.first { !it.fixed }
                Line(null, c.name, "Calendar", stroke = accent(model, c.color), onClick = { pick = 3 })
                Field(d.place, "Place", icon = R.drawable.place) { s.draft = s.draft.copy(place = it) }
            }
            Card { Line(R.drawable.bell, d.remind.firstOrNull()?.let { remindName(it, false) } ?: "No reminder", onClick = { pick = 4 }) }
            Card { Field(d.notes, "Note", one = false, icon = R.drawable.text) { s.draft = s.draft.copy(notes = it) } }
        }
        Actions {
            Action(R.drawable.close, "Cancel") { close() }
            if (s.old != null) Action(R.drawable.trash, "Delete", colors.error) { model.trashAll(listOf(s.old)) }
            Action(R.drawable.check, "Save", colors.primary) { model.saveLesson(s) }
        }
    }
    val done = { pick = 0 }
    when (pick) {
        // Das Ende wandert mit, wie bei normalen Terminen.
        1 -> PickTime(d.start.toLocalTime(), done) { d.day.atTime(it).let { t -> s.draft = d.copy(start = t, end = t.plus(d.length)) } }
        2 -> PickTime(d.end.toLocalTime(), done) { d.day.atTime(it).let { t -> s.draft = d.copy(end = if (t <= d.start) t.plusDays(1) else t) } }
        3 -> Choice("Calendar", model.store.calendars.filter { !it.fixed }.map { it.id to it.name }, d.calendar, done) { s.draft = d.copy(calendar = it) }
        4 -> Choice("Reminder", listOf(-1 to "No reminder") + REMIND_TIMED.map { it to remindName(it, false) }, d.remind.firstOrNull() ?: -1, done) { s.draft = d.copy(remind = listOf(it).filter { m -> m >= 0 }) }
    }
    if (discard) ConfirmDialog("Discard changes?", "What you entered is lost.", "Discard", true, { discard = false }) { model.back() }
}

@Composable
fun BreakScreen(model: CalendarModel, s: Screen.Break) {
    val d = s.draft
    val colors = MaterialTheme.colorScheme
    var pick by remember { mutableStateOf(0) }
    BackHandler { model.back() }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader(if (s.old == null) "New break" else "Edit break", "Your weekly hours are off on these days", model::back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
            Card { Field(d.title, "Name, for example Vacation", MaterialTheme.typography.titleMedium) { s.draft = s.draft.copy(title = it) } }
            Card {
                When(R.drawable.clock, "First day", dateText(d.day, true), null, { pick = 1 }) {}
                When(null, "Last day", dateText(d.end.toLocalDate(), true), null, { pick = 2 }) {}
            }
        }
        Actions {
            Action(R.drawable.close, "Cancel") { model.back() }
            if (s.old != null) Action(R.drawable.trash, "Delete", colors.error) { model.trashAll(listOf(s.old)) }
            Action(R.drawable.check, "Save", colors.primary) { model.saveBreak(s) }
        }
    }
    if (pick == 1) PickDate(d.day, onDismiss = { pick = 0 }) { s.draft = d.copy(start = it.atStartOfDay(), end = maxOf(d.end, it.atStartOfDay())) }
    if (pick == 2) PickDate(d.end.toLocalDate(), onDismiss = { pick = 0 }) { s.draft = d.copy(end = maxOf(it, d.day).atStartOfDay()) }
}
