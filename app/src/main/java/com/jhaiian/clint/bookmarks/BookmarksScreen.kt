package com.jhaiian.clint.bookmarks
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ArrowBack

import com.jhaiian.clint.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.jhaiian.clint.ui.safeTopBarPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.browser.DrawerOwnedWindow
import com.jhaiian.clint.browser.DrawerSide
import com.jhaiian.clint.browser.DrawerSource
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.delegates.loadBookmarkInCurrentTab
import com.jhaiian.clint.profiles.WebProfiles
import com.jhaiian.clint.ui.AdaptiveWidthContainer
import com.jhaiian.clint.ui.FaviconCache
import com.jhaiian.clint.ui.SharpFavicon
import com.jhaiian.clint.ui.listscreen.ListFastScroller
import com.jhaiian.clint.ui.listscreen.ListSortOrder
import com.jhaiian.clint.ui.rememberClintFavicon
import com.jhaiian.clint.ui.listscreen.ClintSearchField
import com.jhaiian.clint.ui.theme.LocalClintColors
import com.jhaiian.clint.util.formatRelativeTimestamp
import java.net.URI
import java.net.URISyntaxException
import android.graphics.Bitmap
import androidx.compose.foundation.lazy.LazyListState
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private sealed class BookmarksEntry {
    data class FolderItem(val folder: BookmarkFolder) : BookmarksEntry()
    data class BookmarkItem(val bookmark: Bookmark) : BookmarksEntry()
}

