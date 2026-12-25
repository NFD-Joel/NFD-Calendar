package com.xaytag.app.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.ui.clock
import com.xaytag.app.ui.offset
import com.xaytag.app.ui.shortDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Zeichnet die Widgets neu. Sie zeigen nur, was auf dem Handy liegt, und wecken es dafür nie auf. */
abstract class CalendarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = redraw(context)

    private fun redraw(context: Context) {
        val app = context.applicationContext as App
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                withTimeoutOrNull(8000) { app.store.ready.await(); Widgets.draw(app) }
            } finally {
                pending.finish()
            }
        }
    }
}

class UpcomingWidget : CalendarWidget()
class MonthWidget : CalendarWidget()

/** Was die Widgets gerade zeigen, unabhängig von ihrer Größe. */
class WidgetData(val now: LocalDateTime, val next: List<Pair<LocalDate, Entry>>, val marks: Map<LocalDate, List<String>>, val calendars: List<Cal>, val accents: Boolean, val weekStart: Int)

object Widgets {
    const val TICK = "com.xaytag.app.TICK"
    private val scope = CoroutineScope(Dispatchers.Main)
    private var waiting: Job? = null

    /** Nach Änderungen. Kurz warten, damit viele auf einmal nur einmal zeichnen. */
    fun later(app: App) {
        waiting?.cancel()
        waiting = scope.launch { delay(300); draw(app) }
    }

