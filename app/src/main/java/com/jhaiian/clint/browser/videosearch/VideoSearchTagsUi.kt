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

/** Tagi znalezionych filmów nad listą: dotknięcie zostawia na liście tylko pasujące. */
@Composable
internal fun ResultTagsRow(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val tint = partColors().getValue(PartKind.TAG)
    val checking = c.tagProgress
    if (c.searching || (c.tagCounts.isEmpty() && c.tagFilter.isEmpty() && checking == null && c.tagsLeft == 0)) return
    Column {
        if (c.tagCounts.isNotEmpty() || c.tagFilter.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(stringResource(R.string.video_search_names_tag) + " ▾", false) { c.tagDialog = true }
                val used = c.tagFilter.mapTo(HashSet()) { TagIndex.key(it) }
                c.tagFilter.forEach { t -> Chip("$t  ×", true, tint) { c.toggleTag(t) } }
                c.tagCounts.filter { it.key !in used }.take(ROW_TAGS).forEach { t -> Chip("${t.name} · ${t.count}", false, tint) { c.toggleTag(t.name) } }
            }
        }
        if (checking != null) Text(stringResource(R.string.video_search_tags_progress, checking.first, checking.second), color = colors.secondaryText, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        else if (c.tagsLeft > 0 && c.tagCounts.isEmpty()) CheckMore(c, Modifier.padding(horizontal = 14.dp))
    }
}

@Composable
private fun CheckMore(c: VideoSearchController, modifier: Modifier = Modifier) {
    Text(stringResource(R.string.video_search_tags_check, c.tagsLeft), color = LocalClintColors.current.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clickable { c.readMoreTags() }.then(modifier).padding(vertical = 10.dp))
}

/** Wszystkie tagi z wyszukiwaniem; zaznaczenia działają od razu, a film musi pasować do każdego z nich. */
@Composable
internal fun ResultTagsDialog(c: VideoSearchController) {
    if (!c.tagDialog) return
    val colors = LocalClintColors.current
    val tint = partColors().getValue(PartKind.TAG)
    var text by remember { mutableStateOf("") }
    val used = c.tagFilter.mapTo(HashSet()) { TagIndex.key(it) }
    val typed = VideoSearchMatcher.normalize(text)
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
                    items(c.tagFilter, key = { "+$it" }) { t -> TagLine("$t  ×", null, tint, true) { c.toggleTag(t) } }
                    items(shown, key = { it.key }) { t -> TagLine(t.name, t.count, colors.popupText, false) { c.toggleTag(t.name) } }
                    if (shown.isEmpty() && c.tagFilter.isEmpty()) item { Text(stringResource(R.string.video_search_tags_none), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp)) }
                }
                val checking = c.tagProgress
                if (checking != null) Text(stringResource(R.string.video_search_tags_progress, checking.first, checking.second), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                else if (c.tagsLeft > 0) CheckMore(c)
            }
        },
        confirmButton = { TextButton(onClick = { c.tagDialog = false }) { Text(stringResource(R.string.video_search_ok), color = colors.primary) } },
        dismissButton = {
            if (c.tagFilter.isNotEmpty()) TextButton(onClick = { c.clearTags() }) { Text(stringResource(R.string.video_search_filter_clear), color = colors.primary) }
        }
    )
}

@Composable
private fun TagLine(name: String, count: Int?, color: androidx.compose.ui.graphics.Color, bold: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = color, fontSize = 15.sp, fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), color = LocalClintColors.current.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
    }
}
