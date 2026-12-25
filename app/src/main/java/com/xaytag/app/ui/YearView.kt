package com.xaytag.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.LocalAccents
import com.xaytag.app.core.COLORS
import com.xaytag.app.core.COUNTRIES
import com.xaytag.app.core.HOLIDAYS
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val FIRST = 1900

@Composable
fun YearView(model: CalendarModel, months: Hits<YearMonth>) {
    val pager = rememberPagerState(model.day.year - FIRST) { 300 }
    syncPager(pager, model.day.year - FIRST) { p -> if (model.day.year != FIRST + p) model.day = inMonth(model, model.month().withYear(FIRST + p)) }
    var pick by remember { mutableStateOf(false) }
    val year = FIRST + pager.currentPage
    Column(Modifier.fillMaxSize()) {
        val country = COUNTRIES.firstOrNull { it.first == model.store.country }?.second?.takeIf { model.store.calendars.any { c -> c.id == HOLIDAYS && c.shown } }
        Header(year.toString(), if (country != null) "Holidays: $country" else "Tap a month to open it", { pick = true }) { HeaderButtons(model, year != model.today.year) }
        // Alle Zahlen werden einmal gesetzt und dann nur noch gezeichnet. 365 einzelne Texte wären beim Blättern zu langsam.
        val numbers = rememberNumbers(MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 13.sp))
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        // Nach oben und unten wie in einem langen Kalender, seitlich geht es genauso.
        VerticalPager(pager, Modifier.weight(1f).swipes(onSide = { model.day = inMonth(model, YearMonth.of(year + it, model.day.monthValue)) }, vertical = false), beyondViewportPageCount = neighbours(), key = { it }) { p ->
            val y = FIRST + p
            val agenda = model.agenda
            // Ein ganzes Jahr mit vielen Serien dauert etwas, deshalb im Hintergrund.
            val marks by produceState(emptyMap<LocalDate, List<String>>(), agenda, y) { value = withContext(Dispatchers.Default) { agenda.marks(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31)) } }
            Column(Modifier.fillMaxSize().padding(12.dp, 6.dp, 12.dp, 4.dp)) {
                for (row in 0..3) Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                    for (n in 1..3) {
                        val m = YearMonth.of(y, row * 3 + n)
                        Small(model, m, marks, numbers, Modifier.weight(1f).fillMaxHeight().then(if (p == pager.currentPage) Modifier.hit(months, m) else Modifier))
                    }
                }
            }
        }
    }
    if (pick) PickDate(model.day, "Go", { pick = false }) { model.day = it }
}

@Composable
private fun Small(model: CalendarModel, m: YearMonth, marks: Map<LocalDate, List<String>>, numbers: Numbers, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val accents = LocalAccents.current
    val lines = remember(accents, colors, model.store.accents) { COLORS.associateWith { (if (model.store.accents) accents.line(it) else null) ?: colors.outline } }
    val now = m == YearMonth.from(model.today)
    Column(modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Open") { model.zoom(View.MONTH, inMonth(model, m)) }.padding(5.dp, 8.dp, 5.dp, 2.dp)) {
        Text(m.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH), Modifier.padding(start = 4.dp, bottom = 4.dp), color = if (now) colors.primary else colors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width / 7
            val h = size.height / 6
            val before = offset(m.atDay(1), model.store.weekStart)
            for (d in 1..m.lengthOfMonth()) {
                val date = m.atDay(d)
                val at = before + d - 1
                val x = w * (at % 7)
                val y = h * (at / 7)
                val today = date == model.today
                val text = (if (today) numbers.bold else numbers.plain)[d - 1]
                if (today) drawRoundRect(colors.primaryContainer, Offset(x + 0.5f.dp.toPx(), y), Size(w - 1.dp.toPx(), h), CornerRadius(5.dp.toPx()))
                val top = y + (h - text.size.height - 3.dp.toPx()).coerceAtLeast(0f) / 2
                drawText(text, if (today) colors.onPrimaryContainer else if (date.dayOfWeek.value > 5) colors.onSurfaceVariant else colors.onSurface, Offset(x + (w - text.size.width) / 2, top))
                val list = marks[date] ?: continue
                val each = if (list.size == 1) 8.dp.toPx() else 4.dp.toPx()
                val gap = 1.5f.dp.toPx()
                var lx = x + (w - list.size * each - (list.size - 1) * gap) / 2
                val ly = (top + text.size.height + 1.dp.toPx()).coerceAtMost(y + h - 1.dp.toPx())
                list.forEach { c ->
                    drawLine(if (today) colors.onPrimaryContainer else lines[c] ?: colors.outline, Offset(lx + gap / 2, ly), Offset(lx + each - gap / 2, ly), 2.dp.toPx(), StrokeCap.Round)
                    lx += each + gap
                }
            }
        }
    }
}
