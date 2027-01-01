package com.jhaiian.clint.bookmarks

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.DrawerSource
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.delegates.clipboardText
import com.jhaiian.clint.browser.delegates.updateBookmarkIcon
import com.jhaiian.clint.browser.home.isClintHomeUrl
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.ui.ClintDialog
import com.jhaiian.clint.ui.ClintDialogActionFooter
import com.jhaiian.clint.ui.ClintOutlinedTextField
import com.jhaiian.clint.ui.listscreen.ConfirmDialogConfig
import com.jhaiian.clint.ui.listscreen.ConfirmDialogHost
import com.jhaiian.clint.ui.listscreen.ListMenuItem
import com.jhaiian.clint.ui.listscreen.PopupShape
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Okno z polami zakładki; [original] = null oznacza nową. */
internal class BookmarkForm(val original: Bookmark?, title: String, url: String, folderId: Long?) {
    var title by mutableStateOf(title)
    var url by mutableStateOf(url)
    var folderId by mutableStateOf(folderId)
    var urlError by mutableStateOf<Int?>(null)
    var pickingFolder by mutableStateOf(false)
    var saving by mutableStateOf(false)
}

/** Dodawanie, edycja i usuwanie zakładek w prawym panelu: które menu lub okno jest otwarte. */
internal class BookmarkPanelEditor {
    var addMenuOpen by mutableStateOf(false)
    var menuFor by mutableStateOf<Long?>(null)
    var form by mutableStateOf<BookmarkForm?>(null)
    var deleteTarget by mutableStateOf<Bookmark?>(null)

    /** Ustawiane z menu, wykonywane w [BookmarkPanelEditorHost]. */
    var onAddCurrentPage: () -> Unit = {}
    var onPasteLink: () -> Unit = {}

    /** Menu i okna zabierają fokus aktywności, więc szuflada musi o nich wiedzieć, inaczej się zamknie. */
    val windowOpen get() = addMenuOpen || menuFor != null || form != null || deleteTarget != null
}

private fun ClintWebView.bookmarkableUrl(): String? = url?.takeUnless { it.isEmpty() || isClintHomeUrl(it) }

@Composable
internal fun BookmarkPanelAddButton(editor: BookmarkPanelEditor, sourceView: ClintWebView, enabled: Boolean) {
    val colors = LocalClintColors.current
    Box {
        IconButton(onClick = { editor.addMenuOpen = true }, enabled = enabled) {
            Icon(Icons.Filled.Add, stringResource(R.string.bookmark_panel_add), tint = colors.iconTint)
        }
        DropdownMenu(
            expanded = editor.addMenuOpen, onDismissRequest = { editor.addMenuOpen = false },
            shape = PopupShape, containerColor = colors.popupBackground, border = BorderStroke(1.dp, colors.popupStroke)
        ) {
            if (sourceView.bookmarkableUrl() != null) {
                ListMenuItem(Icons.Filled.BookmarkAdd, stringResource(R.string.bookmark_panel_current_page), checked = false) {
                    editor.addMenuOpen = false
                    editor.onAddCurrentPage()
                }
            }
            ListMenuItem(Icons.Filled.Link, stringResource(R.string.bookmark_panel_paste_link), checked = false) {
                editor.addMenuOpen = false
                editor.onPasteLink()
            }
        }
    }
}

@Composable
internal fun BookmarkPanelRowMenu(editor: BookmarkPanelEditor, bookmark: Bookmark, enabled: Boolean) {
    val colors = LocalClintColors.current
    Box {
        Box(
            Modifier.size(width = 36.dp, height = 44.dp).clip(CircleShape)
                .clickable(enabled = enabled) { editor.menuFor = bookmark.id },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.bookmark_panel_options), tint = colors.iconTint, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(
            expanded = editor.menuFor == bookmark.id, onDismissRequest = { editor.menuFor = null },
            shape = PopupShape, containerColor = colors.popupBackground, border = BorderStroke(1.dp, colors.popupStroke)
        ) {
            ListMenuItem(Icons.Filled.Edit, stringResource(R.string.action_edit), checked = false) {
                editor.menuFor = null
                editor.form = BookmarkForm(bookmark, bookmark.title, bookmark.url, bookmark.folderId)
            }
            ListMenuItem(Icons.Filled.Delete, stringResource(R.string.action_delete), checked = false) {
                editor.menuFor = null
                editor.deleteTarget = bookmark
            }
        }
    }
}

