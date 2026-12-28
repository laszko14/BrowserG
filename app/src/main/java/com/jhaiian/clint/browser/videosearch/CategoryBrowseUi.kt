package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Kategorie, tagi, wytwórnie albo osoby ze spisu wybranej strony, z liczbą filmów, jeśli strona ją podaje. */
internal fun LazyListScope.siteList(c: VideoSearchController, site: SearchSource?, listed: List<TagCount>, typed: String, tint: Color) {
    val section = c.kind?.section ?: return
    if (listed.isNotEmpty()) {
        item(key = "site") {
            SheetSection(when {
                site == null -> stringResource(R.string.video_search_list_sites)
                section == SectionKind.CATEGORY -> stringResource(R.string.video_search_list_categories, site.name, listed.size)
                else -> stringResource(R.string.video_search_list_popular, site.name)
            })
        }
        items(listed, key = { "site-" + it.key }) { t -> HintRow(t.name, typed, tint, t.count.takeIf { it > 0 }) { c.pickListed(t.name) } }
    }
    // Kategorii nie ma skąd podpowiedzieć bez spisu, więc tylko przy nich widać, co się z nim dzieje.
    if (site == null || section != SectionKind.CATEGORY || listed.isNotEmpty() || typed.isNotEmpty()) return
    if (c.options.reading == site.id) item(key = "site-reading") { ListReading() }
    else if (site.id in c.options.failed) item(key = "site-failed") {
        SheetSection(stringResource(R.string.video_search_list_failed), stringResource(R.string.video_search_retry)) { c.readCatalog(again = true) }
    }
}

@Composable
private fun ListReading() = Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalClintColors.current.primary)
    Text(stringResource(R.string.video_search_list_reading), color = LocalClintColors.current.secondaryText, fontSize = 14.sp)
}

/** Ile filmów kategorii jest już na liście i czego dotyczą kolejność oraz filtry. */
@Composable
internal fun BrowseNote(c: VideoSearchController) {
    if (!c.browsing || c.foundCount == 0) return
    val colors = LocalClintColors.current
    val size = c.categorySize
    val loaded = c.shownCount
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 6.dp)) {
        Text(if (size >= loaded) stringResource(R.string.video_search_browse_of, loaded, size) else stringResource(R.string.video_search_browse_loaded, loaded), color = colors.onSurface, fontSize = 13.5.sp)
        if (c.moreAvailable && (c.sort != ResultSort.RELEVANCE || c.activeFilters.isNotEmpty())) Text(stringResource(R.string.video_search_browse_filters), color = colors.secondaryText, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

/** Trwa dociąganie następnej strony kategorii. */
@Composable
internal fun BrowseLoading() = Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = LocalClintColors.current.primary)
}

/** Dociąga następną stronę kategorii, zanim lista się skończy. */
@Composable
internal fun BrowseOnScroll(c: VideoSearchController) {
    if (!c.browsing) return
    val list = c.listState
    LaunchedEffect(list, c.rows.size, c.moreAvailable, c.searching) {
        snapshotFlow { list.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - AHEAD } }.collect { near -> if (near) c.loadMoreOnScroll() }
    }
}

/** Tyle pozycji przed końcem listy rusza dociąganie. */
private const val AHEAD = 10
