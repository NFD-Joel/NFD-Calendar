package com.xaytag.app.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/*
 * Sicherung als iCalendar (RFC 5545), damit sie auch jede andere Kalender-App lesen kann.
 * Was das Format nicht kennt, steht zusätzlich in eigenen Zeilen mit X-NFD davor. Andere Apps übergehen sie.
 */

private val DAY = DateTimeFormatter.ofPattern("yyyyMMdd")
private val TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

class Restored(val items: List<Item>, val calendars: List<Cal>, /** Serien mit einer Regel, die es hier nicht gibt. Nur der erste Termin ist dabei. */ val simplified: Int, val broken: Int)

private fun escape(s: String) = s.replace("\\", "\\\\").replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

private fun unescape(s: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < s.length) {
        if (s[i] == '\\' && i + 1 < s.length) {
            out.append(when (val c = s[++i]) { 'n', 'N' -> '\n'; else -> c })
        } else out.append(s[i])
        i++
    }
    return out.toString()
}

/** Zeilen dürfen höchstens 75 Byte haben, danach geht es eingerückt weiter. Zeichen bleiben dabei ganz. */
private fun fold(line: String): String {
    val out = StringBuilder()
    var size = 0
    var i = 0
    while (i < line.length) {
        val point = line.codePointAt(i)
        val n = when { point < 0x80 -> 1; point < 0x800 -> 2; point < 0x10000 -> 3; else -> 4 }
        if (size + n > 74) { out.append("\r\n "); size = 1 }
        out.appendCodePoint(point)
        size += n
        i += Character.charCount(point)
    }
    return out.append("\r\n").toString()
}

fun toIcs(items: List<Item>, calendars: List<Cal>): String {
    val out = StringBuilder()
    fun line(s: String) { out.append(fold(s)) }
    line("BEGIN:VCALENDAR"); line("VERSION:2.0"); line("PRODID:-//NFD//NFD Calendar//EN")
    calendars.forEach { line("X-NFD-CALENDAR:${it.id};${it.color};${if (it.shown) 1 else 0};${escape(it.name)}") }
    val names = calendars.associate { it.id to it.name }
    for (i in items) {
        val type = if (i.kind == Kind.TASK) "VTODO" else "VEVENT"
        fun stamp(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).format(TIME) + "Z"
        fun date(name: String, t: LocalDateTime) = if (i.allDay) "$name;VALUE=DATE:${t.format(DAY)}" else "$name:${t.format(TIME)}"
        line("BEGIN:$type"); line("UID:${escape(i.id)}"); line("DTSTAMP:${stamp(i.modified)}"); line("CREATED:${stamp(i.created)}"); line("LAST-MODIFIED:${stamp(i.modified)}")
        line("SUMMARY:${escape(i.title)}")
        line(date("DTSTART", i.start))
        // Bei ganztägigen Terminen ist das Ende im Format der Tag danach.
        if (i.kind != Kind.TASK) line(date("DTEND", if (i.allDay) i.end.plusDays(1) else i.end))
        if (i.place.isNotEmpty()) line("LOCATION:${escape(i.place)}")
        if (i.notes.isNotEmpty()) line("DESCRIPTION:${escape(i.notes)}")
        names[i.calendar]?.let { line("CATEGORIES:${escape(it)}") }
        rule(i)?.let(::line)
        if (i.skip.isNotEmpty()) line(if (i.allDay) "EXDATE;VALUE=DATE:" + i.skip.sorted().joinToString(",") { it.format(DAY) } else "EXDATE:" + i.skip.sorted().joinToString(",") { it.atTime(i.start.toLocalTime()).format(TIME) })
        if (i.kind == Kind.TASK && !i.repeats) line("STATUS:${if (i.done.isEmpty()) "NEEDS-ACTION" else "COMPLETED"}")
        line("X-NFD-KIND:${i.kind.name}"); line("X-NFD-CAL:${escape(i.calendar)}")
        if (i.locked) line("X-NFD-LOCKED:1")
        if (i.repeats) line("X-NFD-REPEAT:${i.repeat}")
        if (i.done.isNotEmpty()) line("X-NFD-DONE:" + i.done.entries.sortedBy { it.key }.joinToString(",") { "${it.key.format(DAY)}-${it.value.format(DAY)}" })
        for (m in i.remind) {
            line("BEGIN:VALARM"); line("ACTION:DISPLAY"); line("DESCRIPTION:${escape(i.heading)}")
            val before = if (i.allDay) m - MORNING else m
            line("TRIGGER:${if (before > 0) "-" else ""}PT${kotlin.math.abs(before)}M"); line("END:VALARM")
        }
        line("END:$type")
    }
    line("END:VCALENDAR")
    return out.toString()
}

