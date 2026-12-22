package com.jhaiian.clint.browser.videosearch

import android.app.Activity
import android.content.SharedPreferences
import android.os.SystemClock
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

/**
 * Postęp jednej strony: [page] z [pages], [found] wyników łącznie, [added] wyników z ostatniej strony wyników,
 * [mode] wykryty lub wybrany sposób przechodzenia dalej, [reason] powód zatrzymania.
 */
internal data class SourceProgress(
    val status: SourceStatus = SourceStatus.WAITING,
    val page: Int = 0,
    val pages: Int = 1,
    val found: Int = 0,
    val added: Int = 0,
    val mode: PagingMode? = null,
    val reason: StopReason = StopReason.NONE,
    /** Koniec przerwy (ms), gdy [reason] to [StopReason.PAUSED]. */
    val resumeAt: Long = 0L
) {
    /** Strona wymaga ruchu użytkownika: przyciski „Ponów” i „Otwórz stronę”. */
    val needsAttention: Boolean get() = status == SourceStatus.FAILED || status == SourceStatus.TIMEOUT || (status == SourceStatus.DONE && reason.needsAttention)
}

/** Wynik jednej strony wyników: ile nowych pozycji przybyło ([fresh]) i ile z nich pasuje do wyszukiwania ([accepted]). */
internal data class PageReport(val page: Int, val mode: PagingMode?, val fresh: Int, val accepted: Int)

/** Anonimowa strona testowa: treść pliku, liczba filmów i czy anonimizacja nie zmieniła wyniku odczytu. */
internal class PageSample(val json: String, val items: Int, val faithful: Boolean)

/** Odbiorca zdarzeń silnika; wszystko wołane na wątku głównym. */
internal class SearchListener(
    val onProgress: (String, SourceProgress) -> Unit,
    val onBatch: (List<SearchResult>) -> Unit,
    val onFinished: () -> Unit,
    val onPage: (String, PageReport) -> Unit = { _, _ -> },
    val onLog: (String, String) -> Unit = { _, _ -> }
)

/**
 * Stan czytania jednej strony w bieżącym wyszukiwaniu; zostaje po zakończeniu, żeby „Załaduj więcej” mogło dociągnąć
 * kolejną stronę wyników od miejsca, w którym skończono.
 */
private class SourceCursor(val source: SearchSource, val query: String) {
    /** Klucze ([PagePatterns.canonical]) wszystkich już widzianych pozycji i odwiedzonych adresów. */
    val seen = HashSet<String>()
    val visited = HashSet<String>()
    var page = 0
    var found = 0
    /** Ile filmów z głównej listy strony już widziano, także odrzuconych: numer miejsca następnego. */
    var position = 0
    var mode: PagingMode? = null
    var pattern: PagePattern? = null
    /** Wzorzec pochodzi tylko z pamięci (bez paginacji na stronie): sprawdzamy go jak zgadnięty. */
    var patternUnverified = false
    var firstUrl = ""
    var goodUrl = ""
    /** Liczba kliknięć „Pokaż więcej” albo przewinięć wykonanych na pierwszej stronie (do odtworzenia przy dociąganiu). */
    var actions = 0
    var lastData: JSONObject? = null
    var lastAdded = 0
    /** Karta pokazuje inną stronę niż [goodUrl] (kolejne strony pobrane w tle): przed klikaniem/przewijaniem wracamy na [goodUrl]. */
    var viewStale = false
    /** Odsiane w ostatnim odczycie pozycje niebędące filmami (reklamy, działy, obce domeny). */
    var lastJunk = 0
    /** Liczba kafelków na 1. stronie (do rozpoznania krótszej, ostatniej strony). */
    var firstItems = 0
    /** Kod HTTP ostatniego pobrania w tle (0, gdy nie doszło do odpowiedzi). */
    var lastCode = 0
    /** Odmowa z ostatniego pobrania w tle: wyzwanie dla przeglądarki i nagłówek `Retry-After`. */
    var lastChallenge = false
    var lastRetryAfter = ""
    var reason = StopReason.NONE
    val exhausted: Boolean get() = reason == StopReason.NO_NEW || reason == StopReason.NO_PAGINATION || reason == StopReason.END ||
        reason == StopReason.ERROR || reason == StopReason.NO_RESULTS || reason.needsAttention
}

/**
 * Silnik wyszukiwania: dla każdej wybranej strony ładuje adres wyszukiwania w ukrytej karcie GeckoView
 * (osobna sesja, poza kartami użytkownika), czyta listę wyników skryptem `video_search_extract.js`
 * i zwraca dopasowane wyniki. Kolejne strony wyników: link „Następna”, wzorzec adresu, przycisk „Pokaż więcej”
 * albo przewijanie (tryb wybrany przy stronie albo wykryty automatycznie i zapamiętany). Karty są sprzątane zaraz
 * po zakończeniu, jednocześnie działa ograniczona liczba.
 *
 * Wszystko wykonuje się na wątku głównym (karta GeckoView tego wymaga); czekanie jest nieblokujące.
 */
