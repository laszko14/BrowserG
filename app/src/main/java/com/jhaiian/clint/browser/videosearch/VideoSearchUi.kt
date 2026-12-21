package com.jhaiian.clint.browser.videosearch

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import java.util.Locale

/** Ekran „Szukaj wideo”: pole tekstowe, wybór stron, postęp per strona, historia i lista wyników z miniaturami. */
@Composable
internal fun VideoSearchContent(c: VideoSearchController, onBack: () -> Unit, onSettings: () -> Unit) {
    val colors = LocalClintColors.current
    val focus = LocalFocusManager.current
    var showHistory by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().height(52.dp).background(colors.surface).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.onSurface) }
            Text(stringResource(R.string.video_search_title), color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.searched && c.results.isNotEmpty() && !c.searching) {
                IconButton(onClick = { c.sortDialog = true }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Sort, stringResource(R.string.video_search_sort_title), tint = colors.iconTint)
                }
            }
            IconButton(onClick = { showHistory = !showHistory }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.History, stringResource(R.string.video_search_history), tint = if (showHistory) colors.primary else colors.iconTint)
            }
            IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.Settings, stringResource(R.string.video_search_settings), tint = colors.iconTint)
            }
        }
        val requester = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (c.results.isEmpty()) runCatching { requester.requestFocus() } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = c.query, onValueChange = { c.query = it.take(200) }, singleLine = true,
                modifier = Modifier.weight(1f).focusRequester(requester),
                placeholder = { Text(stringResource(R.string.video_search_hint)) },
                trailingIcon = {
                    if (c.query.isNotEmpty()) IconButton(onClick = { c.query = "" }) { Icon(Icons.Filled.Close, null, tint = colors.secondaryText) }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); showHistory = false; c.search() })
            )
            IconButton(
                onClick = { if (c.searching) c.stop() else { focus.clearFocus(); showHistory = false; c.search() } },
                modifier = Modifier.padding(start = 6.dp).size(48.dp).clip(CircleShape).background(colors.primary)
            ) {
                Icon(if (c.searching) Icons.Filled.Stop else Icons.Filled.Search,
                    stringResource(if (c.searching) R.string.video_search_stop else R.string.video_search_button), tint = colors.onPrimary)
            }
        }
        SourceChips(c)
        if (c.progress.isNotEmpty()) ProgressList(c)
        when {
            showHistory -> HistoryList(c) { text -> showHistory = false; focus.clearFocus(); c.search(text) }
            c.sources.none { it.enabled } -> EmptySources(onSettings)
            c.searched && c.results.isEmpty() && !c.searching -> CenterText(stringResource(R.string.video_search_no_results))
            !c.searched -> CenterText(stringResource(R.string.video_search_intro))
            else -> ResultList(c)
        }
    }
    VideoSearchDialogs(c)
}

@Composable
private fun CenterText(text: String) {
    val colors = LocalClintColors.current
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = colors.secondaryText, fontSize = 14.sp)
    }
}

@Composable
private fun EmptySources(onSettings: () -> Unit) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.video_search_no_sources_hint), color = colors.secondaryText, fontSize = 14.sp)
        TextButton(onClick = onSettings) { Text(stringResource(R.string.video_search_open_settings), color = colors.primary) }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape).background(if (selected) colors.primary.copy(alpha = 0.18f) else Color.Transparent)
            .border(1.dp, if (selected) colors.primary else colors.divider, shape).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(text, color = if (selected) colors.primary else colors.onSurface, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun SourceChips(c: VideoSearchController) {
    val enabled = c.sources.filter { it.enabled }
    if (enabled.isEmpty()) return
    val sel = c.selected
    val all = sel == null || sel.isEmpty()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Chip(stringResource(R.string.video_search_all_sources), all) { c.selectAllSources() }
        enabled.forEach { s -> Chip(s.name, !all && s.id in sel!!) { c.toggleSource(s.id) } }
    }
}

