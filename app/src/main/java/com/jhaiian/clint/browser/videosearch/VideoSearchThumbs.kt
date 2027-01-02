package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Miniatury wyników: pamięć w rozmiarze listy, pamięć na dysku i kolejka, w której widoczne idą pierwsze ([ThumbGate]).
 * Ten sam adres pobiera się raz, choćby potrzebowały go naraz lista i odcisk do scalania ([hash]). Zwykły klient wysyła
 * nagłówek Referer strony, a po odmowie próbuje jeszcze sieć Gecko.
 */
internal object VideoSearchThumbs {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val gate = ThumbGate(limit = 10, perHost = 6, spare = 2)
    private val route = ThumbRoute()
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Dekodowanie obciąża procesor, więc zostawia rdzenie dla ekranu. */
    private val decoding = Dispatchers.Default.limitedParallelism(2)
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 10).coerceIn(12L * 1024 * 1024, 32L * 1024 * 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    @Volatile private var disk: ThumbDisk? = null

    /** Pobieranie w toku. [users]: ilu jeszcze czeka na wynik; gdy nikt, a pobranie nie ruszyło, jest odwoływane. */
    private class Load(val ticket: ThumbGate.Ticket) {
        var users = 0
        @Volatile var started = false
        lateinit var result: Deferred<Bitmap?>
    }
    private val loads = HashMap<String, Load>()

    /** Kafel siatki ([ResultLayout]) ma na telefonie około 190 dp, więc szersza zajmowałaby tylko pamięć. */
    private const val TARGET_WIDTH = 540
    private const val MAX_BYTES = 6 * 1024 * 1024
    /** Większy plik trafia na dysk zmniejszony. */
    private const val MAX_DISK_FILE = 150 * 1024
    private const val DISK_BYTES = 60L * 1024 * 1024
    private const val DISK_DIR = "video_search_thumbs"
    private const val MAX_NOTES = 2000
    private const val IDLE_POLL_MS = 300L
    /** Powód, dla którego nie udało się pobrać miniatury albo policzyć jej odcisku (adres → krótki opis bez adresu), do logu. */
    private val hashErrors = ConcurrentHashMap<String, String>()
    /** Miniatury, które dało się pobrać dopiero przez Gecko (do logu). */
    private val viaGecko: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Miniatury, których nie dało się pobrać: do następnego wyszukiwania lista nie próbuje ich przy każdym przewinięciu. */
    private val unavailable: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val stats = ThumbStats()

    fun hashError(url: String): String? = hashErrors[url]
    fun usedGecko(url: String): Boolean = url in viaGecko
    /** Skąd były miniatury i jak długo się pobierały, do logu. */
    fun summary(): String = stats.line()

    fun cached(url: String): Bitmap? = if (url.isEmpty()) null else cache.get(url)

    fun init(context: Context) {
        if (disk == null) disk = ThumbDisk(File(context.cacheDir, DISK_DIR), DISK_BYTES)
        PreviewFiles.init(context)
    }

    /** Nowe wyszukiwanie: zapomina nieudane pobrania, żeby spróbować od nowa. */
    fun reset() {
        hashErrors.clear()
        viaGecko.clear()
        unavailable.clear()
        stats.reset()
    }

    /** Usuwa zapamiętane miniatury, razem z historią wyszukiwania. Wołać poza głównym wątkiem. */
    fun clear() {
        cache.evictAll()
        disk?.clear()
        PreviewFiles.clear()
    }

    /** Czeka, aż pobiorą się miniatury widoczne na ekranie, najwyżej [maxMs]: praca w tle nie może ich spowalniać. */
    suspend fun awaitIdle(maxMs: Long) {
        withTimeoutOrNull(maxMs) { while (gate.busy) delay(IDLE_POLL_MS) }
    }

    private fun note(url: String, why: String) { if (hashErrors.size < MAX_NOTES) hashErrors[url] = why }

    /** Miniatura do pokazania. [urgent]: jest na ekranie; inaczej to pobranie na zapas, które ustępuje widocznym. */
    suspend fun load(url: String, referer: String, urgent: Boolean = true): Bitmap? {
        cache.get(url)?.let { return it }
        if (url in unavailable) return null
        val load = synchronized(loads) {
            loads.getOrPut(url) { start(url, referer, urgent) }.also { it.users++ }
        }
        if (urgent) gate.promote(load.ticket)
        try {
            return load.result.await()
        } finally {
            synchronized(loads) { if (--load.users == 0 && !load.started) { load.result.cancel(); loads.remove(url, load) } }
        }
    }

    private fun start(url: String, referer: String, urgent: Boolean): Load {
        val load = Load(ThumbGate.Ticket(runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty(), urgent))
        load.result = work.async(start = CoroutineStart.LAZY) {
            try {
                (saved(url) ?: gate.pass(load.ticket) { load.started = true; download(url, referer, load.ticket.host) }?.let { decodeAndKeep(url, it) })?.also { cache.put(url, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note(url, e.javaClass.simpleName)
                null
            } finally {
                synchronized(loads) { loads.remove(url, load) }
            }
        }
        return load
    }

    private suspend fun saved(url: String): Bitmap? {
        val bytes = disk?.get(url) ?: return null
        val bitmap = withContext(decoding) { decode(bytes) }
        if (bitmap == null) disk?.remove(url) else stats.fromDisk()
        return bitmap
    }

    private suspend fun decodeAndKeep(url: String, bytes: ByteArray): Bitmap? {
        val bitmap = withContext(decoding) { decode(bytes) }
        if (bitmap == null) {
            note(url, "decode ${bytes.size}B ${ThumbRoute.format(bytes)}")
            if (unavailable.size < MAX_NOTES) unavailable += url
            return null
        }
        disk?.put(url, if (bytes.size <= MAX_DISK_FILE && !ThumbRoute.isVideo(bytes)) bytes else ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray())
        return bitmap
    }

    /** Odcisk miniatury do scalania wyników ([ThumbHash]), z tego samego obrazka, który pokazuje lista. */
    suspend fun hash(url: String, referer: String): ThumbHash? {
        val bitmap = load(url, referer, urgent = false) ?: return null
        return withContext(decoding) { hashOf(bitmap) }.also { if (it == null) note(url, "flat ${bitmap.width}x${bitmap.height}") }
    }

    /** Cały plik ruchomego podglądu, tą samą drogą co miniatury, ale bez zapisu; null, gdy się nie udało. */
    suspend fun file(url: String, referer: String): ByteArray? =
        withContext(Dispatchers.IO) { download(url, referer, runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()) }

    /** Treść miniatury: zwykłym klientem, a po odmowie raz przez Gecko ([ThumbRoute]). Null, gdy obie próby zawiodły. */
    private suspend fun download(url: String, referer: String, host: String): ByteArray? {
        val started = System.nanoTime()
        fun done(r: FetchedBytes): ByteArray {
            hashErrors.remove(url)
            stats.fromNetwork((System.nanoTime() - started) / 1_000_000, r.bytes.size)
            return r.bytes
        }
        var why = ""
        val prefersGecko = route.prefersGecko(host)
        if (!prefersGecko) {
            val (first, error) = attempt { plain(url, referer) }
            if (first != null && first.code in 200..299 && !ThumbRoute.isNotImage(first.type, first.bytes)) return done(first)
            why = error ?: describe(first!!)
            // Za duży plik nie zmaleje, a brak pliku się nie poprawi.
            if (error == TOO_LARGE || (first != null && !ThumbRoute.worthRetry(first.code, first.type, first.bytes))) return failed(url, why)
        }
        val (second, error) = attempt { GeckoFetch.get(url, referer, MAX_BYTES) }
        if (second != null && second.code in 200..299 && !ThumbRoute.isNotImage(second.type, second.bytes)) {
            route.rescued(host)
            if (viaGecko.size < MAX_NOTES) viaGecko += url
            return done(second)
        }
        // Wybór drogi zostaje na następne szukania, więc po niepowodzeniu trzeba znów sprawdzić obie.
        if (prefersGecko) route.forget(host)
        return failed(url, listOf(why, "gecko " + (error ?: describe(second!!))).filter { it.isNotEmpty() }.joinToString(", "))
    }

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
            .header("Accept", "image/webp,image/*,*/*;q=0.8")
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

    /** Dekoduje obraz w szerokości listy ([TARGET_WIDTH]) i bez przezroczystości na dwa bajty na piksel. */
    private fun decode(bytes: ByteArray): Bitmap? = if (ThumbRoute.isVideo(bytes)) VideoFrame.of(bytes, TARGET_WIDTH) else runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        val width = o.outWidth
        o.inJustDecodeBounds = false
        o.inPreferredConfig = Bitmap.Config.RGB_565
        o.inSampleSize = 1
        while (width / (o.inSampleSize * 2) >= TARGET_WIDTH) o.inSampleSize *= 2
        if (width / o.inSampleSize > TARGET_WIDTH) {
            o.inScaled = true
            o.inDensity = width / o.inSampleSize
            o.inTargetDensity = TARGET_WIDTH
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)?.also { it.density = Bitmap.DENSITY_NONE }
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

/** Pomiary miniatur bieżącego szukania, do logu. */
private class ThumbStats {
    private val times = ArrayList<Long>()
    private var disk = 0
    private var bytes = 0L

    @Synchronized fun reset() { times.clear(); disk = 0; bytes = 0 }
    @Synchronized fun fromDisk() { disk++ }
    @Synchronized fun fromNetwork(ms: Long, size: Int) { if (times.size < 2000) times += ms; bytes += size }
    @Synchronized fun line(): String {
        val sorted = times.sorted()
        return "thumbs: disk=$disk network=${sorted.size} kB=${bytes / 1024} medianMs=${sorted.getOrNull(sorted.size / 2) ?: 0} slowMs=${sorted.getOrNull(sorted.size * 9 / 10) ?: 0}"
    }
}

@Composable
internal fun RemoteThumbnail(thumbUrl: String, pageUrl: String, modifier: Modifier = Modifier) {
    val colors = LocalClintColors.current
    // Stan należy do adresu: pozycja, która dostała inną miniaturę, nie może pokazywać poprzedniej.
    var image by remember(thumbUrl) { mutableStateOf(VideoSearchThumbs.cached(thumbUrl)?.asImageBitmap()) }
    LaunchedEffect(thumbUrl) {
        if (image == null && thumbUrl.isNotEmpty()) image = VideoSearchThumbs.load(thumbUrl, VideoSearchThumbs.refererOf(pageUrl))?.asImageBitmap()
    }
    Box(modifier.background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
        val b = image
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.VideoLibrary, null, tint = colors.secondaryText)
    }
}

/** Pobiera na zapas miniatury kilkunastu pozycji za ekranem, żeby przy przewijaniu były już gotowe. */
@Composable
internal fun PrefetchThumbnails(list: LazyListState, rows: List<ResultRow>, columns: Int) {
    val current by rememberUpdatedState(rows)
    LaunchedEffect(list, columns) {
        // Przed wynikami jest kilka innych pozycji, więc zapas liczony od numeru ostatniej widocznej jest trochę większy.
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) * columns to current }.collectLatest { (last, all) ->
            delay(PREFETCH_DELAY_MS)
            coroutineScope {
                for (i in (last - 2 * columns).coerceAtLeast(0) until minOf(last + PREFETCH_ROWS, all.size)) {
                    val r = all[i].primary
                    if (r.thumbUrl.isNotEmpty()) launch { VideoSearchThumbs.load(r.thumbUrl, VideoSearchThumbs.refererOf(r.url), urgent = false) }
                }
            }
        }
    }
}

private const val PREFETCH_ROWS = 14
private const val PREFETCH_DELAY_MS = 150L
