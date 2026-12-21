package com.jhaiian.clint.browser.markers

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/**
 * Wspólny interfejs listy oznaczonych filmów (ekran w ustawieniach i zakładka „Znaczniki” w prawym panelu).
 * [onBack] != null dodaje strzałkę „wstecz” w pasku.
 */
@Composable
internal fun MarkedVideosContent(c: MarkedVideosController, onBack: (() -> Unit)?) {
    val shown = c.visible()
    val selecting = c.selection.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        MarkedTopBar(c, shown, selecting, onBack)
        if (c.loaded && c.videos.isNotEmpty()) {
            MarkedFilterRow(c)
            MarkedColorFilterRow(c)
            if (c.searchOpen) MarkedSearchRow(c)
        }
        when {
            !c.loaded -> Unit
            c.videos.isEmpty() -> MarkedEmptyState(stringResource(R.string.marked_videos_empty), stringResource(R.string.marked_videos_empty_hint))
            shown.isEmpty() -> MarkedEmptyState(stringResource(R.string.marked_videos_nothing_here), stringResource(R.string.marked_videos_nothing_here_hint))
            c.viewGrid -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                gridItems(shown, key = { it.key }) { MarkedTile(c, it, it.key in c.selection, selecting) }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                items(shown, key = { it.key }) { MarkedBar(c, it, it.key in c.selection, selecting) }
            }
        }
    }
    MarkedMenuDialog(c)
    MarkedColorDialog(c)
    MarkedTagDialog(c)
    MarkedDeleteDialog(c)
    MarkedSortDialogs(c)
    MarkedHostDialog(c)
    MarkedTagFilterDialog(c)
    MarkedTagManageDialog(c)
    MarkedTagConfirmDialogs(c)
    MarkedRenameVideoDialog(c)
}

@Composable
private fun MarkedTopBar(c: MarkedVideosController, shown: List<MarkedVideo>, selecting: Boolean, onBack: (() -> Unit)?) {
    val colors = LocalClintColors.current
    val keys = c.selection.toList()
    Row(Modifier.fillMaxWidth().height(52.dp).background(colors.surface).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            selecting -> BarIcon(Icons.Filled.Close, null, colors.onSurface) { c.selection = emptySet() }
            onBack != null -> BarIcon(Icons.AutoMirrored.Filled.ArrowBack, null, colors.onSurface, onBack)
            else -> Box(Modifier.width(8.dp))
        }
        Text(
            if (selecting) stringResource(R.string.marked_videos_selected, c.selection.size)
            else stringResource(R.string.marked_videos_title) + if (c.loaded) " (${shown.size})" else "",
            color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (selecting) {
            val all = shown.mapTo(mutableSetOf()) { it.key }
            BarIcon(Icons.Filled.SelectAll, R.string.marked_videos_select_all, colors.iconTint) { c.selection = all }
            BarIcon(Icons.Filled.FolderOpen, R.string.marked_videos_open_group, colors.iconTint) { c.openGroup(keys) }
            BarIcon(Icons.Filled.Palette, R.string.marked_videos_change_color, colors.iconTint) { c.colorTargets = keys }
            BarIcon(Icons.Filled.Sell, R.string.marked_videos_tags, colors.iconTint) { c.tagTargets = keys }
            BarIcon(Icons.Filled.Delete, R.string.video_markers_unmark, colors.colorError) { c.deleteTargets = keys }
        } else {
            BarIcon(Icons.Filled.Search, R.string.marked_videos_search, colors.iconTint) {
                if (c.searchOpen) { c.searchOpen = false; c.query = "" } else c.searchOpen = true
            }
            BarIcon(if (c.viewGrid) Icons.Filled.ViewList else Icons.Filled.GridView,
                if (c.viewGrid) R.string.marked_videos_view_list else R.string.marked_videos_view_grid, colors.iconTint) { c.chooseViewGrid(!c.viewGrid) }
            BarIcon(Icons.Filled.Sort, R.string.marked_videos_sort, colors.iconTint) { c.sortDialog = true }
            BarIcon(Icons.Filled.Sell, R.string.marked_videos_manage_tags, colors.iconTint) { c.tagManageDialog = true }
        }
    }
}

@Composable
private fun BarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int?, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, label?.let { stringResource(it) }, tint = tint)
    }
}