@Composable
internal fun BookmarksSidePanel(activity: MainActivity, source: DrawerSource) {
    val drawer = activity.sideDrawer
    val colors = LocalClintColors.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val session = drawer.session
    val sourceView = remember(source, session) { activity.tabManager.activeTab?.webView } ?: return
    val geckoSession = sourceView.session
    val sessionGeneration = remember(source, session) { sourceView.sessionGeneration }
    val profileRevision = remember(source, session) { activity.uiState.profileRevision }
    val scope = rememberCoroutineScope()
    val state = remember(source, session) { BookmarksUiState().apply { sortKey = BookmarksSortKey.MANUAL } }
    var retry by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    var openFailed by remember { mutableStateOf(false) }
    var openingItem by remember { mutableStateOf(false) }
    var reorderFailed by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<BookmarkPanelDrag?>(null) }
    var savingOrder by remember { mutableStateOf<BookmarkPanelDrag?>(null) }

    fun sameDrawer() = drawer.session == session && drawer.source === source && drawer.side == DrawerSide.RIGHT

    fun currentPanel(): Boolean =
        sameDrawer() && activity.drawerSource() == source &&
            activity.tabManager.activeTab?.webView === sourceView &&
            sourceView.session === geckoSession && sourceView.sessionGeneration == sessionGeneration &&
            sourceView.isPrivate == source.privateTab && activity.uiState.profileRevision == profileRevision

    fun canReorder(): Boolean =
        currentPanel() && drawer.interactive && !source.privateTab && !state.isSearchMode &&
            state.sortKey == BookmarksSortKey.MANUAL && !state.sortMenuOpen && savingOrder == null &&
            !openingItem && !activity.drawerBlocked() && activity.hasWindowFocus()

    LaunchedEffect(sourceView.sessionGeneration, activity.uiState.profileRevision) {
        if (sameDrawer() && !currentPanel()) activity.resetSideDrawer()
    }

    LaunchedEffect(source, session, retry) {
        state.isLoading = true
        loadFailed = false
        try {
            val data = withContext(Dispatchers.IO) {
                BookmarkManager.readForProfile(activity.applicationContext, source.profileId)
            }
            if (!currentPanel()) return@LaunchedEffect
            state.allFolders = data.folders
            state.allBookmarks = data.bookmarks
            state.isLoading = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (!currentPanel()) return@LaunchedEffect
            loadFailed = true
            state.isLoading = false
        }
    }

    val editor = remember(source, session) { BookmarkPanelEditor() }
    DrawerOwnedWindow(editor.windowOpen)
    BookmarkPanelEditorHost(
        editor, activity, state, source, sourceView, isCurrent = ::currentPanel,
        reload = {
            val data = withContext(Dispatchers.IO) {
                BookmarkManager.readForProfile(activity.applicationContext, source.profileId)
            }
            if (currentPanel()) {
                state.allFolders = data.folders
                state.allBookmarks = data.bookmarks
            }
        }
    )

    fun closeSearch() {
        state.isSearchMode = false
        state.searchQuery = ""
    }

    fun openBookmark(bookmark: Bookmark) {
        if (!drawer.interactive || !sameDrawer() || openingItem || drag != null || savingOrder != null ||
            state.sortMenuOpen || activity.drawerBlocked()
        ) return
        openFailed = false
        val url = bookmarkNavigationUrl(bookmark.url)
        if (url == null || !currentPanel() || !activity.hasWindowFocus()) {
            openFailed = true
            return
        }
        openingItem = true
        val accepted = try {
            WebProfiles.resolve(activity, source.profileId) == source.profileId &&
                (source.privateTab || WebProfiles.profileOf(sourceView) == source.profileId) &&
                currentPanel() && activity.loadBookmarkInCurrentTab(sourceView, url)
        } catch (_: Exception) {
            false
        }
        if (accepted) {
            drawer.close()
        } else {
            openingItem = false
            if (sameDrawer()) openFailed = true
        }
    }

    fun saveOrder(change: BookmarkPanelDrag) {
        val folderId = change.original.first().folderId
        if (!canReorder() || state.currentFolderId != folderId || change.order == change.original) return
        savingOrder = change
        reorderFailed = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    BookmarkManager.saveManualOrder(
                        activity.applicationContext, source.profileId, folderId,
                        change.original.map { it.id }, change.order.map { it.id }
                    )
                }
                if (!currentPanel()) return@launch
                val ordered = change.order.iterator()
                state.allBookmarks = state.allBookmarks.map { if (it.folderId == folderId) ordered.next() else it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (currentPanel()) {
                    reorderFailed = true
                    retry++
                }
            } finally {
                if (currentPanel()) savingOrder = null
            }
        }
    }

    SideEffect {
        drawer.onContentBack = {
            when {
                state.sortMenuOpen -> state.sortMenuOpen = false
                state.isSearchMode -> closeSearch()
                state.currentFolderId != null -> state.navigateUp()
                else -> drawer.close()
            }
        }
    }

    val folders = remember(state.allFolders, state.currentFolderId, state.isSearchMode) {
        if (state.isSearchMode) emptyList()
        else state.allFolders.filter { it.parentId == state.currentFolderId }.sortedBy { it.name.lowercase() }
    }
    val bookmarks = remember(state.allBookmarks, state.currentFolderId, state.isSearchMode, state.searchQuery, state.sortKey, state.sortOrder) {
        if (state.isSearchMode) filterAndSortBookmarks(state.allBookmarks, state.searchQuery, state.sortKey, state.sortOrder)
        else sortBookmarks(state.allBookmarks.filter { it.folderId == state.currentFolderId }, state.sortKey, state.sortOrder)
    }
    val path = remember(state.allFolders, state.currentFolderId) { folderPathFor(state.allFolders, state.currentFolderId) }
    val folderCounts = remember(state.allFolders, state.allBookmarks) {
        val subfolders = state.allFolders.groupingBy { it.parentId }.eachCount()
        val items = state.allBookmarks.groupingBy { it.folderId }.eachCount()
        state.allFolders.associate { it.id to ((subfolders[it.id] ?: 0) + (items[it.id] ?: 0)) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.isSearchMode) {
                ClintSearchField(state.searchQuery, { state.searchQuery = it }, stringResource(R.string.bookmarks_search_hint), ::closeSearch)
            } else {
                Text(
                    stringResource(R.string.bookmarks_title),
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                BookmarkPanelAddButton(editor, sourceView, enabled = !state.isLoading && !loadFailed && savingOrder == null)
                IconButton(onClick = { state.isSearchMode = true }) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Search, stringResource(R.string.bookmarks_search), tint = colors.iconTint)
                }
            }
            BookmarksSortControl(state, allowManual = true)
        }
        if (!state.isSearchMode && path.isNotEmpty()) {
            BookmarksBreadcrumb(path, { state.currentFolderId = null }, { state.currentFolderId = it })
        }
        if (openFailed) {
            Text(stringResource(R.string.bookmarks_panel_open_error), Modifier.padding(horizontal = 16.dp), color = colors.colorError)
        }
        if (reorderFailed) {
            Text(stringResource(R.string.bookmarks_panel_reorder_error), Modifier.padding(horizontal = 16.dp), color = colors.colorError)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                state.isLoading -> CircularProgressIndicator()
                loadFailed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.bookmarks_panel_load_error), color = colors.onSurface)
                    TextButton(onClick = { retry++ }) { Text(stringResource(R.string.error_page_retry)) }
                }
                folders.isEmpty() && bookmarks.isEmpty() -> Text(
                    when {
                        state.isSearchMode -> stringResource(R.string.history_no_results, state.searchQuery)
                        state.currentFolderId != null -> stringResource(R.string.bookmarks_folder_empty)
                        else -> stringResource(R.string.bookmarks_empty)
                    },
                    Modifier.padding(horizontal = 16.dp),
                    color = colors.secondaryText
                )
                else -> key(state.currentFolderId, state.isSearchMode) {
                    val listState = rememberLazyListState()
                    val canDrag = windowFocused && canReorder()
                    val dragModifier = bookmarkPanelDragModifier(
                        listState, drag, canDrag, ::canReorder, bookmarks,
                        onDragChanged = { drag = it },
                        onDrop = ::saveOrder
                    )
                    val preview = (drag ?: savingOrder)?.takeIf {
                        !state.isSearchMode && state.sortKey == BookmarksSortKey.MANUAL &&
                            it.original.first().folderId == state.currentFolderId
                    }?.order ?: bookmarks
                    LazyColumn(
                        Modifier.fillMaxSize().then(dragModifier), state = listState,
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(folders, key = { "folder:${it.id}" }) { folder ->
                            FolderRow(folder, folderCounts[folder.id] ?: 0, false, false, { state.currentFolderId = folder.id }, null)
                        }
                        items(preview, key = { it.id }) { bookmark ->
                            val (favicon, fallback) = rememberPanelFavicon(activity, bookmark, listState, drawer.interactive, source.privateTab) {
                                currentPanel() && drawer.interactive && !activity.drawerBlocked()
                            }
                            BookmarkRow(
                                bookmark, drag?.id == bookmark.id, false, { openBookmark(bookmark) },
                                { if (drag == null && savingOrder == null) editor.menuFor = bookmark.id },
                                loadFullScreenFavicon = false, panelFavicon = favicon,
                                // Przy otwartym menu uchwyt zostaje, żeby wiersz i menu nie przeskoczyły.
                                showDragHandle = canDrag || savingOrder != null || (editor.windowOpen && !source.privateTab &&
                                    !state.isSearchMode && state.sortKey == BookmarksSortKey.MANUAL),
                                showFaviconPlaceholder = fallback,
                                options = { BookmarkPanelRowMenu(editor, bookmark, enabled = drag == null && savingOrder == null) }
                            )
                        }
                    }
                }
            }
        }
        TextButton(
            onClick = {
                if (drawer.interactive && currentPanel() && drag == null && savingOrder == null && !activity.drawerBlocked()) {
                    drawer.close()
                    activity.onMenuBookmarks()
                }
            },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) { Text(stringResource(R.string.bookmarks_panel_full_manager)) }
    }
}

