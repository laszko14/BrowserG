package com.jhaiian.clint.browser.video

import android.content.Context
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import kotlin.math.abs

internal enum class HudCorner(val key: String, val label: Int, val top: Boolean, val left: Boolean) {
    TOP_LEFT("top_left", R.string.video_hud_top_left, true, true),
    TOP_RIGHT("top_right", R.string.video_hud_top_right, true, false),
    BOTTOM_LEFT("bottom_left", R.string.video_hud_bottom_left, false, true),
    BOTTOM_RIGHT("bottom_right", R.string.video_hud_bottom_right, false, false)
}

/** Pozycje HUD z MpvG, z tymi samymi kolorami i rogami. [defaultCorner] = null: domyślnie ukryta. */
internal enum class HudItem(val key: String, val label: Int, val defaultCorner: HudCorner?, val color: Long) {
    CLOCK("clock", R.string.video_hud_clock, HudCorner.TOP_LEFT, 0xFFFFFFFF),
    BATTERY("battery", R.string.video_hud_battery, HudCorner.TOP_LEFT, 0xFF4ADE80),
    SPEED("speed", R.string.video_hud_speed, HudCorner.TOP_RIGHT, 0xFF5CE1E6),
    DOWNLOAD("download", R.string.video_hud_download, HudCorner.BOTTOM_LEFT, 0xFFFFA94D),
    REMAINING("remaining", R.string.video_hud_remaining, HudCorner.BOTTOM_RIGHT, 0xFF6EE7B7),
    ELAPSED("elapsed", R.string.video_hud_elapsed, null, 0xFFC4B5FD)
}

/** [corner] = null: pozycja ukryta. */
internal data class HudPlacement(val corner: HudCorner?, val scalePercent: Int)

internal object VideoHudSettings {
    const val PREF_ENABLED = "video_hud_enabled"
    const val PREF_MINI_BAR = "video_mini_bar"
    const val PREF_MINI_BAR_THICKNESS = "video_mini_bar_thickness"
    const val PREF_MINI_BAR_COLOR = "video_mini_bar_color"
    const val DEFAULT_SCALE = 100
    const val DEFAULT_THICKNESS = 3
    const val DEFAULT_COLOR = 0xFFFF5252.toInt()
    val SCALE_RANGE = 50..250
    val THICKNESS_RANGE = 1..8
    val COLORS = listOf(0xFFFFFFFF, 0xFFFF5252, 0xFFFF9800, 0xFFFFEB3B, 0xFF4CAF50, 0xFF00BCD4, 0xFF448AFF, 0xFFE040FB).map { it.toInt() }
    private const val HIDDEN = "hidden"

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(PREF_ENABLED, true)

    fun isMiniBar(context: Context): Boolean = prefs(context).getBoolean(PREF_MINI_BAR, true)

    fun miniBarThickness(context: Context): Int = prefs(context).getInt(PREF_MINI_BAR_THICKNESS, DEFAULT_THICKNESS).coerceIn(THICKNESS_RANGE)

    fun miniBarColor(context: Context): Int = prefs(context).getInt(PREF_MINI_BAR_COLOR, DEFAULT_COLOR)

    fun saveMiniBar(context: Context, thickness: Int, color: Int) {
        prefs(context).edit().putInt(PREF_MINI_BAR_THICKNESS, thickness).putInt(PREF_MINI_BAR_COLOR, color).apply()
    }

    fun placements(context: Context): Map<HudItem, HudPlacement> = HudItem.entries.associateWith { item ->
        HudPlacement(
            cornerOf(prefs(context).getString("video_hud_${item.key}_corner", null), item.defaultCorner),
            prefs(context).getInt("video_hud_${item.key}_scale", DEFAULT_SCALE).coerceIn(SCALE_RANGE)
        )
    }

    fun savePlacement(context: Context, item: HudItem, placement: HudPlacement) {
        prefs(context).edit()
            .putString("video_hud_${item.key}_corner", placement.corner?.key ?: HIDDEN)
            .putInt("video_hud_${item.key}_scale", placement.scalePercent)
            .apply()
    }

    fun cornerOf(saved: String?, default: HudCorner?): HudCorner? =
        if (saved == HIDDEN) null else HudCorner.entries.firstOrNull { it.key == saved } ?: default
}

/** Położenie otworu aparatu w pikselach okna. */
internal data class CameraHole(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * O ile odsunąć róg HUD w głąb ekranu, żeby nie wszedł pod otwór aparatu przy lewym lub prawym brzegu.
 * [from] i [to] to odległość napisów od górnej (dla dolnych rogów: od dolnej) krawędzi.
 */
internal fun cameraShift(holes: List<CameraHole>, corner: HudCorner, width: Int, height: Int, from: Int, to: Int): Int =
    holes.filter { hole ->
        val near = if (corner.top) hole.top else height - hole.bottom
        val far = if (corner.top) hole.bottom else height - hole.top
        near < to && far > from
    }.maxOfOrNull { hole ->
        when {
            corner.left && hole.right < width / 2 -> hole.right
            !corner.left && hole.left > width / 2 -> width - hole.left
            else -> 0
        }
    } ?: 0

/** Czas do końca przy obecnej prędkości; null, gdy film idzie zwykłym tempem. */
internal fun remainingAtRate(remainingMs: Long, rate: Float): Long? =
    if (rate > 0f && abs(rate - 1f) > 0.01f) (remainingMs / rate).toLong() else null

/** Prędkość w Mb/s z dwóch odczytów licznika bajtów; null, gdy licznik nie działa. */
internal fun megabitsPerSecond(previousBytes: Long, bytes: Long, elapsedMs: Long): Double? =
    if (previousBytes < 0 || bytes < previousBytes || elapsedMs <= 0) null else (bytes - previousBytes) * 8.0 / 1000.0 / elapsedMs

/** Koniec odcinka paska „już wczytane” jako część filmu, nigdy przed bieżącą pozycją. */
internal fun bufferedFraction(positionMs: Long, bufferedMs: Long, durationMs: Long): Float {
    if (durationMs <= 0) return 0f
    val position = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    return (bufferedMs.toFloat() / durationMs).coerceIn(position, 1f)
}
