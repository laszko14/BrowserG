package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.UUID

/** Strona, na której szukamy filmów. [template] to adres wyszukiwania z `{q}` (i opcjonalnie `{page}`). */
internal data class SearchSource(val id: String, val name: String, val template: String, val enabled: Boolean = true) {
    val host: String
        get() = runCatching { android.net.Uri.parse(template.replace("{q}", "x").replace("{page}", "1")).host }.getOrNull()
            ?.removePrefix("www.").orEmpty()

    /** Adres wyszukiwania dla [query] i numeru strony wyników [page] (od 1). */
    fun urlFor(query: String, page: Int): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return template.replace("{q}", encoded).replace("{page}", page.toString())
    }

    val hasPagePlaceholder: Boolean get() = template.contains("{page}")
}

/** Jeden film znaleziony na stronie [sourceId]. [score] to trafność 0..1 względem wpisanego tekstu. */
internal data class SearchResult(
    val url: String,
    val title: String,
    val thumbUrl: String,
    val durationSec: Int,
    val sourceId: String,
    val sourceName: String,
    val score: Float
)

/**
 * Wiersz listy wyników. Etap 1: jeden wynik = jeden wiersz ([alternates] puste).
 * Etap 2 (scalanie tego samego filmu z kilku stron) wypełnia [alternates] bez zmian w ekranie, który już umie je rozwijać.
 */
internal data class ResultRow(val primary: SearchResult, val alternates: List<SearchResult> = emptyList()) {
    val sources: Int get() = 1 + alternates.size
}

internal enum class ResultSort { RELEVANCE, DURATION_DESC, DURATION_ASC }

/** Etap 2: tu będzie scalanie wyników po podobnym tytule i długości. Na razie każdy wynik to osobny wiersz. */
internal object ResultAggregator {
    fun rows(results: List<SearchResult>, merge: Boolean): List<ResultRow> = results.map { ResultRow(it) }

    fun sort(rows: List<ResultRow>, sort: ResultSort): List<ResultRow> = when (sort) {
        ResultSort.RELEVANCE -> rows.sortedByDescending { it.primary.score }
        ResultSort.DURATION_DESC -> rows.sortedByDescending { it.primary.durationSec }
        ResultSort.DURATION_ASC -> rows.sortedWith(compareBy<ResultRow> { it.primary.durationSec == 0 }.thenBy { it.primary.durationSec })
    }
}

internal data class SearchHistoryEntry(val query: String, val at: Long)

/** Ustawienia dodatku, lista stron, historia i ostatnie wyniki. Wszystko w osobnych kluczach `video_search_*`. */
internal object VideoSearchPrefs {
    const val PREF_ENABLED = "video_search_enabled"
    const val PREF_SOURCES = "video_search_sources"
    const val PREF_SELECTED = "video_search_selected_sources"
    const val PREF_LIMIT = "video_search_limit_per_source"
    const val PREF_PAGES = "video_search_pages"
    const val PREF_SENSITIVITY = "video_search_sensitivity"
    const val PREF_PARALLEL = "video_search_parallel"
    const val PREF_HISTORY = "video_search_history"
    private const val LAST_FILE = "video_search_last.json"

    const val DEFAULT_LIMIT = 30
    const val DEFAULT_PAGES = 1
    const val DEFAULT_PARALLEL = 2
    const val MAX_HISTORY = 30
    const val MAX_SOURCES = 40

    /** Czułość dopasowania: 0 = ścisłe, 1 = średnie, 2 = bardzo tolerancyjne. */
    const val DEFAULT_SENSITIVITY = 1

    fun isEnabled(prefs: SharedPreferences) = prefs.getBoolean(PREF_ENABLED, true)
    fun limit(prefs: SharedPreferences) = prefs.getInt(PREF_LIMIT, DEFAULT_LIMIT).coerceIn(5, 100)
    fun pages(prefs: SharedPreferences) = prefs.getInt(PREF_PAGES, DEFAULT_PAGES).coerceIn(1, 5)
    fun sensitivity(prefs: SharedPreferences) = prefs.getInt(PREF_SENSITIVITY, DEFAULT_SENSITIVITY).coerceIn(0, 2)
    fun parallel(prefs: SharedPreferences) = prefs.getInt(PREF_PARALLEL, DEFAULT_PARALLEL).coerceIn(1, 4)

