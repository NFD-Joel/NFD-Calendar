package com.xaytag.app.ui

import android.app.Activity
import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xaytag.app.App
import com.xaytag.app.core.*
import com.xaytag.app.data.Unlock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

enum class View(val id: String, val label: String) { YEAR("year", "Year"), MONTH("month", "Month"), DAY("day", "Day"), LIST("list", "List") }

sealed interface Screen {
    /** Ein Termin, bei Serien genau dieser eine Tag. */
    data class Detail(val id: String, val day: LocalDate) : Screen
    data class Free(val holiday: Holiday) : Screen
    class Edit(val first: Item, val old: Item?, val day: LocalDate) : Screen {
        var draft by mutableStateOf(first)
    }
    data object Search : Screen
    data object Trash : Screen
    data object Settings : Screen
    data object Calendars : Screen
    data object Timetable : Screen
    class Lesson(val first: Item, val old: Item?) : Screen {
        var draft by mutableStateOf(first)
        var days by mutableStateOf(setOf(first.start.dayOfWeek))
    }
    class Break(val first: Item, val old: Item?) : Screen { var draft by mutableStateOf(first) }
}

class Message(val text: String, val action: String = "Undo", val undo: (() -> Unit)? = null)

class CalendarModel(app: Application) : AndroidViewModel(app) {
    val store = (app as App).store
    var now: LocalDateTime by mutableStateOf(LocalDateTime.now())
        private set
    val today: LocalDate by derivedStateOf { now.toLocalDate() }

    var view by mutableStateOf(View.entries.firstOrNull { it.id == if (store.startView == "last") store.lastView else store.startView } ?: View.MONTH)
        private set
    /** Der gewählte Tag. Alle Ansichten zeigen den Monat, das Jahr oder den Tag dazu. */
    var day: LocalDate by mutableStateOf(LocalDate.now())
    val stack = mutableStateListOf<Screen>()
    val screen: Screen? get() = stack.lastOrNull()
    var message by mutableStateOf<Message?>(null)
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var query by mutableStateOf("")

    val agenda: Agenda by derivedStateOf { Agenda(store.everything, store.calendars, today, store.country, store.holidayChanges) }

    fun tick() { now = LocalDateTime.now() }

    /** Nach längerer Pause wieder heute, sonst steht man morgens noch im gestrigen Tag. */
    private var left: LocalDate? = null
    fun stopped() {
        left = today
        unlocked = false
        if (!prompting) asked = null
    }
    fun started() {
        tick()
        if (store.useContacts) store.refreshContacts()
        if (left != null && left != today && stack.isEmpty()) day = today
        left = null
    }

    fun show(view: View) {
        clear()
        this.view = view
        store.lastView = view.id
    }

    fun zoom(view: View, day: LocalDate = this.day) {
        this.day = day
        show(view)
    }

    fun open(s: Screen) { clear(); stack += s }
    fun open(e: Entry) = open(if (e.item != null) Screen.Detail(e.item.id, e.day) else Screen.Free(e.holiday!!))
    fun back() { stack.removeLastOrNull() }

    /** Vom Widget aus. Eine angefangene Eingabe geht dabei nicht verloren. */
    fun fresh(work: () -> Unit) {
        if (screen is Screen.Edit || screen is Screen.Lesson || screen is Screen.Break) return
        stack.clear()
        day = today
        work()
    }

    /** Aus einer Benachrichtigung oder dem Widget. */
    fun openKey(key: String) {
        val item = store[key.substringBeforeLast('|')]?.takeIf { it.trashed == null } ?: return
        if (screen is Screen.Edit || screen is Screen.Lesson || screen is Screen.Break) return
        val at = runCatching { LocalDate.parse(key.substringAfterLast('|')) }.getOrNull() ?: return
        stack.clear()
        day = at
        open(Screen.Detail(item.id, at))
    }

    // Sperren

    /** Gilt für alles Gesperrte, bis man die App verlässt. */
    var unlocked by mutableStateOf(false)
        private set
    /** Wartet auf Fingerabdruck oder PIN und läuft danach. */
    var asking by mutableStateOf<(() -> Unit)?>(null)
    private var prompting = false
    private var asked: String? = null
    /** Gesperrte Datei, die noch auf ihr Passwort wartet. */
    var waiting by mutableStateOf<ByteArray?>(null)

    /** Der gerade offene Eintrag, wenn er gesperrt ist. */
    val lockedItem: Item? get() = when (val s = screen) { is Screen.Detail -> store[s.id]; is Screen.Edit -> s.old; else -> null }?.takeIf { it.locked }

