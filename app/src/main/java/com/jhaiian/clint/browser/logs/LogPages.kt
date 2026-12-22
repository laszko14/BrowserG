package com.jhaiian.clint.browser.logs

import android.net.Uri
import android.os.SystemClock
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Collections
import java.util.WeakHashMap

/**
 * Wczytywanie stron, przewijanie i zmiany kart. Karta incognito ma tylko zacięcia i płynność: bez wczytywania stron
 * i bez oznaczenia strony. Wszystko z głównego wątku, poza [tabName] i [siteName].
 */
internal object LogPages {
    private const val SCROLL_BREAK_MS = 1000L
    private const val SCROLL_RECENT_MS = 3000L
    private const val PROBLEM_LOAD_MS = 10_000L

    private class Load(val at: Long, val site: String)
    private class State(val name: String) {
        var load: Load? = null
        @Volatile var scrolledAt = 0L
    }

    private val states = Collections.synchronizedMap(WeakHashMap<ClintWebView, State>())

    private fun state(view: ClintWebView): State {
        val name = BrowserLogs.tabs.of(System.identityHashCode(view).toString())
        // Nowe nagranie zaczyna oznaczenia od nowa.
        return synchronized(states) { states[view]?.takeIf { it.name == name } ?: State(name).also { states[view] = it } }
    }

    fun tabName(view: ClintWebView): String = state(view).name
    fun siteName(view: ClintWebView): String? = if (view.isPrivate) null else view.url?.let(::site)
    fun scrolledRecently(view: ClintWebView): Boolean = SystemClock.elapsedRealtime() - state(view).scrolledAt < SCROLL_RECENT_MS

    private fun site(url: String): String {
        val host = url.toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }
        return if (host == null) "strona wewnętrzna" else BrowserLogs.sites.of(host)
    }

    fun started(view: ClintWebView, url: String) {
        if (!BrowserLogs.active || view.isPrivate) return
        val load = Load(SystemClock.elapsedRealtime(), site(url))
        state(view).load = load
        BrowserLogs.event(LogKind.PAGE, tabName(view), "${load.site}: wczytywanie")
    }

    fun painted(view: ClintWebView) = step(view, "pierwszy obraz") { it >= PROBLEM_LOAD_MS }

    fun stopped(view: ClintWebView, success: Boolean) {
        step(view, if (success) "wczytana" else "wczytywanie przerwane") { it >= PROBLEM_LOAD_MS }
        if (BrowserLogs.active) state(view).load = null
    }

    private fun step(view: ClintWebView, what: String, problem: (Long) -> Boolean) {
        if (!BrowserLogs.active || view.isPrivate) return
        val load = state(view).load ?: return
        val took = SystemClock.elapsedRealtime() - load.at
        BrowserLogs.event(LogKind.PAGE, tabName(view), "${load.site}: $what po $took ms", problem(took))
    }

    /** [category] i [code] to stałe WebRequestError. */
    fun failed(view: ClintWebView, url: String, category: Int, code: Int) {
        if (!BrowserLogs.active || view.isPrivate) return
        val scheme = Uri.parse(url).scheme?.takeIf { it == "http" || it == "https" } ?: "inny adres"
        BrowserLogs.event(LogKind.PAGE, tabName(view), "${site(url)}: błąd wczytywania ($scheme), kod 0x${code.toString(16)}, rodzaj 0x${category.toString(16)}", problem = true)
    }

    fun scrolled(view: ClintWebView) {
        if (!BrowserLogs.active) return
        val now = SystemClock.elapsedRealtime()
        val state = state(view)
        val fresh = now - state.scrolledAt > SCROLL_BREAK_MS
        state.scrolledAt = now
        if (!fresh) return
        action(view, "przewijanie")
        ClintGecko.sendLogs(org.json.JSONObject().put("k", "logs").put("moved", true))
    }

    fun processGone(view: ClintWebView, killed: Boolean) {
        if (!BrowserLogs.active) return
        BrowserLogs.event(LogKind.CRASH, tabName(view), if (killed) "Android zamknął proces strony" else "proces strony uległ awarii", problem = true)
    }

    fun action(view: ClintWebView?, text: String) {
        if (BrowserLogs.active && view?.isPrivate != true) BrowserLogs.event(LogKind.ACTION, view?.let(::tabName), text)
    }
}
