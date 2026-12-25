package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import com.jhaiian.clint.R

/** Wielkość miniatur na liście wyników, w dp. */
internal enum class ThumbSize(val width: Int, val height: Int, val label: Int) {
    SMALL(96, 54, R.string.video_search_thumbs_small),
    MEDIUM(120, 68, R.string.video_search_thumbs_medium),
    LARGE(136, 77, R.string.video_search_thumbs_large);

    companion object {
        private const val PREF = "video_search_thumb_size"

        fun parse(name: String?): ThumbSize = entries.firstOrNull { it.name == name } ?: LARGE
        fun load(prefs: SharedPreferences): ThumbSize = parse(prefs.getString(PREF, null))
        fun save(prefs: SharedPreferences, size: ThumbSize) = prefs.edit().putString(PREF, size.name).apply()
    }
}
