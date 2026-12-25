package com.xaytag.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.TelephonyManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.xaytag.app.core.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val DAY_MS = 86_400_000L
private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private val BACKUP = listOf("ics", SEALED_EXT).map { Regex("NFD Calendar \\d{4}-\\d\\d-\\d\\d\\.$it") }
private const val KEEP = 14

/** Alle Einträge und Einstellungen. Nur vom Hauptthread benutzen, geschrieben wird der Reihe nach im Hintergrund. */
class Store(private val context: Context, private val db: Database = Database(context)) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val ready = CompletableDeferred<Unit>()
    var onChanged: () -> Unit = {}

    /** null, solange noch geladen wird. */
    var all by mutableStateOf<List<Item>?>(null)
        private set
    var calendars by mutableStateOf(FIRST_CALENDARS)
        private set
    var accents by mutableStateOf(prefs.getBoolean("accents", true))
        private set
    var startView by mutableStateOf(prefs.getString("start", "month")!!)
        private set
    var weekStart by mutableStateOf(prefs.getInt("weekStart", 1))
        private set
    var country by mutableStateOf(prefs.getString("country", null) ?: here().also { c -> prefs.edit { putString("country", c) } })
        private set
    var holidayChanges by mutableStateOf(loadChanges())
        private set
    var remindTimed by mutableStateOf(prefs.getInt("remindTimed", 10))
        private set
    var remindDay by mutableStateOf(prefs.getInt("remindDay", -1))
        private set
    var trashDays by mutableStateOf(prefs.getInt("trashDays", 30))
        private set
    var backupFolder by mutableStateOf(prefs.getString("backup", null)?.let(Uri::parse))
        private set
    var lastBackup by mutableStateOf(prefs.getLong("lastBackup", 0))
        private set
    var backupError by mutableStateOf<String?>(null)
        private set
    var backingUp by mutableStateOf(false)
        private set
    /** Geburtstage aus den Kontakten, nur im Speicher. */
    var contacts by mutableStateOf<List<Item>>(emptyList())
        private set
    var useContacts by mutableStateOf(prefs.getBoolean("contacts", false))
        private set
    var secret by mutableStateOf(readSecret())
        private set
    private var changed = prefs.getLong("changed", 0)

    init {
        scope.launch {
            val (items, cals) = withContext(disk) { db.items() to db.calendars() }
            // Namen der festen Kalender kommen immer aus der App, sie können sich mit einer Version ändern.
            // Kommen später feste Kalender dazu, fehlen sie sonst in alten Datenbanken.
            calendars = if (cals.isEmpty()) FIRST_CALENDARS else cals.map { c -> FIRST_CALENDARS.firstOrNull { it.fixed && it.id == c.id }?.let { c.copy(name = it.name) } ?: c } + FIRST_CALENDARS.filter { f -> f.fixed && cals.none { it.id == f.id } }
            all = items
            loadContacts()
            val old = System.currentTimeMillis() - trashDays * DAY_MS
            if (trashDays > 0) deleteForever(items.filter { it.trashed != null && it.trashed < old }.map { it.id })
            ready.complete(Unit)
            onChanged()
        }
    }

    /** Land aus dem Mobilfunknetz, der SIM oder der Sprache. Dafür braucht es keine Berechtigung. */
    private fun here(): String {
        val phone = context.getSystemService(TelephonyManager::class.java)
        return listOf(runCatching { phone?.networkCountryIso }.getOrNull(), runCatching { phone?.simCountryIso }.getOrNull(), Locale.getDefault().country)
            .firstNotNullOfOrNull { c -> c?.uppercase(Locale.ROOT)?.takeIf { x -> COUNTRIES.any { it.first == x } } } ?: ""
    }

    operator fun get(id: String): Item? = all?.firstOrNull { it.id == id } ?: contacts.firstOrNull { it.id == id }

    /** Alles, was im Kalender steht. Wen man selbst eingetragen hat, kommt nicht noch einmal aus den Kontakten. */
    val everything: List<Item> get() {
        val own = all.orEmpty()
        if (contacts.isEmpty()) return own
        val known = own.filter { it.kind == Kind.BIRTHDAY && it.trashed == null }.mapTo(HashSet()) { Triple(it.title.lowercase(), it.day.month, it.day.dayOfMonth) }
        val remind = listOf(remindDay).filter { it >= 0 }
        return own + contacts.filter { Triple(it.title.lowercase(), it.day.month, it.day.dayOfMonth) !in known }.map { it.copy(remind = remind) }
    }

    val free: FreeDays get() = FreeDays(all.orEmpty(), calendars, country, holidayChanges)

    suspend fun loadContacts() {
        val now = if (useContacts) withContext(Dispatchers.IO) { runCatching { Contacts.birthdays(context) }.getOrDefault(emptyList()) } else emptyList()
        if (now != contacts) { contacts = now; onChanged() }
    }

    fun readContacts(on: Boolean) {
        useContacts = on
        prefs.edit { putBoolean("contacts", on) }
        refreshContacts()
    }

    fun refreshContacts() { scope.launch { loadContacts() } }

    fun put(list: List<Item>, keepTime: Boolean = false) {
        if (list.isEmpty()) return
        val now = System.currentTimeMillis()
        val old = all.orEmpty().associateBy { it.id }
        val new = list.map { i ->
            i.copy(created = if (i.created == 0L) now else i.created, modified = if (keepTime && i.modified > 0) i.modified else now, rev = (old[i.id]?.rev ?: 0) + 1)
        }.associateBy { it.id }
        all = all.orEmpty().map { new[it.id] ?: it } + new.values.filter { it.id !in old }
        write { db.put(new.values.toList()) }
    }

    fun trash(ids: Collection<String>) = put(ids.mapNotNull { get(it) }.map { it.copy(trashed = System.currentTimeMillis()) })
    fun restore(ids: Collection<String>) = put(ids.mapNotNull { get(it) }.map { it.copy(trashed = null) })

    fun deleteForever(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val gone = ids.toSet()
        all = all.orEmpty().filter { it.id !in gone }
        write { db.remove(gone) }
    }

    fun saveCalendars(list: List<Cal>) {
        calendars = list
        write { db.setCalendars(list) }
    }

    private fun write(work: () -> Unit) {
        changed = System.currentTimeMillis()
        prefs.edit { putLong("changed", changed) }
        scope.launch(disk) { work() }
        onChanged()
    }

    /** Wartet, bis alles auf der Platte ist. */
    suspend fun flush() = withContext(disk) {}

    // Einstellungen

    fun showAccents(on: Boolean) { accents = on; prefs.edit { putBoolean("accents", on) }; onChanged() }
    fun startWith(view: String) { startView = view; prefs.edit { putString("start", view) } }
    var lastView: String
        get() = prefs.getString("lastView", "month")!!
        set(v) = prefs.edit { putString("lastView", v) }
    fun startWeek(day: Int) { weekStart = day; prefs.edit { putInt("weekStart", day) }; onChanged() }
    fun chooseCountry(code: String) { country = code; prefs.edit { putString("country", code) }; onChanged() }
    fun remindDefault(timed: Int, day: Int) { remindTimed = timed; remindDay = day; prefs.edit { putInt("remindTimed", timed); putInt("remindDay", day) }; onChanged() }
    fun keepTrash(days: Int) { trashDays = days; prefs.edit { putInt("trashDays", days) } }

    private fun loadChanges(): Map<String, LocalDate?> = prefs.getStringSet("holidays", emptySet())!!.associate { s ->
        s.substringBeforeLast('=') to s.substringAfterLast('=').takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
    }

    /** [day] null: ausblenden. */
    fun changeHoliday(h: Holiday, day: LocalDate?) = saveHolidays(if (day == h.original) holidayChanges - h.key else holidayChanges + (h.key to day))
    fun saveHolidays(map: Map<String, LocalDate?>) {
        holidayChanges = map
        prefs.edit { putStringSet("holidays", map.mapTo(HashSet()) { "${it.key}=${it.value ?: ""}" }) }
        onChanged()
    }

    // Passwort für gesperrte Einträge in der Sicherung

    private fun readSecret(): Secret? {
        fun bytes(key: String) = prefs.getString(key, null)?.let { android.util.Base64.decode(it, android.util.Base64.NO_WRAP) }
        return Secret(prefs.getInt("secretRounds", 0).takeIf { it > 0 } ?: return null, bytes("secretSalt") ?: return null, bytes("secretKey") ?: return null)
    }

    private fun keepSecret(s: Secret?) {
        fun text(b: ByteArray?) = b?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }
        secret = s
        prefs.edit { putInt("secretRounds", s?.iterations ?: 0); putString("secretSalt", text(s?.salt)); putString("secretKey", text(s?.key)) }
        backup(true)
    }

    suspend fun setPassword(password: String) = keepSecret(withContext(Dispatchers.Default) { Secret.create(password) })
    fun removePassword() = keepSecret(null)

    // Sicherung

    fun chooseBackup(uri: Uri?) {
        val old = backupFolder
        if (uri != null) runCatching { context.contentResolver.takePersistableUriPermission(uri, READ_WRITE) }
        if (old != null && old != uri) runCatching { context.contentResolver.releasePersistableUriPermission(old, READ_WRITE) }
        backupFolder = uri
        backupError = null
        lastBackup = 0
        prefs.edit { putString("backup", uri?.toString()); putLong("lastBackup", 0) }
        backup()
    }

    /** Eine Datei am Tag. So ist auch ein versehentlich gelöschter Termin von letzter Woche noch da. */
    fun backup(force: Boolean = false) {
        val folder = backupFolder ?: return
        val list = all ?: return
        if (backingUp || (!force && backupError == null && lastBackup >= changed)) return
        backingUp = true
        val time = System.currentTimeMillis()
        val cals = calendars
        val key = secret
        scope.launch {
            backupError = withContext(disk) {
                try {
                    val tree = SafTree(context, folder)
                    tree.write(listOf("NFD Calendar ${LocalDate.now()}.ics"), toIcs(list.filter { it.trashed == null && !it.locked }, cals).toByteArray())
                    val locked = list.filter { it.trashed == null && it.locked }
                    val sealed = "NFD Calendar ${LocalDate.now()}.$SEALED_EXT"
                    if (key != null && locked.isNotEmpty()) tree.write(listOf(sealed), Sealed.write(toIcs(locked, cals), key)) else tree.delete(listOf(sealed))
                    for (kind in BACKUP) tree.list(emptyList()).filter { !it.dir && kind.matches(it.name) }.map { it.name }.sortedDescending().drop(KEEP).forEach { tree.delete(listOf(it)) }
                    null
                } catch (e: Exception) {
                    e.message ?: "The backup folder can't be written"
                }
            }
            backingUp = false
            if (backupError == null) {
                lastBackup = time
                prefs.edit { putLong("lastBackup", time) }
            }
        }
    }

    suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw java.io.IOException("This file can't be read")
    }

    /** Liest eine .ics-Datei ein. Was schon da und neuer ist, bleibt. Gesperrte Dateien brauchen [password]. */
    suspend fun import(data: ByteArray, password: String? = null): String {
        val result = withContext(Dispatchers.Default) {
            val text = if (!Sealed.matches(data)) String(data, Charsets.UTF_8) else {
                val (rounds, salt) = Sealed.head(data)
                val own = secret?.takeIf { password == null && it.iterations == rounds && it.salt.contentEquals(salt) }
                Sealed.read(data, own ?: Secret.of(password ?: throw WrongPassword(), rounds, salt))
            }
            fromIcs(text, ZoneId.systemDefault(), System.currentTimeMillis())
        }
        val (items, cals) = matchCalendars(result.items, result.calendars, calendars)
        val new = items.distinctBy { it.id }.filter { i -> get(i.id).let { it == null || it.trashed != null || it.modified < i.modified } }
        if (cals != calendars) saveCalendars(cals)
        put(new, keepTime = true)
        return listOfNotNull(
            if (new.isEmpty()) "Nothing new in this file" else "${plural(new.size, "entry", "entries")} imported",
            result.simplified.takeIf { it > 0 }?.let { "${plural(it, "series", "series")} added only once, because this repeat isn't supported" },
            result.broken.takeIf { it > 0 }?.let { "$it unreadable" },
        ).joinToString(". ")
    }
}

fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
