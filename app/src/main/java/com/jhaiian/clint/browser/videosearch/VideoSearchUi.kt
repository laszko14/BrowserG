package com.jhaiian.clint.browser.videosearch

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** Ekran „Szukaj wideo”: wpisywanie z podpowiedziami i historią albo lista wyników, a nad nimi okna. [onAdd]: dodanie strony, patrz [FirstSite]. */
@Composable
internal fun VideoSearchContent(c: VideoSearchController, onBack: () -> Unit, onSettings: () -> Unit, onSites: () -> Unit, onAdd: (String) -> Unit) {
    KeepFilmMarks(c, LocalContext.current)
    if (c.panel == SearchPanel.TAGS) { ResultTagsScreen(c); return }
    val colors = LocalClintColors.current
    val focus = LocalFocusManager.current
    val picking = c.picked.isNotEmpty() && c.searched && !c.editing
    val editing = c.editing || !c.searched
    val noSites = c.sources.isEmpty()
    Column(Modifier.fillMaxSize().background(colors.background)) {
        if (picking) PickBar(c)
        else if (!editing) ResultsTopBar(c, onBack)
        else StartBar(
            onBack = { if (c.canCancelEditing) { focus.clearFocus(); c.cancelEditing() } else onBack() },
            onClear = if (c.searched || c.query.isNotEmpty() || c.chips.isNotEmpty()) ({ focus.clearFocus(); c.clearSearch() }) else null, onSettings = onSettings
        )
        if (!noSites) { if (editing) SearchEditor(c) { focus.clearFocus(); c.search() } else ResultsActions(c) }
        LaunchedEffect(c.query, c.chips) { delay(400); c.warmUp() }
        when {
            noSites -> FirstSite(onAdd)
            c.sources.none { it.enabled } -> SitesOff(onSites)
            editing -> {
                // Przy pisaniu liczą się podpowiedzi, ale zawężony wybór stron zostaje widoczny.
                if (c.query.isEmpty() || c.chosenIds != null) SitesLine(c) { focus.clearFocus(); c.openSites() }
                StartList(c, onFound = { focus.clearFocus(); c.pickResultTag(it) }) { focus.clearFocus(); c.search(it) }
            }
            c.results.isEmpty() && !c.searching -> NoResults(c)
            else -> {
                Box(Modifier.weight(1f)) { ResultList(c, picking) }
                if (picking) PickActions(c)
            }
        }
    }
    BackHandler(enabled = c.canCancelEditing) { focus.clearFocus(); c.cancelEditing() }
    BackHandler(enabled = picking) { c.clearPicks() }
    VideoSearchDialogs(c)
    FilmSheet(c)
    GroupPickerSheet(c)
    when (c.panel) {
        SearchPanel.FILTERS -> FilterSheet(c)
        SearchPanel.SORT -> SortSheet(c)
        SearchPanel.SITES -> SitesSheet(c, onSites)
        SearchPanel.TAGS, SearchPanel.NONE -> Unit
    }
}

