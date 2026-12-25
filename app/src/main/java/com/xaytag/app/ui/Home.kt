package com.xaytag.app.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xaytag.app.R
import com.xaytag.app.core.Item
import com.xaytag.app.core.Kind
import com.xaytag.app.core.Scope
import com.xaytag.app.core.WrongPassword
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.delay

@Composable
fun Root(model: CalendarModel) {
    val snack = remember { SnackbarHostState() }
    val owner = LocalLifecycleOwner.current
    // Hält "heute" und die Linie der Uhrzeit aktuell.
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                model.tick()
                delay(60_000 - System.currentTimeMillis() % 60_000)
            }
        }
    }
    val message = model.message
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        val result = snack.showSnackbar(message.text, message.action.takeIf { message.undo != null }, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) message.undo?.invoke()
        if (model.message === message) model.message = null
    }
    val activity = LocalContext.current as? Activity
    LaunchedEffect(model.asking) { if (model.asking != null) activity?.let(model::unlock) }
    // Gesperrtes erscheint nicht in der Übersicht der letzten Apps und lässt sich nicht abfotografieren.
    val locked = model.lockedItem
    DisposableEffect(locked != null) {
        if (locked != null) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    val closed = locked != null && !model.unlocked
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            if (closed) LockedScreen(model, locked!!) else when (val s = model.screen) {
                null -> Home(model)
                is Screen.Detail -> DetailScreen(model, s)
                is Screen.Free -> HolidayScreen(model, s)
                is Screen.Edit -> EditScreen(model, s)
                Screen.Search -> SearchScreen(model)
                Screen.Trash -> TrashScreen(model)
                Screen.Settings -> SettingsScreen(model)
                Screen.Calendars -> CalendarsScreen(model)
                Screen.Timetable -> TimetableScreen(model)
                is Screen.Lesson -> LessonScreen(model, s)
                is Screen.Break -> BreakScreen(model, s)
            }
        }
        BackHandler(model.screen != null && (closed || model.screen !is Screen.Edit && model.screen !is Screen.Lesson && model.screen !is Screen.Break)) { if (closed) model.leaveLocked() else model.back() }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 76.dp))
    }
    model.waiting?.let { data ->
        PasswordDialog("Locked events", "This file is encrypted. Enter the password you set for locked events.", "Restore", false, { model.waiting = null }) { p ->
            try { model.message = Message(model.store.import(data, p)); null } catch (_: WrongPassword) { "Wrong password" } catch (e: Exception) { e.message ?: "This file can't be read" }
        }
    }
}

@Composable
private fun Home(model: CalendarModel) {
    val months = remember { Hits<YearMonth>() }
    val start = remember { View.entries.firstOrNull { it.id == model.store.startView } ?: View.MONTH }
    BackHandler(model.selected.isNotEmpty() || model.view != start) { if (model.selected.isNotEmpty()) model.clear() else model.show(start) }
    if (model.store.all == null) return
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).hitRoot(months).pinch(
                { at ->
                    if (model.view == View.YEAR) model.zoom(View.MONTH, months.find(at)?.let { inMonth(model, it) } ?: model.day)
                    else if (model.view == View.MONTH) model.zoom(View.DAY)
                },
                { if (model.view == View.DAY) model.zoom(View.MONTH) else if (model.view == View.MONTH) model.zoom(View.YEAR) },
            ),
        ) {
            AnimatedContent(
                model.view,
                transitionSpec = {
                    // Tiefer hinein wird größer, heraus wird kleiner. Die Liste gehört nicht zu den Zoomstufen.
                    val plain = targetState == View.LIST || initialState == View.LIST
                    val deeper = targetState.ordinal > initialState.ordinal
                    val from = if (plain) 1f else if (deeper) 0.86f else 1.12f
                    val to = if (plain) 1f else if (deeper) 1.12f else 0.86f
                    (fadeIn(tween(170, 40)) + scaleIn(tween(210), from)) togetherWith (fadeOut(tween(110)) + scaleOut(tween(210), to))
                }, label = "view",
            ) { view ->
                when (view) {
                    View.YEAR -> YearView(model, months)
                    View.MONTH -> MonthView(model)
                    View.DAY -> DayView(model)
                    View.LIST -> ListView(model)
                }
            }
            if (model.view != View.YEAR && model.selected.isEmpty()) FloatingActionButton(
                { model.new() }, Modifier.align(Alignment.BottomEnd).padding(16.dp).size(60.dp), RoundedCornerShape(21.dp), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) { Icon(painterResource(R.drawable.plus), "New", Modifier.size(28.dp)) }
        }
        if (model.selected.isNotEmpty()) SelectionBar(model) else Actions {
            val colors = MaterialTheme.colorScheme
            for ((v, icon) in listOf(View.YEAR to R.drawable.year, View.MONTH to R.drawable.month, View.DAY to R.drawable.day, View.LIST to R.drawable.agenda))
                Action(icon, v.label, if (v == model.view) colors.primary else colors.onSurfaceVariant, v == model.view) { model.show(v) }
        }
    }
}

