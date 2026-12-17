package com.jhaiian.clint.browser.markers

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.base.ClintActivity
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.delegates.MPV_ALPHA_ACTIVITY
import com.jhaiian.clint.browser.delegates.MPV_ALPHA_PACKAGE
import com.jhaiian.clint.browser.delegates.MPV_RELEASE_PACKAGE
import com.jhaiian.clint.browser.delegates.readPlayPlayerComponent
import com.jhaiian.clint.profiles.ActiveProfile
import com.jhaiian.clint.ui.rememberMaxContentWidth
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ustawienia → Oznaczone filmy: lista wszystkich filmów oznaczonych kolorem, z punktacją, sortowaniem i tagami. */
internal class MarkedVideosActivity : ClintActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var profile: String

    private var videos by mutableStateOf<List<MarkedVideo>>(emptyList())
    private var tags by mutableStateOf<List<MarkerTag>>(emptyList())
    private var loaded by mutableStateOf(false)
    private var sort by mutableStateOf(MarkedSort.NEWEST)
    private var colorOrder by mutableStateOf(listOf(0, 1, 2, 3))
    private var hostScope by mutableStateOf<String?>(null)
    private var selection by mutableStateOf<Set<String>>(emptySet())
    private var menuTarget by mutableStateOf<MarkedVideo?>(null)
    private var colorTargets by mutableStateOf<List<String>?>(null)
    private var tagTargets by mutableStateOf<List<String>?>(null)
    private var deleteTargets by mutableStateOf<List<String>?>(null)
    private var deleteTagId by mutableStateOf<MarkerTag?>(null)
    private var sortDialog by mutableStateOf(false)
    private var orderDialog by mutableStateOf(false)
    private var hostDialog by mutableStateOf(false)
    private var tagFilter by mutableStateOf<Set<Long>>(emptySet())
    private var viewGrid by mutableStateOf(false)
    private var colorFilter by mutableStateOf<Set<Int>>(emptySet())
    private var query by mutableStateOf("")
    private var searchOpen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        profile = ActiveProfile.id(this)
        sort = MarkedVideosPrefs.sort(prefs)
        colorOrder = MarkedVideosPrefs.colorOrder(prefs)
        viewGrid = prefs.getBoolean(MarkedVideosPrefs.PREF_VIEW_GRID, false)
        onBackPressedDispatcher.addCallback(this) {
            if (selection.isNotEmpty()) selection = emptySet()
            else if (searchOpen) { searchOpen = false; query = "" }
            else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
        }
        val theme = prefs.getString("app_theme", "system") ?: "system"
        setContent {
            ClintComposeTheme(theme = theme) {
                MarkedVideosScreen(rememberMaxContentWidth(this))
            }
        }
        reload()
    }

    private fun reload() {
        lifecycleScope.launch {
            val (list, allTags) = withContext(Dispatchers.IO) {
                MarkedVideos.list(applicationContext, profile) to MarkedVideos.allTags(applicationContext)
            }
            videos = list
            tags = allTags
            val keys = list.mapTo(mutableSetOf()) { it.key }
            selection = selection.filterTo(mutableSetOf()) { it in keys }
            if (hostScope != null && list.none { it.host == hostScope }) hostScope = null
            loaded = true
        }
    }

    // ---- akcje ----

    private fun visible(): List<MarkedVideo> {
        val filtered = videos.filter { v ->
            (hostScope == null || v.host == hostScope) &&
                (colorFilter.isEmpty() || MarkerPalette.slot(v.color) in colorFilter) &&
                matchesQuery(v) &&
                (!tagFilterEnabled() || tagFilter.isEmpty() || v.tags.map { it.id }.containsAll(tagFilter))
        }
        return sortMarkedVideos(filtered, sort, colorOrder)
    }

    private fun matchesQuery(v: MarkedVideo): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return q.split(' ').filter { it.isNotEmpty() }.all { term ->
            v.url.contains(term, ignoreCase = true) || v.tags.any { it.name.contains(term, ignoreCase = true) }
        }
    }

    private fun tagFilterEnabled() = prefs.getBoolean(MarkedVideosPrefs.PREF_TAG_FILTER_ENABLED, false)

    private fun byKeys(keys: Collection<String>) = videos.filter { it.key in keys }

    private fun openOne(video: MarkedVideo) {
        if (video.url.isEmpty()) { Toast.makeText(this, R.string.marked_videos_no_address, Toast.LENGTH_SHORT).show(); return }
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(video.url)).setPackage(packageName))
        finish()
    }

    private fun openGroup(keys: Collection<String>) {
        val urls = ArrayList(byKeys(keys).sortedByDescending { it.markedAt }.map { it.url }.filter { it.isNotEmpty() })
        if (urls.isEmpty()) { Toast.makeText(this, R.string.marked_videos_no_address, Toast.LENGTH_SHORT).show(); return }
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urls.first())).setPackage(packageName)
            .putStringArrayListExtra(MainActivity.EXTRA_OPEN_URLS_IN_GROUP, urls))
        finish()
    }

    private fun copy(video: MarkedVideo) {
        if (video.url.isEmpty()) { Toast.makeText(this, R.string.marked_videos_no_address, Toast.LENGTH_SHORT).show(); return }
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(getString(R.string.link_copy_address), video.url))
        Toast.makeText(this, R.string.link_address_copied, Toast.LENGTH_SHORT).show()
    }

    /** Wysyła do MPV adres zwykłej strony z filmem (nie wykryty strumień). */
    private fun sendToMpv(video: MarkedVideo) {
        if (video.url.isEmpty()) { Toast.makeText(this, R.string.marked_videos_no_address, Toast.LENGTH_SHORT).show(); return }
        fun view(component: ComponentName?) = Intent(Intent.ACTION_VIEW, Uri.parse(video.url)).apply {
            if (component != null) setComponent(component)
        }
        val chosen = readPlayPlayerComponent(this)
        try {
            try {
                startActivity(view(chosen ?: ComponentName(MPV_ALPHA_PACKAGE, MPV_ALPHA_ACTIVITY)))
            } catch (e: ActivityNotFoundException) {
                if (chosen != null) throw e
                try {
                    startActivity(view(ComponentName(MPV_RELEASE_PACKAGE, MPV_ALPHA_ACTIVITY)))
                } catch (_: ActivityNotFoundException) {
                    startActivity(Intent.createChooser(view(null), null))
                }
            }
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, if (chosen != null) R.string.media_capture_player_missing else R.string.media_capture_mpv_missing, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, if (chosen != null) R.string.media_capture_player_blocked else R.string.media_capture_mpv_blocked, Toast.LENGTH_SHORT).show()
        } catch (_: RuntimeException) {
            Toast.makeText(this, R.string.media_capture_play_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    /** Zmiana koloru albo usunięcie idzie przez [VideoMarkerStorage], żeby karty w przeglądarce odświeżyły znaczniki. */
    private fun mutate(keys: List<String>, desired: Boolean, color: Int) {
        val store = SqliteVideoMarkerStore(applicationContext)
        val access = VideoMarkerStorage.access(profile, store)
        if (access == null || keys.isEmpty()) { Toast.makeText(this, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show(); return }
        var pending = keys.size
        var failed = false
        for (key in keys) {
            VideoMarkerStorage.mutate(access, store, key, desired, color) { result, _ ->
                if (result == MarkerMutationResult.UNCONFIRMED) failed = true
                if (--pending == 0) {
                    if (failed) Toast.makeText(this, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show()
                    reload()
                }
            }
        }
    }

    private fun applyTag(keys: List<String>, tagId: Long, on: Boolean) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { MarkedVideos.setTag(applicationContext, profile, keys, tagId, on) }
            reload()
        }
    }

    private fun createTag(name: String, keys: List<String>) {
        lifecycleScope.launch {
            val tag = withContext(Dispatchers.IO) {
                MarkedVideos.createTag(applicationContext, name)?.also { MarkedVideos.setTag(applicationContext, profile, keys, it.id, true) }
            }
            if (tag == null) Toast.makeText(this@MarkedVideosActivity, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show()
            reload()
        }
    }

    private fun deleteTag(tag: MarkerTag) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { MarkedVideos.deleteTag(applicationContext, tag.id) }
            tagFilter = tagFilter - tag.id
            reload()
        }
    }

    // ---- interfejs ----

    @Composable
    private fun MarkedVideosScreen(maxContentWidth: androidx.compose.ui.unit.Dp?) {
        val colors = LocalClintColors.current
        val shown = visible()
        val selecting = selection.isNotEmpty()
        Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = maxContentWidth ?: androidx.compose.ui.unit.Dp.Unspecified).fillMaxWidth().fillMaxHeight().statusBarsPadding().navigationBarsPadding()) {
                TopBar(shown.size, selecting, shown.mapTo(mutableSetOf()) { it.key })
                if (loaded && videos.isNotEmpty()) FilterRow()
                if (loaded && videos.isNotEmpty()) ColorFilterRow()
                if (searchOpen) SearchRow()
                if (tagFilterEnabled() && tags.isNotEmpty()) TagFilterRow()
                when {
                    !loaded -> Unit
                    videos.isEmpty() -> EmptyState(stringResource(R.string.marked_videos_empty), stringResource(R.string.marked_videos_empty_hint))
                    shown.isEmpty() -> EmptyState(stringResource(R.string.marked_videos_nothing_here), stringResource(R.string.marked_videos_nothing_here_hint))
                    viewGrid -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        gridItems(shown, key = { it.key }) { video -> VideoTile(video, video.key in selection, selecting) }
                    }
                    else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        items(shown, key = { it.key }) { video -> VideoBar(video, video.key in selection, selecting) }
                    }
                }
            }
        }
        MenuDialog()
        ColorDialog()
        TagDialog()
        DeleteDialog()
        SortDialogs()
        HostDialog()
        deleteTagId?.let { tag ->
            AlertDialog(
                onDismissRequest = { deleteTagId = null }, containerColor = colors.popupBackground,
                title = { Text(stringResource(R.string.marked_videos_tag_delete_title, tag.name), color = colors.popupText, fontSize = 18.sp) },
                text = { Text(stringResource(R.string.marked_videos_tag_delete_message), color = colors.popupText) },
                confirmButton = { TextButton(onClick = { deleteTag(tag); deleteTagId = null }) { Text(stringResource(R.string.marked_videos_tag_delete), color = colors.colorError) } },
                dismissButton = { TextButton(onClick = { deleteTagId = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
            )
        }
    }

    @Composable
    private fun TopBar(count: Int, selecting: Boolean, shownKeys: Set<String>) {
        val colors = LocalClintColors.current
        Row(Modifier.fillMaxWidth().height(56.dp).background(colors.surface).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (selecting) selection = emptySet() else finish() }) {
                Icon(if (selecting) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.onSurface)
            }
            Text(
                if (selecting) stringResource(R.string.marked_videos_selected, selection.size)
                else stringResource(R.string.marked_videos_title) + if (loaded) " ($count)" else "",
                color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (selecting) {
                val keys = selection.toList()
                IconButton(onClick = { selection = shownKeys }) { Icon(Icons.Filled.SelectAll, stringResource(R.string.marked_videos_select_all), tint = colors.iconTint) }
                IconButton(onClick = { openGroup(keys) }) { Icon(Icons.Filled.FolderOpen, stringResource(R.string.marked_videos_open_group), tint = colors.iconTint) }
                IconButton(onClick = { colorTargets = keys }) { Icon(Icons.Filled.Palette, stringResource(R.string.marked_videos_change_color), tint = colors.iconTint) }
                IconButton(onClick = { tagTargets = keys }) { Icon(Icons.Filled.Sell, stringResource(R.string.marked_videos_tags), tint = colors.iconTint) }
                IconButton(onClick = { deleteTargets = keys }) { Icon(Icons.Filled.Delete, stringResource(R.string.video_markers_unmark), tint = colors.colorError) }
            } else {
                IconButton(onClick = { if (searchOpen) { searchOpen = false; query = "" } else searchOpen = true }) { Icon(Icons.Filled.Search, stringResource(R.string.marked_videos_search), tint = colors.iconTint) }
                IconButton(onClick = { viewGrid = !viewGrid; prefs.edit().putBoolean(MarkedVideosPrefs.PREF_VIEW_GRID, viewGrid).apply() }) {
                    Icon(if (viewGrid) Icons.Filled.ViewList else Icons.Filled.GridView, stringResource(if (viewGrid) R.string.marked_videos_view_list else R.string.marked_videos_view_grid), tint = colors.iconTint)
                }
                IconButton(onClick = { sortDialog = true }) { Icon(Icons.Filled.Sort, stringResource(R.string.marked_videos_sort), tint = colors.iconTint) }
            }
        }
    }

    @Composable
    private fun FilterRow() {
        val colors = LocalClintColors.current
        val hosts = videos.map { it.host }.filter { it.isNotEmpty() }.distinct()
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip(
                stringResource(R.string.marked_videos_scope, hostScope ?: stringResource(R.string.marked_videos_scope_all)),
                enabled = hosts.size > 1 || hostScope != null
            ) { hostDialog = true }
            Chip(sortLabel(sort), enabled = true) { sortDialog = true }
            Text(
                stringResource(R.string.marked_videos_points_total, visible().sumOf { it.points }),
                color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }

    /** Pasek tagów do filtrowania. Funkcja jest przygotowana, ale domyślnie wyłączona konfiguracją (marked_videos_tag_filter_enabled). */
    @Composable
    private fun TagFilterRow() {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach { tag ->
                Chip(tag.name, enabled = true, selected = tag.id in tagFilter) {
                    tagFilter = if (tag.id in tagFilter) tagFilter - tag.id else tagFilter + tag.id
                }
            }
        }
    }

    @Composable
    private fun Chip(text: String, enabled: Boolean, selected: Boolean = false, onClick: () -> Unit) {
        val colors = LocalClintColors.current
        Box(
            Modifier.clip(RoundedCornerShape(16.dp))
                .background(if (selected) colors.primary.copy(alpha = 0.25f) else colors.surfaceVariant)
                .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
        ) { Text(text, color = if (enabled) colors.onSurface else colors.secondaryText, fontSize = 13.sp, maxLines = 1) }
    }

    @Composable
    private fun sortLabel(mode: MarkedSort): String = stringResource(when (mode) {
        MarkedSort.NEWEST -> R.string.marked_videos_sort_newest
        MarkedSort.OLDEST -> R.string.marked_videos_sort_oldest
        MarkedSort.COLOR -> R.string.marked_videos_sort_color
        MarkedSort.POINTS -> R.string.marked_videos_sort_points
    })

    @Composable
    private fun EmptyState(title: String, hint: String) {
        val colors = LocalClintColors.current
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            if (hint.isNotEmpty()) Text(hint, color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }

    @Composable
    private fun ColorFilterRow() {
        val colors = LocalClintColors.current
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            for (slot in 0 until MarkerPalette.SLOTS) {
                val on = slot in colorFilter
                val count = videos.count { MarkerPalette.slot(it.color) == slot }
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(MarkerPalette.color(prefs, slot).copy(alpha = if (on || colorFilter.isEmpty()) 1f else 0.3f))
                        .border(2.dp, if (on) colors.onSurface else Color.Transparent, CircleShape)
                        .clickable { colorFilter = if (on) colorFilter - slot else colorFilter + slot },
                    contentAlignment = Alignment.Center
                ) { Text("$count", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
            if (colorFilter.isNotEmpty()) TextButton(onClick = { colorFilter = emptySet() }) { Text(stringResource(R.string.marked_videos_filter_clear), color = colors.primary, fontSize = 13.sp) }
        }
    }

    @Composable
    private fun SearchRow() {
        androidx.compose.material3.OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text(stringResource(R.string.marked_videos_search_hint)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }

    /** Kafel siatki: adres, punkty i tagi, z ramką w kolorze znacznika. */
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun VideoTile(video: MarkedVideo, selected: Boolean, selecting: Boolean) {
        val colors = LocalClintColors.current
        val markerColor = MarkerPalette.color(prefs, video.color)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (selected) colors.primary.copy(alpha = 0.22f) else colors.cardBackground)
                .border(MarkerFrameStyle.width(prefs).dp, markerColor, RoundedCornerShape(12.dp))
                .combinedClickable(onClick = { if (selecting) toggle(video) else openOne(video) }, onLongClick = { menuTarget = video })
                .padding(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(video.host.ifEmpty { "?" }, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selecting) Checkbox(checked = selected, onCheckedChange = { toggle(video) }, modifier = Modifier.size(24.dp))
            }
            Text(video.url.ifEmpty { stringResource(R.string.marked_videos_no_address) }, color = colors.secondaryText, fontSize = 12.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Text(stringResource(R.string.marked_videos_points, video.points), color = markerColor, fontSize = 13.sp,
                fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
            if (video.tags.isNotEmpty()) {
                Text(video.tags.joinToString("  ") { "#" + it.name }, color = colors.primary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    /** Cienka belka jak karta w grupach: pasek koloru znacznika, adres strony, punkty i tagi. */
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun VideoBar(video: MarkedVideo, selected: Boolean, selecting: Boolean) {
        val colors = LocalClintColors.current
        val markerColor = MarkerPalette.color(prefs, video.color)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (selected) colors.primary.copy(alpha = 0.22f) else colors.cardBackground)
                .combinedClickable(
                    onClick = { if (selecting) toggle(video) else openOne(video) },
                    onLongClick = { menuTarget = video }
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(6.dp).height(if (video.tags.isEmpty()) 44.dp else 58.dp).background(markerColor))
            if (selecting) Checkbox(checked = selected, onCheckedChange = { toggle(video) })
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                    video.url.ifEmpty { stringResource(R.string.marked_videos_no_address) },
                    color = if (video.url.isEmpty()) colors.secondaryText else colors.onSurface,
                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (video.tags.isNotEmpty()) {
                    Text(video.tags.joinToString("  ") { "#" + it.name }, color = colors.primary, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Text(stringResource(R.string.marked_videos_points, video.points), color = markerColor, fontSize = 13.sp,
                fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 12.dp))
        }
    }

    private fun toggle(video: MarkedVideo) {
        selection = if (video.key in selection) selection - video.key else selection + video.key
    }

    @Composable
    private fun MenuDialog() {
        val target = menuTarget ?: return
        val colors = LocalClintColors.current
        val inSelection = selection.isNotEmpty() && target.key in selection
        val targets = if (inSelection) selection.toList() else listOf(target.key)
        val groupKeys = if (selection.isNotEmpty()) selection.toList() else listOf(target.key)
        fun close() { menuTarget = null }
        @Composable fun Item(label: String, danger: Boolean = false, onClick: () -> Unit) {
            Text(label, color = if (danger) colors.colorError else colors.popupText, fontSize = 16.sp,
                modifier = Modifier.fillMaxWidth().clickable { close(); onClick() }.padding(horizontal = 24.dp, vertical = 13.dp))
        }
        AlertDialog(
            onDismissRequest = ::close, containerColor = colors.popupBackground,
            title = { Text(target.url.ifEmpty { stringResource(R.string.marked_videos_no_address) }, color = colors.popupText, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    Item(stringResource(if (target.key in selection) R.string.marked_videos_deselect else R.string.marked_videos_select)) { toggle(target) }
                    Item(stringResource(R.string.marked_videos_open)) { openOne(target) }
                    Item(stringResource(R.string.marked_videos_open_group)) { openGroup(groupKeys) }
                    Item(stringResource(R.string.marked_videos_change_color)) { colorTargets = targets }
                    Item(stringResource(R.string.marked_videos_add_tag)) { tagTargets = targets }
                    Item(stringResource(R.string.marked_videos_send_mpv)) { sendToMpv(target) }
                    Item(stringResource(R.string.link_copy_address)) { copy(target) }
                    Item(stringResource(R.string.video_markers_unmark), danger = true) { deleteTargets = targets }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }

    @Composable
    private fun ColorDialog() {
        val keys = colorTargets ?: return
        MarkerColorDialog(
            onPick = { slot -> colorTargets = null; mutate(keys, true, slot) },
            onCancel = { colorTargets = null }
        )
    }

    @Composable
    private fun DeleteDialog() {
        val keys = deleteTargets ?: return
        val colors = LocalClintColors.current
        AlertDialog(
            onDismissRequest = { deleteTargets = null }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.video_markers_unmark), color = colors.popupText, fontSize = 18.sp) },
            text = { Text(stringResource(R.string.marked_videos_unmark_message, keys.size), color = colors.popupText) },
            confirmButton = { TextButton(onClick = { deleteTargets = null; mutate(keys, false, 0) }) { Text(stringResource(R.string.video_markers_unmark), color = colors.colorError) } },
            dismissButton = { TextButton(onClick = { deleteTargets = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }

    @Composable
    private fun TagDialog() {
        val keys = tagTargets ?: return
        val colors = LocalClintColors.current
        var newName by remember { mutableStateOf("") }
        val targets = byKeys(keys)
        AlertDialog(
            onDismissRequest = { tagTargets = null }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.marked_videos_tags), color = colors.popupText, fontSize = 18.sp) },
            text = {
                Column {
                    if (tags.isEmpty()) Text(stringResource(R.string.marked_videos_tags_none), color = colors.secondaryText, fontSize = 14.sp)
                    LazyColumn(Modifier.height(if (tags.size > 4) 220.dp else (tags.size * 48).dp.coerceAtLeast(1.dp))) {
                        items(tags, key = { it.id }) { tag ->
                            val all = targets.isNotEmpty() && targets.all { v -> v.tags.any { it.id == tag.id } }
                            Row(Modifier.fillMaxWidth().clickable { applyTag(keys, tag.id, !all) }, verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = all, onCheckedChange = { applyTag(keys, tag.id, it) })
                                Text("#" + tag.name, color = colors.popupText, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                IconButton(onClick = { deleteTagId = tag }) { Icon(Icons.Filled.Close, stringResource(R.string.marked_videos_tag_delete), tint = colors.secondaryText, modifier = Modifier.size(18.dp)) }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.OutlinedTextField(
                            value = newName, onValueChange = { newName = it.take(MarkedVideos.MAX_TAG_LENGTH) }, singleLine = true,
                            placeholder = { Text(stringResource(R.string.marked_videos_tag_new)) }, modifier = Modifier.weight(1f)
                        )
                        IconButton(enabled = newName.isNotBlank(), onClick = { createTag(newName, keys); newName = "" }) {
                            Icon(Icons.Filled.Add, stringResource(R.string.marked_videos_tag_create), tint = if (newName.isNotBlank()) colors.primary else colors.secondaryText)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { tagTargets = null }) { Text(stringResource(R.string.marked_videos_done), color = colors.primary) } }
        )
    }

    @Composable
    private fun SortDialogs() {
        val colors = LocalClintColors.current
        if (sortDialog) {
            AlertDialog(
                onDismissRequest = { sortDialog = false }, containerColor = colors.popupBackground,
                title = { Text(stringResource(R.string.marked_videos_sort), color = colors.popupText, fontSize = 18.sp) },
                text = {
                    Column {
                        MarkedSort.entries.forEach { mode ->
                            Row(Modifier.fillMaxWidth().clickable { sort = mode; prefs.edit().putString(MarkedVideosPrefs.PREF_SORT, mode.name).apply(); sortDialog = false },
                                verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = sort == mode, onClick = { sort = mode; prefs.edit().putString(MarkedVideosPrefs.PREF_SORT, mode.name).apply(); sortDialog = false })
                                Text(sortLabel(mode), color = colors.popupText)
                            }
                        }
                        TextButton(onClick = { sortDialog = false; orderDialog = true }) { Text(stringResource(R.string.marked_videos_color_order), color = colors.primary) }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { sortDialog = false }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
            )
        }
        if (orderDialog) {
            AlertDialog(
                onDismissRequest = { orderDialog = false }, containerColor = colors.popupBackground,
                title = { Text(stringResource(R.string.marked_videos_color_order), color = colors.popupText, fontSize = 18.sp) },
                text = {
                    Column {
                        Text(stringResource(R.string.marked_videos_color_order_hint), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                        colorOrder.forEachIndexed { index, slot ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${index + 1}.", color = colors.popupText, modifier = Modifier.width(28.dp))
                                Box(Modifier.size(28.dp).clip(CircleShape).background(MarkerPalette.color(prefs, slot)))
                                Text(stringResource(R.string.marked_videos_points, MarkerScoring.points(slot)), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
                                TextButton(enabled = index > 0, onClick = { moveColor(index, -1) }) { Text("▲", color = colors.primary) }
                                TextButton(enabled = index < colorOrder.lastIndex, onClick = { moveColor(index, 1) }) { Text("▼", color = colors.primary) }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { orderDialog = false; sort = MarkedSort.COLOR; prefs.edit().putString(MarkedVideosPrefs.PREF_SORT, MarkedSort.COLOR.name).apply() }) { Text(stringResource(R.string.marked_videos_sort_by_color), color = colors.primary) } },
                dismissButton = { TextButton(onClick = { orderDialog = false }) { Text(stringResource(R.string.marked_videos_done), color = colors.primary) } }
            )
        }
    }

    private fun moveColor(index: Int, delta: Int) {
        val list = colorOrder.toMutableList()
        val target = index + delta
        if (target !in list.indices) return
        list[index] = list[target].also { list[target] = list[index] }
        colorOrder = list
        MarkedVideosPrefs.saveColorOrder(prefs, list)
    }

    @Composable
    private fun HostDialog() {
        if (!hostDialog) return
        val colors = LocalClintColors.current
        val hosts = videos.filter { it.host.isNotEmpty() }.groupBy { it.host }
            .map { (host, list) -> Triple(host, list.size, list.sumOf { it.points }) }.sortedByDescending { it.third }
        AlertDialog(
            onDismissRequest = { hostDialog = false }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.marked_videos_scope_title), color = colors.popupText, fontSize = 18.sp) },
            text = {
                LazyColumn(Modifier.height(300.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().clickable { hostScope = null; hostDialog = false }.padding(vertical = 12.dp)) {
                            RadioButton(selected = hostScope == null, onClick = { hostScope = null; hostDialog = false })
                            Text(stringResource(R.string.marked_videos_scope_all), color = colors.popupText, modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                    items(hosts, key = { it.first }) { (host, count, pts) ->
                        Row(Modifier.fillMaxWidth().clickable { hostScope = host; hostDialog = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = hostScope == host, onClick = { hostScope = host; hostDialog = false })
                            Text(host, color = colors.popupText, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$count · $pts pkt", color = colors.secondaryText, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { hostDialog = false }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
}
