package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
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
    val tints = partColors()
    val tint = tints.getValue(PartKind.TAG)
    val violet = tints.getValue(PartKind.STUDIO)
    val out = tints.getValue(PartKind.EXCLUDED)
    if (c.searching) {
        // Zapamiętane tagi zawężają listę już w trakcie szukania, więc muszą być widoczne.
        if (c.tagFilter.isNotEmpty() || c.tagExcluded.isNotEmpty()) TagsScroll {
            c.tagFilter.forEach { t -> Chip("$t  ×", true, tint) { c.toggleTag(t) } }
            c.tagExcluded.forEach { t -> ExcludedChip(t, out) { c.excludeTag(t) } }
        }
        return
    }
    val names = c.tagCounts.isNotEmpty() || c.tagFilter.isNotEmpty() || c.tagExcluded.isNotEmpty() || c.studioCounts.isNotEmpty() || c.studioFilter.isNotEmpty()
    val checking = c.tagProgress
    if (!names && checking == null && c.tagsLeft == 0) return
    Column {
        if (names) {
            TagsScroll {
                Chip(stringResource(R.string.video_search_names_tag) + " ▾", false) { c.tagDialog = true }
                val used = c.tagFilter.mapTo(HashSet()) { TagIndex.key(it) }
                c.studioFilter.forEach { s -> Chip("$s  ×", true, violet) { c.toggleStudio(s) } }
                c.tagFilter.forEach { t -> Chip(chosenLabel(t, c.tagCounts), true, tint) { c.toggleTag(t) } }
                c.tagExcluded.forEach { t -> ExcludedChip(t, out) { c.excludeTag(t) } }
                c.studioCounts.filter { s -> c.studioFilter.none { StudioNames.same(it, s.name) } }.take(ROW_STUDIOS).forEach { s -> Chip("${s.name} · ${s.count}", false, violet) { c.toggleStudio(s.name) } }
                c.tagCounts.filter { it.key !in used }.take(ROW_TAGS).forEach { t -> TagChip("${t.name} · ${t.count}", t.name, { c.toggleTag(t.name) }) { c.excludeTag(t.name) } }
            }
        }
        if (checking != null) ReadingLine(c, checking, Modifier.padding(start = 14.dp))
        else if (c.tagsLeft > 0) CheckMore(c, Modifier.padding(horizontal = 14.dp))
    }
}

@Composable
private fun TagsScroll(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content
)

/** Tag do wyboru: dotknięcie nazwy go wybiera, a małe „×” obok wyklucza. */
@Composable
private fun TagChip(text: String, name: String, onPick: () -> Unit, onExclude: () -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(50)
    val label = stringResource(R.string.video_search_tag_exclude, name)
    Row(Modifier.clip(shape).border(1.dp, colors.divider, shape), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = colors.onSurface, fontSize = 12.sp, maxLines = 1, modifier = Modifier.clickable(onClick = onPick).padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp))
        Text("×", color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.clickable(onClickLabel = label, onClick = onExclude).padding(start = 6.dp, end = 11.dp, top = 4.dp, bottom = 4.dp))
    }
}

/** Wykluczony tag; dotknięcie cofa wykluczenie. */
@Composable
private fun ExcludedChip(name: String, tint: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(name, color = tint, fontSize = 12.sp, maxLines = 1, textDecoration = TextDecoration.LineThrough,
        modifier = Modifier.clip(shape).border(1.dp, LocalClintColors.current.divider, shape).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp))
}

/** Wybrany tag z liczbą filmów, które go mają. */
private fun chosenLabel(name: String, counts: List<TagCount>): String {
    val key = TagIndex.key(name)
    return counts.firstOrNull { it.key == key }?.let { "$name · ${it.count}  ×" } ?: "$name  ×"
}

/** Trwające wczytywanie danych filmów: kółko, licznik i „×”, które je przerywa. */
@Composable
private fun ReadingLine(c: VideoSearchController, progress: Pair<Int, Int>, modifier: Modifier = Modifier) {
    val colors = LocalClintColors.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.primary)
        Text(stringResource(R.string.video_search_tags_progress, progress.first, progress.second), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
        Text("×", color = colors.onSurface, fontSize = 20.sp, modifier = Modifier.clip(RoundedCornerShape(50))
            .clickable(onClickLabel = stringResource(R.string.video_search_tags_stop)) { c.stopReading() }.padding(horizontal = 14.dp, vertical = 6.dp))
    }
}

@Composable
private fun CheckMore(c: VideoSearchController, modifier: Modifier = Modifier) {
    Text(stringResource(R.string.video_search_tags_check, c.tagsLeft), color = LocalClintColors.current.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clickable { c.readMoreFilms() }.then(modifier).padding(vertical = 10.dp))
}

/** Wszystkie wytwórnie i tagi z wyszukiwaniem; zaznaczenia działają od razu. Film musi mieć dowolny z tagów i dowolną z wytwórni. */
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
                Text(stringResource(R.string.video_search_tags_any), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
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
                    if (both && (c.tagFilter.isNotEmpty() || c.tagExcluded.isNotEmpty() || shown.isNotEmpty())) item(key = "tags") { GroupTitle(R.string.video_search_names_tag) }
                    items(c.tagFilter, key = { "+$it" }) { t -> TagLine("$t  ×", c.tagCounts.firstOrNull { it.key == TagIndex.key(t) }?.count, tint, true) { c.toggleTag(t) } }
                    items(c.tagExcluded, key = { "x$it" }) { t -> TagLine(t, null, tints.getValue(PartKind.EXCLUDED), false, struck = true) { c.excludeTag(t) } }
                    items(shown, key = { "t-" + it.key }) { t -> TagLine(t.name, t.count, colors.popupText, false, onExclude = { c.excludeTag(t.name) }) { c.toggleTag(t.name) } }
                    if (shown.isEmpty() && studios.isEmpty() && c.tagFilter.isEmpty() && c.tagExcluded.isEmpty() && c.studioFilter.isEmpty()) item { Text(stringResource(R.string.video_search_tags_none), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp)) }
                }
                val checking = c.tagProgress
                if (checking != null) ReadingLine(c, checking)
                else if (c.tagsLeft > 0) CheckMore(c)
            }
        },
        confirmButton = { TextButton(onClick = { c.tagDialog = false }) { Text(stringResource(R.string.video_search_ok), color = colors.primary) } },
        dismissButton = {
            if (c.tagFilter.isNotEmpty() || c.tagExcluded.isNotEmpty() || c.studioFilter.isNotEmpty()) TextButton(onClick = { c.clearTags() }) { Text(stringResource(R.string.video_search_filter_clear), color = colors.primary) }
        }
    )
}

@Composable
private fun GroupTitle(label: Int) {
    Text(stringResource(label), color = LocalClintColors.current.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
}

@Composable
private fun TagLine(name: String, count: Int?, color: Color, bold: Boolean, struck: Boolean = false, onExclude: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = if (onExclude == null) 11.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = color, fontSize = 15.sp, fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, textDecoration = if (struck) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), color = LocalClintColors.current.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
        if (onExclude != null) Text("×", color = LocalClintColors.current.secondaryText, fontSize = 17.sp,
            modifier = Modifier.clickable(onClickLabel = stringResource(R.string.video_search_tag_exclude, name), onClick = onExclude).padding(horizontal = 14.dp, vertical = 9.dp))
    }
}
