package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.browser.logs.BrowserLogs
import com.jhaiian.clint.browser.logs.LogKind
import com.jhaiian.clint.browser.logs.LogPages
import com.jhaiian.clint.browser.markers.markersSafely
import com.jhaiian.clint.browser.find.closeFindForTab
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.home.isClintHomeUrl

import android.annotation.SuppressLint
import com.jhaiian.clint.tabs.BrowserTab
import com.jhaiian.clint.profiles.WebProfiles
import com.jhaiian.clint.tabs.InactiveTabsPolicy
import com.jhaiian.clint.tabs.SavedTab
import com.jhaiian.clint.tabs.TabGroupPrefs
import com.jhaiian.clint.tabs.TabHistoryStore
import com.jhaiian.clint.tabs.TabSessionManager
import com.jhaiian.clint.tabs.TabSessionSnapshot
import com.jhaiian.clint.tabs.TabThumbnailCache
import com.jhaiian.clint.browser.webview.ClintAutofill
import com.jhaiian.clint.browser.webview.ClintWebChromeClient
import com.jhaiian.clint.browser.webview.ClintWebViewClient
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.browser.webview.ClintPopupWindow

internal const val PREF_REMEMBER_BROWSING_MODE = "remember_browsing_mode"
internal const val PREF_LAST_BROWSING_MODE_INCOGNITO = "last_browsing_mode_incognito"
internal const val PREF_BACK_CLOSE_TAB = "back_close_tab"
internal const val DEFAULT_BACK_CLOSE_TAB = "any"

internal fun MainActivity.recordBrowsingMode() {
    val tab = tabManager.activeTab ?: return
    if (tab.isRefreshLinkTab || tab.shortcutId != null || tabManager.isGhostTab(tab)) return
    prefs.edit().putBoolean(PREF_LAST_BROWSING_MODE_INCOGNITO, tab.isIncognito).apply()
}

internal fun MainActivity.shouldReopenInIncognito(): Boolean =
    prefs.getBoolean(PREF_REMEMBER_BROWSING_MODE, false) &&
        prefs.getBoolean(PREF_LAST_BROWSING_MODE_INCOGNITO, false)

internal fun MainActivity.closeAllIncognitoTabs() {
    if (tabManager.activeTab?.isIncognito == true) {
        val target = tabManager.tabs
            .filter { !it.isIncognito && !it.isRefreshLinkTab && !tabManager.isGhostTab(it) }
            .maxByOrNull { it.lastActiveAt }
        if (target != null) {
            tabManager.switchTo(tabManager.tabs.indexOf(target))
            attachActiveWebView()
        }
    }
    tabManager.tabs.filter { it.isIncognito }.map { it.id }.forEach { id ->
        val index = tabManager.tabs.indexOfFirst { it.id == id }
        if (index >= 0) onTabClosed(index)
    }
    tabManager.groups.removeAll { it.isIncognito }
    if (tabManager.activeTab?.isIncognito != false) switchToTabMode(false)
    onTabGroupsChanged()
    recordBrowsingMode()
    if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
        tabManager.activeTab?.webView?.onBackground()
    }
}

internal fun MainActivity.saveTabs() {
    if (!tabSessionReady) return
    val perfStart = android.os.SystemClock.elapsedRealtime()
    try {
        saveTabsNow()
    } finally {
        val elapsed = android.os.SystemClock.elapsedRealtime() - perfStart
        TabPerfStats.saveMs = elapsed
        BrowserLogs.event(LogKind.ACTION, null, "zapis kart ${tabManager.count}, $elapsed ms")
        if (android.util.Log.isLoggable("BrowserGPerf", android.util.Log.DEBUG)) {
            android.util.Log.d("BrowserGPerf", "saveTabs tabs=${tabManager.count} ms=$elapsed")
        }
    }
}