@Composable
private fun rememberPanelFavicon(
    activity: MainActivity,
    bookmark: Bookmark,
    listState: LazyListState,
    enabled: Boolean,
    cacheOnly: Boolean,
    isCurrent: () -> Boolean
): Pair<Bitmap?, Boolean> {
    val visible by remember(listState, bookmark.id) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == bookmark.id } }
    }
    var bitmap by remember(bookmark.id, bookmark.url, bookmark.faviconUrl, cacheOnly) { mutableStateOf<Bitmap?>(null) }
    var loaded by remember(bookmark.id, bookmark.url, bookmark.faviconUrl, cacheOnly) { mutableStateOf(false) }
    LaunchedEffect(visible, enabled, bookmark.id, bookmark.url, bookmark.faviconUrl, cacheOnly) {
        if (!enabled || !visible || loaded || !isCurrent()) return@LaunchedEffect
        val icon = SharpFavicon.cached(bookmark.url) ?: suspendCancellableCoroutine<Bitmap?> { continuation ->
            val url = bookmark.faviconUrl.ifBlank { FaviconCache.faviconUrlFor(bookmark.url) }
            FaviconCache.load(activity.applicationContext, url, cacheOnly = cacheOnly) {
                if (continuation.isActive) continuation.resume(it)
            }
        }
        if (visible && isCurrent()) {
            bitmap = icon
            loaded = true
        }
    }
    return bitmap to loaded
}

