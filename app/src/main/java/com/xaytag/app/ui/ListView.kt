package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xaytag.app.core.Entry
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Part {
    data class Month(val month: YearMonth) : Part
    data class Day(val day: LocalDate, val list: List<Entry>) : Part
}

/** Alles ab heute, leere Tage fallen weg. */
@Composable
fun ListView(model: CalendarModel) {
    val agenda = model.agenda
    val today = model.today
    val parts by produceState<List<Part>?>(null, agenda) { value = withContext(Dispatchers.Default) {
        val out = ArrayList<Part>()
        var month = YearMonth.from(today)
        // Mehrtägiges steht nur am ersten Tag, sonst wäre die Liste während der Ferien voll davon.
        for ((d, list) in agenda.range(today, today.plusYears(1), once = true, lessons = false)) {
            if (YearMonth.from(d) != month) { month = YearMonth.from(d); out += Part.Month(month) }
            out += Part.Day(d, list)
        }
        out
    } }
    val state = rememberLazyListState()
    val hits = remember { Hits<String>() }
    val keys = remember(parts) { parts.orEmpty().filterIsInstance<Part.Day>().flatMap { p -> p.list.filter { it.pickable }.map { it.key } } }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Header("Upcoming", "From today, ${dayText(today)}") { HeaderButtons(model, false) }
        if (parts?.isEmpty() == true) Text("Nothing planned yet", Modifier.fillMaxWidth().padding(20.dp), color = colors.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f).hitRoot(hits).dragSelect(state, keys, model.selected, hits::find, model::select), state, PaddingValues(12.dp, 0.dp, 12.dp, 90.dp)) {
            items(parts.orEmpty(), { if (it is Part.Day) it.day.toString() else (it as Part.Month).month.toString() }, { it is Part.Day }) { p ->
                when (p) {
                    is Part.Month -> Text(
                        p.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + if (p.month.year != today.year) " ${p.month.year}" else "",
                        Modifier.padding(8.dp, 10.dp, 8.dp, 12.dp), style = MaterialTheme.typography.titleLarge,
                    )
                    is Part.Day -> Row(Modifier.padding(bottom = 10.dp)) {
                        Column(Modifier.width(50.dp).padding(top = 7.dp, end = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(p.day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            val now = p.day == today
                            Box(Modifier.size(40.dp, 36.dp).then(if (now) Modifier.background(colors.primaryContainer, RoundedCornerShape(12.dp)) else Modifier), Alignment.Center) {
                                Text(p.day.dayOfMonth.toString(), color = if (now) colors.onPrimaryContainer else colors.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow).padding(vertical = 3.dp)) {
                            p.list.forEach { e -> EntryRow(model, e, p.day, Modifier.hit(hits, e.key.takeIf { e.pickable }), 8) }
                        }
                    }
                }
            }
        }
    }
}
