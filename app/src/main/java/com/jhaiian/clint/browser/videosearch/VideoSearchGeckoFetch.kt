package com.jhaiian.clint.browser.videosearch

import com.jhaiian.clint.browser.webview.ClintGecko
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Odpowiedź serwera: kod, typ treści (bez parametrów) i treść; [bytes] puste, gdy kod nie oznacza powodzenia. */
internal class FetchedBytes(val code: Int, val type: String, val bytes: ByteArray)

/** Pobrana strona: końcowy adres, treść jako tekst i ślady odmowy (wyzwanie dla przeglądarki, `Retry-After`). */
internal class FetchedPage(val code: Int, val url: String, val html: String, val challenge: Boolean, val retryAfter: String)

/**
 * Pobieranie przez sieć silnika Gecko, z ciasteczkami ukrytych kart wyszukiwarki (te same dane co domyślny profil).
 * Używane tam, gdzie zwykły klient HTTP dostaje odmowę, oraz do stron filmów przy uzupełnianiu długości.
 */
internal object GeckoFetch {
    private const val TIMEOUT_MS = 12_000L

    private val executor by lazy { GeckoWebExecutor(ClintGecko.runtime) }

    /** Rzuca [IOException] albo błąd Gecko, gdy nie ma odpowiedzi, minął czas lub treść jest większa niż [maxBytes] (z [truncate] zwraca jej początek). */
    suspend fun get(url: String, referer: String, maxBytes: Int, truncate: Boolean = false): FetchedBytes {
        val response = withTimeoutOrNull(TIMEOUT_MS) { request(url, referer) } ?: throw IOException("timeout")
        return withContext(Dispatchers.IO) {
            response.setReadTimeoutMillis(TIMEOUT_MS)
            val ok = response.statusCode in 200..299
            val bytes = response.body.use { body -> if (ok && body != null) read(body, maxBytes, truncate) else ByteArray(0) }
            val type = response.headers.entries.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value.orEmpty()
            FetchedBytes(response.statusCode, type.substringBefore(';').trim().lowercase(), bytes)
        }
    }

    /** Strona wyników jako tekst, z nagłówkami jak przy otwieraniu strony. Zasady błędów jak w [get]. */
    suspend fun page(url: String, maxBytes: Int): FetchedPage {
        val headers = mapOf("Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8", "User-Agent" to ClintGecko.defaultUserAgent()).filterValues { it.isNotEmpty() }
        val response = withTimeoutOrNull(TIMEOUT_MS) { request(url, "", headers) } ?: throw IOException("timeout")
        return withContext(Dispatchers.IO) {
            response.setReadTimeoutMillis(TIMEOUT_MS)
            fun header(name: String) = response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()
            val type = header("content-type")
            val html = type.isEmpty() || "html" in type.lowercase()
            val bytes = response.body.use { body -> if (response.statusCode in 200..299 && html && body != null) read(body, maxBytes, false) else ByteArray(0) }
            FetchedPage(response.statusCode, response.uri, PageText.decode(bytes, type), "challenge" in header("cf-mitigated").lowercase(), header("retry-after").take(40))
        }
    }

    /** Otwiera połączenie z serwerem, zanim będzie potrzebne; nieużyte silnik sam zamknie. */
    fun warmUp(url: String) { runCatching { executor.speculativeConnect(url) } }

    private suspend fun request(url: String, referer: String, headers: Map<String, String> = emptyMap()): WebResponse = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val request = WebRequest.Builder(url).apply { if (referer.isNotEmpty()) referrer(referer); headers.forEach { (k, v) -> header(k, v) } }.build()
            executor.fetch(request, GeckoWebExecutor.FETCH_FLAGS_NONE).accept(
                { response ->
                    if (response == null) { if (cont.isActive) cont.resumeWithException(IOException("empty")) }
                    else if (cont.isActive) cont.resume(response)
                    else runCatching { response.body?.close() }
                },
                { error -> if (cont.isActive) cont.resumeWithException(error ?: IOException("failed")) }
            )
        }
    }

    private fun read(body: InputStream, maxBytes: Int, truncate: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = body.read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > maxBytes) { if (truncate) return out.toByteArray() else throw IOException("too large") }
            out.write(buffer, 0, n)
        }
    }
}

/**
 * Kiedy miniaturę pobrać jeszcze raz przez Gecko i kiedy od razu zaczynać od niego: po [PREFER_AFTER] udanych
 * ponowieniach z jednego serwera zwykła próba tylko traci czas. Bez zależności od Androida.
 */
internal class ThumbRoute {
    private val rescued = ConcurrentHashMap<String, Int>()

    fun prefersGecko(host: String): Boolean = (rescued[host] ?: 0) >= PREFER_AFTER
    fun rescued(host: String) { rescued.merge(host, 1, Int::plus) }
    fun forget(host: String) { rescued.remove(host) }
    fun reset() = rescued.clear()

    companion object {
        const val PREFER_AFTER = 3

        /** Odmowa albo coś innego niż obraz; brak pliku (404, 410) i błędy serwera się nie poprawią. */
        fun worthRetry(code: Int, type: String, bytes: ByteArray): Boolean =
            if (code in 200..299) isNotImage(type, bytes) else code == 401 || code == 403 || code == 429

        /** Krótki film zamiast obrazka (MP4 albo WebM). */
        fun isVideo(bytes: ByteArray): Boolean {
            if (bytes.size < 12) return false
            val box = String(bytes, 4, 8, Charsets.ISO_8859_1)
            if (box.startsWith("ftyp")) return box.substring(4) !in setOf("avif", "avis", "heic", "heix", "mif1", "msf1")
            return bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() && bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
        }

        /** Rodzaj pliku z jego pierwszych bajtów, do logu. */
        fun format(bytes: ByteArray): String {
            val head = String(bytes, 0, minOf(bytes.size, 12), Charsets.ISO_8859_1)
            return when {
                head.startsWith("\u00FF\u00D8") -> "jpeg"
                head.startsWith("\u0089PNG") -> "png"
                head.startsWith("RIFF") -> "webp"
                head.drop(4).startsWith("ftyp") -> head.drop(8).filter { it.isLetterOrDigit() }
                else -> "unknown"
            }
        }

        /** Strona HTML lub JSON zamiast obrazka (wyzwanie, logowanie); sam nagłówek bywa błędny, więc liczy się też treść. */
        fun isNotImage(type: String, bytes: ByteArray): Boolean {
            if (bytes.isEmpty()) return true
            if (type.startsWith("image/")) return false
            val first = bytes.firstOrNull { it > ' '.code.toByte() || it < 0 }?.toInt()?.toChar()
            return first == '<' || first == '{' || type == "text/html" || type == "application/json"
        }
    }
}
