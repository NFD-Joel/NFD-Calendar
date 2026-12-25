package com.xaytag.app.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Ein Eintrag, wie er an einem Tag zu sehen ist. */
data class Entry(
    val item: Item?,
    val holiday: Holiday?,
    /** Beginn dieses einen Termins der Serie. Zusammen mit der ID eindeutig. */
    val day: LocalDate,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val color: String,
    /** Offene Aufgabe von früher, die auf heute gewandert ist. */
    val late: Boolean = false,
    val done: Boolean = false,
) {
    val key: String get() = if (item != null) "${item.id}|$day" else "holiday|${holiday!!.key}"
    val title: String get() = item?.open ?: holiday!!.name
    /** Feiertage und Kontakte lassen sich nicht auswählen, denn sie gehören nicht der App. */
    val pickable: Boolean get() = item != null && !item.contact
    val lesson: Boolean get() = item?.kind == Kind.LESSON
    val task: Boolean get() = item?.kind == Kind.TASK
    val lastDay: LocalDate get() = if (allDay || end == start) end.toLocalDate() else end.minusNanos(1).toLocalDate()
    /** Wird an diesem Geburtstag so alt. */
    val age: Int? get() = item?.takeIf { it.kind == Kind.BIRTHDAY && it.day.year != NO_YEAR }?.let { day.year - it.day.year }?.takeIf { it > 0 }
}

fun occurrence(item: Item, day: LocalDate, color: String = ""): Entry {
    val start = day.atTime(item.start.toLocalTime())
    val end = if (item.allDay) day.plusDays(ChronoUnit.DAYS.between(item.day, item.end.toLocalDate())).atStartOfDay() else start.plus(item.length)
    return Entry(item, null, day, start, end, item.allDay, color, done = day in item.done)
}

/** Tage ohne Stundenplan: Ferien und, wenn sie eingeschaltet sind, Feiertage. */
class FreeDays(items: List<Item>, calendars: List<Cal>, private val country: String, private val changes: Map<String, LocalDate?>) {
    private val breaks = items.filter { it.kind == Kind.BREAK && it.trashed == null }.map { it.day..it.end.toLocalDate() }
    private val on = country.isNotEmpty() && calendars.any { it.id == HOLIDAYS && it.shown }
    private val years = java.util.concurrent.ConcurrentHashMap<Int, Set<LocalDate>>()
    val timetable = calendars.none { it.id == TIMETABLE && !it.shown }

    operator fun contains(day: LocalDate): Boolean = breaks.any { day in it } ||
        on && day in years.getOrPut(day.year) { holidays(country, LocalDate.of(day.year, 1, 1), LocalDate.of(day.year, 12, 31), changes).mapTo(HashSet()) { it.day } }

    /** Findet dieser Termin nicht statt? */
    fun drops(i: Item, day: LocalDate): Boolean = i.kind == Kind.LESSON && (!timetable || day in this)
}

