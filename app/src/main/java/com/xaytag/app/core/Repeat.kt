package com.xaytag.app.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Wiederholung als Text, so steht sie auch in der Datenbank. */
val REPEATS = listOf(
    "" to "Does not repeat", "daily" to "Every day", "weekdays" to "Monday to Friday", "weekly" to "Every week",
    "weekly2" to "Every 2 weeks", "monthly" to "Every month", "yearly" to "Every year",
)

fun cleanRepeat(text: String): String = text.takeIf { r -> REPEATS.any { it.first == r } } ?: ""
fun repeatName(repeat: String): String = REPEATS.first { it.first == cleanRepeat(repeat) }.second

private fun weekend(d: LocalDate) = d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY

/** Der n-te mögliche Tag. Immer vom ersten aus gerechnet: Nach dem 28. Februar kommt wieder der 31. */
private fun Item.nth(n: Long): LocalDate = when (repeat) {
    "daily", "weekdays" -> day.plusDays(n)
    "weekly" -> day.plusWeeks(n)
    "weekly2" -> day.plusWeeks(2 * n)
    "monthly" -> YearMonth.from(day).plusMonths(n).let { it.atDay(minOf(day.dayOfMonth, it.lengthOfMonth())) }
    "yearly" -> YearMonth.from(day).plusYears(n).let { it.atDay(minOf(day.dayOfMonth, it.lengthOfMonth())) }
    else -> day
}

private fun Item.guess(from: LocalDate): Long = when (repeat) {
    "daily", "weekdays" -> ChronoUnit.DAYS.between(day, from)
    "weekly" -> ChronoUnit.DAYS.between(day, from) / 7
    "weekly2" -> ChronoUnit.DAYS.between(day, from) / 14
    "monthly" -> ChronoUnit.MONTHS.between(YearMonth.from(day), YearMonth.from(from))
    else -> ChronoUnit.YEARS.between(YearMonth.from(day), YearMonth.from(from))
}.minus(1).coerceAtLeast(0)

/** Tage, an denen der Eintrag beginnt, ab [from]. Ohne Ende, wenn die Serie keines hat. */
fun Item.days(from: LocalDate): Sequence<LocalDate> {
    if (!repeats) return if (day >= from) sequenceOf(day) else emptySequence()
    return generateSequence(guess(from)) { it + 1 }.map { nth(it) }
        .takeWhile { it.year < 9000 && (until == null || it <= until) }
        .filter { it >= from && it !in skip && (repeat != "weekdays" || !weekend(it)) }
}

/** Gibt es an diesem Tag einen Termin der Serie? */
fun Item.on(date: LocalDate): Boolean = days(date).firstOrNull() == date

/** Letzter Termin vor [before]. */
fun Item.lastBefore(before: LocalDate): LocalDate? {
    if (!repeats) return day.takeIf { it < before }
    var n = guess(before) + 3
    while (n >= 0) {
        val d = nth(n--)
        if (d < before && d !in skip && (until == null || d <= until) && (repeat != "weekdays" || !weekend(d))) return d
    }
    return null
}