private fun MainActivity.saveTabsNow() {
    tabManager.touchActive()
    val activeTab = tabManager.activeTab
    val restoreActiveId = if (activeTab != null && tabManager.isFramelessGhost(activeTab)) {
        activeTab.previousTabId
    } else {
        null
    }
    val savedTabs = tabManager.tabs
        .filter { !it.isIncognito && !it.isRefreshLinkTab && !tabManager.isFramelessGhost(it) }
        .mapIndexedNotNull { index, tab ->
            val url = tab.pendingUrl?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.webView.url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.url.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: return@mapIndexedNotNull null
            SavedTab(
                position = index,
                url = url,
                title = tab.title,
                isActive = if (restoreActiveId != null) tab.id == restoreActiveId else tab == tabManager.activeTab,
                tabId = tab.id,
                shortcutId = tab.shortcutId,
                lastActiveAt = tab.lastActiveAt,
                profileId = tab.profileId,
                groupId = tab.groupId,
                isPinned = tab.isPinned
            )
        }
    tabManager.rememberUnownedGroupProfiles()
    val savedGroups = tabManager.groups.filterNot { it.isIncognito }
    TabSessionManager.saveAsync(this, savedTabs, savedGroups, preserveStoredGroups = !TabGroupPrefs.isEnabled(prefs))
    val savedIds = savedTabs.mapTo(HashSet()) { it.tabId }
    val histories = HashMap<String, String>()
    tabManager.tabs.forEach { tab ->
        if (tab.id in savedIds && tab.shortcutId == null) tab.webView.exportHistory()?.let { histories[tab.id] = it }
    }
    TabHistoryStore.saveAsync(this, histories, savedIds)
    persistAllShortcutTabGroups()
}

internal fun MainActivity.discardSavedTabs() {
    TabHistoryStore.clearAll(this)
    TabSessionManager.clearSavedSession(this)
    prefs.edit().remove("saved_tab_urls").remove("saved_tab_active").apply()
    TabThumbnailCache.pruneDisk(this, emptySet())
}

internal fun MainActivity.discardSavedTabsAsync() {
    TabHistoryStore.clearAll(this)
    TabSessionManager.clearAsync(this)
    TabThumbnailCache.pruneDisk(this, emptySet())
}

internal fun MainActivity.readTabSnapshot(): TabSessionSnapshot {
    val loaded = TabSessionManager.loadSnapshot(this, legacySavedTabs())
    if (loaded.migratedLegacyTabs) prefs.edit().remove("saved_tab_urls").remove("saved_tab_active").apply()
    val histories = HashMap<String, String>()
    loaded.tabs.forEach { saved ->
        if (saved.shortcutId == null) TabHistoryStore.load(this, saved.tabId)?.let { histories[saved.tabId] = it }
    }
    return loaded.copy(histories = histories)
}

internal fun MainActivity.restoreTabs(snapshot: TabSessionSnapshot): Boolean {
    val perfStart = android.os.SystemClock.elapsedRealtime()
    val result = restoreTabsNow(snapshot)
    val elapsed = android.os.SystemClock.elapsedRealtime() - perfStart
    TabPerfStats.restoreMs = elapsed
    publishTabStats()
    perfLog("restoreTabs tabs=${snapshot.tabs.size} ok=$result ms=$elapsed")
    return result
}

private fun MainActivity.restoreTabsNow(snapshot: TabSessionSnapshot): Boolean {
    val profiles = com.jhaiian.clint.profiles.ProfileRepository.all(this).mapTo(mutableSetOf(WebProfiles.DEFAULT_ID)) { it.id }
    val available = snapshot.withAvailableProfiles(profiles)
    val groupsEnabled = TabGroupPrefs.isEnabled(prefs)
    if (groupsEnabled) available.groups.forEach { tabManager.restoreGroup(it) }
    val savedTabs = available.tabs.filter { it.shortcutId == null }
    if (savedTabs.isEmpty()) return false
    val activeIndex = savedTabs.indexOfFirst { it.isActive }.coerceAtLeast(0)
    val restored = savedTabs.filterIndexed { index, saved ->
        openNewTabSilent(saved.url, saved.tabId, saved.shortcutId, deferLoad = index != activeIndex, title = saved.title,
            profileId = saved.profileId, groupId = saved.groupId.takeIf { groupsEnabled }, isPinned = saved.isPinned,
            history = snapshot.histories[saved.tabId])
    }
    if (restored.isEmpty()) return false
    val activeTabId = restored.firstOrNull { it.isActive }?.tabId ?: restored.first().tabId
    tabManager.switchTo(tabManager.tabs.indexOfFirst { it.id == activeTabId })
    restored.forEach { saved ->
        tabManager.tabs.firstOrNull { it.id == saved.tabId }?.lastActiveAt = saved.lastActiveAt
    }
    attachActiveWebView()
    TabThumbnailCache.pruneDisk(this, restored.map { it.tabId }.toSet())
    return true
}

