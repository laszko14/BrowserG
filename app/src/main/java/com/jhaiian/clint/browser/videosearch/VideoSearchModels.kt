package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Strona, na której szukamy filmów. [template] to adres wyszukiwania z `{q}` (i opcjonalnie `{page}`).
 * [mode] to sposób przechodzenia do kolejnych stron wyników (domyślnie automatyczny), [pageStart] to wartość `{page}`
 * dla pierwszej strony (0 albo 1), [pageStep] to przyrost `{page}` na stronę (1 dla numerów, np. 24 dla przesunięcia).
 */
internal data class SearchSource(
    val id: String,
    val name: String,
    val template: String,
    val enabled: Boolean = true,
    val mode: PagingMode = PagingMode.AUTO,
    val pageStart: Int = 1,
    val pageStep: Int = 1
) {
    val host: String
        get() = runCatching { android.net.Uri.parse(template.replace("{q}", "x").replace("{page}", "1")).host }.getOrNull()
            ?.removePrefix("www.").orEmpty()

    /** Adres wyszukiwania dla [query] i numeru strony wyników [page] (od 1). */
    fun urlFor(query: String, page: Int): String = pattern.urlFor(page, query)

    /** Szablon jako wzorzec stron (z wartością początkową i krokiem `{page}`). */
    val pattern: PagePattern get() = PagePattern(template, pageStart, pageStep.coerceAtLeast(1))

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
) {
    /** Tytuł znormalizowany (małe litery, bez polskich znaków i interpunkcji); nie wchodzi do equals ani do zapisu. */
    val normalizedTitle: String by lazy(LazyThreadSafetyMode.NONE) { VideoSearchMatcher.normalize(title) }
}

/**
 * Wiersz listy wyników: jedna grupa takich samych filmów z różnych stron. [primary] to reprezentant (najlepsza trafność
 * albo film z preferowanej strony), [alternates] to pozostałe strony. Bez scalania każdy wynik to osobny wiersz.
 * [key] jest stały w trakcie wyszukiwania (adres pierwszego wyniku grupy), dzięki czemu lista nie skacze przy dokładaniu wyników.
 */
internal data class ResultRow(val primary: SearchResult, val alternates: List<SearchResult> = emptyList(), val key: String = primary.url) {
    /** Liczba pozycji w grupie; ta sama strona może mieć w niej dwie (powtórzone nagranie). */
    val sources: Int get() = 1 + alternates.size
    /** Liczba różnych stron w grupie. */
    val sites: Int get() = members.distinctBy { it.sourceId }.size
    val members: List<SearchResult> get() = listOf(primary) + alternates
}

internal enum class ResultSort { RELEVANCE, DURATION_DESC, DURATION_ASC, SOURCES_DESC, SOURCE }

/** Etap 2: scalanie wyników z różnych stron w grupy ([ResultMerger]) i sortowanie wierszy. */
internal object ResultAggregator {
    fun rows(results: List<SearchResult>, config: MergeConfig, detached: Set<String> = emptySet(), hashes: Map<String, Long> = emptyMap()): List<ResultRow> =
        ResultMerger.group(results, config, detached, hashes)

