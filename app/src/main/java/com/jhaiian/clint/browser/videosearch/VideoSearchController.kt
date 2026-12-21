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
import com.jhaiian.clint.browser.markers.PageMarkers
import com.jhaiian.clint.browser.markers.SqliteVideoMarkerStore
import com.jhaiian.clint.browser.markers.TitleRules
import com.jhaiian.clint.browser.markers.sendPageUrlToMpv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    var sort by mutableStateOf(ResultSort.RELEVANCE)
    var history by mutableStateOf<List<SearchHistoryEntry>>(emptyList())
    var expanded by mutableStateOf<Set<String>>(emptySet())
    var markedSlots by mutableStateOf<Map<String, Int>>(emptyMap())

    var menuTarget by mutableStateOf<SearchResult?>(null)
    var markTarget by mutableStateOf<SearchResult?>(null)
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
                    results = last.second
                    searched = true
                    refreshMarks()
                }
            }
        }
    }

    /** Strony, na których wyszukiwanie ruszy: włączone i zaznaczone (brak zaznaczenia = wszystkie włączone). */
    fun chosenSources(): List<SearchSource> {
        val sel = selected
        return sources.filter { it.enabled && (sel == null || sel.isEmpty() || it.id in sel) }
    }

    fun toggleSource(id: String) {
        val enabledIds = sources.filter { it.enabled }.map { it.id }.toSet()
        val current = selected?.takeIf { it.isNotEmpty() } ?: enabledIds
        var next = if (id in current) current - id else current + id
        if (next.isEmpty()) next = current // przynajmniej jedna strona
        selected = if (next == enabledIds) null else next
        VideoSearchPrefs.saveSelected(prefs, selected)
    }

    fun selectAllSources() {
        selected = null
        VideoSearchPrefs.saveSelected(prefs, null)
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
        markedSlots = emptyMap()
        expanded = emptySet()
        progress = chosen.associate { it.id to SourceProgress() }
        searching = true
        searched = true
        engine.search(
            query = q,
            sources = chosen,
            onProgress = { id, state -> progress = progress + (id to state) },
            onBatch = { batch ->
                results = results + batch
                refreshMarks()
            },
            onFinished = {
                searching = false
                val snapshot = results
                scope.launch(Dispatchers.IO) { VideoSearchPrefs.saveLast(context, q, snapshot) }
            }
        )
    }

    fun stop() {
        engine?.cancel()
        searching = false
        progress = progress.mapValues { (_, v) -> if (v.status == SourceStatus.WAITING || v.status == SourceStatus.LOADING) v.copy(status = SourceStatus.TIMEOUT) else v }
    }

    fun rows(): List<ResultRow> = ResultAggregator.sort(ResultAggregator.rows(results, merge = false), sort)

    fun open(result: SearchResult) = onOpen(result.url)

    fun copy(result: SearchResult) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(context.getString(R.string.link_copy_address), result.url))
        Toast.makeText(context, R.string.link_address_copied, Toast.LENGTH_SHORT).show()
    }

    fun sendToMpv(result: SearchResult) = sendPageUrlToMpv(context, result.url)

    fun markKey(result: SearchResult): String? = PageMarkers.keyFor(result.url)

    fun markedSlot(result: SearchResult): Int? = markedSlots[result.url]

    /** Dopisuje kolory już oznaczonych filmów do wyników (ten sam klucz co przy oznaczaniu miniatur). */
    fun refreshMarks() {
        val snapshot = results.map { it.url }
        scope.launch {
            val colors = withContext(Dispatchers.IO) {
                runCatching {
                    val keyByUrl = snapshot.mapNotNull { url -> PageMarkers.keyFor(url)?.let { url to it } }
                    val marked = SqliteVideoMarkerStore(context.applicationContext).markedColors(profile, keyByUrl.map { it.second }.toSet())
                    keyByUrl.mapNotNull { (url, key) -> marked[key]?.let { url to it } }.toMap()
                }.getOrDefault(emptyMap())
            }
            markedSlots = colors
        }
    }

    fun applyMark(result: SearchResult, slot: Int, tagIds: List<Long>) {
        val key = markKey(result) ?: run { Toast.makeText(context, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show(); return }
        val title = TitleRules.suggest(prefs, com.jhaiian.clint.browser.markers.MarkerScoring.hostOf(result.url), result.title)
        PageMarkers.apply(context, profile, key, result.url, true, slot, title, tagIds)
        markedSlots = markedSlots + (result.url to slot)
    }

    fun removeMark(result: SearchResult) {
        val key = markKey(result) ?: return
        PageMarkers.apply(context, profile, key, result.url, false, 0)
        markedSlots = markedSlots - result.url
    }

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
        searched = false
        progress = emptyMap()
    }

    fun toggleExpanded(url: String) {
        expanded = if (url in expanded) expanded - url else expanded + url
    }
}
