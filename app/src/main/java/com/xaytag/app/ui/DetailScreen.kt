package com.xaytag.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.Contacts
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** "Starts in 1 hour 36 minutes", "Now", "3 days ago". */
fun distance(e: Entry, now: LocalDateTime): String {
    val today = now.toLocalDate()
    fun n(x: Long, name: String) = "$x $name${if (x == 1L) "" else "s"}"
    if (today in e.day..e.lastDay && e.allDay) return "Today"
    val days = ChronoUnit.DAYS.between(today, e.day)
    if (days > 0 && (e.allDay || days > 1)) return if (days == 1L) "Tomorrow" else "In ${n(days, "day")}"
    val last = ChronoUnit.DAYS.between(e.lastDay, today)
    if (last > 0) return if (last == 1L) "Yesterday" else "${n(last, "day")} ago"
    val m = Duration.between(now, e.start).toMinutes()
    return when {
        m > 0 -> "Starts in " + listOfNotNull((m / 60).takeIf { it > 0 }?.let { n(it, "hour") }, (m % 60).takeIf { it > 0 }?.let { n(it, "minute") }).joinToString(" ")
        now < e.end -> "Now"
        else -> "Over"
    }
}

@Composable
fun DetailScreen(model: CalendarModel, s: Screen.Detail) {
    val item = model.store[s.id]?.takeIf { it.trashed == null }
    if (item == null) { LaunchedEffect(Unit) { model.back() }; return }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val e = occurrence(item, s.day)
    val act = itemActions(model, listOf(item to s.day))
    Column(Modifier.fillMaxSize()) {
        val done = item.done[s.day]
        BackHeader(item.heading, if (item.kind == Kind.TASK) (if (done != null) "Done" else if (s.day < model.today) "Open since ${dayText(s.day)}" else "Task") else distance(e, model.now), model::back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
            Card {
                val hours = if (e.allDay) null else if (item.kind == Kind.TASK || e.end == e.start) clock(context, e.start) else if (e.end.toLocalDate() == e.day) "${clock(context, e.start)} to ${clock(context, e.end)}" else "From ${clock(context, e.start)}"
                Line(R.drawable.clock, dayText(e.day), hours ?: if (item.kind != Kind.BIRTHDAY && item.kind != Kind.TASK && e.lastDay == e.day) "All day" else if (e.lastDay > e.day) "until ${dayText(e.lastDay)}" else null)
                if (!e.allDay && e.end.toLocalDate() > e.day) Line(null, dayText(e.end.toLocalDate()), "until ${clock(context, e.end)}")
                if (item.kind == Kind.BIRTHDAY) Line(R.drawable.cake, e.age?.let { "Turns $it" } ?: "Birthday", if (item.day.year != NO_YEAR) "Born ${dayText(item.day)}" else null)
                else if (item.repeats) Line(R.drawable.repeat, repeatName(item.repeat), item.until?.let { "Until ${dayText(it)}" })
                if (item.remind.isNotEmpty()) Line(R.drawable.bell, remindName(item.remind[0], item.allDay), item.remind.drop(1).takeIf { it.isNotEmpty() }?.joinToString(", ") { remindName(it, item.allDay).lowercase() }?.let { "and $it" })
            }
            val dated = item.kind == Kind.EVENT || item.kind == Kind.LESSON
            if (dated || item.place.isNotBlank()) Card {
                model.store.calendars.firstOrNull { it.id == item.calendar }?.takeIf { dated }?.let { Line(null, it.name, "Calendar", stroke = accent(model, it.color)) }
                if (item.place.isNotBlank()) Line(R.drawable.place, item.place)
            }
            if (item.notes.isNotBlank()) Card {
                Row(Modifier.padding(16.dp, 14.dp)) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.text), null, tint = colors.onSurfaceVariant)
                    SelectionContainer(Modifier.padding(start = 16.dp)) { Text(item.notes) }
                }
            }
        }
        if (item.contact) Actions { Action(R.drawable.edit, "Open contact") { try { context.startActivity(Intent(Intent.ACTION_VIEW, Contacts.uri(item.id))) } catch (_: ActivityNotFoundException) { model.message = Message("No contacts app found") } } }
        else Actions {
            if (item.kind == Kind.TASK) Action(R.drawable.check, if (done != null) "Open" else "Done") { model.check(listOf(item.id to s.day)) }
            act.edit?.let { Action(R.drawable.edit, "Edit", onClick = it) }
            if (item.kind != Kind.BIRTHDAY && item.kind != Kind.BREAK) Action(R.drawable.move, "Move", onClick = act.move)
            if (item.kind == Kind.EVENT || item.kind == Kind.LESSON) Action(R.drawable.copy, "Copy", onClick = act.copy)
            if (item.kind != Kind.LESSON && item.kind != Kind.BREAK) Action(R.drawable.lock, if (item.locked) "Unlock" else "Lock") { model.lock(listOf(item)) }
            Action(R.drawable.trash, "Delete", colors.error, onClick = act.delete)
        }
    }
}

/** Feiertage kann man verschieben, wenn die Regierung sie verlegt, oder ausblenden. */
@Composable
fun HolidayScreen(model: CalendarModel, s: Screen.Free) {
    val h = s.holiday
    var pick by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackHeader(h.name, "Holiday, ${COUNTRIES.first { it.first == h.country }.second}", model::back)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Card { Line(R.drawable.flag, dayText(h.day), if (h.day != h.original) "Moved from ${dayText(h.original)}" else "All day") }
            Text("Governments sometimes move a holiday at short notice. You can move or hide it here, only for this year.", Modifier.padding(8.dp, 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Actions {
            Action(R.drawable.move, "Move") { pick = true }
            if (h.day != h.original) Action(R.drawable.undo, "Move back") { model.moveHoliday(h, h.original) }
            Action(R.drawable.hidden, "Hide") { model.moveHoliday(h, null) }
        }
    }
    if (pick) PickDate(h.day, "Move", { pick = false }) { model.moveHoliday(h, it) }
}