    fun askOnce(id: String) {
        if (asked == id || prompting) return
        asked = id
        asking = {}
    }

    fun unlock(activity: Activity) {
        val then = asking ?: return
        asking = null
        if (prompting) return
        prompting = true
        Unlock.ask(activity, "Unlock calendar") { ok, why ->
            prompting = false
            if (ok) { unlocked = true; then() } else if (why != null) message = Message(why)
        }
    }

    /** Führt [work] sofort aus, oder erst nach dem Entsperren, wenn etwas davon gesperrt ist. */
    fun guarded(list: List<Item>, work: () -> Unit) { if (!unlocked && list.any { it.locked }) asking = work else work() }

    fun lock(list: List<Item>) {
        if (!Unlock.phoneIsSecure(getApplication())) { message = Message("Set up a PIN or fingerprint in Android's settings first"); return }
        val items = list.distinctBy { it.id }
        val on = items.any { !it.locked }
        // Vor dem Sperren zeigen, dass man selbst wieder hineinkommt.
        val work = {
            store.put(items.mapNotNull { store[it.id] }.map { it.copy(locked = on) })
            clear()
            message = if (on && store.backupFolder != null && store.secret == null) Message("Locked. Not in the backup until you set a password.", "Set up") { stack.clear(); open(Screen.Settings) }
            else Message(if (on) "Locked" else "No longer locked")
        }
        if (unlocked) work() else asking = work
    }

    fun leaveLocked() { asked = null; stack.clear() }

    // Stundenplan

    val lessons: List<Item> get() = store.all.orEmpty().filter { it.kind == Kind.LESSON && it.trashed == null }
    val breaks: List<Item> get() = store.all.orEmpty().filter { it.kind == Kind.BREAK && it.trashed == null }.sortedBy { it.day }

    fun newLesson() {
        val last = lessons.maxByOrNull { it.modified }
        val weekday = last?.start?.dayOfWeek ?: java.time.DayOfWeek.MONDAY
        val from = lessons.filter { it.start.dayOfWeek == weekday }.maxByOrNull { it.end.toLocalTime() }?.end?.toLocalTime()?.takeIf { it.hour < 22 } ?: java.time.LocalTime.of(7, 0)
        val start = today.with(java.time.temporal.TemporalAdjusters.nextOrSame(weekday)).atTime(from)
        val cals = store.calendars.filter { !it.fixed }
        val cal = last?.calendar ?: (cals.firstOrNull { it.id == "work" } ?: cals.firstOrNull())?.id ?: PERSONAL
        open(Screen.Lesson(Item("", Kind.LESSON, "", start, start.plus(last?.length ?: java.time.Duration.ofMinutes(60)), calendar = cal, repeat = "weekly"), null))
    }

    fun saveLesson(s: Screen.Lesson) {
        val span = term(lessons)
        val d = s.draft.copy(title = s.draft.title.trim())
        val from = s.old?.day?.let { minOf(it, span?.first ?: it) } ?: span?.first ?: today
        // Eine geänderte Stunde behält ihre ausgelassenen Tage, solange der Wochentag gleich bleibt.
        val home = s.old?.start?.dayOfWeek?.takeIf { it in s.days } ?: s.days.min()
        val list = s.days.sorted().map { w ->
            val old = s.old?.takeIf { w == home }
            val same = old?.start?.dayOfWeek == w
            d.copy(id = old?.id ?: newId(), skip = if (same) d.skip else emptySet()).onWeekday(w, if (same) old!!.day else from, span?.second ?: d.until)
        }
        back()
        apply(list, "Saved")
    }

    /** Gilt für alle Stunden gemeinsam. */
    fun setTerm(from: LocalDate, until: LocalDate?) = apply(lessons.map { it.onWeekday(it.start.dayOfWeek, from, until) }, "Changed")

    fun newBreak() = open(Screen.Break(Item("", Kind.BREAK, "", today.atStartOfDay(), today.plusWeeks(1).atStartOfDay(), true, TIMETABLE), null))
    fun saveBreak(s: Screen.Break) { back(); apply(listOf(s.draft.copy(id = s.old?.id ?: newId(), title = s.draft.title.trim()).clean()), "Saved") }
    fun trashAll(list: List<Item>) {
        if (screen !is Screen.Timetable) back()
        store.trash(list.map { it.id })
        message = Message("Moved to trash") { store.put(list) }
    }

    // Auswahl

    fun select(keys: Set<String>) { selected = keys }
    fun clear() { if (selected.isNotEmpty()) selected = emptySet() }
    fun tap(e: Entry) {
        if (selected.isEmpty()) open(e)
        else if (e.pickable) selected = if (e.key in selected) selected - e.key else selected + e.key
    }

