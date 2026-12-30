package com.jhaiian.clint.browser.webview

import com.jhaiian.clint.browser.adtest.AdNetworks
import java.net.URI
import java.net.URISyntaxException

/**
 * Pilnuje jednej karty przed sztuczką reklam: po dotknięciu strona otwiera film w nowym oknie, a starą kartę
 * zamienia na reklamę. Rozpoznaje ją po przejściu na obcą stronę, zanim ktoś znów dotknie karty. Limitu czasu
 * wtedy nie ma, bo karta w tle bywa uśpiona i skrypt kończy sztuczkę dopiero po powrocie do niej.
 * Film z takiego okna ma trafić do karty, z której go dotknięto. Pierwsza podmiana na stronie zdradza sztuczkę,
 * a na stronach z [swappers] okno w ogóle nie powstaje. Zwykłe okna innych stron, np. logowania, zostają.
 * Czas [now] to zegar w ms, który nie cofa się. Bez Androida, żeby dało się to sprawdzić testem.
 */
internal class TabSwapGuard(private val swappers: MutableSet<String> = knownSwappers) {
    private var windowAt = NEVER
    private var touchAt = NEVER
    private var lastWindow = ""
    private var lastWindowAt = NEVER
    /** Ostatnia strona tej samej witryny otwierana w oknie, czyli film z dotkniętego linku. */
    private var film: String? = null
    private var filmAt = NEVER
    private var filmStarted = false
    private var pageCopy = false

    /** Strona prosi o nowe okno, także takie, które potem zostanie odrzucone. */
    fun onWindowRequested(now: Long) {
        windowAt = now
        pageCopy = false
    }

    /** Palec dotknął strony w tej karcie. */
    fun onTouch(now: Long) {
        touchAt = now
    }

    /**
     * Użytkownik albo aplikacja sama zmienia stronę w karcie, więc następne przejścia nie są podmianą.
     * Wyjątek to film wczytywany zamiast okna: zanim się pokaże, stara strona może jeszcze próbować.
     */
    fun onOwnNavigation(target: String? = null) {
        if (target != null && target == film) return
        windowAt = NEVER
        film = null
        pageCopy = false
    }

    /** Karta pokazuje już stronę [url]. */
    fun onArrived(url: String) {
        if (url == film) onOwnNavigation()
    }

    /** Podmiana zatrzymana: zapamiętuje witrynę i zwraca film, który ma się otworzyć w tej karcie, albo null. */
    fun onSwapStopped(page: String?, now: Long): String? {
        val current = film?.takeIf { now - filmAt <= WATCH_MS }
        if (current != null || pageCopy) webHost(page)?.let { swappers += AdNetworks.site(it) }
        return current
    }

    /** Czy film [uri], którego okno odrzucono, nadal czeka, bo strona sama do niego nie przeszła. */
    fun isWaiting(uri: String): Boolean = film == uri && !filmStarted

    /** Czy zatrzymać przejście karty ze strony [page] na [target]. */
    fun stopsNavigation(page: String?, target: String, touched: Boolean, direct: Boolean, now: Long): Boolean {
        if (target == film && now - filmAt <= WATCH_MS) {
            filmStarted = true
            return false
        }
        // Silnik przypisuje dotknięcie także przejściu, które skrypt robi dotknięciem zużytym już na okno.
        val touchedSince = windowAt == NEVER || touchAt > windowAt
        if (direct || (touched && touchedSince)) {
            onOwnNavigation()
            return false
        }
        if (windowAt == NEVER || (touchedSince && now - windowAt > WATCH_MS)) return false
        val from = webHost(page) ?: return false
        val to = webHost(target) ?: return false
        return !AdNetworks.sameSite(from, to)
    }

    /** Powód odrzucenia okna [uri] otwieranego przez stronę [page] albo null. */
    fun windowRejection(page: String?, uri: String, now: Long): String? {
        val to = webHost(uri) ?: return null
        if (page != null && uri.substringBefore('#') == page.substringBefore('#')) {
            pageCopy = true
            return PAGE_COPY
        }
        val repeated = uri == lastWindow && now - lastWindowAt <= REPEAT_MS && lastWindowAt != NEVER
        lastWindow = uri
        lastWindowAt = now
        if (repeated) return REPEATED_WINDOW
        val from = webHost(page)
        val own = from != null && AdNetworks.sameSite(from, to)
        film = if (own) uri else null
        filmAt = now
        filmStarted = false
        return if (own && AdNetworks.site(to) in swappers) SAME_TAB else null
    }

    companion object {
        const val PREF = "tab_swap_guard"
        const val TAB_SWAP = "TAB_SWAP"
        const val PAGE_COPY = "PAGE_COPY"
        const val REPEATED_WINDOW = "REPEATED_WINDOW"
        const val SAME_TAB = "SAME_TAB"
        /** Tyle czeka film na przejście samej strony, zanim karta wczyta go sama. */
        const val FILM_WAIT_MS = 400L

        /** Witryny przyłapane na podmianie. Tylko w pamięci, bo spis odwiedzonych stron nie powinien nigdzie zostać. */
        private val knownSwappers = mutableSetOf<String>()
        private const val NEVER = Long.MIN_VALUE
        private const val WATCH_MS = 5000L
        private const val REPEAT_MS = 1000L

        private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)

        /** Nazwa serwera zwykłej strony. Adres z niedozwolonymi znakami też ją ma, więc wystarcza początek. */
        private fun webHost(url: String?): String? {
            if (url == null || !SCHEME.containsMatchIn(url)) return null
            val base = url.takeWhile { it != '?' && it != '#' }.split('/').take(3).joinToString("/")
            return try { URI(base).host?.lowercase() } catch (_: URISyntaxException) { null }
        }
    }
}
