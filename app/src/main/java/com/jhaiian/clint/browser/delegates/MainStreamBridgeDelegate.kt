package com.jhaiian.clint.browser.delegates

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.streambridge.BridgeFetcher
import com.jhaiian.clint.streambridge.BridgeHeaders
import com.jhaiian.clint.streambridge.StreamBridge
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * „Odtwórz przez BrowserG”: odtwarzacz dostaje adres na tym telefonie, a film od serwera pobiera BrowserG.
 * [launch] otwiera odtwarzacz z podanym adresem i zwraca, czy się udało.
 */
internal fun MainActivity.openThroughBridge(source: ClintWebView, url: String, hls: Boolean, headers: BridgeHeaders, launch: (String) -> Boolean) {
    Toast.makeText(this, R.string.stream_bridge_connecting, Toast.LENGTH_SHORT).show()
    val fetcher = BridgeFetcher(headers, source.cookieStoreId, useGecko = !source.isPrivate && source.profileId.isNullOrEmpty())
    lifecycleScope.launch {
        val bridgeUrl = StreamBridge.open(this@openThroughBridge, url, hls, fetcher)
        if (bridgeUrl != null) {
            if (!launch(bridgeUrl)) StreamBridge.close()
            return@launch
        }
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
