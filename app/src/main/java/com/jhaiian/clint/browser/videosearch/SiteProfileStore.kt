package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Wynik ostatniego sprawdzenia strony. [before] to ustawienia nauczone przed nim (dla „Cofnij”), a [oldTemplate] poprzedni
 * adres wyszukiwania, jeśli go zmieniono. [strikes]: ile zwykłych szukań z rzędu poszło gorzej ([SiteWatch]).
 */
internal data class SiteProfile(
    val at: Long, val results: List<CheckResult>, val base: SiteBase, val before: String? = null, val oldTemplate: String = "", val strikes: Int = 0
) {
    val suspect: Boolean get() = strikes >= SiteWatch.STRIKES
}

/** Profile stron i wspólna kopia tego, czego aplikacja nauczyła się o stronie. */
internal object SiteProfileStore {
    private const val PREF = "video_search_profiles"
    const val PREF_HINTS = "video_search_hints"
    const val PREF_FIELDS = "video_search_fields"
    /** Rodzaje szukania pokazywane lub ukrywane ręcznie ([SiteAbilities]). */
    const val PREF_KINDS = "video_search_kinds"
    /** Magazyny „strona → dane”, które razem tworzą nauczone ustawienia. */
    private val LEARNED = listOf(
        VideoSearchPrefs.PREF_LEARNED_PAGING, VideoSearchPrefs.PREF_SECTIONS, VideoSearchPrefs.PREF_ROUTES, VideoSearchPrefs.PREF_NEEDS_IMAGES, PREF_HINTS, PREF_FIELDS
    )

    private fun root(prefs: SharedPreferences, key: String): JSONObject = runCatching { JSONObject(prefs.getString(key, null) ?: "{}") }.getOrDefault(JSONObject())

    private fun put(prefs: SharedPreferences, key: String, id: String, value: Any?) {
        val root = root(prefs, key)
        if (value == null) root.remove(id) else root.put(id, value)
        prefs.edit().putString(key, root.toString()).apply()
    }

    fun text(prefs: SharedPreferences, key: String, id: String): String = root(prefs, key).optString(id)

    fun saveText(prefs: SharedPreferences, key: String, id: String, value: String?) = put(prefs, key, id, value)

    /** Wszystko, czego aplikacja nauczyła się o stronie, jako jeden napis do [restore]. */
    fun learned(prefs: SharedPreferences, id: String): String =
        JSONObject().apply { LEARNED.forEach { key -> root(prefs, key).opt(id)?.let { put(key, it) } } }.toString()

    fun restore(prefs: SharedPreferences, id: String, saved: String) {
        val o = runCatching { JSONObject(saved) }.getOrDefault(JSONObject())
        LEARNED.forEach { put(prefs, it, id, o.opt(it)) }
    }

    fun get(prefs: SharedPreferences, id: String): SiteProfile? = runCatching {
        val o = root(prefs, PREF).optJSONObject(id) ?: return null
        val list = o.getJSONArray("r")
        val results = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { r ->
            val step = CheckStep.entries.firstOrNull { it.name == r.optString("s") } ?: return@mapNotNull null
            val notes = r.optJSONArray("n") ?: JSONArray()
            CheckResult(step, CheckStatus.parse(r.optString("v")), (0 until notes.length()).mapNotNull { i ->
                val n = notes.getJSONArray(i)
                CheckNote.entries.firstOrNull { it.name == n.getString(0) }?.let { id -> Note(id, (1 until n.length()).map { n.getString(it) }) }
            })
        }
        SiteProfile(o.getLong("at"), results, SiteBase(o.optInt("bi"), o.optInt("bt"), o.optBoolean("bp")), o.optString("before").ifEmpty { null }, o.optString("old"), o.optInt("x"))
    }.getOrNull()

    fun save(prefs: SharedPreferences, id: String, profile: SiteProfile?) {
        put(prefs, PREF, id, profile?.let { p ->
            JSONObject().put("at", p.at).put("bi", p.base.items).put("bt", p.base.thumbs).put("bp", p.base.pages).put("before", p.before.orEmpty())
                .put("old", p.oldTemplate).put("x", p.strikes).put("r", JSONArray(p.results.map { r ->
                    JSONObject().put("s", r.step.name).put("v", r.status.name).put("n", JSONArray(r.notes.map { n -> JSONArray(listOf(n.id.name) + n.args) }))
                }))
        })
    }

    /** Zapisuje, czy zwykłe szukanie na sprawdzonej stronie poszło jak dawniej. */
    fun observe(prefs: SharedPreferences, id: String, items: Int, thumbs: Int, reason: StopReason, pages: Int, found: Int) {
        val profile = get(prefs, id) ?: return
        val worse = SiteWatch.worse(profile.base, items, thumbs, reason, pages, found) ?: return
        val strikes = if (worse) (profile.strikes + 1).coerceAtMost(SiteWatch.STRIKES) else 0
        if (strikes != profile.strikes) save(prefs, id, profile.copy(strikes = strikes))
    }

    /** Wskazania użytkownika ([SitePickActivity]): `card` to opis kafelka, `next` przycisku dalszych wyników, `desc` opisu na stronie filmu. */
    fun hint(prefs: SharedPreferences, id: String): JSONObject? = root(prefs, PREF_HINTS).optJSONObject(id)?.takeIf { it.length() > 0 }

    fun saveHint(prefs: SharedPreferences, id: String, name: String, selector: String) =
        put(prefs, PREF_HINTS, id, (hint(prefs, id) ?: JSONObject()).put(name, selector))

    fun clearHints(prefs: SharedPreferences, id: String) = put(prefs, PREF_HINTS, id, null)

    fun forget(prefs: SharedPreferences, id: String) {
        put(prefs, PREF, id, null)
        put(prefs, PREF_KINDS, id, null)
        clearHints(prefs, id)
    }
}
