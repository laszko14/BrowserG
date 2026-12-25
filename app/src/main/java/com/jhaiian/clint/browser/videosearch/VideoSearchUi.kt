package com.jhaiian.clint.browser.videosearch

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** Ekran „Szukaj wideo”: pole tekstowe, wybór stron, postęp per strona, historia i lista wyników z miniaturami. */
@Composable
internal fun VideoSearchContent(c: VideoSearchController, onBack: () -> Unit, onSettings: () -> Unit) {
    val colors = LocalClintColors.current
    val focus = LocalFocusManager.current
    var showHistory by remember { mutableStateOf(false) }
    val picking = c.picked.isNotEmpty() && c.searched && !c.editing && !showHistory
    Column(Modifier.fillMaxSize().background(colors.background)) {
        if (picking) PickBar(c)
        else Row(Modifier.fillMaxWidth().height(48.dp).background(colors.surface).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (c.canCancelEditing) { focus.clearFocus(); showHistory = false; c.cancelEditing() } else onBack() }, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.onSurface) }
            Text(stringResource(R.string.video_search_title), color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.searched || c.query.isNotEmpty() || c.chips.isNotEmpty()) {
                IconButton(onClick = { focus.clearFocus(); showHistory = false; c.clearSearch() }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.DeleteSweep, stringResource(R.string.video_search_clear), tint = colors.iconTint, modifier = Modifier.size(22.dp))
                }
            }
            IconButton(onClick = { showHistory = !showHistory }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.History, stringResource(R.string.video_search_history), tint = if (showHistory) colors.primary else colors.iconTint, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.Settings, stringResource(R.string.video_search_settings), tint = colors.iconTint, modifier = Modifier.size(22.dp))
            }
        }
        val submit = { focus.clearFocus(); showHistory = false; c.search() }
        val editing = c.editing || !c.searched
        if (editing) SearchEditor(c, submit) else SearchedBar(c)
        LaunchedEffect(c.query, c.chips) { delay(400); c.warmUp() }
        val hints = if (editing && !showHistory) remember(c.query, c.kind, c.chips, c.history) { c.hints() } else emptyList()
        val found = if (editing && !showHistory) remember(c.query, c.kind, c.chips, c.tagCounts, c.tagFilter, c.studioCounts, c.studioFilter) { c.resultHints() } else emptyList()
        // Wybrana strona zostaje widoczna także przy podpowiedziach.
        if ((hints.isEmpty() && found.isEmpty()) || c.chosenIds != null) SourceChips(c)
        if (!editing) {
            if (c.progress.isNotEmpty()) ProgressList(c)
            if (!showHistory) CachedNote(c)
        }
        when {
            showHistory -> HistoryList(c) { text -> showHistory = false; focus.clearFocus(); c.search(text) }
            c.sources.none { it.enabled } -> EmptySources(onSettings)
            hints.isNotEmpty() || found.isNotEmpty() -> HintList(c.kind, hints, found, { c.pickHint(it) }) { focus.clearFocus(); c.pickResultTag(it.name) }
            editing -> if (!c.searched) CenterText(stringResource(R.string.video_search_intro))
            c.results.isEmpty() && !c.searching -> CenterText(stringResource(R.string.video_search_no_results))
            else -> {
                Box(Modifier.weight(1f)) { ResultList(c, picking) }
                if (picking) PickActions(c)
            }
        }
    }
    BackHandler(enabled = c.canCancelEditing && !showHistory) { focus.clearFocus(); c.cancelEditing() }
    BackHandler(enabled = picking) { c.clearPicks() }
    VideoSearchDialogs(c)
    GroupPickerDialog(c)
    ResultFilterDialog(c)
    ResultTagsDialog(c)
}