private fun MainActivity.updateTabTitle(tab: BrowserTab, title: String) {
    if (tab.title == title) return
    tab.title = title
    if (tabManager.activeTab?.id == tab.id) {
        updateTabCount()
    } else {
        uiState.tabsRevision++
        if (uiState.tabStrip != null) refreshTabStrip()
    }
}

internal fun MainActivity.closeInactiveTabs() {
    val setting = InactiveTabsPolicy.normalize(prefs.getString(InactiveTabsPolicy.PREF_DELETE_INACTIVE_TABS, null))
    if (setting == InactiveTabsPolicy.NEVER) return
    tabManager.touchActive()
    val activeId = tabManager.activeTab?.id ?: return
    val threshold = InactiveTabsPolicy.thresholdMillis(setting)
    val now = System.currentTimeMillis()
    val expired = tabManager.tabs.filter { tab ->
        tab.id != activeId &&
            !tab.isRefreshLinkTab &&
            !tabManager.isGhostTab(tab) &&
            !tab.isPinned &&
            !tab.webView.isMediaPlaying &&
            now - tab.lastActiveAt >= threshold
    }
    if (expired.isEmpty()) return
    recordClosedTabs(expired, now)
    expired.forEach { tab ->
        removeDesktopScript(tab)
        com.jhaiian.clint.mediacapture.MediaCaptureStore.removeTab(tab.id)
        if (!tab.isIncognito) com.jhaiian.clint.ui.FaviconCache.evict(this, tab.url)
        TabThumbnailCache.evict(this, tab.id)
        val index = tabManager.tabs.indexOfFirst { it.id == tab.id }
        if (index != -1) tabManager.closeTab(index)
    }
    val activeIndex = tabManager.tabs.indexOfFirst { it.id == activeId }
    if (activeIndex != -1) tabManager.activeIndex = activeIndex
    updateTabCount()
    saveTabs()
}

internal fun MainActivity.captureActiveTabThumbnail() {
    if (uiState.isHomePage) return
    val tab = tabManager.activeTab ?: return
    TabThumbnailCache.capture(tab.id, tab.webView, tab.isIncognito)
}

private fun MainActivity.legacySavedTabs(): List<SavedTab> {
    val urls = prefs.getString("saved_tab_urls", null)?.lineSequence()?.filter { it.isNotEmpty() }?.toList().orEmpty()
    if (urls.isEmpty()) return emptyList()
    val activeIndex = prefs.getInt("saved_tab_active", 0).coerceIn(0, urls.lastIndex)
    return urls.mapIndexed { index, url ->
        SavedTab(position = index, url = url, title = "", isActive = index == activeIndex,
            tabId = java.util.UUID.randomUUID().toString())
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal fun MainActivity.openNewTabSilent(
    url: String,
    id: String = java.util.UUID.randomUUID().toString(),
    shortcutId: String? = null,
    deferLoad: Boolean = false,
    title: String? = null,
    profileId: String = WebProfiles.DEFAULT_ID,
    groupId: String? = null,
    isPinned: Boolean = false,
    history: String? = null
): Boolean {
    if (!WebProfiles.isAvailable(this, profileId)) return false
    val webView = createClintWebView(false, profileId, deferLoad)
    if (history != null) webView.stageHistory(url, history)
    val tab = BrowserTab(id = id, url = url, shortcutId = shortcutId, profileId = WebProfiles.profileOf(webView), groupId = groupId, isPinned = isPinned, webView = webView)
    if (!title.isNullOrBlank()) tab.title = title
    tabManager.add(tab)
    if (isDesktopMode) addDesktopScript(tab)
    addAutoplayScript(tab)
    addDoNotTrackScript(tab)
    addDataSaverMediaScript(tab)
    webView.webViewClient = ClintWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageStarted(url) },
        onPageFinishedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageFinished(url) },
        onTabUrlUpdatedCallback = { wv, url -> onTabUrlUpdated(wv, url) },
        onWebsiteBlockedCallback = { blockedUrl -> onWebsiteBlocked(blockedUrl, tab.url, tab.id) },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ClintWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { title ->
            updateTabTitle(tab, title)
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { url -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(url) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, tab.isIncognito, tab.id)
        }
    )
    if (deferLoad) tab.pendingUrl = url else {
        webView.loadUrl(url)
    }
    return true
}

