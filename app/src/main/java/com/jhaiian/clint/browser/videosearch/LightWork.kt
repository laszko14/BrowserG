package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Praca dodatkowa po szukaniu: otwieranie stron filmów po tagi i długości. Ustępuje miniaturom na ekranie, czeka, gdy
 * ekran wyszukiwarki jest zasłonięty, i pobiera najwyżej [PAGES] strony naraz, niezależnie od liczby serwisów.
 */
internal object LightWork {
    private const val PAGES = 2
    private const val MAX_WAIT_MS = 10_000L
    private val gate = Semaphore(PAGES)
    private val visible = MutableStateFlow(true)

    /** Strona filmu to głównie tekst; tagi, opis i dane filmu są przed końcem tego limitu. */
    const val MAX_PAGE_BYTES = 700_000

    fun setVisible(on: Boolean) { visible.value = on }

    /** Czeka na swoją kolej: ekran widoczny i miniatury na nim gotowe. */
    suspend fun awaitTurn() {
        visible.first { it }
        VideoSearchThumbs.awaitIdle(MAX_WAIT_MS)
    }

    /** Początek strony filmu, najwyżej [MAX_PAGE_BYTES]. */
    suspend fun filmPage(r: SearchResult): FetchedBytes = gate.withPermit {
        awaitTurn()
        GeckoFetch.get(r.url, VideoSearchThumbs.refererOf(r.url), MAX_PAGE_BYTES, truncate = true)
    }

    /** Kod strony filmu bez skryptów i stylów. Wołać poza głównym wątkiem. */
    fun text(page: FetchedBytes): String = PageSlim.html(PageText.decode(page.bytes, page.type))
}