/** Skąd są pokazane wyniki, gdy pochodzą z pamięci, i przycisk szukania od nowa. */
@Composable
private fun CachedNote(c: VideoSearchController) {
    val at = c.cachedAt ?: return
    val colors = LocalClintColors.current
    val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(at))
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (c.searching) R.string.video_search_cached_refreshing else R.string.video_search_cached, time),
            color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.weight(1f))
        if (!c.searching) Text(stringResource(R.string.video_search_refresh), color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clickable { c.refresh() }.padding(vertical = 6.dp))
    }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Chip(text: String, selected: Boolean, tint: Color? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val accent = tint ?: colors.primary
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape).background(if (selected) accent.copy(alpha = 0.18f) else Color.Transparent)
            .border(1.dp, if (selected) accent else colors.divider, shape).combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, color = if (selected) accent else colors.onSurface, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun SourceChips(c: VideoSearchController) {
    val enabled = c.sources.filter { it.enabled }
    if (enabled.isEmpty()) return
    val sel = c.chosenIds
    val counts = remember(c.results) { c.countsBySource() }
    fun label(name: String, n: Int?) = if (c.searched && n != null) "$name · $n" else name
    val list = rememberLazyListState()
    val first = enabled.indexOfFirst { sel != null && it.id in sel }
    // Tylko gdy wybranej strony nie widać: lista nie skacze pod palcem.
    LaunchedEffect(sel) {
        val info = list.layoutInfo
        val seen = info.visibleItemsInfo.any { it.index == first && it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        if (first >= 0 && !seen) list.animateScrollToItem(first)
    }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 2.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        // „Wszystkie” stoi poza przewijaną częścią, więc powrót jest zawsze pod ręką.
        Chip(label(stringResource(R.string.video_search_all_sources), c.foundCount.takeIf { it > 0 }), sel == null) { c.selectAllSources() }
        LazyRow(Modifier.weight(1f), state = list, contentPadding = PaddingValues(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            items(enabled, key = { it.id }) { s -> Chip(label(s.name, counts[s.id]), sel != null && s.id in sel, onLongClick = { c.holdSource(s.id) }) { c.tapSource(s.id) } }
        }
    }
}

@Composable
private fun ProgressList(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val chosen = c.chosenSources().filter { it.id in c.progress }
    var open by remember { mutableStateOf(false) }
    // Po zakończeniu postęp zwija się do jednej linii; strony z błędem zostają widoczne z „Ponów”.
    val failed = { s: SearchSource -> c.progress[s.id]?.needsAttention == true }
    val shown = if (c.searching || open) chosen else chosen.filter(failed)
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (!c.searching) {
            Text(
                stringResource(R.string.video_search_progress_summary, chosen.size, c.foundCount) + if (open) "  ▴" else "  ▾",
                color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.clickable { open = !open }.padding(vertical = 2.dp)
            )
        }
        shown.forEach { s ->
            val p = c.progress[s.id] ?: return@forEach
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    when (p.status) {
                        SourceStatus.LOADING -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.primary)
                        SourceStatus.DONE -> if (p.needsAttention) Box(Modifier.size(8.dp).clip(CircleShape).background(colors.colorError)) else Box(Modifier.size(8.dp).clip(CircleShape).background(colors.primary))
                        SourceStatus.WAITING -> Box(Modifier.size(8.dp).clip(CircleShape).background(colors.divider))
                        else -> Box(Modifier.size(8.dp).clip(CircleShape).background(colors.colorError))
                    }
                }
                Text(s.name, color = colors.onSurface, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp).weight(1f))
                Text(
                    when (p.status) {
                        SourceStatus.WAITING -> stringResource(R.string.video_search_status_waiting)
                        SourceStatus.LOADING -> if (p.pages >= VideoSearchPrefs.UNLIMITED_PAGES) stringResource(R.string.video_search_status_loading_unlimited, p.page, p.found)
                            else if (p.page > 1) stringResource(R.string.video_search_status_loading_added, p.page, p.pages, p.added, p.found)
                            else stringResource(R.string.video_search_status_loading, p.page, p.pages, p.found)
                        SourceStatus.DONE -> if (p.needsAttention && p.found == 0) reasonLabel(p.reason, p.resumeAt).orEmpty() else reasonLabel(p.reason, p.resumeAt)?.let { stringResource(R.string.video_search_status_done_reason, p.found, it) }
                            ?: stringResource(R.string.video_search_status_done, p.found)
                        SourceStatus.FAILED -> stringResource(R.string.video_search_status_failed)
                        SourceStatus.TIMEOUT -> stringResource(R.string.video_search_status_timeout)
                    },
                    color = colors.secondaryText, fontSize = 12.sp, maxLines = 1
                )
            }
            if (p.needsAttention) {
                Row(Modifier.padding(start = 24.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    listOf(R.string.video_search_retry to { c.retry(s.id) }, R.string.video_search_open_page to { c.openSourcePage(s.id) }).forEach { (label, action) ->
                        Text(stringResource(label), color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable(onClick = action).padding(vertical = 5.dp))
                    }
                }
            }
            // Strona działała przy sprawdzeniu, a w ostatnich szukaniach już gorzej.
            val suspect = remember(s.id, c.searching) { !c.searching && SiteProfileStore.get(c.prefs, s.id)?.suspect == true }
            if (suspect) Text(stringResource(R.string.video_search_check_suspect_hint), color = colors.secondaryText, fontSize = 11.sp, modifier = Modifier.padding(start = 24.dp, bottom = 2.dp))
            if (p.status == SourceStatus.DONE && (p.reason == StopReason.NO_PAGINATION || p.reason == StopReason.NO_NEW) && !s.hasPagePlaceholder) {
                Text(stringResource(R.string.video_search_hint_page_placeholder), color = colors.secondaryText, fontSize = 11.sp,
                    modifier = Modifier.padding(start = 24.dp, bottom = 2.dp))
            }
            if (p.status == SourceStatus.LOADING || p.status == SourceStatus.WAITING) {
                val fraction = if (p.status == SourceStatus.WAITING) 0f else if (p.pages >= VideoSearchPrefs.UNLIMITED_PAGES) 0.5f else ((p.page - 1).coerceAtLeast(0) + 0.5f) / p.pages.coerceAtLeast(1)
                LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, color = colors.primary, trackColor = colors.divider,
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 2.dp).height(2.dp))
            }
        }
        if (!c.searching && open && c.hasLog) {
            Text(stringResource(R.string.video_search_copy_log), color = colors.primary, fontSize = 12.sp,
                modifier = Modifier.clickable { c.copyLog() }.padding(start = 24.dp, top = 2.dp, bottom = 2.dp))
        }
    }
}

