package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.ui.ResourceText
import com.jhaiian.clint.ui.showClintDestinationSnackbar

/** Pasek po zatrzymaniu podmiany karty (`TabSwapGuard`). „Otwórz” otwiera zatrzymaną stronę w nowej karcie. */
internal fun MainActivity.showTabSwapStopped(view: ClintWebView, url: String) {
    if (isFinishing || isDestroyed || uiState.isFullscreen) return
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
