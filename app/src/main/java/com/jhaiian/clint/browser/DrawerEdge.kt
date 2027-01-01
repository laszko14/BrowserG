package com.jhaiian.clint.browser

private const val OPEN_ZONE_DP = 20f

/** Szerszy pas przy krawędzi z odstępem na aparat lub przyciski systemowe: palec nie trafia tam w samą krawędź strony. */
private const val OPEN_ZONE_BESIDE_STRIP_DP = 40f

/**
 * Którą szufladę może otworzyć ruch zaczęty w [x]. Strona zajmuje od [left] do [right], a okno od 0 do [windowWidth].
 * Gdy z boku jest pusty pas (w poziomie: aparat albo przyciski nawigacji), ruch można zacząć na całym pasie oraz
 * w szerszym kawałku strony obok. Dotknięć samych przycisków systemowych aplikacja nie dostaje.
 */
internal fun drawerOpeningSide(x: Float, left: Float, right: Float, windowWidth: Float, density: Float): DrawerSide {
    fun zone(strip: Float) = (if (strip >= 1f) OPEN_ZONE_BESIDE_STRIP_DP else OPEN_ZONE_DP) * density
    return when {
        x < 0f || x >= maxOf(windowWidth, right) -> DrawerSide.NONE
        x < left + zone(left) -> DrawerSide.LEFT
        x >= right - zone(windowWidth - right) -> DrawerSide.RIGHT
        else -> DrawerSide.NONE
    }
}
