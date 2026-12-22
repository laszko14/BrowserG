package com.jhaiian.clint.browser.video

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val DOUBLE_TAP_MS = 250L
private const val MORE_TAPS_MS = 650L

/** Co odtwarzacz robi z gestami. Każdy dotyk trafia tylko do jednej z grup: dotknięcie, przytrzymanie, przeciąganie. Drugi palec przerywa gest. */
internal interface VideoGestureActions {
    fun onTap()
    /** Zwraca true, gdy kolejne szybkie dotknięcia tej samej strony mają działać tak samo (przewijanie). */
    fun onDoubleTap(zone: VideoTapZone): Boolean
    /** Zwraca false, gdy przytrzymanie teraz nic nie robi; dotyk może wtedy zostać przeciąganiem. */
    fun onHoldStart(): Boolean
    fun onHoldMove(movedFraction: Float)
    fun onHoldEnd()
    fun onDragStart(start: Offset, moved: Offset, size: IntSize)
    fun onDrag(change: PointerInputChange, moved: Offset, size: IntSize)
    fun onDragEnd(cancelled: Boolean)
}

private enum class Mode { NONE, HOLD, DRAG, IGNORED }

/** Jeden wykrywacz dla wszystkich gestów, żeby przytrzymanie z przesunięciem nie uruchamiało też przewijania. */
internal suspend fun PointerInputScope.detectVideoGestures(
    doubleTap: Boolean,
    hold: Boolean,
    drag: Boolean,
    actions: VideoGestureActions
) = coroutineScope {
    var singleTap: Job? = null
    var lastZone: VideoTapZone? = null
    var lastTapAt = 0L
    var repeating = false

    fun tap(at: Offset, downAt: Long, upAt: Long) {
        if (!doubleTap) {
            actions.onTap()
            return
        }
        val zone = VideoGestureMath.tapZone(at.x, size.width)
        val again = zone == lastZone && downAt - lastTapAt < (if (repeating) MORE_TAPS_MS else DOUBLE_TAP_MS)
        lastTapAt = upAt
        if (again) {
            repeating = actions.onDoubleTap(zone)
            lastZone = if (repeating) zone else null
            return
        }
        repeating = false
        lastZone = zone
        singleTap = launch {
            delay(DOUBLE_TAP_MS)
            actions.onTap()
        }
    }

    awaitEachGesture {
        val down = awaitFirstDown()
        // Drugie dotknięcie może się skończyć już po czasie, w którym pierwsze zadziałałoby jako pojedyncze.
        singleTap?.cancel()
        val slop = viewConfiguration.touchSlop
        var mode = Mode.NONE
        var holdPending = hold
        var now = down.uptimeMillis
        var last = down.position
        var finished = false
        try {
            while (true) {
                val waitMs = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis - now
                val event = when {
                    mode != Mode.NONE || !holdPending -> awaitPointerEvent()
                    waitMs > 0 -> withTimeoutOrNull(waitMs) { awaitPointerEvent() }
                    else -> null
                }
                if (event == null) {
                    holdPending = false
                    if (actions.onHoldStart()) mode = Mode.HOLD
                    continue
                }
                now = event.changes.maxOf { it.uptimeMillis }
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    // Dotyk przerwany przez system przychodzi jako puszczenie, które ktoś już zużył.
                    finished = event.changes.none { it.isConsumed }
                    event.changes.forEach { it.consume() }
                    break
                }
                if (pressed.size > 1 && mode != Mode.IGNORED) {
                    if (mode == Mode.HOLD) actions.onHoldEnd()
                    if (mode == Mode.DRAG) actions.onDragEnd(cancelled = true)
                    mode = Mode.IGNORED
                }
                val change = pressed.first()
                last = change.position
                val moved = last - down.position
                if (mode == Mode.NONE && moved.getDistance() > slop) {
                    holdPending = false
                    if (drag) {
                        mode = Mode.DRAG
                        actions.onDragStart(down.position, moved, size)
                    }
                }
                when (mode) {
                    Mode.HOLD -> actions.onHoldMove(moved.x / size.width)
                    Mode.DRAG -> actions.onDrag(change, moved, size)
                    Mode.IGNORED, Mode.NONE -> Unit
                }
                event.changes.forEach { it.consume() }
            }
        } finally {
            // Także gdy w trakcie zniknie ekran: prędkość musi wrócić do poprzedniej.
            if (mode == Mode.HOLD) actions.onHoldEnd()
            if (mode == Mode.DRAG) actions.onDragEnd(cancelled = !finished)
        }
        if (finished && mode == Mode.NONE && (last - down.position).getDistance() <= slop) tap(down.position, down.uptimeMillis, now)
    }
}
