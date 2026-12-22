package com.jhaiian.clint.browser.videosearch

import android.os.SystemClock
import com.jhaiian.clint.browser.webview.ClintWebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Szybki odczyt wczytywanej strony: tania sonda co chwilę sprawdza stan dokumentu, a pełny odczyt ([extract]) rusza tylko
 * wtedy, gdy coś się zmieniło. O przyjęciu decyduje [PageAcceptance]. Wołać na wątku głównym.
 */
internal class PageLoader(private val evaluate: suspend (ClintWebView, String) -> JSONObject?, private val extract: (ClintWebView) -> String) {
    /** Ostatni nieudany odczyt, do logu przy przekroczeniu czasu. */
    class Diag(val polls: Int, val noJs: Int, val oldDoc: Int, val seen: JSONObject?)

    var diag: Diag? = null
        private set

    /**
     * Czeka na stronę po `loadUrl`. [old] to dokumenty sprzed wczytania, których odczyty pomijamy. [onEarly] dostaje pierwszą
     * stabilną listę, zanim strona wczyta się do końca. Zwraca ostateczny odczyt albo null, gdy nic się nie wczytało.
     */
    suspend fun await(view: ClintWebView, old: Set<String>, timing: SourceTiming?, onEarly: (JSONObject) -> Unit): JSONObject? {
        val started = SystemClock.elapsedRealtime()
        val rule = PageAcceptance(started)
        var last: JSONObject? = null
        var seen: JSONObject? = null
        var signature = ""
        var readAt = 0L
        var polls = 0
        var noJs = 0
        var oldDoc = 0
        diag = null
        delay(FIRST_PROBE_MS)
        while (SystemClock.elapsedRealtime() - started < TIMEOUT_MS) {
            polls++
            val p = probe(view)
            if (p == null) noJs++
            else if (p.optString("doc") in old) oldDoc++
            else {
                seen = p
                timing?.page(p.optDouble("t0", 0.0), p.optDouble("rb", 0.0), p.optDouble("di", 0.0), p.optDouble("le", 0.0))
                if (p.optString("rs") != "loading" && p.optString("url").startsWith("http")) {
                    val now = "${p.optString("rs")} ${p.optInt("n")} ${p.optInt("m")} ${p.optString("url")}"
                    if (now != signature || SystemClock.elapsedRealtime() - readAt >= REREAD_MS) {
                        val data = evaluate(view, extract(view))
                        if (data != null && data.optString("url").startsWith("http") && data.optString("doc") !in old) {
                            signature = now
                            readAt = SystemClock.elapsedRealtime()
                            seen = data
                            last = data
                            val items = data.optJSONArray("items")
                            val count = items?.length() ?: 0
                            if (count > 0) timing?.mark(SourceTiming.CARDS, readAt)
                            rule.read(readAt, data.optString("doc"), count, items?.optJSONObject(count - 1)?.optString("u").orEmpty(), data.optString("rs") == "complete", data.optLong("quiet"))
                        }
                    }
                    val data = last
                    if (data != null) when (rule.verdict(SystemClock.elapsedRealtime(), view.pageResponse?.challenge == true)) {
                        PageVerdict.EARLY -> {
                            timing?.mark(SourceTiming.ACCEPT, SystemClock.elapsedRealtime())
                            onEarly(data)
                        }
                        PageVerdict.DONE -> {
                            timing?.mark(SourceTiming.ACCEPT, SystemClock.elapsedRealtime())
                            return data
                        }
                        PageVerdict.WAIT -> Unit
                    }
                }
            }
            delay(PROBE_MS)
        }
        if (last == null) diag = Diag(polls, noJs, oldDoc, seen)
        return last
    }

    /** Czeka na pełne wczytanie: przyciski i doładowywanie przy przewijaniu często działają dopiero po nim. */
    suspend fun awaitComplete(view: ClintWebView) {
        withTimeoutOrNull(COMPLETE_MS) {
            while (probe(view)?.optString("rs") != "complete") delay(PROBE_MS)
        }
    }

    /** Pytanie wysłane do znikającego dokumentu przepada bez odpowiedzi, więc sonda nie czeka na nią długo. */
    private suspend fun probe(view: ClintWebView): JSONObject? = withTimeoutOrNull(PROBE_TIMEOUT_MS) { evaluate(view, PROBE) }

    private companion object {
        const val FIRST_PROBE_MS = 300L
        const val PROBE_MS = 150L
        const val PROBE_TIMEOUT_MS = 1_500L
        const val REREAD_MS = 600L
        const val TIMEOUT_MS = 40_000L
        const val COMPLETE_MS = 15_000L
        // Czytany też przez tests/video-search/verify-loading.cjs.
        const val PROBE = "(function(){var t=(performance.getEntriesByType('navigation')||[])[0]||{};" +
            "return {rs:document.readyState,doc:window.__bgvsDoc||'',url:location.href,n:document.links.length,m:document.images.length," +
            "t0:performance.timeOrigin||0,rb:t.responseStart||0,di:t.domInteractive||0,le:t.loadEventStart||0};})()"
    }
}
