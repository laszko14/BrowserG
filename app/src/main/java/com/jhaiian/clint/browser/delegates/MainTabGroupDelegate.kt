package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.ui.ResourceText
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.home.isClintHomeUrl
import com.jhaiian.clint.profiles.WebProfiles
import com.jhaiian.clint.tabs.BrowserTab
import com.jhaiian.clint.tabs.ClosedTab
import com.jhaiian.clint.tabs.TabGroup
import com.jhaiian.clint.tabs.TabGroupBarState
import com.jhaiian.clint.tabs.TabGroupPrefs
import com.jhaiian.clint.tabs.TabSessionManager
import com.jhaiian.clint.ui.UNDO_SNACKBAR_TIMEOUT_MS
import com.jhaiian.clint.ui.showClintSnackbar
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ClosedTabSnapshot(
    val url: String,
    val title: String,
    val profileId: String,
    val groupId: String?,
    val index: Int,
    val isPinned: Boolean = false
)

internal fun MainActivity.refreshTabGroupBar() {
    val active = tabManager.activeTab
    val group = tabManager.groupOf(active)
    if (active == null || group == null || tabManager.isGhostTab(active) || !prefs.getBoolean(TabGroupPrefs.PREF_SHOW_GROUP_BAR, true)) {
        uiState.tabGroupBar = null
        return
    }
    val members = tabManager.previews().filter { it.groupId == group.id }
    uiState.tabGroupBar = TabGroupBarState(group, members, active.id)
}

internal fun MainActivity.applyTabGroupsSetting() {
    if (TabGroupPrefs.isEnabled(prefs)) {
        if (tabManager.groups.isEmpty()) reloadStoredTabGroups()
        updateTabCount()
        return
    }
    if (tabManager.groups.isEmpty()) {
        updateTabCount()
        return
    }
    // Folders are only hidden: they stay in the database (see TabSessionManager.save) and come back when re-enabled.
    tabManager.removeFromGroup(tabManager.tabs.filter { it.groupId != null }.map { it.id })
    tabManager.groups.clear()
    uiState.tabMenuFocusGroupId = null
    onTabGroupsChanged()
}

private fun MainActivity.reloadStoredTabGroups() {
    lifecycleScope.launch {
        val snapshot = withContext(Dispatchers.IO) {
            runCatching { TabSessionManager.loadSnapshot(this@reloadStoredTabGroups, emptyList()) }.getOrNull()
        } ?: return@launch
        if (!TabGroupPrefs.isEnabled(prefs) || snapshot.groups.isEmpty()) return@launch
        snapshot.groups.forEach { tabManager.restoreGroup(it) }
        val stored = snapshot.tabs.associate { it.tabId to it.groupId }
        tabManager.tabs.forEach { tab ->
            val groupId = stored[tab.id]
            if (tab.groupId == null && groupId != null && tabManager.groups.any { it.id == groupId }) tab.groupId = groupId
        }
        tabManager.normalizeGroups()
        onTabGroupsChanged()
    }
}

internal fun MainActivity.onTabGroupsChanged() {
    updateTabCount()
    saveTabs()
}

internal fun MainActivity.openNewTabInGroup(groupId: String): Boolean {
    if (!TabGroupPrefs.isEnabled(prefs)) return false
    val group = tabManager.group(groupId) ?: return false
    val profileId = tabManager.groupProfile(groupId) ?: return false
    if (!WebProfiles.isAvailable(this, profileId)) return false
    val before = tabManager.activeTab?.id
    openNewTab(isIncognito = group.isIncognito, profileId = profileId, groupId = groupId, requireExactProfile = true)
    if (tabManager.activeTab?.id == before) return false
    onTabGroupsChanged()
    return true
}

internal fun MainActivity.closeTabGroup(groupId: String, message: ResourceText) {
    val group = tabManager.group(groupId) ?: return
    val ids = tabManager.tabs.filter { it.groupId == groupId }.map { it.id }
    if (ids.isEmpty()) {
        tabManager.groups.remove(group)
        onTabGroupsChanged()
    } else {
        closeTabsWithUndo(ids, message, removeGroupId = groupId)
    }
}

internal fun MainActivity.createTabGroupWithNewTab(name: String, color: Int, isIncognito: Boolean = false) {
    openNewTab(isIncognito = isIncognito)
    val tabId = tabManager.activeTab?.id ?: return
    tabManager.createGroup(name, color, listOf(tabId))
    onTabGroupsChanged()
}

internal fun MainActivity.closeTabsWithUndo(ids: List<String>, message: ResourceText, removeGroupId: String? = null) {
    val targets = ids.distinct().mapNotNull { id -> tabManager.tabs.firstOrNull { it.id == id } }
    if (targets.isEmpty()) return
    val previousActiveId = tabManager.activeTab?.id
    val closingAll = targets.map { it.id }.toSet().containsAll(tabManager.previews().map { it.id })
    val snapshots = targets
        .filter { !it.isIncognito && !it.isRefreshLinkTab && !tabManager.isGhostTab(it) }
        .mapNotNull { tab ->
            val url = tab.pendingUrl?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.webView.url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.url.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: return@mapNotNull null
            ClosedTabSnapshot(url, tab.title, tab.profileId, tab.groupId, tabManager.tabs.indexOf(tab), tab.isPinned)
        }
        .sortedBy { it.index }
    val affectedGroupIds = snapshots.mapNotNull { it.groupId }.toSet()
    tabManager.rememberUnownedGroupProfiles(affectedGroupIds)
    val closedGroups = affectedGroupIds.mapNotNull { id ->
        tabManager.group(id)?.let { tabManager.groups.indexOf(it) to it }
    }
    val activeWasClosed = targets.any { it.id == previousActiveId }
    val closedAt = System.currentTimeMillis()
    recordClosedTabs(targets, closedAt)
    targets.forEach { tab ->
        val index = tabManager.tabs.indexOfFirst { it.id == tab.id }
        if (index >= 0) onTabClosed(index)
    }
    if (removeGroupId != null) tabManager.groups.removeAll { it.id == removeGroupId }
    val placeholderTabId = if (closingAll) tabManager.activeTab?.id else null
    onTabGroupsChanged()
    if (snapshots.isEmpty()) return
    showClintSnackbar(message, ResourceText.StringText(R.string.action_undo), timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS) {
        if (reopenClosedTabs(snapshots, closedGroups, placeholderTabId, if (activeWasClosed) null else previousActiveId)) {
            TabSessionManager.removeClosedBatchAsync(this, closedAt)
        }
    }
}

