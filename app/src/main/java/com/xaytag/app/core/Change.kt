package com.xaytag.app.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Wie viel einer Serie eine Änderung betrifft. */
enum class Scope { ONE, FOLLOWING, ALL }

/** Verschiebt einen ganzen Eintrag um Tage. */
fun Item.shift(days: Long): Item = if (days == 0L) this else copy(
    start = start.plusDays(days), end = end.plusDays(days), until = until?.plusDays(days),
    skip = skip.mapTo(LinkedHashSet()) { it.plusDays(days) }, done = done.mapKeys { it.key.plusDays(days) },
)

/** Eine einzelne verschobene Stunde ist ein normaler Termin, so fällt sie im Kalender auch auf. */
private fun Kind.alone() = if (this == Kind.LESSON) Kind.EVENT else this

/** Dieser eine Termin als eigener Eintrag, mit neuer ID. */
fun single(old: Item, day: LocalDate): Item {
    val e = occurrence(old, day)
    return old.copy(id = newId(), kind = old.kind.alone(), start = e.start, end = e.end, repeat = "", until = null, skip = emptySet(), done = old.done.filterKeys { it == day }, rev = 0)
}

/**
 * Speichert [new] (so wie im Formular, also mit dem Datum des bearbeiteten Termins) an der Stelle von [old].
 * [day] ist der bearbeitete Termin. Liefert alle Einträge, die zu speichern sind.
 */
fun edit(old: Item, day: LocalDate, new: Item, scope: Scope): List<Item> {
    if (!old.repeats) return listOf(new.copy(id = old.id, done = moveDone(old, new)).clean())
    val moved = ChronoUnit.DAYS.between(day, new.day)
    return when (scope) {
        Scope.ONE -> listOf(
            old.copy(skip = old.skip + day, done = old.done - day),
            new.copy(id = newId(), kind = new.kind.alone(), repeat = "", until = null, skip = emptySet(), done = old.done[day]?.let { mapOf(new.day to it) }.orEmpty(), rev = 0).clean(),
        )
        Scope.FOLLOWING -> {
            if (old.lastBefore(day) == null) return edit(old, day, new, Scope.ALL)
            listOf(
                old.copy(until = day.minusDays(1), skip = old.skip.filterTo(LinkedHashSet()) { it < day }, done = old.done.filterKeys { it < day }),
                new.copy(
                    id = newId(), skip = old.skip.filter { it >= day }.mapTo(LinkedHashSet()) { it.plusDays(moved) },
                    done = old.done.filterKeys { it >= day }.mapKeys { it.key.plusDays(moved) }, rev = 0,
                ).clean(),
            )
        }
        Scope.ALL -> {
            // Der Beginn der Serie bleibt, nur um so viel verschoben wie dieser Termin.
            val first = old.day.plusDays(moved)
            val length = ChronoUnit.DAYS.between(new.day, new.end.toLocalDate())
            listOf(new.copy(
                id = old.id, start = first.atTime(new.start.toLocalTime()), end = first.plusDays(length).atTime(new.end.toLocalTime()),
                skip = old.skip.mapTo(LinkedHashSet()) { it.plusDays(moved) }, done = old.done.mapKeys { it.key.plusDays(moved) },
            ).clean())
        }
    }
}

private fun moveDone(old: Item, new: Item) = if (old.done.isEmpty()) emptyMap() else mapOf(new.day to old.done.values.last())

/** Löscht einen Termin. null: der ganze Eintrag gehört in den Papierkorb. */
fun remove(old: Item, day: LocalDate, scope: Scope): Item? = when {
    !old.repeats || scope == Scope.ALL -> null
    scope == Scope.FOLLOWING -> if (old.lastBefore(day) == null) null else old.copy(until = day.minusDays(1))
    else -> old.copy(skip = old.skip + day, done = old.done - day).takeIf { it.days(it.day).any() }
}

/** Haken setzen oder wegnehmen. */
fun toggle(old: Item, day: LocalDate, today: LocalDate): Item = old.copy(done = if (day in old.done) old.done - day else old.done + (day to today))
