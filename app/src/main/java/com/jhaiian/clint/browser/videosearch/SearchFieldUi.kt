package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

private fun kindLabel(kind: PartKind): Int = when (kind) {
    PartKind.PERSON -> R.string.video_search_kind_person
    PartKind.TAG -> R.string.video_search_kind_tag
    PartKind.STUDIO -> R.string.video_search_kind_studio
    PartKind.TITLE, PartKind.EXCLUDED -> R.string.video_search_kind_title
}

/** Pole podczas wpisywania: najpierw wybór rodzaju, potem etykiety i tekst w kolorze tego rodzaju. */
@Composable
internal fun SearchEditor(c: VideoSearchController, onSubmit: () -> Unit) {
    val colors = LocalClintColors.current
    val tints = partColors()
    val kind = c.kind
    Text(stringResource(if (kind == null) R.string.video_search_question_all else R.string.video_search_question), color = colors.secondaryText, fontSize = 13.sp,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 6.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PartKind.FILTERS.forEach { k -> KindButton(stringResource(kindLabel(k)), tints.getValue(k), k == kind) { c.chooseKind(k) } }
    }
    val tint = kind?.let { tints.getValue(it) } ?: colors.primary
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scroll = rememberScrollState()
    LaunchedEffect(c.editing) { if (c.editing) runCatching { requester.requestFocus() } }
    // Przy dłuższym szukaniu widać koniec, czyli wpisywany tekst.
    LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { if (it != Int.MAX_VALUE) scroll.scrollTo(it) } }
    SearchPill(tint, scroll, onTap = { runCatching { requester.requestFocus() }; keyboard?.show() }, action = {
        RoundAction(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.video_search_button), onSubmit)
    }) {
        c.chips.forEach { ChipLabel(c, it, tints.getValue(it.kind)) }
        Box(Modifier.padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
            if (c.query.isEmpty()) Text(stringResource(when (kind) {
                PartKind.PERSON -> R.string.video_search_hint_person
                PartKind.TITLE -> R.string.video_search_hint_title
                PartKind.TAG -> R.string.video_search_hint_tag
                PartKind.STUDIO -> R.string.video_search_hint_studio
                PartKind.EXCLUDED, null -> R.string.video_search_hint
            }), color = colors.secondaryText, fontSize = 16.sp, maxLines = 1)
            BasicTextField(
                value = c.typed, onValueChange = c::edit, singleLine = true,
                textStyle = TextStyle(color = if (kind == null) colors.onSurface else tint, fontSize = 16.sp), cursorBrush = SolidColor(tint),
                modifier = Modifier.widthIn(min = 72.dp).focusRequester(requester).onPreviewKeyEvent { e ->
                    // Cofanie w pustym polu usuwa ostatnią etykietę.
                    val last = c.chips.lastOrNull()
                    if (e.key == Key.Backspace && e.type == KeyEventType.KeyDown && c.query.isEmpty() && last != null) { c.removeChip(last); true } else false
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() })
            )
        }
    }
    if (c.chips.count { it.kind == PartKind.PERSON } > 1) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(R.string.video_search_people_all), !c.anyPerson) { c.anyPerson = false }
            Chip(stringResource(R.string.video_search_people_any), c.anyPerson) { c.anyPerson = true }
        }
    }
}

