package com.xaytag.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.xaytag.app.core.Cal
import com.xaytag.app.core.Item
import com.xaytag.app.core.Kind
import java.time.LocalDate
import java.time.LocalDateTime

/** [Item.modified], [Item.rev] und die Tabelle gone sind schon für den späteren Abgleich mit einem Server da. */
class Database(context: Context, name: String = "calendar.db") : SQLiteOpenHelper(context, name, null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE items (id TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, start TEXT NOT NULL, stop TEXT NOT NULL, allday INTEGER NOT NULL, " +
                "calendar TEXT NOT NULL, place TEXT NOT NULL, notes TEXT NOT NULL, repeat TEXT NOT NULL, until TEXT, skip TEXT NOT NULL, remind TEXT NOT NULL, done TEXT NOT NULL, " +
                "created INTEGER NOT NULL, modified INTEGER NOT NULL, trashed INTEGER, rev INTEGER NOT NULL, locked INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL("CREATE TABLE calendars (id TEXT PRIMARY KEY, name TEXT NOT NULL, color TEXT NOT NULL, shown INTEGER NOT NULL, place INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE gone (id TEXT PRIMARY KEY, time INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE items ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    private fun parts(text: String) = text.split(',').filter { it.isNotEmpty() }

    fun items(): List<Item> = readableDatabase.query("items", null, null, null, null, null, null).use { c ->
        fun i(name: String) = c.getColumnIndexOrThrow(name)
        generateSequence { if (c.moveToNext()) c else null }.map {
            Item(
                it.getString(i("id")), Kind.valueOf(it.getString(i("kind"))), it.getString(i("title")), LocalDateTime.parse(it.getString(i("start"))), LocalDateTime.parse(it.getString(i("stop"))), it.getInt(i("allday")) == 1,
                it.getString(i("calendar")), it.getString(i("place")), it.getString(i("notes")), it.getString(i("repeat")), it.getString(i("until"))?.let(LocalDate::parse),
                parts(it.getString(i("skip"))).mapTo(LinkedHashSet(), LocalDate::parse), parts(it.getString(i("remind"))).map(String::toInt),
                parts(it.getString(i("done"))).associate { d -> LocalDate.parse(d.substringBefore('/')) to LocalDate.parse(d.substringAfter('/')) },
                it.getLong(i("created")), it.getLong(i("modified")), if (it.isNull(i("trashed"))) null else it.getLong(i("trashed")), it.getLong(i("rev")), it.getInt(i("locked")) == 1,
            )
        }.toList()
    }

    fun put(list: List<Item>) = change { db ->
        list.forEach { n ->
            db.insertWithOnConflict("items", null, ContentValues().apply {
                put("id", n.id); put("kind", n.kind.name); put("title", n.title); put("start", n.start.toString()); put("stop", n.end.toString()); put("allday", if (n.allDay) 1 else 0)
                put("calendar", n.calendar); put("place", n.place); put("notes", n.notes); put("repeat", n.repeat); put("until", n.until?.toString())
                put("skip", n.skip.joinToString(",")); put("remind", n.remind.joinToString(",")); put("done", n.done.entries.joinToString(",") { "${it.key}/${it.value}" })
                put("created", n.created); put("modified", n.modified); put("trashed", n.trashed); put("rev", n.rev); put("locked", if (n.locked) 1 else 0)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("gone", "id=?", arrayOf(n.id))
        }
    }

    fun remove(ids: Collection<String>) = change { db ->
        ids.forEach { id ->
            db.delete("items", "id=?", arrayOf(id))
            db.insertWithOnConflict("gone", null, ContentValues().apply { put("id", id); put("time", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun calendars(): List<Cal> = readableDatabase.rawQuery("SELECT id, name, color, shown FROM calendars ORDER BY place", null).use { c ->
        generateSequence { if (c.moveToNext()) Cal(c.getString(0), c.getString(1), c.getString(2), c.getInt(3) == 1) else null }.toList()
    }

    fun setCalendars(list: List<Cal>) = change { db ->
        db.delete("calendars", null, null)
        list.forEachIndexed { i, c ->
            db.insertOrThrow("calendars", null, ContentValues().apply { put("id", c.id); put("name", c.name); put("color", c.color); put("shown", if (c.shown) 1 else 0); put("place", i) })
        }
    }

    private fun change(work: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            work(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
