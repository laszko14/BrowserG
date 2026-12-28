package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
    PartKind.CATEGORY -> R.string.video_search_kind_category
    PartKind.TITLE, PartKind.EXCLUDED -> R.string.video_search_kind_title
}

/** Pole podczas wpisywania: najpierw wybór rodzaju, potem etykiety i tekst w kolorze tego rodzaju. */
@Composable
internal fun SearchEditor(c: VideoSearchController, onSubmit: () -> Unit) {
    val colors = LocalClintColors.current
    val tints = partColors()
    val kind = c.kind
    KindButtons(c, tints)
    val tint = kind?.let { tints.getValue(it) } ?: colors.primary
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scroll = rememberScrollState()
    LaunchedEffect(c.editing) { if (c.editing) runCatching { requester.requestFocus() } }
    // Przy dłuższym szukaniu widać koniec, czyli wpisywany tekst.
    LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { if (it != Int.MAX_VALUE) scroll.scrollTo(it) } }
    val empty = c.query.isEmpty() && c.chips.isEmpty()
    val write = { runCatching { requester.requestFocus() }; keyboard?.show(); Unit }
    SearchPill(if (empty && kind == null) colors.divider else tint, scroll, onTap = write, action = {
        if (empty) IconButton(onClick = write, modifier = Modifier.size(38.dp)) { Icon(Icons.Filled.Search, stringResource(R.string.video_search_button), tint = colors.iconTint, modifier = Modifier.size(23.dp)) }
        else RoundAction(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.video_search_button), onSubmit)
    }) {
        c.chips.forEach { ChipLabel(c, it, tints.getValue(it.kind)) }
        Box(Modifier.padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
            // Po etykiecie tego samego rodzaju podpowiedź tylko by ją zasłaniała.
            if (c.query.isEmpty() && c.chips.lastOrNull()?.kind != kind) Text(stringResource(when (kind) {
                PartKind.PERSON -> R.string.video_search_hint_person
                PartKind.TITLE -> R.string.video_search_hint_title
                PartKind.TAG -> R.string.video_search_hint_tag
                PartKind.STUDIO -> R.string.video_search_hint_studio
                PartKind.CATEGORY -> R.string.video_search_hint_category
                PartKind.EXCLUDED, null -> R.string.video_search_hint_any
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
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.video_search_people_title), color = colors.secondaryText, fontSize = 13.5.sp, modifier = Modifier.weight(1f).padding(end = 10.dp))
            SheetSegments(listOf(false to stringResource(R.string.video_search_people_each), true to stringResource(R.string.video_search_people_some)), c.anyPerson, Modifier.weight(1.1f), colors.surface) { c.anyPerson = it }
        }
    }
}

/** Pole po wyszukaniu: same etykiety, a „+” (albo dotknięcie pola) wraca do pisania. */
@Composable
internal fun SearchedBar(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val tints = partColors()
    SearchPill(Color.Transparent, rememberScrollState(), Modifier, onTap = { c.startEditing() }, action = {
        if (c.searching) RoundAction(Icons.Filled.Stop, stringResource(R.string.video_search_stop)) { c.stop() }
        else IconButton(onClick = { c.startAdding() }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.Add, stringResource(R.string.video_search_chip_add), tint = colors.primary, modifier = Modifier.size(24.dp))
        }
    }) {
        c.chips.forEach { ChipLabel(c, it, tints.getValue(it.kind)) }
        if (c.chips.isEmpty()) Text(c.query, color = colors.onSurface, fontSize = 16.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
}

/** Rodzaje, które mają sens na wybranych stronach. Przyciski mają szerokość napisu, a gdy się nie mieszczą, rząd się przewija do wybranego. */
@Composable
private fun KindButtons(c: VideoSearchController, tints: Map<PartKind, Color>) {
    val kinds = c.kinds
    val list = rememberLazyListState()
    LaunchedEffect(c.kind, kinds) {
        val at = kinds.indexOf(c.kind)
        if (at >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == at && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset - list.layoutInfo.afterContentPadding }) list.animateScrollToItem(at)
    }
    LazyRow(Modifier.fillMaxWidth().padding(top = 4.dp), state = list, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(kinds, key = { it.name }) { k -> KindButton(stringResource(kindLabel(k)), tints.getValue(k), k == c.kind, if (c.uncheckedKind(k)) stringResource(R.string.video_search_kind_unchecked) else null) { c.chooseKind(k) } }
    }
}

/** [note]: mały dopisek pod nazwą. */
@Composable
private fun KindButton(text: String, tint: Color, selected: Boolean, note: String?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.height(44.dp).widthIn(min = 64.dp).clip(shape).background(if (selected) tint.copy(alpha = 0.16f) else LocalClintColors.current.surface)
            .border(2.dp, if (selected) tint else Color.Transparent, shape).selectable(selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Text(text, color = tint, fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(horizontal = 11.dp))
        if (note != null) Text(note, color = LocalClintColors.current.secondaryText, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

@Composable
private fun SearchPill(border: Color, scroll: ScrollState, modifier: Modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp), onTap: () -> Unit, action: @Composable () -> Unit, content: @Composable RowScope.() -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier.fillMaxWidth().height(48.dp).clip(shape)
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
    // Nie IconButton: jego najmniejszy obszar dotyku rozpychał kółko na całą wysokość pola.
    Box(Modifier.size(38.dp).clip(CircleShape).background(colors.primary).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = colors.onPrimary, modifier = Modifier.size(20.dp))
    }
}

/** Etykieta: „×” ją usuwa, a dotknięcie nazwy pozwala zmienić rodzaj albo poprawić tekst. */
@Composable
private fun ChipLabel(c: VideoSearchController, chip: SearchChip, color: Color) {
    val colors = LocalClintColors.current
    var menu by remember(chip) { mutableStateOf(false) }
    val excluded = chip.kind == PartKind.EXCLUDED
    // Wybrane strony nie znają tego rodzaju: etykieta zostaje, ale szukanie jej nie używa.
    val unused = c.unused(chip)
    val tint = if (unused) colors.secondaryText else color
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
            if (unused) Text(stringResource(R.string.video_search_chip_unused), color = colors.secondaryText, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 12.dp, vertical = 6.dp))
            if (!excluded) {
                Text(stringResource(R.string.video_search_chip_is, chip.name), color = colors.secondaryText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 12.dp, vertical = 6.dp))
                val tints = partColors()
                PartKind.FILTERS.forEach { k ->
                    DropdownMenuItem(
                        text = { Text(stringResource(kindLabel(k)), color = tints.getValue(k), fontSize = 15.sp) }, onClick = { menu = false; c.changeKind(chip, k) },
                        trailingIcon = if (k == chip.kind) ({ Icon(Icons.Filled.Check, null, tint = tint, modifier = Modifier.size(18.dp)) }) else null
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.divider)
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.video_search_chip_edit), color = colors.popupText, fontSize = 15.sp) }, onClick = { menu = false; c.editChip(chip) },
                trailingIcon = { Icon(Icons.Filled.Edit, null, tint = colors.secondaryText, modifier = Modifier.size(17.dp)) })
            DropdownMenuItem(text = { Text(stringResource(R.string.video_search_chip_delete), color = colors.popupText, fontSize = 15.sp) }, onClick = { menu = false; c.removeChip(chip) },
                trailingIcon = { Icon(Icons.Filled.Close, null, tint = colors.secondaryText, modifier = Modifier.size(17.dp)) })
        }
    }
}
