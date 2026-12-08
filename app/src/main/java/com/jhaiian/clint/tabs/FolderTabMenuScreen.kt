package com.jhaiian.clint.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.DrawerOwnedWindow
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.SideDrawerController
import com.jhaiian.clint.browser.delegates.closeTabGroup
import com.jhaiian.clint.browser.delegates.closeTabsWithUndo
import com.jhaiian.clint.browser.delegates.onTabGroupsChanged
import com.jhaiian.clint.browser.delegates.openNewTab
import com.jhaiian.clint.browser.delegates.openNewTabInGroup
import com.jhaiian.clint.browser.delegates.toggleTabMute
import com.jhaiian.clint.profiles.WebProfiles
import com.jhaiian.clint.ui.ClintDialog
import com.jhaiian.clint.ui.ResourceText
import com.jhaiian.clint.ui.showClintSnackbar

private const val LOOSE_TARGET = "folder-menu:loose"
private fun folderKey(id: String) = "folder:$id"
internal fun folderTabHost(url: String): String =
    runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()

private data class FolderEditor(val id: String? = null, val name: Boolean = true, val color: Boolean = true)

@Composable
internal fun FolderTabMenuScreen(activity: MainActivity, drawer: SideDrawerController?, onDismiss: () -> Unit) {
    val manager = activity.tabManager
    val revision = activity.uiState.tabsRevision
    val allTabs = remember(revision) { manager.previews() }
    val allGroups = remember(revision) { manager.groups.toList() }
    val activeId = remember(revision) { manager.activeTab?.id }
    val profile = manager.activeProfileId
    val groupsEnabled = TabGroupPrefs.isEnabled(activity.prefs)
    val focusGroup = remember { activity.uiState.tabMenuFocusGroupId }
    val initialGroup = remember {
        focusGroup ?: activity.uiState.tabMenuExpandedGroupId.takeIf {
            activity.uiState.tabMenuExpandedProfileId == profile
        }
    }
    var incognito by remember {
        mutableStateOf(manager.group(focusGroup)?.isIncognito ?: (manager.activeTab?.isIncognito == true))
    }
    val visible = remember(allTabs, incognito) { allTabs.filter { it.isIncognito == incognito } }
    val groups = remember(allGroups, incognito, groupsEnabled) {
        if (groupsEnabled) allGroups.filter { it.isIncognito == incognito } else emptyList()
    }
    val members = remember(visible) { visible.groupBy { it.groupId } }
    val peersByScope = remember(visible) { visible.filterNot { it.isPinned }.groupBy { it.groupId to it.profileId } }
    val groupsById = remember(groups) { groups.associateBy { it.id } }
    val groupProfiles = remember(revision) { manager.groupProfiles() }
    val activeGroup = remember(visible, activeId) { visible.firstOrNull { it.id == activeId }?.groupId }
    val selection = remember { TabMenuUiState() }
    var search by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<FolderEditor?>(null) }
    var manage by remember { mutableStateOf(false) }
    var recent by remember { mutableStateOf(false) }
    var moveIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var createFrom by remember { mutableStateOf<List<String>>(emptyList()) }
    var scrollTo by remember { mutableStateOf(initialGroup) }
    var expansion by remember { mutableStateOf(initialGroup) }
    var scopeProfile by remember { mutableStateOf(profile) }
    val expanded = expansion?.let { groupsById[it] }.takeIf { scopeProfile == profile }
    val grid = rememberLazyGridState()
    val drag = remember(grid) { TabDragState(grid) }
    var dragged by remember { mutableStateOf<TabPreview?>(null) }
    val density = LocalDensity.current
    val focused = LocalWindowInfo.current.isWindowFocused
    val hideStatus = activity.prefs.getBoolean("hide_status_bar", false)
    val hideNavigation = activity.prefs.getBoolean("hide_system_navigation", false)
    val trimmed = query.trim()
    val results = remember(visible, trimmed, groupsById) {
        if (trimmed.isEmpty()) emptyList() else visible.filter { tab ->
            tab.title.contains(trimmed, true) || folderTabHost(tab.url).contains(trimmed, true) ||
                tab.groupId?.let { groupsById[it]?.name }.orEmpty().contains(trimmed, true)
        }
    }
    val loose = remember(visible, groupsById) { visible.filter { tab -> tab.groupId?.let(groupsById::containsKey) != true } }
    val tabsById = remember(visible) { visible.associateBy { it.id } }

    fun expand(id: String?) {
        expansion = id
        activity.uiState.tabMenuExpandedGroupId = id
        activity.uiState.tabMenuExpandedProfileId = profile
    }

    fun cancelDrag() {
        drag.end()
        dragged = null
    }

    fun dismissSearch() {
        search = false
        query = ""
    }

    LaunchedEffect(Unit) {
        activity.uiState.tabMenuFocusGroupId = null
        if (expanded != null) expand(expanded.id)
    }
    LaunchedEffect(profile) {
        if (scopeProfile != profile) {
            scopeProfile = profile
            expand(null)
            cancelDrag()
            menu = null
            editor = null
            moveIds = emptyList()
            selection.exitSelectionMode()
        }
    }
    LaunchedEffect(groups, expansion) {
        val id = expansion
        if (id != null && id !in groupsById) expand(null)
    }
    val tabPlacements = remember(visible) { visible.map { Triple(it.id, it.groupId, it.isPinned) } }
    val folderOrder = remember(groups) { groups.map { it.id } }
    LaunchedEffect(tabPlacements, folderOrder) {
        selection.retainExisting(visible.map { it.id })
        if (drag.active) cancelDrag()
    }
    LaunchedEffect(focused) { if (!focused) cancelDrag() }
    LaunchedEffect(scrollTo, groups) {
        val id = scrollTo ?: return@LaunchedEffect
        val index = groups.indexOfFirst { it.id == id }
        if (index >= 0 && !search) grid.scrollToItem(index)
        scrollTo = null
    }
    LaunchedEffect(incognito) {
        if (scrollTo == null && expansion == null) grid.scrollToItem(0)
    }
    LaunchedEffect(drag.active, density) {
        if (!drag.active) return@LaunchedEffect
        val edge = with(density) { 64.dp.toPx() }
        val step = with(density) { 18.dp.toPx() }
        while (drag.active) {
            withFrameNanos { }
            val distance = drag.autoScrollStep(edge, step)
            if (distance != 0f && grid.scrollBy(distance) != 0f) drag.dragFolderMenu(Offset.Zero)
        }
    }

    fun back() {
        when {
            drag.active -> cancelDrag()
            menu != null -> menu = null
            editor != null -> { editor = null; createFrom = emptyList() }
            moveIds.isNotEmpty() -> moveIds = emptyList()
            manage -> manage = false
            recent -> recent = false
            search -> dismissSearch()
            selection.selectionMode -> selection.exitSelectionMode()
            else -> onDismiss()
        }
    }

    BackHandler(enabled = drawer == null) { back() }
    SideEffect { drawer?.onContentBack = ::back }
    DrawerOwnedWindow(menu != null || editor != null || manage || recent || moveIds.isNotEmpty())

    fun chooseMode(privateMode: Boolean) {
        if (incognito == privateMode) return
        incognito = privateMode
        expand(null)
        dismissSearch()
        menu = null
        cancelDrag()
        selection.exitSelectionMode()
        scrollTo = null
    }

    fun openTab(id: String) {
        val index = manager.tabs.indexOfFirst { it.id == id && it.isIncognito == incognito && !manager.isGhostTab(it) }
        if (index >= 0) {
            activity.onTabSelected(index)
            onDismiss()
        }
    }

    fun addTab(groupId: String?, privateMode: Boolean) {
        if (groupId != null) {
            if (manager.group(groupId)?.isIncognito == privateMode && activity.openNewTabInGroup(groupId)) onDismiss()
            else activity.showClintSnackbar(activity.getString(R.string.tab_folders_context_unavailable))
        } else {
            val context = if (privateMode) WebProfiles.DEFAULT_ID else profile
            if (profile != manager.activeProfileId || WebProfiles.resolve(activity, context) != context) return
            activity.openNewTab(isIncognito = privateMode, profileId = context)
            onDismiss()
        }
    }

    fun closeCards(ids: List<String>) {
        val current = manager.previews()
        val targets = current.filter { it.id in ids && it.isIncognito == incognito }.map { it.id }
        if (targets.isEmpty()) return
        activity.closeTabsWithUndo(targets, ResourceText.QuantityText(R.plurals.tab_menu_closed_tabs, targets.size, targets.size))
        if (targets.size == current.size) onDismiss()
    }

    fun changeGroupOrder(id: String, delta: Int) {
        val current = manager.groups.filter { it.isIncognito == incognito }
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return
        val anchor = current.getOrNull(index + delta) ?: return
        if (manager.moveGroup(id, anchor.id, after = delta > 0)) activity.onTabGroupsChanged()
    }

    fun moveCard(tab: TabPreview, groupId: String?, anchor: TabPreview? = null, after: Boolean = false) {
        val current = manager.tabs.firstOrNull { it.id == tab.id } ?: return
        if (current.isIncognito != incognito || current.profileId != tab.profileId || current.groupId != tab.groupId) return
        if (WebProfiles.resolve(activity, current.profileId) != current.profileId) return
        if (manager.moveCard(tab.id, groupId, anchor?.id, after)) activity.onTabGroupsChanged()
    }

    fun drop() {
        if (!focused || scopeProfile != manager.activeProfileId) {
            cancelDrag()
            return
        }
        val previous = drag.hoverKey
        drag.dragFolderMenu(Offset.Zero)
        val key = (drag.hoverKey as? String).takeIf { it == previous }
        val source = dragged
        cancelDrag()
        if (source == null || key == null) return
        when {
            key.startsWith("folder:") -> moveCard(source, key.removePrefix("folder:"))
            key.startsWith("tab:") -> tabsById[key.removePrefix("tab:")]?.let {
                moveCard(source, it.groupId, it)
            }
            key == LOOSE_TARGET || key == "no-loose" -> moveCard(source, null)
        }
    }

    editor?.let { edit ->
        val group = edit.id?.let { groupsById[it] }
        val title = when {
            edit.id == null -> R.string.tab_group_new
            !edit.name -> R.string.tab_folders_recolor
            else -> R.string.tab_folders_rename
        }
        TabGroupEditorDialog(
            title = stringResource(title),
            positiveLabel = stringResource(if (edit.id == null) R.string.tab_group_create else R.string.action_save),
            initialName = group?.name.orEmpty(),
            initialColor = group?.color ?: TabGroupColor.next(allGroups.map { it.color }),
            hideStatusBar = hideStatus, hideSystemNavigation = hideNavigation,
            editName = edit.name, editColor = edit.color,
            onDismiss = { editor = null; createFrom = emptyList() },
            onConfirm = { name, color ->
                val from = createFrom
                editor = null
                createFrom = emptyList()
                if (!TabGroupPrefs.isEnabled(activity.prefs)) return@TabGroupEditorDialog
                if (edit.id != null) {
                    if (manager.group(edit.id)?.isIncognito == incognito) {
                        manager.updateGroup(edit.id) { it.copy(name = name, color = color) }
                        activity.onTabGroupsChanged()
                    }
                } else {
                    val context = if (incognito) WebProfiles.DEFAULT_ID else profile
                    if (profile != manager.activeProfileId || WebProfiles.resolve(activity, context) != context) {
                        return@TabGroupEditorDialog
                    }
                    val live = manager.previews().filter { it.id in from }
                    if (live.size != from.size || live.any { it.isIncognito != incognito } ||
                        live.any { WebProfiles.resolve(activity, it.profileId) != it.profileId }
                    ) return@TabGroupEditorDialog
                    val created = if (from.isEmpty()) manager.createEmptyGroup(name, color, incognito, context)
                        else manager.createGroup(name, color, from)
                    if (created != null) {
                        selection.exitSelectionMode()
                        dismissSearch()
                        expand(created.id)
                        scrollTo = created.id
                        activity.onTabGroupsChanged()
                    }
                }
            }
        )
    }

    if (manage) {
        ClintDialog(title = stringResource(R.string.tab_folders_manage), hideStatusBar = hideStatus,
            hideSystemNavigation = hideNavigation, onDismiss = { manage = false }) {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(groups, key = { it.id }) { group ->
                    Text(tabGroupDisplayName(group), Modifier.fillMaxWidth().clickable {
                        manage = false
                        dismissSearch()
                        expand(group.id)
                        scrollTo = group.id
                        menu = folderKey(group.id)
                    }.padding(16.dp))
                }
            }
            if (groups.isEmpty()) Text(stringResource(R.string.tab_folders_no_groups), Modifier.padding(16.dp))
        }
    }

    if (recent) RecentlyClosedSheet(activity, onDismiss = { recent = false }, onReopened = onDismiss, cacheOnly = true)

    if (moveIds.isNotEmpty()) {
        val requested = moveIds
        val sources = visible.filter { it.id in requested }
        val sourceProfile = sources.map { it.profileId }.distinct().singleOrNull()
        val candidates = groups.filter { group -> sourceProfile != null && manager.groupProfile(group.id) == sourceProfile &&
            sources.any { it.groupId != group.id } }
        fun completeMove(groupId: String?) {
            moveIds = emptyList()
            val live = manager.previews().filter { it.id in requested }
            if (live.size != requested.size || live.any { it.isIncognito != incognito || it.isPinned }) return
            val context = live.map { it.profileId }.distinct().singleOrNull() ?: return
            if (WebProfiles.resolve(activity, context) != context) return
            val changed = if (groupId == null) manager.removeFromGroup(requested)
            else if (manager.group(groupId)?.isIncognito == incognito && manager.groupProfile(groupId) == context) {
                manager.addToGroup(requested, groupId)
            } else false
            if (changed) {
                activity.onTabGroupsChanged()
                selection.exitSelectionMode()
            }
        }
        ClintDialog(title = stringResource(if (requested.size == 1) R.string.tab_folders_move else R.string.tab_folders_move_selected),
            hideStatusBar = hideStatus, hideSystemNavigation = hideNavigation, onDismiss = { moveIds = emptyList() }) {
            Text(stringResource(R.string.tab_folders_loose), Modifier.fillMaxWidth().clickable(
                enabled = sourceProfile != null && sources.any { it.groupId != null }
            ) { completeMove(null) }.padding(16.dp))
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(candidates, key = { it.id }) { group ->
                    Text(tabGroupDisplayName(group), Modifier.fillMaxWidth().clickable {
                        completeMove(group.id)
                    }.padding(16.dp))
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(FolderBackground).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        FolderHeader(
            title = if (groupsEnabled) R.string.tab_folders_heading else R.string.tabs,
            tabCount = visible.size, groupCount = groups.size,
            searching = search, query = query, onQuery = { query = it }, onCloseSearch = ::dismissSearch,
            menu = {
                Box {
                    FolderIcon(Icons.Filled.MoreVert, stringResource(R.string.tab_menu_overflow_desc)) { menu = "main" }
                    DropdownMenu(expanded = menu == "main", onDismissRequest = { menu = null }) {
                        FolderMenuAction(R.string.tab_menu_search_hint, !search) {
                            menu = null
                            search = true
                        }
                        FolderMenuAction(R.string.tab_folders_normal, incognito) { chooseMode(false) }
                        FolderMenuAction(R.string.tab_folders_private, !incognito) { chooseMode(true) }
                        HorizontalDivider()
                        FolderMenuAction(R.string.tab_folders_add_loose) { menu = null; addTab(null, false) }
                        FolderMenuAction(R.string.new_incognito_tab) { menu = null; addTab(null, true) }
                        if (groupsEnabled) {
                            FolderMenuAction(R.string.tab_group_new) { menu = null; editor = FolderEditor() }
                            FolderMenuAction(R.string.tab_folders_manage) { menu = null; manage = true }
                        }
                        if (!incognito) FolderMenuAction(R.string.tab_menu_recently_closed) { menu = null; recent = true }
                        FolderMenuAction(R.string.tab_menu_select_mode_desc, visible.isNotEmpty()) {
                            menu = null
                            selection.selectionMode = true
                        }
                        FolderMenuAction(R.string.tab_menu_close_all_tabs, visible.any { !it.isPinned }) {
                            menu = null
                            closeCards(visible.filterNot { it.isPinned }.map { it.id })
                        }
                        FolderMenuAction(R.string.tab_folders_legacy) { menu = null; activity.uiState.useLegacyTabMenu = true }
                    }
                }
            }
        )
        Box(Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { drag.gridOriginInRoot = it.positionInRoot() }) {
            val source = dragged
            val hover = (drag.hoverKey as? String)?.takeIf { key ->
                if (source == null) false
                else when {
                    key.startsWith("folder:") -> groupProfiles[key.removePrefix("folder:")] == source.profileId
                    key.startsWith("tab:") -> {
                        val target = tabsById[key.removePrefix("tab:")]
                        target != null && target.id != source.id && !target.isPinned &&
                            target.profileId == source.profileId &&
                            (target.groupId == source.groupId || target.groupId == null ||
                                groupProfiles[target.groupId] == source.profileId)
                    }
                    else -> key == LOOSE_TARGET || key == "no-loose"
                }
            }
            val renderCard: @Composable (TabPreview, Boolean) -> Unit = { tab, result ->
                val group = tab.groupId?.let { groupsById[it] }
                val key = tabItemKey(tab.id)
                val eligible = !tab.isPinned && !selection.selectionMode && !search
                val peers = peersByScope[tab.groupId to tab.profileId].orEmpty()
                val index = peers.indexOfFirst { it.id == tab.id }
                val previous = if (index > 0) peers[index - 1] else null
                val next = if (index >= 0) peers.getOrNull(index + 1) else null
                FolderTabRow(
                    tab = tab, group = group, showGroup = result, active = tab.id == activeId,
                    highlighted = hover == key,
                    selected = tab.id in selection.selectedIds, selecting = selection.selectionMode,
                    onOpen = { if (selection.selectionMode) selection.toggleSelected(tab.id) else openTab(tab.id) },
                    onSelect = { selection.enterSelectionMode(tab.id) },
                    onClose = { closeCards(listOf(tab.id)) }, onOptions = { menu = key },
                    onGrip = { menu = "grip:${tab.id}" }, canDrag = eligible,
                    onOrigin = { drag.handleOrigins[tab.id] = it },
                    onLift = { offset ->
                        if (eligible && focused) {
                            drag.start(tab.id, offset)
                            if (drag.active) { menu = null; dragged = tab }
                        }
                    },
                    onDrag = drag::dragFolderMenu, onDrop = ::drop, onCancel = ::cancelDrag,
                    isDragging = dragged?.id == tab.id,
                    menu = {
                        DropdownMenu(expanded = menu == key || menu == "grip:${tab.id}", onDismissRequest = { menu = null }) {
                            if (menu == key) FolderMenuAction(R.string.action_open) { menu = null; openTab(tab.id) }
                            FolderMenuAction(R.string.tab_folders_move, !tab.isPinned && groupsEnabled) {
                                menu = null
                                moveIds = listOf(tab.id)
                            }
                            FolderMenuAction(R.string.tab_folders_up, !tab.isPinned && previous != null) {
                                menu = null
                                previous?.let { moveCard(tab, tab.groupId, it) }
                            }
                            FolderMenuAction(R.string.tab_folders_down, !tab.isPinned && next != null) {
                                menu = null
                                next?.let { moveCard(tab, tab.groupId, it, after = true) }
                            }
                            if (menu == key) {
                                FolderMenuAction(if (tab.isPinned) R.string.tab_menu_unpin_tab else R.string.tab_menu_pin_tab) {
                                    menu = null
                                    manager.setPinned(listOf(tab.id), !tab.isPinned)
                                    activity.onTabGroupsChanged()
                                }
                                tab.audio?.takeIf { it.audible || it.muted }?.let { audio ->
                                    FolderMenuAction(if (audio.muted) R.string.tab_unmute_desc else R.string.tab_mute_desc) {
                                        menu = null
                                        activity.toggleTabMute(tab.id)
                                    }
                                }
                                FolderMenuAction(R.string.close_tab) { menu = null; closeCards(listOf(tab.id)) }
                            }
                        }
                    }
                )
            }
            val groupMenu: @Composable (TabGroup, String) -> Unit = { group, key ->
                val index = groups.indexOfFirst { it.id == group.id }
                val ids = members[group.id].orEmpty().map { it.id }
                DropdownMenu(expanded = menu == key, onDismissRequest = { menu = null }) {
                    FolderMenuAction(R.string.tab_folders_rename) { menu = null; editor = FolderEditor(group.id, color = false) }
                    FolderMenuAction(R.string.tab_folders_recolor) { menu = null; editor = FolderEditor(group.id, name = false) }
                    FolderMenuAction(R.string.tab_group_new_tab_in_group, groupProfiles[group.id] != null) {
                        menu = null
                        addTab(group.id, incognito)
                    }
                    FolderMenuAction(R.string.tab_folders_earlier, index > 0) { menu = null; changeGroupOrder(group.id, -1) }
                    FolderMenuAction(R.string.tab_folders_later, index in 0 until groups.lastIndex) {
                        menu = null
                        changeGroupOrder(group.id, 1)
                    }
                    FolderMenuAction(R.string.tab_group_select_tabs, ids.isNotEmpty()) {
                        menu = null
                        expand(group.id)
                        selection.setSelected(ids, true)
                    }
                    FolderMenuAction(R.string.tab_group_ungroup) {
                        menu = null
                        manager.ungroup(group.id)
                        activity.onTabGroupsChanged()
                    }
                    FolderMenuAction(R.string.tab_group_close) {
                        menu = null
                        val closingAll = ids.isNotEmpty() && ids.size == manager.previews().size
                        activity.closeTabGroup(group.id, ResourceText.StringText(
                            R.string.tab_group_closed_message,
                            group.name.takeIf { it.isNotBlank() } ?: ResourceText.StringText(R.string.tab_group_untitled)
                        ))
                        if (closingAll) onDismiss()
                    }
                }
            }
            val folderLabelHeight = (22 * density.fontScale).dp.coerceAtLeast(22.dp)
            LazyVerticalGrid(
                columns = GridCells.Fixed(3), state = grid, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (search) {
                    item(key = "results", span = { GridItemSpan(maxLineSpan) }, contentType = "section") {
                        FolderSection(stringResource(R.string.tab_folders_results), results.size)
                    }
                    if (results.isEmpty() && trimmed.isNotEmpty()) {
                        item(key = "no-results", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                            FolderEmpty(R.string.tab_menu_search_no_results)
                        }
                    }
                    items(results, key = { tabItemKey(it.id) }, span = { GridItemSpan(maxLineSpan) }, contentType = { "row" }) {
                        renderCard(it, true)
                    }
                } else {
                    if (groupsEnabled) {
                        if (groups.isEmpty()) {
                            item(key = "no-groups", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                                FolderEmpty(R.string.tab_folders_no_groups)
                            }
                        }
                        items(groups, key = { folderKey(it.id) }, contentType = { "folder" }) { group ->
                            val key = folderKey(group.id)
                            FolderTile(
                                group, members[group.id].orEmpty(), group.id == activeGroup,
                                group.id == expanded?.id, hover == key, folderLabelHeight,
                                onClick = { expand(if (expanded?.id == group.id) null else group.id) },
                                onOptions = { menu = key }, menu = { groupMenu(group, key) }
                            )
                        }
                    }
                    expanded?.let { group ->
                        val key = "panel:${group.id}"
                        val groupTabs = members[group.id].orEmpty()
                        item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "group-header") {
                            FolderPanelHeader(group, groupTabs.size,
                                canAdd = groupProfiles[group.id] != null,
                                onAdd = { addTab(group.id, incognito) },
                                onOptions = { menu = key }, onCollapse = { expand(null) },
                                menu = { groupMenu(group, key) })
                        }
                        if (groupTabs.isEmpty()) {
                            item(key = "empty:${group.id}", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                                FolderEmpty(R.string.tab_folders_empty, group = group)
                            }
                        }
                        items(groupTabs, key = { tabItemKey(it.id) }, span = { GridItemSpan(maxLineSpan) },
                            contentType = { "row" }) { renderCard(it, false) }
                        item(key = "end:${group.id}", span = { GridItemSpan(maxLineSpan) }, contentType = "group-end") {
                            FolderPanelEnd(group)
                        }
                    }
                    item(key = LOOSE_TARGET, span = { GridItemSpan(maxLineSpan) }, contentType = "section") {
                        FolderSection(stringResource(R.string.tab_folders_loose), loose.size, hover == LOOSE_TARGET)
                    }
                    if (loose.isEmpty()) {
                        item(key = "no-loose", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                            FolderEmpty(R.string.tab_folders_no_loose, highlighted = hover == "no-loose")
                        }
                    }
                    items(loose, key = { tabItemKey(it.id) }, span = { GridItemSpan(maxLineSpan) },
                        contentType = { "row" }) { renderCard(it, false) }
                }
            }
            dragged?.let { FolderDragLabel(it.title, drag.originOffset + drag.dragOffset, grid.layoutInfo.viewportSize) }
        }
        if (selection.selectionMode) {
            val selected = visible.filter { it.id in selection.selectedIds }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { selection.selectAll(visible.map { it.id }) }) { Text(stringResource(R.string.tab_menu_select_all)) }
                TextButton(onClick = { selection.invertSelection(visible.map { it.id }) }) { Text(stringResource(R.string.tab_menu_invert_selection)) }
            }
            val canMove = groupsEnabled && selected.isNotEmpty() && selected.none { it.isPinned } &&
                selected.map { it.profileId }.distinct().size == 1
            TabSelectionActionBar(
                hasSelection = selected.isNotEmpty(), canUngroup = canMove && selected.any { it.groupId != null },
                groupsEnabled = canMove,
                onGroup = { createFrom = selected.map { it.id }; editor = FolderEditor() },
                onMove = { moveIds = selected.map { it.id } },
                onUngroup = {
                    manager.removeFromGroup(selected.map { it.id })
                    activity.onTabGroupsChanged()
                    selection.exitSelectionMode()
                },
                onClose = { closeCards(selected.map { it.id }); selection.exitSelectionMode() }
            )
        }
        FolderFooter(
            inGroup = expanded != null, groupsEnabled = groupsEnabled,
            addEnabled = expanded?.let { groupProfiles[it.id] != null } ?: true,
            onAdd = { addTab(expanded?.id, incognito) },
            onGroup = { editor = FolderEditor() },
            onDone = onDismiss
        )
    }
}