@Composable
private fun SitesOff(onSettings: () -> Unit) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.video_search_sites_off), color = colors.secondaryText, fontSize = 14.sp, textAlign = TextAlign.Center)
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
private fun ResultList(c: VideoSearchController, picking: Boolean) {
    val colors = LocalClintColors.current
    val rows = c.rows
    val list = c.listState
    val columns = c.layout.columns(LocalConfiguration.current.screenWidthDp)
    // Po obrocie albo zmianie układu w rzędzie mieści się inna liczba filmów, więc ten sam numer pozycji pokazałby inne.
    LaunchedEffect(list, columns) {
        val before = c.listColumns
        c.listColumns = columns
        val top = list.firstVisibleItemIndex
        if (before != 0 && before != columns && top > ROWS_BEFORE_RESULTS) list.scrollToItem((top - ROWS_BEFORE_RESULTS) * before / columns + ROWS_BEFORE_RESULTS)
    }
    PrefetchThumbnails(list, rows, columns)
    BrowseOnScroll(c)
    val place = c.placeToRestore
    if (place != null) {
        val ready = rows.isNotEmpty() || c.unsureRows.isNotEmpty() || c.noWordsRows.isNotEmpty() || c.otherRows.isNotEmpty()
        LaunchedEffect(place, ready) {
            if (!ready) return@LaunchedEffect
            list.scrollToItem(place.find(rows, ROWS_BEFORE_RESULTS, columns, c.undatedFrom), place.offset)
            c.placeRestored()
        }
    }
    val motion = rememberMovingThumbs(stop = c.menuTarget != null || c.panel != SearchPanel.NONE)
    LazyColumn(Modifier.fillMaxSize().swipeToMove(motion), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "top") {
            // Pusta pozycja nie liczyłaby się jako widoczna, więc nowy komunikat pojawiłby się poza ekranem.
            Column(Modifier.heightIn(min = 2.dp)) {
                ActiveFilterChips(c)
                ResultNote(c)
                BrowseNote(c)
            }
        }
        // Ile pozycji jest wyżej, mówi [ROWS_BEFORE_RESULTS].
        val undated = c.undatedFrom
        if (undated in rows.indices) {
            resultRows(c, rows.subList(0, undated), picking, columns, motion)
            item(key = "undated") {
                ResultSectionHeader(stringResource(R.string.video_search_undated), rows.size - undated, stringResource(R.string.video_search_undated_help))
            }
            resultRows(c, rows.subList(undated, rows.size), picking, columns, motion)
        } else resultRows(c, rows, picking, columns, motion)
        // Przyciski dotyczą filmów powyżej, więc stoją przed zwijanymi sekcjami.
        if (rows.isEmpty() && c.totalRows > 0 && !c.searching && c.activeFilters.isNotEmpty()) item(key = "filtered-out") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.video_search_filtered_out), color = colors.onSurface, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 12.dp))
                SheetButton(stringResource(R.string.video_search_clear_filters), strong = false) { c.clearFilters() }
            }
        }
        if (c.moreAvailable && !c.searching) item(key = "load-more") {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                SheetButton(stringResource(R.string.video_search_load_more), strong = false, modifier = Modifier.widthIn(min = 220.dp)) { c.loadMore() }
            }
        } else if (c.searching && c.browsing && rows.size >= PLACEHOLDERS) item(key = "loading-more") { BrowseLoading() }
        if (c.untaggedRows.isNotEmpty()) {
            item(key = "untagged") {
                ResultSectionHeader(stringResource(R.string.video_search_untagged), c.untaggedRows.size, stringResource(R.string.video_search_untagged_help), c.untaggedOpen) { c.untaggedOpen = !c.untaggedOpen }
            }
            if (c.untaggedOpen) resultRows(c, c.untaggedRows, picking, columns, motion)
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
                ResultSectionHeader(stringResource(R.string.video_search_unsure), c.unsureRows.size, stringResource(R.string.video_search_unsure_help), open) { c.unsureOpen = !open }
            }
            if (open) resultRows(c, c.unsureRows, picking, columns, motion)
        }
        if (c.noWordsRows.isNotEmpty()) {
            item(key = "no-words") {
                ResultSectionHeader(stringResource(R.string.video_search_no_words), c.noWordsRows.size, stringResource(R.string.video_search_no_words_help), c.noWordsOpen) { c.noWordsOpen = !c.noWordsOpen }
            }
            if (c.noWordsOpen) resultRows(c, c.noWordsRows, picking, columns, motion)
        }
        if (c.otherRows.isNotEmpty()) {
            item(key = "other") {
                ResultSectionHeader(stringResource(R.string.video_search_other_person), c.otherRows.size, stringResource(R.string.video_search_other_person_help), c.otherOpen) { c.otherOpen = !c.otherOpen }
            }
            if (c.otherOpen) resultRows(c, c.otherRows, picking, columns, motion)
        }
        if (c.searching && rows.size < PLACEHOLDERS) items((PLACEHOLDERS - rows.size + columns - 1) / columns, key = { "placeholder-$it" }) {
            if (columns == 1) ResultPlaceholder(c.thumbSize) else TileRow(List(columns) { it }, columns) { _, m -> TilePlaceholder(m) }
        }
    }
}