/** Der gewählte Tag in einem anderen Monat: heute, wenn er darin liegt, sonst der Erste. */
fun inMonth(model: CalendarModel, m: YearMonth): LocalDate = when (m) {
    YearMonth.from(model.day) -> model.day
    YearMonth.from(model.today) -> model.today
    else -> m.atDay(1)
}

/** Suche und Menü, dazu "Today", sobald etwas anderes zu sehen ist. */
@Composable
fun RowScope.HeaderButtons(model: CalendarModel, away: Boolean) {
    var menu by remember { mutableStateOf(false) }
    if (away) TextButton({ model.day = model.today }) { Text("Today") }
    IconButton({ model.open(Screen.Search) }) { Icon(painterResource(R.drawable.search), "Search") }
    Box {
        IconButton({ menu = true }) { Icon(painterResource(R.drawable.menu), "Menu") }
        DropdownMenu(menu, { menu = false }) {
            listOfNotNull(("Weekly hours" to Screen.Timetable).takeIf { model.store.free.timetable }, "Calendars" to Screen.Calendars, "Trash" to Screen.Trash, "Settings" to Screen.Settings).forEach { (name, s) -> DropdownMenuItem({ Text(name) }, { menu = false; model.open(s) }) }
        }
    }
}

private enum class Ask { DELETE, MOVE, COPY }

/** Bearbeiten, Verschieben, Kopieren und Löschen für einen oder mehrere Termine, mit allen Rückfragen. */
class ItemActions(val edit: (() -> Unit)?, val move: () -> Unit, val copy: () -> Unit, val delete: () -> Unit)

@Composable
fun itemActions(model: CalendarModel, list: List<Pair<Item, LocalDate>>): ItemActions {
    var ask by remember { mutableStateOf<Ask?>(null) }
    var scope by remember { mutableStateOf<Scope?>(null) }
    var kept by remember { mutableStateOf(list) }
    if (ask == null && list.isNotEmpty()) kept = list
    val series = kept.any { it.first.repeats && it.first.kind != Kind.BIRTHDAY }
    fun end() { ask = null; scope = null }
    val now = ask
    if (now != null && kept.isNotEmpty()) {
        if (now != Ask.COPY && series && scope == null) ScopeDialog(if (now == Ask.DELETE) "Delete" else "Move", kept.size, ::end) { s ->
            if (now == Ask.DELETE) { val l = kept; end(); model.delete(l, s) } else scope = s
        } else if (now == Ask.DELETE) { val l = kept; SideEffect { end(); model.delete(l, Scope.ALL) } }
        else PickDate(kept.minOf { it.second }, if (now == Ask.MOVE) "Move" else "Copy", ::end) { d -> val l = kept; if (now == Ask.MOVE) model.move(l, d, scope ?: Scope.ONE) else model.copy(l, d) }
    }
    val one = list.singleOrNull()
    val items = list.map { it.first }
    return ItemActions(one?.let { { model.edit(it.first.id, it.second) } }, { model.guarded(items) { ask = Ask.MOVE } }, { model.guarded(items) { ask = Ask.COPY } }, { model.guarded(items) { ask = Ask.DELETE } })
}

@Composable
fun ScopeDialog(action: String, count: Int, onDismiss: () -> Unit, onPick: (Scope) -> Unit) = Choice(
    "$action repeated entries", listOf(Scope.ONE to if (count == 1) "Only this one" else "Only the selected days", Scope.FOLLOWING to "This and all following", Scope.ALL to "The whole series"), null, onDismiss, onPick,
)

@Composable
private fun SelectionBar(model: CalendarModel) {
    val list = model.picked()
    val act = itemActions(model, list)
    val colors = MaterialTheme.colorScheme
    // Genau so hoch wie die normale Leiste, sonst rutscht beim Auswählen der Inhalt weg.
    Actions {
        Action(R.drawable.close, "${list.size} selected", colors.primary, onClick = model::clear)
        if (list.isNotEmpty() && list.all { it.first.kind == Kind.TASK }) Action(R.drawable.check, "Done") { model.check(list.map { it.first.id to it.second }) }
        act.edit?.takeIf { list.none { it.first.kind == Kind.TASK } }?.let { Action(R.drawable.edit, "Edit", onClick = it) }
        if (list.none { it.first.kind == Kind.BIRTHDAY || it.first.kind == Kind.BREAK }) {
            Action(R.drawable.move, "Move", onClick = act.move)
            if (list.none { it.first.kind == Kind.TASK }) Action(R.drawable.copy, "Copy", onClick = act.copy)
        }
        if (list.none { it.first.kind == Kind.LESSON || it.first.kind == Kind.BREAK }) Action(R.drawable.lock, if (list.isNotEmpty() && list.all { it.first.locked }) "Unlock" else "Lock") { model.lock(list.map { it.first }) }
        Action(R.drawable.trash, "Delete", colors.error, onClick = act.delete)
    }
}
