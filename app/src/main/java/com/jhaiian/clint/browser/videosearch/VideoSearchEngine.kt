package com.jhaiian.clint.browser.videosearch

import android.app.Activity
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.browser.webview.ClintWebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Stan jednej strony na pasku postępu. */
internal enum class SourceStatus { WAITING, LOADING, DONE, FAILED, TIMEOUT }

internal data class SourceProgress(val status: SourceStatus = SourceStatus.WAITING, val page: Int = 0, val pages: Int = 1, val found: Int = 0)

/**
 * Silnik wyszukiwania: dla każdej wybranej strony ładuje adres wyszukiwania w ukrytej karcie GeckoView
 * (osobna sesja, poza kartami użytkownika), czyta listę wyników skryptem `video_search_extract.js`
 * i zwraca dopasowane wyniki. Karty są sprzątane zaraz po zakończeniu, jednocześnie działa ograniczona liczba.
 *
 * Wszystko wykonuje się na wątku głównym (karta GeckoView tego wymaga); czekanie jest nieblokujące.
 */
internal class VideoSearchEngine(
    private val activity: Activity,
    private val host: ViewGroup,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope
) {
    private val extractScript: String by lazy {
        activity.assets.open("JavaScript/video_search_extract.js").bufferedReader().use { it.readText() }
    }
    private val live = LinkedHashSet<ClintWebView>()
    private var job: Job? = null
    private val retries = ArrayList<Job>()
    private var gate: Semaphore? = null

    val running: Boolean get() = job?.isActive == true || retries.any { it.isActive }

    fun cancel() {
        job?.cancel()
        job = null
        retries.forEach { it.cancel() }
        retries.clear()
        destroyAllNow()
    }

    /** Zwalnia wszystkie ukryte karty; wywołaj w onDestroy ekranu. */
    fun release() = cancel()

    /**
     * Uruchamia wyszukiwanie. [onProgress] i [onBatch] wołane są na wątku głównym; [onBatch] dostaje wyniki jednej
     * strony (już dopasowane i ograniczone limitem), więc lista na ekranie rośnie na bieżąco.
     */
    fun search(
        query: String,
        sources: List<SearchSource>,
        onProgress: (String, SourceProgress) -> Unit,
        onBatch: (List<SearchResult>) -> Unit,
        onFinished: () -> Unit
    ) {
        cancel()
        val pages = VideoSearchPrefs.pages(prefs)
        val limit = VideoSearchPrefs.limit(prefs)
        val threshold = VideoSearchMatcher.threshold(VideoSearchPrefs.sensitivity(prefs))
        val gate = Semaphore(VideoSearchPrefs.parallel(prefs))
        this.gate = gate
        sources.forEach { onProgress(it.id, SourceProgress(SourceStatus.WAITING, 0, pages)) }
        job = scope.launch {
            try {
                sources.map { source ->
                    async {
                        gate.withPermit { runSource(source, query, pages, limit, threshold, onProgress, onBatch) }
                    }
                }.awaitAll()
            } finally {
                // Karty pojedynczych stron sprzątają się same; tu tylko zabezpieczenie, o ile nie trwa ponowienie.
                withContext(NonCancellable) { if (retries.none { it.isActive }) destroyAllNow() }
            }
            onFinished()
        }
    }

    /**
     * Ponawia jedną stronę (po błędzie lub braku odpowiedzi) bez ruszania pozostałych. Wyniki mogą się powtórzyć z poprzednią
     * próbą, dlatego odbiorca [onBatch] odrzuca duplikaty adresów.
     */
    fun retry(
        query: String,
        source: SearchSource,
        onProgress: (String, SourceProgress) -> Unit,
        onBatch: (List<SearchResult>) -> Unit,
        onFinished: () -> Unit
    ) {
        val pages = VideoSearchPrefs.pages(prefs)
        val limit = VideoSearchPrefs.limit(prefs)
        val threshold = VideoSearchMatcher.threshold(VideoSearchPrefs.sensitivity(prefs))
        val gate = gate ?: Semaphore(VideoSearchPrefs.parallel(prefs)).also { gate = it }
        onProgress(source.id, SourceProgress(SourceStatus.WAITING, 0, pages))
        retries.removeAll { !it.isActive }
        retries.add(scope.launch {
            try {
                gate.withPermit { runSource(source, query, pages, limit, threshold, onProgress, onBatch) }
            } finally {
                withContext(NonCancellable) { if (job?.isActive != true && retries.count { it.isActive } <= 1) destroyAllNow() }
            }
            onFinished()
        })
    }

    private suspend fun runSource(
        source: SearchSource, query: String, pages: Int, limit: Int, threshold: Float,
        onProgress: (String, SourceProgress) -> Unit, onBatch: (List<SearchResult>) -> Unit
    ) {
        var view: ClintWebView? = null
        var found = 0
        val seen = HashSet<String>()
        try {
            val active = createView()
            view = active
            var url: String? = source.urlFor(query, 1)
            var page = 1
            var timedOut = false
            while (url != null && page <= pages && found < limit) {
                onProgress(source.id, SourceProgress(SourceStatus.LOADING, page, pages, found))
                val data = loadAndExtract(active, url)
                if (data == null) { timedOut = true; break }
                val items = data.optJSONArray("items")
                val batch = ArrayList<SearchResult>()
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val itemUrl = o.optString("u")
                        val title = o.optString("t")
                        if (itemUrl.isEmpty() || title.isEmpty() || !seen.add(itemUrl)) continue
                        var score = VideoSearchMatcher.score(query, title)
                        // Boczne listy (polecane, podobne) są mniej wiarygodne niż główna lista wyników strony.
                        if (o.optInt("g") > 0) score -= 0.15f * o.optInt("g").coerceAtMost(2)
                        if (score < threshold) continue
                        batch.add(SearchResult(itemUrl, title, o.optString("i"), o.optInt("d"), source.id, source.name, score.coerceIn(0f, 1f)))
                    }
                }
                val room = limit - found
                val accepted = batch.sortedByDescending { it.score }.take(room)
                found += accepted.size
                if (accepted.isNotEmpty()) onBatch(accepted)
                page++
                url = when {
                    page > pages || found >= limit -> null
                    source.hasPagePlaceholder -> source.urlFor(query, page)
                    else -> data.optString("next").takeIf { it.startsWith("http") }
                }
            }
            onProgress(source.id, SourceProgress(if (timedOut && found == 0) SourceStatus.TIMEOUT else SourceStatus.DONE, page.coerceAtMost(pages), pages, found))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onProgress(source.id, SourceProgress(SourceStatus.FAILED, 0, pages, found))
        } finally {
            view?.let { destroyView(it) }
        }
    }

    /**
     * Ładuje [url] i odpytuje stronę co sekundę, aż lista wyników przestanie się zmieniać (strona gotowa i dwa
     * kolejne odczyty tej samej liczby wyników) albo minie czas. Zwraca ostatni odczyt albo null, gdy nic się nie wczytało.
     */
    private suspend fun loadAndExtract(view: ClintWebView, url: String): JSONObject? {
        view.loadUrl(url)
        var last: JSONObject? = null
        var stable = 0
        var elapsed = 0L
        delay(1200)
        elapsed += 1200
        while (elapsed < PAGE_TIMEOUT_MS) {
            val data = evaluate(view)
            val loc = data?.optString("url").orEmpty()
            if (data != null && loc.startsWith("http")) {
                val count = data.optJSONArray("items")?.length() ?: 0
                val ready = data.optString("rs") == "complete"
                stable = if (last != null && ready && (last.optJSONArray("items")?.length() ?: 0) == count) stable + 1 else 0
                last = data
                // Pusta lista kończy się po ustabilizowaniu dłużej (strony ładujące wyniki skryptem), niepusta po dwóch odczytach.
                if (ready && count > 0 && stable >= 1) return data
                if (ready && count == 0 && stable >= 4) return data
            }
            delay(POLL_MS)
            elapsed += POLL_MS
        }
        return last
    }

    private suspend fun evaluate(view: ClintWebView): JSONObject? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        view.evaluateJavascript(extractScript) { raw ->
            val parsed = runCatching { if (raw.isNullOrEmpty() || raw == "null") null else JSONObject(raw) }.getOrNull()
            if (cont.isActive) cont.resumeWith(Result.success(parsed))
        }
    }

    private fun createView(): ClintWebView {
        ClintGecko.init(activity)
        val view = ClintWebView(activity)
        view.settings.javaScriptEnabled = prefs.getBoolean("javascript_enabled", true)
        view.settings.userAgentString = ClintGecko.defaultUserAgent()
        view.webViewClient = ClintWebViewClient(prefs = prefs, getTabId = { "video_search" })
        // Bez klienta okien: nowe okna i wyskakujące strony są odrzucane, ukryta karta nic nie otwiera.
        view.webChromeClient = null
        // Karta musi mieć rozmiar ekranu, żeby strona ułożyła się jak na telefonie; dotyk jej nie dociera ([HiddenHost]).
        val metrics = activity.resources.displayMetrics
        host.addView(view, FrameLayout.LayoutParams(metrics.widthPixels, metrics.heightPixels))
        live.add(view)
        return view
    }

    private fun destroyView(view: ClintWebView) {
        if (!live.remove(view)) return
        runCatching { host.removeView(view) }
        runCatching { view.destroy() }
    }

    private fun destroyAllNow() {
        live.toList().forEach { destroyView(it) }
    }

    companion object {
        private const val PAGE_TIMEOUT_MS = 25_000L
        private const val POLL_MS = 1_000L
    }
}

/**
 * Kontener ukrytych kart: leży pod interfejsem, zasłonięty, i nie przepuszcza dotyku do kart, więc strona
 * wyszukiwania nie może zostać przypadkiem kliknięta.
 */
internal class HiddenHost(activity: Activity) : FrameLayout(activity) {
    init {
        isClickable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent?): Boolean = true
    override fun onTouchEvent(event: android.view.MotionEvent?): Boolean = false
}