    fun isValidTemplate(template: String): Boolean {
        val t = template.trim()
        return (t.startsWith("https://") || t.startsWith("http://")) && t.contains("{q}") &&
            runCatching { android.net.Uri.parse(t.replace("{q}", "x").replace("{page}", "1")).host }.getOrNull()?.isNotEmpty() == true
    }

    fun sources(prefs: SharedPreferences): List<SearchSource> {
        val raw = prefs.getString(PREF_SOURCES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val template = o.optString("template")
                    if (!isValidTemplate(template)) continue
                    add(SearchSource(o.optString("id").ifEmpty { newId() }, o.optString("name").ifBlank { template }, template, o.optBoolean("enabled", true)))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveSources(prefs: SharedPreferences, list: List<SearchSource>) {
        val array = JSONArray()
        list.take(MAX_SOURCES).forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("template", it.template).put("enabled", it.enabled))
        }
        prefs.edit().putString(PREF_SOURCES, array.toString()).apply()
    }

    fun newId(): String = UUID.randomUUID().toString().take(8)

    /** Źródła wybrane na ekranie wyszukiwania; null = wszystkie włączone. */
    fun selectedIds(prefs: SharedPreferences): Set<String>? =
        prefs.getString(PREF_SELECTED, null)?.split(',')?.filter { it.isNotBlank() }?.toSet()

    fun saveSelected(prefs: SharedPreferences, ids: Set<String>?) {
        prefs.edit().apply { if (ids == null) remove(PREF_SELECTED) else putString(PREF_SELECTED, ids.joinToString(",")) }.apply()
    }

    fun history(prefs: SharedPreferences): List<SearchHistoryEntry> {
        val raw = prefs.getString(PREF_HISTORY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList { for (i in 0 until array.length()) array.optJSONObject(i)?.let { add(SearchHistoryEntry(it.optString("q"), it.optLong("t"))) } }
        }.getOrDefault(emptyList())
    }

    private fun writeHistory(prefs: SharedPreferences, list: List<SearchHistoryEntry>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("q", it.query).put("t", it.at)) }
        prefs.edit().putString(PREF_HISTORY, array.toString()).apply()
    }

    fun addHistory(prefs: SharedPreferences, query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val rest = history(prefs).filterNot { it.query.equals(q, ignoreCase = true) }
        writeHistory(prefs, (listOf(SearchHistoryEntry(q, System.currentTimeMillis())) + rest).take(MAX_HISTORY))
    }

    fun removeHistory(prefs: SharedPreferences, query: String) =
        writeHistory(prefs, history(prefs).filterNot { it.query == query })

    fun clearHistory(prefs: SharedPreferences) {
        prefs.edit().remove(PREF_HISTORY).apply()
    }

    /** Ostatnie wyniki (zapisane w pliku, żeby nie rozdymać preferencji). Wywołuj poza głównym wątkiem. */
    fun saveLast(context: Context, query: String, results: List<SearchResult>) {
        val array = JSONArray()
        results.take(400).forEach {
            array.put(JSONObject().put("u", it.url).put("t", it.title).put("i", it.thumbUrl).put("d", it.durationSec)
                .put("s", it.sourceId).put("n", it.sourceName).put("c", it.score.toDouble()))
        }
        runCatching { File(context.filesDir, LAST_FILE).writeText(JSONObject().put("q", query).put("r", array).toString()) }
    }

    fun loadLast(context: Context): Pair<String, List<SearchResult>>? = runCatching {
        val file = File(context.filesDir, LAST_FILE)
        if (!file.exists()) return null
        val root = JSONObject(file.readText())
        val array = root.getJSONArray("r")
        val list = buildList {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                add(SearchResult(o.getString("u"), o.optString("t"), o.optString("i"), o.optInt("d"), o.optString("s"), o.optString("n"), o.optDouble("c").toFloat()))
            }
        }
        root.optString("q") to list
    }.getOrNull()

    fun clearLast(context: Context) {
        runCatching { File(context.filesDir, LAST_FILE).delete() }
    }
}
