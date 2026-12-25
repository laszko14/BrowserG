package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Pasek nad ekranem ustawień, taki sam jak w wyszukiwarce. */
@Composable
internal fun SettingsBar(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().height(RESULTS_BAR_HEIGHT).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.video_search_back), tint = colors.onSurface) }
        Text(title, color = colors.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 6.dp).semantics { heading() })
        trailing()
    }
}

/** Ekran ustawień: pasek i przewijana treść. */
@Composable
internal fun SettingsScreen(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(LocalClintColors.current.background)) {
        SettingsBar(title, onBack, trailing)
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), content = content)
    }
}

@Composable
internal fun SettingsGroup(title: String) =
    Text(title, color = LocalClintColors.current.secondaryText, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 4.dp).semantics { heading() })

@Composable
internal fun SettingsDivider() = HorizontalDivider(Modifier.padding(vertical = 8.dp), color = LocalClintColors.current.divider)

/** Nazwa i opis w wierszu; [warn] zmienia kolor opisu, [danger] nazwy. */
@Composable
internal fun SettingText(title: String, summary: String?, modifier: Modifier = Modifier, warn: Boolean = false, danger: Boolean = false, lines: Int = Int.MAX_VALUE) {
    val colors = LocalClintColors.current
    Column(modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = if (danger) colors.colorError else colors.onSurface, fontSize = 16.sp, lineHeight = 21.sp, maxLines = if (lines == 1) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        if (summary != null) Text(summary, color = if (warn) colors.colorError else colors.secondaryText, fontSize = 13.5.sp, lineHeight = 18.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

/** Wiersz do dotknięcia. */
@Composable
internal fun SettingLine(title: String, summary: String? = null, icon: ImageVector? = null, trailing: ImageVector? = null, danger: Boolean = false, lines: Int = Int.MAX_VALUE, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        if (icon != null) Icon(icon, null, tint = colors.primary, modifier = Modifier.size(24.dp))
        SettingText(title, summary, Modifier.weight(1f), danger = danger, lines = lines)
        if (trailing != null) Icon(trailing, null, tint = colors.secondaryText, modifier = Modifier.size(22.dp))
    }
}

/** Wiersz, który prowadzi na następny ekran albo otwiera okno. */
@Composable
internal fun SettingLink(title: String, summary: String?, icon: ImageVector? = null, onClick: () -> Unit) = SettingLine(title, summary, icon, Icons.AutoMirrored.Filled.KeyboardArrowRight, onClick = onClick)

/** Wiersz z wartością do zmiany w oknie. */
@Composable
internal fun SettingEdit(title: String, value: String, onClick: () -> Unit) = SettingLine(title, value, trailing = Icons.Filled.Edit, lines = 2, onClick = onClick)

@Composable
internal fun SettingSwitch(title: String, summary: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 54.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingText(title, summary, Modifier.weight(1f).padding(end = 14.dp))
        Switch(checked = on, onCheckedChange = null)
    }
}

/** Wybór jednej z kilku możliwości pod nazwą i opisem. */
@Composable
internal fun <T> SettingSegments(title: String, summary: String?, options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    SettingText(title, summary, Modifier.fillMaxWidth().padding(horizontal = 18.dp))
    SheetSegments(options, current, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp), back = LocalClintColors.current.surface, onPick = onPick)
}

/** Liczba z przyciskami „mniej” i „więcej”; [onType] pozwala wpisać ją ręcznie. Przycisk bez działania jest przygaszony. */
@Composable
internal fun SettingStepper(title: String, summary: String, value: String, onLess: (() -> Unit)?, onMore: (() -> Unit)?, onType: (() -> Unit)? = null) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingText(title, summary, Modifier.weight(1f).padding(end = 8.dp))
        StepButton(Icons.Filled.Remove, stringResource(R.string.video_search_less) + ": " + title, onLess)
        Text(value, color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2,
            modifier = Modifier.widthIn(min = 34.dp, max = 72.dp).clip(RoundedCornerShape(8.dp)).then(if (onType != null) Modifier.clickable(role = Role.Button, onClick = onType) else Modifier).padding(horizontal = 4.dp, vertical = 8.dp))
        StepButton(Icons.Filled.Add, stringResource(R.string.video_search_more) + ": " + title, onMore)
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, onClick: (() -> Unit)?) {
    IconButton(onClick = onClick ?: {}, enabled = onClick != null, modifier = Modifier.size(44.dp).alpha(if (onClick != null) 1f else 0.35f)) { Icon(icon, label, tint = LocalClintColors.current.primary, modifier = Modifier.size(22.dp)) }
}

/** Jedna z możliwości na liście; [note] po prawej. */
@Composable
internal fun ChoiceLine(text: String, on: Boolean, note: String? = null, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(on, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = colors.primary, unselectedColor = colors.secondaryText))
        Text(text, color = colors.onSurface, fontSize = 15.5.sp, modifier = Modifier.padding(start = 14.dp).weight(1f))
        if (note != null) Text(note, color = colors.secondaryText, fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp).widthIn(max = 170.dp))
    }
}

