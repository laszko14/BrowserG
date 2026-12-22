package com.jhaiian.clint.browser.videosearch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Pobieranie miniatur wyników: pamięciowy cache (do ok. 16 MB), mały limit równoległych pobrań, nagłówek Referer strony, zapasowo sieć Gecko. */
internal object VideoSearchThumbs {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val gate = Semaphore(4)
    private val geckoGate = Semaphore(2)
    private val route = ThumbRoute()
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private const val TARGET_WIDTH = 480
    /** Miniatura do odcisku: tyle pikseli wystarcza, żeby odcięcie czarnych pasów było dokładne. */
    private const val HASH_DECODE_WIDTH = 128
    private const val MAX_BYTES = 6 * 1024 * 1024
    private const val MAX_NOTES = 2000
    /** Powód, dla którego nie udało się pobrać miniatury albo policzyć jej odcisku (adres → krótki opis bez adresu), do logu. */
    private val hashErrors = ConcurrentHashMap<String, String>()
    /** Miniatury, które dało się pobrać dopiero przez Gecko (do logu). */
    private val viaGecko: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Miniatury, których nie dało się pobrać: do następnego wyszukiwania lista nie próbuje ich przy każdym przewinięciu. */
    private val unavailable: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun hashError(url: String): String? = hashErrors[url]
    fun usedGecko(url: String): Boolean = url in viaGecko

    fun cached(url: String): Bitmap? = cache.get(url)

    /** Nowe wyszukiwanie: zapomina nieudane pobrania i wybór drogi, żeby spróbować od nowa. */
    fun reset() {
        hashErrors.clear()
        viaGecko.clear()
        unavailable.clear()
        route.reset()
    }

    private fun note(url: String, why: String) { if (hashErrors.size < MAX_NOTES) hashErrors[url] = why }

    suspend fun load(url: String, referer: String): Bitmap? {
        cache.get(url)?.let { return it }
        if (url in unavailable) return null
        val bytes = download(url, referer) ?: return null
        return withContext(Dispatchers.IO) { decode(bytes, TARGET_WIDTH) }?.also { cache.put(url, it) }
    }

    /**
     * Odcisk miniatury do scalania wyników ([ThumbHash]). Korzysta z obrazka w pamięci, a gdy go nie ma, pobiera
     * miniaturę i dekoduje w małym rozmiarze bez zapisu do cache (nie wypycha miniatur widocznych na liście).
     */
    suspend fun hash(url: String, referer: String): ThumbHash? {
        cache.get(url)?.let { return withContext(Dispatchers.Default) { hashOf(it) }.also { h -> if (h == null) note(url, "flat") } }
        val bytes = download(url, referer) ?: return null
        return withContext(Dispatchers.IO) {
            val bitmap = decode(bytes, HASH_DECODE_WIDTH)
            if (bitmap == null) { note(url, "decode ${bytes.size}B"); return@withContext null }
            val h = hashOf(bitmap)
            if (h == null) note(url, "flat ${bitmap.width}x${bitmap.height}")
            bitmap.recycle()
            h
        }
    }

    /** Treść miniatury: zwykłym klientem, a po odmowie raz przez Gecko ([ThumbRoute]). Null, gdy obie próby zawiodły. */
    private suspend fun download(url: String, referer: String): ByteArray? {
        val host = runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()
        var why = ""
        if (!route.prefersGecko(host)) {
            val (first, error) = attempt { gate.withPermit { withContext(Dispatchers.IO) { plain(url, referer) } } }
            if (first != null && first.code in 200..299 && !ThumbRoute.isNotImage(first.type, first.bytes)) return done(url, first)
            why = error ?: describe(first!!)
            // Za duży plik nie zmaleje, a brak pliku się nie poprawi.
            if (error == TOO_LARGE || (first != null && !ThumbRoute.worthRetry(first.code, first.type, first.bytes))) return failed(url, why)
        }
        val (second, error) = attempt { geckoGate.withPermit { GeckoFetch.get(url, referer, MAX_BYTES) } }
        if (second != null && second.code in 200..299 && !ThumbRoute.isNotImage(second.type, second.bytes)) {
            route.rescued(host)
            if (viaGecko.size < MAX_NOTES) viaGecko += url
            return done(url, second)
        }
        return failed(url, listOf(why, "gecko " + (error ?: describe(second!!))).filter { it.isNotEmpty() }.joinToString(", "))
    }

    private fun done(url: String, r: FetchedBytes): ByteArray { hashErrors.remove(url); return r.bytes }

    private fun failed(url: String, why: String): ByteArray? {
        note(url, why)
        if (unavailable.size < MAX_NOTES) unavailable += url
        return null
    }

    private fun describe(r: FetchedBytes): String = if (r.code in 200..299) "not image ${r.type.take(30)} ${r.bytes.size}B" else "http ${r.code}"

    /** (wynik, null) albo (null, krótki opis błędu); anulowanie przechodzi dalej. */
    private suspend fun attempt(block: suspend () -> FetchedBytes): Pair<FetchedBytes?, String?> = try {
        block() to null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null to (if (e.message == TOO_LARGE) TOO_LARGE else e.javaClass.simpleName)
    }

    private fun plain(url: String, referer: String): FetchedBytes {
        val request = Request.Builder().url(url)
            .header("User-Agent", ClintGecko.defaultUserAgent())
            .apply { if (referer.isNotEmpty()) header("Referer", referer) }
            .build()
        return client.newCall(request).execute().use { response ->
            val type = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            if (response.body.contentLength() > MAX_BYTES) throw IOException(TOO_LARGE)
            val bytes = if (response.isSuccessful) response.body.bytes() else ByteArray(0)
            if (bytes.size > MAX_BYTES) throw IOException(TOO_LARGE)
            FetchedBytes(response.code, type, bytes)
        }
    }

    /** Dekoduje obraz zmniejszony tak, żeby szerokość nie spadła poniżej [width]. */
    private fun decode(bytes: ByteArray, width: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun hashOf(bitmap: Bitmap): ThumbHash? {
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in px.indices) px[i] = ThumbHash.gray(px[i])
        return ThumbHash.of(px, bitmap.width, bitmap.height)
    }

    private const val TOO_LARGE = "too large"

    fun refererOf(pageUrl: String): String =
        runCatching { android.net.Uri.parse(pageUrl).let { "${it.scheme}://${it.host}/" } }.getOrDefault("")
}

@Composable
internal fun RemoteThumbnail(thumbUrl: String, pageUrl: String, modifier: Modifier = Modifier) {
    val colors = LocalClintColors.current
    val bitmap by produceState<Bitmap?>(initialValue = VideoSearchThumbs.cached(thumbUrl), thumbUrl) {
        if (value == null && thumbUrl.isNotEmpty()) value = VideoSearchThumbs.load(thumbUrl, VideoSearchThumbs.refererOf(pageUrl))
    }
    Box(modifier.background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.VideoLibrary, null, tint = colors.secondaryText)
    }
}
