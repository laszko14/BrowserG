package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay

private const val TYPING_DELAY_MS = 300L
/** Tyle najczęstszych pozycji jest w oknie; reszta na pełnej liście. */
private const val TAG_CHIPS = 8
private const val STUDIO_CHIPS = 4
private const val CATEGORY_CHIPS = 6
/** Po „Zaznacz wszystko” wybranych może być bardzo dużo. */
private const val MAX_CHIPS = 24

/** Okno filtrów. Lista pod spodem zmienia się od razu, stąd liczba na przycisku; „Anuluj” przywraca stan sprzed otwarcia. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilterSheet(c: VideoSearchController) {
    val tints = partColors()
    var from by remember { mutableStateOf(minutesText(c.filter.minSec)) }
    var to by remember { mutableStateOf(minutesText(c.filter.maxSec)) }
    var own by remember { mutableStateOf(c.filter.byDuration && LengthRange.of(c.filter) == null) }
    var without by remember { mutableStateOf(c.filter.excluded) }
    fun apply(next: ViewFilter) { if (next != c.filter) c.applyFilter(next) }
    // Wpisany tekst działa po chwili bez pisania, a przy zamykaniu okna od razu.
    fun typed() = ViewFilter.minutes(from, to).let { (min, max) -> c.filter.copy(minSec = if (own) min else c.filter.minSec, maxSec = if (own) max else c.filter.maxSec, excluded = without.trim()) }
    LaunchedEffect(from, to, own, without) { delay(TYPING_DELAY_MS); apply(typed()) }
    val showAll = { group: TagGroup -> apply(typed()); c.openAllTags(group) }

    SearchSheet(
        stringResource(R.string.video_search_filter_title), onDismiss = { apply(typed()); c.closePanel() },
        action = {
            if (c.activeFilters.isNotEmpty() || own || without.isNotEmpty()) SheetLink(stringResource(R.string.video_search_clear_short)) { from = ""; to = ""; own = false; without = ""; c.clearFilters() }
        },
        footer = { close ->
            SheetButton(stringResource(R.string.action_cancel), strong = false, modifier = Modifier.weight(1f)) { close { c.cancelFilters() } }
            SheetButton(pluralStringResource(R.plurals.video_search_show_films, c.rows.size, c.rows.size), strong = true, modifier = Modifier.weight(1.2f)) { apply(typed()); close { c.closePanel() } }
        }
    ) { close ->
        if (c.browsing && c.moreAvailable) SheetNote(stringResource(R.string.video_search_browse_filters))
        SheetSection(stringResource(R.string.video_search_length))
        Chips {
            LengthRange.entries.forEach { range ->
                val on = !own && LengthRange.of(c.filter) == range
                SheetChip(shortLabel(range), on) {
                    own = false; from = ""; to = ""
                    apply(c.filter.copy(minSec = if (on) 0 else range.from * 60, maxSec = if (on) 0 else range.to * 60))
                }
            }
            SheetChip(stringResource(R.string.video_search_length_own), own) {
                own = !own
                if (own) { from = minutesText(c.filter.minSec); to = minutesText(c.filter.maxSec) }
                else { from = ""; to = ""; apply(c.filter.copy(minSec = 0, maxSec = 0)) }
            }
        }
        if (own) Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetField(from, stringResource(R.string.video_search_filter_from), Modifier.weight(1f), digits = true) { v -> from = v.filter { it.isDigit() }.take(4) }
            SheetField(to, stringResource(R.string.video_search_filter_to), Modifier.weight(1f), digits = true) { v -> to = v.filter { it.isDigit() }.take(4) }
        }

        val blue = tints.getValue(PartKind.TAG)
        val tagCounts = remember(c.tagCounts) { c.tagCounts.associateBy { it.key } }
        SheetSection(stringResource(R.string.video_search_names_tag), allLabel(c.tagCounts.size)) { close { showAll(TagGroup.TAGS) } }
        val tags = chipNames(c.tagFilter + c.tagExcluded, c.tagCounts.map { it.name }, TAG_CHIPS, TagIndex::key)
        if (tags.isEmpty()) SheetNote(stringResource(R.string.video_search_tags_none))
        else Chips {
            val wanted = c.tagFilter.mapTo(HashSet()) { TagIndex.key(it) }
            val hidden = c.tagExcluded.mapTo(HashSet()) { TagIndex.key(it) }
            tags.forEach { t ->
                val key = TagIndex.key(t)
                SheetChip(t, key in wanted, blue, tagCounts[key]?.count, struck = key in hidden, holdLabel = stringResource(R.string.video_search_tag_exclude, t), onHold = { c.excludeTag(t) }) {
                    if (key in hidden) c.excludeTag(t) else c.toggleTag(t)
                }
            }
        }
        if (tags.isNotEmpty()) SheetNote(stringResource(R.string.video_search_tag_hold), Modifier.padding(top = 6.dp))
        if (c.tagProgress != null || c.tagsLeft > 0) ReadingStatus(c, Modifier.padding(horizontal = 18.dp))

        if (c.categoryCounts.isNotEmpty() || c.categoryFilter.isNotEmpty()) {
            val categoryCounts = remember(c.categoryCounts) { c.categoryCounts.associate { it.key to it.count } }
            SheetSection(stringResource(R.string.video_search_names_category), allLabel(c.categoryCounts.size)) { close { showAll(TagGroup.CATEGORIES) } }
            Chips {
                val wanted = c.categoryFilter.mapTo(HashSet()) { TagIndex.key(it) }
                chipNames(c.categoryFilter, c.categoryCounts.map { it.name }, CATEGORY_CHIPS, TagIndex::key).forEach { s ->
                    SheetChip(s, TagIndex.key(s) in wanted, tints.getValue(PartKind.CATEGORY), categoryCounts[TagIndex.key(s)]) { c.toggleCategory(s) }
                }
            }
        }

        if (c.studioCounts.isNotEmpty() || c.studioFilter.isNotEmpty()) {
            val studioCounts = remember(c.studioCounts) { c.studioCounts.associate { StudioNames.key(it.name) to it.count } }
            SheetSection(stringResource(R.string.video_search_names_studio), allLabel(c.studioCounts.size)) { close { showAll(TagGroup.STUDIOS) } }
            Chips {
                chipNames(c.studioFilter, c.studioCounts.map { it.name }, STUDIO_CHIPS, StudioNames::key).forEach { s ->
                    SheetChip(s, c.studioFilter.any { StudioNames.same(it, s) }, tints.getValue(PartKind.STUDIO), studioCounts[StudioNames.key(s)]) { c.toggleStudio(s) }
                }
            }
        }

        SheetSection(stringResource(R.string.video_search_words))
        if (c.wordFilter.isNotEmpty()) Chips(Modifier.padding(bottom = 8.dp)) {
            c.wordFilter.take(MAX_CHIPS).forEach { w -> SheetChip("„${WordPick(w).label}”", true, blue) { c.toggleWord(w) } }
        }
        Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetFieldButton(stringResource(R.string.video_search_word_from), Modifier.weight(1f)) { close { showAll(TagGroup.WORDS) } }
            SheetField(without, stringResource(R.string.video_search_filter_without), Modifier.weight(1f)) { without = it.take(200) }
        }
        SheetNote(stringResource(R.string.video_search_filter_help), Modifier.padding(top = 6.dp, bottom = 4.dp))
        SheetSwitch(stringResource(R.string.video_search_filter_known), null, c.filter.onlyKnownDuration) { apply(typed().copy(onlyKnownDuration = it)) }
        if (c.mergeConfig.enabled) SheetSwitch(stringResource(R.string.video_search_filter_several), null, c.filter.severalSites) { apply(typed().copy(severalSites = it)) }
    }
}

private fun minutesText(sec: Int) = if (sec > 0) (sec / 60).toString() else ""

/** Przedział w minutach; 0 oznacza brak granicy. */
@Composable
internal fun rangeLabel(from: Int, to: Int): String = when {
    to == 0 -> stringResource(R.string.video_search_minutes_over, from)
    from == 0 -> stringResource(R.string.video_search_minutes_under, to)
    else -> stringResource(R.string.video_search_minutes_range, from, to)
}

/** Przedział na przycisku; jednostka jest w nagłówku, żeby wszystkie zmieściły się w jednym rzędzie. */
@Composable
private fun shortLabel(range: LengthRange): String = when {
    range.to == 0 -> stringResource(R.string.video_search_length_over, range.from)
    range.from == 0 -> stringResource(R.string.video_search_length_under, range.to)
    else -> "${range.from}–${range.to}"
}

@Composable
private fun allLabel(count: Int): String? = if (count > 0) stringResource(R.string.video_search_all_of, count) else null

/** Zaznaczone i najczęstsze pozycje. Kolejność ustala się przy otwarciu okna (albo gdy uzbiera się dość pozycji), a potem najwyżej coś dochodzi. */
@Composable
private fun chipNames(chosen: List<String>, all: List<String>, size: Int, key: (String) -> String): List<String> {
    val base = remember(all.size >= size) { PickOrder.merge(emptyList(), chosen, all, key).take(maxOf(size, chosen.size)) }
    return (base + chosen).distinctBy(key).take(MAX_CHIPS)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { content() }

@Composable
private fun SheetNote(text: String, modifier: Modifier = Modifier) =
    Text(text, color = LocalClintColors.current.secondaryText, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 18.dp).then(modifier))