@Composable
internal fun BookmarkPanelEditorHost(
    editor: BookmarkPanelEditor,
    activity: MainActivity,
    state: BookmarksUiState,
    source: DrawerSource,
    sourceView: ClintWebView,
    isCurrent: () -> Boolean,
    reload: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()
    val app = activity.applicationContext
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val hideStatusBar = activity.uiState.hideStatusBar
    val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)

    fun toast(message: Int) = Toast.makeText(activity, activity.getString(message), Toast.LENGTH_SHORT).show()

    /** Zmienia bazę poza wątkiem ekranu, potem odświeża listę i gwiazdkę strony. null = błąd. */
    fun <T> change(block: () -> T, done: (T?) -> Unit) {
        if (!isCurrent()) return
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { block() }.also { reload() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            activity.updateBookmarkIcon()
            done(result)
        }
    }

    fun addNew(bookmark: Bookmark): Boolean =
        if (BookmarkManager.isBookmarked(app, bookmark.url)) false else { BookmarkManager.add(app, bookmark); true }

    editor.onAddCurrentPage = add@{
        val url = sourceView.bookmarkableUrl() ?: return@add
        val title = activity.tabManager.activeTab?.title.orEmpty().ifBlank { url }
        val folderId = state.currentFolderId
        change({ addNew(Bookmark(url = url, title = title, folderId = folderId)) }) { added ->
            toast(when (added) {
                true -> R.string.toolbar_bookmark_added
                false -> R.string.toolbar_bookmark_exists
                null -> R.string.toolbar_bookmark_failed
            })
        }
    }
    editor.onPasteLink = {
        // Schowek wypełnia pole tylko wtedy, gdy na pewno jest w nim adres.
        val copied = activity.clipboardText()?.trim().orEmpty()
        val link = copied.takeIf { it.startsWith("http", ignoreCase = true) && "://" in it && normalizeBookmarkInput(it) != null }
        editor.form = BookmarkForm(null, "", link.orEmpty(), state.currentFolderId)
    }

    fun save(form: BookmarkForm) {
        if (form.saving) return
        val original = form.original
        val typed = form.url.trim()
        // Niezmieniony adres zostaje taki, jaki był, także gdy nie jest stroną http(s).
        val url = if (original != null && typed == original.url) typed else normalizeBookmarkInput(typed)
        if (url == null) {
            form.urlError = R.string.bookmark_panel_url_invalid
            return
        }
        val title = form.title.trim().ifBlank { url }
        val folderId = form.folderId
        if (!isCurrent()) return
        form.saving = true
        change({
            if (original != null) BookmarkManager.saveDetails(app, source.profileId, original, title, url, folderId)
            else if (addNew(Bookmark(url = url, title = title, folderId = folderId))) BookmarkManager.SaveResult.SAVED
            else BookmarkManager.SaveResult.EXISTS
        }) { result ->
            form.saving = false
            when (result) {
                BookmarkManager.SaveResult.SAVED -> {
                    editor.form = null
                    if (original == null) toast(R.string.toolbar_bookmark_added)
                }
                BookmarkManager.SaveResult.EXISTS -> form.urlError = R.string.bookmark_panel_url_exists
                else -> toast(R.string.bookmark_panel_save_failed)
            }
        }
    }

    editor.form?.let { form ->
        BookmarkFormDialog(
            form, state.allFolders, hideStatusBar, hideSystemNavigation,
            onPaste = { activity.clipboardText()?.trim()?.takeIf { it.isNotEmpty() }?.let { form.url = it; form.urlError = null } },
            onDismiss = { if (!form.saving) editor.form = null },
            onSave = { save(form) }
        )
        if (form.pickingFolder) {
            MoveToFolderDialog(
                tree = remember(state.allFolders) { buildFolderTree(state.allFolders) },
                hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                onDismiss = { form.pickingFolder = false },
                onSelect = { form.folderId = it; form.pickingFolder = false },
                title = stringResource(R.string.bookmark_panel_change_folder)
            )
        }
    }
    editor.deleteTarget?.let { bookmark ->
        ConfirmDialogHost(
            ConfirmDialogConfig(
                title = stringResource(R.string.bookmark_panel_delete_title),
                message = stringResource(R.string.bookmark_panel_delete_message, bookmark.title.ifBlank { bookmark.url }),
                positiveLabel = stringResource(R.string.action_delete),
                negativeLabel = stringResource(R.string.action_cancel),
                onPositive = {
                    change({ BookmarkManager.remove(app, bookmark.url) }) { if (it == null) toast(R.string.bookmark_panel_save_failed) }
                }
            ),
            hideStatusBar, hideSystemNavigation
        ) { editor.deleteTarget = null }
    }
}

@Composable
private fun BookmarkFormDialog(
    form: BookmarkForm,
    folders: List<BookmarkFolder>,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onPaste: () -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val colors = LocalClintColors.current
    val rootName = stringResource(R.string.bookmarks_title)
    val folderName = remember(folders, form.folderId, rootName) {
        (listOf(rootName) + folderPathFor(folders, form.folderId).map { it.name }).joinToString(" › ")
    }
    ClintDialog(
        title = stringResource(if (form.original == null) R.string.bookmark_panel_add else R.string.bookmark_panel_edit_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            ClintDialogActionFooter(
                onCancel = onDismiss,
                positiveLabel = stringResource(if (form.original == null) R.string.action_add else R.string.action_save),
                onPositive = onSave,
                positiveEnabled = form.url.isNotBlank() && !form.saving
            )
        }
    ) {
        Column(Modifier.fillMaxWidth()) {
            val field = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            ClintOutlinedTextField(
                value = form.url,
                onValueChange = { if (it != form.url) { form.url = it; form.urlError = null } },
                label = { Text(stringResource(R.string.bookmarks_bookmark_url_hint)) },
                isError = form.urlError != null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    IconButton(onClick = onPaste) {
                        Icon(Icons.Filled.ContentPaste, stringResource(R.string.bookmark_panel_paste), tint = colors.iconTint)
                    }
                },
                supportingText = form.urlError?.let { error -> { Text(stringResource(error), color = colors.colorError) } },
                modifier = field
            )
            ClintOutlinedTextField(
                value = form.title,
                onValueChange = { form.title = it },
                label = { Text(stringResource(R.string.bookmarks_bookmark_title_hint)) },
                singleLine = true,
                modifier = field
            )
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.bookmark_panel_change_folder)) { form.pickingFolder = true }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Folder, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(22.dp))
                Text(
                    folderName, color = colors.onSurface, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                )
                Icon(Icons.Filled.Edit, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(18.dp))
            }
        }
    }
}