/** Wybór z dłuższej listy; dotknięcie wybiera i zamyka. */
@Composable
internal fun <T> ChoiceSheet(title: String, options: List<Pair<T, String>>, current: T, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    SearchSheet(title, onDismiss) { close ->
        options.forEach { (value, label) -> ChoiceLine(label, value == current) { onPick(value); close(onDismiss) } }
        Box(Modifier.height(14.dp))
    }
}

/** Okno z pytaniem przed czymś, czego nie da się cofnąć. */
@Composable
internal fun ConfirmSheet(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = LocalClintColors.current
    SearchSheet(title, onDismiss, footer = { close ->
        SheetButton(stringResource(R.string.action_cancel), strong = false, modifier = Modifier.weight(1f)) { close(onDismiss) }
        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(13.dp)).border(1.dp, colors.colorError, RoundedCornerShape(13.dp))
            .clickable(role = Role.Button) { close { onDismiss(); onConfirm() } }.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(action, color = colors.colorError, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        }
    }) { Text(text, color = colors.secondaryText, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) }
}

/** Pole tekstowe z ramką; adresy mogą zająć kilka linii. [label] czyta czytnik ekranu. */
@Composable
internal fun EditBox(value: String, hint: String, label: String, modifier: Modifier = Modifier, wrong: Boolean = false, enabled: Boolean = true, keyboard: KeyboardType = KeyboardType.Text, lines: Int = 1, onChange: (String) -> Unit) {
    val colors = LocalClintColors.current
    val focus = LocalFocusManager.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(13.dp)
    BasicTextField(
        value = value, onValueChange = { onChange(it.replace("\n", "")) }, enabled = enabled, singleLine = lines == 1, maxLines = lines, interactionSource = source,
        textStyle = TextStyle(color = colors.onSurface, fontSize = 15.5.sp, lineHeight = 20.sp), cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).semantics { contentDescription = label },
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).border(if (focused) 2.dp else 1.dp, if (wrong) colors.colorError else if (focused) colors.primary else colors.divider, shape).padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = colors.secondaryText, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        }
    )
}

/** Wyjaśnienie pod polem. */
@Composable
internal fun FieldNote(text: String, wrong: Boolean = false) {
    val colors = LocalClintColors.current
    Text(text, color = if (wrong) colors.colorError else colors.secondaryText, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp))
}

/** Zmiana jednej wartości tekstowej. [problem] zwraca powód, dla którego nie można zapisać, albo null. */
@Composable
internal fun TextSheet(title: String, start: String, hint: String, help: String?, max: Int, onDismiss: () -> Unit, keyboard: KeyboardType = KeyboardType.Text, lines: Int = 1, problem: @Composable (String) -> String? = { null }, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(start) }
    val wrong = problem(text.trim())
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    SearchSheet(title, onDismiss, footer = { close ->
        SheetButton(stringResource(R.string.action_cancel), strong = false, modifier = Modifier.weight(1f)) { close(onDismiss) }
        SheetButton(stringResource(R.string.video_search_save), strong = true, enabled = wrong == null, modifier = Modifier.weight(1f)) { onSave(text.trim()); close(onDismiss) }
    }) {
        EditBox(text, hint, title, Modifier.padding(horizontal = 18.dp).focusRequester(focus), wrong = wrong != null && text.isNotEmpty(), keyboard = keyboard, lines = lines) { text = it.take(max) }
        if (wrong != null && text.isNotEmpty()) FieldNote(wrong, wrong = true) else if (help != null) FieldNote(help)
    }
}

/** Liczba od 1 do [max] albo „bez limitu” ([VideoSearchPrefs.UNLIMITED]). */
@Composable
internal fun NumberSheet(title: String, start: Int, max: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var unlimited by rememberSaveable { mutableStateOf(start == VideoSearchPrefs.UNLIMITED) }
    var text by rememberSaveable { mutableStateOf(if (start == VideoSearchPrefs.UNLIMITED) "" else start.toString()) }
    val number = text.toIntOrNull()?.takeIf { it in 1..max }
    SearchSheet(title, onDismiss, footer = { close ->
        SheetButton(stringResource(R.string.action_cancel), strong = false, modifier = Modifier.weight(1f)) { close(onDismiss) }
        SheetButton(stringResource(R.string.video_search_save), strong = true, enabled = unlimited || number != null, modifier = Modifier.weight(1f)) {
            onSave(if (unlimited) VideoSearchPrefs.UNLIMITED else number ?: start)
            close(onDismiss)
        }
    }) {
        SheetSwitch(stringResource(R.string.video_search_unlimited), null, unlimited) { unlimited = it }
        EditBox(text, "", title, Modifier.padding(horizontal = 18.dp), wrong = !unlimited && number == null, enabled = !unlimited, keyboard = KeyboardType.Number) { t -> text = t.filter { it.isDigit() }.take(6) }
        FieldNote(stringResource(R.string.video_search_number_range, max), wrong = !unlimited && number == null)
    }
}
