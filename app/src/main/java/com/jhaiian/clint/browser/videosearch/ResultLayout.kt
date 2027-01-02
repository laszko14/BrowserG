package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import com.jhaiian.clint.R

/** Układ wyników: siatka z tytułem pod miniaturą albo lista z miniaturą obok tytułu. */
internal enum class ResultLayout(val label: Int) {
    GRID(R.string.video_search_layout_grid),
    LIST(R.string.video_search_layout_list);

    /** Liczba filmów obok siebie; w siatce dwa na telefonie w pionie, więcej na szerszym ekranie. */
    fun columns(screenWidthDp: Int): Int = if (this == LIST) 1 else (minOf(screenWidthDp, MAX_CONTENT_DP) / TILE_DP).coerceIn(2, 4)

    companion object {
        private const val PREF = "video_search_layout"
        private const val MAX_CONTENT_DP = 960
        private const val TILE_DP = 220

        fun parse(name: String?): ResultLayout = entries.firstOrNull { it.name == name } ?: GRID
        fun load(prefs: SharedPreferences): ResultLayout = parse(prefs.getString(PREF, null))
        fun save(prefs: SharedPreferences, layout: ResultLayout) = prefs.edit().putString(PREF, layout.name).apply()
    }
}