@Composable
private fun ProgressList(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val shown = c.chosenSources().filter { it.id in c.progress }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        shown.forEach { s ->
            val p = c.progress[s.id] ?: return@forEach
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    when (p.status) {
                        SourceStatus.LOADING -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.primary)
                        SourceStatus.DONE -> Box(Modifier.size(8.dp).clip(CircleShape).background(colors.primary))
                        SourceStatus.WAITING -> Box(Modifier.size(8.dp).clip(CircleShape).background(colors.divider))
                        else -> Box(Modifier.size(8.dp).clip(CircleShape).background(colors.colorError))
                    }
                }
                Text(s.name, color = colors.onSurface, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp).weight(1f))
                Text(
                    when (p.status) {
                        SourceStatus.WAITING -> stringResource(R.string.video_search_status_waiting)
                        SourceStatus.LOADING -> if (p.page > 1) stringResource(R.string.video_search_status_loading_added, p.page, p.pages, p.added, p.found)
                            else stringResource(R.string.video_search_status_loading, p.page, p.pages, p.found)
                        SourceStatus.DONE -> reasonLabel(p.reason)?.let { stringResource(R.string.video_search_status_done_reason, p.found, it) }
                            ?: stringResource(R.string.video_search_status_done, p.found)
                        SourceStatus.FAILED -> stringResource(R.string.video_search_status_failed)
                        SourceStatus.TIMEOUT -> stringResource(R.string.video_search_status_timeout)
                    },
                    color = colors.secondaryText, fontSize = 12.sp, maxLines = 1
                )
                if (p.status == SourceStatus.FAILED || p.status == SourceStatus.TIMEOUT) {
                    Text(stringResource(R.string.video_search_retry), color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { c.retry(s.id) }.padding(start = 10.dp, top = 4.dp, bottom = 4.dp, end = 2.dp))
                }
            }
            if (p.status == SourceStatus.LOADING || p.status == SourceStatus.WAITING) {
                val fraction = if (p.status == SourceStatus.WAITING) 0f else ((p.page - 1).coerceAtLeast(0) + 0.5f) / p.pages.coerceAtLeast(1)
                LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, color = colors.primary, trackColor = colors.divider,
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 2.dp).height(2.dp))
            }
        }
        if (!c.searching && c.hasLog) {
            Text(stringResource(R.string.video_search_copy_log), color = colors.primary, fontSize = 12.sp,
                modifier = Modifier.clickable { c.copyLog() }.padding(start = 24.dp, top = 2.dp, bottom = 2.dp))
        }
    }
}

/** Krótki powód zatrzymania strony (przy postępie i w teście); null, gdy nie ma czego pokazać. */
@Composable
internal fun reasonLabel(reason: StopReason): String? = when (reason) {
    StopReason.NONE -> null
    StopReason.PAGES -> stringResource(R.string.video_search_reason_pages)
    StopReason.LIMIT -> stringResource(R.string.video_search_reason_limit)
    StopReason.NO_PAGINATION -> stringResource(R.string.video_search_reason_no_pagination)
    StopReason.NO_NEW -> stringResource(R.string.video_search_reason_no_new)
    StopReason.TIMEOUT -> stringResource(R.string.video_search_reason_timeout)
    StopReason.ERROR -> stringResource(R.string.video_search_reason_error)
}

@Composable
internal fun modeLabel(mode: PagingMode): String = stringResource(
    when (mode) {
        PagingMode.AUTO -> R.string.video_search_mode_auto
        PagingMode.URL -> R.string.video_search_mode_url
        PagingMode.NEXT -> R.string.video_search_mode_next
        PagingMode.BUTTON -> R.string.video_search_mode_button
        PagingMode.SCROLL -> R.string.video_search_mode_scroll
    }
)

