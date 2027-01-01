package com.jhaiian.clint.browser

import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class DrawerSide(val openingSign: Int) { NONE(0), LEFT(1), RIGHT(-1) }
internal enum class DrawerPhase { IDLE, DRAGGING, SETTLING, OPEN }

internal data class DrawerSource(val tabId: String, val profileId: String, val privateTab: Boolean)

private const val CLOSE_ZONE_DP = 24f
private const val FLING_THRESHOLD_DP_PER_SECOND = 400f

internal class SideDrawerController {
    var side by mutableStateOf(DrawerSide.NONE)
        private set
    var phase by mutableStateOf(DrawerPhase.IDLE)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var source by mutableStateOf<DrawerSource?>(null)
        private set
    var hasOpened by mutableStateOf(false)
        private set
    var session by mutableLongStateOf(0L)
        private set
    val active get() = side != DrawerSide.NONE
    val interactive get() = phase == DrawerPhase.OPEN
    val ownedWindows = mutableSetOf<Any>()
    var onContentBack: (() -> Unit)? = null

    private var frameCallback: Choreographer.FrameCallback? = null
    private var settlingOpen = false
    private var onFirstOpen: (() -> Unit)? = null
    private var dragStartedOpen = false

    fun begin(side: DrawerSide, source: DrawerSource, closing: Boolean, onFirstOpen: () -> Unit) {
        if (!closing) {
            session++
            this.side = side
            this.source = source
            this.onFirstOpen = onFirstOpen
        }
        dragStartedOpen = closing
        phase = DrawerPhase.DRAGGING
    }

    fun drag(deltaX: Float, widthPx: Float) {
        if (phase != DrawerPhase.DRAGGING) return
        progress = (progress + side.openingSign * deltaX / widthPx).coerceIn(0f, 1f)
    }

    fun release(velocityX: Float, density: Float) {
        if (phase != DrawerPhase.DRAGGING) return
        val openingVelocity = side.openingSign * velocityX / density
        settle(when {
            openingVelocity >= FLING_THRESHOLD_DP_PER_SECOND -> true
            openingVelocity <= -FLING_THRESHOLD_DP_PER_SECOND -> false
            else -> progress >= 0.5f
        })
    }

    fun cancelDrag() {
        if (phase == DrawerPhase.DRAGGING) settle(dragStartedOpen)
    }

    fun close() {
        if (active && (phase != DrawerPhase.SETTLING || settlingOpen)) settle(false)
    }

    fun back(): Boolean {
        if (!active) return false
        val contentBack = onContentBack
        if (interactive && contentBack != null) contentBack() else close()
        return true
    }

    fun reset() {
        stopAnimation()
        onFirstOpen = null
        onContentBack = null
        ownedWindows.clear()
        progress = 0f
        hasOpened = false
        source = null
        side = DrawerSide.NONE
        phase = DrawerPhase.IDLE
    }

    private fun stopAnimation() {
        frameCallback?.let { Choreographer.getInstance().removeFrameCallback(it) }
        frameCallback = null
    }

    private fun settle(open: Boolean) {
        stopAnimation()
        val target = if (open) 1f else 0f
        val start = progress
        val durationNs = (256_000_000f * abs(target - start)).toLong().coerceAtLeast(1_000_000L)
        val startedAt = System.nanoTime()
        settlingOpen = open
        phase = DrawerPhase.SETTLING
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (frameCallback !== this) return
                val t = ((frameTimeNanos - startedAt).toFloat() / durationNs).coerceIn(0f, 1f)
                val remaining = 1f - t
                val eased = 1f - remaining * remaining * remaining * remaining * remaining
                progress = (start + (target - start) * eased).coerceIn(0f, 1f)
                if (t < 1f) {
                    Choreographer.getInstance().postFrameCallback(this)
                    return
                }
                frameCallback = null
                if (!open) {
                    reset()
                    return
                }
                progress = 1f
                phase = DrawerPhase.OPEN
                hasOpened = true
                val firstOpen = onFirstOpen
                onFirstOpen = null
                firstOpen?.invoke()
            }
        }
        frameCallback = callback
        Choreographer.getInstance().postFrameCallback(callback)
    }
}

internal fun drawerWidthPx(availablePx: Float, density: Float): Int =
    minOf(availablePx * 0.86f, 420f * density).roundToInt()

