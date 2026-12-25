package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Okno filtrów gotowej listy. Zmiany działają po „OK”; „Wyczyść” przywraca pełną listę. */
@Composable
internal fun ResultFilterDialog(c: VideoSearchController) {
    if (!c.filterDialog) return
    val colors = LocalClintColors.current
    val filter = c.filter
    var from by remember { mutableStateOf(minutesText(filter.minSec)) }
    var to by remember { mutableStateOf(minutesText(filter.maxSec)) }
    var excluded by remember { mutableStateOf(filter.excluded) }
    var onlyKnown by remember { mutableStateOf(filter.onlyKnownDuration) }
    var several by remember { mutableStateOf(filter.severalSites) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = colors.popupText, unfocusedTextColor = colors.popupText, cursorColor = colors.primary,
        focusedBorderColor = colors.primary, unfocusedBorderColor = colors.divider,
        focusedLabelColor = colors.primary, unfocusedLabelColor = colors.secondaryText
    )
    AlertDialog(
        onDismissRequest = { c.filterDialog = false },
        containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.video_search_filter_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(from, R.string.video_search_filter_from) { v: String -> from = v },
                        Triple(to, R.string.video_search_filter_to) { v: String -> to = v }
                    ).forEach { (value, label, set) ->
                        OutlinedTextField(
                            value = value, onValueChange = { v -> set(v.filter { it.isDigit() }.take(4)) }, singleLine = true, colors = fieldColors,
                            label = { Text(stringResource(label), fontSize = 12.sp, maxLines = 1) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                        )
                    }
                }
                Toggle(R.string.video_search_filter_known, onlyKnown) { onlyKnown = it }
                OutlinedTextField(
                    value = excluded, onValueChange = { excluded = it.take(200) }, singleLine = true, colors = fieldColors,
                    label = { Text(stringResource(R.string.video_search_filter_without), fontSize = 12.sp, maxLines = 1) }, modifier = Modifier.fillMaxWidth()
                )
                if (c.mergeConfig.enabled) Toggle(R.string.video_search_filter_several, several) { several = it }
                Text(stringResource(R.string.video_search_filter_help), color = colors.secondaryText, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val (min, max) = ViewFilter.minutes(from, to)
                c.applyFilter(ViewFilter(min, max, excluded.trim(), onlyKnown, several))
                c.filterDialog = false
            }) { Text(stringResource(R.string.video_search_ok), color = colors.primary) }
        },
        dismissButton = {
            TextButton(onClick = { c.applyFilter(ViewFilter()); c.filterDialog = false }) {
                Text(stringResource(R.string.video_search_filter_clear), color = colors.primary)
            }
        }
    )
}

private fun minutesText(sec: Int) = if (sec > 0) (sec / 60).toString() else ""

@Composable
private fun Toggle(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), color = colors.popupText, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Linia pod licznikiem, gdy coś jest ukryte: „Pokazane 12 z 42” i przycisk przywracający całość. */
@Composable
internal fun FilterSummary(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val active = c.filter.active || c.tagFilter.isNotEmpty() || c.tagExcluded.isNotEmpty() || c.wordFilter.isNotEmpty()
    if (c.totalRows == c.rows.size && !active) return
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.video_search_filter_summary, c.rows.size, c.totalRows, c.totalRows - c.rows.size),
            color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        if (active) {
            Text(stringResource(R.string.video_search_filter_clear), color = colors.primary, fontSize = 12.sp,
                modifier = Modifier.clickable { c.clearTags(); c.applyFilter(ViewFilter()) }.padding(horizontal = 8.dp, vertical = 6.dp))
        }
    }
}