@Composable
private fun HistoryList(c: VideoSearchController, onPick: (String) -> Unit) {
    val colors = LocalClintColors.current
    if (c.history.isEmpty()) { CenterText(stringResource(R.string.video_search_history_empty)); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.video_search_history), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { c.clearHistoryDialog = true }) {
                    Text(stringResource(R.string.video_search_history_clear), color = colors.primary, fontSize = 13.sp)
                }
            }
        }
        items(c.history, key = { it.query }) { entry ->
            Row(Modifier.fillMaxWidth().clickable { onPick(entry.query) }.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.History, null, tint = colors.secondaryText, modifier = Modifier.size(18.dp))
                Text(entry.query, color = colors.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp))
                IconButton(onClick = { c.deleteHistory(entry) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, stringResource(R.string.video_search_history_delete), tint = colors.secondaryText, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun MergeBar(c: VideoSearchController) {
    val cfg = c.mergeConfig
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Chip(stringResource(R.string.video_search_merge_toggle), cfg.enabled) { c.setMergeEnabled(!cfg.enabled) }
        if (cfg.enabled) {
            Chip(stringResource(R.string.video_search_merge_name), cfg.criterion == MergeCriterion.NAME) { c.setMergeCriterion(MergeCriterion.NAME) }
            Chip(stringResource(R.string.video_search_merge_duration), cfg.criterion == MergeCriterion.DURATION) { c.setMergeCriterion(MergeCriterion.DURATION) }
            Chip(stringResource(R.string.video_search_merge_both), cfg.criterion == MergeCriterion.BOTH) { c.setMergeCriterion(MergeCriterion.BOTH) }
        }
    }
}

@Composable
private fun ResultList(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val rows = c.rows
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "merge-bar") { MergeBar(c) }
        item(key = "count") {
            val groups = rows.count { it.sources > 1 }
            Text(
                if (groups > 0) stringResource(R.string.video_search_results_count_groups, rows.size, groups) else stringResource(R.string.video_search_results_count, rows.size),
                color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }
        items(rows, key = { it.key }) { row ->
            if (row.sources == 1) {
                ResultItem(row.primary, badge = 0, onClick = { c.open(row.primary) }, onLongClick = { c.menuTarget = row.primary })
            } else {
                val open = row.key in c.expanded
                ResultItem(row.primary, badge = row.sources, onClick = { c.toggleExpanded(row.key) }, onLongClick = { c.menuTarget = row.primary })
                if (open) GroupSources(c, row)
            }
        }
        if (c.moreAvailable && !c.searching) {
            item(key = "load-more") {
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { c.loadMore() }) {
                        Text(stringResource(R.string.video_search_load_more), color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** Rozwinięta grupa: każda strona z własnym tytułem i czasem oraz akcjami „Otwórz” i „Wyślij do MPV”. */
@Composable
private fun GroupSources(c: VideoSearchController, row: ResultRow) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 6.dp)
        .background(colors.surface, RoundedCornerShape(8.dp)).padding(vertical = 4.dp)) {
        row.members.forEach { m ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.sourceName + if (m.durationSec > 0) " · " + formatDuration(m.durationSec) else "", color = colors.primary, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.title, color = colors.onSurface, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(stringResource(R.string.video_search_open_short), color = colors.primary, fontSize = 13.sp,
                    modifier = Modifier.clickable { c.open(m) }.padding(horizontal = 8.dp, vertical = 8.dp))
                Text(stringResource(R.string.video_search_send_mpv_short), color = colors.primary, fontSize = 13.sp,
                    modifier = Modifier.clickable { c.sendToMpv(m) }.padding(horizontal = 8.dp, vertical = 8.dp))
            }
        }
        Text(stringResource(R.string.video_search_split_group), color = colors.secondaryText, fontSize = 12.sp,
            modifier = Modifier.clickable { c.split(row) }.padding(horizontal = 10.dp, vertical = 8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultItem(r: SearchResult, badge: Int, onClick: () -> Unit, onLongClick: () -> Unit) {
    val colors = LocalClintColors.current
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
    ) {
        Box(Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(8.dp))) {
            RemoteThumbnail(r.thumbUrl, r.url, Modifier.fillMaxSize())
            if (r.durationSec > 0) {
                Text(
                    formatDuration(r.durationSec), color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB3000000)).padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
            if (badge > 1) {
                Text(
                    "×$badge", color = colors.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(4.dp))
                        .background(colors.primary).padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(r.title, color = colors.onSurface, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                if (badge > 1) stringResource(R.string.video_search_group_sources, badge) else r.sourceName,
                color = colors.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

internal fun formatDuration(sec: Int): String {
    val h = sec / 3600
    val m = sec % 3600 / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

@Composable
private fun VideoSearchDialogs(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val target = c.menuTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { c.menuTarget = null },
            containerColor = colors.popupBackground,
            title = { Text(target.title, color = colors.popupText, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    MenuItem(R.string.video_search_menu_open) { c.menuTarget = null; c.open(target) }
                    MenuItem(R.string.video_search_menu_mpv) { c.menuTarget = null; c.sendToMpv(target) }
                    MenuItem(R.string.video_search_menu_copy) { c.menuTarget = null; c.copy(target) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { c.menuTarget = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
    if (c.sortDialog) {
        AlertDialog(
            onDismissRequest = { c.sortDialog = false },
            containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.video_search_sort_title), color = colors.popupText, fontSize = 18.sp) },
            text = {
                Column {
                    listOf(
                        ResultSort.RELEVANCE to R.string.video_search_sort_relevance,
                        ResultSort.DURATION_DESC to R.string.video_search_sort_longest,
                        ResultSort.DURATION_ASC to R.string.video_search_sort_shortest,
                        ResultSort.SOURCES_DESC to R.string.video_search_sort_sources,
                        ResultSort.SOURCE to R.string.video_search_sort_site
                    ).forEach { (mode, label) ->
                        Text(
                            stringResource(label), color = if (c.sort == mode) colors.primary else colors.popupText, fontSize = 15.sp,
                            fontWeight = if (c.sort == mode) FontWeight.Medium else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().clickable { c.applySort(mode); c.sortDialog = false }.padding(vertical = 12.dp)
                        )
                    }
                }
            },
            confirmButton = {}
        )
    }
    if (c.clearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { c.clearHistoryDialog = false },
            containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.video_search_history_clear), color = colors.popupText, fontSize = 18.sp) },
            text = { Text(stringResource(R.string.video_search_history_clear_message), color = colors.popupText, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { c.clearHistoryDialog = false; c.clearHistory() }) {
                    Text(stringResource(R.string.video_search_history_clear), color = colors.colorError)
                }
            },
            dismissButton = { TextButton(onClick = { c.clearHistoryDialog = false }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
}

@Composable
private fun MenuItem(label: Int, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Text(stringResource(label), color = colors.popupText, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp))
}