@Composable
private fun MarkedFilterRow(c: MarkedVideosController) {
    val colors = LocalClintColors.current
    val hosts = c.videos.map { it.host }.filter { it.isNotEmpty() }.distinct()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        MarkedChip(
            stringResource(R.string.marked_videos_scope, c.hostScope ?: stringResource(R.string.marked_videos_scope_all)),
            enabled = hosts.size > 1 || c.hostScope != null, selected = c.hostScope != null
        ) { c.hostDialog = true }
        MarkedChip(markedSortLabel(c.sort), enabled = true) { c.sortDialog = true }
        MarkedChip(
            if (c.tagFilter.isEmpty()) stringResource(R.string.marked_videos_tags)
            else stringResource(R.string.marked_videos_tags_selected, c.tagFilter.size),
            enabled = c.tags.isNotEmpty(), selected = c.tagFilter.isNotEmpty()
        ) { c.tagFilterDialog = true }
        Text(
            stringResource(R.string.marked_videos_points_total, c.visible().sumOf { it.points }),
            color = colors.secondaryText, fontSize = 12.sp, maxLines = 1
        )
    }
}

private fun tagColor(tag: MarkerTag, fallback: Color): Color = if (tag.color != 0) Color(tag.color) else fallback

/** Tagi jako jeden tekst, każdy w swoim kolorze (bez własnego koloru: [fallback]). */
private fun tagsText(tags: List<MarkerTag>, fallback: Color): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        tags.forEachIndexed { index, tag ->
            if (index > 0) append("  ")
            pushStyle(androidx.compose.ui.text.SpanStyle(color = tagColor(tag, fallback)))
            append("#" + tag.name)
            pop()
        }
    }

@Composable
private fun TagDot(tag: MarkerTag, empty: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(22.dp).clip(CircleShape).background(if (tag.color != 0) Color(tag.color) else Color.Transparent)
            .border(1.5.dp, if (tag.color != 0) Color.Transparent else empty, CircleShape).clickable(onClick = onClick)
    )
}

