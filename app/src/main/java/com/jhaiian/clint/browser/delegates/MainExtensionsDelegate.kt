package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.extensions.ClintExtensions

internal fun MainActivity.setupExtensions() {
    ClintExtensions.tabOpenerOwner = this
    ClintExtensions.tabOpener = { url, active, markerRequestObject ->
        runCatching {
            val openerId = tabManager.activeTab?.id
            if (active) {
                openNewTab(false, url, openerTabId = openerId, profileId = com.jhaiian.clint.profiles.WebProfiles.DEFAULT_ID, markerRequestObject = markerRequestObject)
                tabManager.activeTab?.webView?.session
            } else {
                openNewTabInBackground(url, openerId, markerRequestObject)
                null
            }
        }.getOrNull()
    }
    ClintExtensions.tabCloser = { session -> closeTabForExtension(session) }
}

internal fun MainActivity.teardownExtensions() {
    if (ClintExtensions.tabOpenerOwner === this) {
        ClintExtensions.tabOpener = null
        ClintExtensions.tabCloser = null
        ClintExtensions.tabOpenerOwner = null
    }
}
