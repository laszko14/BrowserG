package com.jhaiian.clint.browser.videosearch

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.ui.ClintDialogStatusBarEffect
import com.jhaiian.clint.ui.ClintSheetWindowInsets
import com.jhaiian.clint.ui.rememberSheetFlingConnection
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.launch

/** Zamyka okno z animacją, a potem robi to, co podano. */
internal typealias SheetClose = (() -> Unit) -> Unit

/** Okno od dołu wyszukiwarki: tytuł, przewijana treść i przyciski, które zostają na dole. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchSheet(
    title: String?, onDismiss: () -> Unit, action: (@Composable () -> Unit)? = null,
    footer: (@Composable RowScope.(SheetClose) -> Unit)? = null, content: @Composable ColumnScope.(SheetClose) -> Unit
) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val screen = LocalConfiguration.current
    val height = screen.screenHeightDp.dp.let { if (screen.orientation == Configuration.ORIENTATION_PORTRAIT) it * 0.85f else it - 48.dp }
    val close: SheetClose = { then -> scope.launch { state.hide() }.invokeOnCompletion { if (!state.isVisible) then() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state, contentWindowInsets = { ClintSheetWindowInsets }, containerColor = colors.popupBackground,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.divider) }
    ) {
        ClintDialogStatusBarEffect(prefs.getBoolean("hide_status_bar", false), prefs.getBoolean("hide_system_navigation", false))
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth().heightIn(max = height)) {
            if (title != null) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = colors.popupText, fontSize = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
                action?.invoke()
            }
            // Po otwarciu klawiatury kurczy się tylko treść, a przyciski zostają widoczne.
            Column(Modifier.weight(1f, fill = false).nestedScroll(rememberSheetFlingConnection(state)).verticalScroll(rememberScrollState())) { content(close) }
            if (footer != null) Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { footer(close) }
        }
    }
}

/** Mały napis do dotknięcia, np. „Wyczyść” obok tytułu. */
@Composable
internal fun SheetLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(text, color = LocalClintColors.current.primary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp))
}

@Composable
internal fun SheetButton(text: String, strong: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier.alpha(if (enabled) 1f else 0.45f).heightIn(min = 48.dp).clip(shape).then(if (strong) Modifier.background(colors.primary) else Modifier.border(1.dp, colors.divider, shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val ink = if (strong) colors.onPrimary else colors.primary
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(19.dp))
            Text(text, color = ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
    }
}

/** Przycisk do zaznaczania w oknie; [count] to liczba filmów, [struck] oznacza ukryty tag. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SheetChip(text: String, on: Boolean, tint: Color = LocalClintColors.current.primary, count: Int? = null, struck: Boolean = false, holdLabel: String? = null, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(10.dp)
    val ink = if (on) tint else if (struck) colors.secondaryText else colors.popupText
    Row(
        Modifier.height(36.dp).clip(shape).background(if (on) tint.copy(alpha = 0.16f) else Color.Transparent).border(1.dp, if (on) tint else colors.divider, shape)
            .combinedClickable(onLongClickLabel = holdLabel, onLongClick = onHold, onClick = onClick).semantics { selected = on }.padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text, color = ink, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (struck) TextDecoration.LineThrough else null, modifier = Modifier.widthIn(max = 200.dp))
        if (count != null && !struck) Text(count.toString(), color = if (on) tint else colors.secondaryText, fontSize = 12.sp)
    }
}

/** Wybór jednej z kilku możliwości w jednym rzędzie. */
@Composable
internal fun <T> SheetSegments(options: List<Pair<T, String>>, current: T, modifier: Modifier = Modifier, back: Color = LocalClintColors.current.background, onPick: (T) -> Unit) {
    val colors = LocalClintColors.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(back).padding(3.dp)) {
        options.forEach { (value, label) ->
            val on = value == current
            Box(
                Modifier.weight(1f).heightIn(min = 38.dp).clip(RoundedCornerShape(9.dp)).background(if (on) colors.primary else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(value) }.padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) { Text(label, color = if (on) colors.onPrimary else colors.popupText, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
internal fun SheetSwitch(title: String, summary: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = colors.popupText, fontSize = 15.sp)
            if (summary != null) Text(summary, color = colors.secondaryText, fontSize = 13.sp)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** Nagłówek części okna, z odnośnikiem po prawej albo bez. */
@Composable
internal fun SheetSection(title: String, link: String? = null, onLink: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = LocalClintColors.current.secondaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).semantics { heading() })
        if (link != null) SheetLink(link, onClick = onLink)
    }
}

/** Pole tekstowe o wysokości przycisku; [digits]: tylko cyfry. */
@Composable
internal fun SheetField(value: String, hint: String, modifier: Modifier = Modifier, digits: Boolean = false, onChange: (String) -> Unit) {
    val colors = LocalClintColors.current
    val focus = LocalFocusManager.current
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true, modifier = modifier, textStyle = TextStyle(color = colors.popupText, fontSize = 14.sp), cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(keyboardType = if (digits) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        decorationBox = { inner -> FieldFrame { if (value.isEmpty()) FieldHint(hint); inner() } }
    )
}

/** Wygląda jak pole, ale otwiera listę. */
@Composable
internal fun SheetFieldButton(hint: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.clip(RoundedCornerShape(11.dp)).clickable(role = Role.Button, onClick = onClick)) { FieldFrame { FieldHint(hint) } }

@Composable
private fun FieldFrame(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxWidth().heightIn(min = 46.dp).border(1.dp, LocalClintColors.current.divider, RoundedCornerShape(11.dp)).padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) { content() }

@Composable
private fun FieldHint(text: String) = Text(text, color = LocalClintColors.current.secondaryText, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
