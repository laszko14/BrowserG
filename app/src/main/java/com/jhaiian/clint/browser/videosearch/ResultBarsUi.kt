package com.jhaiian.clint.browser.videosearch

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import java.util.Date

/** Wysokość górnego paska wyników; tyle samo ma pasek zaznaczania, więc lista się nie przesuwa. */
internal val RESULTS_BAR_HEIGHT = 58.dp

/** Góra ekranu wyników: strzałka i pole z etykietami w jednym wierszu. */
@Composable
internal fun ResultsTopBar(c: VideoSearchController, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(RESULTS_BAR_HEIGHT).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.video_search_back), tint = LocalClintColors.current.onSurface)
        }
        Box(Modifier.weight(1f)) { SearchedBar(c) }
    }
}

/** Liczba filmów i trzy przyciski: filtry, kolejność i strony. W trakcie szukania stoi tu postęp. */
@Composable
internal fun ResultsActions(c: VideoSearchController) {
    val colors = LocalClintColors.current
    if (c.searching) {
        val chosen = c.chosenSources().mapNotNull { c.progress[it.id] }
        val done = chosen.count { it.status != SourceStatus.WAITING && it.status != SourceStatus.LOADING }
        Row(Modifier.fillMaxWidth().clickable { c.openSites() }.height(45.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.video_search_searching_sites, done, chosen.size), color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(pluralStringResource(R.plurals.video_search_films, c.foundCount, c.foundCount), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Icon(Icons.Filled.ExpandMore, null, tint = colors.primary, modifier = Modifier.size(18.dp))
        }
        LinearProgressIndicator(progress = { if (chosen.isEmpty()) 0f else (done + 0.3f) / (chosen.size + 0.3f) }, color = colors.primary, trackColor = colors.divider,
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 5.dp).height(3.dp))
        return
    }
    val filters = c.activeFilters.size
    Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        val count = c.rows.size
        Text(if (filters > 0 || c.totalRows != count) stringResource(R.string.video_search_films_of, count, c.totalRows) else pluralStringResource(R.plurals.video_search_films, count, count),
            color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        // Przy dużym piśmie przyciski się przewijają, zamiast ucinać.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val label = stringResource(R.string.video_search_filter_title)
                ActionPill(if (filters > 0) "$label $filters" else label, strong = filters > 0, before = Icons.Filled.FilterList) { c.openFilters() }
                ActionPill(stringResource(sortShort(c.sort)), after = Icons.Filled.ExpandMore) { c.openSort() }
                val sites = c.chosenSources()
                val trouble = sites.any { c.progress[it.id]?.needsAttention == true }
                ActionPill(sites.singleOrNull()?.name ?: pluralStringResource(R.plurals.video_search_sites, sites.size, sites.size),
                    after = Icons.Filled.ExpandMore, warn = trouble) { c.openSites() }
            }
        }
    }
}

private fun sortShort(sort: ResultSort): Int = when (sort) {
    ResultSort.RELEVANCE -> R.string.video_search_sort_short_relevance
    ResultSort.DATE_DESC -> R.string.video_search_sort_newest
    ResultSort.DATE_ASC -> R.string.video_search_sort_oldest
    ResultSort.DURATION_DESC -> R.string.video_search_sort_short_longest
    ResultSort.DURATION_ASC -> R.string.video_search_sort_short_shortest
    ResultSort.SOURCES_DESC -> R.string.video_search_sort_short_sources
    ResultSort.SOURCE -> R.string.video_search_sort_short_site
}

/** Przycisk paska. [warn]: czerwona kropka, gdy któraś strona nie zadziałała. */
@Composable
private fun ActionPill(text: String, strong: Boolean = false, before: ImageVector? = null, after: ImageVector? = null, warn: Boolean = false, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val ink = if (strong) colors.onPrimary else colors.onSurface
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).background(if (strong) colors.primary else colors.surface).clickable(onClick = onClick).padding(start = 9.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (before != null) Icon(before, null, tint = ink, modifier = Modifier.size(17.dp))
        Text(text, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp))
        if (warn) Box(Modifier.size(8.dp).clip(CircleShape).background(colors.colorError))
        if (after != null) Icon(after, null, tint = ink, modifier = Modifier.size(16.dp))
    }
}

