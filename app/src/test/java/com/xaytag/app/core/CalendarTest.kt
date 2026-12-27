package com.xaytag.app.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun t(s: String) = LocalDateTime.parse(s)
    private fun event(title: String, start: String, end: String, repeat: String = "") = Item(title, Kind.EVENT, title, t(start), t(end), repeat = repeat).clean()
    private fun day(title: String, from: String, to: String = from, repeat: String = "") = Item(title, Kind.EVENT, title, d(from).atStartOfDay(), d(to).atStartOfDay(), true, repeat = repeat).clean()
    private fun task(title: String, day: String, repeat: String = "") = Item(title, Kind.TASK, title, d(day).atStartOfDay(), d(day).atStartOfDay(), true, repeat = repeat).clean()
    private fun agenda(vararg i: Item, today: String = "2027-01-12", country: String = "", cals: List<Cal> = FIRST_CALENDARS) = Agenda(i.toList(), cals, d(today), country, emptyMap())
    private fun Item.list(from: String, n: Int) = days(d(from)).take(n).map { it.toString() }.toList()

    @Test fun repeats() {
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"), event("a", "2027-01-31T10:00", "2027-01-31T11:00", "monthly").list("2027-01-01", 4))
        assertEquals(listOf("2028-02-29", "2029-02-28"), day("a", "2024-02-29", repeat = "yearly").list("2027-03-01", 2))
        assertEquals(listOf("2027-01-15", "2027-01-18"), event("a", "2027-01-04T08:00", "2027-01-04T09:00", "weekdays").list("2027-01-15", 2))
        assertEquals(listOf("2027-01-18", "2027-02-01"), event("a", "2027-01-04T08:00", "2027-01-04T09:00", "weekly2").list("2027-01-05", 2))
        val w = event("a", "2027-01-05T08:00", "2027-01-05T09:00", "weekly").copy(until = d("2027-01-26"), skip = setOf(d("2027-01-12")))
        assertEquals(listOf("2027-01-05", "2027-01-19", "2027-01-26"), w.list("2020-01-01", 9))
        assertEquals(d("2027-01-05"), w.lastBefore(d("2027-01-13")))
        assertEquals(d("2027-01-26"), w.lastBefore(d("2030-01-13")))
        assertNull(w.lastBefore(d("2027-01-05")))
    }

    /** Vergleicht das Springen in Serien mit stumpfem Durchzählen. */
    @Test fun repeatsAgainstCounting() {
        for ((kind, _) in REPEATS.drop(1)) for (start in listOf("2026-12-31", "2027-01-29", "2027-02-28", "2027-05-01")) {
            val i = day("x", start, repeat = kind)
            val all = i.days(i.day).takeWhile { it.year < 2032 }.toList()
            assertEquals(all, all.distinct().sorted())
            var x = d("2026-12-01")
            while (x.year < 2030) {
                assertEquals("$kind $start $x", all.firstOrNull { it >= x }, i.days(x).first())
                assertEquals("$kind $start $x", all.lastOrNull { it < x }, i.lastBefore(x))
                x = x.plusDays(1)
            }
        }
    }

    @Test fun severalDays() {
        val a = agenda(day("Trip", "2027-01-16", "2027-01-18"), event("Night", "2027-01-20T22:00", "2027-01-21T06:00"), event("Late", "2027-01-22T22:00", "2027-01-23T00:00"))
        assertEquals(listOf("2027-01-17", "2027-01-18", "2027-01-20", "2027-01-21", "2027-01-22"), a.range(d("2027-01-17"), d("2027-01-31")).keys.map { it.toString() })
        assertEquals(listOf("2027-01-17", "2027-01-20", "2027-01-22"), a.range(d("2027-01-17"), d("2027-01-31"), once = true).keys.map { it.toString() })
    }

    @Test fun tasksMoveToToday() {
        val open = task("Order", "2027-01-10")
        val a = agenda(open)
        assertTrue(a.range(d("2027-01-10"), d("2027-01-11")).isEmpty())
        val e = a.range(d("2027-01-12"), d("2027-01-12")).getValue(d("2027-01-12")).single()
        assertTrue(e.late); assertEquals(d("2027-01-10"), e.day)
        val done = toggle(open, d("2027-01-10"), d("2027-01-12"))
        val b = agenda(done, today = "2027-01-15").range(d("2027-01-01"), d("2027-01-31"))
        assertEquals(setOf(d("2027-01-12")), b.keys); assertTrue(b.values.single().single().done)
        assertEquals(open, toggle(done, d("2027-01-10"), d("2027-01-15")))
        // Früher erledigt: bleibt an ihrem Tag
        assertEquals(setOf(d("2027-01-20")), agenda(toggle(task("x", "2027-01-20"), d("2027-01-20"), d("2027-01-12"))).range(d("2027-01-01"), d("2027-01-31")).keys)
    }

    @Test fun repeatedTasks() {
        val weekly = task("Clean", "2027-01-04", "weekly")
        fun days(i: Item) = agenda(i).range(d("2027-01-01"), d("2027-01-31")).mapValues { (_, l) -> l.map { "${it.day}${if (it.late) " late" else ""}" } }.mapKeys { it.key.toString() }
        assertEquals(mapOf("2027-01-12" to listOf("2027-01-11 late"), "2027-01-18" to listOf("2027-01-18"), "2027-01-25" to listOf("2027-01-25")), days(weekly))
        assertFalse("2027-01-12 late" in days(toggle(weekly, d("2027-01-11"), d("2027-01-11"))).values.flatten())
        // Täglich: die von gestern steht nicht zusätzlich da
        assertEquals(1, agenda(task("Daily", "2027-01-01", "daily")).range(d("2027-01-12"), d("2027-01-12")).values.single().size)
    }

    @Test fun orderAndMarks() {
        val a = agenda(event("B", "2027-01-12T14:00", "2027-01-12T15:00").copy(calendar = "work"), event("A", "2027-01-12T08:00", "2027-01-12T09:00").copy(calendar = "school"), task("T", "2027-01-12"), day("Free", "2027-01-12"))
        assertEquals(listOf("Free", "T", "A", "B"), a.range(d("2027-01-12"), d("2027-01-12")).values.single().map { it.title })
        assertEquals(listOf("violet", "teal", "orange"), a.marks(d("2027-01-01"), d("2027-01-31")).values.single())
        assertEquals(listOf(""), agenda(task("T", "2027-01-20")).marks(d("2027-01-01"), d("2027-01-31")).values.single())
        val hidden = FIRST_CALENDARS.map { if (it.id == TASKS) it.copy(shown = false) else it }
        assertTrue(agenda(task("T", "2027-01-20"), cals = hidden).marks(d("2027-01-01"), d("2027-01-31")).isEmpty())
    }

    @Test fun birthdays() {
        val b = Item("m", Kind.BIRTHDAY, "Martin", t("2003-01-20T00:00"), t("2003-01-20T00:00")).clean()
        val e = agenda(b).range(d("2027-01-01"), d("2027-12-31")).values.single().single()
        assertEquals(24, e.age); assertEquals(BIRTHDAYS, e.item!!.calendar)
        assertNull(occurrence(b.copy(start = t("1600-01-20T00:00"), end = t("1600-01-20T00:00")), d("2027-01-20")).age)
    }

    @Test fun holidaysOfParaguay() {
        assertEquals("2027-03-28", easter(2027).toString()); assertEquals("2026-04-05", easter(2026).toString()); assertEquals("2038-04-25", easter(2038).toString())
        assertEquals(
            listOf("2027-01-01", "2027-03-01", "2027-03-25", "2027-03-26", "2027-05-01", "2027-05-14", "2027-05-15", "2027-06-12", "2027-08-15", "2027-09-29", "2027-12-08", "2027-12-25"),
            holidays("PY", 2027).map { it.day.toString() },
        )
        assertEquals("2026-11-26", holidays("US", 2026).first { it.name == "Thanksgiving Day" }.day.toString())
        assertEquals("2026-06-15", holidays("AR", 2026).first { it.name == "Güemes Day" }.day.toString())
        for ((c, _) in COUNTRIES) for (y in 2020..2040) holidays(c, y).let { l -> assertTrue(l.size >= 4); assertEquals(l.size, l.map { it.key }.distinct().size) }
        assertTrue(holidays("", 2027).isEmpty())
        val h = holidays("PY", 2027).first { it.name == "Chaco Armistice Day" }
        val moved = holidays("PY", d("2027-06-01"), d("2027-06-30"), mapOf(h.key to d("2027-06-14")))
        assertEquals("2027-06-14", moved.single().day.toString()); assertEquals(h.key, moved.single().key)
        assertTrue(holidays("PY", d("2027-06-01"), d("2027-06-30"), mapOf(h.key to null)).isEmpty())
    }

    @Test fun editSeries() {
        val s = event("S", "2027-01-05T08:00", "2027-01-05T09:00", "weekly")
        val form = s.copy(title = "New", start = t("2027-01-20T10:00"), end = t("2027-01-20T12:00"))
        val at = d("2027-01-19")
        fun all(l: List<Item>) = Agenda(l, FIRST_CALENDARS, d("2027-01-01"), "", emptyMap()).range(d("2027-01-01"), d("2027-02-05")).values.flatten().map { "${it.title} ${it.start}" }
        val one = edit(s, at, form, Scope.ONE)
        assertEquals(listOf("S 2027-01-05T08:00", "S 2027-01-12T08:00", "New 2027-01-20T10:00", "S 2027-01-26T08:00", "S 2027-02-02T08:00"), all(one))
        assertEquals(s.id, one[0].id); assertNotEquals(s.id, one[1].id)
        assertEquals(listOf("S 2027-01-05T08:00", "S 2027-01-12T08:00", "New 2027-01-20T10:00", "New 2027-01-27T10:00", "New 2027-02-03T10:00"), all(edit(s, at, form, Scope.FOLLOWING)))
        assertEquals(listOf("New 2027-01-06T10:00", "New 2027-01-13T10:00", "New 2027-01-20T10:00", "New 2027-01-27T10:00", "New 2027-02-03T10:00"), all(edit(s, at, form, Scope.ALL)))
        assertEquals(1, edit(s, s.day, form, Scope.FOLLOWING).size)
        assertEquals(listOf("S 2027-01-05T08:00", "S 2027-01-19T08:00"), all(listOf(remove(remove(s, d("2027-01-12"), Scope.ONE)!!, d("2027-01-26"), Scope.FOLLOWING)!!)))
        assertNull(remove(s, s.day, Scope.FOLLOWING)); assertNull(remove(s, at, Scope.ALL))
        assertNull(remove(s.copy(until = d("2027-01-05")), s.day, Scope.ONE))
    }

    @Test fun overlapping() {
        assertEquals(listOf(0 to 2, 1 to 2, 0 to 2, 0 to 1), columns(listOf(480 to 600, 500 to 700, 600 to 660, 700 to 800)))
        assertTrue(columns(emptyList()).isEmpty())
    }

    @Test fun alarms() {
        val a = event("A", "2027-01-12T14:00", "2027-01-12T15:00", "weekly").copy(remind = listOf(10, 1440))
        assertEquals(t("2027-01-11T14:00"), nextAlarm(listOf(a), t("2027-01-11T10:00")))
        assertEquals(t("2027-01-12T13:50"), nextAlarm(listOf(a), t("2027-01-11T14:00")))
        assertEquals(t("2027-01-18T14:00"), nextAlarm(listOf(a), t("2027-01-12T13:50")))
        assertEquals(1, dueAlarms(listOf(a), t("2027-01-11T10:00"), t("2027-01-12T13:55")).size)
        val b = task("T", "2027-01-12").copy(remind = listOf(0))
        assertEquals(t("2027-01-12T08:00"), nextAlarm(listOf(b), t("2027-01-12T07:59")))
        assertNull(nextAlarm(listOf(toggle(b, b.day, b.day)), t("2027-01-12T07:00")))
        assertNull(nextAlarm(listOf(b.copy(trashed = 1)), t("2027-01-12T07:00")))
        assertEquals("1 day before at 8:00", remindName(1440, true)); assertEquals("2 hours before", remindName(120, false))
    }

    @Test fun backupComesBack() {
        val cals = FIRST_CALENDARS + Cal("x1", "Club; a,b", "green", false)
        val list = listOf(
            event("Käse, \"Brot\"; \\ und \uD83D\uDE80 ".repeat(6).trim(), "2027-01-31T14:00", "2027-01-31T15:30", "monthly").copy(id = "1", calendar = "x1", place = "Hall 2", notes = "a\nb: c", remind = listOf(0, 10, 1440), skip = setOf(d("2027-02-28")), until = d("2027-12-31"), created = 1000, modified = 5000),
            day("Trip", "2027-01-16", "2027-01-17").copy(remind = listOf(0, 1440), modified = 1000, created = 1000),
            task("T", "2027-01-04", "weekly").copy(done = mapOf(d("2027-01-04") to d("2027-01-06")), modified = 1000, created = 1000),
            Item("b", Kind.BIRTHDAY, "Ana", t("1600-02-29T00:00"), t("1600-02-29T00:00"), created = 1000, modified = 1000).clean(),
            event("D", "2027-01-01T08:00", "2027-01-01T09:00", "weekdays").copy(created = 1000, modified = 1000),
        )
        val text = toIcs(list, cals)
        assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 })
        val r = fromIcs(text, ZoneId.of("America/Asuncion"), 9)
        assertEquals(list, r.items); assertEquals(cals, r.calendars); assertEquals(0, r.simplified + r.broken)
    }

    @Test fun foreignFile() {
        val r = fromIcs(
            """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:a
            SUMMARY:Call
            CATEGORIES:Club
            DTSTART;TZID=Europe/Berlin:20270112T140000
            DTEND;TZID=Europe/Berlin:20270112T150000
            RRULE:FREQ=WEEKLY;BYDAY=TU;UNTIL=20270301T000000Z
            BEGIN:VALARM
            TRIGGER;RELATED=START:-PT15M
            DESCRIPTION:Not the event
            END:VALARM
            END:VEVENT
            BEGIN:VEVENT
            UID:a
            RECURRENCE-ID;TZID=Europe/Berlin:20270119T140000
            SUMMARY:Call moved
            DTSTART:20270120T170000Z
            DURATION:PT45M
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:Odd
            DTSTART;VALUE=DATE:20270115
            RRULE:FREQ=MONTHLY;BYDAY=3FR
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:No date
            END:VEVENT
            END:VCALENDAR
            """.trimIndent(), ZoneId.of("America/Asuncion"), 9,
        )
        assertEquals(1, r.broken); assertEquals(1, r.simplified); assertEquals(3, r.items.size)
        val a = r.items[0]
        assertEquals(t("2027-01-12T10:00"), a.start); assertEquals("weekly", a.repeat); assertEquals(listOf(15), a.remind); assertEquals(setOf(d("2027-01-19")), a.skip); assertEquals("", a.notes)
        assertEquals(t("2027-01-20T14:45"), r.items[1].end)
        val (items, cals) = matchCalendars(r.items, r.calendars, FIRST_CALENDARS)
        assertEquals("Club", cals.last().name); assertEquals(cals.last().id, items[0].calendar); assertEquals(PERSONAL, items[2].calendar)
        assertThrows(IllegalArgumentException::class.java) { fromIcs("hello", ZoneId.of("UTC"), 0) }
    }

    private fun lesson(title: String, first: String, until: String? = null) = Item(title, Kind.LESSON, title, t(first), t(first).plusHours(1), calendar = "school", until = until?.let(::d)).clean()

    @Test fun timetable() {
        val l = lesson("Maths", "2027-05-01T07:00", "2027-06-30")
        assertEquals("weekly", l.repeat)
        val a = l.onWeekday(java.time.DayOfWeek.FRIDAY, d("2027-05-03"), d("2027-06-30"))
        assertEquals(d("2027-05-07"), a.day); assertEquals(d("2027-05-07") to d("2027-06-30"), term(listOf(a, a.onWeekday(java.time.DayOfWeek.MONDAY, d("2027-05-10"), d("2027-06-30")))))
        val off = Item("b", Kind.BREAK, "Winter", t("2027-06-01T00:00"), t("2027-06-12T00:00")).clean()
        assertTrue(off.allDay); assertEquals(TIMETABLE, off.calendar); assertEquals(d("2027-06-12"), off.end.toLocalDate())
        fun days(g: Agenda) = g.range(d("2027-05-01"), d("2027-07-31")).filter { (_, e) -> e.any { it.lesson } }.keys.map { it.toString() }
        // Der 14. Mai ist in Paraguay frei, am 4. und 11. Juni sind Ferien
        assertEquals(listOf("2027-05-07", "2027-05-21", "2027-05-28", "2027-06-18", "2027-06-25"), days(agenda(a, off, country = "PY")))
        assertTrue("2027-05-14" in days(agenda(a, off)))
        val hidden = FIRST_CALENDARS.map { if (it.id == TIMETABLE) it.copy(shown = false) else it }
        assertTrue(days(agenda(a, cals = hidden)).isEmpty())
        // Keine Striche, nicht in der Liste
        assertTrue(agenda(a, off).marks(d("2027-05-01"), d("2027-07-31")).isEmpty())
        assertTrue(agenda(a).range(d("2027-05-01"), d("2027-07-31"), once = true, lessons = false).isEmpty())
        // Einzeln verschoben wird sie ein normaler Termin
        val moved = edit(a, d("2027-05-21"), a.copy(start = t("2027-05-22T07:00"), end = t("2027-05-22T08:00")), Scope.ONE)
        assertEquals(Kind.EVENT, moved[1].kind); assertEquals(setOf(d("2027-05-21")), moved[0].skip); assertEquals(Kind.LESSON, moved[0].kind)
        val free = FreeDays(listOf(off), FIRST_CALENDARS, "PY", emptyMap())
        assertEquals(t("2027-05-21T06:50"), nextAlarm(listOf(a.copy(remind = listOf(10))), t("2027-05-07T07:00"), free::drops))
    }

    @Test fun lockedBackup() {
        val i = event("Secret", "2027-01-12T14:00", "2027-01-12T15:00").copy(locked = true, created = 1000, modified = 1000)
        assertEquals("Locked event", i.open); assertEquals("Locked event", occurrence(i, i.day).title)
        val s = Secret.create("p\u00e4ssword", 1000)
        val data = Sealed.write(toIcs(listOf(i), FIRST_CALENDARS), s)
        assertTrue(Sealed.matches(data)); assertFalse(String(data, Charsets.ISO_8859_1).contains("Secret"))
        val (n, salt) = Sealed.head(data)
        assertEquals(listOf(i), fromIcs(Sealed.read(data, Secret.of("pa\u0308ssword", n, salt)), ZoneId.of("UTC"), 0).items)
        assertThrows(WrongPassword::class.java) { Sealed.read(data, Secret.of("x", n, salt)) }
        for (at in listOf(9, 40, 70, data.size - 1)) assertThrows(java.io.IOException::class.java) { Sealed.read(data.clone().also { it[at] = (it[at] + 1).toByte() }, s) }
        assertFalse(Sealed.matches("BEGIN:VCALENDAR".toByteArray()))
    }

    @Test fun lessonsInBackup() {
        val list = listOf(lesson("Maths", "2027-05-03T07:00", "2027-06-30").copy(created = 1000, modified = 1000, remind = listOf(10)), Item("b", Kind.BREAK, "Winter", t("2027-06-01T00:00"), t("2027-06-12T00:00"), created = 1000, modified = 1000).clean())
        assertEquals(list, fromIcs(toIcs(list, FIRST_CALENDARS), ZoneId.of("UTC"), 0).items)
    }

    /** Was NFD Clock erfährt. */
    @Test fun daysForClock() {
        val from = d("2026-12-27")
        val items = listOf(
            lesson("Work", "2026-12-21T07:00", "2027-12-31"), event("Dentist", "2026-12-30T06:15", "2026-12-30T07:00").copy(locked = true), event("Party", "2026-12-29T22:00", "2026-12-30T02:00"),
            Item("v", Kind.BREAK, "Vacation", t("2027-01-04T00:00"), t("2027-01-08T00:00")).clean(), event("Trip", "2027-01-05T05:30", "2027-01-05T06:00"),
            Item("t", Kind.TASK, "Task", t("2026-12-28T05:00"), t("2026-12-28T05:00")).clean(), Item("all", Kind.EVENT, "Fair", t("2026-12-31T00:00"), t("2026-12-31T00:00"), true).clean(),
        )
        val l = dayInfos(items, FIRST_CALENDARS, "PY", emptyMap(), from, 20).associateBy { it.day }
        assertEquals(20, l.size)
        assertEquals(DayInfo(d("2026-12-28"), false, 420), l[d("2026-12-28")]); assertEquals(375, l[d("2026-12-30")]!!.first)
        assertNull(l[d("2026-12-31")]!!.first); assertTrue(l[d("2027-01-01")]!!.free)
        // In den Ferien fällt die Arbeit weg, ein echter Termin nicht
        assertEquals(DayInfo(d("2027-01-04"), true, null), l[d("2027-01-04")]); assertEquals(330, l[d("2027-01-05")]!!.first); assertEquals(DayInfo(d("2027-01-11"), false, 420), l[d("2027-01-11")])
    }
}
