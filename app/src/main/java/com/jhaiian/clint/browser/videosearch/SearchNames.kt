package com.jhaiian.clint.browser.videosearch

import android.content.Context
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zapis [KnownNames] w osobnym pliku ustawień: nazwiska i tagi z historii, opisów filmów i spisów stron oraz poprawki
 * użytkownika. Zostaje w telefonie i znika razem z historią wyszukiwania.
 */
internal object SearchNames {
    private const val FILE = "video_search_names"
    private const val KEY = "names"
    private const val FIXES = "fixes"

    @Volatile private var cached: KnownNames? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Nazwy znane na starcie: pierwszy raz także z dotychczasowej historii. */
    @Synchronized
    fun load(context: Context): KnownNames = cached ?: run {
        val saved = prefs(context)
        val names = runCatching {
            val o = JSONObject(saved.getString(KEY, null) ?: "{}")
            fun map(key: String) = VideoSearchPrefs.strings(o.optJSONArray(key)).associateBy { VideoSearchMatcher.normalize(it) }
            val f = JSONObject(saved.getString(FIXES, null) ?: "{}")
            KnownNames(map("p"), map("t"), f.keys().asSequence().mapNotNull { k -> PartKind.parse(f.optString(k))?.let { k to it } }.toMap())
        }.getOrDefault(KnownNames())
        (if (!saved.contains(KEY)) VideoSearchPrefs.history(PreferenceManager.getDefaultSharedPreferences(context)).asReversed().map { SearchForm.parse(it.query) }.fold(names) { all, form -> all.plus(form.people, form.tagNames) } else names).also { cached = it }
    }

    /** Zmienia zapis na podstawie aktualnego stanu, bo dopisuje go i wyszukiwarka, i „Sprawdź stronę”. */
    @Synchronized
    fun update(context: Context, change: (KnownNames) -> KnownNames): KnownNames {
        val old = load(context)
        val names = change(old)
        if (names === old) return old
        cached = names
        prefs(context).edit()
            .putString(KEY, JSONObject().put("p", JSONArray(names.people.values)).put("t", JSONArray(names.tags.values)).toString())
            .putString(FIXES, JSONObject(names.fixes.mapValues { it.value.name }).toString()).apply()
        return names
    }
}
