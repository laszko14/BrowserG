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
    val pageStep: Int = 1,
    /** Czy kolejność wyników na stronie coś mówi (sortuje według trafności); wtedy pomaga ustawić naszą listę. */
    val trustOrder: Boolean = true,
    /** Adresy działów wpisane ręcznie ([SectionPatterns]); puste = nauczone automatycznie. */
    val personTemplate: String = "",
    val tagTemplate: String = "",
    /** Zawsze czytaj w ukrytej karcie, nigdy z samego pobranego HTML. */
    val alwaysTab: Boolean = false,
    val studioTemplate: String = "",
    val categoryTemplate: String = ""
) {
    /** Ręcznie wpisany adres działu [kind]. */
    fun sectionTemplate(kind: SectionKind): String = when (kind) {
        SectionKind.PERSON -> personTemplate
        SectionKind.TAG -> tagTemplate
        SectionKind.STUDIO -> studioTemplate
        SectionKind.CATEGORY -> categoryTemplate
    }

    fun withSection(kind: SectionKind, template: String): SearchSource = when (kind) {
        SectionKind.PERSON -> copy(personTemplate = template)
        SectionKind.TAG -> copy(tagTemplate = template)
        SectionKind.STUDIO -> copy(studioTemplate = template)
        SectionKind.CATEGORY -> copy(categoryTemplate = template)
    }

    val host: String
        get() = runCatching { android.net.Uri.parse(template.replace("{q}", "x").replace("{page}", "1")).host }.getOrNull()
            ?.removePrefix("www.").orEmpty()

    /** Adres wyszukiwania dla [query] i numeru strony wyników [page] (od 1). */
    fun urlFor(query: String, page: Int): String = pattern.urlFor(page, query)

    /** Szablon jako wzorzec stron (z wartością początkową i krokiem `{page}`). */
    val pattern: PagePattern get() = PagePattern(template, pageStart, pageStep.coerceAtLeast(1))

    val hasPagePlaceholder: Boolean get() = template.contains("{page}")
}

/**
 * Jeden film znaleziony na stronie [sourceId]. [score] to trafność 0..1 względem wpisanego tekstu, [position] to miejsce
 * na liście tej strony (od 1, liczone przez wszystkie strony wyników), 0 dla bocznych list albo [UNRANKED].
 */
internal data class SearchResult(
    val url: String,
    val title: String,
    val thumbUrl: String,
    val durationSec: Int,
    val sourceId: String,
    val sourceName: String,
    val score: Float,
    val position: Int = 0,
    /** Osoby i tagi podane przez stronę oraz dowód, że film pasuje do szukanej osoby lub tagu. */
    val people: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val proof: Proof = Proof.NONE,
    val studios: List<String> = emptyList(),
    /** Numery szukanych nazw ([SearchRequest.targets]), w których działach film był. */
    val sections: Set<Int> = emptySet(),
    /** Strona podała film na zapytanie z tagiem, więc jego stronę warto otworzyć wcześniej. Nie jest zapisywane. */
    val hinted: Boolean = false,
    /** Data dodania filmu na tej stronie ([FilmDates]); null, gdy nieznana. */
    val added: FilmDate? = null,
    val categories: List<String> = emptyList()
) {

    /** Tytuł znormalizowany (małe litery, bez polskich znaków i interpunkcji); nie wchodzi do equals ani do zapisu. */
    val normalizedTitle: String by lazy(LazyThreadSafetyMode.NONE) { VideoSearchMatcher.normalize(title) }

    companion object {
        /** Strona, której kolejności nie bierzemy pod uwagę ([SearchSource.trustOrder]). */
        const val UNRANKED = -1
    }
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
    /** Dowód całej grupy: wystarczy jedna strona, która potwierdza osobę lub tag. */
    val proof: Proof get() = members.minBy { if (it.proof == Proof.DESCRIPTION) 1 else if (it.proof.confirmed) 0 else if (it.proof == Proof.UNSURE) 2 else if (it.proof == Proof.NO_WORDS) 3 else 4 }.proof
}

internal enum class ResultSort { RELEVANCE, DURATION_DESC, DURATION_ASC, SOURCES_DESC, SOURCE, DATE_DESC, DATE_ASC;

    val byDate: Boolean get() = this == DATE_DESC || this == DATE_ASC
}

/** Etap 2: scalanie wyników z różnych stron w grupy ([ResultMerger]) i sortowanie wierszy. */
internal object ResultAggregator {
    fun rows(results: List<SearchResult>, config: MergeConfig, detached: Set<String> = emptySet(), hashes: Map<String, ThumbHash> = emptyMap(), notSame: NotSame = NotSame.EMPTY): List<ResultRow> =
        ResultMerger.group(results, config, detached, hashes, notSame)