/** Pole po wyszukaniu: same etykiety, a „+” (albo dotknięcie pola) wraca do pisania. */
@Composable
internal fun SearchedBar(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val tints = partColors()
    SearchPill(colors.divider, rememberScrollState(), onTap = { c.startEditing() }, action = {
        if (c.searching) RoundAction(Icons.Filled.Stop, stringResource(R.string.video_search_stop)) { c.stop() }
        else IconButton(onClick = { c.startAdding() }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.Add, stringResource(R.string.video_search_chip_add), tint = colors.primary, modifier = Modifier.size(24.dp))
        }
    }) {
        c.chips.forEach { ChipLabel(c, it, tints.getValue(it.kind)) }
        if (c.chips.isEmpty()) Text(c.query, color = colors.onSurface, fontSize = 16.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
}

/** Podpowiedzi pod polem, w kolorze rodzaju. */
@Composable
internal fun HintList(kind: PartKind?, hints: List<SearchChip>, found: List<TagCount>, onPick: (SearchChip) -> Unit, onPickFound: (TagCount) -> Unit) {
    val colors = LocalClintColors.current
    val tint = partColors().getValue(hints.firstOrNull()?.kind ?: kind ?: PartKind.TAG)
    val studio = (hints.firstOrNull()?.kind ?: kind) == PartKind.STUDIO
    LazyColumn(Modifier.fillMaxSize()) {
        fun title(label: Int) = item(key = "title-$label") {
            Text(stringResource(label), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp))
        }
        if (found.isNotEmpty()) {
            title(if (studio) R.string.video_search_studios_found else R.string.video_search_tags_found)
            items(found, key = { "found-" + it.name }) { t -> HintRow(t.name, tint, t.count) { onPickFound(t) } }
        }
        if (hints.isNotEmpty()) {
            title(if (hints[0].kind == PartKind.PERSON) R.string.video_search_names_person else if (studio) (if (found.isEmpty()) R.string.video_search_names_studio else R.string.video_search_studios_other) else if (found.isEmpty()) R.string.video_search_names_tag else R.string.video_search_tags_other)
            items(hints, key = { it.name }) { h -> HintRow(h.name, tint, null) { onPick(h) } }
        }
    }
}

@Composable
private fun HintRow(name: String, tint: Color, count: Int?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(46.dp).clickable(onClick = onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(tint))
        Text(name, color = tint, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 12.dp))
        if (count != null) Text(count.toString(), color = LocalClintColors.current.secondaryText, fontSize = 13.sp)
    }
}

@Composable
private fun RowScope.KindButton(text: String, tint: Color, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.weight(1f).height(44.dp).clip(shape).background(if (selected) tint.copy(alpha = 0.16f) else LocalClintColors.current.surface)
            .border(2.dp, if (selected) tint else Color.Transparent, shape).selectable(selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, color = tint, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp)) }
}

@Composable
private fun SearchPill(border: Color, scroll: ScrollState, onTap: () -> Unit, action: @Composable () -> Unit, content: @Composable RowScope.() -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp).height(48.dp).clip(shape)
            .background(colors.surface).border(1.dp, border, shape).padding(start = 10.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onTap), contentAlignment = Alignment.CenterStart) {
            Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
        }
        Box(Modifier.padding(start = 6.dp)) { action() }
    }
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    IconButton(onClick = onClick, modifier = Modifier.size(38.dp).clip(CircleShape).background(colors.primary)) {
        Icon(icon, label, tint = colors.onPrimary, modifier = Modifier.size(20.dp))
    }
}

/** Etykieta: „×” ją usuwa, a dotknięcie nazwy pozwala zmienić rodzaj albo poprawić tekst. */
@Composable
private fun ChipLabel(c: VideoSearchController, chip: SearchChip, tint: Color) {
    val colors = LocalClintColors.current
    var menu by remember(chip) { mutableStateOf(false) }
    val excluded = chip.kind == PartKind.EXCLUDED
    Box {
        Row(Modifier.height(34.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha = 0.16f)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.fillMaxHeight().clickable { menu = true }.padding(start = 9.dp, end = 3.dp), contentAlignment = Alignment.Center) {
                Text(chip.name, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (excluded) TextDecoration.LineThrough else null, modifier = Modifier.widthIn(max = 200.dp))
            }
            Box(Modifier.fillMaxHeight().clickable { c.removeChip(chip) }.padding(start = 4.dp, end = 8.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Close, stringResource(R.string.video_search_chip_remove, chip.name), tint = tint, modifier = Modifier.size(15.dp))
            }
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = colors.popupBackground) {
            if (!excluded) {
                val tints = partColors()
                PartKind.FILTERS.forEach { k ->
                    DropdownMenuItem(
                        text = { Text(stringResource(kindLabel(k)), color = tints.getValue(k), fontSize = 15.sp) }, onClick = { menu = false; c.changeKind(chip, k) },
                        trailingIcon = if (k == chip.kind) ({ Icon(Icons.Filled.Check, null, tint = tint, modifier = Modifier.size(18.dp)) }) else null
                    )
                }
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.video_search_chip_edit), color = colors.popupText, fontSize = 15.sp) }, onClick = { menu = false; c.editChip(chip) })
        }
    }
}