private fun bookmarkNavigationUrl(rawUrl: String): String? {
    val url = rawUrl.trim()
    val uri = try {
        URI(url)
    } catch (_: URISyntaxException) {
        return null
    }
    val originalScheme = uri.scheme ?: return null
    val scheme = originalScheme.lowercase()
    if ((scheme != "http" && scheme != "https") || uri.rawAuthority.isNullOrBlank()) return null
    // MainUiDelegate.formatUrl expects a lowercase HTTP(S) prefix.
    val normalized = scheme + url.substring(originalScheme.length)
    return normalized.takeIf { it.toHttpUrlOrNull() != null }
}

@Composable
fun BookmarksScreen(
    state: BookmarksUiState,
    maxContentWidth: Dp?,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onExit: () -> Unit,
    onOpenItem: (Bookmark) -> Unit,
    onDeleteSelectedClick: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onAddBookmark: (String, String) -> Unit,
    onRenameFolder: (BookmarkFolder, String) -> Unit,
    onMoveConfirm: (Long?) -> Unit,
    onImportHtml: (android.net.Uri) -> Unit,
    onImportSqlite: (android.net.Uri) -> Unit,
    onExportHtml: (android.net.Uri) -> Unit,
    onExportSqlite: (android.net.Uri) -> Unit
) {
    val colors = LocalClintColors.current

    val importHtmlLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImportHtml) }
    val importSqliteLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImportSqlite) }
    val exportHtmlLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/html")) { uri -> uri?.let(onExportHtml) }
    val exportSqliteLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(onExportSqlite) }

    val currentFolders = remember(state.allFolders, state.currentFolderId) {
        state.allFolders.filter { it.parentId == state.currentFolderId }.sortedBy { it.name.lowercase() }
    }
    val currentBookmarks = remember(state.allBookmarks, state.currentFolderId, state.sortKey, state.sortOrder) {
        sortBookmarks(state.allBookmarks.filter { it.folderId == state.currentFolderId }, state.sortKey, state.sortOrder)
    }
    val searchResults = remember(state.allBookmarks, state.searchQuery, state.sortKey, state.sortOrder) {
        filterAndSortBookmarks(state.allBookmarks, state.searchQuery, state.sortKey, state.sortOrder)
    }
    val breadcrumbPath = remember(state.allFolders, state.currentFolderId) {
        folderPathFor(state.allFolders, state.currentFolderId)
    }

    val displayedEntries: List<BookmarksEntry> = if (state.isSearchMode) {
        searchResults.map { BookmarksEntry.BookmarkItem(it) }
    } else {
        currentFolders.map { BookmarksEntry.FolderItem(it) } + currentBookmarks.map { BookmarksEntry.BookmarkItem(it) }
    }
    val selectableFolders = if (state.isSearchMode) emptyList() else currentFolders
    val selectableItems = if (state.isSearchMode) searchResults else currentBookmarks

    val folderItemCounts = remember(state.allFolders, state.allBookmarks) {
        val folderCounts = state.allFolders.groupingBy { it.parentId }.eachCount()
        val bookmarkCounts = state.allBookmarks.groupingBy { it.folderId }.eachCount()
        (folderCounts.keys + bookmarkCounts.keys).filterNotNull()
            .associateWith { id -> (folderCounts[id] ?: 0) + (bookmarkCounts[id] ?: 0) }
    }

    val singleSelectedFolder = if (state.selectedKeys.size == 1) {
        (state.selectedKeys.first() as? BookmarkEntryKey.Folder)?.let { key -> state.allFolders.find { it.id == key.id } }
    } else null

    val listState = rememberLazyListState()
    val fastScrollerInteractive = !state.isSearchMode && state.sortKey == BookmarksSortKey.TITLE
    val showDeleteFab = state.isInSelectionMode && state.selectedKeys.isNotEmpty()

    fun handleBack() {
        when {
            state.isSearchMode -> { state.isSearchMode = false; state.searchQuery = "" }
            state.isInSelectionMode -> state.exitSelectionMode()
            state.currentFolderId != null -> state.navigateUp()
            else -> onExit()
        }
    }

    fun openMoveDialog() {
        val excludeIds = state.selectedFolderIds + collectDescendantIds(state.allFolders, state.selectedFolderIds)
        state.moveDialogTree = buildFolderTree(state.allFolders, excludeIds)
        state.moveDialogOpen = true
    }

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BookmarksToolbar(
                state = state,
                onBack = ::handleBack,
                onSelectAll = { state.selectAll(selectableFolders, selectableItems) },
                onInvertSelection = { state.invertSelection(selectableFolders, selectableItems) },
                onMoveToClick = ::openMoveDialog,
                showRename = singleSelectedFolder != null,
                onRenameClick = { state.renameFolderTarget = singleSelectedFolder },
                onImportClick = { state.importExportMode = BookmarksImportExportMode.IMPORT },
                onExportClick = { state.importExportMode = BookmarksImportExportMode.EXPORT }
            )
            HorizontalDivider(color = colors.divider, thickness = 1.dp)

            if (!state.isSearchMode && breadcrumbPath.isNotEmpty()) {
                BookmarksBreadcrumb(
                    path = breadcrumbPath,
                    onRootClick = { state.currentFolderId = null },
                    onFolderClick = { id -> state.currentFolderId = id }
                )
                HorizontalDivider(color = colors.divider, thickness = 1.dp)
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.isLoading -> Unit
                    displayedEntries.isEmpty() -> Text(
                        stringResource(
                            if (state.currentFolderId != null && !state.isSearchMode) R.string.bookmarks_folder_empty
                            else R.string.bookmarks_empty
                        ),
                        color = colors.secondaryText, fontSize = 15.sp,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp)
                    )
                    else -> {
                        AdaptiveWidthContainer(maxContentWidth) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
                            ) {
                                items(
                                    displayedEntries,
                                    key = { entry ->
                                        when (entry) {
                                            is BookmarksEntry.FolderItem -> "folder:${entry.folder.id}"
                                            is BookmarksEntry.BookmarkItem -> "bookmark:${entry.bookmark.url}"
                                        }
                                    }
                                ) { entry ->
                                    when (entry) {
                                        is BookmarksEntry.FolderItem -> {
                                            val key = BookmarkEntryKey.Folder(entry.folder.id)
                                            FolderRow(
                                                folder = entry.folder,
                                                itemCount = folderItemCounts[entry.folder.id] ?: 0,
                                                isSelected = key in state.selectedKeys,
                                                isInSelectionMode = state.isInSelectionMode,
                                                onClick = {
                                                    if (state.isInSelectionMode) state.toggleSelection(key) else state.currentFolderId = entry.folder.id
                                                },
                                                onLongClick = {
                                                    if (!state.isInSelectionMode) state.enterSelectionWith(key)
                                                    else if (key !in state.selectedKeys) state.selectedKeys = state.selectedKeys + key
                                                }
                                            )
                                        }
                                        is BookmarksEntry.BookmarkItem -> {
                                            val key = BookmarkEntryKey.Item(entry.bookmark.url)
                                            BookmarkRow(
                                                item = entry.bookmark,
                                                isSelected = key in state.selectedKeys,
                                                isInSelectionMode = state.isInSelectionMode,
                                                onClick = {
                                                    if (state.isInSelectionMode) state.toggleSelection(key) else onOpenItem(entry.bookmark)
                                                },
                                                onLongClick = {
                                                    if (!state.isInSelectionMode) state.enterSelectionWith(key)
                                                    else if (key !in state.selectedKeys) state.selectedKeys = state.selectedKeys + key
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            ListFastScroller(
                                listState = listState,
                                itemCount = displayedEntries.size,
                                isInteractive = fastScrollerInteractive,
                                sectionLetterAt = { index -> sectionLetterForEntry(displayedEntries[index]) },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                BookmarksFabMenu(
                    isOpen = state.isFabMenuOpen,
                    showDeleteFab = showDeleteFab,
                    showPrimaryFab = !state.isInSelectionMode,
                    onScrimClick = { state.isFabMenuOpen = false },
                    onToggleMenu = { state.isFabMenuOpen = !state.isFabMenuOpen },
                    onDeleteClick = onDeleteSelectedClick,
                    onAddFolderClick = { state.isFabMenuOpen = false; state.newFolderDialogOpen = true },
                    onAddBookmarkClick = { state.isFabMenuOpen = false; state.newBookmarkDialogOpen = true }
                )
            }
        }
    }

    if (state.newFolderDialogOpen) {
        CreateBookmarkFolderDialog(
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.newFolderDialogOpen = false },
            onConfirm = { name -> state.newFolderDialogOpen = false; onCreateFolder(name) }
        )
    }
    if (state.newBookmarkDialogOpen) {
        CreateBookmarkDialog(
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.newBookmarkDialogOpen = false },
            onConfirm = { title, url -> state.newBookmarkDialogOpen = false; onAddBookmark(title, url) }
        )
    }
    if (state.importExportMode == BookmarksImportExportMode.IMPORT) {
        BookmarksFormatPickerDialog(
            title = stringResource(R.string.bookmarks_import_title),
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.importExportMode = BookmarksImportExportMode.NONE },
            onSelectHtml = { state.importExportMode = BookmarksImportExportMode.NONE; importHtmlLauncher.launch(arrayOf("text/html", "text/plain", "*/*")) },
            onSelectSqlite = { state.importExportMode = BookmarksImportExportMode.NONE; importSqliteLauncher.launch(arrayOf("application/octet-stream", "application/vnd.sqlite3", "*/*")) }
        )
    }
    if (state.importExportMode == BookmarksImportExportMode.EXPORT) {
        BookmarksFormatPickerDialog(
            title = stringResource(R.string.bookmarks_export_title),
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.importExportMode = BookmarksImportExportMode.NONE },
            onSelectHtml = { state.importExportMode = BookmarksImportExportMode.NONE; exportHtmlLauncher.launch("bookmarks.html") },
            onSelectSqlite = { state.importExportMode = BookmarksImportExportMode.NONE; exportSqliteLauncher.launch("bookmarks_backup.db") }
        )
    }
    state.renameFolderTarget?.let { folder ->
        RenameBookmarkFolderDialog(
            folder = folder,
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.renameFolderTarget = null },
            onConfirm = { newName -> state.renameFolderTarget = null; onRenameFolder(folder, newName) }
        )
    }
    if (state.moveDialogOpen) {
        MoveToFolderDialog(
            tree = state.moveDialogTree,
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.moveDialogOpen = false },
            onSelect = { targetId -> onMoveConfirm(targetId) }
        )
    }
}

