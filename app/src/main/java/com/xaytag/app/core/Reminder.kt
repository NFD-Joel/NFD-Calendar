package com.xaytag.app.core

import java.time.LocalDate
import java.time.LocalDateTime

val REMIND_TIMED = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 2880, 10080)
val REMIND_DAY = listOf(0, 1440, 2880, 10080)

fun remindName(minutes: Int, allDay: Boolean): String = when {
    allDay && minutes == 0 -> "On the day at 8:00"
    allDay -> "${span(minutes)} before at 8:00"
    minutes == 0 -> "At the start"
    else -> "${span(minutes)} before"
}

private fun span(m: Int): String {
    fun n(x: Int, name: String) = "$x $name${if (x == 1) "" else "s"}"
    return when {
        m % 10080 == 0 -> n(m / 10080, "week")
        m % 1440 == 0 -> n(m / 1440, "day")
        m % 60 == 0 -> n(m / 60, "hour")
        else -> n(m, "minute")
    }
}

data class Alarm(val item: Item, val day: LocalDate, val time: LocalDateTime)

/** Beginn eines Termins aus Sicht der Erinnerung. */
fun Item.base(on: LocalDate): LocalDateTime = if (allDay) on.atTime(MORNING / 60, MORNING % 60) else on.atTime(start.toLocalTime())

private fun Item.alarms(after: LocalDateTime, drops: (Item, LocalDate) -> Boolean): Sequence<Alarm> = remind.asSequence().flatMap { m ->
    days(after.toLocalDate()).filter { it !in done && !drops(this, it) }.map { Alarm(this, it, base(it).minusMinutes(m.toLong())) }.dropWhile { it.time <= after }.take(1)
}

/** Nächste Erinnerung nach [after]. */
fun nextAlarm(items: List<Item>, after: LocalDateTime, drops: (Item, LocalDate) -> Boolean = { _, _ -> false }): LocalDateTime? =
    items.asSequence().filter { it.trashed == null }.flatMap { it.alarms(after, drops) }.minOfOrNull { it.time }

/** Alles, was nach [after] und bis [now] fällig wurde. Je Termin nur einmal, auch wenn mehrere Erinnerungen dazu verpasst wurden. */
fun dueAlarms(items: List<Item>, after: LocalDateTime, now: LocalDateTime, drops: (Item, LocalDate) -> Boolean = { _, _ -> false }): List<Alarm> = items.filter { it.trashed == null }.flatMap { i ->
    i.remind.flatMap { m ->
        i.days(after.toLocalDate()).filter { it !in i.done && !drops(i, it) }.map { Alarm(i, it, i.base(it).minusMinutes(m.toLong())) }.takeWhile { it.time <= now }.filter { it.time > after }.toList()
    }
}.groupBy { it.item.id to it.day }.map { (_, l) -> l.maxBy { it.time } }.sortedBy { it.time }
