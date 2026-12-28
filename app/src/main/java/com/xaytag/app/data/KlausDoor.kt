package com.xaytag.app.data

import android.content.Intent
import android.provider.CalendarContract
import android.text.format.DateFormat
import com.xaytag.app.core.*
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale

/** Was eine andere App vorschlägt, als Eintrag ohne Kennung. Dazu die Wochentage, falls es mehrere sind. */
fun suggest(i: Intent, store: Store, now: LocalDateTime): Pair<Item, List<DayOfWeek>> {
    val zone = ZoneId.systemDefault()
    fun time(key: String) = i.getLongExtra(key, -1).takeIf { it in 0..4_102_444_800_000 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
    fun text(key: String, max: Int) = i.getStringExtra(key).orEmpty().trim().take(max)
    val task = i.getBooleanExtra("com.xaytag.TASK", false); val from = time(CalendarContract.EXTRA_EVENT_BEGIN_TIME); val to = time(CalendarContract.EXTRA_EVENT_END_TIME)
    val rule = i.getStringExtra(CalendarContract.Events.RRULE).orEmpty().split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val days = rule["BYDAY"].orEmpty().split(',').mapNotNull { d -> DayOfWeek.entries.firstOrNull { it.name.take(2) == d } }.distinct()
    val repeat = when (rule["FREQ"]) { "DAILY" -> "daily"; "WEEKLY" -> if (days.toSet() == (1..5).map(DayOfWeek::of).toSet()) "weekdays" else "weekly"; "MONTHLY" -> "monthly"; "YEARLY" -> "yearly"; else -> "" }
    val whole = i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false) || task && from == null
    val remind = if (i.getBooleanExtra("com.xaytag.REMIND", false)) listOf(0) else listOf(if (whole) store.remindDay else store.remindTimed).filter { it >= 0 }
    val start = (from ?: now.truncatedTo(ChronoUnit.HOURS).plusHours(1)).let { if (whole) it.toLocalDate().atStartOfDay() else it }
    val end = if (task) start else if (whole) maxOf(start, to?.let { if (from != null && it > from && it.toLocalTime() == LocalTime.MIDNIGHT) it.minusDays(1) else it }?.toLocalDate()?.atStartOfDay() ?: start) else to?.takeIf { it > start } ?: start.plusHours(1)
    val cals = store.calendars.filter { !it.fixed }
    return Item("", if (task) Kind.TASK else Kind.EVENT, text(CalendarContract.Events.TITLE, 300), start, end, allDay = whole, calendar = (cals.firstOrNull { it.shown } ?: cals.firstOrNull())?.id ?: PERSONAL,
        place = text(CalendarContract.Events.EVENT_LOCATION, 300), notes = text(CalendarContract.Events.DESCRIPTION, 5000), repeat = repeat, remind = remind) to if (repeat == "weekly") days else emptyList()
}

class KlausDoor : Door() {
    override suspend fun add(i: Intent): Done? {
        app.store.ready.await()
        val (item, days) = suggest(i, app.store, LocalDateTime.now())
        if (item.title.isEmpty()) return null
        // Mehrere Wochentage werden mehrere Einträge
        val list = days.ifEmpty { listOf(null) }.map { d ->
            val shift = if (d == null) 0L else ChronoUnit.DAYS.between(item.start.toLocalDate(), item.start.toLocalDate().with(TemporalAdjusters.nextOrSame(d)))
            item.copy(id = newId(), start = item.start.plusDays(shift), end = item.end.plusDays(shift)).clean()
        }.sortedBy { it.start }
        app.store.put(list); app.store.flush(); app.store.backup()
        val first = list[0]; val day = first.start.toLocalDate(); val today = LocalDate.now()
        val date = when (day) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy", Locale.ENGLISH)) }
        val time = if (first.allDay) "" else ", " + DateFormat.getTimeFormat(app).format(Date(first.start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))
        val again = when (first.repeat) { "" -> ""; "daily" -> ", every day"; "weekdays" -> ", Monday to Friday"; "weekly" -> if (list.size > 1) ", every " + list.joinToString { it.start.dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase) } else ", every week"; else -> ", ${first.repeat}" }
        return Done("${first.id}|$day", first.title, (if (first.kind == Kind.TASK) "Task: " else "") + date + time + again, list.joinToString(",") { it.id })
    }
    override suspend fun undo(what: String) { app.store.ready.await(); app.store.trash(what.split(',')); app.store.flush() }
}