@Composable
private fun BookmarksBreadcrumb(
    path: List<BookmarkFolder>,
    onRootClick: () -> Unit,
    onFolderClick: (Long) -> Unit
) {
    val colors = LocalClintColors.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.bookmarks_title),
            color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.combinedClickable(onClick = onRootClick, onLongClick = {})
        )
        path.forEachIndexed { index, folder ->
            Icon(
                androidx.compose.material.icons.Icons.Filled.ChevronRight, contentDescription = null,
                tint = colors.secondaryText, modifier = Modifier.size(16.dp).padding(horizontal = 2.dp)
            )
            val isLast = index == path.lastIndex
            Text(
                folder.name,
                color = if (isLast) colors.onSurface else colors.primary,
                fontSize = 13.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = if (isLast) Modifier else Modifier.combinedClickable(onClick = { onFolderClick(folder.id) }, onLongClick = {})
            )
        }
    }
}

@Composable
private fun BookmarksToolbar(
    state: BookmarksUiState,
    onBack: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onMoveToClick: () -> Unit,
    showRename: Boolean,
    onRenameClick: () -> Unit,
    onImportClick: () -> Unit,
    onExportClick: () -> Unit
) {
    val colors = LocalClintColors.current
    val showToolbarIcons = !state.isInSelectionMode && !state.isSearchMode

    Surface(color = colors.surface, shadowElevation = 4.dp, modifier = Modifier.safeTopBarPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    if (state.isInSelectionMode) androidx.compose.material.icons.Icons.Filled.Close else androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(if (state.isInSelectionMode) R.string.history_cancel_selection_desc else R.string.back),
                    tint = colors.onSurface
                )
            }

            if (state.isSearchMode) {
                ClintSearchField(
                    query = state.searchQuery,
                    onQueryChange = { state.searchQuery = it },
                    hint = stringResource(R.string.bookmarks_search_hint),
                    onClose = { state.isSearchMode = false; state.searchQuery = "" }
                )
            } else {
                Text(
                    text = if (state.isInSelectionMode) stringResource(R.string.bookmarks_selected_count, state.selectedCount) else stringResource(R.string.bookmarks_title),
                    color = colors.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
            }

            if (showToolbarIcons) {
                IconButton(onClick = { state.isSearchMode = true }) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Search, contentDescription = stringResource(R.string.bookmarks_search), tint = colors.iconTint)
                }
                BookmarksSortControl(state)
                Box {
                    IconButton(onClick = { state.moreMenuOpen = true }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = stringResource(R.string.history_more_options), tint = colors.iconTint)
                    }
                    BookmarksMoreMenu(
                        expanded = state.moreMenuOpen,
                        onDismiss = { state.moreMenuOpen = false },
                        onImportClick = onImportClick,
                        onExportClick = onExportClick
                    )
                }
            }
            if (state.isInSelectionMode) {
                Box {
                    IconButton(onClick = { state.selectionOptionsMenuOpen = true }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Checklist, contentDescription = stringResource(R.string.history_more_options), tint = colors.primary)
                    }
                    BookmarksSelectionOptionsMenu(
                        expanded = state.selectionOptionsMenuOpen,
                        onDismiss = { state.selectionOptionsMenuOpen = false },
                        onSelectAll = onSelectAll, onInvertSelection = onInvertSelection,
                        onDeselectAll = { state.deselectAll() }
                    )
                }
                Box {
                    IconButton(onClick = { state.selectionItemOptionsMenuOpen = true }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = stringResource(R.string.history_more_options), tint = colors.primary)
                    }
                    BookmarksSelectionItemOptionsMenu(
                        expanded = state.selectionItemOptionsMenuOpen,
                        onDismiss = { state.selectionItemOptionsMenuOpen = false },
                        onMoveTo = onMoveToClick,
                        showRename = showRename,
                        onRename = onRenameClick
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarksSortControl(state: BookmarksUiState, allowManual: Boolean = false) {
    val colors = LocalClintColors.current
    DrawerOwnedWindow(state.sortMenuOpen)
    Box {
        IconButton(onClick = { state.sortMenuOpen = true }) {
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.history_sort), tint = colors.primary)
        }
        BookmarksSortMenu(
            expanded = state.sortMenuOpen,
            onDismiss = { state.sortMenuOpen = false },
            sortKey = state.sortKey, sortOrder = state.sortOrder,
            onSortByTitle = { state.sortKey = BookmarksSortKey.TITLE; state.sortOrder = ListSortOrder.ASCENDING },
            onSortByLastVisit = { state.sortKey = BookmarksSortKey.LAST_VISIT; state.sortOrder = ListSortOrder.DESCENDING },
            onSortByDateAdded = { state.sortKey = BookmarksSortKey.DATE_ADDED; state.sortOrder = ListSortOrder.DESCENDING },
            onSortAscending = { state.sortOrder = ListSortOrder.ASCENDING },
            onSortDescending = { state.sortOrder = ListSortOrder.DESCENDING },
            onSortManually = if (allowManual) ({ state.sortKey = BookmarksSortKey.MANUAL }) else null
        )
    }
}