    fun sort(rows: List<ResultRow>, sort: ResultSort): List<ResultRow> = when (sort) {
        ResultSort.RELEVANCE -> rows.sortedByDescending { r -> r.members.maxOf { it.score } }
        ResultSort.DURATION_DESC -> rows.sortedByDescending { it.primary.durationSec }
        ResultSort.DURATION_ASC -> rows.sortedWith(compareBy<ResultRow> { it.primary.durationSec == 0 }.thenBy { it.primary.durationSec })
        ResultSort.SOURCES_DESC -> rows.sortedWith(compareByDescending<ResultRow> { it.sites }.thenByDescending { it.primary.score })
        ResultSort.SOURCE -> rows.sortedWith(compareBy<ResultRow> { it.primary.sourceName.lowercase() }.thenByDescending { it.primary.score })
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
    const val PREF_MERGE_ENABLED = "video_search_merge_enabled"
    const val PREF_MERGE_CRITERION = "video_search_merge_criterion"
    const val PREF_MERGE_TITLE_LEVEL = "video_search_merge_title_level"
    const val PREF_MERGE_DURATION_LEVEL = "video_search_merge_duration_level"
    const val PREF_MERGE_PREFERRED = "video_search_merge_preferred_source"
    const val PREF_DEFAULT_SORT = "video_search_default_sort"
    const val PREF_LEARNED_PAGING = "video_search_learned_paging"
    private const val LAST_FILE = "video_search_last.json"

    const val DEFAULT_LIMIT = 30
    const val DEFAULT_PAGES = 1
    /** Wartość 0 w ustawieniach limitu i liczby stron oznacza „bez limitu”. */
    const val UNLIMITED = 0
    const val MAX_LIMIT = 100_000
    const val MAX_PAGES = 999
    /** Bezpiecznik przy „bez limitu” stron: zwykle wcześniej kończy koniec wyników. */
    const val UNLIMITED_PAGES = 1000
    const val DEFAULT_PARALLEL = 2
    const val MAX_HISTORY = 30
    const val MAX_SOURCES = 40

    /** Czułość dopasowania: 0 = ścisłe, 1 = średnie, 2 = bardzo tolerancyjne. */
    const val DEFAULT_SENSITIVITY = 1

    fun isEnabled(prefs: SharedPreferences) = prefs.getBoolean(PREF_ENABLED, true)
    /** Ustawienie wpisane przez użytkownika (0 = bez limitu). */
    fun limitSetting(prefs: SharedPreferences) = prefs.getInt(PREF_LIMIT, DEFAULT_LIMIT).coerceIn(UNLIMITED, MAX_LIMIT)
    fun pagesSetting(prefs: SharedPreferences) = prefs.getInt(PREF_PAGES, DEFAULT_PAGES).coerceIn(UNLIMITED, MAX_PAGES)

    /** Wartości dla silnika: „bez limitu” zamienione na bardzo dużą liczbę. */
    fun limit(prefs: SharedPreferences) = limitSetting(prefs).let { if (it == UNLIMITED) Int.MAX_VALUE else it }
    fun pages(prefs: SharedPreferences) = pagesSetting(prefs).let { if (it == UNLIMITED) UNLIMITED_PAGES else it }
    fun sensitivity(prefs: SharedPreferences) = prefs.getInt(PREF_SENSITIVITY, DEFAULT_SENSITIVITY).coerceIn(0, 2)
    fun parallel(prefs: SharedPreferences) = prefs.getInt(PREF_PARALLEL, DEFAULT_PARALLEL).coerceIn(1, 4)

    /** Ustawienia scalania; domyślnie wyłączone, kryterium „nazwa i długość razem”, średnia tolerancja. */
    fun mergeConfig(prefs: SharedPreferences) = MergeConfig(
        enabled = prefs.getBoolean(PREF_MERGE_ENABLED, false),
        criterion = MergeCriterion.fromIndex(prefs.getInt(PREF_MERGE_CRITERION, MergeCriterion.BOTH.ordinal)),
        titleLevel = prefs.getInt(PREF_MERGE_TITLE_LEVEL, 1).coerceIn(0, 3),
        durationLevel = prefs.getInt(PREF_MERGE_DURATION_LEVEL, 1).coerceIn(0, 3),
        preferredSourceId = prefs.getString(PREF_MERGE_PREFERRED, "").orEmpty()
    )

    fun setMergeEnabled(prefs: SharedPreferences, on: Boolean) {
        prefs.edit().putBoolean(PREF_MERGE_ENABLED, on).apply()
    }

    fun defaultSort(prefs: SharedPreferences): ResultSort =
        runCatching { ResultSort.valueOf(prefs.getString(PREF_DEFAULT_SORT, null).orEmpty()) }.getOrDefault(ResultSort.RELEVANCE)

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
                    add(
                        SearchSource(
                            o.optString("id").ifEmpty { newId() }, o.optString("name").ifBlank { template }, template, o.optBoolean("enabled", true),
                            PagingMode.parse(o.optString("mode")), o.optInt("start", 1).coerceIn(0, 1), o.optInt("step", 1).coerceIn(1, 1000)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveSources(prefs: SharedPreferences, list: List<SearchSource>) {
        val array = JSONArray()
        list.take(MAX_SOURCES).forEach {
            array.put(
                JSONObject().put("id", it.id).put("name", it.name).put("template", it.template).put("enabled", it.enabled)
                    .put("mode", it.mode.name).put("start", it.pageStart).put("step", it.pageStep)
            )
        }
        prefs.edit().putString(PREF_SOURCES, array.toString()).apply()
    }

    /** Sposoby paginacji wykryte automatycznie, osobno od listy stron (edycja strony ich nie nadpisuje). */
    fun learnedPaging(prefs: SharedPreferences, id: String): LearnedPaging? = runCatching {
        val o = JSONObject(prefs.getString(PREF_LEARNED_PAGING, null) ?: return null).optJSONObject(id) ?: return null
        val mode = PagingMode.parse(o.optString("mode"))
        if (mode == PagingMode.AUTO) return null
        val template = o.optString("pattern")
        LearnedPaging(mode, if (template.contains("{page}")) PagePattern(template, o.optInt("start", 1), o.optInt("step", 1).coerceAtLeast(1)) else null)
    }.getOrNull()

    fun saveLearnedPaging(prefs: SharedPreferences, id: String, learned: LearnedPaging?) {
        val root = runCatching { JSONObject(prefs.getString(PREF_LEARNED_PAGING, null) ?: "{}") }.getOrDefault(JSONObject())
        if (learned == null) root.remove(id)
        else root.put(id, JSONObject().put("mode", learned.mode.name).apply {
            learned.pattern?.let { put("pattern", it.template).put("start", it.start).put("step", it.step) }
        })
        prefs.edit().putString(PREF_LEARNED_PAGING, root.toString()).apply()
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
