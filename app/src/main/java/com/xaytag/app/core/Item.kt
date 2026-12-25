package com.xaytag.app.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

enum class Kind { EVENT, TASK, BIRTHDAY }

/** Farben für Kalender, dieselben Namen in allen NFD-Apps. */
val COLORS = listOf("yellow", "orange", "red", "green", "teal", "violet")

/** Ist das Geburtsjahr unbekannt, steht dieses drin. Ein Schaltjahr, damit auch der 29. Februar geht. */
const val NO_YEAR = 1600

/** Zu dieser Zeit erinnern Einträge ohne Uhrzeit. */
const val MORNING = 8 * 60

/** Zeitstempel in Millisekunden brauchen nur Papierkorb und späterer Abgleich. Termine selbst haben Ortszeit: 14 Uhr bleibt 14 Uhr. */
data class Item(
    val id: String,
    val kind: Kind,
    val title: String,
    /** Bei ganztägigen Einträgen zählt nur das Datum, [end] ist dann der letzte Tag. */
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean = false,
    val calendar: String = PERSONAL,
    val place: String = "",
    val notes: String = "",
    val repeat: String = "",
    /** Letzter möglicher Tag der Serie. */
    val until: LocalDate? = null,
    /** Ausgelassene Tage der Serie. */
    val skip: Set<LocalDate> = emptySet(),
    /** Minuten vor dem Beginn. Ohne Uhrzeit zählt der Morgen als Beginn. */
    val remind: List<Int> = emptyList(),
    /** Aufgaben: welcher Termin an welchem Tag erledigt wurde. */
    val done: Map<LocalDate, LocalDate> = emptyMap(),
    val created: Long = 0,
    val modified: Long = 0,
    val trashed: Long? = null,
    val rev: Long = 0,
) {
    val day: LocalDate get() = start.toLocalDate()
    val length: Duration get() = Duration.between(start, end)
    val repeats: Boolean get() = repeat.isNotEmpty()
    val heading: String get() = title.ifBlank { if (kind == Kind.TASK) "Task" else if (kind == Kind.BIRTHDAY) "Birthday" else "Event" }

    /** Bringt unmögliche Angaben in Ordnung, egal ob sie aus der App oder aus einer Datei kommen. */
    fun clean(): Item {
        val s = if (allDay) day.atStartOfDay() else start.withSecond(0).withNano(0)
        var e = if (allDay) end.toLocalDate().atStartOfDay() else end.withSecond(0).withNano(0)
        if (e < s || kind != Kind.EVENT) e = s
        val r = if (kind == Kind.BIRTHDAY) "yearly" else cleanRepeat(repeat)
        return copy(
            start = s, end = e, allDay = allDay || kind == Kind.BIRTHDAY, repeat = r, until = until.takeIf { r.isNotEmpty() && kind != Kind.BIRTHDAY },
            skip = if (r.isEmpty()) emptySet() else skip, remind = remind.distinct().sorted(),
            calendar = when (kind) { Kind.TASK -> TASKS; Kind.BIRTHDAY -> BIRTHDAYS; else -> calendar.takeIf { it !in FIXED } ?: PERSONAL },
        )
    }
}

fun newId(): String = UUID.randomUUID().toString()

data class Cal(val id: String, val name: String, val color: String, val shown: Boolean = true) {
    val fixed get() = id in FIXED
}

const val PERSONAL = "personal"
const val TASKS = "tasks"
const val BIRTHDAYS = "birthdays"
const val HOLIDAYS = "holidays"

/** Diese drei gibt es immer. Man kann sie aus- und einschalten, aber nicht löschen. */
val FIXED = setOf(TASKS, BIRTHDAYS, HOLIDAYS)

val FIRST_CALENDARS = listOf(
    Cal(PERSONAL, "Personal", "violet"), Cal("work", "Work", "orange"), Cal("school", "School", "teal"),
    Cal(TASKS, "Tasks", ""), Cal(BIRTHDAYS, "Birthdays", "yellow"), Cal(HOLIDAYS, "Holidays", "red"),
)
