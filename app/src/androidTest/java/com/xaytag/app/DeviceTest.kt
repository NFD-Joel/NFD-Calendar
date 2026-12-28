package com.xaytag.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.xaytag.app.core.*
import com.xaytag.app.ui.dayText
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context: Context = inst.targetContext
    private val app = context.applicationContext as App
    private val device = UiDevice.getInstance(inst)
    private val shots = File(context.filesDir, "shots").apply { mkdirs() }
    private val today = LocalDate.now()
    private val month = today.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    private val weekday = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    @get:Rule val onFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, d: Description) { device.takeScreenshot(File(shots, "FAIL-${d.methodName}.png")) }
    }

    private fun <T> main(work: () -> T): T {
        var out: T? = null
        inst.runOnMainSync { out = work() }
        @Suppress("UNCHECKED_CAST") return out as T
    }

    @Before fun setUp() {
        device.pressHome()
        // Der Startbildschirm des Emulators hängt manchmal
        device.wait(androidx.test.uiautomator.Until.findObject(By.pkg("android").text("Wait")), 1500)?.click()
        device.executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        waitFor("nicht geladen") { main { app.store.all } != null }
        main {
            app.store.deleteForever(app.store.all!!.map { it.id })
            app.store.saveCalendars(FIRST_CALENDARS)
            app.store.startWith("month"); app.store.showAccents(true); app.store.chooseCountry("PY"); app.store.saveHolidays(emptyMap()); app.store.startWeek(1); app.store.remindDefault(10, -1); app.store.readContacts(false)
        }
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        repeat(60) { if (ok()) return else Thread.sleep(250) }
        throw AssertionError(what)
    }

    private fun launch() {
        context.startActivity(Intent(context, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        obj("Menu")
        device.waitForIdle()
    }

    private fun shot(name: String) {
        device.waitForIdle()
        Thread.sleep(700)
        device.takeScreenshot(File(shots, "$name.png"))
    }

    private fun find(text: String): UiObject2? = device.findObject(By.text(text).pkg(context.packageName)) ?: device.findObject(By.desc(text).pkg(context.packageName))
    private fun obj(text: String): UiObject2 {
        repeat(40) { find(text)?.let { return it }; Thread.sleep(200) }
        throw AssertionError("'$text' nicht gefunden")
    }
    private fun gone(text: String) = waitFor("'$text' noch da") { find(text) == null }
    private fun tap(text: String) {
        repeat(4) {
            try {
                obj(text).click()
                device.waitForIdle()
                return
            } catch (_: StaleObjectException) {
            }
        }
    }
    private fun swipe(x1: Double, y1: Double, x2: Double, y2: Double) {
        val w = device.displayWidth
        val h = device.displayHeight
        device.swipe((w * x1).toInt(), (h * y1).toInt(), (w * x2).toInt(), (h * y2).toInt(), 18)
        device.waitForIdle()
        Thread.sleep(400)
    }
    private fun put(vararg i: Item) = main { app.store.put(i.toList()) }
    private fun event(title: String, day: LocalDate, from: Int, to: Int, cal: String = PERSONAL, repeat: String = "") =
        Item(newId(), Kind.EVENT, title, day.atTime(from, 0), day.atTime(to, 0), calendar = cal, repeat = repeat).clean()
    private fun full(title: String, day: LocalDate, kind: Kind = Kind.EVENT, last: LocalDate = day) = Item(newId(), kind, title, day.atStartOfDay(), last.atStartOfDay(), true).clean()
    private fun items() = main { app.store.all!! }

    /** Im Datumsdialog behält ein anderes Jahr Tag und Monat, auch wenn man vorher weitergeblättert hat. */
    @Test fun yearKeepsTheDay() {
        val next = today.plusYears(1)
        val paged = next.plusMonths(1)
        val later = next.withYear(paged.year + 1)
        put(event("Next year", next, 10, 11), event("Later year", later, 10, 11))
        main { app.store.startWith("day") }
        launch()
        fun title(d: LocalDate) = d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + d.year
        fun wait(what: String, by: androidx.test.uiautomator.BySelector): UiObject2 = device.wait(Until.findObject(by.pkg(context.packageName)), 8000) ?: throw AssertionError("$what nicht gefunden")
        fun year(shown: LocalDate, to: Int) {
            wait(title(shown), By.textContains(title(shown))).click()
            wait("$to", By.textContains("$to")).click()
            device.waitForIdle(); Thread.sleep(1200)
        }
        tap(weekday); year(today, next.year); shot("60-year"); tap("Go")
        obj("Next year")
        // Weitergeblättert: es gilt trotzdem der gewählte Tag
        tap(next.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
        wait("Weiter", By.descContains("next month")).click(); Thread.sleep(1200)
        year(paged, later.year); shot("61-year-after-paging"); tap("Go")
        obj("Later year")
        main { app.store.startWith("month") }
    }

    private fun door(action: String?, extras: android.os.Bundle, method: String = "add") = context.contentResolver.call(android.net.Uri.parse("content://${context.packageName}.klaus"), method, action, extras)!!
    private fun undoKlaus(r: android.os.Bundle) = door(null, android.os.Bundle().apply { putString("undo", r.getString("undo")) }, "undo")
    private fun showKlaus(r: android.os.Bundle) = context.startActivity(Intent("com.xaytag.app.SHOW", android.net.Uri.fromParts("klaus", r.getString("id"), null)).setClassName(context.packageName, "com.xaytag.app.AppActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    /** Jede andere App wird abgewiesen, hier die Shell. */
    private fun stranger(action: String): String = inst.uiAutomation.executeShellCommandRwe("content call --uri content://${context.packageName}.klaus --method add --arg $action --extra title:s:Fremd").let { p -> p[1].close(); android.os.ParcelFileDescriptor.AutoCloseInputStream(p[0]).use { it.readBytes() }; android.os.ParcelFileDescriptor.AutoCloseInputStream(p[2]).use { String(it.readBytes()) } }
    @Test fun klausEntersDirectly() {
        assertTrue("SecurityException" in stranger("android.intent.action.INSERT")); assertTrue(items().isEmpty())
        val at = today.plusDays(1).atTime(15, 0); fun ms(t: java.time.LocalDateTime) = t.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val r = door(Intent.ACTION_INSERT, android.os.Bundle().apply { putString("title", "Zahnarzt"); putLong("beginTime", ms(at)); putLong("endTime", ms(at.plusHours(1))) })
        assertEquals("Zahnarzt", r.getString("title")); assertTrue(r.getString("text")!!, r.getString("text")!!.startsWith("Tomorrow, ")); assertEquals(at, items().single().start)
        showKlaus(r); obj("Zahnarzt"); shot("72-klaus-gezeigt"); undoKlaus(r); assertTrue(items().single().trashed != null)
        // Zwei Wochentage werden zwei Serien
        val w = door(Intent.ACTION_INSERT, android.os.Bundle().apply { putString("title", "Training"); putLong("beginTime", ms(at)); putString("rrule", "FREQ=WEEKLY;BYDAY=TU,TH") }); val two = items().filter { it.title == "Training" }
        assertEquals(setOf(java.time.DayOfWeek.TUESDAY, java.time.DayOfWeek.THURSDAY), two.map { it.start.dayOfWeek }.toSet()); assertTrue(two.all { it.repeat == "weekly" && it.start >= at }); assertTrue(w.getString("text")!!, w.getString("text")!!.endsWith("Tue, Thu") || w.getString("text")!!.endsWith("Thu, Tue"))
        // Ohne Titel fragt er lieber nach
        assertNull(door(Intent.ACTION_INSERT, android.os.Bundle()).getString("id"))
    }

    /** Was Klaus und andere Apps vorschlagen, steht ausgefüllt da und wird erst mit Save gespeichert. */
    @Test fun insertFromOtherApps() {
        val at = today.plusDays(2).atTime(15, 30); fun ms(t: java.time.LocalDateTime) = t.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun send(i: Intent) = context.startActivity(i.setAction(Intent.ACTION_INSERT).setType("vnd.android.cursor.item/event").setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        launch(); send(Intent().putExtra("title", "Zahnarzt").putExtra("beginTime", ms(at)).putExtra("endTime", ms(at.plusHours(2))).putExtra("eventLocation", "Centro"))
        obj("Zahnarzt"); shot("70-insert"); assertTrue(items().isEmpty()); tap("Save"); gone("Save")
        items().single().let { assertEquals("Zahnarzt", it.title); assertEquals(at, it.start); assertEquals(at.plusHours(2), it.end); assertEquals("Centro", it.place); assertEquals(listOf(10), it.remind) }
        send(Intent().putExtra("title", "Miete").putExtra("beginTime", ms(today.plusDays(1).atTime(8, 0))).putExtra("com.xaytag.TASK", true).putExtra("com.xaytag.REMIND", true))
        obj("Miete"); shot("71-insert-task"); tap("Save"); gone("Save")
        items().first { it.title == "Miete" }.let { assertEquals(Kind.TASK, it.kind); assertEquals(today.plusDays(1).atTime(8, 0), it.start); assertFalse(it.allDay); assertEquals(listOf(0), it.remind) }
        send(Intent().putExtra("title", "Training").putExtra("beginTime", ms(at)).putExtra("rrule", "FREQ=WEEKLY;BYDAY=TU")); obj("Every week"); send(Intent().putExtra("title", "Training 2").putExtra("beginTime", ms(at)).putExtra("rrule", "FREQ=WEEKLY;BYDAY=TU")); obj("Training 2"); tap("Save"); gone("Save"); assertEquals("weekly", items().first { it.title == "Training 2" }.repeat)
        send(Intent().putExtra("title", "Viaje").putExtra("beginTime", ms(at.toLocalDate().atStartOfDay())).putExtra("endTime", ms(at.toLocalDate().atTime(1, 0))).putExtra("allDay", true)); obj("Viaje"); tap("Save"); gone("Save"); items().first { it.title == "Viaje" }.let { assertTrue(it.allDay); assertEquals(it.start, it.end) }
    }

    /** Die Schnittstelle für NFD Clock gibt freie Tage und die erste Uhrzeit heraus, sonst nichts. */
    @Test fun daysForClock() {
        put(event("Secret meeting", today.plusDays(1), 6, 7), full("Vacation", today.plusDays(2), Kind.BREAK, today.plusDays(5)))
        context.contentResolver.query(android.net.Uri.parse("content://com.xaytag.calendar.days/days"), null, null, null, null)!!.use { c ->
            val rows = generateSequence { if (c.moveToNext()) c else null }.map { Triple(it.getString(0), it.getInt(1), it.getInt(2)) }.toList()
            assertEquals(listOf("day", "free", "first"), c.columnNames.toList()); assertEquals(120, rows.size)
            assertEquals("${today.plusDays(1)}", rows[1].first); assertEquals(360, rows[1].third); assertEquals(1, rows[3].second)
        }
        val p = context.packageManager.resolveContentProvider("com.xaytag.calendar.days", 0)!!
        assertEquals("com.xaytag.calendar.permission.FREE_DAYS", p.readPermission)
        assertEquals(android.content.pm.PermissionInfo.PROTECTION_DANGEROUS, context.packageManager.getPermissionInfo(p.readPermission, 0).protection)
    }

    /** Alle Wege zwischen Jahr, Monat und Tag. */
    @Test fun gestures() {
        launch()
        obj(month)
        swipe(.5, .75, .5, .45)
        obj(weekday); obj("Earlier hours")
        // Herunterziehen an der Wochenleiste
        swipe(.5, .2, .5, .5)
        obj(month); gone("Earlier hours")
        swipe(.5, .75, .5, .45); obj("Earlier hours")
        // Herunterziehen im Zeitplan, wenn er ganz oben ist
        swipe(.5, .45, .5, .8)
        gone("Earlier hours"); obj(month)
        swipe(.5, .5, .5, .8)
        obj(today.year.toString()); obj("December")
        tap("December")
        obj("December"); gone("November")
        tap("Year"); obj("November")
        // Mit zwei Fingern
        val root = device.findObject(By.pkg(context.packageName).depth(0))
        root.setGestureMargins(150, 700, 150, 700)
        root.pinchOpen(.8f, 1500); Thread.sleep(500)
        gone("Holidays: Paraguay")
        root.pinchClose(.8f, 1500); Thread.sleep(500)
        obj("Holidays: Paraguay")
        // Seitlich blättern
        tap("Month"); tap("Year"); tap(month); obj(today.year.toString())
        tap(if (find("Today") != null) "Today" else month)
        if (find("OK") != null || find("Go") != null) device.pressBack()
    }

    @Test fun pages() {
        launch()
        swipe(.85, .75, .15, .75)
        obj(today.plusMonths(1).month.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
        tap("Today"); obj(month); gone("Today")
        tap("Day"); swipe(.85, .7, .15, .7)
        obj(today.plusDays(1).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
        tap("Year"); swipe(.85, .5, .15, .5)
        obj(today.plusDays(1).year.plus(1).toString())
    }

    @Test fun newEvent() {
        launch()
        tap("New")
        device.wait(androidx.test.uiautomator.Until.findObject(By.clazz("android.widget.EditText")), 8000)
        inst.sendStringSync("Dentist"); device.waitForIdle()
        shot("20-new")
        tap("Does not repeat"); tap("Every week")
        shot("21-repeat")
        tap("Save")
        waitFor("nicht gespeichert") { items().size == 1 }
        val i = items().single()
        assertEquals("Dentist", i.title); assertEquals("weekly", i.repeat); assertEquals(listOf(10), i.remind); assertEquals(60, i.length.toMinutes())
        tap("Dentist"); obj("Every week"); shot("22-detail")
        tap("Delete"); shot("23-scope"); tap("Only this one")
        waitFor("nicht ausgelassen") { items().single().skip.isNotEmpty() }
        tap("Undo")
        waitFor("nicht zurück") { items().single().skip.isEmpty() }
        assertNull(items().single().trashed)
    }

    @Test fun tasks() {
        val t = full("Order bearings", today.minusDays(3), Kind.TASK)
        put(t)
        launch()
        obj("Since ${dayText(today.minusDays(3))}")
        tap("Mark Order bearings as done")
        waitFor("nicht erledigt") { items().single().done == mapOf(today.minusDays(3) to today) }
        obj("Done: Order bearings")
        tap("Undo"); waitFor("nicht offen") { items().single().done.isEmpty() }
    }

    @Test fun selectByDragging() {
        put(event("One", today, 8, 9), event("Two", today, 10, 11), event("Three", today, 12, 13))
        launch()
        val a = obj("One").visibleCenter
        val b = obj("Three").visibleCenter
        drag(a, b)
        obj("3 selected"); shot("24-select")
        tap("Delete")
        waitFor("nicht gelöscht") { items().all { it.trashed != null } }
        tap("Undo")
        waitFor("nicht zurück") { items().all { it.trashed == null } }
        // Während der Umblende stehen beide Ansichten da
        tap("List"); Thread.sleep(800)
        drag(obj("One").visibleCenter, obj("Two").visibleCenter)
        obj("2 selected")
        tap("2 selected"); obj("Year")
    }

    /** Halten, dann langsam ziehen. */
    private fun drag(a: Point, b: Point) {
        val down = android.os.SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) {
            val e = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            inst.uiAutomation.injectInputEvent(e, true)
        }
        send(0, a.x.toFloat(), a.y.toFloat())
        Thread.sleep(900)
        for (i in 1..20) { send(2, a.x + (b.x - a.x) * i / 20f, a.y + (b.y - a.y) * i / 20f); Thread.sleep(20) }
        send(1, b.x.toFloat(), b.y.toFloat())
        device.waitForIdle()
    }

    @Test fun startView() {
        launch()
        tap("Menu"); tap("Settings"); obj("Start view"); shot("30-settings")
        tap("Start view"); tap("List")
        obj("List")
        launch()
        obj("Upcoming")
        main { app.store.startWith("last") }
        tap("Day"); device.pressHome(); launch()
        obj("Earlier hours")
        assertEquals("day", main { app.store.lastView })
    }

    @Test fun holidays() {
        launch()
        val h = holidays("PY", today, today.plusYears(1), emptyMap()).first()
        tap("List"); tap(h.name); obj("Holiday, Paraguay"); shot("25-holiday")
        tap("Hide")
        assertEquals(setOf(h.key), main { app.store.holidayChanges.keys })
        tap("Undo"); waitFor("nicht zurück") { main { app.store.holidayChanges.isEmpty() } }
        tap("Menu"); tap("Calendars"); shot("31-calendars")
        tap("Show Holidays"); device.pressBack(); gone(h.name)
    }

    @Test fun reminder() {
        val center = context.getSystemService(NotificationManager::class.java)
        main { center.cancelAll() }
        // Klingelt gleich wirklich
        val at = LocalDateTime.now().plusSeconds(75).withSecond(0).withNano(0)
        put(Item(newId(), Kind.TASK, "Ring", at, at, remind = listOf(0)))
        repeat(110) { if (main { center.activeNotifications.isEmpty() }) Thread.sleep(1000) }
        val n = main { center.activeNotifications }.single()
        assertEquals("Ring", n.notification.extras.getString("android.title"))
        n.notification.actions[0].actionIntent.send()
        waitFor("nicht erledigt") { items().single().done.isNotEmpty() }
        waitFor("noch da") { main { center.activeNotifications.isEmpty() } }
    }

    @Test fun backupAndImport() {
        put(event("Kept", today, 8, 9, "work", "monthly"), full("Task", today, Kind.TASK), full("Ana", LocalDate.of(2003, 1, 20), Kind.BIRTHDAY))
        val before = items().map { it.copy(rev = 0) }
        val f = File(context.cacheDir, "x.ics").apply { writeText(main { toIcs(app.store.all!!, app.store.calendars) }) }
        main { app.store.deleteForever(app.store.all!!.map { it.id }) }
        val text = runBlocking { withContext(Dispatchers.Main) { app.store.import(f.readBytes()) } }
        assertEquals("3 entries imported", text)
        assertEquals(before.map { it.copy(created = it.created / 1000 * 1000, modified = it.modified / 1000 * 1000) }, items().map { it.copy(rev = 0) })
        assertEquals("Nothing new in this file", runBlocking { withContext(Dispatchers.Main) { app.store.import(f.readBytes()) } })
        // Steht es auch wirklich so in der Datenbank?
        runBlocking { withContext(Dispatchers.Main) { app.store.flush() } }
        assertEquals(items().toSet(), com.xaytag.app.data.Database(context).items().toSet())
    }

    /** Bilder aller Ansichten, hell, dunkel und ohne Farben. */
    @Test fun looks() {
        val mon = today.withDayOfMonth(1)
        put(
            full("Order bearings", today.minusDays(1), Kind.TASK), event("Electrical machines", today, 8, 11, "school", "weekly"), event("Test motor 3", today, 14, 16, "work").copy(place = "Hall 2", remind = listOf(10, 1440), notes = "Measure the winding first.\nBring the insulation tester."),
            event("Meeting", today, 15, 17, "school"), event("Call supplier", today, 19, 20), event("Return the drill", today.plusDays(2), 16, 17), full("Trip", today.plusDays(4), last = today.plusDays(6)),
            full("Martin", LocalDate.of(2003, today.plusDays(8).monthValue, 20), Kind.BIRTHDAY), event("Report", mon.plusDays(5), 9, 10, "work", "monthly"), event("Club", mon.plusDays(2), 18, 20, repeat = "weekly2"),
        )
        for (mode in listOf("light", "dark", "grey")) {
            device.executeShellCommand("cmd uimode night ${if (mode == "dark") "yes" else "no"}")
            main { app.store.showAccents(mode != "grey") }
            launch()
            shot("01-month-$mode")
            tap("Year"); shot("02-year-$mode")
            tap("Day"); swipe(.5, .5, .5, .9); if (find("Year") != null) tap("Day"); shot("03-day-$mode")
            tap("List"); shot("04-list-$mode")
            if (mode != "grey") { tap("Test motor 3"); shot("05-event-$mode"); tap("Edit"); shot("06-edit-$mode"); device.pressBack(); device.pressBack() }
        }
    }

    /** Auch ein kurzes, schnelles Wischen und erst nach dem Hochscrollen. */
    @Test fun pullDownInDay() {
        launch(); tap("Day"); obj("Earlier hours")
        val w = device.displayWidth / 2; val h = device.displayHeight
        // Langsam, damit es nicht nachrollt
        device.swipe(w, (h * .7).toInt(), w, (h * .5).toInt(), 80); device.waitForIdle(); gone("Earlier hours")
        // Eine lange Bewegung scrollt nur nach oben
        device.swipe(w, (h * .4).toInt(), w, (h * .85).toInt(), 40); device.waitForIdle(); Thread.sleep(900)
        obj("Earlier hours"); obj(weekday)
        device.swipe(w, (h * .55).toInt(), w, (h * .62).toInt(), 4); device.waitForIdle()
        gone("Earlier hours"); obj(month)
    }

    @Test fun yearScrolls() {
        launch(); tap("Year"); obj(today.year.toString())
        swipe(.5, .7, .5, .3); obj("${today.year + 1}")
        swipe(.5, .3, .5, .7); obj("${today.year}")
        swipe(.15, .5, .85, .5); obj("${today.year - 1}")
    }

    @Test fun timetable() {
        launch(); tap("Menu"); tap("Weekly hours"); tap("Entry")
        device.wait(androidx.test.uiautomator.Until.findObject(By.clazz("android.widget.EditText")), 8000)
        inst.sendStringSync("Maths"); device.waitForIdle()
        for (w in java.time.DayOfWeek.entries.drop(1)) tap(w.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
        shot("40-lesson")
        tap("Save")
        waitFor("nicht gespeichert") { items().size == 7 }
        main { app.store.put(app.store.all!!.map { if (it.start.dayOfWeek.value % 2 == 1) it.copy(place = "Room 4", calendar = "work") else it }) }
        put(Item(newId(), Kind.BREAK, "Winter break", today.plusDays(3).atStartOfDay(), today.plusDays(5).atStartOfDay()).clean())
        shot("41-timetable")
        device.pressBack()
        // Heute ist im Test vielleicht ein Feiertag, deshalb ohne
        main { app.store.chooseCountry("") }
        obj("Maths"); shot("42-month-lesson")
        assertTrue(main { Agenda(app.store.all!!, app.store.calendars, today, "", emptyMap()).marks(today, today.plusDays(6)).isEmpty() })
        tap("List"); obj("Winter break"); gone("Maths")
    }

    @Test fun contacts() {
        fun sh(c: String) = device.executeShellCommand(c)
        sh("pm grant ${context.packageName} android.permission.READ_CONTACTS")
        sh("content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:")
        val id = Regex("_id=(\\d+)").findAll(sh("content query --uri content://com.android.contacts/raw_contacts --projection _id")).last().groupValues[1]
        sh("content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$id --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:Ana")
        val d = today.plusDays(1)
        sh("content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$id --bind mimetype:s:vnd.android.cursor.item/contact_event --bind data1:s:${d.withYear(2000)} --bind data2:i:3")
        main { app.store.readContacts(true) }
        waitFor("kein Geburtstag") { main { app.store.contacts.isNotEmpty() } }
        launch(); tap("List"); tap("Ana"); obj("Open contact"); obj("Turns ${d.year - 2000}"); shot("43-contact")
        assertTrue(items().isEmpty())
        // Selbst eingetragen: nicht doppelt
        put(full("ana", d.withYear(2000), Kind.BIRTHDAY))
        assertEquals(1, main { app.store.everything.size })
        sh("content delete --uri content://com.android.contacts/raw_contacts/$id")
    }

    @Test fun locked() {
        device.executeShellCommand("locksettings set-pin 1111")
        try {
            put(event("Private talk", today, 9, 10).copy(place = "Clinic"))
            launch(); tap("Private talk"); tap("Lock"); pin()
            waitFor("nicht gesperrt") { items().single().locked }
            device.pressHome(); Thread.sleep(500); launch()
            gone("Private talk"); obj("Locked event"); shot("44-locked")
            main { app.store.accents } // Zustand laden
            tap("Locked event"); pin(); obj("Private talk"); obj("Clinic")
            tap("Unlock"); waitFor("nicht entsperrt") { !items().single().locked }
        } finally {
            device.executeShellCommand("locksettings clear --old 1111")
        }
    }

    private fun pin() {
        Thread.sleep(2500)
        device.executeShellCommand("input text 1111"); Thread.sleep(400)
        device.pressEnter(); Thread.sleep(1500)
    }

    @Test fun lockedImport() {
        val i = event("Hidden", today, 9, 10).copy(locked = true, created = 1000, modified = 1000)
        val data = Sealed.write(toIcs(listOf(i), FIRST_CALENDARS), Secret.create("password", 1000))
        fun load(p: String?) = runBlocking { withContext(Dispatchers.Main) { app.store.import(data, p) } }
        assertThrows(WrongPassword::class.java) { load("wrong") }
        assertEquals("1 entry imported", load("password"))
        assertTrue(items().single().locked)
    }

    /** Von Version 0.1 mit vorhandenen Terminen. */
    @Test fun databaseFromFirstVersion() {
        context.deleteDatabase("old.db")
        context.openOrCreateDatabase("old.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE items (id TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, start TEXT NOT NULL, stop TEXT NOT NULL, allday INTEGER NOT NULL, calendar TEXT NOT NULL, place TEXT NOT NULL, notes TEXT NOT NULL, repeat TEXT NOT NULL, until TEXT, skip TEXT NOT NULL, remind TEXT NOT NULL, done TEXT NOT NULL, created INTEGER NOT NULL, modified INTEGER NOT NULL, trashed INTEGER, rev INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE calendars (id TEXT PRIMARY KEY, name TEXT NOT NULL, color TEXT NOT NULL, shown INTEGER NOT NULL, place INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE gone (id TEXT PRIMARY KEY, time INTEGER NOT NULL)")
            db.execSQL("INSERT INTO items VALUES ('a','EVENT','Old','2026-12-25T10:00','2026-12-25T11:00',0,'personal','','','weekly',NULL,'','10','',1,2,NULL,3)")
            db.version = 1
        }
        val i = com.xaytag.app.data.Database(context, "old.db").items().single()
        assertEquals("Old", i.title); assertFalse(i.locked); assertEquals("weekly", i.repeat); assertEquals(3L, i.rev)
    }

    /** Beide Widgets in allen Größen, hell und dunkel. Nichts darf abgeschnitten sein. */
    @Test fun widgets() {
        val now = today.atTime(9, 30)
        put(
            full("Order bearings", today.minusDays(1), Kind.TASK), event("Test motor 3", today, 14, 16, "work").copy(place = "Hall 2"), event("Call supplier", today, 19, 20), event("Over", today, 7, 8), event("Return the drill", today.plusDays(1), 16, 17, "school"),
            full("Trip", today.plusDays(4), last = today.plusDays(6)), full("Martin", today.plusDays(8).withYear(2003), Kind.BIRTHDAY), event("Report", today.plusDays(9), 9, 10, "work"), event("Club", today.plusDays(12), 18, 20).copy(locked = true),
        )
        val data = main { com.xaytag.app.data.Widgets.data(app.store, now) }
        assertFalse(data.next.any { it.second.title == "Over" })
        val few = com.xaytag.app.data.WidgetData(now, data.next.take(1), data.marks, data.calendars, true, 1)
        val none = com.xaytag.app.data.WidgetData(now, emptyList(), emptyMap(), data.calendars, true, 1)
        val den = context.resources.displayMetrics.density
        val W = com.xaytag.app.data.Widgets
        val sheets = listOf(
            "upcoming" to listOf(Triple(374f, 96f, data), Triple(374f, 120f, data), Triple(374f, 160f, data), Triple(374f, 225f, data), Triple(374f, 225f, few), Triple(374f, 225f, none), Triple(374f, 310f, data)),
            "month" to listOf(Triple(374f, 225f, data), Triple(374f, 225f, none), Triple(180f, 225f, data), Triple(374f, 460f, data)),
        )
        for (night in listOf(false, true)) for ((name, cases) in sheets) {
            val themed = context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration).apply { uiMode = if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO })
            val all = android.graphics.Bitmap.createBitmap((398 * den).toInt(), (cases.sumOf { it.second.toDouble() + 12 } * den + 12 * den).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(all).apply { drawColor(0xFF6E8796.toInt()) }
            var y = 12 * den
            main {
                for ((w, h, d) in cases) {
                    val size = android.util.SizeF(w, h)
                    val v = (if (name == "month") W.month(context, d, size) else W.upcoming(context, d, size)).apply(themed, android.widget.FrameLayout(themed))
                    val pw = (w * den).toInt(); val ph = (h * den).toInt()
                    // setIcon lädt das Bild erst beim Anzeigen, das reicht hier
                    v.measure(android.view.View.MeasureSpec.makeMeasureSpec(pw, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(ph, android.view.View.MeasureSpec.EXACTLY))
                    v.layout(0, 0, pw, ph)
                    v.findViewById<android.view.ViewGroup>(R.id.rows)?.let { rows ->
                        for (i in 0 until rows.childCount) {
                            val row = rows.getChildAt(i)
                            assertTrue("$name $h Zeile $i: ${row.bottom} > ${rows.height}", row.bottom <= rows.height + den)
                            val text = row.findViewById<android.widget.TextView>(R.id.name)
                            assertTrue("$name $h Text $i", text.height >= text.layout.height && row.height + den >= (text.parent as android.view.View).height.coerceAtLeast(text.height))
                            row.findViewById<android.widget.TextView>(R.id.sub)?.takeIf { it.visibility == android.view.View.VISIBLE }?.let { s -> assertTrue("$name $h Unterzeile $i", s.height >= s.layout.height && (s.parent as android.view.View).bottom <= row.height) }
                        }
                    }
                    canvas.save(); canvas.translate(12 * den, y); v.draw(canvas); canvas.restore()
                    y += ph + 12 * den
                }
            }
            File(shots, "50-widget-$name-${if (night) "dark" else "light"}.png").outputStream().use { all.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