    /** Udział kolejności na stronach w trafności; resztę daje podobieństwo tytułu do zapytania. */
    private const val ORDER_WEIGHT = 0.15f
    /** Stała RRF: im większa, tym mniej znaczy różnica między pierwszymi miejscami. */
    private const val RRF_K = 60f
    /** Miejsce przyjmowane dla stron bez zaufanej kolejności, żeby nic nie zyskiwały ani nie traciły. */
    private const val NEUTRAL_POSITION = 20

    /**
     * Trafność: podobieństwo tytułu plus suma odwrotności miejsc na stronach (Reciprocal Rank Fusion). Film wysoko na
     * kilku stronach wyprzedza równie pasujący tytuł z dalekiego miejsca; tytuł nadal rozstrzyga o większych różnicach.
     */
    private fun byRelevance(rows: List<ResultRow>): List<ResultRow> {
        val order = rows.map { row ->
            row.members.groupBy { it.sourceId }.values.sumOf { list ->
                val best = list.mapNotNull { m -> if (m.position == SearchResult.UNRANKED) NEUTRAL_POSITION else m.position.takeIf { it > 0 } }.minOrNull()
                if (best == null) 0.0 else 1.0 / (RRF_K + best)
            }.toFloat()
        }
        val top = order.maxOrNull()?.takeIf { it > 0f } ?: 1f
        return rows.indices.sortedByDescending { i -> (1 - ORDER_WEIGHT) * rows[i].members.maxOf { it.score } + ORDER_WEIGHT * order[i] / top }.map { rows[it] }
    }

    /** [date]: data pozycji. Filmy bez daty są na końcu w obu kierunkach, a z tego samego dnia stoją według trafności. */
    fun sort(rows: List<ResultRow>, sort: ResultSort, date: (ResultRow) -> FilmDate? = { FilmDates.of(it, false) }): List<ResultRow> = when (sort) {
        ResultSort.RELEVANCE -> byRelevance(rows)
        ResultSort.DURATION_DESC -> rows.sortedByDescending { it.primary.durationSec }
        ResultSort.DURATION_ASC -> rows.sortedWith(compareBy<ResultRow> { it.primary.durationSec == 0 }.thenBy { it.primary.durationSec })
        ResultSort.SOURCES_DESC -> rows.sortedWith(compareByDescending<ResultRow> { it.sites }.thenByDescending { it.primary.score })
        ResultSort.SOURCE -> rows.sortedWith(compareBy<ResultRow> { it.primary.sourceName.lowercase() }.thenByDescending { it.primary.score })
        ResultSort.DATE_DESC, ResultSort.DATE_ASC -> byRelevance(rows).map { it to date(it)?.day }.let { l ->
            val (dated, undated) = l.partition { it.second != null }
            (if (sort == ResultSort.DATE_DESC) dated.sortedByDescending { it.second } else dated.sortedBy { it.second }) + undated
        }.map { it.first }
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
    const val PREF_KIND = "video_search_kind"
    const val PREF_MERGE_ENABLED = "video_search_merge_enabled"
    const val PREF_MERGE_CRITERION = "video_search_merge_criterion"
    const val PREF_MERGE_TITLE_LEVEL = "video_search_merge_title_level"
    const val PREF_MERGE_DURATION_LEVEL = "video_search_merge_duration_level"
    const val PREF_MERGE_PREFERRED = "video_search_merge_preferred_source"
    const val PREF_DEFAULT_SORT = "video_search_default_sort"
    const val PREF_LEARNED_PAGING = "video_search_learned_paging"
    const val PREF_SINGLE_PAGE = "video_search_single_page"
    const val PREF_COOLDOWNS = "video_search_cooldowns"
    const val PREF_LIGHT_TABS = "video_search_light_tabs"
    const val PREF_FAST_FETCH = "video_search_fast_fetch"
    const val PREF_TWO_PAGES = "video_search_two_pages"
    const val PREF_CACHE = "video_search_cache"
    const val PREF_ROUTES = "video_search_routes"
    const val PREF_SECTIONS = "video_search_sections"
    const val PREF_USE_SECTIONS = "video_search_use_sections"
    const val PREF_FAST_ACCEPT = "video_search_fast_accept"
    const val PREF_FILL_DURATIONS = "video_search_fill_durations"
    const val PREF_READ_TAGS = "video_search_read_tags"
    const val PREF_NEEDS_IMAGES = "video_search_needs_images"
    private const val LAST_FILE = "video_search_last.json"
    private const val PLACE_FILE = "video_search_place.json"
    private const val NOT_SAME_FILE = "video_search_not_same.json"

    const val DEFAULT_LIMIT = 30
    const val DEFAULT_PAGES = 1
    /** Wartość 0 w ustawieniach limitu i liczby stron oznacza „bez limitu”. */
    const val UNLIMITED = 0
    const val MAX_LIMIT = 100_000
    const val MAX_PAGES = 999
    /** Bezpiecznik przy „bez limitu” stron: zwykle wcześniej kończy koniec wyników. */
    const val UNLIMITED_PAGES = 1000
    const val DEFAULT_PARALLEL = 3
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
        return (t.startsWith("https://") || t.startsWith("http://")) && (t.contains("{q}") || t.contains("{q:")) &&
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
                            PagingMode.parse(o.optString("mode")), o.optInt("start", 1).coerceIn(0, 1), o.optInt("step", 1).coerceIn(1, 1000),
                            o.optBoolean("order", true), o.optString("person"), o.optString("tag"), o.optBoolean("tab"), o.optString("studio"), o.optString("category")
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
                    .put("mode", it.mode.name).put("start", it.pageStart).put("step", it.pageStep).put("order", it.trustOrder)
                    .put("person", it.personTemplate).put("tag", it.tagTemplate).put("tab", it.alwaysTab).put("studio", it.studioTemplate).put("category", it.categoryTemplate)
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
        LearnedPaging(mode, if (template.contains("{page}")) PagePattern(template, o.optInt("start", 1), o.optInt("step", 1).coerceAtLeast(1)) else null, o.optBoolean("light"))
    }.getOrNull()