/** Włączone filtry i komunikat: tyle pozycji listy jest nad pierwszym filmem. */
private const val ROWS_BEFORE_RESULTS = 1
/** W trakcie szukania lista ma co najmniej tyle pozycji. */
private const val PLACEHOLDERS = 6

/** Data dodania do pokazania; przy zapisie „7 miesięcy temu” tylko tyle, ile naprawdę wiadomo. */
@Composable
internal fun dateLabel(date: FilmDate?): String? {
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

private fun LazyListScope.resultRows(c: VideoSearchController, rows: List<ResultRow>, picking: Boolean, columns: Int, motion: MovingThumbs) {
    if (columns == 1) {
        items(rows, key = { it.key }, contentType = { if (it.sources == 1) "video" else "group" }) { row ->
            ResultCell(c, row, picking, motion, tile = null)
            if (row.sources > 1 && row.key in c.expanded) GroupSources(c, row, picking)
        }
        return
    }
    items(rows.chunked(columns), key = { it.first().key }, contentType = { "tiles" }) { line ->
        TileRow(line, columns) { row, m -> ResultCell(c, row, picking, motion, tile = m) }
        // Strony filmu rozwijają się pod całym rzędem, na pełną szerokość.
        line.forEach { row -> if (row.sources > 1 && row.key in c.expanded) GroupSources(c, row, picking) }
    }
}

/** Film z listy wyników; [tile] to miejsce w siatce, bez niego film zajmuje cały wiersz listy. */
@Composable
private fun ResultCell(c: VideoSearchController, row: ResultRow, picking: Boolean, motion: MovingThumbs, tile: Modifier?) {
    // Przy filtrze długości film bez podanego czasu zostaje, ale jest to widoczne.
    val unknown = c.filter.byDuration && row.members.none { it.durationSec > 0 }
    // „W tytule” widać już po kolorach słów.
    val proof = if (row.proof == Proof.TITLE) null else proofLabel(row.proof, c.request.mode)
    val extra = listOfNotNull(proof, if (unknown) stringResource(R.string.video_search_filter_unknown) else null).joinToString(", ").ifEmpty { null }
    val picked = if (picking) FilmPicks.has(c.picked, row) else null
    val group = row.sources > 1
    val open = group && row.key in c.expanded
    val title = markedTitle(row.primary.title, c.request)
    val date = dateLabel(FilmDates.of(row, c.dateOfShown))
    val tags = c.matchedTags[row.key].orEmpty()
    val sites = if (group) row.sites else 0
    // Film z kilku stron działa jak jego pierwsza strona; pozostałe rozwija „4 strony”.
    val onClick = { if (picking) c.togglePick(row) else c.menuTarget = row.primary }
    val moving: (@Composable () -> Unit)? = if (motion.key != row.key) null else ({
        val film = row.members.firstOrNull { it.preview.isNotEmpty() } ?: row.primary
        MovingThumb(film.preview, film.url) { motion.stop(row.key) }
    })
    if (tile == null) ResultItem(
        row.primary, title, c.thumbSize, date, onClick = onClick, onLongClick = { c.togglePick(row) }, modifier = Modifier.movable(motion, row.key),
        sites = sites, open = open, onToggle = { c.toggleExpanded(row.key) }, tags = tags, extra = extra, picked = picked,
        mark = c.marks.of(row), markWidth = c.marks.width, moving = moving
    ) else ResultTile(
        row.primary, title, date, onClick = onClick, onLongClick = { c.togglePick(row) }, modifier = tile.movable(motion, row.key),
        sites = sites, open = open, onToggle = { c.toggleExpanded(row.key) }, tags = tags, extra = extra, picked = picked,
        mark = c.marks.of(row), markWidth = c.marks.width, moving = moving
    )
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
