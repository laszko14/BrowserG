package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Praca dodatkowa po szukaniu: otwieranie stron filmów po tagi i długości. Ustępuje miniaturom na ekranie, czeka, gdy
 * ekran wyszukiwarki jest zasłonięty, i pobiera najwyżej [PAGES] stron naraz, niezależnie od liczby serwisów. Tempo jednego
 * serwisu ustala [SourcePace].
 */
internal object LightWork {
    private const val PAGES = 16
    /** Odczyt kodu stron zajmuje procesor, więc mniej naraz niż pobrań. */
    private val READERS = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
    /** Miniatury dochodzą przy każdym przewinięciu, więc dłuższe czekanie zatrzymywałoby czytanie na wiele sekund. */
    private const val MAX_WAIT_MS = 1_500L
    private val gate = Semaphore(PAGES)
    private val readers = Semaphore(READERS)
    private val visible = MutableStateFlow(true)

    /** Strona filmu to głównie tekst; tagi i dane filmu są przed końcem tego limitu. */
    const val MAX_PAGE_BYTES = 700_000

    fun setVisible(on: Boolean) { visible.value = on }

    /** Czeka na swoją kolej: ekran widoczny i miniatury na nim gotowe. */
    suspend fun awaitTurn() {
        visible.first { it }
        VideoSearchThumbs.awaitIdle(MAX_WAIT_MS)
    }

    /** Początek strony filmu, najwyżej [MAX_PAGE_BYTES]. [onTime] dostaje czas samego pobrania, bez czekania na swoją kolej. */
    suspend fun filmPage(r: SearchResult, onTime: (Long) -> Unit = {}): FetchedBytes = fetch(r.url, MAX_PAGE_BYTES, true, onTime)

    /** Odpowiedź z danymi, w tej samej kolejce co strony filmów. */
    suspend fun data(url: String, maxBytes: Int): FetchedBytes = fetch(url, maxBytes, false) {}

    private suspend fun fetch(url: String, maxBytes: Int, truncate: Boolean, onTime: (Long) -> Unit): FetchedBytes = gate.withPermit {
        awaitTurn()
        val from = System.nanoTime()
        GeckoFetch.get(url, VideoSearchThumbs.refererOf(url), maxBytes, truncate).also { onTime((System.nanoTime() - from) / 1_000_000) }
    }

    suspend fun <T> read(block: () -> T): T = readers.withPermit { withContext(Dispatchers.Default) { block() } }

    /** Kod strony filmu bez skryptów i stylów. Wołać poza głównym wątkiem. */
    fun text(page: FetchedBytes): String = PageSlim.html(PageText.decode(page.bytes, page.type))
}
