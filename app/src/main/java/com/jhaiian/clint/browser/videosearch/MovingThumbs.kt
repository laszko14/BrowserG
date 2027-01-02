package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Która miniatura się rusza: najwyżej jedna, wybrana przeciągnięciem palca w bok ([swipeToMove]); gra dalej po puszczeniu. */
internal class MovingThumbs(private val scope: CoroutineScope) {
    /** Film widoczny na ekranie i jego miejsce. */
    class Spot(val key: String) { var at: LayoutCoordinates? = null }

    /** Klucz wiersza ([ResultRow.key]), którego miniatura się rusza. */
    var key by mutableStateOf<String?>(null)
        private set
    val spots = ArrayList<Spot>()
    var list: LayoutCoordinates? = null
    private var limit: Job? = null
    private var change: Job? = null
    private var next: String? = null

    fun at(finger: Offset): String? {
        val box = list?.takeIf { it.isAttached } ?: return null
        return spots.firstOrNull { s -> s.at?.takeIf { it.isAttached }?.let { finger in box.localBoundingBoxOf(it) } == true }?.key
    }

    fun start(film: String) {
        key = film
        limit?.cancel()
        limit = scope.launch { delay(LIMIT_MS); key = null }
    }

    /** Palec przesunął się nad [film]; przełącza dopiero po chwili, żeby rozmach nie uruchamiał sąsiada. */
    fun over(film: String?) {
        if (film == next) return
        next = film
        change?.cancel()
        if (film != null && film != key) change = scope.launch { delay(CHANGE_MS); start(film) }
    }

    fun lifted() {
        change?.cancel()
        next = null
    }

    /** Zatrzymuje podgląd; z [film] tylko wtedy, gdy nadal gra właśnie ten. */
    fun stop(film: String? = key) {
        if (film != key) return
        lifted()
        limit?.cancel()
        key = null
    }

    private companion object {
        const val LIMIT_MS = 30_000L
        const val CHANGE_MS = 250L
    }
}

/** [stop]: nad listą jest okno, więc podgląd się kończy. Kończy go też wyjście z ekranu. */
@Composable
internal fun rememberMovingThumbs(stop: Boolean): MovingThumbs {
    val scope = rememberCoroutineScope()
    val motion = remember { MovingThumbs(scope) }
    LaunchedEffect(stop) { if (stop) motion.stop() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { motion.stop() }
    return motion
}

/**
 * Przeciągnięcie w bok po filmie rusza jego miniaturę. Taki ruch jest zabierany liście, więc nie otwiera menu ani nie
 * zaznacza filmu; przewijanie w pionie, dotknięcie i przytrzymanie działają jak dotąd.
 */
internal fun Modifier.swipeToMove(motion: MovingThumbs): Modifier = onPlaced { motion.list = it }.pointerInput(motion) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val first = motion.at(down.position) ?: return@awaitEachGesture
        var mine = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!mine) {
                    if (!finger.pressed || event.changes.size > 1) break
                    val moved = finger.position - down.position
                    if (abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) >= abs(moved.x)) break
                    if (abs(moved.x) <= viewConfiguration.touchSlop || abs(moved.x) <= abs(moved.y)) continue
                    mine = true
                    motion.start(first)
                }
                event.changes.forEach { it.consume() }
                if (!finger.pressed) break
                motion.over(motion.at(finger.position))
            }
        } finally {
            motion.lifted()
        }
    }
}

/** Zgłasza miejsce filmu [key] na ekranie. */
@Composable
internal fun Modifier.movable(motion: MovingThumbs, key: String): Modifier {
    val spot = remember(motion, key) { MovingThumbs.Spot(key) }
    DisposableEffect(spot) {
        motion.spots += spot
        onDispose { motion.spots -= spot }
    }
    return onPlaced { spot.at = it }
}
