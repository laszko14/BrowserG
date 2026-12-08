package com.jhaiian.clint.tabs

enum class TabSortMode { LAST_USED, SITE, TITLE }

class TabManager {

    val tabs = mutableListOf<BrowserTab>()
    val groups = mutableListOf<TabGroup>()
    var activeIndex = 0
    var framelessShortcutIds: Set<String> = emptySet()
    var activeProfileId: String = com.jhaiian.clint.profiles.WebProfiles.DEFAULT_ID

    val activeTab: BrowserTab? get() = tabs.getOrNull(activeIndex)
    val count: Int get() = tabs.size

    internal data class ArrangementTab(
        val id: String,
        val groupId: String?,
        val profileId: String,
        val isIncognito: Boolean,
        val isPinned: Boolean,
        val movable: Boolean
    )

    internal data class Arrangement(
        val tabs: List<ArrangementTab>,
        val groupIds: List<String>,
        val profileId: String,
        val isIncognito: Boolean
    )

    internal fun arrangement(): Arrangement = Arrangement(
        tabs.map { ArrangementTab(it.id, it.groupId, it.profileId, it.isIncognito, it.isPinned,
            !it.isPinned && !it.isRefreshLinkTab && !isGhostTab(it)) },
        groups.map { it.id }, activeProfileId, activeTab?.isIncognito == true
    )

    fun touchActive() {
        activeTab?.lastActiveAt = System.currentTimeMillis()
    }

    fun add(tab: BrowserTab): Int {
        touchActive()
        tabs.add(tab)
        normalizeGroups(tab.id)
        return activeIndex
    }

    fun addInBackground(tab: BrowserTab): Int {
        tabs.add(tab)
        normalizeGroups()
        return tabs.indexOf(tab)
    }

    fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val tab = tabs[index]
        val activeTabId = activeTab?.id
        val wasActive = tab.id == activeTabId
        if (tab.isIncognito) {
            tab.webView.clearCache(true)
            tab.webView.clearHistory()
        }
        rememberUnownedGroupProfiles(setOfNotNull(tab.groupId))
        releaseWebView(tab)
        tabs.removeAt(index)
        if (!wasActive) {
            activeIndex = tabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
        } else {
            val groupId = tab.groupId
            val sibling = if (groupId == null) null else {
                tabs.getOrNull(index)?.takeIf { it.groupId == groupId && !isGhostTab(it) }
                    ?: tabs.getOrNull(index - 1)?.takeIf { it.groupId == groupId && !isGhostTab(it) }
            }
            activeIndex = when {
                sibling != null -> tabs.indexOf(sibling)
                activeIndex >= tabs.size -> (tabs.size - 1).coerceAtLeast(0)
                else -> activeIndex
            }
        }
    }

    private fun releaseWebView(tab: BrowserTab) {
        val webView = tab.webView
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.webViewClient = null
        webView.webChromeClient = null
        webView.destroy()
        com.jhaiian.clint.profiles.WebProfiles.unregisterTab(tab.id)
    }

    fun switchTo(index: Int) {
        if (index !in tabs.indices) return
        touchActive()
        activeIndex = index
        touchActive()
    }

    fun effectiveShortcutId(tab: BrowserTab): String? {
        if (tab.shortcutId != null) return tab.shortcutId
        var openerId = tab.openerTabId
        val visited = mutableSetOf<String>()
        while (openerId != null && visited.add(openerId)) {
            val opener = tabs.firstOrNull { it.id == openerId } ?: return null
            if (opener.shortcutId != null) return opener.shortcutId
            openerId = opener.openerTabId
        }
        return null
    }

    fun isFramelessGhost(tab: BrowserTab): Boolean {
        val shortcutId = effectiveShortcutId(tab) ?: return false
        return shortcutId in framelessShortcutIds
    }

    fun isGhostTab(tab: BrowserTab): Boolean = isFramelessGhost(tab)

    fun lastActiveTabIndexIn(profileId: String): Int {
        var best = -1
        tabs.forEachIndexed { index, tab ->
            if (!tab.isIncognito && tab.profileId == profileId && effectiveShortcutId(tab) == null && !tab.isRefreshLinkTab) {
                if (best == -1 || tab.lastActiveAt > tabs[best].lastActiveAt) best = index
            }
        }
        return best
    }

    fun previews(): List<TabPreview> = tabs.filter { !isGhostTab(it) }.map {
        val isHome = com.jhaiian.clint.browser.home.isClintHomeUrl(it.url)
        TabPreview(
            it.id, if (isHome) "" else it.title, if (isHome) "" else it.url,
            it.isIncognito, it.profileId, it.webView.audioState, it.groupId, it.isPinned
        )
    }

    fun moveTab(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in tabs.indices || toIndex !in tabs.indices || fromIndex == toIndex) return
        val activeTabId = activeTab?.id
        val tab = tabs.removeAt(fromIndex)
        tabs.add(toIndex, tab)
        if (activeTabId != null) activeIndex = tabs.indexOfFirst { it.id == activeTabId }
        normalizeGroups()
        syncGroupOrderFromTabs()
    }

    fun reorderTo(orderedIds: List<String>) {
        applyArrangement(orderedIds, emptyMap())
    }

    fun setPinned(tabIds: List<String>, pinned: Boolean) {
        val activeTabId = activeTab?.id
        val ids = tabIds.toSet()
        val targets = tabs.filter { it.id in ids && it.isPinned != pinned && !isGhostTab(it) && !it.isRefreshLinkTab }
        if (targets.isEmpty()) return
        val targetIds = targets.map { it.id }.toSet()
        if (pinned) rememberUnownedGroupProfiles(targets.mapNotNull { it.groupId }.toSet())
        tabs.removeAll { it.id in targetIds }
        targets.forEach {
            it.isPinned = pinned
            if (pinned) it.groupId = null
        }
        tabs.addAll(tabs.indexOfLast { it.isPinned } + 1, targets)
        normalizeGroups(activeTabId)
    }

    fun sortTabs(mode: TabSortMode) {
        val comparator = sortComparator(mode)
        val visible = tabs.filter { !isGhostTab(it) }
        val pinned = visible.filter { it.isPinned }.sortedWith(comparator)
        val rest = visible.filter { !it.isPinned }
        val emitted = mutableSetOf<String>()
        val units = ArrayList<List<BrowserTab>>()
        rest.forEach { tab ->
            val groupId = tab.groupId
            if (groupId == null) units.add(listOf(tab))
            else if (emitted.add(groupId)) units.add(rest.filter { it.groupId == groupId }.sortedWith(comparator))
        }
        val ordered = pinned + units.sortedWith { a, b -> comparator.compare(a.first(), b.first()) }.flatten()
        reorderTo(ordered.map { it.id })
        syncGroupOrderFromTabs()
    }

    fun groupBySite(): Int {
        val buckets = tabs
            .filter { it.groupId == null && !it.isPinned && !isGhostTab(it) && !it.isRefreshLinkTab }
            .groupBy { Triple(it.isIncognito, it.profileId, siteOf(it)) }
            .filter { it.key.third.isNotEmpty() && it.value.size >= 2 }
        val usedColors = groups.map { it.color }.toMutableList()
        var created = 0
        buckets.values.forEach { members ->
            val color = TabGroupColor.next(usedColors)
            val group = createGroup(suggestGroupName(members.map { it.url }), color, members.map { it.id })
            if (group != null) {
                usedColors.add(color)
                created++
            }
        }
        return created
    }

    private fun siteOf(tab: BrowserTab): String =
        runCatching { android.net.Uri.parse(tab.url).host }.getOrNull().orEmpty().removePrefix("www.").lowercase()

    private fun sortComparator(mode: TabSortMode): Comparator<BrowserTab> {
        val collator = java.text.Collator.getInstance()
        return when (mode) {
            TabSortMode.LAST_USED -> compareByDescending { it.lastActiveAt }
            TabSortMode.TITLE -> Comparator { a, b -> collator.compare(a.title, b.title) }
            TabSortMode.SITE -> Comparator { a, b ->
                val hostA = siteOf(a)
                val hostB = siteOf(b)
                when {
                    hostA.isEmpty() != hostB.isEmpty() -> if (hostA.isEmpty()) 1 else -1
                    hostA != hostB -> hostA.compareTo(hostB)
                    else -> collator.compare(a.title, b.title)
                }
            }
        }
    }

    fun group(groupId: String?): TabGroup? = groupId?.let { id -> groups.firstOrNull { it.id == id } }

    fun groupOf(tab: BrowserTab?): TabGroup? = group(tab?.groupId)

    fun tabsInGroup(groupId: String): List<BrowserTab> = tabs.filter { it.groupId == groupId && !isGhostTab(it) }

    fun createGroup(name: String, color: Int, tabIds: List<String>): TabGroup? {
        val members = groupableTabs(tabIds)
        val first = members.firstOrNull() ?: return null
        if (members.size != tabIds.size || members.any {
                it.isPinned || it.isIncognito != first.isIncognito || it.profileId != first.profileId
            }) return null
        val group = createEmptyGroup(name, color, first.isIncognito, first.profileId)
        if (moveIntoGroup(members, group.id)) return group
        groups.remove(group)
        return null
    }

    fun createEmptyGroup(name: String, color: Int, isIncognito: Boolean, profileId: String): TabGroup =
        TabGroup(name = name, color = color, isIncognito = isIncognito, ownerProfileId = profileId).also(groups::add)

    internal fun groupProfiles(): Map<String, String?> {
        val members = tabs.groupBy { it.groupId }
        return groups.associate { group -> group.id to groupProfile(group, members[group.id].orEmpty()) }
    }

    fun groupProfile(groupId: String): String? {
        val group = group(groupId) ?: return null
        return groupProfile(group, tabs.filter { it.groupId == groupId })
    }

    private fun groupProfile(group: TabGroup, members: List<BrowserTab>): String? {
        val memberProfiles = members.map { it.profileId }.distinct()
        val owner = group.ownerProfileId
        return when {
            memberProfiles.isEmpty() -> owner
            memberProfiles.size != 1 -> null
            owner == null || owner == memberProfiles.single() -> memberProfiles.single()
            else -> null
        }
    }

    internal fun rememberUnownedGroupProfiles(groupIds: Set<String> = groups.map { it.id }.toSet()) {
        val candidates = groups.withIndex().filter { (_, group) ->
            group.id in groupIds && !group.isIncognito && group.ownerProfileId == null
        }
        if (candidates.isEmpty()) return
        val members = tabs.groupBy { it.groupId }
        for ((index, group) in candidates) {
            val current = members[group.id].orEmpty()
            if (current.isEmpty() || current.any { it.isIncognito }) continue
            val owner = groupProfile(group, current) ?: continue
            groups[index] = group.copy(ownerProfileId = owner)
        }
    }

    fun addToGroup(tabIds: List<String>, groupId: String): Boolean {
        val group = group(groupId) ?: return false
        val profile = groupProfile(groupId) ?: return false
        val members = groupableTabs(tabIds)
        if (members.size != tabIds.size || members.any {
                it.isPinned || it.isIncognito != group.isIncognito || it.profileId != profile
            }) return false
        return moveIntoGroup(members.filter { it.groupId != groupId }, groupId)
    }

    fun removeFromGroup(tabIds: List<String>): Boolean {
        val ids = tabIds.toSet()
        if (ids.size != tabIds.size || tabs.count { it.id in ids } != ids.size) return false
        val members = tabs.filter { it.id in ids && it.groupId != null }
        if (members.isEmpty()) return false
        val order = tabs.toMutableList()
        members.groupBy { it.groupId }.forEach { (groupId, leaving) ->
            val start = order.indexOfFirst { it.groupId == groupId }
            order.removeAll(leaving.toSet())
            val lastMember = order.indexOfLast { it.groupId == groupId }
            order.addAll(if (lastMember >= 0) lastMember + 1 else start.coerceAtMost(order.size), leaving)
        }
        return applyArrangement(order.map { it.id }, members.associate { it.id to null })
    }

    fun ungroup(groupId: String) {
        val members = tabs.filter { it.groupId == groupId }.map { it.id }
        if (members.isEmpty() || removeFromGroup(members)) groups.removeAll { it.id == groupId }
    }

    fun updateGroup(groupId: String, transform: (TabGroup) -> TabGroup) {
        val index = groups.indexOfFirst { it.id == groupId }
        if (index >= 0) {
            val group = groups[index]
            groups[index] = transform(group).copy(id = groupId, isIncognito = group.isIncognito, ownerProfileId = group.ownerProfileId)
        }
    }

    fun restoreGroup(group: TabGroup, position: Int = groups.size) {
        if (groups.none { it.id == group.id }) groups.add(position.coerceIn(0, groups.size), group)
    }

    // Validate the entire permutation before applying any assignment.
    fun applyArrangement(orderedIds: List<String>, assignments: Map<String, String?>): Boolean {
        val byId = tabs.associateBy { it.id }
        val orderedSet = orderedIds.toSet()
        if (byId.size != tabs.size || orderedIds.size != orderedSet.size || !byId.keys.containsAll(orderedSet) ||
            !orderedSet.containsAll(assignments.keys)
        ) return false
        val changes = assignments.filter { (id, groupId) -> byId.getValue(id).groupId != groupId }
        if (changes.any { (id, groupId) ->
                val tab = byId.getValue(id)
                tab.isPinned || tab.isRefreshLinkTab || isGhostTab(tab) ||
                    (groupId != null && !canJoinGroup(tab, groupId))
            }) return false

        val reordered = orderedIds.map(byId::getValue).iterator()
        val fullOrder = tabs.map { if (it.id in orderedSet) reordered.next() else it }
        commitArrangement(fullOrder, changes, byId)
        return true
    }

    internal fun undoArrangement(previous: Arrangement, expected: Arrangement): Boolean {
        if (arrangement() != expected || previous.profileId != expected.profileId ||
            previous.isIncognito != expected.isIncognito
        ) return false
        val live = expected.tabs.associateBy { it.id }
        val byId = tabs.associateBy { it.id }
        val groupById = groups.associateBy { it.id }
        val previousIds = previous.tabs.map { it.id }.toSet()
        val targetGroups = previous.groupIds.toSet()
        if (live.size != tabs.size || previous.tabs.size != tabs.size || previousIds != live.keys ||
            targetGroups.size != previous.groupIds.size || !groupById.keys.containsAll(targetGroups)
        ) return false

        val changes = mutableMapOf<String, String?>()
        for (original in previous.tabs) {
            val current = live.getValue(original.id)
            if (original.copy(groupId = current.groupId) != current) return false
            val groupId = original.groupId
            if (groupId != null && (groupId !in targetGroups || groupById.getValue(groupId).isIncognito != original.isIncognito)) {
                return false
            }
            if (groupId != current.groupId) {
                if (!current.movable) return false
                // The exact pre-action membership is authoritative, including mixed groups.
                changes[original.id] = groupId
            }
        }
        commitArrangement(previous.tabs.map { byId.getValue(it.id) }, changes, byId, previous.groupIds)
        return true
    }

    private fun commitArrangement(
        order: List<BrowserTab>,
        changes: Map<String, String?>,
        byId: Map<String, BrowserTab>,
        groupOrder: List<String>? = null
    ) {
        val activeId = activeTab?.id
        rememberUnownedGroupProfiles(changes.keys.mapNotNull { byId.getValue(it).groupId }.toSet())
        changes.forEach { (id, groupId) -> byId.getValue(id).groupId = groupId }
        if (groupOrder != null) {
            val currentGroups = groups.associateBy { it.id }
            groups.clear()
            groups.addAll(groupOrder.map(currentGroups::getValue))
        }
        tabs.clear()
        tabs.addAll(order)
        normalizeGroups(activeId)
    }

    private fun canJoinGroup(tab: BrowserTab, groupId: String): Boolean =
        group(groupId)?.isIncognito == tab.isIncognito && groupProfile(groupId) == tab.profileId

    fun moveCard(tabId: String, groupId: String?, anchorId: String? = null, after: Boolean = false): Boolean {
        val source = tabs.firstOrNull { it.id == tabId } ?: return false
        if (source.isPinned || source.isRefreshLinkTab || isGhostTab(source) || anchorId == tabId) return false
        if (source.groupId != groupId && groupId != null && !canJoinGroup(source, groupId)) return false
        val remaining = tabs.filter { it.id != tabId }.toMutableList()
        val position = if (anchorId != null) {
            val index = remaining.indexOfFirst { it.id == anchorId }
            val anchor = remaining.getOrNull(index) ?: return false
            if (anchor.isIncognito != source.isIncognito || anchor.profileId != source.profileId ||
                anchor.groupId != groupId || anchor.isPinned || anchor.isRefreshLinkTab || isGhostTab(anchor)
            ) return false
            index + if (after) 1 else 0
        } else {
            if (groupId != null && !canJoinGroup(source, groupId)) return false
            val end = remaining.indexOfLast {
                it.isIncognito == source.isIncognito && it.profileId == source.profileId &&
                    it.groupId == groupId && !it.isPinned && !it.isRefreshLinkTab && !isGhostTab(it)
            }
            if (end >= 0) end + 1 else tabs.indexOf(source).coerceAtMost(remaining.size)
        }
        remaining.add(position, source)
        val order = remaining.map { it.id }
        if (groupId == source.groupId && order == tabs.map { it.id }) return false
        return applyArrangement(order, mapOf(tabId to groupId))
    }

    fun moveCardOutsideGroup(tabId: String, anchorGroupId: String, after: Boolean): Boolean {
        val source = tabs.firstOrNull { it.id == tabId } ?: return false
        if (source.isPinned || source.isRefreshLinkTab || isGhostTab(source) ||
            !canJoinGroup(source, anchorGroupId)
        ) return false
        val order = tabs.filter { it.id != tabId }.toMutableList()
        val anchor = if (after) order.indexOfLast { it.groupId == anchorGroupId }
            else order.indexOfFirst { it.groupId == anchorGroupId }
        if (anchor < 0) return false
        order.add(anchor + if (after) 1 else 0, source)
        return applyArrangement(order.map { it.id }, mapOf(tabId to null))
    }

    fun moveGroupBesideCard(groupId: String, anchorId: String, after: Boolean): Boolean {
        val group = group(groupId) ?: return false
        val profile = groupProfile(groupId) ?: return false
        val members = tabs.filter { it.groupId == groupId }
        if (members.isEmpty()) return false
        val order = tabs.filter { it.groupId != groupId }.toMutableList()
        val index = order.indexOfFirst { it.id == anchorId }
        val anchor = order.getOrNull(index) ?: return false
        if (anchor.groupId != null || anchor.isPinned || anchor.isRefreshLinkTab || isGhostTab(anchor) ||
            anchor.isIncognito != group.isIncognito || anchor.profileId != profile
        ) return false
        order.addAll(index + if (after) 1 else 0, members)
        if (!applyArrangement(order.map { it.id }, emptyMap())) return false
        syncGroupOrderFromTabs()
        return true
    }

    fun moveGroup(groupId: String, anchorId: String, after: Boolean): Boolean {
        val source = group(groupId) ?: return false
        val anchor = group(anchorId) ?: return false
        if (source.id == anchor.id || source.isIncognito != anchor.isIncognito) return false
        val sameMode = groups.filter { it.isIncognito == source.isIncognito && it.id != source.id }.toMutableList()
        sameMode.add(sameMode.indexOf(anchor) + if (after) 1 else 0, source)
        val order = sameMode.iterator()
        val updated = groups.map { if (it.isIncognito == source.isIncognito) order.next() else it }
        if (updated == groups) return false

        val members = tabs.filter { it.groupId != null }.groupBy { it.groupId }
        val replacements = sameMode.mapNotNull { members[it.id] }.iterator()
        val groupIds = sameMode.map { it.id }.toSet()
        val emitted = mutableSetOf<String>()
        val tabOrder = tabs.flatMap { tab ->
            val id = tab.groupId
            when {
                id == null || id !in groupIds -> listOf(tab.id)
                emitted.add(id) -> replacements.next().map { it.id }
                else -> emptyList()
            }
        }
        if (!applyArrangement(tabOrder, emptyMap())) return false
        groups.clear()
        groups.addAll(updated)
        return true
    }

    fun syncGroupOrderFromTabs() {
        for (privateMode in listOf(false, true)) {
            val order = tabs.asSequence()
                .filter { it.isIncognito == privateMode }
                .mapNotNull { group(it.groupId) }
                .distinctBy { it.id }
                .toList()
            val ids = order.map { it.id }.toSet()
            val replacements = order.iterator()
            for (index in groups.indices) {
                if (groups[index].id in ids) groups[index] = replacements.next()
            }
        }
    }

    fun removeEmptyGroupsOwnedBy(profileId: String): Boolean {
        val occupiedIds = tabs.mapNotNull { it.groupId }.toSet()
        return groups.removeAll { it.ownerProfileId == profileId && it.id !in occupiedIds }
    }

    internal fun forgetDeletedProfileOwnership(profileId: String): Boolean {
        var changed = removeEmptyGroupsOwnedBy(profileId)
        for (index in groups.indices) {
            val group = groups[index]
            if (group.ownerProfileId == profileId) {
                groups[index] = group.copy(ownerProfileId = null)
                changed = true
            }
        }
        return changed
    }

    fun normalizeGroups(activeTabId: String? = activeTab?.id) {
        val groupsById = groups.associateBy { it.id }
        tabs.forEach { tab ->
            val group = tab.groupId?.let { groupsById[it] }
            if (tab.groupId != null && (group == null || group.isIncognito != tab.isIncognito || tab.isRefreshLinkTab || tab.isPinned)) tab.groupId = null
        }
        val members = tabs.groupBy { it.groupId }
        val emitted = mutableSetOf<String>()
        val ordered = ArrayList<BrowserTab>(tabs.size)
        tabs.forEach { tab ->
            val groupId = tab.groupId
            if (groupId == null) ordered.add(tab)
            else if (emitted.add(groupId)) ordered.addAll(members.getValue(groupId))
        }
        tabs.clear()
        tabs.addAll(ordered.filter { it.isPinned })
        tabs.addAll(ordered.filter { !it.isPinned })
        if (activeTabId != null) {
            val index = tabs.indexOfFirst { it.id == activeTabId }
            if (index >= 0) activeIndex = index
        }
        if (activeIndex !in tabs.indices) activeIndex = (tabs.size - 1).coerceAtLeast(0)
    }

    private fun groupableTabs(tabIds: List<String>): List<BrowserTab> {
        val byId = tabs.associateBy { it.id }
        return tabIds.distinct().mapNotNull { byId[it] }.filter { !isGhostTab(it) && !it.isRefreshLinkTab }
    }

    private fun moveIntoGroup(members: List<BrowserTab>, groupId: String): Boolean {
        if (members.isEmpty()) return false
        val ids = members.map { it.id }.toSet()
        val anchor = tabs.indexOfFirst { it.id in ids }
        val order = tabs.filterNot { it.id in ids }.toMutableList()
        val lastMember = order.indexOfLast { it.groupId == groupId }
        val position = if (lastMember >= 0) lastMember + 1 else anchor.coerceIn(0, order.size)
        order.addAll(position, members)
        return applyArrangement(order.map { it.id }, members.associate { it.id to groupId })
    }

    fun destroyAll() {
        tabs.forEach {
            if (it.isIncognito) {
                it.webView.clearCache(true)
                it.webView.clearHistory()
            }
            releaseWebView(it)
        }
        tabs.clear()
        groups.clear()
        activeIndex = 0
    }
}
