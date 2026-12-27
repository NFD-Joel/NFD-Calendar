package com.xaytag.app.core

import java.time.LocalDate

/** Was andere Apps mit Erlaubnis sehen: frei oder nicht, und die Minute, in der der erste Termin beginnt. Kein Titel, kein Ort. */
data class DayInfo(val day: LocalDate, val free: Boolean, val first: Int?)

/** Es zählen Termine und Wochenzeiten mit Uhrzeit, die an dem Tag selbst beginnen. Ausgeblendete Kalender zählen nicht. */
fun dayInfos(items: List<Item>, calendars: List<Cal>, country: String, changes: Map<String, LocalDate?>, from: LocalDate, days: Long): List<DayInfo> {
    val free = FreeDays(items, calendars, country, changes)
    val all = Agenda(items, calendars, from, country, changes).range(from, from.plusDays(days - 1))
    return (0 until days).map { n ->
        val d = from.plusDays(n)
        DayInfo(d, d in free, all[d].orEmpty().filter { !it.allDay && it.day == d && (it.item?.kind == Kind.EVENT || it.lesson) }.minOfOrNull { it.start.hour * 60 + it.start.minute })
    }
}
