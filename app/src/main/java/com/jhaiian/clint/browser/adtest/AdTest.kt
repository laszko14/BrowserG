package com.jhaiian.clint.browser.adtest

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jhaiian.clint.browser.logs.objects
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession

/**
 * „Test reklam i okien”: zbiera, co strona otwiera i dlaczego. Strona wczytuje się od nowa z podglądem skryptów
 * (`ad_test*.js` w rozszerzeniu), a stąd wiadomo, co przeglądarka zrobiła z każdym oknem. Niczego nie blokuje.
 * Obserwuje jedną kartę i okna, które z niej wyszły. Wszystko z głównego wątku.
 */
internal object AdTest {
    private const val READY_MS = 3000L
    private const val DONE_MS = 2000L
    private const val MAX_EVENTS = 300
    private const val MAX_NOTES = 600

    var running by mutableStateOf(false)
        private set
    var windowCount by mutableIntStateOf(0)
        private set
    var adCount by mutableIntStateOf(0)
        private set
    var startedElapsed = 0L
        private set

    private class Run(val view: ClintWebView, val page: String, val addonsFirst: Boolean, val swapGuard: Boolean) {
        val startedAt = System.currentTimeMillis()
        val windows = mutableListOf<WindowEvent>()
        val moves = mutableListOf<MoveEvent>()
        val notes = mutableListOf<PageNote>()
        val traffic = HashMap<String, HostTraffic>()
        /** Sesje okien otwartych podczas testu. */
        val popups = HashMap<GeckoSession, WindowEvent>()
        var lastTouch: Triple<String, Boolean, Long>? = null
        var loaded = false
        var gap = ""
        var onDone: ((AdTestData) -> Unit)? = null
    }

    private var run: Run? = null

    /** [view]: karta ze zwykłą stroną, nie prywatna. */
    fun start(view: ClintWebView, page: String, addonsFirst: Boolean, swapGuard: Boolean) {
        if (run != null) return
        val current = Run(view, page, addonsFirst, swapGuard)
        run = current
        startedElapsed = SystemClock.elapsedRealtime()
        windowCount = 0
        adCount = 0
        running = true
        ClintGecko.sendAdTest(on = true)
        ClintGecko.main.postDelayed({ load(current, "moduł silnika nie odpowiedział, więc raport nie zna skryptów strony") }, READY_MS)
    }

    private fun load(current: Run, gap: String) {
        if (run !== current || current.loaded || current.onDone != null) return
        current.loaded = true
        current.gap = gap
        current.view.reload()
    }

    /** Kończy test. [done] dostaje dane, gdy silnik odda ostatnie zgłoszenia, najpóźniej po [DONE_MS]. */
    fun stop(done: (AdTestData) -> Unit) {
        val current = run ?: return
        if (current.onDone != null) return
        current.onDone = done
        running = false
        ClintGecko.sendAdTest(on = false)
        ClintGecko.main.postDelayed({ finish(current) }, DONE_MS)
    }

    private fun finish(current: Run) {
        if (run !== current) return
        val done = current.onDone ?: return
        run = null
        done(
            AdTestData(
                current.page, current.startedAt, System.currentTimeMillis(), current.windows, current.moves,
                current.notes.sortedBy { it.at }, current.traffic.values.toList(), current.gap, current.addonsFirst, current.swapGuard
            )
        )
    }

    /** Tło rozszerzenia uruchomiło się od nowa i zapomniało o teście. */
    fun onBridgeReady() {
        if (running) ClintGecko.sendAdTest(on = true)
    }

    fun onMessage(message: JSONObject, viewOf: (Int) -> ClintWebView?) {
        val current = run ?: return
        if (message.optBoolean("ready")) {
            val failure = message.optString("failure")
            load(current, if (failure.isEmpty()) "" else "silnik nie dołączył podglądu do strony ($failure), więc raport nie zna skryptów strony")
            return
        }
        if (message.optBoolean("done")) {
            finish(current)
            return
        }
        fun mine(item: JSONObject) = viewOf(item.optInt("tab", -1)) === current.view
        message.optJSONArray("notes").objects().forEach { item ->
            if (current.notes.size < MAX_NOTES && mine(item)) current.notes += PageNote.parse(item)
        }
        message.optJSONArray("net").objects().forEach { item ->
            if (mine(item)) HostTraffic.parse(item).let { current.traffic[it.host] = it }
        }
        adCount = current.traffic.values.count { it.engineSaysAd || it.videoAd || AdNetworks.of(it.host)?.kind?.ad == true }
    }

