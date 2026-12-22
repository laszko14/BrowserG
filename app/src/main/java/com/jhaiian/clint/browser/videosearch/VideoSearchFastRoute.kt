package com.jhaiian.clint.browser.videosearch

import android.os.SystemClock
import com.jhaiian.clint.browser.webview.ClintGecko
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.Charset
import kotlin.coroutines.resume

/**
 * Czy stronę wyników da się czytać z samego pobranego HTML, bez ukrytej karty. Droga lekka włącza się, gdy [NEEDED] razy
 * z rzędu dała tę samą listę co karta, a wyłącza po [MAX_BAD] niepowodzeniach; wtedy następna próba dopiero po tygodniu.
 */
internal data class RouteInfo(val good: Int = 0, val bad: Int = 0, val retryAt: Long = 0L, val times: List<Int> = emptyList(), val firstMs: Int = 0) {
    val light: Boolean get() = good >= NEEDED && bad < MAX_BAD

    /** Czy warto porównać obie drogi. */
    fun undecided(now: Long): Boolean = !light && now >= retryAt

    /** Wynik próby: [ok] to lista zgodna z kartą albo udany odczyt lekki, [ms] to jego czas. */
    fun after(ok: Boolean, ms: Int, now: Long): RouteInfo = when {
        ok -> copy(good = (good + 1).coerceAtMost(NEEDED), bad = 0, retryAt = 0L, times = (times + ms).takeLast(KEEP))
        bad + 1 >= MAX_BAD -> RouteInfo(retryAt = now + RETRY_MS, firstMs = firstMs)
        else -> copy(bad = bad + 1)
    }

    /** Czas do pierwszych wyników tej strony, uśredniany; według niego ustawia się kolejność stron. */
    fun withFirst(ms: Int): RouteInfo = copy(firstMs = if (firstMs == 0) ms else (firstMs * 2 + ms) / 3)

    /** Ile czekać na lekki odczyt, zanim ruszy karta: zapas ponad najwolniejszą z ostatnich odpowiedzi. */
    val limitMs: Long get() = ((times.maxOrNull() ?: 0) * 3L / 2).coerceIn(LIMIT_MIN_MS, LIMIT_MAX_MS)

    companion object {
        const val NEEDED = 2
        const val MAX_BAD = 2
        const val KEEP = 10
        const val RETRY_MS = 7 * 24 * 3_600_000L
        const val LIMIT_MIN_MS = 3_000L
        const val LIMIT_MAX_MS = 8_000L
        private const val SAME_SHARE = 0.9

        /** Czy lekki odczyt [light] ma co najmniej 90% filmów z głównej listy karty [tab] (klucze adresów). */
        fun same(tab: Set<String>, light: Set<String>): Boolean = tab.isNotEmpty() && tab.count { it in light } >= tab.size * SAME_SHARE

        /** Kolejność szukania: najszybsze strony najpierw, nieznane pośrodku, w grupach jak na liście. */
        fun order(ids: List<String>, first: (String) -> Int): List<String> = ids.sortedBy { id -> first(id).takeIf { it > 0 } ?: UNKNOWN_MS }
        private const val UNKNOWN_MS = 4_000

        fun parse(o: JSONObject?): RouteInfo {
            if (o == null) return RouteInfo()
            val t = o.optJSONArray("m")
            return RouteInfo(o.optInt("g"), o.optInt("b"), o.optLong("r"), (0 until (t?.length() ?: 0)).map { t!!.optInt(it) }, o.optInt("f"))
        }
    }

    fun toJson(): JSONObject = JSONObject().put("g", good).put("b", bad).put("r", retryAt).put("m", JSONArray(times)).put("f", firstMs)
}

/** Zamiana pobranej strony na tekst. */
internal object PageText {
    private val HEADER = Regex("charset\\s*=\\s*[\"']?([\\w.:-]+)", RegexOption.IGNORE_CASE)
    private val META = Regex("<meta[^>]+charset\\s*=\\s*[\"']?\\s*([\\w.:-]+)", RegexOption.IGNORE_CASE)

    /** Kodowanie z nagłówka [type], z początku strony albo UTF-8. */
    fun decode(bytes: ByteArray, type: String): String {
        val name = HEADER.find(type)?.groupValues?.get(1) ?: META.find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
        val charset = name?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(bytes, charset)
    }
}

/** Lekki odczyt: pobranie siecią Gecko i odczyt kafelków w tle rozszerzenia, tym samym skryptem co w karcie. */
internal object LightReader {
    private const val MAX_BYTES = 2_000_000
    private const val READ_MS = 5_000L

    /**
     * Zwraca odczyt w tej samej postaci co pobranie wewnątrz karty (`code`, `ra`, `cf`, `url`, `items`…) z czasem `ms`,
     * a przy niepowodzeniu obiekt z polem `error`. [want]: szukane nazwy do wypatrzenia linków do działów, [hint]: wskazania użytkownika.
     */
    suspend fun read(url: String, want: List<String>, hint: JSONObject? = null): JSONObject {
        val started = SystemClock.elapsedRealtime()
        fun error(text: String) = JSONObject().put("error", text.take(60)).put("ms", SystemClock.elapsedRealtime() - started)
        val page = try {
            GeckoFetch.page(url, MAX_BYTES)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return error(e.message ?: e.javaClass.simpleName)
        }
        val address = page.url.ifEmpty { url }
        // Kod strony przechodzi do rozszerzenia przez główny wątek, więc najpierw traci wszystko, czego odczyt nie używa.
        val slim = withContext(Dispatchers.Default) { PageSlim.html(page.html) }
        val read = if (slim.isEmpty()) JSONObject() else withContext(Dispatchers.Main) { parse(slim, address, want, hint) } ?: return error("no reader")
        if (read.has("error")) return error(read.optString("error"))
        return read.put("code", page.code).put("ra", page.retryAfter).put("cf", page.challenge).put("len", page.html.length).put("slim", slim.length).put("rs", "complete")
            .put("fetched", true).put("url", address).put("ms", SystemClock.elapsedRealtime() - started)
    }

    private suspend fun parse(html: String, url: String, want: List<String>, hint: JSONObject?): JSONObject? = withTimeoutOrNull(READ_MS) {
        suspendCancellableCoroutine { cont ->
            val stop = ClintGecko.readVideoPage(html, url, want, hint) { if (cont.isActive) cont.resume(it) }
            cont.invokeOnCancellation { stop() }
        }
    }
}