internal class VideoSearchEngine(
    private val activity: Activity,
    private val host: ViewGroup,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope
) {
    private val extractScript: String by lazy { asset("JavaScript/video_search_extract.js") }
    private val actionsScript: String by lazy { asset("JavaScript/video_search_actions.js") }
    private val sampleScript: String by lazy { asset("JavaScript/video_search_sample.js") }
    private val live = LinkedHashSet<ClintWebView>()
    private val runs = ArrayList<Job>()
    private var gate: Semaphore? = null
    private val cursors = LinkedHashMap<String, SourceCursor>()
    /** Ostatni stan wczytywania karty (do logu, gdy minął czas). */
    private val navDiag = HashMap<ClintWebView, String>()
    private val fetchPrefix: String by lazy { extractScript.trim().removeSuffix(";") }

    val running: Boolean get() = runs.any { it.isActive }

    private fun asset(path: String) = activity.assets.open(path).bufferedReader().use { it.readText() }

    fun cancel() {
        runs.forEach { it.cancel() }
        runs.clear()
        destroyAllNow()
    }

    /** Zwalnia wszystkie ukryte karty; wywołaj w onDestroy ekranu. */
    fun release() = cancel()

    /** Czy któraś strona z ostatniego wyszukiwania ma jeszcze kolejne strony wyników do dociągnięcia. */
    fun hasMore(): Boolean = cursors.values.any { !it.exhausted && it.page > 0 }

    /**
     * Uruchamia wyszukiwanie. Zdarzenia [listener] przychodzą na wątku głównym; onBatch dostaje wyniki jednej
     * strony wyników (już dopasowane i ograniczone limitem), więc lista na ekranie rośnie na bieżąco.
     */
    fun search(query: String, sources: List<SearchSource>, listener: SearchListener) {
        cancel()
        cursors.clear()
        val pages = VideoSearchPrefs.pages(prefs)
        val limit = VideoSearchPrefs.limit(prefs)
        val gate = Semaphore(VideoSearchPrefs.parallel(prefs)).also { gate = it }
        sources.forEach { listener.onProgress(it.id, SourceProgress(SourceStatus.WAITING, 0, pages)) }
        val now = System.currentTimeMillis()
        val list = sources.map { SourceCursor(it, query).also { c -> cursors[it.id] = c } }.filter { c ->
            // Strona w przerwie po odmowie: nie pytamy jej sami, „Ponów” omija przerwę.
            val pause = VideoSearchPrefs.cooldown(prefs, c.source.id)?.takeIf { Cooldowns.active(it, now) } ?: return@filter true
            c.reason = StopReason.PAUSED
            log(c, listener, "skipped, paused for ${(pause.until - now) / 1000}s")
            listener.onProgress(c.source.id, SourceProgress(SourceStatus.DONE, 0, pages, reason = StopReason.PAUSED, resumeAt = pause.until))
            false
        }
        launchRun(listener) {
            list.map { c -> async { gate.withPermit { readSource(c, pages, limit, threshold(), listener) } } }.awaitAll()
        }
    }

    /**
     * Dociąga po jednej kolejnej stronie wyników z każdej strony, która jeszcze je ma („Załaduj więcej” na końcu listy).
     * Zwraca false, gdy nie ma czego dociągać.
     */
    fun loadMore(listener: SearchListener): Boolean {
        val open = cursors.values.filter { !it.exhausted && it.page > 0 }
        if (open.isEmpty() || running) return false
        val limit = VideoSearchPrefs.limit(prefs)
        val gate = gate ?: Semaphore(VideoSearchPrefs.parallel(prefs)).also { gate = it }
        open.forEach { listener.onProgress(it.source.id, SourceProgress(SourceStatus.WAITING, it.page, it.page + 1, it.found)) }
        launchRun(listener) {
            open.map { c -> async { gate.withPermit { readSource(c, c.page + 1, if (limit == Int.MAX_VALUE) limit else c.found + limit, threshold(), listener) } } }.awaitAll()
        }
        return true
    }

    /**
     * Ponawia jedną stronę (po błędzie lub braku odpowiedzi) bez ruszania pozostałych. Wyniki mogą się powtórzyć z poprzednią
     * próbą, dlatego odbiorca onBatch odrzuca duplikaty adresów.
     */
    fun retry(query: String, source: SearchSource, listener: SearchListener) {
        val pages = VideoSearchPrefs.pages(prefs)
        val limit = VideoSearchPrefs.limit(prefs)
        val gate = gate ?: Semaphore(VideoSearchPrefs.parallel(prefs)).also { gate = it }
        listener.onProgress(source.id, SourceProgress(SourceStatus.WAITING, 0, pages))
        val c = SourceCursor(source, query).also { cursors[source.id] = it }
        launchRun(listener) { gate.withPermit { readSource(c, pages, limit, threshold(), listener) } }
    }

    /**
     * Test jednej strony (ustawienia, przycisk „Testuj”): czyta [pages] stron wyników bez filtra trafności i limitu,
     * raportując przez onPage, ile nowych wyników dała każda strona i jakim sposobem do niej doszedł.
     */
    fun test(source: SearchSource, query: String, pages: Int, listener: SearchListener) {
        cancel()
        val c = SourceCursor(source, query)
        launchRun(listener) { readSource(c, pages, Int.MAX_VALUE, Float.NEGATIVE_INFINITY, listener) }
    }

    /**
     * Anonimowa kopia 1. strony wyników do testów wykrywania (`tests/video-search/pages`): budowa strony bez tytułów, domen
     * i numerów filmów oraz wynik, jaki daje na niej obecny odczyt. [onDone] dostaje null, gdy strona się nie wczytała.
     */
    fun sample(source: SearchSource, query: String, onDone: (PageSample?) -> Unit) {
        cancel()
        val c = SourceCursor(source, query)
        var result: PageSample? = null
        val listener = SearchListener(onProgress = { _, _ -> }, onBatch = {}, onFinished = { onDone(result) })
        launchRun(listener) {
            val v = createView(c)
            try {
                val live = navigate(v, source.urlFor(query, 1), null)?.let { prepare(v, c, listener, it) }
                if (live != null) result = takeSample(v, live)
            } finally {
                destroyView(v)
            }
        }
    }

    private suspend fun takeSample(v: ClintWebView, live: JSONObject): PageSample? {
        val made = evaluate(v, "window.__bgvsArg='';\n$sampleScript")?.takeIf { it.optBoolean("ok") } ?: return null
        val copy = evaluate(v, fetchReadScript("sample"))?.takeIf { it.has("items") } ?: return null
        val expected = sampleSummary(copy)
        val same = sampleSummary(live).let { l -> listOf("items", "thumbs", "durations", "side", "cur").all { l.opt(it) == expected.opt(it) } }
        // „more” zależy od wyglądu strony, którego dokument w tle nie ma, więc bierzemy je z otwartej strony.
        expected.put("more", live.optString("more"))
        val json = JSONObject().put("schema", 1).put("app", com.jhaiian.clint.BuildConfig.VERSION_NAME).put("url", made.optString("url"))
            .put("html", made.optString("html")).put("expected", expected)
        return PageSample(json.toString(1), expected.optInt("items"), same)
    }

    private fun sampleSummary(r: JSONObject): JSONObject {
        val items = r.optJSONArray("items")
        val list = (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
        return JSONObject().put("items", list.size).put("thumbs", list.count { it.optString("i").isNotEmpty() }).put("durations", list.count { it.optInt("d") > 0 })
            .put("side", list.count { it.optInt("g") > 0 }).put("next", r.optString("next")).put("pager", r.optJSONArray("pl")?.length() ?: 0)
            .put("cur", r.optInt("cur")).put("wp", r.optBoolean("wp"))
    }

    private fun threshold() = VideoSearchMatcher.threshold(VideoSearchPrefs.sensitivity(prefs))

    private fun launchRun(listener: SearchListener, block: suspend CoroutineScope.() -> Unit) {
        runs.removeAll { !it.isActive }
        runs.add(scope.launch {
            try {
                block()
            } finally {
                // Karty pojedynczych stron sprzątają się same; tu tylko zabezpieczenie, o ile nie trwa inny przebieg.
                withContext(NonCancellable) { if (runs.count { it.isActive } <= 1) destroyAllNow() }
            }
            listener.onFinished()
        })
    }

    private fun log(c: SourceCursor, listener: SearchListener, text: String) = listener.onLog(c.source.id, text)

    private fun progress(c: SourceCursor, listener: SearchListener, status: SourceStatus, page: Int, pages: Int) {
        listener.onProgress(
            c.source.id,
            SourceProgress(status, page, pages, c.found, c.lastAdded, c.mode ?: c.source.mode.takeIf { it != PagingMode.AUTO }, c.reason)
        )
    }

    /** Czyta strony wyników od [SourceCursor.page] + 1 do [target], dopóki wyników jest mniej niż [limitTotal]. */
    private suspend fun readSource(c: SourceCursor, target: Int, limitTotal: Int, threshold: Float, listener: SearchListener) {
        var view: ClintWebView? = null
        c.reason = StopReason.NONE
        try {
            val v = createView(c)
            view = v
            // Limit czasu liczy się od ostatniej udanej strony, a całość ma stały sufit, także przy stronach „bez limitu”.
            val started = SystemClock.elapsedRealtime()
            var deadline = started + SOURCE_STALL_MS
            if (c.page == 0) {
                progress(c, listener, SourceStatus.LOADING, 1, target)
                val url = c.source.urlFor(c.query, 1)
                c.firstUrl = url
                log(c, listener, "p1 load $url")
                var loaded = navigate(v, url, null)
                if (loaded == null) {
                    log(c, listener, "p1 timeout ${navDiag[v].orEmpty()}, retry")
                    delay(retryDelay())
                    loaded = navigate(v, url, null)
                }
                if (loaded == null) {
                    c.reason = StopReason.TIMEOUT
                    log(c, listener, "p1 timeout ${navDiag[v].orEmpty()}")
                    listener.onProgress(c.source.id, SourceProgress(SourceStatus.TIMEOUT, 1, target, 0, 0, null, StopReason.TIMEOUT))
                    return
                }
                val data = withImagesIfNeeded(v, c, listener, url, prepare(v, c, listener, loaded))
                c.visited += PagePatterns.canonical(url)
                c.visited += PagePatterns.canonical(data.optString("url"))
                val (fresh, accepted) = take(c, data, threshold, limitTotal, listener)
                if (accepted > 0) VideoSearchPrefs.saveCooldown(prefs, c.source.id, null)
                c.page = 1
                c.goodUrl = data.optString("url").ifEmpty { url }
                c.lastData = data
                c.lastAdded = accepted
                c.firstItems = data.optJSONArray("items")?.length() ?: 0
                log(c, listener, "p1 items=${data.optJSONArray("items")?.length() ?: 0} new=$fresh match=$accepted junk=${c.lastJunk} next=${data.optString("next").ifEmpty { "-" }} pager=${data.optJSONArray("pl")?.length() ?: 0} more='${data.optString("more")}'")
                describe(v, c, listener, data)
                listener.onPage(c.source.id, PageReport(1, null, fresh, accepted))
                if (accepted == 0) {
                    val reason = explain(v, c, listener, data, fresh)
                    // Nierozpoznaną listę może jeszcze pokazać przewinięcie albo przycisk; w pozostałych przypadkach dalej nic nie ma.
                    if (reason != StopReason.UNKNOWN_LAYOUT) c.reason = reason
                }
            } else if (!restore(v, c, listener)) {
                c.reason = StopReason.TIMEOUT
                progress(c, listener, SourceStatus.DONE, c.page, target)
                return
            }
            while (c.reason == StopReason.NONE) {
                if (c.found >= limitTotal) { c.reason = StopReason.LIMIT; break }
                if (c.page >= target) { c.reason = StopReason.PAGES; break }
                if (SystemClock.elapsedRealtime() > deadline) { c.reason = StopReason.TIMEOUT; break }
                val next = c.page + 1
                progress(c, listener, SourceStatus.LOADING, next, target)
                if (!advance(v, c, next, threshold, limitTotal, listener, deadline)) break
                c.page = next
                deadline = minOf(SystemClock.elapsedRealtime() + SOURCE_STALL_MS, started + SOURCE_MAX_MS)
            }
            if (c.found == 0 && c.page <= 1 && (c.reason == StopReason.NO_NEW || c.reason == StopReason.NO_PAGINATION)) c.reason = StopReason.UNKNOWN_LAYOUT
            log(c, listener, "stop ${c.reason} pages=${c.page} found=${c.found} mode=${c.mode ?: "-"} ms=${SystemClock.elapsedRealtime() - started}")
            progress(c, listener, SourceStatus.DONE, c.page.coerceAtLeast(1), target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            c.reason = StopReason.ERROR
            log(c, listener, "error ${e.javaClass.simpleName}: ${e.message?.take(120)}")
            listener.onProgress(c.source.id, SourceProgress(SourceStatus.FAILED, c.page, target, c.found, 0, c.mode, StopReason.ERROR))
        } finally {
            view?.let { destroyView(it) }
        }
    }

    /**
     * Część stron podstawia adres miniatury dopiero po wczytaniu obrazka, a po błędzie wstawia wspólną zaślepkę. Gdy bez
     * obrazków lista jest pusta albo brakuje w niej miniatur ([LightPage.suspicious]), wczytuje stronę jeszcze raz w całości
     * i zapamiętuje, czy to pomogło, więc podwójne wczytanie zdarza się raz na stronę.
     */
    private suspend fun withImagesIfNeeded(v: ClintWebView, c: SourceCursor, listener: SearchListener, url: String, light: JSONObject): JSONObject {
        if (!v.skipHeavyContent || VideoSearchPrefs.needsImages(prefs, c.source.id) != null) return light
        val before = LightPage.quality(images(light))
        if (!LightPage.suspicious(before)) return light
        val response = v.pageResponse
        if (response != null && (response.challenge || response.code >= 400)) return light
        if (before.items == 0 && act(v, "gate")?.let { it.optString("gate").isNotEmpty() || it.optBoolean("none") } == true) return light
        ClintGecko.setSkipHeavyContent(v, false)
        val full = navigate(v, url, light)?.let { prepare(v, c, listener, it) }
        val after = full?.let { LightPage.quality(images(it)) }
        // Drugie wczytanie zawiodło: karta nie stoi już na dobrej stronie i przed klikaniem trzeba na nią wrócić.
        if (full == null) c.viewStale = true
        val helped = after != null && LightPage.better(after, before)
        log(c, listener, "p1 without images: items=${before.items} thumbs=${before.thumbs}, with images: items=${after?.items ?: -1} thumbs=${after?.thumbs ?: -1} needsImages=$helped")
        if (after != null && after.items > 0) VideoSearchPrefs.saveNeedsImages(prefs, c.source.id, helped)
        if (!helped) ClintGecko.setSkipHeavyContent(v, true)
        return full?.takeIf { helped || before.items == 0 } ?: light
    }

    private fun images(data: JSONObject): List<String> =
        data.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.optString("i") } }.orEmpty()

    /** Dlaczego 1. strona nie dała żadnego pasującego filmu ([PageDiagnosis]). */
    private suspend fun explain(v: ClintWebView, c: SourceCursor, listener: SearchListener, data: JSONObject, fresh: Int): StopReason {
        val gate = act(v, "gate")
        val response = v.pageResponse
        val facts = PageFacts(
            code = response?.code ?: data.optInt("code"), challenge = response?.challenge == true, title = data.optString("title"), query = c.query,
            items = fresh, gate = gate?.optString("gate").orEmpty(), noResults = gate?.optBoolean("none") == true
        )
        val reason = PageDiagnosis.explain(facts)
        if (reason == StopReason.BLOCKED || reason == StopReason.SITE_ERROR) pause(c, listener, facts.code, facts.challenge, response?.retryAfter.orEmpty())
        log(c, listener, "p1 no matches: $reason http=${facts.code} challenge=${facts.challenge} gate=${facts.gate.ifEmpty { "-" }} noResults=${facts.noResults} text=${gate?.optInt("text") ?: -1}")
        return reason
    }

    /** Zapisuje przerwę po odmowie strony, żeby kolejne wyszukiwania jej nie męczyły ([Cooldowns]). */
    private fun pause(c: SourceCursor, listener: SearchListener, code: Int, challenge: Boolean, retryAfter: String) {
        val now = System.currentTimeMillis()
        val next = Cooldowns.next(VideoSearchPrefs.cooldown(prefs, c.source.id), code, challenge, retryAfter, now) ?: return
        VideoSearchPrefs.saveCooldown(prefs, c.source.id, next)
        log(c, listener, "pause ${(next.until - now) / 1000}s level=${next.level} http=$code retryAfter=${retryAfter.isNotEmpty()}")
    }

    /** Dociąganie: odtwarza dokument, na którym skończono (ostatnia strona albo pierwsza z powtórzonymi doładowaniami). */
    private suspend fun restore(v: ClintWebView, c: SourceCursor, listener: SearchListener): Boolean {
        val inPage = c.mode == PagingMode.BUTTON || c.mode == PagingMode.SCROLL
        val url = if (inPage) c.firstUrl else c.goodUrl
        log(c, listener, "resume ${c.mode ?: "-"} from $url actions=${c.actions}")
        var data = navigate(v, url, null)?.let { prepare(v, c, listener, it) } ?: return false
        if (inPage) {
            repeat(c.actions) {
                val grown = if (c.mode == PagingMode.BUTTON) clickMore(v, data, it + 2) else scrollMore(v, data)
                data = grown ?: return@repeat
            }
        }
        c.lastData = data
        return true
    }

    /**
     * Przechodzi do strony wyników [next]. Próbuje kolejnych sposobów (ręcznie wybrany, wykryty w tym wyszukiwaniu,
     * zapamiętany, potem pozostałe w kolejności automatu); pierwszy, który dał nowe pozycje, wygrywa.
     * Zwraca false, gdy dalej nie da się przejść (powód w [SourceCursor.reason]).
     */
    private suspend fun advance(
        v: ClintWebView, c: SourceCursor, next: Int, threshold: Float, limitTotal: Int, listener: SearchListener, deadline: Long
    ): Boolean {
        val good = c.lastData ?: return false.also { c.reason = StopReason.ERROR }
        // Ostatnia strona: po linku „Dalej” doszliśmy do strony z paginacją, ale bez „Dalej” i z wyraźnie mniejszą liczbą
        // kafelków. Bloki doładowywane (KVS get_block) pomijamy, bo ich fragmenty mają mniej kafelków niż cała strona.
        val goodItems = good.optJSONArray("items")?.length() ?: 0
        if (next > 2 && c.mode == PagingMode.NEXT && !good.optString("next").startsWith("http") && (good.optJSONArray("pl")?.length() ?: 0) > 0 &&
            !good.optString("url").contains("function=get_block") && goodItems * 4 < c.firstItems * 3) {
            log(c, listener, "p$next last page (no next, items=$goodItems of ${c.firstItems}), end")
            c.reason = StopReason.END
            return false
        }
        val learned = VideoSearchPrefs.learnedPaging(prefs, c.source.id)
        val base = if (c.source.hasPagePlaceholder) listOf(PagingMode.URL, PagingMode.NEXT, PagingMode.BUTTON, PagingMode.SCROLL) else PagingMode.AUTO_ORDER
        val order = when {
            c.source.mode != PagingMode.AUTO -> listOf(c.source.mode)
            // Wybrany wcześniej sposób najpierw, a gdy przestanie działać, pozostałe jako zapas.
            c.mode != null -> listOf(c.mode!!) + (base - c.mode!!)
            learned != null -> listOf(learned.mode) + (base - learned.mode)
            else -> base
        }
        var applicable = false
        var current = good
        var dirty = false
        // Bez paginacji na stronie tryb URL sprawdza kolejno zgadywane wzorce adresu (tylko przy przejściu na 2. stronę).
        val known = if (PagingMode.URL in order) patternFor(c, good, learned) else null
        val guesses = if (known == null && next == 2 && PagingMode.URL in order && c.source.mode == PagingMode.AUTO)
            PagePatterns.guesses(good.optString("url"), good.optJSONArray("items")?.length() ?: 0, good.optBoolean("wp")).take(MAX_GUESSES) else emptyList()
        val steps: List<Pair<PagingMode, PagePattern?>> = order.flatMap { m ->
            if (m == PagingMode.URL && known == null && guesses.isNotEmpty()) guesses.map { m to it } else listOf(m to known)
        }
        var diagnosed = false
        var missingPages = 0
        for ((mode, stepPattern) in steps) {
            if (SystemClock.elapsedRealtime() > deadline) { c.reason = StopReason.TIMEOUT; return false }
            val navigation = mode == PagingMode.NEXT || mode == PagingMode.URL
            if (!navigation && (dirty || c.viewStale)) {
                // Poprzednia próba przeszła na inny adres albo strony szły w tle: wracamy kartą na ostatnią dobrą stronę.
                current = navigate(v, c.goodUrl, current)?.let { prepare(v, c, listener, it) } ?: continue
                dirty = false
                c.viewStale = false
            }
            val target: String? = when (mode) {
                PagingMode.NEXT -> good.optString("next").takeIf { it.startsWith("http") }
                PagingMode.URL -> stepPattern?.urlFor(next, c.query)
                else -> null
            }
            if (navigation && (target == null || PagePatterns.canonical(target) in c.visited)) {
                log(c, listener, "p$next $mode n/a")
                continue
            }
            var fetched = false
            val attempt: JSONObject? = when (mode) {
                PagingMode.NEXT, PagingMode.URL -> {
                    applicable = true
                    c.visited += PagePatterns.canonical(target!!)
                    val guess = known == null && stepPattern != null
                    log(c, listener, "p$next $mode${if (guess) " guess" else ""} load $target")
                    val loaded = loadPage(v, c, listener, target, current, "p$next", retry = !guess)
                    fetched = loaded.second
                    if (!fetched) dirty = true
                    loaded.first
                }
                PagingMode.BUTTON -> clickMore(v, current, next, c, listener)?.also { applicable = true }
                PagingMode.SCROLL -> { applicable = true; scrollMore(v, current) }
                PagingMode.AUTO -> null
            }
            if (attempt == null) {
                if (navigation && (c.lastCode == 429 || c.lastChallenge)) {
                    pause(c, listener, c.lastCode, c.lastChallenge, c.lastRetryAfter)
                    log(c, listener, "p$next $mode refused http=${c.lastCode} challenge=${c.lastChallenge}, end")
                    c.reason = StopReason.BLOCKED
                    return false
                }
                if (navigation && (c.lastCode == 404 || c.lastCode == 410)) {
                    // Serwer mówi „nie ma takiej strony”: przy zgadywanym adresie próbujemy dalej, przy znanym to koniec wyników.
                    if (known == null && stepPattern != null) {
                        log(c, listener, "p$next $mode guess http ${c.lastCode}")
                        // WordPress: 404 pod oboma jego adresami stron to brak kolejnej strony, o ile nie ma przycisku „Pokaż więcej”.
                        if (good.optBoolean("wp") && PagePatterns.isWordPressPage(stepPattern) && ++missingPages >= 2 && good.optString("more").isEmpty()) {
                            log(c, listener, "p$next WordPress has no next page, end")
                            c.reason = StopReason.END
                            return false
                        }
                        continue
                    }
                    log(c, listener, "p$next $mode http ${c.lastCode}, end")
                    c.reason = StopReason.END
                    return false
                }
                if (mode == PagingMode.BUTTON) log(c, listener, "p$next $mode no button or no change")
                else if (mode == PagingMode.SCROLL) log(c, listener, "p$next $mode no change")
                if (mode == PagingMode.SCROLL && !diagnosed) { diagnosed = true; diagnose(v, c, listener, next) }
                continue
            }
            if (!fetched) current = attempt
            val unverified = known == null || (c.patternUnverified && next == 2)
            if (mode == PagingMode.URL && unverified && stepPattern != null && !verifyGuess(v, c, listener, stepPattern, next, attempt)) continue
            val (fresh, accepted) = take(c, attempt, threshold, limitTotal, listener)
            log(c, listener, "p$next $mode${if (fetched) " bg" else ""} items=${attempt.optJSONArray("items")?.length() ?: 0} new=$fresh match=$accepted junk=${c.lastJunk}")
            if (fresh == 0) continue
            if (accepted == 0) {
                // Same nowe, ale żaden nie pasuje: strona podsuwa inne filmy zamiast wyników (koniec wyników albo zły wzorzec).
                if (mode == PagingMode.URL && known == null && stepPattern != null) { log(c, listener, "p$next URL guess no matches"); continue }
                log(c, listener, "p$next $mode no matches, end")
                c.reason = StopReason.END
                return false
            }
            if (mode == PagingMode.URL && known == null && stepPattern != null) c.pattern = stepPattern
            if (navigation) {
                c.viewStale = fetched || (mode == PagingMode.URL && unverified)
                c.goodUrl = attempt.optString("url").ifEmpty { target!! }
                c.visited += PagePatterns.canonical(c.goodUrl)
            } else {
                c.actions++
            }
            c.lastData = attempt
            c.lastAdded = accepted
            if (c.mode == null) {
                c.mode = mode
                remember(c, mode, learned)
            }
            listener.onPage(c.source.id, PageReport(next, mode, fresh, accepted))
            return true
        }
        c.reason = if (applicable) StopReason.NO_NEW else StopReason.NO_PAGINATION
        return false
    }

    /**
     * Wczytuje stronę wyników [url]: najpierw w tle wewnątrz bieżącej strony ([fetchPage], bez przeładowania karty i bez
     * obrazków), a gdy to nic nie da (strona renderowana skryptem, blokada), pełnym wczytaniem karty. Przy [retry] pełne
     * wczytanie, które minęło czas, jest ponawiane raz. Zwraca (odczyt, czy przez pobranie w tle).
     */
    private suspend fun loadPage(
        v: ClintWebView, c: SourceCursor, listener: SearchListener, url: String, previous: JSONObject?, label: String, retry: Boolean
    ): Pair<JSONObject?, Boolean> {
        c.lastCode = 0
        c.lastChallenge = false
        c.lastRetryAfter = ""
        fetchPage(v, c, listener, url, label)?.let { return it to true }
        // 404/410 przy pobraniu w tle: nie ma takiej strony, pełne wczytanie pokazałoby tylko stronę błędu z innymi filmami.
        // 429: serwer prosi o przerwę, więc nie pytamy go drugi raz tą samą stroną.
        if (c.lastCode == 404 || c.lastCode == 410 || c.lastCode == 429) return null to true
        var data = navigate(v, url, previous)
        if (data == null) {
            log(c, listener, "$label timeout ${navDiag[v].orEmpty()}")
            if (retry) {
                log(c, listener, "$label retry")
                delay(retryDelay())
                data = navigate(v, url, previous)
                if (data == null) log(c, listener, "$label timeout again ${navDiag[v].orEmpty()}")
            }
        }
        v.pageResponse?.takeIf { data != null && (data.optJSONArray("items")?.length() ?: 0) == 0 && (it.challenge || it.code == 429) }?.let {
            c.lastCode = it.code
            c.lastChallenge = it.challenge
            c.lastRetryAfter = it.retryAfter
            return null to false
        }
        // Pełne wczytanie się udało: odmowa z pobrania w tle nie ma już znaczenia.
        c.lastChallenge = false
        return data?.let { prepare(v, c, listener, it) } to false
    }

    /** Losowe opóźnienie ponowienia, żeby kilka stron nie ruszało w tej samej chwili. */
    private fun retryDelay(): Long = (1_000L..3_000L).random()

    /** Skrypt odczytu pobranej w tle strony: ten sam odczyt kafelków, ale na dokumencie z DOMParser i z jego adresem. */
    private fun fetchReadScript(id: String): String {
        val key = JSONObject.quote(id)
        return "(function(){var F=window.__bgvsF||{};var st=F[$key];if(!st)return {error:'lost'};if(st.s==='pending')return {pending:true};" +
            "delete F[$key];if(st.s==='error')return {error:st.err||'error'};" +
            "var D=new DOMParser().parseFromString(st.html||'','text/html');var L=new URL(st.url);var W={};" +
            "var G=function(){return {visibility:'visible',display:'block',pointerEvents:'auto'};};" +
            "var r=(function(document,location,window,getComputedStyle){return $fetchPrefix;})(D,L,W,G)||{};" +
            "r.code=st.code;r.ra=st.ra||'';r.cf=!!st.cf;r.len=(st.html||'').length;r.rs='complete';r.fetched=true;r.url=st.url;return r;})()"
    }

    /** Pobranie strony [url] w tle (te same ciasteczka) i odczyt kafelków. Null, gdy się nie udało albo nie ma kafelków. */
    private suspend fun fetchPage(v: ClintWebView, c: SourceCursor, listener: SearchListener, url: String, label: String): JSONObject? {
        val start = act(v, "fetch", url)
        val id = start?.optString("id").orEmpty()
        if (id.isEmpty()) { log(c, listener, "$label bg n/a"); return null }
        val started = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - started < FETCH_TIMEOUT_MS) {
            delay(FETCH_POLL_MS)
            val r = evaluate(v, fetchReadScript(id)) ?: continue
            if (r.optBoolean("pending")) continue
            if (r.has("error")) { log(c, listener, "$label bg error ${r.optString("error").take(60)} ms=${SystemClock.elapsedRealtime() - started}"); return null }
            val n = r.optJSONArray("items")?.length() ?: 0
            c.lastCode = r.optInt("code")
            c.lastChallenge = r.optBoolean("cf")
            c.lastRetryAfter = r.optString("ra")
            log(c, listener, "$label bg code=${r.optInt("code")} len=${r.optInt("len")} items=$n next=${if (r.optString("next").startsWith("http")) "yes" else "-"} pager=${r.optJSONArray("pl")?.length() ?: 0} ms=${SystemClock.elapsedRealtime() - started}")
            return r.takeIf { r.optInt("code") in 200..299 && n > 0 }
        }
        log(c, listener, "$label bg timeout")
        return null
    }

    /** Klucze ([PagePatterns.canonical]) pozycji z odczytu strony. */
    private fun itemKeys(data: JSONObject): Set<String> {
        val items = data.optJSONArray("items") ?: return emptySet()
        val out = HashSet<String>()
        for (i in 0 until items.length()) items.optJSONObject(i)?.optString("u")?.takeIf { it.isNotEmpty() }?.let { out += PagePatterns.canonical(it) }
        return out
    }

    /**
     * Sprawdza zgadnięty wzorzec, zanim jego wyniki trafią na listę: strona [next] musi mieć nowe pozycje, a strona
     * [next]+1 inne niż [next]. Gdy serwer ignoruje numer (np. `/page/2/` i `/page/3/` dają to samo), wzorzec odpada.
     */
    private suspend fun verifyGuess(v: ClintWebView, c: SourceCursor, listener: SearchListener, pattern: PagePattern, next: Int, page: JSONObject): Boolean {
        val keys = itemKeys(page)
        if (keys.none { it !in c.seen }) {
            log(c, listener, "p$next URL guess items=${keys.size} new=0")
            return false
        }
        val check = loadPage(v, c, listener, pattern.urlFor(next + 1, c.query), page, "p${next + 1}", retry = false).first
        val checkKeys = check?.let { itemKeys(it) }.orEmpty()
        val ok = checkKeys.isNotEmpty() && checkKeys != keys && checkKeys.any { it !in keys && it !in c.seen }
        val why = if (check == null && c.lastCode in 400..599) "rejected (http ${c.lastCode})" else "rejected (page number ignored)"
        log(c, listener, "p$next URL guess check p${next + 1} items=${checkKeys.size} ${if (ok) "ok" else why}")
        return ok
    }

    /**
     * Opis 1. strony wyników do logu (raz na stronę): budowa dokumentu, kafelki, miniatury, czasy, paginacja, nakładki
     * i kształt adresów filmów. Bez adresów i tytułów; log przechodzi jeszcze przez anonimizację przy kopiowaniu.
     */
    private suspend fun describe(v: ClintWebView, c: SourceCursor, listener: SearchListener, data: JSONObject) {
        val items = data.optJSONArray("items")
        val n = items?.length() ?: 0
        var thumbs = 0
        var durations = 0
        var side = 0
        var titleLen = 0
        val shapes = LinkedHashMap<String, Int>()
        for (i in 0 until n) {
            val o = items!!.optJSONObject(i) ?: continue
            if (o.optString("i").isNotEmpty()) thumbs++
            if (o.optInt("d") > 0) durations++
            if (o.optInt("g") > 0) side++
            titleLen += o.optString("t").length
            val shape = VideoSearchLogRedactor.pathShape(o.optString("u"))
            shapes[shape] = (shapes[shape] ?: 0) + 1
        }
        log(c, listener, "p1 items: thumbs=$thumbs/$n durations=$durations/$n side=$side avgTitle=${if (n > 0) titleLen / n else 0} " +
            "shapes=${shapes.entries.sortedByDescending { it.value }.take(4).joinToString(",") { "${it.key.take(60)}x${it.value}" }}")
        log(c, listener, "p1 doc: rs=${data.optString("rs")} h=${data.optInt("h")} lazy=${data.optInt("lz")} cur=${data.optInt("cur", 0)} " +
            "titleLen=${data.optString("title").length} sameUrl=${PagePatterns.canonical(data.optString("url")) == PagePatterns.canonical(c.firstUrl)}")
        val p = act(v, "probe") ?: return
        log(c, listener, "p1 page: lang=${p.optString("lang")} gen=${p.optString("gen").take(30)} fw=${p.optString("fw")} vw=${p.optInt("vw")} dpr=${p.optString("dpr")} " +
            "iframes=${p.optInt("iframes")} videos=${p.optInt("videos")} forms=${p.optInt("forms")} inputs=${p.optInt("inputs")} noResults=${p.optBoolean("none")} " +
            "age=${p.optBoolean("age")} fixed=${p.optInt("fixed")} cards=${p.optString("cards").take(120)}")
        log(c, listener, "p1 paging: ${p.optString("paging").take(600)}")
    }

    /**
     * Zapis do logu wyglądu dołu strony, gdy nie dało się przejść dalej: wysokość, przewinięcie, „strażnik” doładowania,
     * linki z numerem 2 i klikalne elementy pod listą. Log i tak przechodzi przez anonimizację przy kopiowaniu.
     */
    private suspend fun diagnose(v: ClintWebView, c: SourceCursor, listener: SearchListener, next: Int) {
        val d = act(v, "diag") ?: return
        log(c, listener, "p$next diag h=${d.optInt("h")} vh=${d.optInt("vh")} y=${d.optInt("y")} grew=${d.optInt("grew")} sentinel=${d.optInt("sentinel")} " +
            "num2=${d.optInt("num2")} total=${d.optString("total").ifEmpty { "-" }} scrollers=${d.optInt("scrollers")} tail=${d.optJSONArray("tail")?.toString()?.take(400) ?: "[]"}")
    }

    /** Wzorzec adresu kolejnych stron: z `{page}` w szablonie, wyznaczony z paginacji bieżącej strony albo zapamiętany. */
    private fun patternFor(c: SourceCursor, data: JSONObject, learned: LearnedPaging?): PagePattern? {
        if (c.source.hasPagePlaceholder) return c.source.pattern
        c.pattern?.let { return it }
        val links = ArrayList<Pair<String, Int>>()
        data.optJSONArray("pl")?.let { pl ->
            for (i in 0 until pl.length()) pl.optJSONObject(i)?.let { links += it.optString("u") to it.optInt("n") }
        }
        val cur = data.optInt("cur", 1)
        data.optString("next").takeIf { it.startsWith("http") }?.let { links += it to cur + 1 }
        // Numery w linkach paginacji są bezwzględne, więc wzorzec nie zależy od tego, z której strony go liczymy.
        val derived = PagePatterns.derive(data.optString("url"), links)
        if (derived == null) c.patternUnverified = true
        return (derived ?: learned?.pattern?.takeIf { it.template.contains("{q") })?.also { c.pattern = it }
    }

    /** Zapamiętuje sposób, który zadziałał w trybie automatycznym, żeby kolejne wyszukiwania szły od razu tą drogą. */
    private fun remember(c: SourceCursor, mode: PagingMode, previous: LearnedPaging?) {
        if (c.source.mode != PagingMode.AUTO) return
        val pattern = if (mode == PagingMode.URL && !c.source.hasPagePlaceholder) {
            c.pattern?.let { p -> PagePatterns.generalize(p.template, c.query)?.let { p.copy(template = it) } ?: p.takeIf { it.template.contains("{q") } }
        } else null
        val learned = LearnedPaging(mode, pattern)
        if (learned != previous) VideoSearchPrefs.saveLearnedPaging(prefs, c.source.id, learned)
    }

    /**
     * Dopasowuje nowe pozycje z odczytu [data] i oddaje zaakceptowane. Zwraca (nowe pozycje, zaakceptowane).
     * Pozycje pasujące, które nie zmieściły się w limicie, nie są oznaczane jako widziane: „Załaduj więcej” je dociągnie.
     */
    private fun take(c: SourceCursor, data: JSONObject, threshold: Float, limitTotal: Int, listener: SearchListener): Pair<Int, Int> {
        val items = data.optJSONArray("items") ?: return 0 to 0
        var fresh = 0
        var junk = 0
        val candidates = ArrayList<Pair<String, SearchResult>>()
        val batchKeys = HashSet<String>()
        val ownList = ResultFilter.mostlyOwn((0 until items.length()).mapNotNull { items.optJSONObject(it)?.optString("u")?.takeIf { u -> u.isNotEmpty() } }, c.source.host)
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val itemUrl = o.optString("u")
            val title = o.optString("t")
            if (itemUrl.isEmpty() || title.isEmpty()) continue
            val key = PagePatterns.canonical(itemUrl)
            if (key in c.seen || !batchKeys.add(key)) continue
            if (ResultFilter.isJunk(itemUrl, c.source.host, o.optInt("g"), ownList)) {
                junk++
                c.seen += key
                continue
            }
            fresh++
            val position = if (o.optInt("g") > 0) 0 else { c.position++; if (c.source.trustOrder) c.position else SearchResult.UNRANKED }
            var score = VideoSearchMatcher.score(c.query, title)
            // Boczne listy (polecane, podobne) są mniej wiarygodne niż główna lista wyników strony.
            if (o.optInt("g") > 0) score -= 0.15f * o.optInt("g").coerceAtMost(2)
            if (score < threshold) {
                c.seen += key
                continue
            }
            candidates += key to SearchResult(itemUrl, title, o.optString("i"), o.optInt("d"), c.source.id, c.source.name, score.coerceIn(0f, 1f), position)
        }
        c.lastJunk = junk
        val room = (limitTotal - c.found).coerceAtLeast(0)
        val accepted = candidates.sortedByDescending { it.second.score }.take(room)
        accepted.forEach { c.seen += it.first }
        c.found += accepted.size
        if (accepted.isNotEmpty()) listener.onBatch(accepted.map { it.second })
        return fresh to accepted.size
    }

    /** Po wczytaniu strony: zamyka okienka zgody i nakładki, a przy leniwych miniaturach przewija stronę i czyta ją ponownie. */
    private suspend fun prepare(v: ClintWebView, c: SourceCursor, listener: SearchListener, data: JSONObject): JSONObject {
        var result = data
        val overlays = act(v, "overlays")
        if (overlays != null && overlays.optBoolean("ok")) {
            log(c, listener, "overlays clicked=${overlays.optInt("clicked")} removed=${overlays.optInt("removed")}")
            delay(400)
            evaluate(v)?.let { if (it.optString("doc") == data.optString("doc")) result = it }
        }
        if (result.optInt("lz") >= LAZY_MIN) {
            act(v, "lazy")
            delay(LAZY_WAIT_MS)
            evaluate(v)?.let { if (it.optString("doc") == data.optString("doc")) result = it }
        }
        return result
    }

    /**
     * Ładuje [url] i odpytuje stronę, aż będzie gotowa: nowy dokument (inny niż [previous]), wczytany, z wynikami i bez
     * zmian DOM przez chwilę. Strona bez wyników kończy się po dłuższej ciszy. Null, gdy nic się nie wczytało.
     */
    private suspend fun navigate(view: ClintWebView, url: String, previous: JSONObject?): JSONObject? {
        val prevDoc = previous?.optString("doc").orEmpty()
        view.pageResponse = null
        view.loadUrl(url)
        view.keepRenderingHidden()
        var last: JSONObject? = null
        var lastCount = -1
        var stable = 0
        var elapsed = 0L
        var polls = 0
        var noJs = 0
        var oldDoc = 0
        var seen: JSONObject? = null
        navDiag.remove(view)
        delay(FIRST_POLL_MS)
        elapsed += FIRST_POLL_MS
        while (elapsed < PAGE_TIMEOUT_MS) {
            val data = evaluate(view)
            polls++
            if (data == null) noJs++ else seen = data
            if (data != null && prevDoc.isNotEmpty() && data.optString("doc") == prevDoc) oldDoc++
            val loc = data?.optString("url").orEmpty()
            if (data != null && loc.startsWith("http") && (prevDoc.isEmpty() || data.optString("doc") != prevDoc)) {
                val count = data.optJSONArray("items")?.length() ?: 0
                val ready = data.optString("rs") == "complete"
                val quiet = data.optLong("quiet")
                stable = if (ready && count == lastCount) stable + 1 else 0
                lastCount = count
                last = data
                if (ready && count > 0 && (quiet >= QUIET_MS || stable >= 2)) return data
                // Wyzwanie dla przeglądarki często znika samo i dopiero wtedy wczytują się wyniki, więc czekamy do końca limitu.
                if (ready && count == 0 && view.pageResponse?.challenge != true && elapsed >= EMPTY_MIN_MS && (quiet >= EMPTY_QUIET_MS || stable >= 5)) return data
            }
            delay(POLL_MS)
            elapsed += POLL_MS
        }
        if (last == null) {
            // Do logu: czy skrypt w ogóle odpowiadał, czy karta stała na starym dokumencie, czy strona wygląda na blokadę.
            val t = seen?.optString("title").orEmpty()
            val blocked = PageDiagnosis.blockedTitle(t, "")
            navDiag[view] = "polls=$polls noJs=$noJs oldDoc=$oldDoc rs=${seen?.optString("rs") ?: "-"} items=${seen?.optJSONArray("items")?.length() ?: -1} " +
                "titleLen=${t.length} blocked=$blocked sameUrl=${seen?.optString("url")?.let { PagePatterns.canonical(it) == PagePatterns.canonical(url) } ?: false}"
        }
        return last
    }

    /**
     * Czeka, aż na tej samej stronie przybędzie pozycji względem [before] (po kliknięciu lub przewinięciu) i DOM się
     * uspokoi. Gdy kliknięcie przeniosło na nowy adres, czeka na gotowość nowej strony. Null, gdy nic nie przybyło.
     * Kończy wcześniej, gdy przez [idle] ms strona nic nie robi: bez zmian DOM, zapytań i nowych zasobów.
     */
    private suspend fun waitGrowth(view: ClintWebView, before: JSONObject, timeout: Long, idle: Long): JSONObject? {
        val prevDoc = before.optString("doc")
        val prevCount = before.optJSONArray("items")?.length() ?: 0
        val prevLast = lastItemUrl(before)
        var elapsed = 0L
        var grown: JSONObject? = null
        var resources = -1
        var activeAt = 0L
        while (elapsed < timeout) {
            delay(POLL_MS)
            elapsed += POLL_MS
            val data = evaluate(view) ?: continue
            val count = data.optJSONArray("items")?.length() ?: 0
            val quiet = data.optLong("quiet")
            if (data.optString("doc") != prevDoc) {
                if (data.optString("rs") == "complete" && count > 0 && quiet >= QUIET_MS) return data
                grown = data
                continue
            }
            // Listy wirtualne podmieniają kafelki zamiast dokładać: liczy się też zmiana ostatniej pozycji.
            if (count > prevCount || (count > 0 && lastItemUrl(data) != prevLast)) {
                grown = data
                if (quiet >= GROWTH_QUIET_MS) return data
            }
            val state = act(view, "state")
            val res = state?.optInt("res") ?: -1
            if (state == null || state.optBoolean("busy") || res != resources || quiet < POLL_MS) activeAt = elapsed
            resources = res
            if (grown == null && elapsed - activeAt >= idle) return null
        }
        return grown
    }

    private fun firstItemUrl(data: JSONObject): String =
        data.optJSONArray("items")?.optJSONObject(0)?.optString("u").orEmpty()

    private fun lastItemUrl(data: JSONObject): String =
        data.optJSONArray("items")?.let { a -> if (a.length() == 0) "" else a.optJSONObject(a.length() - 1)?.optString("u").orEmpty() }.orEmpty()

    /** Klika „Pokaż więcej” i czeka na nowe kafelki. Null, gdy przycisku nie ma albo nic nie przybyło. */
    /**
     * „Pokaż więcej”, a gdy go nie ma i znamy numer strony [page]: kliknięcie numeru (albo „Następna”) w paginacji,
     * która podmienia kafelki skryptem bez zmiany adresu. [waitGrowth] wykrywa też podmianę listy.
     */
    private suspend fun clickMore(
        view: ClintWebView, before: JSONObject, page: Int = 0, c: SourceCursor? = null, listener: SearchListener? = null
    ): JSONObject? {
        view.keepRenderingHidden()
        val r = act(view, "more")
        if (r != null && r.optBoolean("ok")) return waitGrowth(view, before, BUTTON_WAIT_MS, IDLE_MS)
        if (page < 2) return null
        val s0 = act(view, "state")
        val started = SystemClock.elapsedRealtime()
        val p = act(view, "page:$page")
        if (p == null || !p.optBoolean("ok")) {
            if (c != null && listener != null) log(c, listener, "p$page BUTTON pager click=false")
            return null
        }
        val grown = waitGrowth(view, before, BUTTON_WAIT_MS, IDLE_MS)
        if (c != null && listener != null) {
            // Do logu: czy po kliknięciu zmienił się adres lub #, ile zasobów pobrała strona i czy lista się zmieniła.
            val s1 = act(view, "state")
            val after = evaluate(view)
            val firstBefore = firstItemUrl(before)
            log(c, listener, "p$page BUTTON pager click=true by=${p.optString("by")} tag=${p.optString("tag")} urlChanged=${s0?.optString("url") != s1?.optString("url")} " +
                "hash=${s0?.optInt("hash") ?: -1}->${s1?.optInt("hash") ?: -1} res=+${(s1?.optInt("res") ?: 0) - (s0?.optInt("res") ?: 0)} " +
                "items=${before.optJSONArray("items")?.length() ?: 0}->${after?.optJSONArray("items")?.length() ?: -1} " +
                "firstChanged=${after != null && firstItemUrl(after) != firstBefore} lastChanged=${after != null && lastItemUrl(after) != lastItemUrl(before)} " +
                "grown=${grown != null} ms=${SystemClock.elapsedRealtime() - started}")
        }
        return grown
    }

    /** Przewija na dół i czeka na doładowanie; druga próba z ponownym wejściem strażnika w widok. */
    private suspend fun scrollMore(view: ClintWebView, before: JSONObject): JSONObject? {
        view.keepRenderingHidden()
        act(view, "scroll")
        waitGrowth(view, before, SCROLL_WAIT_MS, IDLE_MS)?.let { return it }
        // Część stron zamiast przewijania pokazuje po chwili przycisk „Pokaż więcej”.
        if (before.optString("more").isNotEmpty() || evaluate(view)?.optString("more")?.isNotEmpty() == true) clickMore(view, before)?.let { return it }
        // Krokami z przerwami, ze zdarzeniami kółka i dotyku: część stron doładowuje dopiero po „prawdziwym” przewijaniu.
        act(view, "rewind")
        repeat(SCROLL_STEPS) {
            delay(SCROLL_STEP_MS)
            act(view, "step")
        }
        return waitGrowth(view, before, SCROLL_RETRY_MS, IDLE_MS)
    }

    private suspend fun act(view: ClintWebView, action: String, arg: String = ""): JSONObject? =
        evaluate(view, "window.__bgvsAct=" + JSONObject.quote(action) + ";window.__bgvsArg=" + JSONObject.quote(arg) + ";\n" + actionsScript)

    private suspend fun evaluate(view: ClintWebView, script: String = extractScript): JSONObject? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        view.evaluateJavascript(script) { raw ->
            val parsed = runCatching { if (raw.isNullOrEmpty() || raw == "null") null else JSONObject(raw) }.getOrNull()
            if (cont.isActive) cont.resumeWith(Result.success(parsed))
        }
    }

    private fun createView(c: SourceCursor): ClintWebView {
        ClintGecko.init(activity)
        val view = ClintWebView(activity)
        view.settings.javaScriptEnabled = prefs.getBoolean("javascript_enabled", true)
        view.settings.userAgentString = ClintGecko.defaultUserAgent()
        view.webViewClient = ClintWebViewClient(prefs = prefs, getTabId = { "video_search" })
        // Bez klienta okien: nowe okna i wyskakujące strony są odrzucane, ukryta karta nic nie otwiera.
        view.webChromeClient = null
        // Szybsze wczytywanie: ochrona przed śledzeniem (blokuje skrypty reklam i trackerów) w ukrytej karcie zawsze włączona.
        runCatching { view.session.settings.useTrackingProtection = true }
        // Do odczytu listy wystarczą adresy miniatur, więc obrazki, fonty i filmy w ukrytej karcie to zbędny transfer.
        if (VideoSearchPrefs.lightTabs(prefs) && VideoSearchPrefs.needsImages(prefs, c.source.id) != true) ClintGecko.setSkipHeavyContent(view, true)
        // Karta musi mieć realny rozmiar ekranu, żeby strona ułożyła się jak na telefonie, a przewijanie i strażniki
        // doładowania działały; dotyk jej nie dociera ([HiddenHost]).
        val metrics = activity.resources.displayMetrics
        host.addView(view, FrameLayout.LayoutParams(metrics.widthPixels.coerceAtLeast(360), metrics.heightPixels.coerceAtLeast(640)))
        live.add(view)
        return view
    }

    private fun destroyView(view: ClintWebView) {
        if (!live.remove(view)) return
        navDiag.remove(view)
        runCatching { host.removeView(view) }
        runCatching { view.destroy() }
    }

    private fun destroyAllNow() {
        live.toList().forEach { destroyView(it) }
    }

    companion object {
        private const val PAGE_TIMEOUT_MS = 25_000L
        private const val FIRST_POLL_MS = 900L
        private const val POLL_MS = 500L
        private const val QUIET_MS = 800L
        private const val GROWTH_QUIET_MS = 600L
        private const val EMPTY_MIN_MS = 5_000L
        private const val EMPTY_QUIET_MS = 2_500L
        private const val BUTTON_WAIT_MS = 12_000L
        private const val SCROLL_WAIT_MS = 7_000L
        private const val SCROLL_STEPS = 6
        private const val SCROLL_STEP_MS = 450L
        private const val MAX_GUESSES = 5
        private const val FETCH_TIMEOUT_MS = 15_000L
        private const val FETCH_POLL_MS = 300L
        private const val SCROLL_RETRY_MS = 5_000L
        private const val LAZY_MIN = 3
        private const val LAZY_WAIT_MS = 1_600L
        /** Tyle strona może nic nie robić po kliknięciu lub przewinięciu, zanim uznamy, że nic nie doładuje. */
        private const val IDLE_MS = 2_500L
        /** Najdłużej tyle od startu albo ostatniej udanej strony wyników. */
        private const val SOURCE_STALL_MS = 100_000L
        /** Sufit czasu jednej strony w jednym przebiegu; „Załaduj więcej” może potem czytać dalej. */
        private const val SOURCE_MAX_MS = 30 * 60_000L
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
