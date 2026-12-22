package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

private const val ROW_TAGS = 15
private const val ROW_STUDIOS = 6

/** Wytwórnie i tagi znalezionych filmów nad listą: dotknięcie zostawia na liście tylko pasujące. */
@Composable
internal fun ResultTagsRow(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val tints = partColors()
    val tint = tints.getValue(PartKind.TAG)
    val violet = tints.getValue(PartKind.STUDIO)
    val names = c.tagCounts.isNotEmpty() || c.tagFilter.isNotEmpty() || c.studioCounts.isNotEmpty() || c.studioFilter.isNotEmpty()
    val checking = c.tagProgress
    if (c.searching || (!names && checking == null && c.tagsLeft == 0)) return
    Column {
        if (names) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(stringResource(R.string.video_search_names_tag) + " ▾", false) { c.tagDialog = true }
                val used = c.tagFilter.mapTo(HashSet()) { TagIndex.key(it) }
                c.studioFilter.forEach { s -> Chip("$s  ×", true, violet) { c.toggleStudio(s) } }
                c.tagFilter.forEach { t -> Chip("$t  ×", true, tint) { c.toggleTag(t) } }
                c.studioCounts.filter { s -> c.studioFilter.none { StudioNames.same(it, s.name) } }.take(ROW_STUDIOS).forEach { s -> Chip("${s.name} · ${s.count}", false, violet) { c.toggleStudio(s.name) } }
                c.tagCounts.filter { it.key !in used }.take(ROW_TAGS).forEach { t -> Chip("${t.name} · ${t.count}", false, tint) { c.toggleTag(t.name) } }
            }
        }
        if (checking != null) Text(stringResource(R.string.video_search_tags_progress, checking.first, checking.second), color = colors.secondaryText, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        else if (c.tagsLeft > 0 && !names) CheckMore(c, Modifier.padding(horizontal = 14.dp))
    }
}

@Composable
private fun CheckMore(c: VideoSearchController, modifier: Modifier = Modifier) {
    Text(stringResource(R.string.video_search_tags_check, c.tagsLeft), color = LocalClintColors.current.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clickable { c.readMoreFilms() }.then(modifier).padding(vertical = 10.dp))
}

/** Wszystkie wytwórnie i tagi z wyszukiwaniem; zaznaczenia działają od razu. Film musi mieć każdy tag i dowolną z wytwórni. */
@Composable
internal fun ResultTagsDialog(c: VideoSearchController) {
    if (!c.tagDialog) return
    val colors = LocalClintColors.current
    val tints = partColors()
    val tint = tints.getValue(PartKind.TAG)
    val violet = tints.getValue(PartKind.STUDIO)
    var text by remember { mutableStateOf("") }
    val used = c.tagFilter.mapTo(HashSet()) { TagIndex.key(it) }
    val typed = VideoSearchMatcher.normalize(text)
    val studios = c.studioCounts.filter { s -> c.studioFilter.none { StudioNames.same(it, s.name) } && (typed.isEmpty() || typed in VideoSearchMatcher.normalize(s.name)) }
    val both = c.studioCounts.isNotEmpty() || c.studioFilter.isNotEmpty()
    val shown = c.tagCounts.filter { it.key !in used && (typed.isEmpty() || typed in VideoSearchMatcher.normalize(it.name)) }
    AlertDialog(
        onDismissRequest = { c.tagDialog = false },
        containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.video_search_tags_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.video_search_tags_search), fontSize = 12.sp) },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = colors.popupText, unfocusedTextColor = colors.popupText, cursorColor = colors.primary,
                        focusedBorderColor = colors.primary, unfocusedBorderColor = colors.divider, focusedLabelColor = colors.primary, unfocusedLabelColor = colors.secondaryText)
                )
                LazyColumn(Modifier.heightIn(max = 340.dp).padding(top = 6.dp)) {
                    if (c.studioFilter.isNotEmpty() || studios.isNotEmpty()) {
                        item(key = "studios") { GroupTitle(R.string.video_search_names_studio) }
                        items(c.studioFilter, key = { "s+$it" }) { s -> TagLine("$s  ×", null, violet, true) { c.toggleStudio(s) } }
                        items(studios, key = { "s-" + it.name }) { s -> TagLine(s.name, s.count, violet, false) { c.toggleStudio(s.name) } }
                    }
                    if (both && (c.tagFilter.isNotEmpty() || shown.isNotEmpty())) item(key = "tags") { GroupTitle(R.string.video_search_names_tag) }
                    items(c.tagFilter, key = { "+$it" }) { t -> TagLine("$t  ×", null, tint, true) { c.toggleTag(t) } }
                    items(shown, key = { "t-" + it.key }) { t -> TagLine(t.name, t.count, colors.popupText, false) { c.toggleTag(t.name) } }
                    if (shown.isEmpty() && studios.isEmpty() && c.tagFilter.isEmpty() && c.studioFilter.isEmpty()) item { Text(stringResource(R.string.video_search_tags_none), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp)) }
                }
                val checking = c.tagProgress
                if (checking != null) Text(stringResource(R.string.video_search_tags_progress, checking.first, checking.second), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                else if (c.tagsLeft > 0) CheckMore(c)
            }
        },
        confirmButton = { TextButton(onClick = { c.tagDialog = false }) { Text(stringResource(R.string.video_search_ok), color = colors.primary) } },
        dismissButton = {
            if (c.tagFilter.isNotEmpty() || c.studioFilter.isNotEmpty()) TextButton(onClick = { c.clearTags() }) { Text(stringResource(R.string.video_search_filter_clear), color = colors.primary) }
        }
    )
}

@Composable
private fun GroupTitle(label: Int) {
    Text(stringResource(label), color = LocalClintColors.current.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
}

@Composable
private fun TagLine(name: String, count: Int?, color: androidx.compose.ui.graphics.Color, bold: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = color, fontSize = 15.sp, fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), color = LocalClintColors.current.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
    }
}