internal fun MainActivity.openNewTabInBackground(url: String, openerTabId: String? = null, markerRequestObject: Any? = null): BrowserTab {
    val sourceTab = openerTabId?.let { id -> tabManager.tabs.firstOrNull { it.id == id } } ?: tabManager.activeTab
    val countBefore = tabManager.tabs.size
    val isIncognito = sourceTab?.isIncognito == true
    val sourceProfile = sourceTab?.takeIf { !it.isIncognito }?.profileId ?: tabManager.activeProfileId
    // A link opened in the background is not loaded until the user opens that tab (same lazy path as restored tabs).
    val deferLoad = prefs.getBoolean(PREF_DEFER_BACKGROUND_TAB_LOAD, true)
    val webView = createClintWebView(isIncognito, WebProfiles.resolve(this, sourceProfile), deferOpen = deferLoad)
    val inheritedGroupId = sourceTab?.groupId
    val tab = BrowserTab(url = url, isIncognito = isIncognito, openerTabId = openerTabId, profileId = WebProfiles.profileOf(webView), groupId = inheritedGroupId, webView = webView)
    tabManager.addInBackground(tab)
    markersSafely { markersTestLab.onTabCreated(tab, sourceTab?.id, countBefore, tabManager.tabs.size, requestObject = markerRequestObject) }
    if (isDesktopMode) addDesktopScript(tab)
    addAutoplayScript(tab)
    addDoNotTrackScript(tab)
    addDataSaverMediaScript(tab)
    webView.webViewClient = ClintWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageStarted(url) },
        onPageFinishedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageFinished(url) },
        onTabUrlUpdatedCallback = { wv, url -> onTabUrlUpdated(wv, url) },
        onWebsiteBlockedCallback = { blockedUrl -> onWebsiteBlocked(blockedUrl, tab.url, tab.id) },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ClintWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { title ->
            updateTabTitle(tab, title)
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { url -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(url) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, tab.isIncognito, tab.id)
        }
    )
    if (deferLoad) tab.pendingUrl = url else webView.loadUrl(url)
    updateTabCount()
    return tab
}

internal const val PREF_DEFER_BACKGROUND_TAB_LOAD = "defer_background_tab_load"

internal fun MainActivity.activeProfileId(): String = tabManager.activeProfileId

internal fun MainActivity.applyActiveProfile(profileId: String) {
    val resolved = WebProfiles.resolve(this, profileId)
    if (resolved != tabManager.activeProfileId) {
        uiState.tabMenuExpandedGroupId = null
        uiState.tabMenuExpandedProfileId = null
        resetSideDrawer()
    }
    tabManager.activeProfileId = resolved
    com.jhaiian.clint.profiles.ActiveProfile.set(this, resolved)
    com.jhaiian.clint.extensions.ClintExtensions.applyProfile(resolved)
    uiState.profileRevision++
    markersSafely { markersTestLab.onProfileRevisionChanged() }
}

internal fun MainActivity.syncProfileToActiveTab(tab: BrowserTab) {
    if (tab.isIncognito || tabManager.effectiveShortcutId(tab) != null) return
    if (tab.profileId != tabManager.activeProfileId) applyActiveProfile(tab.profileId)
}

internal fun MainActivity.switchProfile(profileId: String) {
    val resolved = WebProfiles.resolve(this, profileId)
    val active = tabManager.activeTab
    if (active != null && !active.isIncognito && active.profileId == resolved) return
    captureActiveTabThumbnail()
    val index = tabManager.lastActiveTabIndexIn(resolved)
    if (index == -1) {
        openNewTab(isIncognito = false, profileId = resolved)
    } else {
        tabManager.switchTo(index)
        attachActiveWebView()
    }
    onTabGroupsChanged()
    if (uiState.tabStrip != null) refreshTabStrip()
    saveTabs()
}

