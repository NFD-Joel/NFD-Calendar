package com.xaytag.app.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.xaytag.app.App
import com.xaytag.app.core.dayInfos
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Für NFD Clock: die nächsten Tage, frei oder nicht, und wann der erste Termin beginnt. Nur lesen, nur mit Erlaubnis des Nutzers. */
class DaysProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        val app = context?.applicationContext as? App ?: return null
        val list = runBlocking {
            withTimeoutOrNull(4000) {
                val s = withContext(Dispatchers.Main) { app.store.ready.await(); val s = app.store; Pair(Pair(s.all.orEmpty(), s.calendars), Pair(s.country, s.holidayChanges)) }
                dayInfos(s.first.first, s.first.second, s.second.first, s.second.second, LocalDate.now(), AHEAD)
            }
        } ?: return null
        return MatrixCursor(arrayOf("day", "free", "first"), list.size).apply { list.forEach { addRow(arrayOf<Any>("${it.day}", if (it.free) 1 else 0, it.first ?: -1)) } }
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.dir/vnd.com.xaytag.calendar.days"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

    companion object {
        /** Lang genug für jede Ferienzeit. */
        const val AHEAD = 120L
        /** Sagt der Uhr nur, dass sie neu lesen soll. */
        fun changed(c: Context) = c.sendBroadcast(Intent("com.xaytag.calendar.CHANGED").setPackage("com.xaytag.clock"))
    }
}
