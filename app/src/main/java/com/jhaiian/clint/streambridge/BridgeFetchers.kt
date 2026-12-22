package com.jhaiian.clint.streambridge

import com.jhaiian.clint.browser.logs.BrowserLogs
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.downloads.ClintDownloadManager
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse

/** Nagłówki, z którymi przeglądarka pobiera film. [headers] bez ciasteczek. */
internal class BridgeHeaders(val userAgent: String?, val referer: String?, val headers: List<Pair<String, String>>)

private val REFUSED = setOf(401, 403, 407, 429, 451, 503)

/**
 * Najpierw sieć przeglądarki, bo serwery odrzucają inne programy mimo tych samych nagłówków. Gdy odmówi, zwykły klient
 * z ciasteczkami karty. [useGecko] jest wyłączone w incognito i w profilach: sieć Gecko zna tylko ciasteczka domyślnego profilu.
 */
internal class BridgeFetcher(
    private val headers: BridgeHeaders,
    private val cookieStoreId: String?,
    private val useGecko: Boolean
) : UpstreamFetcher {
    private val plainHosts = ConcurrentHashMap.newKeySet<String>()
    private val cookies = ConcurrentHashMap<String, Pair<Long, String>>()

    override fun fetch(url: String, range: String?, large: Boolean): Upstream {
        val host = url.toHttpUrlOrNull()?.host ?: throw IOException("bad address")
        if (!useGecko || large || host in plainHosts) return plain(url, range)
        val gecko = try { gecko(url, range) } catch (e: IOException) {
            BrowserLogs.error("most MpvG, pobieranie przez silnik", e)
            null
        }
        if (gecko != null && gecko.status !in REFUSED) return gecko
        gecko?.close()
        return plain(url, range).also { if (it.status in 200..299) plainHosts += host }
    }

    private fun plain(url: String, range: String?): Upstream {
        val builder = Request.Builder().url(url)
        headers.headers.forEach { (name, value) -> runCatching { builder.header(name, value) } }
        headers.userAgent?.let { value -> runCatching { builder.header("User-Agent", value) } }
        headers.referer?.let { value -> runCatching { builder.header("Referer", value) } }
        cookiesFor(url).takeIf { it.isNotBlank() }?.let { value -> runCatching { builder.header("Cookie", value) } }
        if (range != null) builder.header("Range", range)
        val response = ClintDownloadManager.httpClient.newCall(builder.build()).execute()
        val names = response.headers.names().associate { it.lowercase() to response.header(it).orEmpty() }
        return Upstream(response.code, response.request.url.toString(), names, response.body.byteStream())
    }

    private fun gecko(url: String, range: String?): Upstream {
        val done = CountDownLatch(1)
        val abandoned = AtomicBoolean(false)
        val answer = AtomicReference<WebResponse?>()
        ClintGecko.main.post {
            try {
                val request = WebRequest.Builder(url).cacheMode(WebRequest.CACHE_MODE_NO_STORE).apply {
                    headers.referer?.let(::referrer)
                    headers.headers.forEach { (name, value) -> if (!name.startsWith("Sec-", ignoreCase = true)) header(name, value) }
                    headers.userAgent?.let { header("User-Agent", it) }
                    if (range != null) header("Range", range)
                }.build()
                executor.fetch(request).accept(
                    { response ->
                        answer.set(response)
                        done.countDown()
                        // Nikt już nie czeka; bez zamknięcia dane zbierałyby się w pamięci.
                        if (abandoned.get()) runCatching { answer.getAndSet(null)?.body?.close() }
                    },
                    { done.countDown() }
                )
            } catch (e: RuntimeException) {
                BrowserLogs.error("most MpvG, pobieranie przez silnik", e)
                done.countDown()
            }
        }
        val answered = try { done.await(ANSWER_TIMEOUT_MS, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { false }
        if (!answered) abandoned.set(true)
        val response = answer.getAndSet(null) ?: throw IOException("no answer")
        response.setReadTimeoutMillis(READ_TIMEOUT_MS)
        val names = response.headers.entries.associate { it.key.lowercase() to it.value }
        // Gecko oddaje treść już rozpakowaną, więc długość z nagłówka by się nie zgadzała.
        val packed = names["content-encoding"]?.trim()?.lowercase().let { !it.isNullOrEmpty() && it != "identity" }
        return Upstream(
            response.statusCode, response.uri, if (packed) names - "content-length" else names,
            response.body ?: ByteArrayInputStream(ByteArray(0)), buffersInMemory = true
        )
    }

    /** Ciasteczka zależą od katalogu adresu, a kawałki filmu leżą zwykle w jednym. */
    private fun cookiesFor(url: String): String {
        val folder = url.substringBefore('?').substringBeforeLast('/')
        val now = System.nanoTime()
        cookies[folder]?.let { (time, value) -> if (now - time < COOKIE_TTL_NS) return value }
        val done = CountDownLatch(1)
        val found = AtomicReference("")
        ClintGecko.main.post {
            ClintGecko.cookiesAsync(url, cookieStoreId) {
                found.set(it)
                done.countDown()
            }
        }
        try { done.await(COOKIE_TIMEOUT_MS, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { throw IOException("closed") }
        if (cookies.size > 200) cookies.clear()
        cookies[folder] = now to found.get()
        return found.get()
    }

    companion object {
        private const val ANSWER_TIMEOUT_MS = 20_000L
        private const val READ_TIMEOUT_MS = 30_000L
        private const val COOKIE_TIMEOUT_MS = 3_500L
        private const val COOKIE_TTL_NS = 60_000_000_000L
        private val executor by lazy { GeckoWebExecutor(ClintGecko.runtime) }
    }
}
