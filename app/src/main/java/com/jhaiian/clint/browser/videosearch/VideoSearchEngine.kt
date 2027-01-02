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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    val onLog: (String, String) -> Unit = { _, _ -> },
    /** Wyniki już pokazane, którym strona dopisała później miniaturę albo długość. */
    val onUpdate: (List<SearchResult>) -> Unit = {}
)

/**
 * Stan czytania jednej strony w bieżącym wyszukiwaniu; zostaje po zakończeniu, żeby „Załaduj więcej” mogło dociągnąć
 * kolejną stronę wyników od miejsca, w którym skończono.
 */
internal class SourceCursor(val source: SearchSource, val request: SearchRequest) {
    val query: String = request.siteText
    /** Klucze ([PagePatterns.canonical]) wszystkich już widzianych pozycji i odwiedzonych adresów. */
    val seen = HashSet<String>()
    val visited = HashSet<String>()
    var page = 0
    var found = 0
    /** Ile oddano filmów niepotwierdzonych i wskazujących kogoś innego (tylko przy szukaniu osoby lub tagu). */
    var unsure = 0
    var other = 0
    /** Filmy, o których wiadomo na razie za mało: dział osoby może je później potwierdzić. Klucz jak w [seen]. */
    val known = HashMap<String, KnownVideo>()
    /** Działy i dodatkowe zapytania; null, dopóki ich nie szukano. */
    var extras: List<ExtraList>? = null
    /** Dział szukanej kategorii: czytamy go od razu, bez pytania wyszukiwarki strony. */
    var entry: ExtraList? = null
    var entryTried = false
    /** Dział okazał się zły, więc strona idzie zwykłą drogą. */
    var entryFailed = false
    /** Filmy z list dodatkowych warunków, jeszcze nie pokazane → numery warunków, które spełniają. */
    val members = HashMap<String, HashSet<Int>>()
    /** W dziale obowiązuje inne przechodzenie dalej niż w wynikach szukania, więc ustawień wyszukiwarki strony tam nie stosujemy. */
    val paging: PagingMode get() = if (entry == null) source.mode else PagingMode.AUTO
    val placeholder: Boolean get() = entry == null && source.hasPagePlaceholder
    val pagingId: String get() = if (entry == null) source.id else VideoSearchPrefs.SECTION_PAGING + source.id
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
    /** Pierwsza strona wyników: jej linki przydają się, gdy zapamiętany adres działu zawiedzie. */
    var results: JSONObject? = null
    var lastAdded = 0
    /** Ile ostatnich stron z rzędu miało same znane filmy ([RepeatedPage]). */
    var repeats = 0
    /** Karta pokazuje inną stronę niż [goodUrl] (kolejne strony pobrane w tle): przed klikaniem/przewijaniem wracamy na [goodUrl]. */
    var viewStale = false
    /** Odsiane w ostatnim odczycie pozycje niebędące filmami (reklamy, działy, obce domeny). */
    var lastJunk = 0
    /** Liczba kafelków na 1. stronie (do rozpoznania krótszej, ostatniej strony). */
    var firstItems = 0
    var firstThumbs = 0
    /** Kod HTTP ostatniego pobrania w tle (0, gdy nie doszło do odpowiedzi). */
    var lastCode = 0
    /** Odmowa z ostatniego pobrania w tle: wyzwanie dla przeglądarki i nagłówek `Retry-After`. */
    var lastChallenge = false
    var lastRetryAfter = ""
    var reason = StopReason.NONE
    /** Strona pobrana przy sprawdzaniu wzorca adresu ([PagePatterns.canonical] → odczyt), żeby nie pobierać jej drugi raz. */
    var checkedPage: Pair<String, JSONObject>? = null
    /** Strony pobierane z wyprzedzeniem ([PagePatterns.canonical] adresu → odczyt), najwyżej dwie naraz. */
    val ahead = LinkedHashMap<String, Deferred<JSONObject>>()
    /** Wzorzec wskazał inny adres niż link „Następna”: dalej już bez wyprzedzania. */
    var aheadMissed = false
    /** Pierwszą stronę przeczytano bez karty; dalsze też tak idą, dopóki się da. */
    var light = false
    /** Filmy z głównej listy pierwszej strony otwartej w karcie, do porównania z lekkim odczytem. */
    var tabKeys: Set<String> = emptySet()
    val timing = SourceTiming(SystemClock.elapsedRealtime(), System.currentTimeMillis())
    val exhausted: Boolean get() = mainExhausted && extras.orEmpty().none { it.next != null }
    /** Zwykłe wyniki strony się skończyły; działy mogą mieć jeszcze kolejne strony. */
    val mainExhausted: Boolean get() = reason == StopReason.NO_NEW || reason == StopReason.NO_PAGINATION || reason == StopReason.END ||
        reason == StopReason.ERROR || reason == StopReason.NO_RESULTS || reason.needsAttention
}

/** Ukryta karta jednej strony, tworzona dopiero wtedy, gdy jest potrzebna. [gate]: limit kart, w którym zajmuje miejsce. */
private class Tab(val cursor: SourceCursor) {
    var view: ClintWebView? = null
    var gate: Semaphore? = null
}

/** Film oceniony w trybie osoby lub tagu: [sections] to numery szukanych nazw, w których działach go widziano. */
internal class KnownVideo(var result: SearchResult, val side: Boolean, var shown: Boolean) {
    val sections = HashSet<Int>()
}