/** Activity owns the stream after sending CANCEL to the original window target. */
internal class SideDrawerTouch(private val motion: SideDrawerController) {
    private data class Candidate(
        val side: DrawerSide,
        val source: DrawerSource,
        val closing: Boolean,
        val bounds: Rect,
        val density: Float,
        val widthPx: Float,
        val x: Float,
        val y: Float
    )

    private var candidate: Candidate? = null
    private var tracker: VelocityTracker? = null
    var ownsStream = false
        private set
    private var lastX = 0f

    fun invalidate() {
        clearCandidate()
        motion.reset()
        // An already cancelled child must never receive the tail of this stream.
    }

    private fun clearCandidate() {
        candidate = null
        tracker?.recycle()
        tracker = null
    }

    fun dispatch(
        event: MotionEvent,
        slop: Int,
        density: Float,
        bounds: Rect,
        windowWidth: Float,
        openZoneDp: Int,
        source: DrawerSource?,
        canOpenAt: (Float, Float) -> Boolean,
        canCloseAt: (Float, Float) -> Boolean,
        cancelChild: () -> Unit,
        onFirstOpen: (DrawerSide, DrawerSource) -> Unit
    ): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            clearCandidate()
            if (ownsStream) motion.cancelDrag()
            ownsStream = false
            val x = event.x
            val y = event.y
            if (source == null || y < bounds.top || y >= bounds.bottom) return false
            val width = drawerWidthPx(bounds.width, density)
            if (width <= 0) return false
            val innerBandPx = CLOSE_ZONE_DP * density
            val closing = motion.interactive
            val side = when {
                closing && bounds.contains(Offset(x, y)) && canCloseAt(x, y) -> when (motion.side) {
                    DrawerSide.LEFT -> DrawerSide.LEFT.takeIf { x >= bounds.left + width - innerBandPx && x < bounds.left + width }
                    DrawerSide.RIGHT -> DrawerSide.RIGHT.takeIf { x >= bounds.right - width && x < bounds.right - width + innerBandPx }
                    DrawerSide.NONE -> null
                }
                motion.active || !canOpenAt(x, y) -> null
                else -> drawerOpeningSide(x, bounds.left, bounds.right, windowWidth, openZoneDp * density).takeIf { it != DrawerSide.NONE }
            } ?: return false
            candidate = Candidate(side, source, closing, bounds, density, width.toFloat(), x, y)
            tracker = VelocityTracker.obtain().also { it.addMovement(event) }
            return false
        }

        val start = candidate
        val action = event.actionMasked
        if (ownsStream) {
            if (start != null && motion.phase == DrawerPhase.DRAGGING) {
                if (action == MotionEvent.ACTION_CANCEL || event.pointerCount != 1) {
                    motion.cancelDrag()
                    clearCandidate()
                } else {
                    tracker?.addMovement(event)
                    if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                        for (index in 0 until event.historySize) {
                            val x = event.getHistoricalX(0, index)
                            motion.drag(x - lastX, start.widthPx)
                            lastX = x
                        }
                        motion.drag(event.x - lastX, start.widthPx)
                        lastX = event.x
                    }
                    if (action == MotionEvent.ACTION_UP) {
                        tracker?.computeCurrentVelocity(1000)
                        motion.release(tracker?.xVelocity ?: 0f, start.density)
                    }
                }
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                ownsStream = false
                clearCandidate()
            }
            return true
        }

        if (start == null) return false
        if (event.pointerCount != 1 || action != MotionEvent.ACTION_MOVE ||
            source != start.source || bounds != start.bounds || density != start.density ||
            event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout() ||
            (if (start.closing) !motion.interactive || !canCloseAt(start.x, start.y)
            else motion.active || !canOpenAt(start.x, start.y))
        ) {
            clearCandidate()
            return false
        }

        tracker?.addMovement(event)
        val dx = event.x - start.x
        val dy = event.y - start.y
        if (abs(dx) <= slop && abs(dy) <= slop) return false
        val towardTarget = start.side.openingSign * dx * (if (start.closing) -1 else 1)
        if (towardTarget <= slop || abs(dx) < 1.5f * abs(dy)) {
            clearCandidate()
            return false
        }

        ownsStream = true
        lastX = event.x
        motion.begin(start.side, start.source, start.closing) { onFirstOpen(start.side, start.source) }
        cancelChild()
        motion.drag(dx, start.widthPx)
        return true
    }
}