    private fun hostOf(uri: String) = Uri.parse(uri).host?.lowercase().orEmpty()

    /** Pytanie silnika o wczytanie adresu w karcie testu albo w jej oknie. */
    fun onLoadRequest(view: ClintWebView, request: GeckoSession.NavigationDelegate.LoadRequest, deny: Boolean, stopped: Boolean) {
        val current = run ?: return
        val popup = current.popups[view.session]
        if (popup == null && view !== current.view) return
        val now = System.currentTimeMillis()
        if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
            current.lastTouch = Triple(request.uri, request.hasUserGesture, now)
            return
        }
        val scheme = Uri.parse(request.uri).scheme?.lowercase().orEmpty()
        val web = scheme == "http" || scheme == "https"
        if (!web && scheme in INTERNAL) return
        if (popup != null && web) {
            visit(popup, request.uri)
        } else if (popup == null && current.loaded && !request.isDirectNavigation && current.moves.size < MAX_EVENTS) {
            val host = hostOf(request.uri)
            if (!web) current.moves += MoveEvent(now, "", request.hasUserGesture, scheme)
            else if ((!deny || stopped) && !AdNetworks.sameSite(host, current.page)) {
                current.moves += MoveEvent(now, host, request.hasUserGesture).apply { if (stopped) fate = MoveFate.STOPPED }
            }
        }
    }

    fun onLocation(view: ClintWebView, url: String) {
        val current = run ?: return
        if (view === current.view) {
            val fate = when {
                url.startsWith("moz-extension:") -> MoveFate.ADDON
                url.startsWith("http") && !AdNetworks.sameSite(hostOf(url), current.page) -> MoveFate.LOADED
                else -> return
            }
            current.moves.lastOrNull { it.app.isEmpty() && it.fate == MoveFate.STAYED }?.fate = fate
            return
        }
        val popup = current.popups[view.session] ?: return
        if (url.startsWith("http")) visit(popup, url)
    }

    private fun visit(popup: WindowEvent, uri: String) {
        val host = hostOf(uri)
        if (host.isNotEmpty() && popup.route.lastOrNull() != host && popup.route.size < 12) popup.route += host
    }

    private fun window(view: ClintWebView, uri: String): WindowEvent? {
        val current = run ?: return null
        val fromPopup = view.session in current.popups
        if ((!fromPopup && view !== current.view) || current.onDone != null || current.windows.size >= MAX_EVENTS) return null
        val asked = current.lastTouch?.takeIf { it.first == uri && System.currentTimeMillis() - it.third < 3000L }
        current.lastTouch = null
        val event = WindowEvent(asked?.third ?: System.currentTimeMillis(), hostOf(uri), touch = asked?.second ?: true, fromPopup = fromPopup)
        current.windows += event
        windowCount = current.windows.size
        return event
    }

    fun onWindowBlocked(view: ClintWebView, uri: String, reason: String) {
        window(view, uri)?.let {
            it.fate = WindowFate.BLOCKED
            it.blockReason = reason
        }
    }

    fun onWindow(view: ClintWebView, session: GeckoSession, uri: String, skipPrompt: Boolean) {
        val event = window(view, uri) ?: return
        if (skipPrompt) event.fate = WindowFate.OPENED_FOR_ADDONS
        run?.popups?.set(session, event)
    }

    private fun popup(session: GeckoSession?): WindowEvent? = session?.let { run?.popups?.get(it) }

    fun onWindowAsked(session: GeckoSession?) {
        popup(session)?.fate = WindowFate.ASKED
    }

    fun onWindowSettled(session: GeckoSession, accepted: Boolean) {
        val event = popup(session) ?: return
        if (event.fate == WindowFate.ASKED) event.fate = if (accepted) WindowFate.ACCEPTED else WindowFate.DECLINED
        else if (!accepted) {
            // Bez pytania okno odpada tylko wtedy, gdy trwał pełny ekran albo przejęła je inna aplikacja.
            event.fate = WindowFate.BLOCKED
            event.blockReason = "NOT_TAKEN"
        }
    }

    fun onClosedByAddon(session: GeckoSession) {
        popup(session)?.closedByAddon = true
    }

    private val INTERNAL = setOf("", "about", "data", "blob", "javascript", "resource", "moz-extension", "view-source")
}
