package com.jhaiian.clint.browser

import android.content.SharedPreferences
import android.content.res.Configuration

/** Margines przy bokach, z którego ruch wysuwa szuflady. W pionie stały, w poziomie do wyboru w ustawieniach. */
internal object DrawerEdge {
    private const val PREF_LANDSCAPE_ZONE = "drawer_edge_landscape_dp"
    private const val PORTRAIT_DP = 20
    const val MIN_DP = 20
    const val MAX_DP = 120
    const val STEP_DP = 5
    const val DEFAULT_DP = 40

    fun landscapeDp(prefs: SharedPreferences): Int = prefs.getInt(PREF_LANDSCAPE_ZONE, DEFAULT_DP).coerceIn(MIN_DP, MAX_DP)

    fun saveLandscapeDp(prefs: SharedPreferences, value: Int) =
        prefs.edit().putInt(PREF_LANDSCAPE_ZONE, value.coerceIn(MIN_DP, MAX_DP)).apply()

    fun zoneDp(prefs: SharedPreferences, configuration: Configuration): Int =
        if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) landscapeDp(prefs) else PORTRAIT_DP
}

/**
 * Którą szufladę może otworzyć ruch zaczęty w [x]. Strona zajmuje od [left] do [right], a okno od 0 do [windowWidth].
 * [zone] to szerokość marginesu na stronie (px). Gdy z boku jest pusty pas (aparat albo przyciski nawigacji), ruch można
 * zacząć także na nim. Dotknięć samych przycisków systemowych aplikacja nie dostaje.
 */
internal fun drawerOpeningSide(x: Float, left: Float, right: Float, windowWidth: Float, zone: Float): DrawerSide = when {
    x < 0f || x >= maxOf(windowWidth, right) -> DrawerSide.NONE
    x < left + zone -> DrawerSide.LEFT
    x >= right - zone -> DrawerSide.RIGHT
    else -> DrawerSide.NONE
}