    fun saveLearnedPaging(prefs: SharedPreferences, id: String, learned: LearnedPaging?) {
        val root = runCatching { JSONObject(prefs.getString(PREF_LEARNED_PAGING, null) ?: "{}") }.getOrDefault(JSONObject())
        if (learned == null) root.remove(id)
        else root.put(id, JSONObject().put("mode", learned.mode.name).put("light", learned.light).apply {
            learned.pattern?.let { put("pattern", it.template).put("start", it.start).put("step", it.step) }
        })
        prefs.edit().putString(PREF_LEARNED_PAGING, root.toString()).apply()
        saveSinglePage(prefs, id, null)
    }

    /** Strona, na której po wszystkich próbach nie było dalszych wyników; null, gdy nic o tym nie wiadomo ([SinglePage]). */
    fun singlePage(prefs: SharedPreferences, id: String): SinglePage? = runCatching {
        JSONObject(prefs.getString(PREF_SINGLE_PAGE, null) ?: return null).optJSONObject(id)?.let { SinglePage(it.getInt("n"), it.getLong("t")) }
    }.getOrNull()

    fun saveSinglePage(prefs: SharedPreferences, id: String, value: SinglePage?) {
        val root = runCatching { JSONObject(prefs.getString(PREF_SINGLE_PAGE, null) ?: "{}") }.getOrDefault(JSONObject())
        if (value == null) { if (root.remove(id) == null) return } else root.put(id, JSONObject().put("n", value.items).put("t", value.at))
        prefs.edit().putString(PREF_SINGLE_PAGE, root.toString()).apply()
    }

    /** Czy po szukaniu sprawdzać brakujące długości na stronach filmów (tylko przy scalaniu po nazwie i długości). */
    fun fillDurations(prefs: SharedPreferences) = prefs.getBoolean(PREF_FILL_DURATIONS, true)

    /** Czy po szukaniu otwierać strony filmów, żeby odczytać ich tagi ([TagFiller]). */
    fun readTags(prefs: SharedPreferences) = prefs.getBoolean(PREF_READ_TAGS, true)

    /** Czy pokazywać pierwszą stabilną listę bez czekania na koniec wczytywania ([PageAcceptance]). */
    fun fastAccept(prefs: SharedPreferences) = prefs.getBoolean(PREF_FAST_ACCEPT, true)

    /** Czy czytać strony z samego pobranego HTML, gdy daje to samo co karta ([RouteInfo]). */
    fun fastFetch(prefs: SharedPreferences) = prefs.getBoolean(PREF_FAST_FETCH, true)
    fun twoPages(prefs: SharedPreferences) = prefs.getBoolean(PREF_TWO_PAGES, true)
    fun useCache(prefs: SharedPreferences) = prefs.getBoolean(PREF_CACHE, true)

