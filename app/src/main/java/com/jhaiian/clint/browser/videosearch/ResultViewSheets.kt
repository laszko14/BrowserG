package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Kolejność listy (dotknięcie wybiera i zamyka), a pod nią łączenie tych samych filmów i wielkość miniatur. */
@Composable
internal fun SortSheet(c: VideoSearchController) {
    val colors = LocalClintColors.current
    SearchSheet(stringResource(R.string.video_search_order), onDismiss = { c.closePanel() }) { close ->
        listOf(
            ResultSort.RELEVANCE to R.string.video_search_sort_relevance,
            ResultSort.DATE_DESC to R.string.video_search_sort_newest,
            ResultSort.DATE_ASC to R.string.video_search_sort_oldest,
            ResultSort.DURATION_DESC to R.string.video_search_sort_longest,
            ResultSort.DURATION_ASC to R.string.video_search_sort_shortest,
            ResultSort.SOURCES_DESC to R.string.video_search_sort_sources,
            ResultSort.SOURCE to R.string.video_search_sort_site,
            ResultSort.RANDOM to R.string.video_search_sort_random
        ).forEach { (mode, label) ->
            val on = c.sort == mode
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).selectable(on, role = Role.RadioButton) { if (!on || mode == ResultSort.RANDOM) c.applySort(mode); close { c.closePanel() } }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(on, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = colors.primary, unselectedColor = colors.secondaryText))
                Column(Modifier.padding(start = 14.dp)) {
                    Text(stringResource(label), color = colors.popupText, fontSize = 15.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                    if (on && mode == ResultSort.RANDOM) Text(stringResource(R.string.video_search_sort_random_again), color = colors.secondaryText, fontSize = 12.5.sp)
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.divider)
        val merge = c.mergeConfig
        SheetSwitch(stringResource(R.string.video_search_join), stringResource(R.string.video_search_join_summary), merge.enabled) { c.setMergeEnabled(it) }
        if (merge.enabled) {
            SheetSection(stringResource(R.string.video_search_compare))
            SheetSegments(listOf(MergeCriterion.NAME to stringResource(R.string.video_search_merge_name), MergeCriterion.DURATION to stringResource(R.string.video_search_merge_duration), MergeCriterion.BOTH to stringResource(R.string.video_search_merge_both)),
                merge.criterion, Modifier.padding(horizontal = 18.dp)) { c.setMergeCriterion(it) }
        }
        SheetSection(stringResource(R.string.video_search_layout_title))
        SheetSegments(ResultLayout.entries.map { it to stringResource(it.label) }, c.layout, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp)) { c.changeLayout(it) }
        if (c.layout == ResultLayout.LIST) {
            SheetSection(stringResource(R.string.video_search_thumbs_title))
            SheetSegments(ThumbSize.entries.map { it to stringResource(it.label) }, c.thumbSize, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp)) { c.changeThumbs(it) }
        }
    }
}

/**
 * Wybór stron i ich stan. Zmiana działa od razu, gdy zaznaczone strony są już przeszukane; w innym razie nowe strony
 * ruszają dopiero po przycisku „Szukaj”, żeby samo zaznaczanie nie uruchamiało szukania.
 */
