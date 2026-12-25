package com.xaytag.app.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class Holiday(val country: String, val day: LocalDate, val name: String, /** Nach dem Gesetz, auch wenn ihn jemand verschoben hat. */ val original: LocalDate = day) {
    val key get() = "$country|$original|$name"
}

val COUNTRIES = listOf(
    "AR" to "Argentina", "AT" to "Austria", "BO" to "Bolivia", "BR" to "Brazil", "FR" to "France", "DE" to "Germany", "IT" to "Italy",
    "MX" to "Mexico", "PY" to "Paraguay", "PL" to "Poland", "ES" to "Spain", "CH" to "Switzerland", "US" to "United States", "UY" to "Uruguay",
)

/** Ostersonntag nach dem gregorianischen Kalender. */
fun easter(year: Int): LocalDate {
    val a = year % 19
    val b = year / 100
    val c = year % 100
    val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
    val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val n = h + l - 7 * m + 114
    return LocalDate.of(year, n / 31, n % 31 + 1)
}

/** Landesweite Feiertage, ganz ohne Internet. Was eine Regierung kurzfristig verschiebt, kann hier nicht stehen. */
fun holidays(country: String, year: Int): List<Holiday> {
    val list = ArrayList<Holiday>()
    val sunday = easter(year)
    fun put(day: LocalDate, name: String) { list += Holiday(country, day, name) }
    fun on(month: Int, day: Int, name: String) = put(LocalDate.of(year, month, day), name)
    fun easter(offset: Long, name: String) = put(sunday.plusDays(offset), name)
    fun monday(n: Int, month: Int, name: String) = put(LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, DayOfWeek.MONDAY)), name)
    /** Argentinien: Dienstag und Mittwoch auf den Montag davor, Donnerstag und Freitag auf den danach. */
    fun moved(month: Int, day: Int, name: String) {
        val d = LocalDate.of(year, month, day)
        put(when (d.dayOfWeek) {
            DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY -> d.with(TemporalAdjusters.previous(DayOfWeek.MONDAY))
            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY -> d.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            else -> d
        }, name)
    }
    if (country !in COUNTRIES.map { it.first }) return emptyList()
    on(1, 1, "New Year's Day")
    when (country) {
        "PY" -> {
            on(3, 1, "Heroes' Day"); easter(-3, "Maundy Thursday"); easter(-2, "Good Friday"); on(5, 1, "Labour Day")
            on(5, 14, "Independence Day"); on(5, 15, "Independence Day"); on(6, 12, "Chaco Armistice Day"); on(8, 15, "Founding of Asunción")
            on(9, 29, "Battle of Boquerón Day"); on(12, 8, "Virgin of Caacupé")
        }
        "AR" -> {
            easter(-48, "Carnival"); easter(-47, "Carnival"); on(3, 24, "Day of Remembrance"); on(4, 2, "Malvinas Day"); easter(-2, "Good Friday")
            on(5, 1, "Labour Day"); on(5, 25, "May Revolution"); moved(6, 17, "Güemes Day"); on(6, 20, "Flag Day"); on(7, 9, "Independence Day")
            monday(3, 8, "San Martín Day"); moved(10, 12, "Day of Cultural Diversity"); moved(11, 20, "National Sovereignty Day"); on(12, 8, "Immaculate Conception")
        }
        "BO" -> {
            on(1, 22, "Plurinational State Day"); easter(-48, "Carnival"); easter(-47, "Carnival"); easter(-2, "Good Friday"); on(5, 1, "Labour Day")
            easter(60, "Corpus Christi"); on(6, 21, "Andean New Year"); on(8, 6, "Independence Day"); on(11, 2, "All Souls' Day")
        }
        "BR" -> {
            easter(-2, "Good Friday"); on(4, 21, "Tiradentes Day"); on(5, 1, "Labour Day"); on(9, 7, "Independence Day"); on(10, 12, "Our Lady of Aparecida")
            on(11, 2, "All Souls' Day"); on(11, 15, "Republic Day"); if (year >= 2024) on(11, 20, "Black Consciousness Day")
        }
        "UY" -> { on(5, 1, "Labour Day"); on(7, 18, "Constitution Day"); on(8, 25, "Independence Day") }
        "MX" -> { monday(1, 2, "Constitution Day"); monday(3, 3, "Benito Juárez Day"); on(5, 1, "Labour Day"); on(9, 16, "Independence Day"); monday(3, 11, "Revolution Day") }
        "US" -> {
            monday(3, 1, "Martin Luther King Jr. Day"); monday(3, 2, "Presidents' Day"); put(LocalDate.of(year, 5, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)), "Memorial Day")
            if (year >= 2021) on(6, 19, "Juneteenth"); on(7, 4, "Independence Day"); monday(1, 9, "Labor Day"); monday(2, 10, "Columbus Day"); on(11, 11, "Veterans Day")
            put(LocalDate.of(year, 11, 1).with(TemporalAdjusters.dayOfWeekInMonth(4, DayOfWeek.THURSDAY)), "Thanksgiving Day")
        }
        "DE" -> { easter(-2, "Good Friday"); easter(1, "Easter Monday"); on(5, 1, "Labour Day"); easter(39, "Ascension Day"); easter(50, "Whit Monday"); on(10, 3, "German Unity Day") }
        "AT" -> {
            on(1, 6, "Epiphany"); easter(1, "Easter Monday"); on(5, 1, "National Holiday"); easter(39, "Ascension Day"); easter(50, "Whit Monday"); easter(60, "Corpus Christi")
            on(8, 15, "Assumption Day"); on(10, 26, "National Day"); on(11, 1, "All Saints' Day"); on(12, 8, "Immaculate Conception")
        }
        "CH" -> { easter(39, "Ascension Day"); on(8, 1, "Swiss National Day") }
        "ES" -> {
            on(1, 6, "Epiphany"); easter(-2, "Good Friday"); on(5, 1, "Labour Day"); on(8, 15, "Assumption Day"); on(10, 12, "National Day"); on(11, 1, "All Saints' Day")
            on(12, 6, "Constitution Day"); on(12, 8, "Immaculate Conception")
        }
        "FR" -> {
            easter(1, "Easter Monday"); on(5, 1, "Labour Day"); on(5, 8, "Victory Day"); easter(39, "Ascension Day"); easter(50, "Whit Monday"); on(7, 14, "Bastille Day")
            on(8, 15, "Assumption Day"); on(11, 1, "All Saints' Day"); on(11, 11, "Armistice Day")
        }
        "IT" -> {
            on(1, 6, "Epiphany"); easter(1, "Easter Monday"); on(4, 25, "Liberation Day"); on(5, 1, "Labour Day"); on(6, 2, "Republic Day"); on(8, 15, "Assumption Day")
            if (year >= 2026) on(10, 4, "Saint Francis Day"); on(11, 1, "All Saints' Day"); on(12, 8, "Immaculate Conception")
        }
        "PL" -> {
            on(1, 6, "Epiphany"); easter(0, "Easter Sunday"); easter(1, "Easter Monday"); on(5, 1, "Labour Day"); on(5, 3, "Constitution Day"); easter(49, "Whit Sunday"); easter(60, "Corpus Christi")
            on(8, 15, "Assumption Day"); on(11, 1, "All Saints' Day"); on(11, 11, "Independence Day"); if (year >= 2025) on(12, 24, "Christmas Eve")
        }
    }
    on(12, 25, "Christmas Day")
    if (country in setOf("DE", "AT", "IT", "PL")) on(12, 26, if (country == "AT" || country == "IT") "St. Stephen's Day" else "Second Christmas Day")
    return list.sortedBy { it.day }
}

/** [changes]: vom Nutzer verschobene Feiertage, null heißt ausgeblendet. */
fun holidays(country: String, from: LocalDate, to: LocalDate, changes: Map<String, LocalDate?>): List<Holiday> =
    (from.year - 1..to.year + 1).flatMap { holidays(country, it) }.mapNotNull { h ->
        if (h.key !in changes) h else changes[h.key]?.let { h.copy(day = it) }
    }.filter { it.day in from..to }.sortedBy { it.day }
