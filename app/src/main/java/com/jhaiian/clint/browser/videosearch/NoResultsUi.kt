package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Co jeszcze wpisać, gdy nic nie pasuje: te same etykiety bez jednej, od dołożonej na końcu. */
internal object WiderSearch {
    private const val MAX = 4

    fun options(chips: List<SearchChip>): List<List<SearchChip>> {
        val wanted = chips.filter { it.kind != PartKind.EXCLUDED }
        return if (wanted.size < 2) emptyList() else wanted.reversed().take(MAX).map { drop -> chips - drop }
    }
}

/** Nic nie znaleziono: szukanie bez jednej z etykiet, na pozostałych stronach i strony, które nie zadziałały. */
@Composable
internal fun NoResults(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val tints = partColors()
    val form = c.request.form
    val options = remember(form) { WiderSearch.options(SearchChips.restore(form)) }
    val all = c.sources.filter { it.enabled }
    val chosen = c.chosenSources()
    val failed = chosen.count { c.progress[it.id]?.needsAttention == true }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Search, null, tint = colors.secondaryText, modifier = Modifier.size(42.dp))
        Text(stringResource(if (options.isEmpty()) R.string.video_search_no_results else R.string.video_search_no_match), color = colors.onSurface, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp).semantics { heading() })
        if (options.isNotEmpty()) {
            Text(stringResource(R.string.video_search_try_without), color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { chips ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surface).clickable(role = Role.Button) { c.search(SearchChips.form(chips, form.any).toText()) }
                        .heightIn(min = 52.dp).padding(start = 12.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            chips.filter { it.kind != PartKind.EXCLUDED }.forEach { chip ->
                                val tint = tints.getValue(chip.kind)
                                Text(chip.name, color = tint, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(tint.copy(alpha = 0.16f)).padding(horizontal = 9.dp, vertical = 6.dp))
                            }
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurface, modifier = Modifier.padding(start = 6.dp).size(22.dp))
                    }
                }
            }
        }
        if (chosen.size < all.size) {
            Text(stringResource(R.string.video_search_searched_on, chosen.size, all.size), color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(top = 28.dp, bottom = 10.dp))
            SheetButton(stringResource(R.string.video_search_search_all, all.size), strong = false, modifier = Modifier.fillMaxWidth(), icon = Icons.Filled.Language) { c.selectSources(all.mapTo(HashSet()) { it.id }) }
        }
        if (failed > 0) TextButton(onClick = { c.openSites() }, modifier = Modifier.padding(top = 12.dp)) { Text(pluralStringResource(R.plurals.video_search_failed_sites, failed, failed), color = colors.colorError) }
    }
}