@Composable
internal fun SitesSheet(c: VideoSearchController, onSettings: () -> Unit) {
    val colors = LocalClintColors.current
    val enabled = c.sources.filter { it.enabled }
    val all = enabled.mapTo(LinkedHashSet()) { it.id }
    var checked by remember(all) { mutableStateOf(c.chosenIds ?: all) }
    val waiting = c.notSearched(checked)
    fun choose(next: Set<String>) {
        checked = next
        if (next.isNotEmpty() && c.notSearched(next) == 0) c.selectSources(next)
    }
    fun finish() { if (checked.isNotEmpty()) c.selectSources(checked) }
    val counts = remember(c.results) { c.countsBySource() }

    SearchSheet(
        stringResource(R.string.video_search_sites_title), onDismiss = { finish(); c.closePanel() },
        action = {
            if (enabled.size > 1) SheetLink(stringResource(if (checked.size == all.size) R.string.video_search_uncheck_all else R.string.video_search_check_every)) { choose(if (checked.size == all.size) emptySet() else all) }
        },
        footer = { close ->
            SheetButton(stringResource(R.string.video_search_edit_sites), strong = false, modifier = Modifier.weight(1f)) { finish(); c.closePanel(); onSettings() }
            SheetButton(
                when {
                    checked.isEmpty() -> stringResource(R.string.video_search_pick_site)
                    !c.searched || (c.editing && waiting == 0) -> stringResource(R.string.video_search_done)
                    waiting > 0 -> pluralStringResource(R.plurals.video_search_search_sites, waiting, waiting)
                    else -> pluralStringResource(R.plurals.video_search_show_films, c.rows.size, c.rows.size)
                }, strong = true, modifier = Modifier.weight(1.2f), enabled = checked.isNotEmpty()
            ) { finish(); close { c.closePanel() } }
        }
    ) {
        if (enabled.size > 1) Text(stringResource(R.string.video_search_hold_site), color = colors.secondaryText, fontSize = 12.5.sp, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 4.dp))
        enabled.forEach { s -> SiteRow(c, s, s.id in checked, counts[s.id] ?: 0, onHold = { choose(setOf(s.id)) }) { choose(if (s.id in checked) checked - s.id else checked + s.id) } }
        if (!c.searching && c.hasLog) SheetLink(stringResource(R.string.video_search_copy_log), Modifier.padding(start = 6.dp, top = 4.dp)) { c.copyLog() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SiteRow(c: VideoSearchController, s: SearchSource, on: Boolean, films: Int, onHold: () -> Unit, onToggle: () -> Unit) {
    val colors = LocalClintColors.current
    val p = c.progress[s.id]
    val trouble = p?.needsAttention == true
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).combinedClickable(onLongClickLabel = stringResource(R.string.video_search_only_site), onLongClick = onHold, onClick = onToggle)
            .semantics { role = Role.Checkbox; toggleableState = ToggleableState(on) }.padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(on, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = colors.primary, checkmarkColor = colors.onPrimary, uncheckedColor = colors.secondaryText))
        Text(s.name, color = colors.popupText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 14.dp, end = 10.dp))
        if (p?.status == SourceStatus.LOADING) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(13.dp), strokeWidth = 2.dp, color = colors.primary)
        val state = when {
            p == null -> if (c.searched && films > 0) pluralStringResource(R.plurals.video_search_films, films, films) else ""
            p.status == SourceStatus.WAITING -> stringResource(R.string.video_search_status_waiting)
            p.status == SourceStatus.LOADING -> if (p.pages >= VideoSearchPrefs.UNLIMITED_PAGES) stringResource(R.string.video_search_reading_page, p.page) else stringResource(R.string.video_search_reading_page_of, p.page, p.pages)
            p.status == SourceStatus.FAILED -> stringResource(R.string.video_search_status_failed)
            p.status == SourceStatus.TIMEOUT -> stringResource(R.string.video_search_status_timeout)
            trouble -> reasonLabel(p.reason, p.resumeAt).orEmpty()
            else -> pluralStringResource(R.plurals.video_search_films, films, films)
        }
        Text(state, color = if (trouble) colors.colorError else colors.secondaryText, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 150.dp))
    }
    if (p == null) return
    Column(Modifier.padding(start = 40.dp)) {
        // Strona mogła oddać część filmów, zanim się zatrzymała.
        if (trouble && films > 0) SiteNote(pluralStringResource(R.plurals.video_search_films, films, films))
        if (trouble) Row {
            SheetLink(stringResource(R.string.video_search_retry)) { c.retry(s.id) }
            SheetLink(stringResource(R.string.video_search_open_page)) { c.openSourcePage(s.id) }
        }
        // Strona działała przy sprawdzeniu, a w ostatnich szukaniach już gorzej.
        val suspect = remember(s.id, c.searching) { !c.searching && SiteProfileStore.get(c.prefs, s.id)?.suspect == true }
        if (suspect) SiteNote(stringResource(R.string.video_search_check_suspect_hint))
        if (p.status == SourceStatus.DONE && (p.reason == StopReason.NO_PAGINATION || p.reason == StopReason.NO_NEW) && !s.hasPagePlaceholder) SiteNote(stringResource(R.string.video_search_hint_page_placeholder))
    }
}

@Composable
private fun SiteNote(text: String) = Text(text, color = LocalClintColors.current.secondaryText, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(start = 12.dp, end = 18.dp, bottom = 6.dp))
