package com.xaytag.app.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.Item
import com.xaytag.app.core.Kind
import com.xaytag.app.core.dueAlarms
import com.xaytag.app.core.nextAlarm
import com.xaytag.app.core.occurrence
import com.xaytag.app.core.on
import com.xaytag.app.core.toggle
import com.xaytag.app.ui.whenText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

const val SNOOZE = 10 * 60_000L

/** Stellt immer nur einen Wecker, für die nächste Erinnerung. Nur vom Hauptthread benutzen. */
class Reminders(private val context: Context, private val store: Store) {
    private val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val center = context.getSystemService(NotificationManager::class.java)
    private var planned: Long? = null

    init {
        center.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
    }

    private fun local(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Schlüssel eines Termins: ID und Tag. */
    private fun find(key: String): Pair<Item, LocalDate>? {
        val item = store[key.substringBeforeLast('|')]?.takeIf { it.trashed == null } ?: return null
        val day = runCatching { LocalDate.parse(key.substringAfterLast('|')) }.getOrNull() ?: return null
        return (item to day).takeIf { item.on(day) && day !in item.done }
    }

    /** Nach jeder Änderung: Wecker neu stellen, Gelöschtes und Erledigtes aus der Leiste nehmen. */
    fun plan() {
        if (store.all == null) return
        val all = store.everything
        center.activeNotifications.filter { it.id == ID && find(it.tag.orEmpty()) == null }.forEach { center.cancel(it.tag, ID) }
        val snoozed = prefs.all.filterKeys { it.startsWith("snooze:") }
        val gone = snoozed.keys.filter { find(it.substringAfter(':')) == null }
        if (gone.isNotEmpty()) prefs.edit { gone.forEach(::remove) }
        val now = System.currentTimeMillis()
        val next = listOfNotNull(nextAlarm(all, local(now), store.free::drops)?.let(::ms), (snoozed - gone.toSet()).values.mapNotNull { it as? Long }.minOrNull()).minOrNull()
        if (next == planned) return
        planned = next
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java).setAction(CHECK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (next == null) alarms.cancel(intent)
        else if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
    }

    /** Zeigt alles, was fällig ist, auch was ein ausgeschaltetes Handy verpasst hat. */
    fun fire() {
        if (store.all == null) return
        val all = store.everything
        val now = System.currentTimeMillis()
        val last = prefs.getLong("last", now).coerceIn(now - DAY_MS, now)
        val today = local(now)
        for (a in dueAlarms(all, local(last), today, store.free::drops)) {
            // Erst danach angelegt oder geändert: Das hat der Nutzer gerade selbst gesehen.
            if (ms(a.time) < a.item.modified) continue
            val e = occurrence(a.item, a.day)
            val over = a.item.kind == Kind.EVENT && if (e.allDay) e.lastDay < today.toLocalDate() else e.end < today.minusHours(1)
            if (!over) show(a.item, a.day)
        }
        prefs.all.filter { (k, v) -> k.startsWith("snooze:") && v is Long && v <= now }.keys.forEach { k ->
            prefs.edit { remove(k) }
            find(k.substringAfter(':'))?.let { (item, day) -> show(item, day) }
        }
        prefs.edit { putLong("last", now) }
        planned = null
        plan()
    }

    private fun show(item: Item, day: LocalDate) {
        val key = "${item.id}|$day"
        val data = Uri.fromParts("event", key, null)
        fun act(action: String) = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java).setAction(action).setData(data), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun button(text: String, action: String) = Notification.Action.Builder(Icon.createWithResource(context, R.drawable.bell), text, act(action)).build()
        val open = PendingIntent.getActivity(context, 0, Intent(context, AppActivity::class.java).setAction(OPEN).setData(data), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val e = occurrence(item, day)
        val what = if (item.kind == Kind.BIRTHDAY) "Birthday" + (e.age?.let { ", turns $it" } ?: "") else null
        val text = listOfNotNull(what, whenText(context, e), item.place.takeIf { it.isNotBlank() && !item.locked }).joinToString(" · ")
        val public = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.bell).setContentTitle("Reminder").build()
        runCatching {
            center.notify(
                key, ID,
                Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.bell).setContentTitle(item.open).setContentText(text)
                    .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public)
                    .setContentIntent(open).setAutoCancel(true).setShowWhen(true)
                    .apply { if (item.kind == Kind.TASK) addAction(button("Done", DONE)) }.addAction(button("In 10 minutes", LATER)).build(),
            )
        }
    }

    fun done(key: String) {
        center.cancel(key, ID)
        val (item, day) = find(key) ?: return
        store.put(listOf(toggle(item, day, LocalDate.now())))
    }

    fun later(key: String) {
        center.cancel(key, ID)
        prefs.edit { putLong("snooze:$key", System.currentTimeMillis() + SNOOZE) }
        plan()
    }

    companion object {
        const val CHANNEL = "reminders"
        const val ID = 2
        const val OPEN = "com.xaytag.app.OPEN"
        const val CHECK = "com.xaytag.app.CHECK"
        const val DONE = "com.xaytag.app.DONE"
        const val LATER = "com.xaytag.app.LATER"
    }
}

/** Vom Wecker, nach einem Neustart, nach einem Update der App und wenn sich Uhr oder Zeitzone ändern. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                withTimeoutOrNull(8000) {
                    app.store.ready.await()
                    val key = intent.data?.schemeSpecificPart
                    when (intent.action) {
                        Reminders.DONE -> key?.let(app.reminders::done)
                        Reminders.LATER -> key?.let(app.reminders::later)
                        Widgets.TICK -> {}
                        else -> { app.store.loadContacts(); app.reminders.fire() }
                    }
                    app.store.flush()
                    Widgets.draw(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