@Composable
private fun MarkedColorFilterRow(c: MarkedVideosController) {
    val colors = LocalClintColors.current
    MarkerPalette.count(c.prefs)
    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        for (slot in 0 until MarkerPalette.SLOTS) {
            val on = slot in c.colorFilter
            val count = c.videos.count { MarkerPalette.slot(it.color) == slot }
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(MarkerPalette.color(c.prefs, slot).copy(alpha = if (on || c.colorFilter.isEmpty()) 1f else 0.3f))
                    .border(2.dp, if (on) colors.onSurface else Color.Transparent, CircleShape)
                    .clickable { c.colorFilter = if (on) c.colorFilter - slot else c.colorFilter + slot },
                contentAlignment = Alignment.Center
            ) { Text("$count", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
        if (c.colorFilter.isNotEmpty()) TextButton(onClick = { c.colorFilter = emptySet() }) {
            Text(stringResource(R.string.marked_videos_filter_clear), color = colors.primary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun MarkedSearchRow(c: MarkedVideosController) {
    OutlinedTextField(
        value = c.query, onValueChange = { c.query = it }, singleLine = true,
        placeholder = { Text(stringResource(R.string.marked_videos_search_hint)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
    )
}

@Composable
private fun MarkedChip(text: String, enabled: Boolean, selected: Boolean = false, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Box(
        Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.25f) else colors.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
    ) { Text(text, color = if (enabled) colors.onSurface else colors.secondaryText, fontSize = 13.sp, maxLines = 1) }
}

@Composable
private fun markedSortLabel(mode: MarkedSort): String = stringResource(when (mode) {
    MarkedSort.NEWEST -> R.string.marked_videos_sort_newest
    MarkedSort.OLDEST -> R.string.marked_videos_sort_oldest
    MarkedSort.COLOR -> R.string.marked_videos_sort_color
    MarkedSort.POINTS -> R.string.marked_videos_sort_points
    MarkedSort.TAG -> R.string.marked_videos_sort_tag
})

@Composable
private fun MarkedEmptyState(title: String, hint: String) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        if (hint.isNotEmpty()) Text(hint, color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Cienka belka jak karta w grupach: pasek koloru znacznika, adres strony, punkty i tagi. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MarkedBar(c: MarkedVideosController, video: MarkedVideo, selected: Boolean, selecting: Boolean) {
    val colors = LocalClintColors.current
    val markerColor = MarkerPalette.color(c.prefs, video.color)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.22f) else colors.cardBackground)
            .combinedClickable(onClick = { if (selecting) c.toggle(video) else c.openOne(video) }, onLongClick = { c.menuTarget = video }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(6.dp).height(44.dp + (if (video.tags.isEmpty()) 0.dp else 14.dp) + (if (video.title.isBlank()) 0.dp else 14.dp)).background(markerColor))
        if (selecting) Checkbox(checked = selected, onCheckedChange = { c.toggle(video) })
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                video.label.ifEmpty { stringResource(R.string.marked_videos_no_address) },
                color = if (video.label.isEmpty()) colors.secondaryText else colors.onSurface,
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (video.title.isNotBlank() && video.url.isNotEmpty()) {
                Text(video.url, color = colors.secondaryText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (video.tags.isNotEmpty()) {
                Text(tagsText(video.tags, colors.primary), color = colors.primary, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Text(stringResource(R.string.marked_videos_points, video.points), color = markerColor, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 12.dp))
    }
}

/** Kafel siatki: adres, punkty i tagi, z ramką w kolorze znacznika. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MarkedTile(c: MarkedVideosController, video: MarkedVideo, selected: Boolean, selecting: Boolean) {
    val colors = LocalClintColors.current
    val markerColor = MarkerPalette.color(c.prefs, video.color)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.22f) else colors.cardBackground)
            .border(MarkerFrameStyle.width(c.prefs).dp, markerColor, RoundedCornerShape(12.dp))
            .combinedClickable(onClick = { if (selecting) c.toggle(video) else c.openOne(video) }, onLongClick = { c.menuTarget = video })
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(video.host.ifEmpty { "?" }, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (selecting) Checkbox(checked = selected, onCheckedChange = { c.toggle(video) }, modifier = Modifier.size(24.dp))
        }
        Text(video.label.ifEmpty { stringResource(R.string.marked_videos_no_address) },
            color = if (video.title.isNotBlank()) colors.onSurface else colors.secondaryText, fontSize = 12.sp,
            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Text(stringResource(R.string.marked_videos_points, video.points), color = markerColor, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
        if (video.tags.isNotEmpty()) {
            Text(tagsText(video.tags, colors.primary), color = colors.primary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MarkedMenuDialog(c: MarkedVideosController) {
    val target = c.menuTarget ?: return
    val colors = LocalClintColors.current
    val inSelection = c.selection.isNotEmpty() && target.key in c.selection
    val targets = if (inSelection) c.selection.toList() else listOf(target.key)
    val groupKeys = if (c.selection.isNotEmpty()) c.selection.toList() else listOf(target.key)
    fun close() { c.menuTarget = null }
    @Composable fun Item(label: String, danger: Boolean = false, onClick: () -> Unit) {
        Text(label, color = if (danger) colors.colorError else colors.popupText, fontSize = 16.sp,
            modifier = Modifier.fillMaxWidth().clickable { close(); onClick() }.padding(horizontal = 8.dp, vertical = 13.dp))
    }
    AlertDialog(
        onDismissRequest = ::close, containerColor = colors.popupBackground,
        title = { Text(target.label.ifEmpty { stringResource(R.string.marked_videos_no_address) }, color = colors.popupText, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Item(stringResource(if (target.key in c.selection) R.string.marked_videos_deselect else R.string.marked_videos_select)) { c.toggle(target) }
                Item(stringResource(R.string.marked_videos_open)) { c.openOne(target) }
                Item(stringResource(R.string.marked_videos_open_group)) { c.openGroup(groupKeys) }
                Item(stringResource(R.string.marked_videos_rename)) { c.renameVideoTarget = target }
                Item(stringResource(R.string.marked_videos_change_color)) { c.colorTargets = targets }
                Item(stringResource(R.string.marked_videos_add_tag)) { c.tagTargets = targets }
                Item(stringResource(R.string.marked_videos_send_mpv)) { c.sendToMpv(target) }
                Item(stringResource(R.string.link_copy_address)) { c.copy(target) }
                Item(stringResource(R.string.video_markers_unmark), danger = true) { c.deleteTargets = targets }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}

@Composable
private fun MarkedColorDialog(c: MarkedVideosController) {
    val keys = c.colorTargets ?: return
    MarkerColorDialog(
        onPick = { slot -> c.colorTargets = null; c.mutate(keys, true, slot) },
        onCancel = { c.colorTargets = null }
    )
}

@Composable
private fun MarkedDeleteDialog(c: MarkedVideosController) {
    val keys = c.deleteTargets ?: return
    val colors = LocalClintColors.current
    AlertDialog(
        onDismissRequest = { c.deleteTargets = null }, containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.video_markers_unmark), color = colors.popupText, fontSize = 18.sp) },
        text = { Text(stringResource(R.string.marked_videos_unmark_message, keys.size), color = colors.popupText) },
        confirmButton = { TextButton(onClick = { c.deleteTargets = null; c.mutate(keys, false, 0) }) { Text(stringResource(R.string.video_markers_unmark), color = colors.colorError) } },
        dismissButton = { TextButton(onClick = { c.deleteTargets = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}

/** Przypisywanie tagów do wybranych filmów: dowolnie wiele tagów na film, tworzenie nowego tagu polem z ikoną +. */
@Composable
private fun MarkedTagDialog(c: MarkedVideosController) {
    val keys = c.tagTargets ?: return
    val colors = LocalClintColors.current
    var newName by remember { mutableStateOf("") }
    val targets = c.byKeys(keys)
    AlertDialog(
        onDismissRequest = { c.tagTargets = null }, containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.marked_videos_tags), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column {
                if (c.tags.isEmpty()) Text(stringResource(R.string.marked_videos_tags_none), color = colors.secondaryText, fontSize = 14.sp)
                LazyColumn(Modifier.height(if (c.tags.size > 4) 220.dp else (c.tags.size * 48).dp.coerceAtLeast(1.dp))) {
                    items(c.tags, key = { it.id }) { tag ->
                        val all = targets.isNotEmpty() && targets.all { v -> v.tags.any { it.id == tag.id } }
                        Row(Modifier.fillMaxWidth().clickable { c.applyTag(keys, tag.id, !all) }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = all, onCheckedChange = { c.applyTag(keys, tag.id, it) })
                            Text("#" + tag.name, color = colors.popupText, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it.take(MarkedVideos.MAX_TAG_LENGTH) }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.marked_videos_tag_new)) }, modifier = Modifier.weight(1f)
                    )
                    IconButton(enabled = newName.isNotBlank(), onClick = { c.createTag(newName, keys); newName = "" }) {
                        Icon(Icons.Filled.Add, stringResource(R.string.marked_videos_tag_create), tint = if (newName.isNotBlank()) colors.primary else colors.secondaryText)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { c.tagTargets = null }) { Text(stringResource(R.string.marked_videos_done), color = colors.primary) } }
    )
}

/** Wybór kilku tagów naraz i tryb: film ze wszystkimi wybranymi tagami (domyślnie) albo z którymkolwiek. */
@Composable
private fun MarkedTagFilterDialog(c: MarkedVideosController) {
    if (!c.tagFilterDialog) return
    val colors = LocalClintColors.current
    AlertDialog(
        onDismissRequest = { c.tagFilterDialog = false }, containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.marked_videos_tag_filter_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !c.tagModeAny, onClick = { c.setTagMode(false) })
                    Text(stringResource(R.string.marked_videos_tag_mode_all), color = colors.popupText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = c.tagModeAny, onClick = { c.setTagMode(true) })
                    Text(stringResource(R.string.marked_videos_tag_mode_any), color = colors.popupText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
                LazyColumn(Modifier.height(if (c.tags.size > 5) 240.dp else (c.tags.size * 48).dp.coerceAtLeast(1.dp)).padding(top = 6.dp)) {
                    items(c.tags, key = { it.id }) { tag ->
                        val on = tag.id in c.tagFilter
                        val toggle = { c.tagFilter = if (on) c.tagFilter - tag.id else c.tagFilter + tag.id }
                        Row(Modifier.fillMaxWidth().clickable { toggle() }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = on, onCheckedChange = { toggle() })
                            Text("#" + tag.name, color = colors.popupText, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.tagUsage[tag.id] ?: 0}", color = colors.secondaryText, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { c.tagFilterDialog = false }) { Text(stringResource(R.string.marked_videos_done), color = colors.primary) } },
        dismissButton = { TextButton(enabled = c.tagFilter.isNotEmpty(), onClick = { c.tagFilter = emptySet() }) { Text(stringResource(R.string.marked_videos_filter_clear), color = colors.primary) } }
    )
}

/** Jedno miejsce zarządzania tagami: tworzenie, zmiana nazwy, usuwanie (z liczbą filmów przy tagu). */
@Composable
private fun MarkedTagManageDialog(c: MarkedVideosController) {
    if (!c.tagManageDialog) return
    val colors = LocalClintColors.current
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { c.tagManageDialog = false }, containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.marked_videos_manage_tags), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column {
                if (c.tags.isEmpty()) Text(stringResource(R.string.marked_videos_tags_none), color = colors.secondaryText, fontSize = 14.sp)
                LazyColumn(Modifier.height(if (c.tags.size > 5) 260.dp else (c.tags.size * 48).dp.coerceAtLeast(1.dp))) {
                    items(c.tags, key = { it.id }) { tag ->
                        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                            TagDot(tag, colors.secondaryText) { c.colorTagTarget = tag }
                            Text("#" + tag.name, color = tagColor(tag, colors.popupText), modifier = Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.tagUsage[tag.id] ?: 0}", color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
                            IconButton(onClick = { c.openTagGroup(tag); c.tagManageDialog = false }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Filled.FolderOpen, stringResource(R.string.marked_videos_tag_open_all), tint = colors.secondaryText, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { c.renameTagTarget = tag }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Filled.Edit, stringResource(R.string.marked_videos_tag_rename), tint = colors.secondaryText, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { c.deleteTagTarget = tag }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.marked_videos_tag_delete), tint = colors.colorError, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it.take(MarkedVideos.MAX_TAG_LENGTH) }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.marked_videos_tag_new)) }, modifier = Modifier.weight(1f)
                    )
                    IconButton(enabled = newName.isNotBlank(), onClick = { c.createTag(newName, emptyList()); newName = "" }) {
                        Icon(Icons.Filled.Add, stringResource(R.string.marked_videos_tag_create), tint = if (newName.isNotBlank()) colors.primary else colors.secondaryText)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { c.tagManageDialog = false }) { Text(stringResource(R.string.marked_videos_done), color = colors.primary) } }
    )
}

@Composable
private fun MarkedTagConfirmDialogs(c: MarkedVideosController) {
    val colors = LocalClintColors.current
    c.deleteTagTarget?.let { tag ->
        AlertDialog(
            onDismissRequest = { c.deleteTagTarget = null }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.marked_videos_tag_delete_title, tag.name), color = colors.popupText, fontSize = 18.sp) },
            text = { Text(stringResource(R.string.marked_videos_tag_delete_message), color = colors.popupText) },
            confirmButton = { TextButton(onClick = { c.deleteTag(tag); c.deleteTagTarget = null }) { Text(stringResource(R.string.marked_videos_tag_delete), color = colors.colorError) } },
            dismissButton = { TextButton(onClick = { c.deleteTagTarget = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
    c.colorTagTarget?.let { tag ->
        AlertDialog(
            onDismissRequest = { c.colorTagTarget = null }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.marked_videos_tag_color_title, tag.name), color = colors.popupText, fontSize = 18.sp) },
            text = {
                Column {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TAG_COLORS.forEach { argb ->
                            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(argb))
                                .border(2.dp, if (tag.color == argb) colors.popupText else Color.Transparent, CircleShape)
                                .clickable { c.setTagColor(tag, argb); c.colorTagTarget = null })
                        }
                    }
                    TextButton(onClick = { c.setTagColor(tag, 0); c.colorTagTarget = null }) {
                        Text(stringResource(R.string.marked_videos_tag_color_none), color = colors.primary)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { c.colorTagTarget = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
    c.renameTagTarget?.let { tag ->
        var name by remember(tag.id) { mutableStateOf(tag.name) }
        AlertDialog(
            onDismissRequest = { c.renameTagTarget = null }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.marked_videos_tag_rename), color = colors.popupText, fontSize = 18.sp) },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(MarkedVideos.MAX_TAG_LENGTH) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { c.renameTag(tag, name); c.renameTagTarget = null }) {
                    Text(stringResource(R.string.marked_videos_done), color = colors.primary)
                }
            },
            dismissButton = { TextButton(onClick = { c.renameTagTarget = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
}

@Composable
private fun MarkedSortDialogs(c: MarkedVideosController) {
    val colors = LocalClintColors.current
    if (c.sortDialog) {
        AlertDialog(
            onDismissRequest = { c.sortDialog = false }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.marked_videos_sort), color = colors.popupText, fontSize = 18.sp) },
            text = {
                Column {
                    MarkedSort.entries.forEach { mode ->
                        Row(Modifier.fillMaxWidth().clickable { c.chooseSort(mode); c.sortDialog = false }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = c.sort == mode, onClick = { c.chooseSort(mode); c.sortDialog = false })
                            Text(markedSortLabel(mode), color = colors.popupText)
                        }
                    }
                    TextButton(onClick = { c.sortDialog = false; c.orderDialog = true }) { Text(stringResource(R.string.marked_videos_color_order), color = colors.primary) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { c.sortDialog = false }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
    if (c.orderDialog) {
        AlertDialog(
            onDismissRequest = { c.orderDialog = false }, containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.marked_videos_color_order), color = colors.popupText, fontSize = 18.sp) },
            text = {
                Column {
                    Text(stringResource(R.string.marked_videos_color_order_hint), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                    c.colorOrder.forEachIndexed { index, slot ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}.", color = colors.popupText, modifier = Modifier.width(28.dp))
                            Box(Modifier.size(28.dp).clip(CircleShape).background(MarkerPalette.color(c.prefs, slot)))
                            Text(stringResource(R.string.marked_videos_points, MarkerScoring.points(slot)), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
                            TextButton(enabled = index > 0, onClick = { c.moveColor(index, -1) }) { Text("▲", color = colors.primary) }
                            TextButton(enabled = index < c.colorOrder.lastIndex, onClick = { c.moveColor(index, 1) }) { Text("▼", color = colors.primary) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { c.orderDialog = false; c.chooseSort(MarkedSort.COLOR) }) { Text(stringResource(R.string.marked_videos_sort_by_color), color = colors.primary) } },
            dismissButton = { TextButton(onClick = { c.orderDialog = false }) { Text(stringResource(R.string.marked_videos_done), color = colors.primary) } }
        )
    }
}

@Composable
private fun MarkedHostDialog(c: MarkedVideosController) {
    if (!c.hostDialog) return
    val colors = LocalClintColors.current
    val hosts = c.videos.filter { it.host.isNotEmpty() }.groupBy { it.host }
        .map { (host, list) -> Triple(host, list.size, list.sumOf { it.points }) }.sortedByDescending { it.third }
    AlertDialog(
        onDismissRequest = { c.hostDialog = false }, containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.marked_videos_scope_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            LazyColumn(Modifier.height(300.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().clickable { c.hostScope = null; c.hostDialog = false }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = c.hostScope == null, onClick = { c.hostScope = null; c.hostDialog = false })
                        Text(stringResource(R.string.marked_videos_scope_all), color = colors.popupText)
                    }
                }
                items(hosts, key = { it.first }) { (host, count, pts) ->
                    Row(Modifier.fillMaxWidth().clickable { c.hostScope = host; c.hostDialog = false }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = c.hostScope == host, onClick = { c.hostScope = host; c.hostDialog = false })
                        Text(host, color = colors.popupText, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$count · $pts pkt", color = colors.secondaryText, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { c.hostDialog = false }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}

@Composable
private fun MarkedRenameVideoDialog(c: MarkedVideosController) {
    val video = c.renameVideoTarget ?: return
    val colors = LocalClintColors.current
    var name by remember(video.key) { mutableStateOf(video.title) }
    AlertDialog(
        onDismissRequest = { c.renameVideoTarget = null }, containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.marked_videos_name_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(MarkedVideos.MAX_TITLE_LENGTH) }, maxLines = 3,
                modifier = Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.marked_videos_name_hint)) }
            )
        },
        confirmButton = { TextButton(onClick = { c.renameVideo(video, name); c.renameVideoTarget = null }) { Text(stringResource(R.string.marked_videos_name_confirm), color = colors.primary) } },
        dismissButton = { TextButton(onClick = { c.renameVideoTarget = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}