    /** Einträge zu den gewählten Schlüsseln. */
    fun picked(keys: Set<String> = selected): List<Pair<Item, LocalDate>> = keys.mapNotNull { k ->
        store[k.substringBeforeLast('|')]?.let { it to LocalDate.parse(k.substringAfterLast('|')) }
    }.sortedBy { it.second }

    // Anlegen und ändern

    fun new(at: LocalDateTime? = null, kind: Kind = Kind.EVENT) {
        val start = at ?: if (day == today) now.truncatedTo(ChronoUnit.HOURS).plusHours(1).let { if (it.toLocalDate() == day) it else day.atTime(23, 0) } else day.atTime(9, 0)
        val cals = store.calendars.filter { !it.fixed }
        val first = Item("", kind, "", start, start.plusHours(1), calendar = (cals.firstOrNull { it.shown } ?: cals.firstOrNull())?.id ?: PERSONAL)
        open(Screen.Edit(asKind(first, kind), null, start.toLocalDate()))
    }

    private var suggested: Item? = null
    /** Eine andere App schlägt einen Eintrag vor. Er öffnet sich ausgefüllt, der Nutzer speichert selbst. */
    fun insert(i: android.content.Intent) {
        // Eine angefangene Eingabe nie wegwerfen, einen unberührten Vorschlag schon
        if ((screen as? Screen.Edit)?.let { it.draft != suggested && it.draft != it.first } == true || screen is Screen.Lesson || screen is Screen.Break) { message = Message("Finish this entry first, then try again"); return }
        val zone = java.time.ZoneId.systemDefault()
        fun time(key: String) = i.getLongExtra(key, -1).takeIf { it in 0..4_102_444_800_000 }?.let { java.time.Instant.ofEpochMilli(it) }
        fun text(key: String, max: Int) = i.getStringExtra(key).orEmpty().trim().take(max)
        val allDay = i.getBooleanExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, false)
        val task = i.getBooleanExtra("com.xaytag.TASK", false)
        val from = time(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME)?.atZone(zone)?.toLocalDateTime()
        val to = time(android.provider.CalendarContract.EXTRA_EVENT_END_TIME)?.atZone(zone)?.toLocalDateTime()
        stack.clear(); message = null
        day = from?.toLocalDate() ?: today
        new(from, if (task) Kind.TASK else Kind.EVENT)
        val s = screen as? Screen.Edit ?: return
        val rule = i.getStringExtra(android.provider.CalendarContract.Events.RRULE).orEmpty().split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val days = rule["BYDAY"].orEmpty().split(',').filter { it.isNotEmpty() }
        val repeat = when (rule["FREQ"]) { "DAILY" -> "daily"; "WEEKLY" -> if (days.toSet() == setOf("MO", "TU", "WE", "TH", "FR")) "weekdays" else "weekly"; "MONTHLY" -> "monthly"; "YEARLY" -> "yearly"; else -> "" }
        val whole = allDay || task && from == null
        val remind = if (i.getBooleanExtra("com.xaytag.REMIND", false)) listOf(0) else listOf(if (whole) store.remindDay else store.remindTimed).filter { it >= 0 }
        val start = if (whole) s.draft.day.atStartOfDay() else s.draft.start
        s.draft = s.draft.copy(
            title = text(android.provider.CalendarContract.Events.TITLE, 300), place = text(android.provider.CalendarContract.Events.EVENT_LOCATION, 300), notes = text(android.provider.CalendarContract.Events.DESCRIPTION, 5000),
            start = start, end = if (task) start else if (whole) maxOf(start, to?.let { if (from != null && it > from && it.toLocalTime() == java.time.LocalTime.MIDNIGHT) it.minusDays(1) else it }?.toLocalDate()?.atStartOfDay() ?: start) else to?.takeIf { it > start } ?: start.plusHours(1),
            allDay = whole, repeat = repeat, remind = remind,
        )
        suggested = s.draft
        if (repeat == "weekly" && days.size > 1) message = Message("An entry repeats on one weekday. Add the other days separately.")
    }

    /** Wechselt im neuen Eintrag die Art und setzt passende Erinnerungen. */
    fun asKind(i: Item, kind: Kind): Item {
        val allDay = kind != Kind.EVENT
        val remind = if (allDay) store.remindDay else store.remindTimed
        return i.copy(kind = kind, allDay = allDay, repeat = if (kind == Kind.BIRTHDAY) "yearly" else "", until = null, remind = listOf(remind).filter { it >= 0 })
    }

    fun edit(id: String, day: LocalDate) {
        val old = store[id] ?: return
        if (old.kind == Kind.LESSON) { open(Screen.Lesson(old, old)); return }
        if (old.kind == Kind.BREAK) { open(Screen.Break(old, old)); return }
        val e = occurrence(old, day)
        // Bei Geburtstagen zählt das echte Datum mit dem Jahr, nicht der Tag in diesem Jahr.
        open(Screen.Edit(if (old.kind == Kind.BIRTHDAY) old else old.copy(start = e.start, end = e.end), old, if (old.kind == Kind.BIRTHDAY) old.day else day))
    }

    fun save(s: Screen.Edit, scope: Scope) {
        val new = s.draft
        val old = s.old
        val list = if (old == null) listOf(new.copy(id = newId(), title = new.title.trim()).clean()) else edit(old, s.day, new.copy(title = new.title.trim()), scope)
        // Der geöffnete Termin kann danach eine andere ID oder ein anderes Datum haben.
        stack.clear()
        apply(list, if (old == null) "Saved" else "Changed")
        if (new.kind != Kind.BIRTHDAY) day = new.day
    }

    private fun apply(list: List<Item>, text: String) {
        val before = list.mapNotNull { store[it.id] }
        val added = list.map { it.id } - before.mapTo(HashSet()) { it.id }
        store.put(list)
        message = Message(text) { store.put(before); store.deleteForever(added) }
    }

    fun check(e: Entry) = check(listOf(e.item!!.id to e.day))
    fun check(list: List<Pair<String, LocalDate>>) {
        val done = list.any { (id, d) -> store[id]?.let { d !in it.done } == true }
        val changed = LinkedHashMap<String, Item>()
        for ((id, d) in list) {
            val i = changed[id] ?: store[id] ?: continue
            if (i.kind == Kind.TASK && (d in i.done) != done) changed[id] = toggle(i, d, today)
        }
        if (changed.isNotEmpty()) apply(changed.values.toList(), if (done) "Done" else "Open again")
        clear()
    }

    fun delete(list: List<Pair<Item, LocalDate>>, scope: Scope) {
        val keep = LinkedHashMap<String, Item>()
        val trash = LinkedHashSet<String>()
        for ((item, d) in list) {
            if (item.id in trash) continue
            val left = remove(keep[item.id] ?: item, d, scope)
            if (left == null) { trash += item.id; keep -= item.id } else keep[item.id] = left
        }
        val before = (keep.keys + trash).mapNotNull { store[it] }
        store.put(keep.values.toList())
        store.trash(trash)
        clear()
        if (screen is Screen.Detail) back()
        message = Message(if (trash.isEmpty()) "Deleted" else "Moved to trash") { store.put(before) }
    }

    /** Verschiebt alle um denselben Abstand, damit sie zueinander gleich bleiben. */
    fun move(list: List<Pair<Item, LocalDate>>, to: LocalDate, scope: Scope) {
        val days = ChronoUnit.DAYS.between(list.minOf { it.second }, to)
        if (days == 0L) { clear(); return }
        val now = LinkedHashMap<String, Item>()
        for ((item, d) in list) {
            val current = now[item.id] ?: item
            val e = occurrence(current, d)
            // Bei der ganzen Serie wird jede nur einmal verschoben.
            if (scope != Scope.ONE && item.id in now) continue
            edit(current, d, current.copy(start = e.start.plusDays(days), end = e.end.plusDays(days)), scope).forEach { now[it.id] = it }
        }
        clear()
        if (screen is Screen.Detail) back()
        day = to
        apply(now.values.toList(), "Moved")
    }

    fun copy(list: List<Pair<Item, LocalDate>>, to: LocalDate) {
        val days = ChronoUnit.DAYS.between(list.minOf { it.second }, to)
        clear()
        if (screen is Screen.Detail) back()
        day = to
        apply(list.map { (i, d) -> single(i, d).shift(days).copy(done = emptyMap(), created = 0).clean() }, "Copied")
    }

    fun moveHoliday(h: Holiday, to: LocalDate?) {
        val before = store.holidayChanges
        back()
        store.changeHoliday(h, to)
        if (to != null) day = to
        message = Message(if (to == null) "Hidden" else "Moved") { store.saveHolidays(before) }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            message = Message(try {
                val data = store.read(uri)
                try { store.import(data) } catch (_: WrongPassword) { waiting = data; return@launch }
            } catch (e: Exception) { e.message ?: "This file can't be read" })
        }
    }

    fun month(): YearMonth = YearMonth.from(day)
}