@Composable
private fun FolderRow(
    folder: BookmarkFolder,
    itemCount: Int,
    isSelected: Boolean,
    isInSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    val colors = LocalClintColors.current
    val cardColor = if (isSelected) lerp(colors.cardBackground, colors.primary, 0.22f) else colors.cardBackground

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(cardColor)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(androidx.compose.material.icons.Icons.Filled.Folder, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                folder.name,
                color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(R.string.bookmarks_folder_item_count, itemCount),
                color = colors.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun BookmarkRow(
    item: Bookmark,
    isSelected: Boolean,
    isInSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    loadFullScreenFavicon: Boolean = true,
    panelFavicon: Bitmap? = null,
    showDragHandle: Boolean = false,
    showFaviconPlaceholder: Boolean = true,
    options: (@Composable () -> Unit)? = null
) {
    val colors = LocalClintColors.current
    val cardColor = if (isSelected) lerp(colors.cardBackground, colors.primary, 0.22f) else colors.cardBackground

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = BookmarkRowOuterPadding, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(cardColor)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = BookmarkRowInnerPadding, end = BookmarkRowInnerPadding, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val favicon = if (loadFullScreenFavicon) rememberClintFavicon(item.url, item.faviconUrl) else panelFavicon
        Box(Modifier.size(40.dp).clip(CircleShape).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
            if (favicon != null) {
                Image(bitmap = favicon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(22.dp))
            } else if (showFaviconPlaceholder) {
                Icon(
                    androidx.compose.material.icons.Icons.Filled.Public,
                    contentDescription = null,
                    tint = if (loadFullScreenFavicon) colors.iconTint else Color.Gray,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                item.title.ifBlank { item.url },
                color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                item.url.removePrefix("https://").removePrefix("http://"),
                color = colors.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
            if (item.lastVisit > 0L) {
                Text(
                    formatRelativeTimestamp(androidx.compose.ui.platform.LocalContext.current, item.lastVisit),
                    color = colors.secondaryText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        options?.invoke()
        if (showDragHandle) {
            Box(
                Modifier.padding(end = BookmarkDragHandleEndPadding).size(BookmarkDragHandleSize),
                contentAlignment = Alignment.Center
            ) {
                Icon(androidx.compose.material.icons.Icons.Filled.DragHandle, stringResource(R.string.bookmarks_reorder_handle), tint = colors.iconTint)
            }
        }
    }
}

@Composable
private fun BoxScope.BookmarksFabMenu(
    isOpen: Boolean,
    showDeleteFab: Boolean,
    showPrimaryFab: Boolean,
    onScrimClick: () -> Unit,
    onToggleMenu: () -> Unit,
    onDeleteClick: () -> Unit,
    onAddFolderClick: () -> Unit,
    onAddBookmarkClick: () -> Unit
) {
    val colors = LocalClintColors.current
    val menuOpen = isOpen && showPrimaryFab
    val rotation by animateFloatAsState(if (menuOpen) 45f else 0f, label = "bookmarksFabMenuRotation")

    if (menuOpen) {
        Box(Modifier.fillMaxSize().background(colors.background.copy(alpha = 0.6f)).clickable(onClick = onScrimClick))
    }

    if (showDeleteFab) {
        FloatingActionButton(
            onClick = onDeleteClick,
            containerColor = colors.buttonBackground, contentColor = colors.buttonIconTint,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 24.dp, end = 20.dp)
        ) {
            Icon(androidx.compose.material.icons.Icons.Filled.Delete, contentDescription = stringResource(R.string.bookmarks_delete_selected_desc))
        }
    }

    if (showPrimaryFab) {
        AnimatedVisibility(
            visible = menuOpen,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 96.dp, end = 20.dp),
            enter = fadeIn(), exit = fadeOut()
        ) {
            Column(horizontalAlignment = Alignment.End) {
                FabMenuPill(text = stringResource(R.string.bookmarks_fab_add_folder), icon = androidx.compose.material.icons.Icons.Filled.CreateNewFolder, onClick = onAddFolderClick)
                Spacer(Modifier.height(10.dp))
                FabMenuPill(text = stringResource(R.string.bookmarks_fab_add_bookmark), icon = androidx.compose.material.icons.Icons.Filled.BookmarkAdd, onClick = onAddBookmarkClick)
            }
        }

        FloatingActionButton(
            onClick = onToggleMenu,
            containerColor = colors.buttonBackground, contentColor = colors.buttonIconTint,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 24.dp, end = 20.dp)
        ) {
            Icon(
                androidx.compose.material.icons.Icons.Filled.Add,
                contentDescription = stringResource(R.string.bookmarks_add_fab_desc),
                modifier = Modifier.rotate(rotation)
            )
        }
    }
}

@Composable
private fun FabMenuPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.buttonBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = colors.buttonTextColor, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 10.dp))
        Icon(icon, contentDescription = null, tint = colors.buttonIconTint, modifier = Modifier.size(18.dp))
    }
}

