package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.adtest.AdTest
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.ui.ResourceText
import com.jhaiian.clint.ui.showClintDestinationSnackbar

/**
 * Reklama chciała podmienić kartę [view]. Gdy zrobiła to po dotknięciu filmu [film], film wczytuje się w tej karcie,
 * a nowa karta, którą dla niego otworzyła, znika. W innym razie zostaje pasek z zatrzymanym adresem [url].
 */
internal fun MainActivity.onTabSwapStopped(view: ClintWebView, url: String, film: String?) {
    if (isFinishing || isDestroyed) return
    if (film == null || !openFilmInPlace(view, film)) showTabSwapStopped(view, url)
}

private fun MainActivity.openFilmInPlace(view: ClintWebView, film: String): Boolean {
    val tab = tabManager.tabs.firstOrNull { it.webView === view } ?: return false
    val active = tabManager.activeTab ?: return false
    if (active.id != tab.id) {
        if (active.openerTabId != tab.id || active.url != film) return false
        val session = active.webView.session
        if (!closePopupTabToOpener(active)) return false
        AdTest.onMovedToOpener(session)
        onTabGroupsChanged()
    }
    view.loadUrl(film)
    return true
}

/** Pasek po zatrzymaniu podmiany karty (`TabSwapGuard`). „Otwórz” otwiera zatrzymaną stronę w nowej karcie. */
private fun MainActivity.showTabSwapStopped(view: ClintWebView, url: String) {
    if (uiState.isFullscreen) return
    val tab = tabManager.tabs.firstOrNull { it.webView === view } ?: return
    showClintDestinationSnackbar(
        message = getString(R.string.tab_swap_stopped),
        destination = url,
        actionLabel = getString(R.string.popup_alert_snackbar_action),
        messageText = ResourceText.StringText(R.string.tab_swap_stopped),
        actionText = ResourceText.StringText(R.string.popup_alert_snackbar_action),
        onAction = { openNewTab(isIncognito = tab.isIncognito, url = url, openerTabId = tab.id) }
    )
}
