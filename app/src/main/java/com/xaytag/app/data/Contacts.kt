package com.xaytag.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Event
import com.xaytag.app.core.CONTACT
import com.xaytag.app.core.Item
import com.xaytag.app.core.Kind
import com.xaytag.app.core.NO_YEAR
import java.time.LocalDate

/** Geburtstage aus den Kontakten des Handys. Sie werden nur gelesen und nie gespeichert oder gesichert. */
object Contacts {
    fun allowed(context: Context) = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun uri(id: String): Uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, id.removePrefix(CONTACT))

    /** "2003-01-20", "--01-20" oder "20030120", je nachdem, welche App den Kontakt angelegt hat. */
    fun date(text: String): LocalDate? {
        val m = Regex("(?:(\\d{4})-?|--)(\\d\\d)-?(\\d\\d)(?:T.*)?").matchEntire(text.trim()) ?: return null
        val year = m.groupValues[1].toIntOrNull()?.takeIf { it > NO_YEAR } ?: NO_YEAR
        return runCatching { LocalDate.of(year, m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
    }

    fun birthdays(context: Context): List<Item> {
        if (!allowed(context)) return emptyList()
        val columns = arrayOf(ContactsContract.Data.LOOKUP_KEY, ContactsContract.Data.DISPLAY_NAME, Event.START_DATE)
        val cursor = context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI, columns, "${ContactsContract.Data.MIMETYPE}=? AND ${Event.TYPE}=?", arrayOf(Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString()), null,
        ) ?: return emptyList()
        return cursor.use { c ->
            generateSequence { if (c.moveToNext()) c else null }.mapNotNull {
                val day = date(it.getString(2) ?: return@mapNotNull null) ?: return@mapNotNull null
                Item(CONTACT + (it.getString(0) ?: return@mapNotNull null), Kind.BIRTHDAY, it.getString(1).orEmpty(), day.atStartOfDay(), day.atStartOfDay(), true).clean()
            }.toList().distinctBy { it.id }
        }
    }
}
