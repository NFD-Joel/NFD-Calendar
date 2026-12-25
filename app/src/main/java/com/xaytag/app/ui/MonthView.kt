package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.xaytag.app.core.Entry
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.drop

private const val FIRST_YEAR = 1900
private fun page(m: YearMonth) = (m.year - FIRST_YEAR) * 12 + m.monthValue - 1
private fun monthAt(page: Int) = YearMonth.of(FIRST_YEAR + page / 12, page % 12 + 1)

/** Hält Pager und gewählten Tag zusammen, in beide Richtungen. */
@Composable
fun syncPager(pager: PagerState, wanted: Int, onPage: (Int) -> Unit) {
    val page by rememberUpdatedState(onPage)
    LaunchedEffect(wanted) { if (pager.settledPage != wanted) if (kotlin.math.abs(pager.settledPage - wanted) == 1) pager.animateScrollToPage(wanted) else pager.scrollToPage(wanted) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { page(it) } }
}

fun weekDays(model: CalendarModel): List<DayOfWeek> = (0L..6L).map { DayOfWeek.of(model.store.weekStart).plus(it) }
/** Leere Felder vor dem Ersten. */
fun offset(first: LocalDate, weekStart: Int) = (first.dayOfWeek.value - weekStart + 7) % 7

@Composable
fun MonthView(model: CalendarModel) {
    val pager = rememberPagerState(page(model.month())) { 300 * 12 }
    syncPager(pager, page(model.month())) { p -> if (page(model.month()) != p) model.day = inMonth(model, monthAt(p)) }
    var pick by remember { mutableStateOf(false) }
    val shown = monthAt(pager.currentPage)
    val numbers = rememberNumbers(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium))
    Column(Modifier.fillMaxSize()) {
        Header(shown.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH), shown.year.toString(), { pick = true }) { HeaderButtons(model, model.day != model.today) }
        HorizontalPager(pager, Modifier.weight(1f).swipes({ model.zoom(View.DAY) }, { model.zoom(View.YEAR) }), beyondViewportPageCount = neighbours(), key = { it }) { p -> MonthPage(model, numbers, monthAt(p)) }
    }
    if (pick) PickDate(model.day, "Go", { pick = false }) { model.day = it }
}

