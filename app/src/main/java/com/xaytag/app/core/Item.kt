package com.xaytag.app.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** LESSON: fester Termin im Stundenplan, immer wöchentlich. BREAK: Ferien, in denen der Stundenplan ausfällt. */
enum class Kind { EVENT, TASK, BIRTHDAY, LESSON, BREAK }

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
    /** Der Titel ist nur nach dem Entsperren zu sehen. */
    val locked: Boolean = false,
) {
    val day: LocalDate get() = start.toLocalDate()
    val length: Duration get() = Duration.between(start, end)
    val repeats: Boolean get() = repeat.isNotEmpty()
    val heading: String get() = title.ifBlank { when (kind) { Kind.TASK -> "Task"; Kind.BIRTHDAY -> "Birthday"; Kind.LESSON -> "Weekly hours"; Kind.BREAK -> "Break"; else -> "Event" } }
    /** Was jeder sehen darf, in Listen, Benachrichtigungen und im Widget. */
    val open: String get() = if (!locked) heading else if (kind == Kind.TASK) "Locked task" else if (kind == Kind.BIRTHDAY) "Locked birthday" else "Locked event"
    /** Kommt aus den Kontakten des Handys und lässt sich nur dort ändern. */
    val contact: Boolean get() = id.startsWith(CONTACT)

    /** Bringt unmögliche Angaben in Ordnung, egal ob sie aus der App oder aus einer Datei kommen. */
    fun clean(): Item {
        val whole = kind == Kind.BIRTHDAY || kind == Kind.BREAK || allDay && kind != Kind.LESSON
        val s = if (whole) day.atStartOfDay() else start.withSecond(0).withNano(0)
        var e = if (whole) end.toLocalDate().atStartOfDay() else end.withSecond(0).withNano(0)
        if (e < s || kind == Kind.TASK || kind == Kind.BIRTHDAY) e = s
        val r = when (kind) { Kind.BIRTHDAY -> "yearly"; Kind.LESSON -> "weekly"; Kind.BREAK -> ""; else -> cleanRepeat(repeat) }
        return copy(
            start = s, end = e, allDay = whole, repeat = r, until = until.takeIf { r.isNotEmpty() && kind != Kind.BIRTHDAY },
            skip = if (r.isEmpty()) emptySet() else skip, remind = remind.distinct().sorted(),
            calendar = when (kind) { Kind.TASK -> TASKS; Kind.BIRTHDAY -> BIRTHDAYS; Kind.BREAK -> TIMETABLE; else -> calendar.takeIf { it !in FIXED } ?: PERSONAL },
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
const val TIMETABLE = "timetable"
const val CONTACT = "contact:"

/** Diese gibt es immer. Man kann sie aus- und einschalten, aber nicht löschen. */
val FIXED = setOf(TASKS, BIRTHDAYS, HOLIDAYS, TIMETABLE)

val FIRST_CALENDARS = listOf(
    Cal(PERSONAL, "Personal", "violet"), Cal("work", "Work", "orange"), Cal("school", "School", "teal"),
    Cal(TASKS, "Tasks", ""), Cal(BIRTHDAYS, "Birthdays", "yellow"), Cal(HOLIDAYS, "Holidays", "red"), Cal(TIMETABLE, "Weekly hours", ""),
)
