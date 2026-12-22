package com.jhaiian.clint.browser.delegates

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.logs.BrowserLogs
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.mediacapture.CapturedManifest
import com.jhaiian.clint.mediacapture.MediaCaptureStore
import com.jhaiian.clint.mediacapture.SegmentQuery
import com.jhaiian.clint.streambridge.BridgeFetcher
import com.jhaiian.clint.streambridge.BridgeHeaders
import com.jhaiian.clint.streambridge.PageHints
import com.jhaiian.clint.streambridge.StreamBridge
import kotlinx.coroutines.launch
import org.json.JSONObject

private class PageKnowledge(private val tabId: String) : PageHints {
    override fun playlist(url: String): String? = MediaCaptureStore.manifestFor(tabId, url)?.takeIf(CapturedManifest::staysValid)
    override fun segmentAddress(url: String): String? = SegmentQuery.complete(url, MediaCaptureStore.segmentQueryFor(tabId, url))
}

/**
 * „Odtwórz przez BrowserG”: odtwarzacz dostaje adres na tym telefonie, a film od serwera pobiera BrowserG.
 * [launch] otwiera odtwarzacz z podanym adresem i zwraca, czy się udało.
 */
internal fun MainActivity.openThroughBridge(source: ClintWebView, tabId: String, url: String, hls: Boolean, headers: BridgeHeaders, launch: (String) -> Boolean) {
    Toast.makeText(this, R.string.stream_bridge_connecting, Toast.LENGTH_SHORT).show()
    val fetcher = BridgeFetcher(headers, source.cookieStoreId, useGecko = !source.isPrivate && source.profileId.isNullOrEmpty())
    lifecycleScope.launch {
        val bridgeUrl = StreamBridge.open(this@openThroughBridge, url, hls, fetcher, PageKnowledge(tabId))
        if (bridgeUrl != null) {
            if (!launch(bridgeUrl)) StreamBridge.close()
            return@launch
        }
        BrowserLogs.problem("most MpvG", "serwer filmu nie wydał danych")
        Toast.makeText(this@openThroughBridge, R.string.stream_bridge_failed, Toast.LENGTH_LONG).show()
        // Strona sama ten film odtwarza, więc zostaje odtwarzacz BrowserG, od tego samego miejsca.
        if (tabManager.activeTab?.webView === source && !uiState.isFullscreen && overlayContent == null) enterVideoTakeover(pip = false)
    }
}

/** Opis strumienia bez prawdziwego adresu i bez informacji o jego ważności, bo odtwarzacz zna tylko adres mostu. */
internal fun bridgeStreamInfo(streamInfo: String?): String? = streamInfo?.let { json ->
    runCatching {
        JSONObject(json).apply {
            listOf("originalUrl", "expiresAtMillis", "ipBoundHint", "status").forEach(::remove)
        }.toString()
    }.getOrNull()
}
