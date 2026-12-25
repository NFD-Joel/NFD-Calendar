package com.xaytag.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.DAY_MS
import com.xaytag.app.data.plural

/** Zu jedem Treffer der nächste Termin, sonst der letzte. */
@Composable
fun SearchScreen(model: CalendarModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (model.query.isEmpty()) focus.requestFocus() }
    val words = model.query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val all = model.store.everything
    val cals = model.store.calendars
    val (coming, past) = remember(all, words, cals, model.today) {
        if (words.isEmpty()) emptyList<Entry>() to emptyList() else all.asSequence().filter { it.trashed == null && !it.locked }.filter { i ->
            val text = "${i.title} ${i.place} ${i.notes}".lowercase()
            words.all { it in text }
        }.mapNotNull { i ->
            val open = if (i.kind == Kind.TASK) i.days(model.today).filter { it !in i.done }.firstOrNull() else i.days(model.today).firstOrNull()
            val day = open ?: i.lastBefore(model.today) ?: i.day
            occurrence(i, day, cals.firstOrNull { it.id == i.calendar }?.color.orEmpty())
        }.toList().partition { it.lastDay >= model.today }.let { (a, b) -> a.sortedBy { it.start } to b.sortedByDescending { it.start } }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.statusBarsPadding().padding(4.dp, 8.dp, 12.dp, 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton({ model.query = ""; model.back() }) { Icon(painterResource(R.drawable.back), "Back") }
            TextField(
                model.query, { model.query = it }, Modifier.weight(1f).focusRequester(focus), placeholder = { Text("Search") }, singleLine = true, shape = RoundedCornerShape(18.dp),
                trailingIcon = { if (model.query.isNotEmpty()) IconButton({ model.query = ""; focus.requestFocus() }) { Icon(painterResource(R.drawable.close), "Clear") } },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp)) {
            fun part(name: String, list: List<Entry>) {
                if (list.isEmpty()) return
                item(name) { SectionTitle(name) }
                items(list, { it.key }) { e ->
                    Column(Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(18.dp))) { EntryRow(model, e, e.day) }
                    Text(dayText(e.day, model.today), Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                }
            }
            part("Upcoming", coming)
            part("Past", past)
            if (words.isNotEmpty() && coming.isEmpty() && past.isEmpty()) item { Text("Nothing found", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun SectionTitle(text: String) = Text(text, Modifier.padding(8.dp, 14.dp, 8.dp, 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)

@Composable
fun TrashScreen(model: CalendarModel) {
    val list = model.store.all.orEmpty().filter { it.trashed != null }.sortedByDescending { it.trashed }
    var picked by remember { mutableStateOf<Item?>(null) }
    var empty by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf<Item?>(null) }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Trash", if (model.store.trashDays > 0) "Emptied after ${model.store.trashDays} days" else null, model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.isEmpty()) item { Text("The trash is empty", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(list, { it.id }) { i ->
                val days = ((System.currentTimeMillis() - (i.trashed ?: 0)) / DAY_MS).toInt()
                Card { Line(when (i.kind) { Kind.TASK -> R.drawable.check; Kind.BIRTHDAY -> R.drawable.cake; else -> R.drawable.day }, i.open, listOf(dayText(i.day), if (days == 0) "deleted today" else "deleted ${plural(days, "day")} ago").joinToString(", "), onClick = { picked = i }) }
            }
        }
        if (list.isNotEmpty()) Actions {
            Action(R.drawable.restore, "Restore all") { model.store.restore(list.map { it.id }) }
            Action(R.drawable.trash, "Empty trash", MaterialTheme.colorScheme.error) { empty = true }
        }
    }
    picked?.let { i -> Choice(i.open, listOf(true to "Restore", false to "Delete forever"), null, { picked = null }) { if (it) model.store.restore(listOf(i.id)) else gone = i } }
    gone?.let { i -> ConfirmDialog("Delete forever?", "\"${i.open}\" can't be restored.", "Delete", true, { gone = null }) { model.store.deleteForever(listOf(i.id)) } }
    if (empty) ConfirmDialog("Empty trash?", "${plural(list.size, "entry", "entries")} can't be restored.", "Delete", true, { empty = false }) { model.store.deleteForever(list.map { it.id }) }
}
