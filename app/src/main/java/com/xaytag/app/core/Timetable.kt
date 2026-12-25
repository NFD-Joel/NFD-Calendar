package com.xaytag.app.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Laufzeit des Stundenplans, abgelesen an seinen Stunden. */
fun term(lessons: List<Item>): Pair<LocalDate, LocalDate?>? =
    lessons.minOfOrNull { it.day }?.let { it to if (lessons.any { l -> l.until == null }) null else lessons.maxOf { l -> l.until!! } }

/** Setzt eine Stunde auf einen Wochentag, der erste Termin liegt am oder nach [from]. */
fun Item.onWeekday(weekday: DayOfWeek, from: LocalDate, until: LocalDate?): Item {
    val first = from.with(TemporalAdjusters.nextOrSame(weekday))
    return copy(start = first.atTime(start.toLocalTime()), end = first.atTime(end.toLocalTime()).let { if (it <= first.atTime(start.toLocalTime())) it.plusDays(1) else it }, until = until).clean()
}
