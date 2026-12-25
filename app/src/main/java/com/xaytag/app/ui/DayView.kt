package com.xaytag.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xaytag.app.core.Entry
import com.xaytag.app.core.columns
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private val ZERO = LocalDate.of(1900, 1, 1)
private val DATE = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
private fun page(d: LocalDate) = ChronoUnit.DAYS.between(ZERO, d).toInt()
private const val HOUR = 60
private const val MORNING_HOUR = 7

@Composable
fun DayView(model: CalendarModel) {
    val pager = rememberPagerState(page(model.day)) { 109_573 }
    syncPager(pager, page(model.day)) { p -> model.day = ZERO.plusDays(p.toLong()) }
    var pick by remember { mutableStateOf(false) }
    val shown = ZERO.plusDays(pager.currentPage.toLong())
    Column(Modifier.fillMaxSize()) {
        Header(shown.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH), shown.format(DATE), { pick = true }) { HeaderButtons(model, shown != model.today) }
        // Die Woche ist der zusammengeschobene Monat: Herunterziehen öffnet ihn wieder.
        val first = shown.minusDays(offset(shown, model.store.weekStart).toLong())
        val numbers = rememberNumbers(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium))
        val agenda = model.agenda
        val marks = remember(agenda, first) { agenda.marks(first, first.plusDays(6)) }
        Card(Modifier.padding(horizontal = 12.dp).swipes(onDown = { model.zoom(View.MONTH) }, onSide = { model.day = shown.plusWeeks(it.toLong()) })) {
            Column(Modifier.padding(6.dp, 8.dp, 6.dp, 6.dp)) {
                WeekNames(model)
                Row { for (n in 0L..6L) first.plusDays(n).let { d -> Box(Modifier.weight(1f), Alignment.Center) { DayCell(model, numbers, d, d == shown, marks[d].orEmpty()) { model.clear(); model.day = d } } } }
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = neighbours(), key = { it }) { p -> DayPage(model, ZERO.plusDays(p.toLong())) }
    }
    if (pick) PickDate(model.day, "Go", { pick = false }) { model.day = it }
}

/** Herunterziehen geht nur zurück zum Monat, wenn der Finger schon ganz oben ansetzt. Sonst würde man beim Scrollen hinausfallen. */
@Composable
private fun Modifier.pullOut(scroll: ScrollState, onOut: () -> Unit): Modifier {
    val out by rememberUpdatedState(onOut)
    val far = with(LocalDensity.current) { 64.dp.toPx() }
    val pull = remember(scroll) {
        object : NestedScrollConnection {
            var armed = false
            var sum = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (armed && source == NestedScrollSource.UserInput) {
                    if (available.y <= 0f) sum = 0f else sum += available.y
                    if (sum > far) { armed = false; out() }
                }
                return Offset.Zero
            }
        }
    }
    return pointerInput(pull) {
        awaitEachGesture {
            awaitFirstDown(false, PointerEventPass.Initial)
            pull.armed = scroll.value == 0
            pull.sum = 0f
        }
    }.nestedScroll(pull)
}