/** Sucht für einen Zeitraum alles zusammen, was an jedem Tag steht. */
class Agenda(
    private val items: List<Item>, calendars: List<Cal>, private val today: LocalDate,
    private val country: String, private val changes: Map<String, LocalDate?>,
) {
    private val shown = calendars.filter { it.shown }.associateBy { it.id }
    private val free = FreeDays(items, calendars, country, changes)
    private val known = calendars.mapTo(HashSet()) { it.id }

    private fun visible(i: Item): Cal? = shown[i.calendar] ?: Cal(PERSONAL, "", "").takeIf { i.calendar !in known }

    /** Offener Termin einer Aufgabe aus der Vergangenheit, der heute noch zu tun ist. Bei Serien nur der letzte. */
    private fun late(i: Item): LocalDate? = i.lastBefore(today)?.takeIf { it !in i.done && !i.on(today) }

    private fun entries(i: Item, from: LocalDate, to: LocalDate): List<Entry> {
        val color = (visible(i) ?: return emptyList()).color
        if (i.kind == Kind.LESSON) return if (!free.timetable) emptyList() else i.days(from).takeWhile { it <= to }.filter { it !in free }.map { occurrence(i, it, color) }.toList()
        if (i.kind != Kind.TASK) {
            val extra = occurrence(i, i.day).let { ChronoUnit.DAYS.between(it.day, it.lastDay) }
            return i.days(from.minusDays(extra)).takeWhile { it <= to }.map { occurrence(i, it, color) }.toList()
        }
        val list = i.days(maxOf(from, today)).takeWhile { it <= to }.filter { it !in i.done }.map { occurrence(i, it, color) }.toMutableList()
        // Erledigtes steht an dem Tag, an dem es erledigt wurde, nie vor dem eigentlichen Termin.
        i.done.filter { (due, on) -> maxOf(due, on) in from..to }.keys.forEach { list += occurrence(i, it, color) }
        if (today in from..to) late(i)?.let { list += occurrence(i, it, color).copy(late = true) }
        return list
    }

    private fun placed(e: Entry): LocalDate = when {
        e.late -> today
        e.done -> maxOf(e.day, e.item!!.done.getValue(e.day))
        else -> e.day
    }

    /** Jeder Tag mit seinen Einträgen. Mehrtägiges steht an jedem Tag, außer [once]. */
    fun range(from: LocalDate, to: LocalDate, once: Boolean = false, lessons: Boolean = true): Map<LocalDate, List<Entry>> =
        collect(from, to, once, lessons).onEach { (day, list) -> if (list.size > 1) list.sortWith(order(day)) }

    private fun collect(from: LocalDate, to: LocalDate, once: Boolean, lessons: Boolean): Map<LocalDate, MutableList<Entry>> {
        val map = sortedMapOf<LocalDate, MutableList<Entry>>()
        fun put(day: LocalDate, e: Entry) { if (day in from..to) map.getOrPut(day) { ArrayList() } += e }
        shown[HOLIDAYS]?.let { cal ->
            if (country.isNotEmpty()) holidays(country, from, to, changes).forEach { h ->
                put(h.day, Entry(null, h, h.day, h.day.atStartOfDay(), h.day.atStartOfDay(), true, cal.color))
            }
        }
        for (i in items) {
            if (i.trashed != null || !lessons && i.kind == Kind.LESSON) continue
            for (e in entries(i, from, to)) {
                if (e.task) { put(placed(e), e); continue }
                val first = maxOf(e.day, from)
                if (once) { put(first, e); continue }
                var d = first
                while (d <= e.lastDay && d <= to) { put(d, e); d = d.plusDays(1) }
            }
        }
        return map
    }

    private fun order(day: LocalDate): Comparator<Entry> = compareBy<Entry>(
        { if (it.allDay && !it.task) 0 else if (it.allDay || it.late) 1 else 2 }, { it.task && it.done && it.allDay },
        { if (it.holiday != null) 0 else 1 }, { if (it.start.toLocalDate() < day && !it.task) day.atStartOfDay() else it.start }, { it.title.lowercase() },
    )

    /** Farben der Striche unter den Tageszahlen, höchstens drei. Grau steht für Aufgaben. */
    fun marks(from: LocalDate, to: LocalDate): Map<LocalDate, List<String>> =
        // Sortieren ist das Teuerste daran und nur nötig, wenn es mehrere Farben sind.
        // Der Stundenplan bekommt keine Striche, sonst wäre jeder Tag markiert. Ferien auch nicht.
        collect(from, to, false, false).mapValues { (day, all) ->
            val l = all.filter { !it.done && it.item?.kind != Kind.BREAK }
            val colors = l.mapTo(LinkedHashSet()) { it.color }
            if (colors.size < 2) colors.toList() else l.sortedWith(order(day)).map { it.color }.distinct().sortedBy { it.isEmpty() }.take(3)
        }.filterValues { it.isNotEmpty() }
}

/** Termine, die sich überschneiden, teilen sich die Breite. Ergebnis: Spalte und Anzahl der Spalten. */
fun columns(list: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
    val order = list.indices.sortedWith(compareBy({ list[it].first }, { -list[it].second }))
    val place = arrayOfNulls<Pair<Int, Int>>(list.size)
    var group = ArrayList<Int>()
    val ends = ArrayList<Int>()
    val column = IntArray(list.size)
    fun close() {
        group.forEach { place[it] = column[it] to ends.size }
        group = ArrayList(); ends.clear()
    }
    for (i in order) {
        val (from, to) = list[i]
        if (ends.isNotEmpty() && ends.all { it <= from }) close()
        val free = ends.indexOfFirst { it <= from }
        column[i] = if (free >= 0) free else ends.size
        if (free >= 0) ends[free] = to else ends += to
        group += i
    }
    close()
    return place.map { it!! }
}
