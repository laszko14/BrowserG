package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.mediacapture.DetectedMedia
import com.jhaiian.clint.mediacapture.MediaKind

/**
 * „Odtwórz” w oknie pobierania: plik filmu, który strona oddała po naciśnięciu swojego przycisku pobierania,
 * otwiera się w wybranym odtwarzaczu zamiast zapisywać się w telefonie.
 */
internal fun MainActivity.playOfferedDownload(url: String, filename: String, userAgent: String, referer: String) {
    val tab = tabManager.activeTab ?: return
    val media = DetectedMedia(
        id = url,
        url = url,
        kind = MediaKind.VIDEO,
        format = filename.substringAfterLast('.', "mp4").uppercase(),
        pageUrl = referer,
        requestHeaders = if (userAgent.isBlank()) emptyMap() else mapOf("User-Agent" to userAgent)
    )
    val title = filename.substringBeforeLast('.').ifBlank { tab.title }
    if (openMpvAlpha(media, url, tab.webView, title, tab.id, positionMs = null, throughBrowser = false)) overlayContent = null
}
