package com.jhaiian.clint.browser.video

import kotlin.math.abs
import kotlin.math.pow

internal enum class VideoTapZone { LEFT, CENTER, RIGHT }

/** Liczby gestów odtwarzacza, bez Androida. Progi i wzory takie jak w MpvG. */
internal object VideoGestureMath {
    private const val SIDE_ZONE = 0.35f
    private const val SLOW_SECONDS_PER_CM = 1f
    private const val FAST_SECONDS_PER_SCREEN = 300f
    private const val FAST_FROM_CM_PER_SECOND = 3f
    private val RATES = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f)

    fun tapZone(x: Float, width: Int): VideoTapZone = when {
        x < width * SIDE_ZONE -> VideoTapZone.LEFT
        x > width * (1f - SIDE_ZONE) -> VideoTapZone.RIGHT
        else -> VideoTapZone.CENTER
    }

    /** Wygładzone tempo palca w cm/s. */
    fun fingerSpeed(previous: Float, movedCm: Float, elapsedMs: Long): Float =
        0.6f * previous + 0.4f * (abs(movedCm) * 1000f / elapsedMs.coerceAtLeast(1L))

    /** O ile sekund przewinąć po ruchu o [movedCm]: wolny palec dokładnie, szybki do 5 minut na szerokość ekranu. */
    fun seekSeconds(movedCm: Float, speed: Float, widthCm: Float): Float {
        val fast = maxOf(SLOW_SECONDS_PER_CM, FAST_SECONDS_PER_SCREEN / widthCm.coerceAtLeast(1f))
        val t = ((speed - FAST_FROM_CM_PER_SECOND) / (2f * FAST_FROM_CM_PER_SECOND)).coerceIn(0f, 1f)
        return movedCm * (SLOW_SECONDS_PER_CM + (fast - SLOW_SECONDS_PER_CM) * t.pow(2))
    }

    /** Prędkość przy przytrzymaniu: od [start], a przesunięcie w bok przeskakuje po stopniach. */
    fun holdRate(start: Float, movedFraction: Float): Float {
        val steps = (movedFraction * (RATES.size - 1) * 3.5f).toInt()
        if (steps == 0) return start
        val from = RATES.indices.minBy { abs(RATES[it] - start) }
        return RATES[(from + steps).coerceIn(RATES.indices)]
    }
}
