package com.jhaiian.clint.streambridge

import android.content.Context
import com.jhaiian.clint.browser.logs.BrowserLogs
import java.io.IOException
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Jeden film naraz, przekazywany do odtwarzacza przez BrowserG. */
internal object StreamBridge {
    private var server: StreamBridgeServer? = null

    val idleMillis: Long? @Synchronized get() = server?.idleMillis

    /** Zwraca adres filmu w moście albo null, gdy serwer filmu nie wydał danych także przeglądarce. */
    suspend fun open(context: Context, url: String, hls: Boolean, fetcher: UpstreamFetcher, hints: PageHints): String? {
        val key = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val opened = withContext(Dispatchers.IO) {
            val candidate = try { StreamBridgeServer(BridgeSession(key, url, hls, fetcher, hints)) } catch (e: IOException) {
                BrowserLogs.error("most MpvG, start", e)
                return@withContext null
            }
            candidate.takeIf { it.works() } ?: run { candidate.close(); null }
        } ?: return null
        synchronized(this) {
            server?.close()
            server = opened
        }
        // Bez usługi na pierwszym planie Android zatrzymałby BrowserG, gdy na ekranie jest odtwarzacz.
        StreamBridgeService.start(context.applicationContext)
        return opened.url
    }

    @Synchronized
    fun close() {
        server?.close()
        server = null
    }
}