private fun sortBookmarks(items: List<Bookmark>, sortKey: BookmarksSortKey, sortOrder: ListSortOrder): List<Bookmark> {
    val sorted = when (sortKey) {
        BookmarksSortKey.MANUAL -> return items
        BookmarksSortKey.TITLE -> items.sortedBy { it.title.ifBlank { it.url }.lowercase() }
        BookmarksSortKey.LAST_VISIT -> items.sortedBy { it.lastVisit }
        BookmarksSortKey.DATE_ADDED -> items.sortedBy { it.addedAt }
    }
    return if (sortOrder == ListSortOrder.DESCENDING) sorted.reversed() else sorted
}

private fun filterAndSortBookmarks(
    items: List<Bookmark>,
    query: String,
    sortKey: BookmarksSortKey,
    sortOrder: ListSortOrder
): List<Bookmark> {
    val filtered = if (query.isBlank()) items else {
        val q = query.trim().lowercase()
        items.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
    }
    return sortBookmarks(filtered, sortKey, sortOrder)
}

private fun sectionLetterForEntry(entry: BookmarksEntry): String {
    val display = when (entry) {
        is BookmarksEntry.FolderItem -> entry.folder.name
        is BookmarksEntry.BookmarkItem -> entry.bookmark.title.ifBlank { entry.bookmark.url }
    }.trimStart()
    val first = display.firstOrNull() ?: return "#"
    return if (first.isLetter()) first.uppercaseChar().toString() else if (first.isDigit()) first.toString() else "#"
}