internal fun MainActivity.wipeTemporaryIfUnused(profileId: String) {
    if (profileId == WebProfiles.DEFAULT_ID) return
    if (tabManager.tabs.any { !it.isIncognito && it.profileId == profileId }) return
    if (com.jhaiian.clint.profiles.ProfileRepository.get(this, profileId)?.temporary != true) return
    if (tabManager.removeEmptyGroupsOwnedBy(profileId)) uiState.tabsRevision++
    com.jhaiian.clint.profiles.ProfileWiper.eraseData(this, profileId, keepDownloads = false)
}

internal fun MainActivity.openNewTab(isIncognito: Boolean, url: String = getHomepageUrl(isIncognito), openerTabId: String? = null, shortcutId: String? = null, previousTabId: String? = null, profileId: String? = null, groupId: String? = null, popupWindow: ClintPopupWindow? = null, markerRequestObject: Any? = null, requireExactProfile: Boolean = false) {
    if (requireExactProfile && (profileId == null || !WebProfiles.isAvailable(this, profileId))) return
    captureActiveTabThumbnail()
    val resolvedGroupId = groupId ?: openerTabId
        ?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
        ?.takeIf { it.isIncognito == isIncognito && shortcutId == null }
        ?.groupId
    val requestedProfile = when {
        isIncognito -> WebProfiles.DEFAULT_ID
        profileId != null -> profileId
        else -> openerTabId
            ?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
            ?.takeIf { !it.isIncognito }
            ?.profileId
            ?: tabManager.activeProfileId
    }
    if (WebProfiles.isDeleting(requestedProfile)) return
    val resolvedProfile = if (requireExactProfile) requestedProfile else WebProfiles.resolve(this, requestedProfile)
    val inShortcut = shortcutId != null || openerTabId
        ?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
        ?.let { tabManager.effectiveShortcutId(it) } != null
    if (!isIncognito && !inShortcut && resolvedProfile != tabManager.activeProfileId) applyActiveProfile(resolvedProfile)
    val adoptSession = popupWindow?.session
    val webView = createClintWebView(isIncognito, resolvedProfile, adoptSession = adoptSession)
    val sourceTabId = openerTabId ?: tabManager.activeTab?.id
    val countBefore = tabManager.tabs.size
    val tab = BrowserTab(isIncognito = isIncognito, openerTabId = openerTabId, shortcutId = shortcutId, previousTabId = previousTabId, profileId = WebProfiles.profileOf(webView), groupId = resolvedGroupId, webView = webView)
    val index = tabManager.add(tab)
    markersSafely { markersTestLab.onTabCreated(tab, sourceTabId, countBefore, tabManager.tabs.size, popupWindow, markerRequestObject) }
    if (isDesktopMode) addDesktopScript(tab)
    addAutoplayScript(tab)
    addDoNotTrackScript(tab)
    addDataSaverMediaScript(tab)
    webView.webViewClient = ClintWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageStarted(url) },
        onPageFinishedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageFinished(url) },
        onTabUrlUpdatedCallback = { wv, url -> onTabUrlUpdated(wv, url) },
        onWebsiteBlockedCallback = { blockedUrl -> onWebsiteBlocked(blockedUrl, tab.url, tab.id) },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ClintWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { title ->
            updateTabTitle(tab, title)
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { url -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(url) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, isIncognito, tab.id)
        },
        onPopupRejected = { popup, reason -> markersSafely { markersTestLab.recordPopupOutcome(tab.id, popup, "SESSION_FAILED", reason) } },
        onCloseWindowRequest = {
            if (adoptSession != null) {
                com.jhaiian.clint.browser.webview.ClintGecko.main.post {
                    if (tabManager.activeTab?.id == tab.id) closePopupTabToOpener(tab)
                }
            }
        }
    )
    tabManager.switchTo(index)
    attachActiveWebView()
    if (popupWindow != null && adoptSession != null) {
        tab.url = url
        uiState.isHomePage = false
        updateAddressBar(url)
        popupWindow.accept()
        webView.bindAdoptedSession(url, popupWindow.title, popupWindow.isLoaded)
    } else {
        popupWindow?.decline()
        loadUrl(url)
    }
}