    fun route(prefs: SharedPreferences, id: String): RouteInfo =
        RouteInfo.parse(runCatching { JSONObject(prefs.getString(PREF_ROUTES, null) ?: "{}") }.getOrNull()?.optJSONObject(id))

    fun saveRoute(prefs: SharedPreferences, id: String, value: RouteInfo?) {
        val root = runCatching { JSONObject(prefs.getString(PREF_ROUTES, null) ?: "{}") }.getOrDefault(JSONObject())
        if (value == null) root.remove(id) else root.put(id, value.toJson())
        prefs.edit().putString(PREF_ROUTES, root.toString()).apply()
    }

    /** Czy przy szukaniu osoby lub tagu korzystać z działów stron. */
    fun useSections(prefs: SharedPreferences) = prefs.getBoolean(PREF_USE_SECTIONS, true)

    fun section(prefs: SharedPreferences, id: String, kind: SectionKind): LearnedSection = SectionStore.get(prefs.getString(PREF_SECTIONS, null), id, kind)

    fun saveSection(prefs: SharedPreferences, id: String, kind: SectionKind, value: LearnedSection?) {
        prefs.edit().putString(PREF_SECTIONS, SectionStore.put(prefs.getString(PREF_SECTIONS, null), id, kind, value)).apply()
    }

    /** Czy ukryte karty pomijają obrazki, fonty i filmy. */
    fun lightTabs(prefs: SharedPreferences) = prefs.getBoolean(PREF_LIGHT_TABS, true)

    /** true: strona gubi miniatury bez wczytywania obrazków; false: sprawdzone, że to nic nie zmienia; null: nie wiadomo. */
    fun needsImages(prefs: SharedPreferences, id: String): Boolean? = runCatching {
        JSONObject(prefs.getString(PREF_NEEDS_IMAGES, null) ?: return null).let { if (it.has(id)) it.getBoolean(id) else null }
    }.getOrNull()

    fun saveNeedsImages(prefs: SharedPreferences, id: String, needs: Boolean?) {
        val root = runCatching { JSONObject(prefs.getString(PREF_NEEDS_IMAGES, null) ?: "{}") }.getOrDefault(JSONObject())
        if (needs == null) { if (root.remove(id) == null) return } else root.put(id, needs)
        prefs.edit().putString(PREF_NEEDS_IMAGES, root.toString()).apply()
    }

    /** Usunięta albo zmieniona strona: zapomina wszystko, czego aplikacja się o niej nauczyła. */
    fun forgetSource(prefs: SharedPreferences, id: String) {
        saveLearnedPaging(prefs, id, null)
        forgetSectionPaging(prefs, id)
        saveCooldown(prefs, id, null)
        saveNeedsImages(prefs, id, null)
        SectionKind.entries.forEach { saveSection(prefs, id, it, null) }
        saveRoute(prefs, id, null)
        SiteFieldsStore.save(prefs, id, null)
        SiteProfileStore.forget(prefs, id)
        SectionMemory.clear(id)
        SiteCatalogs.forget(id)
    }

    /** Przerwa po odmowie strony; także już miniona, bo jej stopień decyduje o długości następnej. */
    fun cooldown(prefs: SharedPreferences, id: String): Cooldown? = runCatching {
        JSONObject(prefs.getString(PREF_COOLDOWNS, null) ?: return null).optJSONObject(id)?.let { Cooldown(it.getLong("u"), it.optInt("l")) }
    }.getOrNull()

    fun saveCooldown(prefs: SharedPreferences, id: String, cooldown: Cooldown?) {
        val raw = prefs.getString(PREF_COOLDOWNS, null)
        if (cooldown == null && raw == null) return
        val root = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
        if (cooldown == null) { if (root.remove(id) == null) return }
        else root.put(id, JSONObject().put("u", cooldown.until).put("l", cooldown.level))
        prefs.edit().apply { if (root.length() == 0) remove(PREF_COOLDOWNS) else putString(PREF_COOLDOWNS, root.toString()) }.apply()
    }

    /** Przedrostek klucza, pod którym strona ma osobno zapamiętane przechodzenie dalej w działach: bywa inne niż w wynikach szukania. */
    const val SECTION_PAGING = "s:"

    fun forgetSectionPaging(prefs: SharedPreferences, id: String) = saveLearnedPaging(prefs, SECTION_PAGING + id, null)

    fun newId(): String = UUID.randomUUID().toString().take(8)

    /** Źródła wybrane na ekranie wyszukiwania; null = wszystkie włączone. */
    fun selectedIds(prefs: SharedPreferences): Set<String>? =
        prefs.getString(PREF_SELECTED, null)?.split(',')?.filter { it.isNotBlank() }?.toSet()

