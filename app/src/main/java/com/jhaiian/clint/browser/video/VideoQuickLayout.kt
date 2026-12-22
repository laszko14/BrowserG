package com.jhaiian.clint.browser.video

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.preference.PreferenceManager
import kotlin.math.abs

private const val SIDE_MARGIN_DP = 16f
private const val GAP_DP = 10f

/**
 * Wygląd i miejsce guzików z lewej. Miejsca to środki guzików jako część szerokości i wysokości ekranu,
 * osobno dla ekranu poziomego i pionowego. Guzik bez zapisanego miejsca stoi w kolumnie przy lewej krawędzi.
 */
internal data class QuickLook(
    val sizeDp: Int = DEFAULT_SIZE,
    val opacityPercent: Int = DEFAULT_OPACITY,
    val landscape: Map<QuickButton, Offset> = emptyMap(),
    val portrait: Map<QuickButton, Offset> = emptyMap()
) {
    fun places(isLandscape: Boolean): Map<QuickButton, Offset> = if (isLandscape) landscape else portrait

    fun withPlaces(isLandscape: Boolean, places: Map<QuickButton, Offset>): QuickLook =
        if (isLandscape) copy(landscape = places) else copy(portrait = places)

    /** Środki [buttons] w pikselach, zawsze całe na ekranie. */
    fun centers(buttons: List<QuickButton>, width: Float, height: Float, insetLeft: Float, density: Float): List<Offset> {
        val size = sizeDp * density
        val saved = places(width > height)
        return buttons.mapIndexed { index, button ->
            val center = saved[button]?.let { Offset(it.x * width, it.y * height) } ?: Offset(
                insetLeft + SIDE_MARGIN_DP * density + size / 2f,
                height / 2f + (index - (buttons.size - 1) / 2f) * (size + GAP_DP * density)
            )
            keepOnScreen(center, size, width, height)
        }
    }

    companion object {
        const val DEFAULT_SIZE = 44
        const val DEFAULT_OPACITY = 100
        val SIZE_RANGE = 32..80
        val OPACITY_RANGE = 20..100
        private const val PREF_SIZE = "video_quick_size"
        private const val PREF_OPACITY = "video_quick_opacity"

        private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

        private fun placeKey(isLandscape: Boolean, button: QuickButton) =
            "video_quick_place_${if (isLandscape) "landscape" else "portrait"}_${button.setting.key}"

        fun load(context: Context): QuickLook {
            val prefs = prefs(context)
            fun places(isLandscape: Boolean) = QuickButton.entries.mapNotNull { button ->
                parsePlace(prefs.getString(placeKey(isLandscape, button), null))?.let { button to it }
            }.toMap()
            return QuickLook(
                prefs.getInt(PREF_SIZE, DEFAULT_SIZE).coerceIn(SIZE_RANGE),
                prefs.getInt(PREF_OPACITY, DEFAULT_OPACITY).coerceIn(OPACITY_RANGE),
                places(true),
                places(false)
            )
        }

        fun save(context: Context, look: QuickLook) {
            val edit = prefs(context).edit().putInt(PREF_SIZE, look.sizeDp).putInt(PREF_OPACITY, look.opacityPercent)
            listOf(true, false).forEach { isLandscape ->
                QuickButton.entries.forEach { button ->
                    val place = look.places(isLandscape)[button]
                    if (place == null) edit.remove(placeKey(isLandscape, button)) else edit.putString(placeKey(isLandscape, button), "${place.x};${place.y}")
                }
            }
            edit.apply()
        }
    }
}

internal fun parsePlace(saved: String?): Offset? {
    val parts = saved?.split(';')?.mapNotNull { it.toFloatOrNull() } ?: return null
    return if (parts.size == 2 && parts.all { it in 0f..1f }) Offset(parts[0], parts[1]) else null
}

internal fun keepOnScreen(center: Offset, size: Float, width: Float, height: Float): Offset {
    val half = size / 2f
    return Offset(
        center.x.coerceAtMost(width - half).coerceAtLeast(half),
        center.y.coerceAtMost(height - half).coerceAtLeast(half)
    )
}

/** Wyrównuje przeciągany guzik do najbliższego sąsiada w pionie i w poziomie, gdy brakuje do niego najwyżej [reach]. */
internal fun alignToOthers(center: Offset, others: List<Offset>, reach: Float): Offset {
    fun near(value: Float, targets: List<Float>) = targets.minByOrNull { abs(it - value) }?.takeIf { abs(it - value) <= reach } ?: value
    return Offset(near(center.x, others.map { it.x }), near(center.y, others.map { it.y }))
}