internal fun MainActivity.switchToTabMode(incognito: Boolean) {
    val index = tabManager.tabs.indexOfLast {
        it.isIncognito == incognito && !it.isRefreshLinkTab && !tabManager.isGhostTab(it)
    }
    if (index == -1) {
        openNewTab(isIncognito = incognito)
        return
    }
    captureActiveTabThumbnail()
    tabManager.switchTo(index)
    attachActiveWebView()
}

internal fun MainActivity.attachActiveWebView() {
    val tab = tabManager.activeTab ?: run {
        markersSafely { videoMarkers.onTabChanged() }
        return
    }
    if (sideDrawer.side == com.jhaiian.clint.browser.DrawerSide.RIGHT && sideDrawer.source?.tabId != tab.id) {
        resetSideDrawer()
    }
    closeFindForTab(tab.webView)
    val fullscreenWebView = fullscreenView as? ClintWebView
    if (fullscreenWebView != null && fullscreenWebView !== tab.webView) {
        fullscreenWebView.broadcastScript("window.__clintVt&&window.__clintVt.release()")
        exitFullscreen()
    }
    tab.lastActiveAt = System.currentTimeMillis()
    ClintAutofill.cancel(this)
    webContainer.removeAllViews()
    (tab.webView.parent as? android.view.ViewGroup)?.removeView(tab.webView)
    webContainer.addView(tab.webView, android.view.ViewGroup.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        android.view.ViewGroup.LayoutParams.MATCH_PARENT
    ))
    autoDesktopPendingReload = null
    syncDesktopModeForUrl(tab.pendingUrl ?: tab.webView.url ?: tab.url)
    tab.pendingUrl?.let { pending ->
        tab.pendingUrl = null
        tab.webView.loadUrl(pending)
    }
    updateIncognitoState(tab.isIncognito)
    uiState.activeTabId = tab.id
    if (BrowserLogs.active) {
        publishTabStats()
        LogPages.action(tab.webView, "przejście na kartę")
    }
    com.jhaiian.clint.extensions.ClintExtensions.setActiveSession(tab.webView.session)
    updateSwipeRefreshColors(tab.isIncognito)
    syncProfileToActiveTab(tab)
    markersSafely { markersTestLab.onProfileRevisionChanged() }
    markersSafely { markersTestLab.onActiveTabChanged(tab) }
    markersSafely { videoMarkers.onTabChanged() }
    updateTabCount()
    updateAddressBar(tab.webView.url ?: tab.url)
    uiState.pageLoadProgress = tab.webView.progress
    uiState.isPageLoading = tab.webView.progress < 100
    updateNavigationState()
    updateBookmarkIcon()
    nestedScrollActive = false
    canvasTouchActive = false
    hasWebBottomNav = false
    animateBottomBarTo(0f, animated = false)
    attachScrollListener(tab.webView)
    injectScrollTracker(tab.webView)
    syncTabPlayback()
    refreshVideoCandidates(tab.webView)
}

internal fun MainActivity.syncTabPlayback() {
    val activeId = tabManager.activeTab?.id
    tabManager.tabs.forEach { tab ->
        if (tab.id == activeId) {
            tab.webView.onResume()
        } else if (tab.pendingUrl == null) {
            tab.webView.onPause()
        }
    }
    trimBackgroundTabsSoon()
}

internal fun MainActivity.focusTabById(tabId: String) {
    val index = tabManager.tabs.indexOfFirst { it.id == tabId }
    if (index < 0 || index == tabManager.activeIndex) return
    onTabSelected(index)
}

internal fun MainActivity.toggleTabMute(tabId: String) {
    val tab = tabManager.tabs.firstOrNull { it.id == tabId } ?: return
    tab.webView.setAudioMuted(!tab.webView.audioState.muted)
    uiState.tabsRevision++
}

@SuppressLint("SetJavaScriptEnabled")
internal fun MainActivity.openRefreshLinkTab(url: String) {
    captureActiveTabThumbnail()
    val webView = createClintWebView(false)
    val tab = BrowserTab(url = url, isRefreshLinkTab = true, webView = webView)
    val index = tabManager.add(tab)
    if (isDesktopMode) addDesktopScript(tab)
    addAutoplayScript(tab)
    addDoNotTrackScript(tab)
    addDataSaverMediaScript(tab)
    webView.webViewClient = ClintWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { u -> if (tabManager.activeTab?.id == tab.id) onPageStarted(u) },
        onPageFinishedCallback = { u -> if (tabManager.activeTab?.id == tab.id) onPageFinished(u) },
        onTabUrlUpdatedCallback = { wv, u -> onTabUrlUpdated(wv, u) },
        onWebsiteBlockedCallback = { blockedUrl -> onWebsiteBlocked(blockedUrl, tab.url, tab.id) },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ClintWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { title ->
            updateTabTitle(tab, title)
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { u -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(u) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, false, tab.id)
        }
    )
    tabManager.switchTo(index)
    attachActiveWebView()
    loadUrl(url)
}

