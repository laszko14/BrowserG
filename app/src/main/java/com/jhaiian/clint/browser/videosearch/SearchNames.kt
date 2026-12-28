package com.jhaiian.clint.browser.videosearch

import android.content.Context
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zapis [KnownNames] w osobnym pliku ustawień: nazwiska, tagi, wytwórnie i kategorie z historii, opisów filmów i spisów stron.
 * Zostaje w telefonie i znika razem z historią wyszukiwania.
 */
internal object SearchNames {
    private const val FILE = "video_search_names"
    private const val KEY = "names"

    @Volatile private var cached: KnownNames? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Nazwy znane na starcie: pierwszy raz także z dotychczasowej historii. */
    @Synchronized
    fun load(context: Context): KnownNames = cached ?: run {
        val saved = prefs(context)
        val names = runCatching {
            val o = JSONObject(saved.getString(KEY, null) ?: "{}")
            fun map(key: String) = VideoSearchPrefs.strings(o.optJSONArray(key)).associateBy { VideoSearchMatcher.normalize(it) }
            KnownNames(map("p"), map("t"), map("s"), map("g"))
        }.getOrDefault(KnownNames())
        (if (!saved.contains(KEY)) VideoSearchPrefs.history(PreferenceManager.getDefaultSharedPreferences(context)).asReversed().map { SearchForm.parse(it.query) }.fold(names) { all, form -> all.plus(form.people, form.tagNames, form.studioNames, form.categoryNames) } else names).also { cached = it }
    }

    /** Zmienia zapis na podstawie aktualnego stanu, bo dopisuje go i wyszukiwarka, i „Sprawdź stronę”. */
    @Synchronized
    fun update(context: Context, change: (KnownNames) -> KnownNames): KnownNames {
        val old = load(context)
        val names = change(old)
        if (names === old) return old
        cached = names
        prefs(context).edit()
            .putString(KEY, JSONObject().put("p", JSONArray(names.people.values)).put("t", JSONArray(names.tags.values)).put("s", JSONArray(names.studios.values)).put("g", JSONArray(names.categories.values)).toString())
            // Poprawki kolorów z wersji 0.9.56: od wyboru rodzaju przyciskiem nie są już potrzebne.
            .remove("fixes").apply()
        return names
    }
}