private fun rule(i: Item): String? {
    val short = i.day.dayOfMonth > 28
    // Am 31. gewünscht, in kurzen Monaten der letzte Tag: Das geht nur über die Auswahl des letzten passenden Tages.
    val days = "BYMONTHDAY=${(28..i.day.dayOfMonth).joinToString(",")};BYSETPOS=-1"
    val base = when (i.repeat) {
        "daily" -> "FREQ=DAILY"
        "weekdays" -> "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
        "weekly" -> "FREQ=WEEKLY"
        "weekly2" -> "FREQ=WEEKLY;INTERVAL=2"
        "monthly" -> if (short) "FREQ=MONTHLY;$days" else "FREQ=MONTHLY"
        "yearly" -> if (i.day.monthValue == 2 && i.day.dayOfMonth == 29) "FREQ=YEARLY;BYMONTH=2;$days" else "FREQ=YEARLY"
        else -> return null
    }
    val until = i.until?.let { ";UNTIL=" + if (i.allDay) it.format(DAY) else it.atTime(23, 59, 59).format(TIME) }.orEmpty()
    return "RRULE:$base$until"
}

private class Line(val name: String, val params: Map<String, String>, val value: String)

private fun parse(line: String): Line? {
    // Der Doppelpunkt vor dem Wert darf nicht in Anführungszeichen stehen.
    var quoted = false
    val at = line.indices.firstOrNull { i -> if (line[i] == '"') quoted = !quoted; line[i] == ':' && !quoted } ?: return null
    val head = line.substring(0, at).split(';')
    return Line(head[0].uppercase(), head.drop(1).associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").trim('"') }, line.substring(at + 1))
}

private fun time(l: Line, zone: ZoneId): Pair<LocalDateTime, Boolean> {
    val v = l.value.trim()
    if (l.params["VALUE"] == "DATE" || v.length == 8) return LocalDate.parse(v.take(8), DAY).atStartOfDay() to true
    val t = LocalDateTime.parse(v.removeSuffix("Z"), TIME)
    val from = if (v.endsWith("Z")) ZoneOffset.UTC else l.params["TZID"]?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return t to false
    return t.atZone(from).withZoneSameInstant(zone).toLocalDateTime() to false
}

/** "-PT15M", "PT8H", "-P1D": Minuten vor dem Beginn. */
private fun before(trigger: String): Int? {
    val t = trigger.trim()
    val m = Regex("([+-]?)P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:\\d+S)?)?").matchEntire(t) ?: return null
    fun n(i: Int) = m.groupValues[i].toIntOrNull() ?: 0
    val sum = n(2) * 10080 + n(3) * 1440 + n(4) * 60 + n(5)
    return if (m.groupValues[1] == "-") sum else -sum
}

private fun repeatOf(rule: String, start: LocalDateTime): Pair<String?, String?> {
    val r = rule.uppercase().split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val step = r["INTERVAL"]?.toIntOrNull() ?: 1
    val day = start.dayOfWeek.name.take(2)
    val byDay = r["BYDAY"]
    val rest = r.keys - setOf("FREQ", "INTERVAL", "BYDAY", "UNTIL", "WKST")
    val same = (byDay == null || byDay == day) && rest.isEmpty()
    val ownDay = rest.all { it == "BYMONTHDAY" && r[it] == "${start.dayOfMonth}" || it == "BYMONTH" && r[it] == "${start.monthValue}" } && byDay == null && start.dayOfMonth <= 28
    val kind = when (r["FREQ"]) {
        "DAILY" -> "daily".takeIf { step == 1 && byDay == null && rest.isEmpty() }
        "WEEKLY" -> if (byDay != null && byDay.split(',').toSet() == setOf("MO", "TU", "WE", "TH", "FR") && step == 1 && rest.isEmpty()) "weekdays" else if (!same) null else when (step) { 1 -> "weekly"; 2 -> "weekly2"; else -> null }
        "MONTHLY" -> "monthly".takeIf { step == 1 && ownDay }
        "YEARLY" -> "yearly".takeIf { step == 1 && ownDay }
        else -> null
    }
    return kind to r["UNTIL"]
}

fun fromIcs(text: String, zone: ZoneId, now: Long): Restored {
    val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n").replace(Regex("\n[ \t]"), "").split('\n').filter { it.isNotBlank() }
    if (lines.firstOrNull()?.trim()?.uppercase() != "BEGIN:VCALENDAR") throw IllegalArgumentException("This is not a calendar file")
    val items = ArrayList<Item>()
    val calendars = ArrayList<Cal>()
    var simplified = 0
    var broken = 0
    var block: ArrayList<Line>? = null
    var type = ""
    var alarm = false
    val alarms = ArrayList<Line>()

    fun finish(b: List<Line>) {
        fun one(name: String) = b.firstOrNull { it.name == name }
        fun text(name: String) = one(name)?.let { unescape(it.value) }.orEmpty()
        // Ohne Tag gibt es keinen Platz im Kalender.
        val (start, allDay) = time(one("DTSTART") ?: one("DUE") ?: throw IllegalArgumentException(), zone)
        val kind = Kind.entries.firstOrNull { it.name == text("X-NFD-KIND") } ?: if (type == "VTODO") Kind.TASK else Kind.EVENT
        val end = when {
            one("DTEND") != null -> time(one("DTEND")!!, zone).first.let { if (allDay) it.minusDays(1) else it }
            one("DURATION") != null -> start.plus(Duration.parse(one("DURATION")!!.value.trim().let { if (it.endsWith("W")) "P${it.filter(Char::isDigit).toLong() * 7}D" else it })).let { if (allDay) it.minusDays(1) else it }
            else -> start
        }
        val rule = one("RRULE")?.value
        val (kindOf, until) = if (rule != null) repeatOf(rule, start) else "" to null
        val repeat = cleanRepeat(text("X-NFD-REPEAT")).ifEmpty { kindOf ?: "".also { simplified++ } }
        val category = text("CATEGORIES").substringBefore(',')
        val done = text("X-NFD-DONE").split(',').filter { it.length == 17 }.associate { LocalDate.parse(it.take(8), DAY) to LocalDate.parse(it.takeLast(8), DAY) }
            .ifEmpty { if (kind == Kind.TASK && text("STATUS") == "COMPLETED") mapOf(start.toLocalDate() to start.toLocalDate()) else emptyMap() }
        val last = until?.let { u -> if (u.length == 8) LocalDate.parse(u, DAY) else time(Line("UNTIL", emptyMap(), u), zone).first.toLocalDate() }
        fun stamp(name: String) = one(name)?.let { runCatching { LocalDateTime.parse(it.value.trim().removeSuffix("Z"), TIME).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull() } ?: now
        items += Item(
            id = text("UID").trim().take(200).ifEmpty { newId() } + (one("RECURRENCE-ID")?.let { "-" + it.value.trim() } ?: ""),
            kind = kind, title = text("SUMMARY"), start = start, end = end, allDay = allDay,
            calendar = text("X-NFD-CAL").ifEmpty { category.ifEmpty { PERSONAL } }, place = text("LOCATION"), notes = text("DESCRIPTION"),
            repeat = repeat, until = last,
            skip = b.filter { it.name == "EXDATE" }.flatMap { l -> l.value.split(',').map { time(Line("EXDATE", l.params, it), zone).first.toLocalDate() } }.toSet(),
            remind = alarms.mapNotNull { before(it.value) }.map { if (allDay || kind == Kind.BIRTHDAY) it + MORNING else it }.filter { it in 0..525_600 },
            done = done, created = stamp("CREATED"), modified = stamp("LAST-MODIFIED"), locked = text("X-NFD-LOCKED") == "1",
        ).clean()
    }

    for (raw in lines) {
        val l = parse(raw) ?: continue
        val value = l.value.trim().uppercase()
        when {
            l.name == "BEGIN" && (value == "VEVENT" || value == "VTODO") -> { block = ArrayList(); type = value; alarms.clear(); alarm = false }
            l.name == "BEGIN" && value == "VALARM" -> alarm = true
            l.name == "END" && value == "VALARM" -> alarm = false
            l.name == "END" && value == type && block != null -> {
                val b = block!!
                block = null
                // Ein kaputter Eintrag soll nicht alle anderen verhindern.
                try { finish(b) } catch (_: Exception) { broken++ }
            }
            l.name == "X-NFD-CALENDAR" && block == null -> l.value.split(';', limit = 4).takeIf { it.size == 4 }?.let { (id, color, shown, name) -> calendars += Cal(id, unescape(name), color.takeIf { it in COLORS } ?: "", shown == "1") }
            alarm -> if (l.name == "TRIGGER") alarms += l
            else -> block?.add(l)
        }
    }
    // Eine einzeln geänderte Folge aus einer fremden Datei ersetzt den Termin der Serie.
    val moved = lines.indices.mapNotNull { i -> parse(lines[i])?.takeIf { it.name == "RECURRENCE-ID" }?.let { i to it } }
    val changed = HashMap<String, MutableSet<LocalDate>>()
    for ((i, l) in moved) {
        val begin = (i downTo 0).firstOrNull { lines[it].trim().uppercase() == "BEGIN:VEVENT" } ?: continue
        val stop = (i until lines.size).firstOrNull { lines[it].trim().uppercase() == "END:VEVENT" } ?: continue
        val uid = (begin..stop).firstNotNullOfOrNull { n -> parse(lines[n])?.takeIf { it.name == "UID" }?.value?.let(::unescape)?.trim() } ?: continue
        runCatching { changed.getOrPut(uid) { LinkedHashSet() } += time(l, zone).first.toLocalDate() }
    }
    return Restored(items.map { i -> changed[i.id]?.let { i.copy(skip = i.skip + it).clean() } ?: i }, calendars, simplified, broken)
}

/** Fremde Kalendernamen werden zu eigenen Kalendern. */
fun matchCalendars(items: List<Item>, restored: List<Cal>, now: List<Cal>): Pair<List<Item>, List<Cal>> {
    val all = now.toMutableList()
    restored.forEach { r -> if (all.none { it.id == r.id }) all += r }
    val list = items.map { i ->
        if (i.kind != Kind.EVENT && i.kind != Kind.LESSON || all.any { it.id == i.calendar }) return@map i
        val found = all.firstOrNull { !it.fixed && it.name.equals(i.calendar, true) }
            ?: Cal(newId(), i.calendar.take(60), COLORS[all.size % COLORS.size]).also { all += it }
        i.copy(calendar = found.id)
    }
    return list to all
}