private fun MainActivity.closedTabEntries(tabs: List<BrowserTab>, closedAt: Long): List<ClosedTab> =
    tabs
        .filter { !it.isIncognito && !it.isRefreshLinkTab && !tabManager.isGhostTab(it) }
        .mapNotNull { tab ->
            val url = tab.pendingUrl?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.webView.url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.url.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: return@mapNotNull null
            if (isClintHomeUrl(url)) return@mapNotNull null
            val group = tabManager.group(tab.groupId)
            tabManager.tabs.indexOf(tab) to ClosedTab(
                url = url,
                title = tab.title,
                profileId = tab.profileId,
                groupName = group?.name,
                groupColor = group?.color,
                closedAt = closedAt
            )
        }
        .sortedBy { it.first }
        .map { it.second }

internal fun MainActivity.recordClosedTabs(tabs: List<BrowserTab>, closedAt: Long) {
    TabSessionManager.addClosedAsync(this, closedTabEntries(tabs, closedAt))
}

internal fun MainActivity.reopenClosedTab(entry: ClosedTab): Boolean {
    val profileId = entry.profileId
    if (!WebProfiles.isAvailable(this, profileId)) return false
    val groupName = entry.groupName
    val groupColor = entry.groupColor
    val grouped = TabGroupPrefs.isEnabled(prefs) && groupName != null && groupColor != null
    val match = if (grouped) {
        tabManager.groups.firstOrNull {
            !it.isIncognito && it.name == groupName && it.color == groupColor && tabManager.groupProfile(it.id) == profileId
        }
    } else {
        null
    }
    val before = tabManager.activeTab?.id
    openNewTab(isIncognito = false, url = entry.url, profileId = profileId, groupId = match?.id, requireExactProfile = true)
    if (tabManager.activeTab?.id == before) return false
    if (grouped && match == null) {
        tabManager.activeTab?.id?.let { tabManager.createGroup(groupName, groupColor, listOf(it)) }
    }
    TabSessionManager.removeClosedAsync(this, entry.id)
    onTabGroupsChanged()
    return true
}

private fun MainActivity.reopenClosedTabs(
    snapshots: List<ClosedTabSnapshot>,
    groups: List<Pair<Int, TabGroup>>,
    placeholderTabId: String?,
    keepActiveId: String?
): Boolean {
    val eligible = snapshots.filter { WebProfiles.isAvailable(this, it.profileId) }
    if (eligible.isEmpty()) return false
    val restoredGroupIds = eligible.mapNotNull { it.groupId }.toSet()
    val groupsEnabled = TabGroupPrefs.isEnabled(prefs)
    if (groupsEnabled) groups.sortedBy { it.first }.forEach { (position, group) ->
        if (group.id in restoredGroupIds) {
            val owner = group.ownerProfileId
            val safeGroup = if (owner == null || WebProfiles.isAvailable(this, owner)) group
                else group.copy(ownerProfileId = null)
            tabManager.restoreGroup(safeGroup, position)
        }
    }
    val currentActiveId = tabManager.activeTab?.id
    val reopened = eligible.mapNotNull { snapshot ->
        val id = java.util.UUID.randomUUID().toString()
        val opened = openNewTabSilent(
            snapshot.url,
            id = id,
            deferLoad = true,
            title = snapshot.title,
            profileId = snapshot.profileId,
            groupId = snapshot.groupId.takeIf { groupsEnabled },
            isPinned = snapshot.isPinned
        )
        if (opened) snapshot to id else null
    }
    if (reopened.isEmpty()) return false
    val reopenedIds = reopened.map { it.second }.toSet()
    val order = tabManager.tabs.map { it.id }.filterNot { it in reopenedIds }.toMutableList()
    reopened.forEach { (snapshot, id) -> order.add(snapshot.index.coerceIn(0, order.size), id) }
    tabManager.reorderTo(order)
    tabManager.normalizeGroups()
    val placeholder = placeholderTabId?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
    val placeholderUntouched = placeholder != null && isClintHomeUrl(placeholder.webView.url ?: placeholder.url) && !placeholder.webView.canGoBack()
    if (placeholderUntouched) {
        tabManager.closeTab(tabManager.tabs.indexOf(placeholder))
    }
    val targetId = when {
        keepActiveId != null && tabManager.tabs.any { it.id == keepActiveId } -> keepActiveId
        placeholderUntouched || keepActiveId == null -> reopened.first().second
        else -> currentActiveId
    }
    val targetIndex = tabManager.tabs.indexOfFirst { it.id == targetId }
    if (targetIndex >= 0) tabManager.switchTo(targetIndex)
    attachActiveWebView()
    onTabGroupsChanged()
    return true
}
