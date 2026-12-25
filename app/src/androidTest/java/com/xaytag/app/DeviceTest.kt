package com.xaytag.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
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
        device.executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        waitFor("nicht geladen") { main { app.store.all } != null }
        main {
            app.store.deleteForever(app.store.all!!.map { it.id })
            app.store.saveCalendars(FIRST_CALENDARS)
            app.store.startWith("month"); app.store.showAccents(true); app.store.chooseCountry("PY"); app.store.saveHolidays(emptyMap()); app.store.startWeek(1); app.store.remindDefault(10, -1)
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
        tap("List")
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
        val text = runBlocking { withContext(Dispatchers.Main) { app.store.import(Uri.fromFile(f)) } }
        assertEquals("3 entries imported", text)
        assertEquals(before.map { it.copy(created = it.created / 1000 * 1000, modified = it.modified / 1000 * 1000) }, items().map { it.copy(rev = 0) })
        assertEquals("Nothing new in this file", runBlocking { withContext(Dispatchers.Main) { app.store.import(Uri.fromFile(f)) } })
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
}