@Composable
private fun DayPage(model: CalendarModel, day: LocalDate) {
    val agenda = model.agenda
    val list = remember(agenda, day) { agenda.range(day, day)[day].orEmpty() }
    // Ganztägiges, Aufgaben und was über den ganzen Tag läuft, steht oben, der Rest im Zeitplan.
    val (top, timed) = remember(list) { list.partition { it.allDay || it.task || (it.start <= day.atStartOfDay() && it.end >= day.plusDays(1).atStartOfDay()) } }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    fun minute(e: Entry, end: Boolean): Int = if (end) (if (e.end.toLocalDate() > day) 1440 else e.end.hour * 60 + e.end.minute) else (if (e.start.toLocalDate() < day) 0 else e.start.hour * 60 + e.start.minute)
    val need = timed.minOfOrNull { minute(it, false) / 60 } ?: MORNING_HOUR
    var early by remember(day) { mutableStateOf(false) }
    val from = if (early) 0 else minOf(need, MORNING_HOUR)
    val density = LocalDensity.current
    val today = day == model.today
    val scroll = rememberScrollState(if (today && model.now.hour >= 15) with(density) { ((model.now.hour - 2 - from) * HOUR).dp.roundToPx() } else 0)
    val hits = remember { Hits<String>() }
    val keys = list.filter { it.item != null }.map { it.key }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp).clip(RoundedCornerShape(22.dp, 22.dp, 0.dp, 0.dp)).background(colors.surfaceContainerLow)) {
        Column(Modifier.fillMaxSize().hitRoot(hits).dragSelect(scroll, keys, model.selected, hits::find, model::select).pullOut(scroll) { model.zoom(View.MONTH) }.verticalScroll(scroll)) {
            top.forEach { e -> EntryRow(model, e, day, Modifier.hit(hits, e.key.takeIf { e.item != null }), 8) }
            if (top.isNotEmpty()) HorizontalDivider(color = colors.outlineVariant)
            if (from > 0) Text(
                "Earlier hours", Modifier.fillMaxWidth().clickable { early = true }.padding(16.dp, 10.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
            )
            val left = if (android.text.format.DateFormat.is24HourFormat(context)) 58.dp else 78.dp
            BoxWithConstraints(Modifier.fillMaxWidth().height(((24 - from) * HOUR + 90).dp).padding(top = 10.dp)) {
                val wide = maxWidth - left - 10.dp
                // Halten auf einer freien Stunde legt dort etwas an.
                Box(Modifier.fillMaxSize().pointerInput(from, day) {
                    detectTapGestures(onLongPress = { at -> val h = (at.y / HOUR.dp.toPx()).toInt() + from; if (h in 0..23) model.new(day.atTime(h, 0)) })
                }.drawBehind {
                    for (h in from..24) (h - from).let { drawLine(colors.outlineVariant, Offset(left.toPx(), (it * HOUR).dp.toPx()), Offset(size.width - 10.dp.toPx(), (it * HOUR).dp.toPx()), 1.dp.toPx()) }
                })
                for (h in from..23) Text(
                    clock(context, LocalTime.of(h, 0)), Modifier.offset(y = ((h - from) * HOUR - 9).dp).width(left - 8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, maxLines = 1,
                )
                val spots = remember(timed) { columns(timed.map { minute(it, false) to maxOf(minute(it, true), minute(it, false) + 30) }) }
                timed.forEachIndexed { i, e ->
                    val (col, of) = spots[i]
                    val a = minute(e, false)
                    val b = maxOf(minute(e, true), a + 30)
                    Block(model, e, day, b - a, of, Modifier.offset(left + 2.dp + wide / of * col, ((a - from * 60) * HOUR / 60f).dp + 1.dp).size(wide / of - 2.dp, ((b - a) * HOUR / 60f).dp - 2.dp).hit(hits, e.key))
                }
                if (today && model.now.hour >= from) {
                    val y = ((model.now.hour - from) * HOUR + model.now.minute * HOUR / 60f).dp
                    Box(Modifier.fillMaxWidth().height(10.dp).offset(y = y - 5.dp).drawBehind {
                        drawLine(colors.primary, Offset(left.toPx(), size.height / 2), Offset(size.width - 10.dp.toPx(), size.height / 2), 2.dp.toPx())
                        drawCircle(colors.primary, 5.dp.toPx(), Offset(left.toPx(), size.height / 2))
                    })
                }
            }
        }
    }
}

/** Ein Termin im Zeitplan: grau, mit einem Strich in der Farbe des Kalenders. */
@Composable
private fun Block(model: CalendarModel, e: Entry, day: LocalDate, minutes: Int, of: Int, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.clip(RoundedCornerShape(if (minutes < 45) 9.dp else 13.dp)).background(rowColor(model, e, colors.surfaceContainerHighest)).selectable({ model.tap(e) }) { model.select(model.selected + e.key) }
            .semantics { selected = e.key in model.selected }.padding(9.dp, if (minutes < 45) 3.dp else 6.dp),
    ) {
        Box(Modifier.width(4.dp).height(if (minutes < 55) 18.dp else 34.dp).background(accent(model, e.color), RoundedCornerShape(2.dp)))
        Column(Modifier.padding(start = 9.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = if (minutes < 55) 1 else if (of > 1) 3 else 2, overflow = TextOverflow.Ellipsis)
            if (minutes >= 55) Text(subText(model, e, day), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = if (of > 1) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