/** Włączone filtry; dotknięcie zdejmuje jeden, a „Wyczyść” wszystkie. */
@Composable
internal fun ActiveFilterChips(c: VideoSearchController) {
    val filters = c.activeFilters
    if (filters.isEmpty()) return
    val colors = LocalClintColors.current
    val tints = partColors()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            items(filters) { f ->
                val (text, tint) = when (f) {
                    is ActiveFilter.Studio -> f.name to tints.getValue(PartKind.STUDIO)
                    is ActiveFilter.Category -> f.name to tints.getValue(PartKind.CATEGORY)
                    is ActiveFilter.Tag -> f.name to tints.getValue(PartKind.TAG)
                    // Cudzysłów odróżnia słowo z opisu od tagu.
                    is ActiveFilter.Word -> "„${WordPick(f.stored).label}”" to tints.getValue(PartKind.TAG)
                    is ActiveFilter.HiddenTag -> f.name to null
                    is ActiveFilter.WithoutWords -> f.text to null
                    is ActiveFilter.Duration -> rangeLabel(f.from, f.to) to colors.primary
                    ActiveFilter.KnownDuration -> stringResource(R.string.video_search_only_known) to colors.primary
                    ActiveFilter.SeveralSites -> stringResource(R.string.video_search_only_several) to colors.primary
                }
                FilterChip(text, tint) { c.dropFilter(f) }
            }
        }
        Text(stringResource(R.string.video_search_clear_short), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clickable { c.clearFilters() }.padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 10.dp))
    }
}

/** [tint] null: filtr ukrywający, czyli tekst przekreślony. */
@Composable
private fun FilterChip(text: String, tint: Color?, onRemove: () -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(9.dp)
    val ink = tint ?: colors.secondaryText
    Row(
        Modifier.height(34.dp).clip(shape).background(if (tint == null) Color.Transparent else tint.copy(alpha = 0.16f)).border(1.dp, tint ?: colors.divider, shape)
            .clickable(onClickLabel = stringResource(R.string.video_search_chip_remove, text), onClick = onRemove).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text, color = ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (tint == null) TextDecoration.LineThrough else null, modifier = Modifier.widthIn(max = 180.dp))
        Icon(Icons.Filled.Close, null, tint = ink, modifier = Modifier.size(14.dp))
    }
}

/** Najwyżej jeden komunikat naraz, od najpilniejszego: nowe daty, trwające wczytywanie, wyniki z pamięci, niewczytane filmy. */
@Composable
internal fun ResultNote(c: VideoSearchController) {
    var closedFor by remember { mutableStateOf<Long?>(null) }
    val cached = c.cachedAt
    val reading = c.tagProgress
    when {
        c.datesWaiting > 0 -> NoteRow(stringResource(R.string.video_search_new_dates, c.datesWaiting)) { NoteAction(stringResource(R.string.video_search_arrange_dates)) { c.arrangeDates() } }
        reading != null -> NoteRow(stringResource(R.string.video_search_tags_progress, reading.first, reading.second), busy = true) { NoteClose(stringResource(R.string.video_search_tags_stop)) { c.stopReading() } }
        cached != null && closedFor != cached -> {
            val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(cached))
            NoteRow(stringResource(if (c.searching) R.string.video_search_cached_refreshing else R.string.video_search_cached, time)) {
                if (!c.searching) {
                    NoteAction(stringResource(R.string.video_search_refresh)) { c.refresh() }
                    NoteClose(stringResource(R.string.video_search_note_close)) { closedFor = cached }
                }
            }
        }
        !c.searching && c.tagsLeft > 0 -> NoteRow(null) { NoteAction(stringResource(R.string.video_search_tags_check, c.tagsLeft)) { c.readMoreFilms() } }
    }
}

@Composable
private fun NoteRow(text: String?, busy: Boolean = false, actions: @Composable RowScope.() -> Unit) {
    val colors = LocalClintColors.current
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp).height(40.dp).clip(RoundedCornerShape(10.dp)).background(colors.surface).padding(start = if (text == null) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) CircularProgressIndicator(Modifier.padding(end = 10.dp).size(14.dp), strokeWidth = 2.dp, color = colors.primary)
        if (text != null) Text(text, color = colors.secondaryText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
private fun NoteAction(text: String, onClick: () -> Unit) = Box(Modifier.fillMaxHeight().clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
    Text(text, color = LocalClintColors.current.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun NoteClose(label: String, onClick: () -> Unit) = IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
    Icon(Icons.Filled.Close, label, tint = LocalClintColors.current.secondaryText, modifier = Modifier.size(17.dp))
}
