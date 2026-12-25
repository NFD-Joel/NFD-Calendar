package com.xaytag.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xaytag.app.core.COUNTRIES
import com.xaytag.app.core.Entry
import com.xaytag.app.core.Kind
import java.time.LocalDate

/** Die zweite Zeile eines Eintrags. */
@Composable
fun subText(model: CalendarModel, e: Entry, on: LocalDate): String {
    val context = LocalContext.current
    val item = e.item ?: return "Holiday, " + (COUNTRIES.firstOrNull { it.first == e.holiday!!.country }?.second ?: "")
    return when (item.kind) {
        Kind.BIRTHDAY -> "Birthday" + (e.age?.takeIf { !item.locked }?.let { ", turns $it" } ?: "") + if (item.contact) ", from contacts" else ""
        Kind.TASK -> if (e.late) "Since ${dayText(e.day, model.today)}" else if (item.locked) "" else item.place
        Kind.BREAK -> if (e.lastDay > on) "Weekly hours off until ${shortDay(e.lastDay)}" else "Weekly hours off"
        Kind.EVENT, Kind.LESSON -> {
            val until = when {
                e.allDay || e.lastDay > on -> if (e.lastDay > on) "until ${shortDay(e.lastDay)}" else null
                e.end > e.start -> "until ${clock(context, e.end)}"
                else -> null
            }
            listOfNotNull(model.store.calendars.firstOrNull { it.id == item.calendar }?.name, item.place.takeIf { it.isNotBlank() && !item.locked }, until).joinToString(", ")
        }
    }
}

/** Hintergrund eines Eintrags, blau getönt, wenn er ausgewählt ist. */
@Composable
fun rowColor(model: CalendarModel, e: Entry, plain: Color): Color =
    if (e.key in model.selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f).compositeOver(plain) else plain

/** Ein Eintrag als Zeile, in Monat, Liste, Suche und oben im Tag gleich. */
@Composable
fun EntryRow(model: CalendarModel, e: Entry, on: LocalDate, modifier: Modifier = Modifier, pad: Int = 12) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().background(rowColor(model, e, colors.surfaceContainerLow)).selectable({ model.tap(e) }) { if (e.pickable) model.select(model.selected + e.key) }
            .semantics { selected = e.key in model.selected }.padding(16.dp, pad.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(if (DateFormat.is24HourFormat(context)) 56.dp else 74.dp)) {
            if (e.task) Box(
                Modifier.offset((-8).dp).size(40.dp).clip(RoundedCornerShape(12.dp)).clickable { model.check(e) }.semantics { contentDescription = if (e.done) "Done: ${e.title}" else "Mark ${e.title} as done" }, Alignment.Center,
            ) { CheckBox(e.done) }
            else {
                Text(if (e.allDay) "All day" else clock(context, if (e.day < on) on.atStartOfDay() else e.start), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                Stroke(accent(model, e.color), Modifier.padding(top = 5.dp))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = if (e.done) TextDecoration.LineThrough else null, color = if (e.done) colors.onSurfaceVariant else colors.onSurface)
            val sub = listOf(if (e.task && !e.allDay) clock(context, e.start) else "", subText(model, e, on)).filter { it.isNotBlank() }.joinToString(", ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = if (e.late) colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