internal fun MainActivity.cleanupRefreshLinkTabs() {
    val previousIndex = refreshLinkSession?.previousTabIndex ?: -1
    val indices = tabManager.tabs.indices.filter { tabManager.tabs[it].isRefreshLinkTab }.reversed()
    for (i in indices) {
        tabManager.closeTab(i)
    }
    resetProgressBar()
    if (tabManager.tabs.isEmpty()) {
        openNewTab(isIncognito = false, url = getHomepageUrl(false))
        return
    }
    val targetIndex = when {
        previousIndex in tabManager.tabs.indices -> previousIndex
        else -> (tabManager.tabs.size - 1).coerceAtLeast(0)
    }
    tabManager.switchTo(targetIndex)
    attachActiveWebView()
}

internal fun MainActivity.closePopupTabToOpener(tab: BrowserTab): Boolean {
    if (tabManager.activeTab?.id != tab.id) return false
    val openerId = tab.openerTabId ?: return false
    val shortcutId = tabManager.effectiveShortcutId(tab)
    val opener = tabManager.tabs.firstOrNull { it.id == openerId } ?: return false
    if (!canReturnToTabOnBack(tab, opener, shortcutId)) return false
    // Any inherited shortcut chain through this tab starts with a child without its own shortcut ID.
    if (shortcutId != null && tabManager.tabs.any { it.openerTabId == tab.id && it.shortcutId == null }) {
        return false
    }
    onTabClosed(tabManager.activeIndex, nextTabId = opener.id)
    return true
}

internal fun MainActivity.closeTabOnBack(tab: BrowserTab): Boolean {
    if (tabManager.activeTab?.id != tab.id || tab.isPinned || tab.isRefreshLinkTab) return false
    val mode = prefs.getString(PREF_BACK_CLOSE_TAB, DEFAULT_BACK_CLOSE_TAB) ?: DEFAULT_BACK_CLOSE_TAB
    if (mode == "never") return false
    if (closePopupTabToOpener(tab)) return true
    if (mode != "any" || tabManager.effectiveShortcutId(tab) != null) return false

    val lastUsed = tabManager.tabs
        .filter { canReturnToTabOnBack(tab, it, shortcutId = null) }
        .maxByOrNull { it.lastActiveAt }
    if (lastUsed != null) {
        if (!tab.isIncognito) recordClosedTabs(listOf(tab), System.currentTimeMillis())
        onTabClosed(tabManager.activeIndex, nextTabId = lastUsed.id)
        return true
    }

    val url = tab.pendingUrl?.takeIf { it.isNotEmpty() && it != "about:blank" }
        ?: tab.webView.url?.takeIf { it.isNotEmpty() && it != "about:blank" }
        ?: tab.url
    if (isClintHomeUrl(url) || !isWebAddress(url)) return false
    val homeUrl = formatUrl(getHomepageUrl(tab.isIncognito))
    if (url.substringBefore('#').trimEnd('/') == homeUrl.substringBefore('#').trimEnd('/')) return false
    if (!tab.isIncognito && WebProfiles.resolve(this, tab.profileId) != tab.profileId) return false

    if (!tab.isIncognito) recordClosedTabs(listOf(tab), System.currentTimeMillis())
    onTabClosed(tabManager.activeIndex, sameContextHomeUrl = homeUrl)
    return true
}

private fun MainActivity.canReturnToTabOnBack(tab: BrowserTab, target: BrowserTab, shortcutId: String?): Boolean =
    target.id != tab.id && !tab.isRefreshLinkTab && !target.isRefreshLinkTab &&
        target.isIncognito == tab.isIncognito && target.profileId == tab.profileId &&
        tabManager.effectiveShortcutId(target) == shortcutId