@Composable
private fun MonthPage(model: CalendarModel, numbers: Numbers, month: YearMonth) {
    val agenda = model.agenda
    val marks = remember(agenda, month) { agenda.marks(month.atDay(1), month.atEndOfMonth()) }
    // Beim Blättern zeigt die Nachbarseite schon den Tag, der gleich gewählt ist.
    val day = inMonth(model, month)
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Card(Modifier) {
            Column(Modifier.padding(6.dp, 8.dp, 6.dp, 6.dp)) {
                WeekNames(model)
                val before = offset(month.atDay(1), model.store.weekStart)
                for (week in 0 until (before + month.lengthOfMonth() + 6) / 7) Row(Modifier.fillMaxWidth()) {
                    for (n in 0..6) {
                        val d = week * 7 + n - before + 1
                        Box(Modifier.weight(1f), Alignment.Center) {
                            if (d in 1..month.lengthOfMonth()) month.atDay(d).let { DayCell(model, numbers, it, it == day, marks[it].orEmpty()) { model.clear(); model.day = it } }
                        }
                    }
                }
            }
        }
        Text(dayText(day, model.today), Modifier.padding(8.dp, 14.dp, 8.dp, 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
        val list = remember(agenda, day) { agenda.range(day, day)[day].orEmpty() }
        if (list.isEmpty()) Text("Nothing planned", Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
        else {
            val hits = remember(day) { Hits<String>() }
            val keys = list.filter { it.item != null }.map { it.key }
            Fitting(
                list, Modifier.weight(1f).hitRoot(hits).dragSelect(rememberScrollState(), keys, model.selected, hits::find, model::select),
                { e -> EntryRow(model, e, day, Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(18.dp)).hit(hits, e.key.takeIf { e.item != null })) },
            ) { more ->
                Text(
                    "$more more", Modifier.clip(RoundedCornerShape(12.dp)).clickable { model.zoom(View.DAY) }.padding(12.dp, 8.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
fun WeekNames(model: CalendarModel) = Row(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
    weekDays(model).forEach { Text(it.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), Modifier.weight(1f), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall) }
}

/** Zahlen 1 bis 31, einmal gesetzt. Beim Blättern wird dann nur noch gezeichnet. */
class Numbers(val plain: List<TextLayoutResult>, val bold: List<TextLayoutResult>)

@Composable
fun rememberNumbers(style: androidx.compose.ui.text.TextStyle): Numbers {
    val measurer = rememberTextMeasurer(0)
    return remember(measurer, style) { Numbers((1..31).map { measurer.measure("$it", style) }, (1..31).map { measurer.measure("$it", style.copy(fontWeight = FontWeight.Bold)) }) }
}

/** Eine Tageszahl mit ihren Strichen. Gewählt ist blau, heute hat blaue Schrift. */
@Composable
fun DayCell(model: CalendarModel, numbers: Numbers, d: LocalDate, on: Boolean, marks: List<String>, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val today = d == model.today
    val lines = marks.map { if (on) colors.onPrimaryContainer else accent(model, it) }
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).then(if (on) Modifier.background(colors.primaryContainer) else Modifier).clickable(onClick = onClick)
            .semantics { selected = on; contentDescription = dayText(d) + if (today) ", today" else "" }.drawBehind {
                val text = (if (on || today) numbers.bold else numbers.plain)[d.dayOfMonth - 1]
                val top = (size.height - text.size.height - 4.dp.toPx()) / 2
                drawText(text, if (on) colors.onPrimaryContainer else if (today) colors.primary else colors.onSurface, Offset((size.width - text.size.width) / 2, top))
                val each = (if (lines.size == 1) 12 else 8).dp.toPx()
                val gap = 2.dp.toPx()
                var x = (size.width - lines.size * each - (lines.size - 1) * gap) / 2
                lines.forEach { drawRoundRect(it, Offset(x, top + text.size.height + 1.dp.toPx()), Size(each, 3.dp.toPx()), CornerRadius(1.5f.dp.toPx())); x += each + gap }
            },
    )
}

/** Nachbarseiten erst nach dem Start vorbereiten. So ist beides schnell, Öffnen und Blättern. */
@Composable
fun neighbours(): Int {
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(400); n = 1 }
    return n
}

/** Zeigt so viele Einträge, wie hinpassen, darunter, wie viele noch fehlen. Hier scrollt nichts, denn Hochwischen öffnet den Tag. */
@Composable
private fun Fitting(list: List<Entry>, modifier: Modifier, row: @Composable (Entry) -> Unit, more: @Composable (Int) -> Unit) = SubcomposeLayout(modifier.fillMaxWidth()) { c ->
    val wide = Constraints(0, c.maxWidth, 0, Constraints.Infinity)
    val rows = subcompose("rows") { list.forEach { e -> key(e.key) { Box { row(e) } } } }.map { it.measure(wide) }
    val all = rows.sumOf { it.height }
    var count = rows.size
    var rest = if (all <= c.maxHeight) emptyList() else subcompose("more") { more(rows.size) }.map { it.measure(wide) }
    if (all > c.maxHeight) {
        val space = c.maxHeight - (rest.maxOfOrNull { it.height } ?: 0)
        var used = 0
        count = 0
        while (count < rows.size && used + rows[count].height <= space) used += rows[count++].height
        rest = subcompose("text") { more(rows.size - count) }.map { it.measure(wide) }
    }
    layout(c.maxWidth, c.maxHeight) {
        var y = 0
        for (i in 0 until count) { rows[i].place(0, y); y += rows[i].height }
        rest.forEach { it.place(0, y) }
    }
}
