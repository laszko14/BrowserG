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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Pobieranie miniatur wyników: pamięciowy cache (do ok. 16 MB), mały limit równoległych pobrań, nagłówek Referer strony. */
internal object VideoSearchThumbs {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val gate = Semaphore(4)
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private const val TARGET_WIDTH = 480

    fun cached(url: String): Bitmap? = cache.get(url)

    suspend fun load(url: String, referer: String): Bitmap? {
        cache.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            gate.withPermit {
                cache.get(url)?.let { return@withPermit it }
                runCatching {
                    val request = Request.Builder().url(url)
                        .header("User-Agent", ClintGecko.defaultUserAgent())
                        .apply { if (referer.isNotEmpty()) header("Referer", referer) }
                        .build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        val bytes = response.body.bytes()
                        if (bytes.isEmpty() || bytes.size > 6 * 1024 * 1024) return@use null
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        while (bounds.outWidth / (sample * 2) >= TARGET_WIDTH) sample *= 2
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    }?.also { cache.put(url, it) }
                }.getOrNull()
            }
        }
    }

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