    fun saveSelected(prefs: SharedPreferences, ids: Set<String>?) {
        prefs.edit().apply { if (ids == null) remove(PREF_SELECTED) else putString(PREF_SELECTED, ids.joinToString(",")) }.apply()
    }

    /** Ostatnio wybrany rodzaj wpisywanego tekstu; null to szukanie we wszystkim. */
    fun kind(prefs: SharedPreferences): PartKind? = prefs.getString(PREF_KIND, null).let { if (it == null) PartKind.PERSON else PartKind.parse(it) }

    fun saveKind(prefs: SharedPreferences, kind: PartKind?) = prefs.edit().putString(PREF_KIND, kind?.name ?: "ALL").apply()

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
        prefs.edit().remove(PREF_HISTORY).remove(TagChoices.PREF).apply()
    }

    /** Ostatnie wyniki (zapisane w pliku, żeby nie rozdymać preferencji). Wywołuj poza głównym wątkiem. */
    fun saveLast(context: Context, query: String, results: List<SearchResult>) {
        runCatching { File(context.filesDir, LAST_FILE).writeText(JSONObject().put("q", query).put("r", resultsToJson(results.take(400))).toString()) }
    }

    fun loadLast(context: Context): Pair<String, List<SearchResult>>? = runCatching {
        val file = File(context.filesDir, LAST_FILE)
        if (!file.exists()) return null
        val root = JSONObject(file.readText())
        root.optString("q") to resultsFromJson(root.getJSONArray("r"))
    }.getOrNull()

    fun resultsToJson(results: List<SearchResult>): JSONArray = JSONArray().also { array ->
        results.forEach {
            array.put(JSONObject().put("u", it.url).put("t", it.title).put("i", it.thumbUrl).put("d", it.durationSec)
                .put("s", it.sourceId).put("n", it.sourceName).put("c", it.score.toDouble()).put("p", it.position).apply {
                    if (it.people.isNotEmpty()) put("a", JSONArray(it.people))
                    if (it.tags.isNotEmpty()) put("g", JSONArray(it.tags))
                    if (it.studios.isNotEmpty()) put("w", JSONArray(it.studios))
                    if (it.categories.isNotEmpty()) put("k", JSONArray(it.categories))
                    if (it.sections.isNotEmpty()) put("x", JSONArray(it.sections.toList()))
                    if (it.proof != Proof.NONE) put("e", it.proof.name)
                    if (it.added != null) put("z", it.added.encode())
                })
        }
    }

    fun resultsFromJson(array: JSONArray): List<SearchResult> = (0 until array.length()).map { i ->
        val o = array.getJSONObject(i)
        SearchResult(o.getString("u"), o.optString("t"), o.optString("i"), o.optInt("d"), o.optString("s"), o.optString("n"), o.optDouble("c").toFloat(), o.optInt("p"),
            strings(o.optJSONArray("a")), strings(o.optJSONArray("g")), Proof.parse(o.optString("e")), strings(o.optJSONArray("w")), strings(o.optJSONArray("x")).mapNotNull { it.toIntOrNull() }.toSet(), added = FilmDate.decode(o.optString("z")), categories = strings(o.optJSONArray("k")))
    }

    /** Napisy z tablicy JSON; pusta lista, gdy jej nie ma. */
    fun strings(array: JSONArray?): List<String> = if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }

    /** Decyzje „to nie ten sam film”. Wywołuj poza głównym wątkiem. */
    fun loadNotSame(context: Context): NotSame =
        runCatching { File(context.filesDir, NOT_SAME_FILE).takeIf { it.exists() }?.readText() }.getOrNull()?.let { NotSame.parse(it) } ?: NotSame.EMPTY

    fun saveNotSame(context: Context, value: NotSame) {
        val file = File(context.filesDir, NOT_SAME_FILE)
        runCatching { if (value.size == 0) file.delete() else file.writeText(value.toJson()) }
    }

    fun clearLast(context: Context) {
        runCatching { File(context.filesDir, LAST_FILE).delete() }
        runCatching { File(context.filesDir, PLACE_FILE).delete() }
    }

    /** Miejsce na liście ostatnich wyników, na wypadek zamknięcia aplikacji przez system. */
    fun savePlace(context: Context, place: ListPlace) {
        runCatching { File(context.filesDir, PLACE_FILE).writeText(place.toJson()) }
    }

    fun loadPlace(context: Context): ListPlace? = runCatching { File(context.filesDir, PLACE_FILE).readText() }.getOrNull()?.let { ListPlace.parse(it) }
}
