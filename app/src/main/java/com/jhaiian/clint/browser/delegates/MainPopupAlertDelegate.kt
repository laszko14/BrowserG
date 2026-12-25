package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.ui.ResourceText
import com.jhaiian.clint.browser.markers.markersSafely

import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.adtest.AdTest
import com.jhaiian.clint.browser.dialogs.PopupAlertRequest
import com.jhaiian.clint.browser.webview.ClintPopupWindow
import com.jhaiian.clint.browser.webview.isSameOriginUrl
import com.jhaiian.clint.ui.showClintDestinationSnackbar

internal fun MainActivity.showPopupAlertDialog(popup: ClintPopupWindow, isIncognito: Boolean, sourceTabId: String? = null) {
    if (uiState.isFullscreen) {
        popup.decline()
        markersSafely { markersTestLab.recordPopupOutcome(sourceTabId, popup, "DENIED", "FULLSCREEN_GUARD") }
        return
    }
    val newUrl = popup.url
    val sourceTab = sourceTabId?.let { id -> tabManager.tabs.firstOrNull { it.id == id } } ?: tabManager.activeTab
    val sourceUrl = sourceTab?.webView?.url
    val sameOrigin by lazy(LazyThreadSafetyMode.NONE) { isSameOriginUrl(sourceUrl, newUrl) }
    var resolutionRecorded = false
    var presentedStyle = "dialog"
    fun recordDecision(allow: Boolean, userDecision: Boolean) {
        markersSafely {
            if (resolutionRecorded || !markersTestLab.isTrackingPopup(popup)) return@markersSafely
            resolutionRecorded = true
            val style = when {
                allow && popup.skipPrompt -> "SKIP_PROMPT"
                allow && sameOrigin -> "SAME_ORIGIN"
                else -> presentedStyle
            }
            markersTestLab.onPopupDecision(sourceTabId, popup, allow, sameOrigin, style,
                userDecision && style != "SKIP_PROMPT" && style != "SAME_ORIGIN")
        }
    }
    val sourceHost = sourceUrl
        ?.let { android.net.Uri.parse(it).host?.takeIf { h -> h.isNotEmpty() } ?: it }
        ?: getString(R.string.popup_alert_source_unknown)

    val onAllow: () -> Unit = {
        recordDecision(true, true)
        val uri = android.net.Uri.parse(newUrl)
        val scheme = uri.scheme?.lowercase()
        val activeWebView = tabManager.activeTab?.webView
        val client = activeWebView?.webViewClient
        val onOutcome: ((String) -> Unit)? = if (markersSafely { markersTestLab.isTrackingPopup(popup) } == true) {
            { outcome -> markersSafely { markersTestLab.recordPopupOutcome(sourceTabId, popup, outcome, "OPEN_IN_APP") }; Unit }
        } else null
        if ((scheme == "http" || scheme == "https") && client != null &&
            client.tryOpenInApp(activeWebView, uri, onOutcome = onOutcome)
        ) {
            popup.decline()
        } else {
            openNewTab(isIncognito = isIncognito, url = newUrl, openerTabId = sourceTabId, popupWindow = popup)
        }
    }

    val onDeny: () -> Unit = {
        recordDecision(false, true)
        markersSafely { markersTestLab.recordPopupOutcome(sourceTab?.id, popup, "CANCELLED", "USER_DENIED") }
        popup.decline()
    }

    if (popup.skipPrompt || sameOrigin) {
        onAllow()
        return
    }

    AdTest.onWindowAsked(popup.session)
    uiState.popupAlertRequest?.let { previous -> previous.onDeny() }
    if (prefs.getString("popup_alert_style", "dialog") == "snackbar") {
        presentedStyle = "snackbar"
        uiState.popupAlertRequest = null
        showClintDestinationSnackbar(
            message = getString(R.string.popup_alert_snackbar_message, sourceHost),
            destination = newUrl,
            actionLabel = getString(R.string.popup_alert_snackbar_action),
            messageText = ResourceText.StringText(R.string.popup_alert_snackbar_message, sourceHost),
            actionText = ResourceText.StringText(R.string.popup_alert_snackbar_action),
            onAction = onAllow,
            onDismissed = {
                if (!resolutionRecorded) {
                    recordDecision(false, false)
                    markersSafely { markersTestLab.recordPopupOutcome(sourceTab?.id, popup, "CANCELLED", "SNACKBAR_DISMISSED") }
                }
                popup.decline()
            }
        )
        return
    }

    uiState.popupAlertRequest = PopupAlertRequest(
        sourceHost = sourceHost,
        newUrl = newUrl,
        onAllow = onAllow,
        onDeny = onDeny
    )
}