    private fun ids(app: Context, type: Class<*>) = AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, type))

    fun data(store: Store, now: LocalDateTime): WidgetData {
        val today = now.toLocalDate()
        val agenda = Agenda(store.everything, store.calendars, today, store.country, store.holidayChanges)
        val next = agenda.range(today, today.plusDays(90), once = true, lessons = false)
            .flatMap { (d, l) -> l.filter { !it.done && (it.allDay || it.task || d > today || it.end > now || it.end == it.start && it.start >= now.minusMinutes(5)) }.map { d to it } }.take(8)
        val month = YearMonth.from(today)
        return WidgetData(now, next, agenda.marks(month.atDay(1), month.atEndOfMonth()), store.calendars, store.accents, store.weekStart)
    }

    suspend fun draw(app: App) {
        val upcoming = ids(app, UpcomingWidget::class.java)
        val month = ids(app, MonthWidget::class.java)
        if (upcoming.isEmpty() && month.isEmpty()) return
        val now = LocalDateTime.now()
        val manager = AppWidgetManager.getInstance(app)
        val data = data(app.store, now)
        withContext(Dispatchers.Default) {
            runCatching {
                upcoming.forEach { id -> manager.updateAppWidget(id, sized(manager, id, false) { upcoming(app, data, it) }) }
                month.forEach { id -> manager.updateAppWidget(id, sized(manager, id, true) { month(app, data, it) }) }
            }.onFailure { android.util.Log.e("NFD", "Widget", it) }
        }
        // Neu zeichnen, sobald ein Termin vorbei ist oder ein neuer Tag beginnt. Schläft das Handy, erst beim Aufwachen.
        val change = (data.next.map { it.second }.filter { !it.allDay && !it.task && it.end > now }.map { it.end } + now.toLocalDate().plusDays(1).atStartOfDay()).min().plusSeconds(2)
        app.getSystemService(AlarmManager::class.java).set(
            AlarmManager.RTC, change.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java).setAction(TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    /** Eine Fassung für jede Größe, die das Widget gerade haben kann, meist hoch und quer. */
    private fun sized(manager: AppWidgetManager, id: Int, picture: Boolean, make: (SizeF) -> RemoteViews): RemoteViews {
        val o = manager.getAppWidgetOptions(id)
        fun n(key: String) = o.getInt(key).toFloat()
        val tall = SizeF(n(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), n(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)).takeIf { it.width > 0 && it.height > 0 } ?: SizeF(340f, 210f)
        if (Build.VERSION.SDK_INT < 31) return make(tall)
        @Suppress("DEPRECATION") val sizes = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(4)
        return if (sizes.isEmpty()) make(tall) else RemoteViews(sizes.associateWith(make))
    }

    private fun activity(c: Context, action: String, key: String? = null) = PendingIntent.getActivity(
        c, 0, Intent(c, AppActivity::class.java).setAction(action).setData(key?.let { Uri.fromParts("event", it, null) }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun stroke(d: WidgetData, color: String) = when (if (d.accents) color else "") {
        "yellow" -> R.drawable.stroke_yellow; "orange" -> R.drawable.stroke_orange; "red" -> R.drawable.stroke_red
        "green" -> R.drawable.stroke_green; "teal" -> R.drawable.stroke_teal; "violet" -> R.drawable.stroke_violet
        else -> R.drawable.stroke_grey
    }

    private fun near(day: LocalDate, today: LocalDate) = if (day == today) null else if (day == today.plusDays(1)) "Tomorrow" else shortDay(day)

    private fun sub(c: Context, d: WidgetData, day: LocalDate, e: Entry): String {
        val today = d.now.toLocalDate()
        val item = e.item
        val what = when {
            item == null -> "Holiday"
            item.kind == Kind.BIRTHDAY -> "Birthday" + (e.age?.takeIf { !item.locked }?.let { ", turns $it" } ?: "")
            item.kind == Kind.TASK -> if (e.late) "Since ${shortDay(e.day)}" else if (!e.allDay) clock(c, e.start) else null
            item.kind == Kind.BREAK || e.allDay || e.lastDay > day -> if (e.lastDay > day) "until ${shortDay(e.lastDay)}" else item.place.takeIf { !item.locked }
            else -> listOfNotNull(item.place.takeIf { it.isNotBlank() && !item.locked }, if (e.end > e.start) "until ${clock(c, e.end)}" else null).joinToString(", ")
        }
        return listOfNotNull(near(day, today), what).filter { it.isNotBlank() }.joinToString(", ").ifEmpty { d.calendars.firstOrNull { it.id == item?.calendar }?.name ?: "Today" }.replaceFirstChar { it.uppercase() }
    }

    private fun row(c: Context, d: WidgetData, layout: Int, day: LocalDate, e: Entry): RemoteViews {
        val v = RemoteViews(c.packageName, layout)
        val time = if (e.allDay || e.task || e.day < day) "All day" else clock(c, e.start)
        if (layout == R.layout.widget_line) {
            v.setTextViewText(R.id.time, near(day, d.now.toLocalDate())?.let { if (e.allDay || e.task) it else "$it $time" } ?: if (e.task) "Task" else time)
        } else {
            v.setTextViewText(R.id.time, time)
            v.setTextViewText(R.id.sub, sub(c, d, day, e))
            if (e.task) {
                v.setViewVisibility(R.id.whenBox, View.GONE)
                v.setViewVisibility(R.id.check, View.VISIBLE)
                v.setOnClickPendingIntent(R.id.check, PendingIntent.getBroadcast(c, 0, Intent(c, ReminderReceiver::class.java).setAction(Reminders.DONE).setData(Uri.fromParts("event", e.key, null)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
        }
        v.setTextViewText(R.id.name, e.title)
        v.setInt(R.id.stroke, "setBackgroundResource", stroke(d, e.color))
        v.setOnClickPendingIntent(R.id.row, if (e.item != null) activity(c, Reminders.OPEN, e.key) else activity(c, SHOW, "x|$day"))
        return v
    }

    /** Passt es genau, teilen sich die Karten die Höhe. Sind es weniger, bleiben sie normal groß. */
    private fun fill(c: Context, d: WidgetData, v: RemoteViews, room: Int, narrow: Boolean) {
        val list = d.next.take(room)
        v.removeAllViews(R.id.rows)
        val full = list.size == room
        val layout = if (narrow) (if (full) R.layout.widget_row_narrow_fill else R.layout.widget_row_narrow) else if (full) R.layout.widget_row_fill else R.layout.widget_row
        list.forEach { (day, e) -> v.addView(R.id.rows, row(c, d, layout, day, e)) }
        if (list.isEmpty()) v.addView(R.id.rows, RemoteViews(c.packageName, if (narrow) R.layout.widget_row_narrow else R.layout.widget_row).apply {
            setViewVisibility(R.id.left, View.GONE)
            setViewVisibility(R.id.sub, View.GONE)
            setTextViewText(R.id.name, "Nothing planned")
        })
    }

    fun upcoming(c: Context, d: WidgetData, size: SizeF): RemoteViews {
        val today = d.now.toLocalDate()
        val flat = size.height < 156
        val v = RemoteViews(c.packageName, if (flat) R.layout.widget_flat else R.layout.widget_upcoming)
        v.setTextViewText(R.id.title, shortDay(today))
        if (flat) {
            v.removeAllViews(R.id.rows)
            val room = ((size.height - 40) / 21).toInt().coerceIn(1, 5)
            d.next.take(room).forEach { (day, e) -> v.addView(R.id.rows, row(c, d, R.layout.widget_line, day, e)) }
            if (d.next.isEmpty()) v.addView(R.id.rows, RemoteViews(c.packageName, R.layout.widget_line).apply { setViewVisibility(R.id.stroke, View.GONE); setTextViewText(R.id.name, "Nothing planned") })
        } else {
            fill(c, d, v, ((size.height - 56) / 50).toInt().coerceIn(2, 8), false)
            v.setOnClickPendingIntent(R.id.add, activity(c, NEW))
        }
        v.setOnClickPendingIntent(android.R.id.background, activity(c, SHOW, "x|$today"))
        return v
    }

    fun month(c: Context, d: WidgetData, size: SizeF): RemoteViews {
        val today = d.now.toLocalDate()
        val wide = size.width >= 290 && size.height < 330
        val tall = !wide && size.height >= 330
        val v = RemoteViews(c.packageName, if (wide) R.layout.widget_month_wide else if (tall) R.layout.widget_month_tall else R.layout.widget_month)
        v.setTextViewText(R.id.title, today.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
        val w = if (wide) (size.width - 34) / 2 else size.width - 24
        val h = if (wide) size.height - 46 else if (tall) 210f else size.height - 60
        if (Build.VERSION.SDK_INT >= 31) v.setIcon(R.id.grid, "setImageIcon", Icon.createWithBitmap(grid(c, d, w, h, false)), Icon.createWithBitmap(grid(c, d, w, h, true)))
        else v.setImageViewBitmap(R.id.grid, grid(c, d, w, h, c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES))
        if (wide) fill(c, d, v, ((size.height - 52) / 48).toInt().coerceIn(2, 5), true)
        if (tall) fill(c, d, v, ((size.height - 270) / 50).toInt().coerceIn(1, 6), false)
        v.setOnClickPendingIntent(R.id.add, activity(c, NEW))
        v.setOnClickPendingIntent(android.R.id.background, activity(c, SHOW, "month|$today"))
        return v
    }

    /** Der Monat als Bild. So passt er in jede Größe und hat dieselbe Schrift wie die App. */
    private fun grid(c: Context, d: WidgetData, wDp: Float, hDp: Float, dark: Boolean): Bitmap {
        val scale = c.resources.displayMetrics.density.coerceAtMost(3f)
        val themed = c.createConfigurationContext(Configuration(c.resources.configuration).apply { uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO })
        val bitmap = Bitmap.createBitmap((wDp * scale).toInt().coerceIn(40, 1500), (hDp * scale).toInt().coerceIn(40, 1500), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val today = d.now.toLocalDate()
        val month = YearMonth.from(today)
        val before = offset(month.atDay(1), d.weekStart)
        val weeks = (before + month.lengthOfMonth() + 6) / 7
        val cw = bitmap.width / 7f
        val ch = bitmap.height / (weeks + 0.75f)
        val text = (ch * 0.5f).coerceAtMost(cw * 0.46f).coerceAtMost(16f * scale)
        fun paint(color: Int, font: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = themed.getColor(color); typeface = ResourcesCompat.getFont(c, font); textSize = size; textAlign = Paint.Align.CENTER }
        val name = paint(R.color.widget_muted, R.font.figtree_semibold, text * 0.86f)
        val number = paint(R.color.widget_text, R.font.figtree_medium, text)
        val bold = paint(R.color.widget_background, R.font.figtree_bold, text).apply { color = android.graphics.Color.WHITE }
        val blue = paint(R.color.widget_pill, R.font.figtree_bold, text)
        for (n in 0..6) canvas.drawText(DayOfWeek.of(d.weekStart).plus(n.toLong()).getDisplayName(TextStyle.NARROW, Locale.ENGLISH), cw * (n + 0.5f), ch * 0.52f, name)
        for (day in 1..month.lengthOfMonth()) {
            val at = before + day - 1
            val x = cw * (at % 7 + 0.5f)
            val top = ch * (at / 7 + 0.75f)
            val date = month.atDay(day)
            val now = date == today
            if (now) { val r = minOf(cw * 1.12f, ch) / 2; val m = top + ch / 2; canvas.drawRoundRect(x - r, m - r, x + r, m + r, r * 0.62f, r * 0.62f, blue) }
            canvas.drawText("$day", x, top + ch * 0.44f + text * 0.32f, if (now) bold else number)
            val marks = d.marks[date].orEmpty()
            val each = if (marks.size == 1) 9f * scale else 5f * scale
            val gap = 1.5f * scale
            var left = x - (marks.size * each + (marks.size - 1) * gap) / 2
            val y = top + ch * 0.8f
            marks.forEach { m ->
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (now) android.graphics.Color.WHITE else themed.getColor(when (if (d.accents) m else "") {
                        "yellow" -> R.color.widget_yellow; "orange" -> R.color.widget_orange; "red" -> R.color.widget_red; "green" -> R.color.widget_green; "teal" -> R.color.widget_teal; "violet" -> R.color.widget_violet; else -> R.color.widget_grey
                    })
                }
                canvas.drawRoundRect(left, y, left + each, y + 2.4f * scale, 1.2f * scale, 1.2f * scale, p)
                left += each + gap
            }
        }
        return bitmap
    }

    const val NEW = "com.xaytag.app.NEW"
    const val SHOW = "com.xaytag.app.SHOW"
}