/** Krótki powód zatrzymania strony (przy postępie i w teście); null, gdy nie ma czego pokazać. */
@Composable
internal fun reasonLabel(reason: StopReason, resumeAt: Long = 0L): String? = when (reason) {
    StopReason.NONE -> null
    StopReason.PAGES -> stringResource(R.string.video_search_reason_pages)
    StopReason.LIMIT -> stringResource(R.string.video_search_reason_limit)
    StopReason.NO_PAGINATION -> stringResource(R.string.video_search_reason_no_pagination)
    StopReason.NO_NEW -> stringResource(R.string.video_search_reason_no_new)
    StopReason.END -> stringResource(R.string.video_search_reason_end)
    StopReason.TIMEOUT -> stringResource(R.string.video_search_reason_timeout)
    StopReason.ERROR -> stringResource(R.string.video_search_reason_error)
    StopReason.NO_RESULTS -> stringResource(R.string.video_search_reason_no_results)
    StopReason.BLOCKED -> stringResource(R.string.video_search_reason_blocked)
    StopReason.CONSENT -> stringResource(R.string.video_search_reason_consent)
    StopReason.AGE -> stringResource(R.string.video_search_reason_age)
    StopReason.SITE_ERROR -> stringResource(R.string.video_search_reason_site_error)
    StopReason.UNKNOWN_LAYOUT -> stringResource(R.string.video_search_reason_unknown_layout)
    StopReason.PAUSED -> if (resumeAt <= 0L) stringResource(R.string.video_search_reason_paused)
        else stringResource(R.string.video_search_reason_paused_until, DateFormat.getTimeFormat(LocalContext.current).format(Date(resumeAt)))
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
                Text(historyText(entry.query), color = colors.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp))
                IconButton(onClick = { c.deleteHistory(entry) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, stringResource(R.string.video_search_history_delete), tint = colors.secondaryText, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ResultList(c: VideoSearchController, picking: Boolean) {
    val colors = LocalClintColors.current
    val rows = c.rows
    val list = c.listState
    PrefetchThumbnails(list, rows)
    val place = c.placeToRestore
    if (place != null) {
        val ready = rows.isNotEmpty() || c.unsureRows.isNotEmpty() || c.noWordsRows.isNotEmpty() || c.otherRows.isNotEmpty()
        LaunchedEffect(place, ready) {
            if (!ready) return@LaunchedEffect
            val at = place.find(rows, ROWS_BEFORE_RESULTS)
            // Nagłówek „Bez daty” też jest pozycją listy.
            list.scrollToItem(if (c.undatedFrom >= 0 && at - ROWS_BEFORE_RESULTS >= c.undatedFrom && place.url.isNotEmpty()) at + 1 else at, place.offset)
            c.placeRestored()
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "count") {
            val groups = rows.count { it.sources > 1 }
            val cfg = c.mergeConfig
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (groups > 0) stringResource(R.string.video_search_results_count_groups, rows.size, groups) else stringResource(R.string.video_search_results_count, rows.size),
                    color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Icon(Icons.Filled.FilterList, stringResource(R.string.video_search_filter_title), tint = if (c.filter.active) colors.primary else colors.iconTint,
                    modifier = Modifier.clip(CircleShape).clickable { c.filterDialog = true }.padding(6.dp).size(18.dp))
                // Sortowanie i scalanie w jednym, małym przycisku: zmienia się rzadko, więc nie zajmuje osobnego paska.
                Row(
                    Modifier.clip(RoundedCornerShape(50)).clickable { c.sortDialog = true }.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Tune, null, tint = colors.primary, modifier = Modifier.size(15.dp))
                    Text(
                        if (cfg.enabled) stringResource(R.string.video_search_merge_label_on, criterionLabel(cfg.criterion)) else stringResource(R.string.video_search_merge_label_off),
                        color = colors.primary, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
        }
        item(key = "tags") { ResultTagsRow(c) }
        item(key = "filter") {
            Column {
                FilterSummary(c)
                if (c.datesWaiting > 0) NewDates(c)
            }
        }
        // Ile pozycji jest wyżej, mówi [ROWS_BEFORE_RESULTS].
        val undated = c.undatedFrom
        if (undated in rows.indices) {
            resultRows(c, rows.subList(0, undated), picking)
            item(key = "undated") {
                Text(stringResource(R.string.video_search_undated, rows.size - undated), color = colors.secondaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp))
            }
            resultRows(c, rows.subList(undated, rows.size), picking)
        } else resultRows(c, rows, picking)
        if (c.untaggedRows.isNotEmpty()) {
            item(key = "untagged") {
                ResultSectionHeader(stringResource(R.string.video_search_untagged, c.untaggedRows.size), stringResource(R.string.video_search_untagged_help), c.untaggedOpen) { c.untaggedOpen = !c.untaggedOpen }
            }
            if (c.untaggedOpen) resultRows(c, c.untaggedRows, picking)
        }
        if (rows.isEmpty() && !c.searching && c.unsureRows.size + c.noWordsRows.size + c.otherRows.size > 0) {
            item(key = "none-confirmed") {
                Text(stringResource(R.string.video_search_none_confirmed), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
        if (c.unsureRows.isNotEmpty()) {
            // Bez potwierdzonych filmów sekcja jest od razu rozwinięta, żeby lista nie wyglądała na pustą.
            val open = c.unsureOpen ?: (rows.isEmpty() && !c.searching)
            item(key = "unsure") {
                ResultSectionHeader(stringResource(R.string.video_search_unsure, c.unsureRows.size), stringResource(R.string.video_search_unsure_help), open) { c.unsureOpen = !open }
            }
            if (open) resultRows(c, c.unsureRows, picking)
        }
        if (c.noWordsRows.isNotEmpty()) {
            item(key = "no-words") {
                ResultSectionHeader(stringResource(R.string.video_search_no_words, c.noWordsRows.size), stringResource(R.string.video_search_no_words_help), c.noWordsOpen) { c.noWordsOpen = !c.noWordsOpen }
            }
            if (c.noWordsOpen) resultRows(c, c.noWordsRows, picking)
        }
        if (c.otherRows.isNotEmpty()) {
            item(key = "other") {
                ResultSectionHeader(stringResource(R.string.video_search_other_person, c.otherRows.size), stringResource(R.string.video_search_other_person_help), c.otherOpen) { c.otherOpen = !c.otherOpen }
            }
            if (c.otherOpen) resultRows(c, c.otherRows, picking)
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

/** Liczba, tagi i filtr: tyle pozycji listy jest nad pierwszym filmem. */
private const val ROWS_BEFORE_RESULTS = 3

/** Daty, które doszły po ułożeniu listy; sama się nie przestawia, żeby film nie uciekł spod palca. */
@Composable
private fun NewDates(c: VideoSearchController) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().clickable { c.arrangeDates() }.padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.video_search_new_dates, c.datesWaiting), color = colors.secondaryText, fontSize = 13.sp)
        Text(stringResource(R.string.video_search_arrange_dates), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** Data dodania do pokazania; przy zapisie „7 miesięcy temu” tylko tyle, ile naprawdę wiadomo. */
@Composable
private fun dateLabel(date: FilmDate?): String? {
    if (date == null) return null
    val locale = LocalConfiguration.current.locales[0]
    val text = remember(date, locale) {
        val format = when (date.precision) {
            DatePrecision.DAY, DatePrecision.WEEK -> DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMy"), locale)
            DatePrecision.MONTH -> DateTimeFormatter.ofPattern("LLLL yyyy", locale)
            DatePrecision.YEAR -> DateTimeFormatter.ofPattern("yyyy", locale)
        }
        date.date().format(format)
    }
    return if (date.exact) text else stringResource(R.string.video_search_date_about, text)
}

private fun LazyListScope.resultRows(c: VideoSearchController, rows: List<ResultRow>, picking: Boolean) {
    items(rows, key = { it.key }, contentType = { if (it.sources == 1) "video" else "group" }) { row ->
        // Przy filtrze długości film bez podanego czasu zostaje, ale jest to widoczne.
        val unknown = c.filter.byDuration && row.members.none { it.durationSec > 0 }
        val proof = proofLabel(row.proof, c.request.mode)
        val title = markedTitle(row.primary.title, c.request)
        val picked = if (picking) FilmPicks.has(c.picked, row) else null
        val onPick = { c.togglePick(row) }
        val tags = c.matchedTags[row.key].orEmpty()
        val date = dateLabel(FilmDates.of(row, c.dateOfShown))
        if (row.sources == 1) {
            ResultItem(row.primary, title, badge = 0, date = date, proof = proof, tags = tags, unknownDuration = unknown, picked = picked, onClick = { if (picking) onPick() else c.menuTarget = row.primary }, onLongClick = onPick)
        } else {
            // Scalona pozycja działa jak jej pierwszy film; pozostałe strony rozwija strzałka.
            val open = row.key in c.expanded
            ResultItem(row.primary, title, badge = row.sources, date = date, proof = proof, tags = tags, sites = row.sites, unknownDuration = unknown, picked = picked, onClick = { if (picking) onPick() else c.menuTarget = row.primary }, onLongClick = onPick, open = open, onToggle = { c.toggleExpanded(row.key) })
            if (open) GroupSources(c, row, picking)
        }
    }
}

/** Rozwinięta grupa: każda strona z własnym tytułem i czasem oraz akcjami „Otwórz” i „Wyślij do MPV”; dotknięcie tytułu daje pełne menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupSources(c: VideoSearchController, row: ResultRow, picking: Boolean) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 6.dp)
        .background(colors.surface, RoundedCornerShape(8.dp)).padding(vertical = 4.dp)) {
        row.members.forEach { m ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).combinedClickable(onLongClick = { c.togglePick(m) }) { if (picking) c.togglePick(m) else c.menuTarget = m }) {
                    Text(m.sourceName + (if (m.durationSec > 0) " · " + formatDuration(m.durationSec) else "") + (dateLabel(m.added)?.let { " · $it" } ?: ""), color = colors.primary, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(markedTitle(m.title, c.request), color = colors.onSurface, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (picking) {
                    PickMark(m.url in c.picked, Modifier.padding(horizontal = 8.dp))
                    return@Row
                }
                if (row.sources > 2) {
                    IconButton(onClick = { c.separate(row, m) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.LinkOff, stringResource(R.string.video_search_separate_one), tint = colors.secondaryText, modifier = Modifier.size(16.dp))
                    }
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
private fun ResultItem(r: SearchResult, title: AnnotatedString, badge: Int, onClick: () -> Unit, onLongClick: () -> Unit, sites: Int = 1, unknownDuration: Boolean = false, proof: String? = null, date: String? = null, tags: List<String> = emptyList(), picked: Boolean? = null, open: Boolean = false, onToggle: (() -> Unit)? = null) {
    val colors = LocalClintColors.current
    Row(
        Modifier.fillMaxWidth().background(if (picked == true) colors.primary.copy(alpha = 0.14f) else Color.Transparent).combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 5.dp)
    ) {
        Box(Modifier.width(120.dp).height(68.dp).clip(RoundedCornerShape(10.dp)).background(colors.surface)) {
            RemoteThumbnail(r.thumbUrl, r.url, Modifier.fillMaxSize())
            if (r.durationSec > 0) {
                Text(
                    formatDuration(r.durationSec), color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB3000000)).padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
            if (picked != null) PickMark(picked, Modifier.align(Alignment.TopEnd).padding(4.dp))
            if (badge > 1) {
                Text(
                    "×$badge", color = colors.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(4.dp))
                        .background(colors.primary).padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(title, color = colors.onSurface, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                (if (badge > 1) stringResource(R.string.video_search_group_sources, sites) else r.sourceName) + (if (date != null) " · $date" else "") + (if (proof != null) " · $proof" else "") + if (unknownDuration) " · " + stringResource(R.string.video_search_filter_unknown) else "",
                color = colors.secondaryText, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)
            )
            // Które z wybranych tagów ma ten film.
            if (tags.isNotEmpty()) Text(tags.joinToString(", "), color = partColors().getValue(PartKind.TAG), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
        }
        if (onToggle != null) {
            IconButton(onClick = onToggle, modifier = Modifier.align(Alignment.CenterVertically).size(44.dp)) {
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, stringResource(if (open) R.string.video_search_group_hide else R.string.video_search_group_show), tint = colors.iconTint)
            }
        }
    }
}

@Composable
private fun criterionLabel(m: MergeCriterion): String = stringResource(
    when (m) {
        MergeCriterion.NAME -> R.string.video_search_merge_name
        MergeCriterion.DURATION -> R.string.video_search_merge_duration
        MergeCriterion.BOTH -> R.string.video_search_merge_both
    }
)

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
                    FilmTargetItems(c, listOf(target)) { c.menuTarget = null }
                    MenuItem(R.string.video_search_menu_mpv) { c.menuTarget = null; c.sendToMpv(target) }
                    MenuItem(R.string.video_search_menu_copy) { c.menuTarget = null; c.copy(target) }
                    if (c.chosenIds != setOf(target.sourceId) && c.sources.count { it.enabled } > 1 && c.sources.any { it.enabled && it.id == target.sourceId })
                        MenuItem(R.string.video_search_menu_only_site) { c.menuTarget = null; c.tapSource(target.sourceId) }
                    if (target.studios.isNotEmpty()) Text(target.studios.joinToString(", "), color = partColors().getValue(PartKind.STUDIO), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    val description by produceState("", target) { value = c.description(target) }
                    if (description.isNotEmpty()) Text(description, color = colors.secondaryText, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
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
            title = { Text(stringResource(R.string.video_search_view_title), color = colors.popupText, fontSize = 18.sp) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val cfg = c.mergeConfig
                    Row(Modifier.fillMaxWidth().clickable { c.setMergeEnabled(!cfg.enabled) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.video_search_merge_toggle), color = colors.popupText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Switch(checked = cfg.enabled, onCheckedChange = { c.setMergeEnabled(it) })
                    }
                    if (cfg.enabled) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MergeCriterion.entries.forEach { m -> Chip(criterionLabel(m), cfg.criterion == m) { c.setMergeCriterion(m) } }
                        }
                    }
                    Text(stringResource(R.string.video_search_sort_title), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                    listOf(
                        ResultSort.RELEVANCE to R.string.video_search_sort_relevance,
                        ResultSort.DATE_DESC to R.string.video_search_sort_newest,
                        ResultSort.DATE_ASC to R.string.video_search_sort_oldest,
                        ResultSort.DURATION_DESC to R.string.video_search_sort_longest,
                        ResultSort.DURATION_ASC to R.string.video_search_sort_shortest,
                        ResultSort.SOURCES_DESC to R.string.video_search_sort_sources,
                        ResultSort.SOURCE to R.string.video_search_sort_site
                    ).forEach { (mode, label) ->
                        Text(
                            stringResource(label), color = if (c.sort == mode) colors.primary else colors.popupText, fontSize = 15.sp,
                            fontWeight = if (c.sort == mode) FontWeight.Medium else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().clickable { c.applySort(mode); c.sortDialog = false }.padding(vertical = 10.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { c.sortDialog = false }) { Text(stringResource(R.string.video_search_ok), color = colors.primary) } }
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
private fun MenuItem(label: Int, onClick: () -> Unit) = MenuItem(stringResource(label), onClick)

@Composable
internal fun MenuItem(label: String, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Text(label, color = colors.popupText, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp))
}
