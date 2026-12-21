package com.jhaiian.clint.browser.videosearch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.markers.sendPageUrlToMpv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Stan ekranu „Szukaj wideo” i jego akcje. Silnik ([VideoSearchEngine]) podpina ekran po utworzeniu ukrytego kontenera kart. */
internal class VideoSearchController(
    private val context: Context,
    private val scope: CoroutineScope,
    val prefs: SharedPreferences,
    private val profile: String,
    private val onOpen: (String) -> Unit
) {
    var engine: VideoSearchEngine? = null

    var query by mutableStateOf("")
    var sources by mutableStateOf<List<SearchSource>>(emptyList())
    var selected by mutableStateOf<Set<String>?>(null)
    var progress by mutableStateOf<Map<String, SourceProgress>>(emptyMap())
    var results by mutableStateOf<List<SearchResult>>(emptyList())
    var searching by mutableStateOf(false)
    var searched by mutableStateOf(false)
    var sort by mutableStateOf(VideoSearchPrefs.defaultSort(prefs))
    var history by mutableStateOf<List<SearchHistoryEntry>>(emptyList())
    var expanded by mutableStateOf<Set<String>>(emptySet())
    /** Czy po zakończeniu któraś strona ma jeszcze kolejne strony wyników („Załaduj więcej” na końcu listy). */
    var moreAvailable by mutableStateOf(false)
        private set

    /** Ustawienia scalania (zapamiętane w preferencjach) i wiersze listy: grupy albo pojedyncze wyniki. */
    var mergeConfig by mutableStateOf(VideoSearchPrefs.mergeConfig(prefs))
        private set
    var rows by mutableStateOf<List<ResultRow>>(emptyList())
        private set

    /** Wyniki, które użytkownik rozdzielił ze scalonej grupy (do końca tego wyszukiwania). */
    private var detached: Set<String> = emptySet()
    /** Odciski miniatur (adres miniatury → dHash) do scalania; liczone w tle, tylko przy włączonym scalaniu. */
    private var hashes: Map<String, Long> = emptyMap()
    private val hashAttempted = HashSet<String>()
    private var hashRecomputeQueued = false
    private var computing = false
    private var recomputeAgain = false
    private var activeRuns = 0
    private var lastQuery = ""
    /** Log diagnostyczny ostatniego wyszukiwania (do skopiowania), osobno dla każdej strony. */
    private val log = LinkedHashMap<String, MutableList<String>>()
    private val listener = SearchListener(onProgress = ::onProgress, onBatch = ::onBatch, onFinished = ::runFinished, onLog = ::onLog)

    var menuTarget by mutableStateOf<SearchResult?>(null)
    var sortDialog by mutableStateOf(false)
    var clearHistoryDialog by mutableStateOf(false)

    fun load() {
        sources = VideoSearchPrefs.sources(prefs)
        selected = VideoSearchPrefs.selectedIds(prefs)?.filterTo(mutableSetOf()) { id -> sources.any { it.id == id } }
        history = VideoSearchPrefs.history(prefs)
        if (!searched && results.isEmpty()) {
            scope.launch {
                val last = withContext(Dispatchers.IO) { VideoSearchPrefs.loadLast(context) }
                if (last != null && results.isEmpty() && !searching) {
                    if (query.isEmpty()) query = last.first
                    lastQuery = last.first
                    results = last.second
                    searched = true
                    recompute()
                }
            }
        }
    }

    /** Strony, na których wyszukiwanie ruszy: włączone i zaznaczone (brak zaznaczenia = wszystkie włączone). */
    fun chosenSources(): List<SearchSource> {
        val sel = selected
        return sources.filter { it.enabled && (sel == null || sel.isEmpty() || it.id in sel) }
    }

    /**
     * Chip strony działa jak filtr: przy „Wszystkich” dotknięcie strony pokazuje tylko ją, kolejne dotknięcia dokładają
     * lub zdejmują strony, a zdjęcie ostatniej (albo zaznaczenie wszystkich) wraca do „Wszystkich”. Ten sam wybór
     * decyduje, gdzie ruszy następne wyszukiwanie.
     */
    fun toggleSource(id: String) {
        val enabledIds = sources.filter { it.enabled }.map { it.id }.toSet()
        val current = selected?.takeIf { it.isNotEmpty() }
        val next = when {
            current == null -> setOf(id)
            id in current -> current - id
            else -> current + id
        }
        selected = if (next.isEmpty() || next == enabledIds) null else next
        VideoSearchPrefs.saveSelected(prefs, selected)
        selectionChanged()
    }

    fun selectAllSources() {
        selected = null
        VideoSearchPrefs.saveSelected(prefs, null)
        selectionChanged()
    }

    /** Odświeża widok pod nowy wybór stron; strony wybrane, a nieprzeszukane dla bieżącego zapytania, dociąga od razu. */
    private fun selectionChanged() {
        expanded = emptySet()
        recompute()
        if (!searched || lastQuery.isEmpty() || engine == null) return
        val covered = progress.keys + results.mapTo(HashSet()) { it.sourceId }
        chosenSources().filter { it.id !in covered }.forEach { retry(it.id) }
    }

    /** Wyniki ze stron wybranych chipami (brak wyboru = wszystkie). */
    private fun visible(list: List<SearchResult>): List<SearchResult> {
        val sel = selected?.takeIf { it.isNotEmpty() } ?: return list
        return list.filter { it.sourceId in sel }
    }

    /** Liczba wyników każdej strony (do chipów). */
    fun countsBySource(): Map<String, Int> = results.groupingBy { it.sourceId }.eachCount()

    /** „Wyczyść wyszukiwanie”: zatrzymuje szukanie i wraca do pustego ekranu, bez zapisanych ostatnich wyników. */
    fun clearSearch() {
        if (searching || engine?.running == true) engine?.cancel()
        activeRuns = 0
        searching = false
        query = ""
        lastQuery = ""
        expanded = emptySet()
        clearLastResults()
    }

    fun search(text: String = query) {
        val q = text.trim()
        if (q.isEmpty()) return
        val chosen = chosenSources()
        if (chosen.isEmpty()) {
            Toast.makeText(context, R.string.video_search_no_sources, Toast.LENGTH_SHORT).show()
            return
        }
        val engine = engine ?: return
        query = q
        VideoSearchPrefs.addHistory(prefs, q)
        history = VideoSearchPrefs.history(prefs)
        results = emptyList()
        detached = emptySet()
        hashes = emptyMap()
        hashAttempted.clear()
        expanded = emptySet()
        lastQuery = q
        progress = chosen.associate { it.id to SourceProgress() }
        log.clear()
        activeRuns = 1
        searching = true
        searched = true
        moreAvailable = false
        recompute()
        engine.search(q, chosen, listener)
    }

    /** Dociąga kolejną stronę wyników ze stron, które jeszcze je mają. */
    fun loadMore() {
        val engine = engine ?: return
        if (searching) return
        activeRuns++
        searching = true
        moreAvailable = false
        if (!engine.loadMore(listener)) {
            activeRuns--
            searching = false
            moreAvailable = engine.hasMore()
        }
    }

    /** Ponawia jedną stronę, która zgłosiła błąd albo nie odpowiedziała; reszta wyników zostaje. */
    fun retry(sourceId: String) {
        val source = sources.firstOrNull { it.id == sourceId } ?: return
        val engine = engine ?: return
        if (lastQuery.isEmpty()) return
        activeRuns++
        searching = true
        moreAvailable = false
        log[sourceId]?.clear()
        engine.retry(lastQuery, source, listener)
    }

    private fun onProgress(id: String, state: SourceProgress) { progress = progress + (id to state) }

    private fun onLog(id: String, line: String) {
        val list = log.getOrPut(id) { ArrayList() }
        if (list.size < MAX_LOG_LINES) list += line
    }

    /** Log diagnostyczny do schowka: zapytanie, ustawienia i przebieg każdej strony. */
    fun copyLog() {
        val redactor = VideoSearchLogRedactor(lastQuery, sources.map { it.name to it.template })
        val snapshot = visible(results)
        val cfg = mergeConfig
        val det = detached
        val known = hashes
        scope.launch {
            val near = withContext(Dispatchers.Default) { ResultMerger.nearMisses(snapshot, cfg, det, known) }
            copyLogText(redactor, cfg, snapshot.size, known.size, near)
        }
    }

    private fun copyLogText(redactor: VideoSearchLogRedactor, cfg: MergeConfig, total: Int, hashed: Int, near: List<String>) {
        val raw = buildString {
            append("BrowserG video search log (adresy, nazwy stron i zapytanie ukryte)\nquery: {q} (").append(lastQuery.length).append(" znaków)\n")
            append("pages=").append(VideoSearchPrefs.pages(prefs)).append(" limit=").append(VideoSearchPrefs.limit(prefs))
                .append(" sensitivity=").append(VideoSearchPrefs.sensitivity(prefs)).append('\n')
            log.forEach { (id, lines) ->
                val s = sources.firstOrNull { it.id == id }
                append("\n[").append(s?.name ?: id).append("] ").append(s?.template.orEmpty())
                    .append(" mode=").append(s?.mode ?: "-").append('\n')
                progress[id]?.let { append("status=").append(it.status).append(" reason=").append(it.reason).append(" found=").append(it.found).append('\n') }
                lines.forEach { append("  ").append(it).append('\n') }
            }
            append("\n[merge] enabled=").append(cfg.enabled).append(" criterion=").append(cfg.criterion).append(" title=").append(cfg.titleLevel)
                .append(" duration=").append(cfg.durationLevel).append(" results=").append(total).append(" rows=").append(rows.size)
                .append(" thumbHashes=").append(hashed).append('\n')
            if (cfg.enabled) {
                append("  near misses (wynik<próg dług. miniatura strony | tytuł | tytuł): ").append(near.size).append('\n')
                near.forEach { append("  ").append(it).append('\n') }
            }
        }
        val text = redactor.redact(raw)
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("BrowserG log", text))
        Toast.makeText(context, R.string.video_search_log_copied, Toast.LENGTH_SHORT).show()
    }

    val hasLog: Boolean get() = log.isNotEmpty()

    private fun onBatch(batch: List<SearchResult>) {
        val known = results.mapTo(HashSet()) { it.sourceId + "\n" + PagePatterns.canonical(it.url) }
        val fresh = batch.filter { known.add(it.sourceId + "\n" + PagePatterns.canonical(it.url)) }
        if (fresh.isEmpty()) return
        results = results + fresh
        recompute()
    }

    private fun runFinished() {
        activeRuns = (activeRuns - 1).coerceAtLeast(0)
        if (activeRuns > 0) return
        searching = false
        moreAvailable = engine?.hasMore() == true
        recompute()
        val snapshot = results
        val q = lastQuery
        scope.launch(Dispatchers.IO) { VideoSearchPrefs.saveLast(context, q, snapshot) }
    }

    fun stop() {
        engine?.cancel()
        activeRuns = 0
        searching = false
        moreAvailable = engine?.hasMore() == true
        progress = progress.mapValues { (_, v) -> if (v.status == SourceStatus.WAITING || v.status == SourceStatus.LOADING) v.copy(status = SourceStatus.TIMEOUT) else v }
        recompute()
    }

    /**
     * Przelicza wiersze poza głównym wątkiem (scalanie i sortowanie kilkuset wyników). W trakcie wyszukiwania wiersze
     * zostają w kolejności napływu, a nowe wyniki dochodzą na koniec lub do istniejącej grupy; wybrane sortowanie
     * zastosuje się po zakończeniu, żeby lista nie skakała pod palcem.
     */
    private fun recompute() {
        requestHashes(results)
        // Jedno przeliczenie naraz: zmiany w trakcie zbierają się w jedno kolejne, więc przy tysiącach wyników praca się nie piętrzy.
        if (computing) { recomputeAgain = true; return }
        computing = true
        scope.launch {
            try {
                do {
                    recomputeAgain = false
                    val snapshot = visible(results)
                    val cfg = mergeConfig
                    val det = detached
                    val known = hashes
                    val mode = sort
                    val live = searching
                    val built = withContext(Dispatchers.Default) {
                        val grouped = ResultAggregator.rows(snapshot, cfg, det, known)
                        if (live) grouped else ResultAggregator.sort(grouped, mode)
                    }
                    if (!recomputeAgain || live) rows = built
                } while (recomputeAgain)
            } finally {
                computing = false
            }
        }
    }

    /**
     * Liczy w tle odciski miniatur nowych wyników (podobna miniatura obniża próg scalania). Po napływie odcisków wiersze
     * przeliczają się raz na chwilę, nie po każdym obrazku.
     */
    private fun requestHashes(list: List<SearchResult>) {
        val cfg = mergeConfig
        if (!cfg.enabled || cfg.criterion == MergeCriterion.DURATION) return
        for (r in list) {
            val thumb = r.thumbUrl
            if (hashAttempted.size >= MAX_HASHES) return
            if (thumb.isEmpty() || !hashAttempted.add(thumb)) continue
            scope.launch {
                val h = VideoSearchThumbs.hash(thumb, VideoSearchThumbs.refererOf(r.url)) ?: return@launch
                hashes = hashes + (thumb to h)
                if (hashRecomputeQueued) return@launch
                hashRecomputeQueued = true
                delay(HASH_RECOMPUTE_DELAY_MS)
                hashRecomputeQueued = false
                recompute()
            }
        }
    }

    fun applySort(mode: ResultSort) {
        sort = mode
        recompute()
    }

    fun setMergeEnabled(on: Boolean) {
        VideoSearchPrefs.setMergeEnabled(prefs, on)
        mergeConfig = VideoSearchPrefs.mergeConfig(prefs)
        expanded = emptySet()
        recompute()
    }

    fun setMergeCriterion(criterion: MergeCriterion) {
        prefs.edit().putInt(VideoSearchPrefs.PREF_MERGE_CRITERION, criterion.ordinal).apply()
        mergeConfig = VideoSearchPrefs.mergeConfig(prefs)
        expanded = emptySet()
        recompute()
    }

    /** Rozdziela grupę na pojedyncze wyniki; zostają osobno, dopóki nie ruszy nowe wyszukiwanie. */
    fun split(row: ResultRow) {
        detached = detached + row.members.map { it.url }
        expanded = expanded - row.key
        recompute()
    }

    fun open(result: SearchResult) = onOpen(result.url)

    fun copy(result: SearchResult) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(context.getString(R.string.link_copy_address), result.url))
        Toast.makeText(context, R.string.link_address_copied, Toast.LENGTH_SHORT).show()
    }

    fun sendToMpv(result: SearchResult) = sendPageUrlToMpv(context, result.url)

    fun deleteHistory(entry: SearchHistoryEntry) {
        VideoSearchPrefs.removeHistory(prefs, entry.query)
        history = VideoSearchPrefs.history(prefs)
    }

    fun clearHistory() {
        VideoSearchPrefs.clearHistory(prefs)
        history = emptyList()
    }

    fun clearLastResults() {
        scope.launch(Dispatchers.IO) { VideoSearchPrefs.clearLast(context) }
        results = emptyList()
        detached = emptySet()
        hashes = emptyMap()
        hashAttempted.clear()
        searched = false
        moreAvailable = false
        progress = emptyMap()
        log.clear()
        recompute()
    }

    fun toggleExpanded(url: String) {
        expanded = if (url in expanded) expanded - url else expanded + url
    }

    private companion object {
        const val MAX_LOG_LINES = 200
        const val HASH_RECOMPUTE_DELAY_MS = 600L
        /** Najwyżej tyle miniatur na wyszukiwanie pobieramy do porównań; przy wynikach bez limitu chroni transfer. */
        const val MAX_HASHES = 1000
    }
}