/**
 * Silnik wyszukiwania: dla każdej wybranej strony ładuje adres wyszukiwania w ukrytej karcie GeckoView
 * (osobna sesja, poza kartami użytkownika), czyta listę wyników skryptem `clint-ext/video_search_extract.js`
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
    private val extractScript: String by lazy { "(" + asset("clint-ext/video_search_extract.js").substringAfter("var bgvsExtract = ").trim().removeSuffix(";") + ")(document, location, window, getComputedStyle)" }
    private val actionsScript: String by lazy { asset("JavaScript/video_search_actions.js") }
    private val sampleScript: String by lazy { asset("JavaScript/video_search_sample.js") }
    private val live = LinkedHashSet<ClintWebView>()
    private val runs = ArrayList<Job>()
    private var gate: Semaphore? = null
    /** Osobny limit lekkich odczytów: nie zajmują pamięci na karty. */
    private val lightGate = Semaphore(LIGHT_PARALLEL)
    /** Porównania obu dróg po zakończeniu strony; nie wstrzymują końca wyszukiwania. */
    private val probes = ArrayList<Job>()
    /** Odczyty spisów stron poza szukaniem; nowe szukanie je przerywa i w razie potrzeby zaczyna od nowa. */
    private val catalogs = ArrayList<Job>()
    private val cursors = LinkedHashMap<String, SourceCursor>()
    /** Ostatni stan wczytywania karty (do logu, gdy minął czas). */
    private val navDiag = HashMap<ClintWebView, String>()
    /** Ostatni dokument odczytany w każdej karcie: po przejściu na nowy adres jego odczyty trzeba pominąć. */
    private val lastDoc = HashMap<ClintWebView, String>()
    /** Szukane nazwy, których działów odczyt ma wypatrywać wśród linków (przedrostek skryptu odczytu). */
    private val wanted = HashMap<ClintWebView, String>()
    /** Wskazania użytkownika dla strony w karcie ([SiteProfileStore.hint]). */
    private val hints = HashMap<ClintWebView, String>()
    private val loader = PageLoader({ v, script -> evaluate(v, script) }, ::extractFor)
    /** Szybkie przyjmowanie wyników; wyłączone wraca do czekania na pełne wczytanie strony. */
    private val fast: Boolean get() = VideoSearchPrefs.fastAccept(prefs)
    private val fetchPrefix: String by lazy { extractScript.trim().removeSuffix(";") }

    val running: Boolean get() = runs.any { it.isActive }

    private fun asset(path: String) = activity.assets.open(path).bufferedReader().use { it.readText() }

    fun cancel() {
        runs.forEach { it.cancel() }
        runs.clear()
        probes.forEach { it.cancel() }
        probes.clear()
        catalogs.forEach { it.cancel() }
        catalogs.clear()
        destroyAllNow()
    }

    /** Zwalnia wszystkie ukryte karty; wywołaj w onDestroy ekranu. */
    fun release() = cancel()

    /** Zatrzymuje wszystko i zapomina strony ostatniego wyszukiwania. */
    fun reset() {
        cancel()
        cursors.clear()
    }

    /** Miejsca, w których skończono czytać strony. Nie trzymają ekranu, więc mogą czekać na następny ([resumeFrom]). */
    fun places(): Map<String, SourceCursor> = LinkedHashMap(cursors)

    /** Przejmuje miejsca po poprzednim ekranie, żeby „Załaduj więcej” działało też po powrocie. */
    fun resumeFrom(places: Map<String, SourceCursor>) { cursors.putAll(places) }

    /** Czy któraś strona z ostatniego wyszukiwania ma jeszcze kolejne strony wyników do dociągnięcia. */
    fun hasMore(): Boolean = cursors.values.any { !it.exhausted && it.page > 0 }

    /**
     * Uruchamia wyszukiwanie. Zdarzenia [listener] przychodzą na wątku głównym; onBatch dostaje wyniki jednej
     * strony wyników (już dopasowane i ograniczone limitem), więc lista na ekranie rośnie na bieżąco.
     */
    fun search(request: SearchRequest, sources: List<SearchSource>, listener: SearchListener) {
        reset()
        val pages = VideoSearchPrefs.pages(prefs)
        val limit = VideoSearchPrefs.limit(prefs)
        gate = Semaphore(VideoSearchPrefs.parallel(prefs))
        sources.forEach { listener.onProgress(it.id, SourceProgress(SourceStatus.WAITING, 0, pages)) }
        val now = System.currentTimeMillis()
        val list = sources.map { SourceCursor(it, request).also { c -> cursors[it.id] = c } }.filter { c ->
            // Strona w przerwie po odmowie: nie pytamy jej sami, „Ponów” omija przerwę.
            val pause = VideoSearchPrefs.cooldown(prefs, c.source.id)?.takeIf { Cooldowns.active(it, now) } ?: return@filter true
            c.reason = StopReason.PAUSED
            log(c, listener, "skipped, paused for ${(pause.until - now) / 1000}s")
            listener.onProgress(c.source.id, SourceProgress(SourceStatus.DONE, 0, pages, reason = StopReason.PAUSED, resumeAt = pause.until))
            false
        }
        // Najszybsze strony najpierw: pierwsze wyniki widać wtedy wcześniej.
        val order = RouteInfo.order(list.map { it.source.id }) { VideoSearchPrefs.route(prefs, it).firstMs }
        launchRun(listener) {
            list.sortedBy { order.indexOf(it.source.id) }.map { c -> async { runSource(c, pages, limit, listener) } }.awaitAll()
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
        open.forEach { listener.onProgress(it.source.id, SourceProgress(SourceStatus.WAITING, it.page, it.page + 1, it.found + it.unsure)) }
        launchRun(listener) {
            open.map { c -> async { runSource(c, c.page + 1, if (limit == Int.MAX_VALUE) limit else c.found + limit, listener) } }.awaitAll()
        }
        return true
    }

    /**
     * Ponawia jedną stronę (po błędzie lub braku odpowiedzi) bez ruszania pozostałych. Wyniki mogą się powtórzyć z poprzednią
     * próbą, dlatego odbiorca onBatch odrzuca duplikaty adresów.
     */
    fun retry(request: SearchRequest, source: SearchSource, listener: SearchListener) {
        val pages = VideoSearchPrefs.pages(prefs)
        val limit = VideoSearchPrefs.limit(prefs)
        listener.onProgress(source.id, SourceProgress(SourceStatus.WAITING, 0, pages))
        val c = SourceCursor(source, request).also { cursors[source.id] = it }
        launchRun(listener) { runSource(c, pages, limit, listener) }
    }

    /**
     * Test jednej strony (ustawienia, przycisk „Testuj”): czyta [pages] stron wyników bez filtra trafności i limitu,
     * raportując przez onPage, ile nowych wyników dała każda strona i jakim sposobem do niej doszedł.
     */
    fun test(source: SearchSource, query: String, pages: Int, listener: SearchListener) {
        cancel()
        val c = SourceCursor(source, SearchRequest.plain(query))
        launchRun(listener) {
            val t = Tab(c)
            try { readSource(t, c, pages, Int.MAX_VALUE, Float.NEGATIVE_INFINITY, listener) } finally { closeTab(t) }
            // W teście zawsze widać porównanie z lekkim odczytem, także gdy droga jest już wybrana.
            if (VideoSearchPrefs.fastFetch(prefs) && !source.alwaysTab && c.tabKeys.isNotEmpty()) compareRoutes(c, listener)
        }
    }

    /**
     * Anonimowa kopia 1. strony wyników do testów wykrywania (`tests/video-search/pages`): budowa strony bez tytułów, domen
     * i numerów filmów oraz wynik, jaki daje na niej obecny odczyt. [onDone] dostaje null, gdy strona się nie wczytała.
     */
    fun sample(source: SearchSource, query: String, onDone: (PageSample?) -> Unit) {
        cancel()
        val c = SourceCursor(source, SearchRequest.plain(query))
        var result: PageSample? = null
        val listener = SearchListener(onProgress = { _, _ -> }, onBatch = {}, onFinished = { onDone(result) })
        launchRun(listener) {
            val v = createView(c)
            try {
                val live = navigate(v, source.urlFor(query, 1), null, patient = true)?.let { prepare(v, c, listener, it) }
                if (live != null) result = takeSample(v, live)
            } finally {
                destroyView(v)
            }
        }
    }

    /** Uruchamia sprawdzanie strony ([SiteChecker]) w miejsce innych zadań. */
    fun check(listener: SearchListener, block: suspend () -> Unit) {
        cancel()
        launchRun(listener) { block() }
    }

    /** Wynik zwykłego szukania wykonanego na próbę. [opened]: dział się otworzył, [trusted]: jego filmy są potwierdzone. */
    class SiteRun(val pages: Int, val mode: PagingMode?, val reason: StopReason, val results: List<SearchResult>, val opened: Boolean, val trusted: Boolean)

    /** Ukryta karta dla [SiteChecker]: otwieranie stron po kolei i te same drogi czytania, z których korzysta szukanie. */
    inner class SiteTab(private val source: SearchSource, private val listener: SearchListener) {
        private val cursor = SourceCursor(source, SearchRequest.plain(""))
        private var tab: Tab? = null
        val code: Int get() = tab?.view?.pageResponse?.code ?: 0
        val challenge: Boolean get() = tab?.view?.pageResponse?.challenge == true

        fun note(text: String) = log(cursor, listener, text)

        /** Wczytuje [url]; [images]: sprawdza przy okazji, czy lista jest pełna bez obrazków. Null, gdy minął czas. */
        suspend fun open(url: String, images: Boolean = false): JSONObject? {
            val v = open(tab ?: Tab(cursor).also { tab = it })
            val read = navigate(v, url, null) ?: run { delay(retryDelay()); navigate(v, url, null) } ?: return null
            val ready = prepare(v, cursor, listener, read)
            return if (images) withImagesIfNeeded(v, cursor, listener, url, ready) else ready
        }

        /** Skrypt [asset] na otwartej stronie, z argumentem [arg] w `window.[name]`. */
        suspend fun script(asset: String, name: String, arg: String): JSONObject? =
            tab?.view?.let { evaluate(it, "window.$name=${JSONObject.quote(arg)};\n" + asset(asset)) }

        suspend fun gate(): JSONObject? = tab?.view?.let { act(it, "gate") }

        /** Po wpisaniu tekstu w pole strony czeka, aż pojawi się on w adresie. Zwraca ten adres. */
        suspend fun awaitAddress(text: String): String? {
            val v = tab?.view ?: return null
            repeat(SUBMIT_POLLS) {
                delay(SUBMIT_POLL_MS)
                val data = evaluate(v)
                // Strona po wysłaniu formularza to nowy dokument: następne wczytanie nie może go wziąć za swój wynik.
                data?.optString("doc")?.takeIf { it.isNotEmpty() }?.let { lastDoc[v] = it }
                val url = data?.optString("url").orEmpty()
                if (PagePatterns.generalize(url, text) != null) return url
            }
            return null
        }

        /** Zwykłe szukanie na [pages] stron; bez [sorted] liczą się wszystkie filmy, nie tylko pasujące. */
        suspend fun run(source: SearchSource, request: SearchRequest, pages: Int): SiteRun {
            // Miejsc na karty może być tylko jedno.
            close()
            val c = SourceCursor(source, request)
            val found = ArrayList<SearchResult>()
            val t = Tab(c)
            val inner = SearchListener(onProgress = { _, _ -> }, onBatch = { found += it }, onFinished = {}, onLog = listener.onLog,
                // Dział potwierdza filmy już oddane, więc bez tego zostałyby niepewne.
                onUpdate = { list -> list.forEach { r -> val i = found.indexOfFirst { it.url == r.url }; if (i >= 0) found[i] = r } })
            try { readSource(t, c, pages, Int.MAX_VALUE, if (request.sorted) threshold() else Float.NEGATIVE_INFINITY, inner) } finally { closeTab(t) }
            val sections = c.extras.orEmpty().filter { it.isSection && it.target in request.targets.indices } + listOfNotNull(c.entry)
            return SiteRun(c.page, c.mode, c.reason, found, sections.any { it.page > 0 }, sections.any { it.trusted })
        }

        fun close() { tab?.let { closeTab(it) }; tab = null }
    }

    private suspend fun takeSample(v: ClintWebView, live: JSONObject): PageSample? {
        val made = evaluate(v, "window.__bgvsArg='';\n$sampleScript")?.takeIf { it.optBoolean("ok") } ?: return null
        val copy = evaluate(v, fetchReadScript(v, "sample"))?.takeIf { it.has("items") } ?: return null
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
                withContext(NonCancellable) { if (runs.count { it.isActive } <= 1 && catalogs.none { it.isActive }) destroyAllNow() }
            }
            listener.onFinished()
        })
    }

    private fun log(c: SourceCursor, listener: SearchListener, text: String) = listener.onLog(c.source.id, text)

    private fun progress(c: SourceCursor, listener: SearchListener, status: SourceStatus, page: Int, pages: Int) {
        listener.onProgress(
            c.source.id,
            SourceProgress(status, page, pages, c.found + c.unsure, c.lastAdded, c.mode ?: c.paging.takeIf { it != PagingMode.AUTO }, c.reason)
        )
    }

    /** Czyta stronę w limicie kart albo, gdy wystarcza sam HTML, w osobnym limicie lekkich odczytów. */
    private suspend fun runSource(c: SourceCursor, target: Int, limitTotal: Int, listener: SearchListener) {
        val initial = c.page == 0
        val route = VideoSearchPrefs.route(prefs, c.source.id)
        val allowed = VideoSearchPrefs.fastFetch(prefs) && !c.source.alwaysTab
        c.light = allowed && if (initial) route.light else c.light
        val t = Tab(c)
        try {
            if (c.light) lightGate.withPermit { readSource(t, c, target, limitTotal, threshold(), listener) }
            else { openGate(t); readSource(t, c, target, limitTotal, threshold(), listener) }
        } finally {
            closeTab(t)
        }
        if (!initial) return
        // Dział ma inną długość strony niż wyniki szukania, więc o zmianie układu nic nie mówi.
        if (c.page > 0 && c.entry == null) SiteProfileStore.observe(prefs, c.source.id, c.firstItems, c.firstThumbs, c.reason, c.page, c.found + c.unsure)
        c.timing.get(SourceTiming.FIRST)?.let { first ->
            val waited = c.timing.get(SourceTiming.QUEUE) ?: 0L
            VideoSearchPrefs.saveRoute(prefs, c.source.id, VideoSearchPrefs.route(prefs, c.source.id).withFirst((first - waited).toInt().coerceAtLeast(1)))
        }
        // Strona, która gubi miniatury bez obrazków, wymaga skryptów, więc nie ma czego porównywać.
        if (allowed && !c.light && c.tabKeys.size >= MIN_COMPARE && !c.reason.needsAttention && route.undecided(System.currentTimeMillis()) &&
            VideoSearchPrefs.needsImages(prefs, c.source.id) != true) {
            c.tabKeys.let { keys -> probes.removeAll { !it.isActive }; probes.add(scope.launch {
                // Porównanie jest dodatkiem: jego błąd nie może przerwać niczego innego.
                try { compareRoutes(c, listener, keys) } catch (e: CancellationException) { throw e } catch (e: Exception) { log(c, listener, "light check failed: ${e.javaClass.simpleName}") }
            }) }
        }
    }

    /** Pobiera pierwszą stronę bez karty i sprawdza, czy daje te same filmy. */
    private suspend fun compareRoutes(c: SourceCursor, listener: SearchListener, keys: Set<String> = c.tabKeys) {
        val r = LightReader.read(c.firstUrl, emptyList(), hintOf(c))
        val same = r.optInt("code") in 200..299 && !r.optBoolean("cf") && RouteInfo.same(keys, itemKeys(r)) && !LightPage.suspicious(LightPage.quality(images(r)))
        val route = VideoSearchPrefs.route(prefs, c.source.id).after(same, r.optInt("ms"), System.currentTimeMillis())
        VideoSearchPrefs.saveRoute(prefs, c.source.id, route)
        log(c, listener, "light check: ${lightNote(r)} tab=${keys.size} same=$same good=${route.good} bad=${route.bad}")
    }

    private fun lightNote(r: JSONObject): String =
        if (r.has("error")) "error ${r.optString("error")} ms=${r.optInt("ms")}"
        else "code=${r.optInt("code")} len=${r.optInt("len")} slim=${r.optInt("slim")} items=${r.optJSONArray("items")?.length() ?: 0} challenge=${r.optBoolean("cf")} ms=${r.optInt("ms")}"

    private suspend fun openGate(t: Tab) {
        if (t.gate != null) return
        // Po nowym wyszukiwaniu limit jest już inny, więc karta pamięta, komu oddać miejsce.
        val limit = gate ?: Semaphore(VideoSearchPrefs.parallel(prefs)).also { gate = it }
        limit.acquire()
        t.gate = limit
    }

    /** Karta tej strony; przy lekkim odczycie powstaje dopiero tutaj i czeka na miejsce w limicie kart. */
    private suspend fun open(t: Tab): ClintWebView {
        t.view?.let { return it }
        openGate(t)
        return createView(t.cursor).also { t.view = it; t.cursor.timing.mark(SourceTiming.TAB, SystemClock.elapsedRealtime()) }
    }

    private fun closeTab(t: Tab) {
        t.cursor.ahead.values.forEach { it.cancel() }
        t.cursor.ahead.clear()
        t.view?.let { destroyView(it) }
        t.view = null
        t.gate?.release()
        t.gate = null
    }

    /** Pierwsza strona z samego HTML. Null: brak listy, odmowa albo przekroczony czas, więc trzeba otworzyć kartę. */
    private suspend fun lightFirst(c: SourceCursor, listener: SearchListener, url: String): JSONObject? {
        val route = VideoSearchPrefs.route(prefs, c.source.id)
        val r = withTimeoutOrNull(route.limitMs) { LightReader.read(url, wantedNames(c), hintOf(c)) } ?: JSONObject().put("error", "slow").put("ms", route.limitMs)
        val items = r.optJSONArray("items")?.length() ?: 0
        // Jeden lub dwa filmy to mogą być reklamy, ale nie wtedy, gdy któryś pasuje do zapytania.
        val enough = items >= MIN_LIGHT || (0 until items).any { i -> VideoSearchMatcher.score(c.query, r.optJSONArray("items")?.optJSONObject(i)?.optString("t").orEmpty()) >= threshold() }
        val ok = r.optInt("code") in 200..299 && !r.optBoolean("cf") && enough && !LightPage.suspicious(LightPage.quality(images(r)))
        log(c, listener, "p1 light ${lightNote(r)} ok=$ok")
        c.lastCode = r.optInt("code")
        c.lastRetryAfter = r.optString("ra")
        // Mało filmów to może być zwykły koniec wyników, więc o drodze rozstrzyga dopiero porównanie z kartą.
        if (ok) VideoSearchPrefs.saveRoute(prefs, c.source.id, route.after(true, r.optInt("ms"), System.currentTimeMillis()))
        return r.takeIf { ok }
    }

    private fun hintOf(c: SourceCursor): JSONObject? = SiteProfileStore.hint(prefs, c.source.id)

    private fun wantedNames(c: SourceCursor): List<String> = if (c.request.sorted) (c.request.targets + c.request.conditions.map { it.name }).map { VideoSearchMatcher.normalize(it) } else emptyList()

    /** Czyta stronę: przy szukaniu kategorii prosto z jej działu, a gdy go nie ma, zwykłą drogą przez wyszukiwarkę strony. */
    private suspend fun readSource(t: Tab, c: SourceCursor, target: Int, limitTotal: Int, threshold: Float, listener: SearchListener) {
        val light = c.light
        if (c.page == 0 && !c.entryTried) {
            c.entryTried = true
            if (c.request.mode == SearchMode.CATEGORY && VideoSearchPrefs.useSections(prefs)) {
                progress(c, listener, SourceStatus.LOADING, 1, target)
                c.entry = try { findEntry(t, c, listener) } catch (e: CancellationException) { throw e } catch (e: Exception) { log(c, listener, "entry ${e.javaClass.simpleName}"); null }
                if (c.reason == StopReason.NO_RESULTS) { progress(c, listener, SourceStatus.DONE, 1, target); return }
            }
        }
        // Kategoria ma pokazać wszystkie swoje filmy, więc limit filmów z jednej strony jej nie dotyczy; o tempie decyduje przewijanie.
        readPages(t, c, target, if (c.entry != null) Int.MAX_VALUE else limitTotal, threshold, listener)
        if (!c.entryFailed) return
        c.entryFailed = false
        c.entry = null
        c.light = light
        c.visited.clear()
        c.lastCode = 0
        readPages(t, c, target, limitTotal, threshold, listener)
    }

    /** Dział pierwszej z szukanych kategorii. Null z [SourceCursor.reason] = NO_RESULTS: strona nie ma ani kategorii, ani takiego tagu. */
    private suspend fun findEntry(t: Tab, c: SourceCursor, listener: SearchListener): ExtraList? {
        val name = c.request.targets.firstOrNull() ?: return null
        val kind = SectionKind.CATEGORY
        val manual = c.source.sectionTemplate(kind)
        val catalog = SiteCatalogs.current(c.source, render = { renderLinks(t, c, listener, it) }) { log(c, listener, it) }
        val address = addressOf(c, kind, name)
        if (address == null) {
            log(c, listener, "entry none catalog=${catalog != null}")
            if (catalog != null && !catalog.has(kind) && manual.isEmpty() && VideoSearchPrefs.section(prefs, c.source.id, kind).template.isEmpty()) c.reason = StopReason.NO_RESULTS
            return null
        }
        val (url, template) = address
        log(c, listener, "entry kind=${if (SectionPatterns.rank(url, kind) == 0) "category" else "other"} built=${template.isNotEmpty()}")
        return ExtraList("s1", 0, name, url, template.ifEmpty { SectionPatterns.derive(url, name).orEmpty() }, learned = manual.isEmpty(), named = template.isEmpty(), kind = kind).also { it.trusted = true }
    }

    /**
     * Adres działu [name]: wpisany ręcznie, prawdziwy (ze spisu, wyników lub stron filmów) albo zbudowany ze wzorca. Drugi element to
     * wzorzec, z którego powstał. Gdy strona nie ma tego rodzaju, wystarczy tag zamiast kategorii i odwrotnie.
     */
    private fun addressOf(c: SourceCursor, kind: SectionKind, name: String): Pair<String, String>? {
        val id = c.source.id
        fun learned(of: SectionKind) = VideoSearchPrefs.section(prefs, id, of).let { it.last.ifEmpty { it.template } }
        fun built(template: String) = template.takeIf { it.isNotEmpty() }?.let { SectionPatterns.urlFor(it, name) to it }
        built(c.source.sectionTemplate(kind))?.let { return it }
        SiteCatalogs.address(id, kind, name)?.let { return it to "" }
        val listed = SiteCatalogs.get(id)?.entries(kind).orEmpty()
        // Spis kategorii jest pełny, więc nazwy spoza niego nie zgadujemy.
        if (kind != SectionKind.CATEGORY || listed.isEmpty()) built(learned(kind).takeUnless { it.isEmpty() || SectionPatterns.otherKind(it, kind) || SectionPatterns.borrowed(it, kind) }.orEmpty())?.let { return it }
        val twin = kind.twin ?: return null
        SiteCatalogs.address(id, twin, name)?.let { return it to "" }
        return if (listed.isEmpty()) built(c.source.sectionTemplate(twin).ifEmpty { learned(twin) }) else null
    }

    /** Linki strony spisu z karty, gdy jej kod ich nie ma. */
    private suspend fun renderLinks(t: Tab, c: SourceCursor, listener: SearchListener, url: String): List<CatalogReader.Link>? {
        val v = open(t)
        c.viewStale = true
        navigate(v, url, null)?.let { prepare(v, c, listener, it) } ?: return null
        val a = evaluate(v, "window.__bgvsSite='links';\n" + asset("JavaScript/video_search_site.js"))?.optJSONArray("links") ?: return null
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o -> CatalogReader.split(o.optString("t")).let { (n, count) -> CatalogReader.Link(o.optString("u"), n, count) } }
    }

    /** Odczytuje spis strony [source] poza szukaniem; [onDone] na wątku głównym, także po niepowodzeniu. */
    fun readCatalog(source: SearchSource, force: Boolean, onLog: (String, String) -> Unit, onDone: (SiteCatalog?) -> Unit) {
        val c = SourceCursor(source, SearchRequest.plain(""))
        val listener = SearchListener(onProgress = { _, _ -> }, onBatch = {}, onFinished = {}, onLog = onLog)
        catalogs.removeAll { !it.isActive }
        catalogs.add(scope.launch {
            val t = Tab(c)
            var read: SiteCatalog? = null
            try {
                val pause = VideoSearchPrefs.cooldown(prefs, source.id)
                read = if (pause != null && Cooldowns.active(pause, System.currentTimeMillis())) SiteCatalogs.load(source.id)
                    else SiteCatalogs.current(source, force, { renderLinks(t, c, listener, it) }) { log(c, listener, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log(c, listener, "catalog ${e.javaClass.simpleName}")
            } finally {
                closeTab(t)
            }
            onDone(read)
        })
    }

    /** Czy pierwsza strona działu to naprawdę ten dział. Adres ze spisu strony wystarcza, jeśli serwer go nie zmienił. */
    private fun entryFits(entry: ExtraList, data: JSONObject, code: Int): Boolean {
        val url = data.optString("url")
        if (code >= 400 || mainKeys(data).isEmpty()) return false
        return entry.named && PagePatterns.canonical(url) == PagePatterns.canonical(entry.address) ||
            ExtraLists.belongsTo(entry.name, url, data.optString("title"), data.optString("hd"), entry.template, if (entry.named) entry.address else "")
    }

    /** Czyta strony wyników od [SourceCursor.page] + 1 do [target], dopóki wyników jest mniej niż [limitTotal]. */
    private suspend fun readPages(t: Tab, c: SourceCursor, target: Int, limitTotal: Int, threshold: Float, listener: SearchListener) {
        val firstRead = c.page == 0
        // „Załaduj więcej” na stronie, której zwykłe wyniki się skończyły: zostały tylko kolejne strony działu.
        val ended = c.reason.takeIf { !firstRead && c.mainExhausted }
        c.reason = StopReason.NONE
        c.checkedPage = null
        c.timing.mark(SourceTiming.QUEUE, SystemClock.elapsedRealtime())
        try {
            // Limit czasu liczy się od ostatniej udanej strony, a całość ma stały sufit, także przy stronach „bez limitu”.
            val started = SystemClock.elapsedRealtime()
            var deadline = started + SOURCE_STALL_MS
            if (c.page == 0) {
                progress(c, listener, SourceStatus.LOADING, 1, target)
                val entry = c.entry
                val url = entry?.address ?: c.source.urlFor(c.query, 1)
                c.firstUrl = url
                log(c, listener, "p1 load $url")
                // Pierwsza stabilna lista trafia na ekran od razu, a ostateczny odczyt niżej dokłada resztę strony.
                val shown = ArrayList<SearchResult>()
                var early = 0 to 0
                var earlyJunk = 0
                val onEarly: (JSONObject) -> Unit = early@{ first ->
                    if (entry != null && !entryFits(entry, first, t.view?.pageResponse?.code ?: 0)) return@early
                    early = take(c, first, threshold, limitTotal, listener, shown)
                    earlyJunk = c.lastJunk
                    c.lastAdded = early.second
                    log(c, listener, "p1 early items=${first.optJSONArray("items")?.length() ?: 0} new=${early.first} match=${early.second} rs=${first.optString("rs")}")
                    if (early.second > 0) progress(c, listener, SourceStatus.LOADING, 1, target)
                }
                var light = if (c.light) lightFirst(c, listener, url) else null
                if (c.light && light == null && c.lastCode == 429) {
                    // Serwer prosi o przerwę: karta nie służy do obchodzenia odmowy.
                    pause(c, listener, c.lastCode, false, c.lastRetryAfter)
                    c.reason = StopReason.BLOCKED
                    progress(c, listener, SourceStatus.DONE, 1, target)
                    return
                }
                val tried = c.light
                c.light = light != null
                c.viewStale = c.light
                if (light != null) SystemClock.elapsedRealtime().let { now -> c.timing.mark(SourceTiming.CARDS, now); c.timing.mark(SourceTiming.ACCEPT, now) }
                val v = if (light == null) open(t) else null
                var loaded = light ?: navigate(v!!, url, null, c.timing, onEarly = onEarly)
                if (loaded == null && v != null) {
                    log(c, listener, "p1 timeout ${navDiag[v].orEmpty()}, retry")
                    delay(retryDelay())
                    loaded = navigate(v, url, null, c.timing, onEarly = onEarly)
                }
                if (loaded == null) {
                    c.reason = StopReason.TIMEOUT
                    log(c, listener, "p1 timeout ${navDiag[v].orEmpty()}")
                    log(c, listener, c.timing.line())
                    listener.onProgress(c.source.id, SourceProgress(SourceStatus.TIMEOUT, 1, target, 0, 0, null, StopReason.TIMEOUT))
                    return
                }
                val data = if (v == null) loaded else withImagesIfNeeded(v, c, listener, url, prepare(v, c, listener, loaded))
                if (v != null) {
                    c.tabKeys = mainKeys(data)
                    // Karta pokazała listę, której lekki odczyt nie dał: niepowodzenie tej drogi.
                    if (tried && c.tabKeys.size >= MIN_COMPARE)
                        VideoSearchPrefs.saveRoute(prefs, c.source.id, VideoSearchPrefs.route(prefs, c.source.id).after(false, 0, System.currentTimeMillis()))
                }
                if (entry != null) {
                    val code = v?.pageResponse?.code ?: data.optInt("code")
                    val refused = v?.pageResponse?.challenge == true || code in REFUSED || code >= 500
                    if (!refused && !entryFits(entry, data, code)) {
                        sectionFailed(c, listener, entry, "entry http=$code items=${mainKeys(data).size}")
                        // Ten sam zły adres nie ma wrócić ze spisu strony.
                        SectionMemory.put(c.source.id, SectionKind.CATEGORY, entry.name, null)
                        c.entryFailed = true
                        return
                    }
                    entry.base = data.optString("url").ifEmpty { url }
                    entry.page = 1
                    if (!refused) learnSection(c, entry)
                }
                c.visited += PagePatterns.canonical(url)
                c.visited += PagePatterns.canonical(data.optString("url"))
                val rest = take(c, data, threshold, limitTotal, listener)
                val fresh = early.first + rest.first
                val accepted = early.second + rest.second
                c.lastJunk += earlyJunk
                EarlyResults.improved(shown, details(data)).takeIf { it.isNotEmpty() }?.let {
                    log(c, listener, "p1 completed after early: ${it.size}")
                    it.forEach { r -> c.known[PagePatterns.canonical(r.url)]?.result = r }
                    listener.onUpdate(it)
                }
                c.timing.mark(SourceTiming.SETTLED, SystemClock.elapsedRealtime())
                if (accepted > 0) VideoSearchPrefs.saveCooldown(prefs, c.source.id, null)
                c.page = 1
                c.goodUrl = data.optString("url").ifEmpty { url }
                c.lastData = data
                c.lastAdded = accepted
                c.firstItems = data.optJSONArray("items")?.length() ?: 0
                c.firstThumbs = LightPage.quality(images(data)).thumbs
                log(c, listener, "p1 items=${data.optJSONArray("items")?.length() ?: 0} new=$fresh match=$accepted junk=${c.lastJunk} next=${data.optString("next").ifEmpty { "-" }} pager=${data.optJSONArray("pl")?.length() ?: 0} more='${data.optString("more")}'")
                if (v != null) describe(v, c, listener, data)
                listener.onPage(c.source.id, PageReport(1, null, fresh, accepted))
                if (accepted == 0) {
                    val reason = explain(t, c, listener, data, fresh)
                    // Nierozpoznaną listę może jeszcze pokazać przewinięcie albo przycisk; w pozostałych przypadkach dalej nic nie ma.
                    if (reason != StopReason.UNKNOWN_LAYOUT) c.reason = reason
                }
                if (c.request.sorted && !c.reason.needsAttention) {
                    c.extras = findExtras(t, c, listener, data)
                    readExtras(t, c, listener, target, threshold, limitTotal, target)
                    if (c.found == 0 && !c.reason.needsAttention) searchAgain(t, c, listener, threshold, limitTotal)
                    if (c.reason == StopReason.NO_RESULTS && c.found + c.unsure > 0) c.reason = StopReason.END
                }
            } else if (!restore(t, c, listener)) {
                c.reason = StopReason.TIMEOUT
                progress(c, listener, SourceStatus.DONE, c.page, target)
                return
            } else {
                readExtras(t, c, listener, 1, threshold, limitTotal, target)
                if (ended != null && c.reason == StopReason.NONE) c.reason = ended
            }
            while (c.reason == StopReason.NONE) {
                if (c.found >= limitTotal) { c.reason = StopReason.LIMIT; break }
                if (c.page >= target) { c.reason = StopReason.PAGES; break }
                if (SystemClock.elapsedRealtime() > deadline) { c.reason = StopReason.TIMEOUT; break }
                val next = c.page + 1
                progress(c, listener, SourceStatus.LOADING, next, target)
                if (!advance(t, c, next, target, threshold, limitTotal, listener, deadline)) break
                c.page = next
                deadline = minOf(SystemClock.elapsedRealtime() + SOURCE_STALL_MS, started + SOURCE_MAX_MS)
            }
            if (c.found + c.unsure + c.other == 0 && c.page <= 1 && (c.reason == StopReason.NO_NEW || c.reason == StopReason.NO_PAGINATION)) c.reason = StopReason.UNKNOWN_LAYOUT
            if (firstRead) {
                c.timing.mark(SourceTiming.END, SystemClock.elapsedRealtime())
                log(c, listener, c.timing.line())
            }
            log(c, listener, "stop ${c.reason} pages=${c.page} found=${c.found}${if (c.request.sorted) " unsure=${c.unsure} other=${c.other}" else ""} mode=${c.mode ?: "-"} ms=${SystemClock.elapsedRealtime() - started}")
            progress(c, listener, SourceStatus.DONE, c.page.coerceAtLeast(1), target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            c.reason = StopReason.ERROR
            log(c, listener, "error ${e.javaClass.simpleName}: ${e.message?.take(120)}")
            listener.onProgress(c.source.id, SourceProgress(SourceStatus.FAILED, c.page, target, c.found + c.unsure, 0, c.mode, StopReason.ERROR))
        }
    }

    /**
     * Część stron podstawia adres miniatury dopiero po wczytaniu obrazka, a po błędzie wstawia wspólną zaślepkę. Gdy bez
     * obrazków lista jest pusta albo brakuje w niej miniatur ([LightPage.suspicious]), wczytuje stronę jeszcze raz w całości
     * i zapamiętuje, czy to pomogło, więc podwójne wczytanie zdarza się raz na stronę.
     */
    private suspend fun withImagesIfNeeded(v: ClintWebView, c: SourceCursor, listener: SearchListener, url: String, first: JSONObject): JSONObject {
        if (!v.skipHeavyContent || VideoSearchPrefs.needsImages(prefs, c.source.id) != null) return first
        if (!LightPage.suspicious(LightPage.quality(images(first)))) return first
        // Odczyt sprzed końca wczytywania nie może przesądzić na stałe, że strona potrzebuje obrazków.
        val light = if (first.optString("rs") == "complete") first else {
            loader.awaitComplete(v)
            evaluate(v)?.takeIf { it.optString("doc") == first.optString("doc") }?.let { prepare(v, c, listener, it) } ?: first
        }
        val before = LightPage.quality(images(light))
        if (!LightPage.suspicious(before)) return light
        val response = v.pageResponse
        if (response != null && (response.challenge || response.code >= 400)) return light
        if (before.items == 0 && act(v, "gate")?.let { it.optString("gate").isNotEmpty() || it.optBoolean("none") } == true) return light
        ClintGecko.setSkipHeavyContent(v, false)
        val full = navigate(v, url, light, patient = true)?.let { prepare(v, c, listener, it) }
        val after = full?.let { LightPage.quality(images(it)) }
        // Drugie wczytanie zawiodło: karta nie stoi już na dobrej stronie i przed klikaniem trzeba na nią wrócić.
        if (full == null) c.viewStale = true
        val helped = after != null && LightPage.better(after, before)
        log(c, listener, "p1 without images: items=${before.items} thumbs=${before.thumbs}, with images: items=${after?.items ?: -1} thumbs=${after?.thumbs ?: -1} needsImages=$helped")
        if (after != null && after.items > 0) VideoSearchPrefs.saveNeedsImages(prefs, c.source.id, helped)
        if (!helped) ClintGecko.setSkipHeavyContent(v, true)
        return full?.takeIf { helped || before.items == 0 } ?: light
    }

    /** Miniatury i długości z odczytu, po adresie filmu ([EarlyResults.improved]). */
    private fun details(data: JSONObject): Map<String, Pair<String, Int>> {
        val items = data.optJSONArray("items") ?: return emptyMap()
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }.filter { it.optString("u").isNotEmpty() }
            .associate { PagePatterns.canonical(it.optString("u")) to (it.optString("i") to it.optInt("d")) }
    }

    private fun images(data: JSONObject): List<String> =
        data.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.optString("i") } }.orEmpty()

    /** Dlaczego 1. strona nie dała żadnego pasującego filmu ([PageDiagnosis]). */
    private suspend fun explain(t: Tab, c: SourceCursor, listener: SearchListener, data: JSONObject, fresh: Int): StopReason {
        val v = t.view
        val gate = v?.let { act(it, "gate") }
        val response = v?.pageResponse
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
    private suspend fun restore(t: Tab, c: SourceCursor, listener: SearchListener): Boolean {
        val inPage = c.mode == PagingMode.BUTTON || c.mode == PagingMode.SCROLL
        val url = if (inPage) c.firstUrl else c.goodUrl
        if (c.light && !inPage && c.lastData != null) return true
        log(c, listener, "resume ${c.mode ?: "-"} from $url actions=${c.actions}")
        val v = open(t)
        c.viewStale = false
        var data = navigate(v, url, null)?.let { prepare(v, c, listener, it) } ?: return false
        if (inPage) {
            if (fast) loader.awaitComplete(v)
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
        t: Tab, c: SourceCursor, next: Int, pages: Int, threshold: Float, limitTotal: Int, listener: SearchListener, deadline: Long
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
        val learned = VideoSearchPrefs.learnedPaging(prefs, c.pagingId)
        // Pierwsza strona bez śladu dalszych: sprawdzanie tego w karcie trwa kilkanaście sekund, więc wynik zostaje zapamiętany.
        val plain = next == 2 && c.paging == PagingMode.AUTO && (learned == null || learned.showsNext) && !c.placeholder && c.found + c.unsure > 0 &&
            !good.optString("next").startsWith("http") && (good.optJSONArray("pl")?.length() ?: 0) == 0 && good.optString("more").isEmpty()
        if (plain && learned?.light == true) {
            log(c, listener, "p2 no next link (items=$goodItems), end")
            c.reason = StopReason.END
            return false
        }
        if (plain && VideoSearchPrefs.singlePage(prefs, c.pagingId)?.covers(goodItems, System.currentTimeMillis()) == true) {
            log(c, listener, "p2 known single page (items=$goodItems), end")
            c.reason = StopReason.END
            return false
        }
        val base = if (c.placeholder) listOf(PagingMode.URL, PagingMode.NEXT, PagingMode.BUTTON, PagingMode.SCROLL) else PagingMode.AUTO_ORDER
        val order = when {
            c.paging != PagingMode.AUTO -> listOf(c.paging)
            // Wybrany wcześniej sposób najpierw, a gdy przestanie działać, pozostałe jako zapas.
            c.mode != null -> listOf(c.mode!!) + (base - c.mode!!)
            learned != null -> listOf(learned.mode) + (base - learned.mode)
            else -> base
        }
        // Sprawdzony wzorzec adresu: następne strony pobierają się równolegle z tą, z każdą stroną o jedną więcej, najwyżej [MAX_AHEAD].
        fun startAhead(mode: PagingMode, pattern: PagePattern?, target: String) {
            val following = if (pattern == null) emptyList() else (1..minOf(next - 1, MAX_AHEAD)).map { it to pattern.urlFor(next + it, c.query) }
            val expected = following.mapTo(hashSetOf(PagePatterns.canonical(target))) { PagePatterns.canonical(it.second) }
            if (c.ahead.keys.any { it !in expected }) {
                c.aheadMissed = true
                c.ahead.values.forEach { it.cancel() }
                c.ahead.clear()
            }
            if (pattern == null || c.aheadMissed || c.checkedPage != null || !VideoSearchPrefs.twoPages(prefs)) return
            if ((c.mode != mode && learned?.mode != mode) || (c.patternUnverified && next == 2)) return
            for ((step, url) in following) {
                // Dalsze strony tylko wtedy, gdy zmieszczą się w limitach wyników i stron.
                if (next + step > pages || c.found + c.lastAdded * step >= limitTotal) break
                val key = PagePatterns.canonical(url)
                if (key == PagePatterns.canonical(target) || key in c.visited || key in c.ahead) continue
                c.ahead[key] = scope.async {
                    try { fetchRaw(t, url) } catch (e: CancellationException) { throw e } catch (e: Exception) { JSONObject().put("error", e.javaClass.simpleName) }
                }
            }
        }
        var applicable = false
        var current = good
        var dirty = false
        // Bez paginacji na stronie tryb URL sprawdza kolejno zgadywane wzorce adresu (tylko przy przejściu na 2. stronę).
        val known = if (PagingMode.URL in order) patternFor(c, good, learned) else null
        val guesses = if (known == null && next == 2 && PagingMode.URL in order && c.paging == PagingMode.AUTO)
            PagePatterns.guesses(good.optString("url"), good.optJSONArray("items")?.length() ?: 0, good.optBoolean("wp")).take(MAX_GUESSES) else emptyList()
        val steps: List<Pair<PagingMode, PagePattern?>> = order.flatMap { m ->
            if (m == PagingMode.URL && known == null && guesses.isNotEmpty()) guesses.map { m to it } else listOf(m to known)
        }
        var diagnosed = false
        var scrolled = false
        var missingPages = 0
        for ((mode, stepPattern) in steps) {
            if (SystemClock.elapsedRealtime() > deadline) { c.reason = StopReason.TIMEOUT; return false }
            val navigation = mode == PagingMode.NEXT || mode == PagingMode.URL
            // Klikanie i przewijanie wymagają karty.
            val v = if (navigation) t.view else open(t)
            if (!navigation && v != null && (dirty || c.viewStale)) {
                // Poprzednia próba przeszła na inny adres albo strony szły w tle: wracamy kartą na ostatnią dobrą stronę.
                current = navigate(v, c.goodUrl, current)?.let { prepare(v, c, listener, it) } ?: continue
                dirty = false
                c.viewStale = false
            }
            if (!navigation && fast && v != null) loader.awaitComplete(v)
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
                    startAhead(mode, known, target)
                    val ready = c.checkedPage?.takeIf { it.first == PagePatterns.canonical(target) }?.second
                    c.checkedPage = null
                    if (ready != null) log(c, listener, "p$next $mode reused from the pattern check")
                    val loaded = if (ready != null) ready to true else loadPage(t, c, listener, target, current, "p$next", retry = !guess)
                    fetched = loaded.second
                    if (!fetched) dirty = true
                    loaded.first
                }
                PagingMode.BUTTON -> clickMore(v!!, current, next, c, listener)?.also { applicable = true }
                PagingMode.SCROLL -> { applicable = true; scrolled = true; scrollMore(v!!, current) }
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
                if (mode == PagingMode.SCROLL && !diagnosed) { diagnosed = true; diagnose(v!!, c, listener, next) }
                continue
            }
            if (!fetched) current = attempt
            val unverified = known == null || (c.patternUnverified && next == 2)
            if (mode == PagingMode.URL && unverified && stepPattern != null && !verifyGuess(t, c, listener, stepPattern, next, attempt)) continue
            val (fresh, accepted) = take(c, attempt, threshold, limitTotal, listener)
            log(c, listener, "p$next $mode${if (fetched) " bg" else ""} items=${attempt.optJSONArray("items")?.length() ?: 0} new=$fresh match=$accepted junk=${c.lastJunk}")
            if (fresh == 0) {
                val guess = known == null && mode == PagingMode.URL
                if (!navigation || guess || (attempt.optJSONArray("items")?.length() ?: 0) == 0 || good.optString("more").isNotEmpty()) continue
                val moved = mainKeys(attempt) != mainKeys(good)
                val covered = c.extras.orEmpty().any { it.target in c.request.targets.indices && it.trusted && it.page > 0 && it.next == null }
                if (RepeatedPage.ends(moved, c.mode == mode, covered, attempt.optString("next").startsWith("http"), c.repeats)) {
                    log(c, listener, "p$next $mode only known videos, end")
                    c.reason = StopReason.END
                    return false
                }
                if (!moved) continue
                c.repeats++
                c.viewStale = fetched
                c.goodUrl = attempt.optString("url").ifEmpty { target!! }
                c.visited += PagePatterns.canonical(c.goodUrl)
                c.lastData = attempt
                c.lastAdded = 0
                listener.onPage(c.source.id, PageReport(next, mode, 0, 0))
                return true
            }
            c.repeats = 0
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
                remember(c, mode, learned, light = fetched)
            }
            listener.onPage(c.source.id, PageReport(next, mode, fresh, accepted))
            return true
        }
        c.reason = if (applicable) StopReason.NO_NEW else StopReason.NO_PAGINATION
        if (plain && scrolled) VideoSearchPrefs.saveSinglePage(prefs, c.pagingId, SinglePage(goodItems, System.currentTimeMillis()))
        return false
    }

    /**
     * Wczytuje stronę wyników [url]: najpierw w tle wewnątrz bieżącej strony ([fetchPage], bez przeładowania karty i bez
     * obrazków), a gdy to nic nie da (strona renderowana skryptem, blokada), pełnym wczytaniem karty. Przy [retry] pełne
     * wczytanie, które minęło czas, jest ponawiane raz. Zwraca (odczyt, czy przez pobranie w tle).
     */
    private suspend fun loadPage(
        t: Tab, c: SourceCursor, listener: SearchListener, url: String, previous: JSONObject?, label: String, retry: Boolean
    ): Pair<JSONObject?, Boolean> {
        c.lastCode = 0
        c.lastChallenge = false
        c.lastRetryAfter = ""
        fetchPage(t, c, listener, url, label)?.let { return it to true }
        // 404/410 przy pobraniu w tle: nie ma takiej strony, pełne wczytanie pokazałoby tylko stronę błędu z innymi filmami.
        // 429: serwer prosi o przerwę, więc nie pytamy go drugi raz tą samą stroną.
        if (c.lastCode == 404 || c.lastCode == 410 || c.lastCode == 429) return null to true
        // Pobranie się nie udało, a serwer nie odmówił na stałe: dalej już w karcie.
        val v = open(t)
        c.light = false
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
    private fun fetchReadScript(v: ClintWebView, id: String): String {
        val key = JSONObject.quote(id)
        val want = "{__bgvsWant:${wanted[v] ?: "[]"},__bgvsHint:${hints[v] ?: "null"}}"
        return "(function(){var F=window.__bgvsF||{};var st=F[$key];if(!st)return {error:'lost'};if(st.s==='pending')return {pending:true};" +
            "delete F[$key];if(st.s==='error')return {error:st.err||'error'};" +
            "var D=new DOMParser().parseFromString(st.html||'','text/html');var L=new URL(st.url);var W=$want;" +
            "var G=function(){return {visibility:'visible',display:'block',pointerEvents:'auto'};};" +
            "var r=(function(document,location,window,getComputedStyle){return $fetchPrefix;})(D,L,W,G)||{};" +
            "r.code=st.code;r.ra=st.ra||'';r.cf=!!st.cf;r.len=(st.html||'').length;r.rs='complete';r.fetched=true;r.url=st.url;return r;})()"
    }

    /** Pobranie strony [url] w tle (te same ciasteczka) i odczyt kafelków. Null, gdy się nie udało albo nie ma kafelków. */
    private suspend fun fetchPage(t: Tab, c: SourceCursor, listener: SearchListener, url: String, label: String): JSONObject? =
        fetchAny(t, c, listener, url, label)?.takeIf { it.optInt("code") in 200..299 && (it.optJSONArray("items")?.length() ?: 0) > 0 }

    /** Jak [fetchPage], ale zwraca też odczyt strony bez filmów i odmowy (kod w `code`). */
    private suspend fun fetchAny(t: Tab, c: SourceCursor, listener: SearchListener, url: String, label: String): JSONObject? {
        val waiting = c.ahead[PagePatterns.canonical(url)]
        val r = waiting?.await()?.takeIf { !it.has("error") } ?: fetchRaw(t, url)
        c.ahead.remove(PagePatterns.canonical(url))
        val how = (if (t.view == null) "light" else "bg") + if (waiting != null) " ahead" else ""
        if (r.has("error")) { log(c, listener, "$label $how error ${r.optString("error").take(60)} ms=${r.optInt("ms")}"); return null }
        c.lastCode = r.optInt("code")
        c.lastChallenge = r.optBoolean("cf")
        c.lastRetryAfter = r.optString("ra")
        log(c, listener, "$label $how code=${r.optInt("code")} len=${r.optInt("len")} items=${r.optJSONArray("items")?.length() ?: 0} next=${if (r.optString("next").startsWith("http")) "yes" else "-"} pager=${r.optJSONArray("pl")?.length() ?: 0} ms=${r.optInt("ms")}")
        return r
    }

    /** Samo pobranie i odczyt, bez zmiany stanu strony: w karcie jej własnym zapytaniem, bez karty przez [LightReader]. */
    private suspend fun fetchRaw(t: Tab, url: String): JSONObject {
        val v = t.view ?: return LightReader.read(url, wantedNames(t.cursor), hintOf(t.cursor))
        val started = SystemClock.elapsedRealtime()
        fun error(text: String) = JSONObject().put("error", text).put("ms", SystemClock.elapsedRealtime() - started)
        val id = act(v, "fetch", url)?.optString("id").orEmpty()
        if (id.isEmpty()) return error("n/a")
        while (SystemClock.elapsedRealtime() - started < FETCH_TIMEOUT_MS) {
            delay(FETCH_POLL_MS)
            val r = evaluate(v, fetchReadScript(v, id)) ?: continue
            if (r.optBoolean("pending")) continue
            return r.put("ms", SystemClock.elapsedRealtime() - started)
        }
        return error("timeout")
    }

    /** Jak [itemKeys], tylko główna lista. */
    internal fun mainKeys(data: JSONObject): Set<String> {
        val items = data.optJSONArray("items") ?: return emptySet()
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }.filter { it.optInt("g") == 0 }.mapTo(HashSet()) { PagePatterns.canonical(it.optString("u")) }
    }

    /** Klucze ([PagePatterns.canonical]) pozycji z odczytu strony. */
    internal fun itemKeys(data: JSONObject): Set<String> {
        val items = data.optJSONArray("items") ?: return emptySet()
        val out = HashSet<String>()
        for (i in 0 until items.length()) items.optJSONObject(i)?.optString("u")?.takeIf { it.isNotEmpty() }?.let { out += PagePatterns.canonical(it) }
        return out
    }

    /**
     * Sprawdza zgadnięty wzorzec, zanim jego wyniki trafią na listę: strona [next] musi mieć nowe pozycje, a strona
     * [next]+1 inne niż [next]. Gdy serwer ignoruje numer (np. `/page/2/` i `/page/3/` dają to samo), wzorzec odpada.
     */
    private suspend fun verifyGuess(t: Tab, c: SourceCursor, listener: SearchListener, pattern: PagePattern, next: Int, page: JSONObject): Boolean {
        val keys = itemKeys(page)
        if (keys.none { it !in c.seen }) {
            log(c, listener, "p$next URL guess items=${keys.size} new=0")
            return false
        }
        val checkUrl = pattern.urlFor(next + 1, c.query)
        val check = loadPage(t, c, listener, checkUrl, page, "p${next + 1}", retry = false).first
        val checkKeys = check?.let { itemKeys(it) }.orEmpty()
        val ok = checkKeys.isNotEmpty() && checkKeys != keys && checkKeys.any { it !in keys && it !in c.seen }
        val why = if (check == null && c.lastCode in 400..599) "rejected (http ${c.lastCode})" else "rejected (page number ignored)"
        log(c, listener, "p$next URL guess check p${next + 1} items=${checkKeys.size} ${if (ok) "ok" else why}")
        if (ok) c.checkedPage = PagePatterns.canonical(checkUrl) to check!!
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
        if (c.placeholder) return c.source.pattern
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
    private fun remember(c: SourceCursor, mode: PagingMode, previous: LearnedPaging?, light: Boolean) {
        if (c.paging != PagingMode.AUTO) return
        // Adres działu ma w sobie jego skrót, a nie wpisaną nazwę, więc z jednego działu nie da się wyliczyć adresów innego.
        val pattern = if (mode == PagingMode.URL && !c.placeholder && c.entry == null) {
            c.pattern?.let { p -> PagePatterns.generalize(p.template, c.query)?.let { p.copy(template = it) } ?: p.takeIf { it.template.contains("{q") } }
        } else null
        val learned = LearnedPaging(mode, pattern, mode == PagingMode.NEXT && (light || (previous?.mode == mode && previous.light)))
        if (learned != previous) VideoSearchPrefs.saveLearnedPaging(prefs, c.pagingId, learned)
    }

    /**
     * Dopasowuje nowe pozycje z odczytu [data] i oddaje zaakceptowane. Zwraca (nowe pozycje, zaakceptowane).
     * Pozycje pasujące, które nie zmieściły się w limicie, nie są oznaczane jako widziane: „Załaduj więcej” je dociągnie.
     * Zaakceptowane trafiają też do [shown], gdy podano tę listę. [extra] to czytana lista dodatkowa: filmy z głównej
     * listy zaufanego działu są potwierdzone, także te już pokazane jako niepotwierdzone.
     */
    private fun take(
        c: SourceCursor, data: JSONObject, threshold: Float, limitTotal: Int, listener: SearchListener, shown: MutableList<SearchResult>? = null,
        asked: ExtraList? = null
    ): Pair<Int, Int> {
        val extra = asked ?: c.entry
        val items = data.optJSONArray("items") ?: return 0 to 0
        var fresh = 0
        var junk = 0
        val candidates = ArrayList<Pair<String, SearchResult>>()
        val batchKeys = HashSet<String>()
        val raised = ArrayList<KnownVideo>()
        val hinted = ArrayList<SearchResult>()
        // Przy „nic nie znaleziono” strona podsuwa inne filmy; liczą się tylko z własnym dowodem.
        val offered = asked == null && c.entry == null && data.optBoolean("none") && (0 until items.length()).none { i -> items.optJSONObject(i)?.optString("t").orEmpty().let { VideoSearchMatcher.hasAll(c.query, it) || NameMatcher.title(c.query, it) != NameFit.NO } }
        val proves = extra?.proves.orEmpty()
        val catalog = SiteCatalogs.get(c.source.id)
        val ownList = ResultFilter.mostlyOwn((0 until items.length()).mapNotNull { items.optJSONObject(it)?.optString("u")?.takeIf { u -> u.isNotEmpty() } }, c.source.host)
        val dates = FilmDates.listed((0 until items.length()).map { items.optJSONObject(it)?.optString("p").orEmpty() }, FilmDates.today())
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val itemUrl = o.optString("u")
            val title = o.optString("t")
            if (itemUrl.isEmpty() || title.isEmpty()) continue
            val key = PagePatterns.canonical(itemUrl)
            if (!batchKeys.add(key)) continue
            if (key in c.seen) {
                if (proves.isNotEmpty() && o.optInt("g") == 0) c.known[key]?.takeIf { it.sections.addAll(proves) }?.let { raised += it }
                if (extra?.hint == true) c.known[key]?.takeIf { it.shown && it.result.proof == Proof.UNSURE && !it.result.hinted }?.let { it.result = it.result.copy(hinted = true); hinted += it.result }
                continue
            }
            if (ResultFilter.isJunk(itemUrl, c.source.host, o.optInt("g"), ownList)) {
                junk++
                c.seen += key
                continue
            }
            fresh++
            val position = if (o.optInt("g") > 0) 0 else if (asked != null) SearchResult.UNRANKED else { c.position++; if (c.source.trustOrder) c.position else SearchResult.UNRANKED }
            val people = VideoSearchPrefs.strings(o.optJSONArray("a"))
            val tags = VideoSearchPrefs.strings(o.optJSONArray("k"))
            val categories = VideoSearchPrefs.strings(o.optJSONArray("y")).let { catalog?.withParents(it) ?: it }
            if (c.request.sorted) {
                val side = o.optInt("g") > 0 || offered
                val sections = if (side) emptySet() else proves + c.members[key].orEmpty()
                val judged = c.request.judge(title, people, labelsFor(c, tags, categories), sections, side, categories = categories)
                if (extra?.member == true && judged?.proof?.confirmed != true) {
                    // Sama kategoria nie mówi, że film pasuje; przyda się, gdy trafi on na listę inną drogą.
                    if (side || !c.members.getOrPut(key) { HashSet() }.addAll(proves)) fresh--
                    continue
                }
                if (judged == null) { c.seen += key; continue }
                val result = SearchResult(itemUrl, title, o.optString("i"), o.optInt("d"), c.source.id, c.source.name, judged.score, position, people, tags, judged.proof, sections, hinted = extra?.hint == true, added = dates[i], categories = categories, preview = o.optString("v"))
                c.known[key] = KnownVideo(result, side, false).also { it.sections += sections }
                candidates += key to result
                continue
            }
            var score = maxOf(VideoSearchMatcher.score(c.query, title), c.request.fieldScore(title, people, tags + categories))
            // Boczne listy (polecane, podobne) są mniej wiarygodne niż główna lista wyników strony.
            if (o.optInt("g") > 0) score -= 0.15f * o.optInt("g").coerceAtMost(2)
            if (score < threshold) {
                c.seen += key
                continue
            }
            candidates += key to SearchResult(itemUrl, title, o.optString("i"), o.optInt("d"), c.source.id, c.source.name, score.coerceIn(0f, 1f), position, people, tags, added = dates[i], categories = categories, preview = o.optString("v"))
        }
        c.lastJunk = junk
        if (hinted.isNotEmpty()) listener.onUpdate(hinted)
        if (c.request.sorted) return fresh to deliver(c, candidates, raised, limitTotal, listener, shown)
        val room = (limitTotal - c.found).coerceAtLeast(0)
        val accepted = candidates.sortedByDescending { it.second.score }.take(room)
        accepted.forEach { c.seen += it.first }
        c.found += accepted.size
        if (accepted.isNotEmpty()) {
            val batch = accepted.map { it.second }
            c.timing.mark(SourceTiming.FIRST, SystemClock.elapsedRealtime())
            shown?.addAll(batch)
            listener.onBatch(batch)
        }
        return fresh to accepted.size
    }

    /**
     * Oddaje filmy w trybie osoby i tagu. Limit dotyczy potwierdzonych; niepotwierdzone i wskazujące kogoś innego mają
     * osobne, takie same, żeby nie zajmowały ich miejsca. [raised] to filmy, które potwierdził właśnie czytany dział.
     * Zwraca liczbę pasujących, także tych ponad limit, bo tylko ona mówi, czy warto czytać dalej.
     */
    private fun deliver(
        c: SourceCursor, candidates: List<Pair<String, SearchResult>>, raised: List<KnownVideo>, limitTotal: Int, listener: SearchListener, shown: MutableList<SearchResult>?
    ): Int {
        val batch = ArrayList<SearchResult>()
        val updated = ArrayList<SearchResult>()
        var confirmed = 0
        for (k in raised) {
            val old = k.result
            val judged = c.request.judge(old.title, old.people, labelsFor(c, old.tags, old.categories), k.sections, k.side, categories = old.categories) ?: continue
            if (judged.proof == old.proof || !judged.proof.confirmed || old.proof.confirmed) {
                // Dział jest dowodem na potem: resztę warunków może potwierdzić strona filmu.
                k.result = old.copy(sections = k.sections.toSet())
                if (k.shown && !old.proof.confirmed) updated += k.result
                continue
            }
            if (!k.shown && c.found >= limitTotal) continue
            k.result = old.copy(proof = judged.proof, score = judged.score, sections = k.sections.toSet())
            if (k.shown) { updated += k.result; if (old.proof.hidden) c.other-- else c.unsure-- } else batch += k.result
            k.shown = true
            c.found++
            confirmed++
        }
        for ((key, r) in candidates.sortedByDescending { it.second.score }) {
            val full = when {
                r.proof.confirmed -> c.found >= limitTotal
                r.proof.hidden -> c.other >= limitTotal
                else -> c.unsure >= limitTotal
            }
            // Potwierdzone ponad limit dociągnie „Załaduj więcej”, więc nie są oznaczane jako widziane.
            if (full && r.proof.confirmed) { c.known.remove(key); continue }
            c.seen += key
            if (full) continue
            if (r.proof.confirmed) c.found++ else if (r.proof.hidden) c.other++ else c.unsure++
            c.known[key]?.shown = true
            batch += r
        }
        if (batch.isNotEmpty()) {
            c.timing.mark(SourceTiming.FIRST, SystemClock.elapsedRealtime())
            shown?.addAll(batch)
            listener.onBatch(batch)
        }
        if (updated.isNotEmpty()) listener.onUpdate(updated)
        return confirmed + candidates.count { !it.second.proof.hidden }
    }

    /** Tagi filmu do oceny; przy szukaniu tagu na stronie, która ma same kategorie, liczą się one ([SearchRequest.tagLabels]). */
    private fun labelsFor(c: SourceCursor, tags: List<String>, categories: List<String>): List<String> {
        if (c.request.mode != SearchMode.TAG || tags.isNotEmpty()) return tags
        val fields = SiteFieldsStore.get(prefs, c.source.id)
        val template = VideoSearchPrefs.section(prefs, c.source.id, SectionKind.TAG).template
        val own = FilmField.TAGS in fields.list || FilmField.TAGS in fields.film || SiteCatalogs.get(c.source.id)?.has(SectionKind.TAG) == true || template.isNotEmpty() && !SectionPatterns.borrowed(template, SectionKind.TAG)
        return SearchRequest.tagLabels(tags, categories, own)
    }

    /** Działy szukanych nazw i zapytania o pozostałe osoby („Dowolna”), po pierwszej stronie zwykłych wyników [data]. */
    private suspend fun findExtras(t: Tab, c: SourceCursor, listener: SearchListener, data: JSONObject): List<ExtraList> {
        val out = ArrayList<ExtraList>()
        val kind = SectionKind.of(c.request.mode)
        val names = c.request.targets
        // Przy słowach z tytułu strona szuka właśnie ich, a tag tylko zawęża wyniki.
        if (c.request.mode == SearchMode.TITLE) return conditionLists(c, listener, data, out)
        c.results = data
        if (c.entry != null) {
            names.drop(1).forEachIndexed { i, n -> addressOf(c, kind, n)?.let { (url, template) -> out += ExtraList("s${i + 2}", i + 1, n, url, template, learned = true, named = template.isEmpty()) } }
            return out + conditionLists(c, listener, data, out)
        }
        c.request.narrowText?.let { out += ExtraList("words", ExtraList.NO_TARGET, it, c.source.urlFor(it, 1), once = true) }
        c.request.tagText?.let { out += ExtraList("tag", ExtraList.NO_TARGET, it, c.source.urlFor(it, 1), once = true, hint = true) }
        if (VideoSearchPrefs.useSections(prefs)) {
            val manual = c.source.sectionTemplate(kind)
            val learned = VideoSearchPrefs.section(prefs, c.source.id, kind)
            val template = manual.ifEmpty { learned.last.ifEmpty { learned.template }.takeUnless { SectionPatterns.otherKind(it, kind) || SectionPatterns.borrowed(it, kind) && SiteCatalogs.get(c.source.id)?.has(kind) == true }.orEmpty() }
            if (template.isNotEmpty()) {
                names.forEachIndexed { i, n ->
                    val built = SectionPatterns.urlFor(template, n)
                    // Prawdziwy adres tej nazwy jest pewniejszy niż zbudowany ze wzorca: tag bywa np. kategorią.
                    val known = if (manual.isEmpty()) SiteCatalogs.address(c.source.id, kind, n)?.takeIf { PagePatterns.canonical(it) != PagePatterns.canonical(built) } else null
                    out += if (known != null) ExtraList("s${i + 1}", i, n, known, learned = true, named = true) else ExtraList("s${i + 1}", i, n, built, template, learned = manual.isEmpty())
                }
            } else {
                val saved = names.mapIndexedNotNull { i, n -> SiteCatalogs.address(c.source.id, kind, n)?.let { SectionLink(i, it, named = true) } }
                val further = System.currentTimeMillis() >= learned.retryAt && names.any { !SectionMemory.missing(c.source.id, kind, it) }
                val found = if (saved.size == names.size) saved else discover(t, c, listener, data, kind, further) + saved
                out += sectionLists(c, kind, found, "")
                val lists = indexLinks(data, kind).isNotEmpty()
                val asked = data.optBoolean("wp") || c.known.values.any { !it.side && it.result.proof.confirmed }
                if (further && !c.lastChallenge && c.lastCode in 200..299) names.indices.filter { i -> found.none { it.target == i } }.forEach { SectionMemory.put(c.source.id, kind, names[it], null) }
                // Strona ze spisem ma działy, tylko nie dla tej nazwy, więc całej strony to nie dotyczy.
                if (found.isEmpty() && asked && further && !lists)
                    VideoSearchPrefs.saveSection(prefs, c.source.id, kind, LearnedSection(retryAt = System.currentTimeMillis() + LearnedSection.RETRY_MS))
                log(c, listener, "sections found: ${out.count { it.isSection }} patterns=${out.count { it.template.isNotEmpty() }}")
            }
        }
        out += conditionLists(c, listener, data, out)
        if (c.request.anyTarget) names.drop(1).forEachIndexed { i, n -> out += ExtraList("q${i + 2}", ExtraList.NO_TARGET, n, c.source.urlFor(n, 1)) }
        return out
    }

    /**
     * Listy, które pomagają połączyć szukaną nazwę z dodatkową kategorią lub tagiem, od najpewniejszych: filtry samej strony, lista
     * WordPressa z oboma warunkami naraz (jej filmy i tak potwierdzają dopiero dane filmu), a gdy strona nie ma działu
     * szukanej osoby albo nie podaje kategorii przy filmach, dział samej kategorii. [lists]: działy szukanych nazw.
     */
    private fun conditionLists(c: SourceCursor, listener: SearchListener, data: JSONObject, lists: List<ExtraList>): List<ExtraList> {
        // Sam tag przy aktorce działa jak dotąd: jego filmy wskazuje zapytanie z tagiem, a potwierdza strona filmu.
        val wanted = c.request.conditions.takeIf { c.request.categories.isNotEmpty() || c.request.mode == SearchMode.CATEGORY }.orEmpty()
        if (wanted.isEmpty() || !VideoSearchPrefs.useSections(prefs)) return emptyList()
        val out = ArrayList(filterLists(c, data, c.entry?.target ?: ExtraList.NO_TARGET))
        if (data.optBoolean("wp")) {
            fun slugs(kind: SectionKind) = wanted.filter { it.kind == kind }.map { ExtraLists.slug(SiteCatalogs.address(c.source.id, kind, it.name), it.name) }
            val from = listOfNotNull(c.entry?.base ?: c.source.urlFor(c.query, 1), lists.firstOrNull { it.isSection }?.address?.takeIf { it.isNotEmpty() })
            from.forEachIndexed { i, url -> ExtraLists.wordPressFilter(url, slugs(SectionKind.CATEGORY), slugs(SectionKind.TAG))?.let { out += ExtraList("w${i + 1}", ExtraList.NO_TARGET, c.query, it, hint = true) } }
        }
        val fields = SiteFieldsStore.get(prefs, c.source.id)
        val alone = c.entry == null && lists.none { it.isSection }
        for (w in wanted) {
            if (!alone && !fields.lacks(w.kind.field, System.currentTimeMillis())) continue
            val (url, template) = addressOf(c, w.kind, w.name) ?: continue
            out += ExtraList("m${w.at}", w.at, w.name, url, template, named = template.isEmpty(), kind = w.kind, member = true)
        }
        log(c, listener, "conditions=${wanted.size} filters=${out.count { it.base0 != null }} wp=${out.count { it.hint }} members=${out.count { it.member }}")
        return out
    }

    /** Filtry strony [data] z nazwami dodatkowych warunków; [also]: numer nazwy, której działem jest ta strona. */
    private fun filterLists(c: SourceCursor, data: JSONObject, also: Int): List<ExtraList> {
        val a = data.optJSONArray("fl") ?: return emptyList()
        val first = c.request.targets.size
        val keys = mainKeys(data)
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            c.request.conditions.getOrNull(o.optInt("n") - first)?.let { ExtraList("f${it.at}", it.at, it.name, o.optString("u"), kind = it.kind, base0 = keys, also = also) }
        }.distinctBy { it.target }
    }

    /** Listy z adresów [found], najwyżej dwa adresy na nazwę: dział właściwego rodzaju i zapas. */
    private fun sectionLists(c: SourceCursor, kind: SectionKind, found: List<SectionLink>, suffix: String): List<ExtraList> = found.groupBy { it.target }.flatMap { (i, links) ->
        val name = c.request.targets[i]
        links.distinctBy { PagePatterns.canonical(it.url) }.sortedWith(compareBy({ SectionPatterns.rank(it.url, kind) }, { !SectionPatterns.exact(it.url, name) })).take(2)
            .map { ExtraList("s${i + 1}$suffix", i, name, it.url, SectionPatterns.derive(it.url, name).orEmpty(), learned = true, named = it.named, fresh = true) }
    }

    /** Zapamiętany adres działu [x] zawiódł: szuka prawdziwego na stronie, raz na nazwę. */
    private suspend fun otherSections(t: Tab, c: SourceCursor, listener: SearchListener, x: ExtraList): List<ExtraList> {
        val data = c.results ?: return emptyList()
        if (x.target !in c.request.targets.indices) return emptyList()
        val kind = SectionKind.of(c.request.mode)
        if (SectionMemory.missing(c.source.id, kind, x.name)) return emptyList()
        val saved = VideoSearchPrefs.section(prefs, c.source.id, kind).template
        // Zawiódł wzorzec użyty ostatnio, a nie zwykły dla tej strony: najpierw ten zwykły.
        if (x.template.isNotEmpty() && saved.isNotEmpty() && saved != x.template && !SectionPatterns.otherKind(saved, kind))
            return listOf(ExtraList("${x.label}a", x.target, x.name, SectionPatterns.urlFor(saved, x.name), saved, learned = true))
        val bad = PagePatterns.canonical(x.address)
        val found = discover(t, c, listener, data, kind, searchFurther = true, only = x.target, skip = bad)
        val refused = c.lastChallenge || c.lastCode in REFUSED
        if (found.isEmpty() && !refused) SectionMemory.put(c.source.id, kind, x.name, null)
        return sectionLists(c, kind, found, "b").also { log(c, listener, "${x.label} other sections: ${it.size}") }
    }

    /**
     * Szuka linków do działów: na stronie wyników, a gdy ich tam nie ma ([searchFurther]) w spisie WordPressa, na stronach
     * najwyżej [SECTION_FILMS] filmów z nazwą w tytule i w spisach działów. [only]: tylko tej nazwy,
     * [skip]: adres, który już zawiódł.
     */
    private suspend fun discover(t: Tab, c: SourceCursor, listener: SearchListener, data: JSONObject, kind: SectionKind, searchFurther: Boolean, only: Int? = null, skip: String = ""): List<SectionLink> {
        val videos = itemKeys(data) + c.seen
        fun fits(l: SectionLink) = l.target in c.request.targets.indices && (only == null || l.target == only) && SectionPatterns.usable(l.url) && PagePatterns.canonical(l.url) != skip
        fun links(page: JSONObject): List<SectionLink> {
            val a = page.optJSONArray("sl")
            return (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }.map { SectionLink(it.optInt("n"), it.optString("u"), it.optInt("x") == 1) }
                .filter { l -> fits(l) && PagePatterns.canonical(l.url) !in videos && PagePatterns.canonical(l.url) !in c.visited &&
                    PagePatterns.canonical(l.url) != PagePatterns.canonical(c.source.urlFor(c.request.targets[l.target], 1)) }
        }
        // Niektóre strony same przenoszą z wyszukiwania do działu osoby.
        if (PagePatterns.canonical(c.goodUrl) != PagePatterns.canonical(c.firstUrl) && SectionPatterns.usable(c.goodUrl) && SectionPatterns.names(c.goodUrl, c.query))
            listOf(SectionLink(0, c.goodUrl)).filter { fits(it) }.takeIf { it.isNotEmpty() }?.let { return it }
        links(data).takeIf { it.isNotEmpty() }?.let { return it }
        if (!searchFurther) return emptyList()
        if (data.optBoolean("wp")) {
            val origin = Regex("^https?://[^/]+").find(c.goodUrl)?.value
            val name = c.request.targets[only ?: 0]
            val terms = if (origin == null) emptyList() else try {
                val answer = GeckoFetch.get("$origin/wp-json/wp/v2/search?type=term&per_page=20&_fields=title,url&search=" + java.net.URLEncoder.encode(name, "UTF-8"), c.goodUrl, 200_000)
                log(c, listener, "sections wp code=${answer.code}")
                ExtraLists.wordPressTerms(String(answer.bytes, Charsets.UTF_8), name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log(c, listener, "sections wp ${e.javaClass.simpleName}")
                emptyList()
            }
            // Spis WordPressa podaje nazwę razem z adresem, który może wyglądać inaczej.
            terms.map { SectionLink(only ?: 0, it, named = true) }.filter { fits(it) }.takeIf { it.isNotEmpty() }?.let { return it }
        }
        // Film niepewny też wystarczy: dział i tak musi potwierdzić nazwę w swoim adresie i nagłówku.
        val films = c.known.values.filter { k -> !k.side && (k.result.proof.confirmed || c.request.targets.any { NameMatcher.title(it, k.result.title) != NameFit.NO }) }
        for (video in films.sortedBy { !it.result.proof.confirmed }.take(SECTION_FILMS)) {
            val page = fetchAny(t, c, listener, video.result.url, "sections video") ?: continue
            if (page.optInt("code") !in 200..299) return emptyList()
            links(page).takeIf { it.isNotEmpty() }?.let { return it }
        }
        for (index in indexLinks(data, kind).take(2)) {
            var url = index
            for (n in 1..SECTION_INDEX_PAGES) {
                delay(SECTION_PAUSE_MS)
                val page = fetchAny(t, c, listener, url, "sections index p$n") ?: break
                if (page.optInt("code") !in 200..299) { if (page.optInt("code") == 404) break else return emptyList() }
                links(page).takeIf { it.isNotEmpty() }?.let { return it }
                url = ExtraLists.nextPage(index, url, page, n) ?: break
            }
        }
        return emptyList()
    }

    /** Spisy działów rodzaju [kind], do których prowadzą linki strony [page]; „tagi” są zwykle pełniejsze niż „kategorie”. */
    private fun indexLinks(page: JSONObject, kind: SectionKind): List<String> =
        VideoSearchPrefs.strings(page.optJSONObject("ix")?.optJSONArray(kind.key)).sortedBy { if ("tag" in it.substringAfterLast('/').ifEmpty { it.trimEnd('/').substringAfterLast('/') }.lowercase()) 0 else 1 }

    /** Czyta z każdej dodatkowej listy najwyżej [pages] kolejnych stron. */
    private suspend fun readExtras(t: Tab, c: SourceCursor, listener: SearchListener, pages: Int, threshold: Float, limitTotal: Int, target: Int) {
        val lists = ArrayList(c.extras ?: return)
        val deadline = SystemClock.elapsedRealtime() + SOURCE_STALL_MS
        var at = 0
        while (at < lists.size) {
            val x = lists[at++]
            // Zapasowy adres działu nie jest potrzebny, gdy pierwszy okazał się dobry.
            if (x.isSection && x.page == 0 && lists.any { it !== x && it.target == x.target && it.trusted }) x.next = null
            var read = 0
            val most = if (x.member) maxOf(pages, MEMBER_PAGES) else pages
            while (read < most && c.found < limitTotal && SystemClock.elapsedRealtime() < deadline) {
                val url = x.next ?: break
                progress(c, listener, SourceStatus.LOADING, c.page.coerceAtLeast(1), target)
                val (data, fetched) = loadPage(t, c, listener, url, null, "${x.label} p${x.page + 1}", retry = false)
                if (!fetched) c.viewStale = true
                x.next = null
                if (data == null) {
                    if (c.lastCode == 429 || c.lastChallenge) {
                        pause(c, listener, c.lastCode, c.lastChallenge, c.lastRetryAfter)
                        c.reason = StopReason.BLOCKED
                        return
                    }
                    if (x.page == 0 && (c.lastCode == 404 || c.lastCode == 410)) sectionFailed(c, listener, x, "http ${c.lastCode}")
                    break
                }
                if (x.page == 0) x.base = data.optString("url").ifEmpty { url }
                if (x.page == 0 && x.isSection && !checkSection(c, listener, x, data)) break
                // Dział osoby bywa z własnymi filtrami: zawężona nimi lista ma od razu oba warunki.
                if (x.page == 0 && x.trusted && x.target in c.request.targets.indices && c.request.categories.isNotEmpty())
                    filterLists(c, data, x.target).filter { f -> lists.none { it.address == f.address } }.let { lists += it; c.extras = c.extras.orEmpty() + it }
                x.page++
                read++
                val (fresh, accepted) = take(c, data, threshold, limitTotal, listener, asked = x)
                log(c, listener, "${x.label} p${x.page} items=${data.optJSONArray("items")?.length() ?: 0} new=$fresh match=$accepted trusted=${x.trusted} found=${c.found} unsure=${c.unsure} other=${c.other}")
                val next = ExtraLists.nextPage(x.base, data.optString("url").ifEmpty { url }, data, x.page)
                // Strona bez niczego nowego i pasującego to koniec listy albo serwer, który pomija numer strony.
                x.next = next?.takeIf { !x.once && (fresh > 0 || accepted > 0) }
            }
            if (x.failed && !x.fresh) {
                val other = otherSections(t, c, listener, x)
                lists += other
                c.extras = c.extras.orEmpty() + other
            }
            x.failed = false
        }
    }

    /** Sprawdza pierwszą stronę działu i zapamiętuje jego adres. False: to nie ten dział, więc jego filmów nie bierzemy. */
    private fun checkSection(c: SourceCursor, listener: SearchListener, x: ExtraList, data: JSONObject): Boolean {
        if (x.base0 != null) {
            x.trusted = mainKeys(data).let { it.isNotEmpty() && it != x.base0 }
            log(c, listener, "${x.label} site filter works=${x.trusted}")
            return x.trusted
        }
        if (!ExtraLists.belongsTo(x.name, data.optString("url"), data.optString("title"), data.optString("hd"), x.template, if (x.named) x.address else "")) {
            sectionFailed(c, listener, x, "other page")
            return false
        }
        val items = data.optJSONArray("items")
        val main = (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }.filter { it.optInt("g") == 0 }
        if (main.isEmpty()) { sectionFailed(c, listener, x, "empty"); return false }
        // Największa lista na stronie bywa listą polecanych. Potwierdza ją film znany ze zwykłych wyników albo z własnym dowodem.
        x.trusted = (x.member && x.named) || main.any { o ->
            c.known[PagePatterns.canonical(o.optString("u"))]?.side == false ||
                c.request.judgeOne(x.target, o.optString("t"), VideoSearchPrefs.strings(o.optJSONArray("a")), VideoSearchPrefs.strings(o.optJSONArray("k")), categories = VideoSearchPrefs.strings(o.optJSONArray("y"))).confirmed
        }
        // Dział osoby z dokładnie tą nazwą, w którym większość tytułów ją wymienia, to jej lista. Bez tego aktorka z jednym imieniem nie miałaby żadnego dowodu.
        if (!x.trusted && x.kind == null && SectionKind.of(c.request.mode) == SectionKind.PERSON && main.count { NameMatcher.title(x.name, it.optString("t")) != NameFit.NO } * 2 > main.size) x.trusted = true
        if (!x.trusted) log(c, listener, "${x.label} list not confirmed")
        else learnSection(c, x)
        return true
    }

    /** Zapamiętuje adres działu [x], który okazał się dobry. */
    private fun learnSection(c: SourceCursor, x: ExtraList) {
        if (!x.learned) return
        val kind = x.kind ?: SectionKind.of(c.request.mode)
        val before = VideoSearchPrefs.section(prefs, c.source.id, kind)
        val saved = before.template
        // Dział innego rodzaju albo spoza zapamiętanego wzorca jest dobry tylko dla tej nazwy.
        val fits = x.template.isNotEmpty() && !SectionPatterns.otherKind(x.template, kind)
        val general = fits && !SectionPatterns.borrowed(x.template, kind) && (saved.isEmpty() || saved == x.template || SectionPatterns.otherKind(saved, kind) || SectionPatterns.borrowed(saved, kind))
        if (general) VideoSearchPrefs.saveSection(prefs, c.source.id, kind, LearnedSection(x.template))
        else {
            if (x.base.isNotEmpty()) SectionMemory.put(c.source.id, kind, x.name, x.base)
            if (fits && before.last != x.template) VideoSearchPrefs.saveSection(prefs, c.source.id, kind, before.copy(last = x.template))
        }
    }

    private fun sectionFailed(c: SourceCursor, listener: SearchListener, x: ExtraList, why: String) {
        log(c, listener, "${x.label} rejected: $why")
        if (!x.isSection || !x.learned) return
        val kind = x.kind ?: SectionKind.of(c.request.mode)
        x.failed = true
        SectionMemory.forget(c.source.id, kind, x.name)
        val saved = VideoSearchPrefs.section(prefs, c.source.id, kind)
        // Liczą się tylko niepowodzenia zapamiętanego wzorca, nie adresu znalezionego przed chwilą.
        if (saved.template.isNotEmpty() && saved.template == x.template) VideoSearchPrefs.saveSection(prefs, c.source.id, kind, saved.failedFor(x.name))
        else if (saved.last.isNotEmpty() && saved.last == x.template) VideoSearchPrefs.saveSection(prefs, c.source.id, kind, saved.copy(last = ""))
    }

    /** Żaden film nie jest potwierdzony: jedno dodatkowe zapytanie z nazwiskiem zapisanym łącznie. */
    private suspend fun searchAgain(t: Tab, c: SourceCursor, listener: SearchListener, threshold: Float, limitTotal: Int) {
        val text = c.request.fallbackText ?: return
        val again = ExtraList("again", ExtraList.NO_TARGET, text, c.source.urlFor(text, 1))
        c.extras = c.extras.orEmpty() + again
        readExtras(t, c, listener, 1, threshold, limitTotal, 1)
        again.next = null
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
        // Gdy każdy film ma już własną miniaturę, przewijanie po leniwe obrazki (zwykle awatary i reklamy) nic nie da.
        val complete = fast && LightPage.quality(images(result)).let { it.items > 0 && it.thumbs == it.items }
        if (result.optInt("lz") >= LAZY_MIN && !complete) {
            act(v, "lazy")
            delay(LAZY_WAIT_MS)
            evaluate(v)?.let { if (it.optString("doc") == data.optString("doc")) result = it }
        }
        return result
    }

    /**
     * Ładuje [url] i odpytuje stronę, aż będzie gotowa: nowy dokument (inny niż [previous]), wczytany, z wynikami i bez
     * zmian DOM przez chwilę. Strona bez wyników kończy się po dłuższej ciszy. Null, gdy nic się nie wczytało.
     * Przy szybkim przyjmowaniu robi to [PageLoader]; [patient] wymusza czekanie na pełne wczytanie.
     */
    private suspend fun navigate(
        view: ClintWebView, url: String, previous: JSONObject?, timing: SourceTiming? = null, patient: Boolean = false, onEarly: (JSONObject) -> Unit = {}
    ): JSONObject? {
        // Karta mogła w międzyczasie pokazać inną stronę niż [previous] (dział), więc pomijamy oba dokumenty.
        val old = setOfNotNull(previous?.optString("doc"), lastDoc[view]).filter { it.isNotEmpty() }.toSet()
        view.pageResponse = null
        view.loadUrl(url)
        view.keepRenderingHidden()
        if (fast && !patient) {
            navDiag.remove(view)
            val data = loader.await(view, old, timing, onEarly)
            if (data == null) loader.diag?.let { navDiag[view] = navigationDiag(url, it.polls, it.noJs, it.oldDoc, it.seen) }
            return data?.also { lastDoc[view] = it.optString("doc") }
        }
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
            if (data != null && data.optString("doc") in old) oldDoc++
            val loc = data?.optString("url").orEmpty()
            if (data != null && loc.startsWith("http") && data.optString("doc") !in old) {
                val count = data.optJSONArray("items")?.length() ?: 0
                val ready = data.optString("rs") == "complete"
                val quiet = data.optLong("quiet")
                stable = if (ready && count == lastCount) stable + 1 else 0
                lastCount = count
                last = data
                lastDoc[view] = data.optString("doc")
                if (ready && count > 0 && (quiet >= QUIET_MS || stable >= 2)) return data
                // Wyzwanie dla przeglądarki często znika samo i dopiero wtedy wczytują się wyniki, więc czekamy do końca limitu.
                if (ready && count == 0 && view.pageResponse?.challenge != true && elapsed >= EMPTY_MIN_MS && (quiet >= EMPTY_QUIET_MS || stable >= 5)) return data
            }
            delay(POLL_MS)
            elapsed += POLL_MS
        }
        if (last == null) {
            navDiag[view] = navigationDiag(url, polls, noJs, oldDoc, seen)
        }
        return last
    }

    /** Do logu: czy skrypt w ogóle odpowiadał, czy karta stała na starym dokumencie, czy strona wygląda na blokadę. */
    private fun navigationDiag(url: String, polls: Int, noJs: Int, oldDoc: Int, seen: JSONObject?): String {
        val t = seen?.optString("title").orEmpty()
        return "polls=$polls noJs=$noJs oldDoc=$oldDoc rs=${seen?.optString("rs") ?: "-"} items=${seen?.optJSONArray("items")?.length() ?: -1} " +
            "titleLen=${t.length} blocked=${PageDiagnosis.blockedTitle(t, "")} sameUrl=${seen?.optString("url")?.let { PagePatterns.canonical(it) == PagePatterns.canonical(url) } ?: false}"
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
        var seen: JSONObject? = null
        var seenAt = -1.0
        var skipped = 0
        while (elapsed < timeout) {
            delay(POLL_MS)
            elapsed += POLL_MS
            // Pełny odczyt jest ciężki dla strony, więc bez zmian w dokumencie zostaje poprzedni; co kilka prób mimo to sprawdzamy,
            // bo listy wirtualne potrafią podmieniać same adresy i teksty.
            val state = act(view, "state")
            val changed = state == null || state.optString("doc") != seen?.optString("doc") || state.optDouble("mut") != seenAt || ++skipped >= MAX_SKIPPED
            val data = if (changed) evaluate(view)?.also { seen = it; seenAt = state?.optDouble("mut") ?: -1.0; skipped = 0 } ?: continue
                else seen.put("quiet", state.optLong("quiet"))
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
        waitGrowth(view, before, SCROLL_WAIT_MS, SCROLL_IDLE_MS)?.let { return it }
        // Część stron zamiast przewijania pokazuje po chwili przycisk „Pokaż więcej”.
        if (before.optString("more").isNotEmpty() || evaluate(view)?.optString("more")?.isNotEmpty() == true) clickMore(view, before)?.let { return it }
        // Krokami z przerwami, ze zdarzeniami kółka i dotyku: część stron doładowuje dopiero po „prawdziwym” przewijaniu.
        act(view, "rewind")
        repeat(SCROLL_STEPS) {
            delay(SCROLL_STEP_MS)
            act(view, "step")
        }
        return waitGrowth(view, before, SCROLL_RETRY_MS, SCROLL_IDLE_MS)
    }

    private suspend fun act(view: ClintWebView, action: String, arg: String = ""): JSONObject? =
        evaluate(view, "window.__bgvsAct=" + JSONObject.quote(action) + ";window.__bgvsArg=" + JSONObject.quote(arg) + ";\n" + actionsScript)

    private fun extractFor(view: ClintWebView): String = (wanted[view]?.let { "window.__bgvsWant=$it;\n" } ?: "") + (hints[view]?.let { "window.__bgvsHint=$it;\n" } ?: "") + extractScript

    private suspend fun evaluate(view: ClintWebView, script: String = extractFor(view)): JSONObject? {
        val raw = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            view.evaluateJavascript(script) { if (cont.isActive) cont.resumeWith(Result.success(it)) }
        }
        fun parsed(): JSONObject? = runCatching { if (raw.isNullOrEmpty() || raw == "null") null else JSONObject(raw) }.getOrNull()
        // Odczyt listy ma dziesiątki kilobajtów: rozbiór na głównym wątku byłoby widać przy przewijaniu.
        return if ((raw?.length ?: 0) < SMALL_ANSWER) parsed() else withContext(Dispatchers.Default) { parsed() }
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
        hintOf(c)?.let { hints[view] = it.toString() }
        if (c.request.sorted) wanted[view] = org.json.JSONArray(wantedNames(c)).toString()
        return view
    }

    private fun destroyView(view: ClintWebView) {
        if (!live.remove(view)) return
        navDiag.remove(view)
        lastDoc.remove(view)
        wanted.remove(view)
        hints.remove(view)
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
        private const val MAX_SKIPPED = 4
        /** Krótszą odpowiedź strony (w znakach) szybciej rozłożyć od razu niż przekazywać do innego wątku. */
        private const val SMALL_ANSWER = 4_000
        private const val QUIET_MS = 800L
        private const val GROWTH_QUIET_MS = 600L
        private const val EMPTY_MIN_MS = 5_000L
        private const val EMPTY_QUIET_MS = 2_500L
        private const val BUTTON_WAIT_MS = 12_000L
        private const val SCROLL_WAIT_MS = 7_000L
        private const val SCROLL_STEPS = 6
        private const val SCROLL_STEP_MS = 450L
        private const val MAX_GUESSES = 5
        /** Tyle stron działu kategorii czytamy naraz, gdy szukamy w nim filmów z podaną osobą. */
        private const val MEMBER_PAGES = 10
        /** Ile stron filmów i stron jednego spisu otworzyć w poszukiwaniu linku do działu. */
        private const val SECTION_FILMS = 2
        private val REFUSED = setOf(401, 403, 429, 503)
        private const val SECTION_INDEX_PAGES = 3
        private const val SECTION_PAUSE_MS = 500L
        private const val FETCH_TIMEOUT_MS = 15_000L
        private const val FETCH_POLL_MS = 150L
        /** Tyle następnych stron wyników pobiera się naraz z bieżącą. */
        private const val MAX_AHEAD = 4
        private const val SCROLL_RETRY_MS = 5_000L
        private const val LAZY_MIN = 3
        private const val SUBMIT_POLL_MS = 500L
        private const val SUBMIT_POLLS = 16
        private const val LIGHT_PARALLEL = 6
        /** Tyle filmów musi dać lekki odczyt pierwszej strony, żeby nie otwierać karty. */
        private const val MIN_LIGHT = 3
        /** Od tylu filmów na głównej liście porównanie dróg coś znaczy. */
        private const val MIN_COMPARE = 5
        private const val LAZY_WAIT_MS = 1_600L
        /** Tyle strona może nic nie robić po kliknięciu lub przewinięciu, zanim uznamy, że nic nie doładuje. */
        private const val IDLE_MS = 2_500L
        /** Po przewinięciu strona zaczyna pobierać od razu, a w razie czego jest jeszcze druga próba, więc cisza może być krótsza. */
        private const val SCROLL_IDLE_MS = 1_500L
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
