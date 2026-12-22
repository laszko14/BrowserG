package com.jhaiian.clint.settings.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.video.HudCorner
import com.jhaiian.clint.browser.video.HudItem
import com.jhaiian.clint.browser.video.HudPlacement
import com.jhaiian.clint.browser.video.VideoHudSettings
import com.jhaiian.clint.settings.common.SettingsPickerOptionBottomSpacing
import com.jhaiian.clint.settings.common.SettingsPickerOptionContentPadding
import com.jhaiian.clint.settings.common.SettingsRow
import com.jhaiian.clint.settings.common.SettingsSection
import com.jhaiian.clint.setup.DefaultChip
import com.jhaiian.clint.setup.SelectableCard
import com.jhaiian.clint.ui.ClintColorSwatchGrid
import com.jhaiian.clint.ui.ClintDialog
import com.jhaiian.clint.ui.ClintRadioButton
import com.jhaiian.clint.ui.ClintSlider
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlin.math.roundToInt

internal val HudItem.icon: ImageVector
    get() = when (this) {
        HudItem.CLOCK -> Icons.Filled.Schedule
        HudItem.BATTERY -> Icons.Filled.BatteryFull
        HudItem.SPEED -> Icons.Filled.Speed
        HudItem.DOWNLOAD -> Icons.Filled.Download
        HudItem.REMAINING -> Icons.Filled.HourglassBottom
        HudItem.ELAPSED -> Icons.Filled.AccessTime
    }

/** HUD i mini pasek postępu na ekranie ustawień odtwarzacza. */
@Composable
internal fun VideoHudSettingsSections(hideStatusBar: Boolean, hideSystemNavigation: Boolean) {
    val context = LocalContext.current
    val colors = LocalClintColors.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    var enabled by remember { mutableStateOf(VideoHudSettings.isEnabled(context)) }
    var placements by remember { mutableStateOf(VideoHudSettings.placements(context)) }
    var miniBar by remember { mutableStateOf(VideoHudSettings.isMiniBar(context)) }
    var thickness by remember { mutableStateOf(VideoHudSettings.miniBarThickness(context)) }
    var barColor by remember { mutableStateOf(VideoHudSettings.miniBarColor(context)) }
    var editedItem by remember { mutableStateOf<HudItem?>(null) }
    var barDialog by remember { mutableStateOf(false) }

    SettingsSection(colors.cardBackground) {
        VideoToggleRow(Icons.Filled.Dashboard, R.string.video_hud_title, R.string.video_hud_summary, enabled) {
            enabled = !enabled
            prefs.edit().putBoolean(VideoHudSettings.PREF_ENABLED, enabled).apply()
        }
        if (enabled) HudItem.entries.forEach { item ->
            val placement = placements.getValue(item)
            SettingsRow(
                icon = item.icon,
                title = stringResource(item.label),
                summary = placement.corner?.let { stringResource(R.string.video_hud_placement, stringResource(it.label), placement.scalePercent) }
                    ?: stringResource(R.string.video_hud_hidden),
                colors = colors,
                onClick = { editedItem = item }
            )
        }
    }
    SettingsSection(colors.cardBackground) {
        VideoToggleRow(Icons.Filled.HorizontalRule, R.string.video_mini_bar_title, R.string.video_mini_bar_summary, miniBar) {
            miniBar = !miniBar
            prefs.edit().putBoolean(VideoHudSettings.PREF_MINI_BAR, miniBar).apply()
        }
        if (miniBar) SettingsRow(
            icon = Icons.Filled.Palette,
            title = stringResource(R.string.video_mini_bar_look),
            summary = stringResource(R.string.video_mini_bar_thickness, thickness),
            colors = colors,
            onClick = { barDialog = true }
        )
    }

    editedItem?.let { item ->
        HudItemDialog(item, placements.getValue(item), hideStatusBar, hideSystemNavigation, onDismiss = { editedItem = null }) {
            VideoHudSettings.savePlacement(context, item, it)
            placements = placements + (item to it)
            editedItem = null
        }
    }
    if (barDialog) MiniBarDialog(thickness, barColor, hideStatusBar, hideSystemNavigation, onDismiss = { barDialog = false }) { newThickness, newColor ->
        VideoHudSettings.saveMiniBar(context, newThickness, newColor)
        thickness = newThickness
        barColor = newColor
        barDialog = false
    }
}

@Composable
private fun HudItemDialog(
    item: HudItem,
    current: HudPlacement,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (HudPlacement) -> Unit
) {
    val colors = LocalClintColors.current
    var corner by remember { mutableStateOf(current.corner) }
    var scale by remember { mutableStateOf(current.scalePercent) }
    ClintDialog(
        title = stringResource(item.label),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = { ConfirmFooter(onDismiss) { onConfirm(HudPlacement(corner, scale)) } }
    ) {
        (HudCorner.entries + null).forEach { option ->
            val sel = corner == option
            SelectableCard(
                selected = sel, onClick = { corner = option },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
            ) {
                ClintRadioButton(selected = sel)
                Text(
                    stringResource(option?.label ?: R.string.video_hud_hidden),
                    color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)
                )
                if (option == item.defaultCorner) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
        }
        if (corner != null) ValueSlider(stringResource(R.string.video_hud_size, scale), scale / 10, VideoHudSettings.SCALE_RANGE.first / 10..VideoHudSettings.SCALE_RANGE.last / 10) { scale = it * 10 }
    }
}

@Composable
private fun MiniBarDialog(
    currentThickness: Int,
    currentColor: Int,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    var thickness by remember { mutableStateOf(currentThickness) }
    var color by remember { mutableStateOf(currentColor) }
    ClintDialog(
        title = stringResource(R.string.video_mini_bar_look),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = { ConfirmFooter(onDismiss) { onConfirm(thickness, color) } }
    ) {
        ValueSlider(stringResource(R.string.video_mini_bar_thickness, thickness), thickness, VideoHudSettings.THICKNESS_RANGE) { thickness = it }
        ClintColorSwatchGrid(
            presets = VideoHudSettings.COLORS,
            selected = color,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onSelect = { color = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun ValueSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label, color = LocalClintColors.current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        ClintSlider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1
        )
    }
}

@Composable
private fun ConfirmFooter(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) {
            Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
        }
        TextButton(onClick = onConfirm) {
            Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
        }
    }
}
