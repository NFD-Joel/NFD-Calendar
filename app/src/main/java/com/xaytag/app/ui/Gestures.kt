package com.xaytag.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Mit zwei Fingern hinein oder heraus. Kommt vor allem anderen dran, sonst blättert dabei der Pager. */
@Composable
fun Modifier.pinch(onIn: (Offset) -> Unit, onOut: () -> Unit): Modifier {
    val zoomIn by rememberUpdatedState(onIn)
    val zoomOut by rememberUpdatedState(onOut)
    return pointerInput(Unit) {
        awaitEachGesture {
            val start = awaitFirstDown(false, PointerEventPass.Initial).position
            var last = start
            var zoom = 1f
            var two = false
            var fired = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val down = event.changes.count { it.pressed }
                if (down >= 2) {
                    two = true
                    zoom *= event.calculateZoom()
                    val at = event.calculateCentroid()
                    if (!fired && zoom > 1.22f) { fired = true; zoomIn(at) } else if (!fired && zoom < 0.82f) { fired = true; zoomOut() }
                }
                if (two) event.changes.forEach { it.consume() }
                // War das Handy kurz beschäftigt, kommt nach dem Aufsetzen gleich das Loslassen weit weg. Das ist kein Antippen.
                event.changes.singleOrNull()?.let { c ->
                    val slop = viewConfiguration.touchSlop
                    if (!c.pressed && (last - start).getDistance() < slop && (c.position - start).getDistance() > slop) c.consume()
                    last = c.position
                }
                if (down == 0) break
            }
        }
    }
}

/** Wischen nach oben oder unten, einmal je Bewegung. Seitliches gehört dem Pager, außer [onSide] ist gesetzt. */
@Composable
fun Modifier.swipes(onUp: () -> Unit = {}, onDown: () -> Unit = {}, onSide: ((Int) -> Unit)? = null): Modifier {
    val up by rememberUpdatedState(onUp)
    val down by rememberUpdatedState(onDown)
    val side by rememberUpdatedState(onSide)
    return pointerInput(Unit) {
        val far = 52.dp.toPx()
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var sum = Offset.Zero
            var mine = 0
            while (true) {
                val event = awaitPointerEvent()
                val c = event.changes.singleOrNull() ?: break
                // Jemand anders ist schon dabei, zum Beispiel das Auswählen durch Ziehen.
                if (!c.pressed || c.isConsumed) break
                sum += c.positionChange()
                if (mine == 0 && sum.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(sum.y) > abs(sum.x)) mine = 1 else if (side != null) mine = 2 else break
                }
                if (mine != 0) c.consume()
                if (mine == 1 && abs(sum.y) > far) { if (sum.y < 0) up() else down(); break }
                if (mine == 2 && abs(sum.x) > far) { side?.invoke(if (sum.x < 0) 1 else -1); break }
            }
        }
    }
}
