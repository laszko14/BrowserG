package com.jhaiian.clint.settings.misc
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.clickable
import com.jhaiian.clint.browser.delegates.PlayPlayerApp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.settings.common.SettingsRow
import com.jhaiian.clint.settings.common.SettingsScreenScaffold
import com.jhaiian.clint.settings.common.SettingsSection
import com.jhaiian.clint.settings.common.SettingsSectionLabel
import com.jhaiian.clint.ui.ClintDialog
import com.jhaiian.clint.ui.theme.LocalClintColors

@Composable
private fun RerunSetupConfirmDialog(hideStatusBar: Boolean, hideSystemNavigation: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = LocalClintColors.current
    ClintDialog(
        title = stringResource(R.string.rerun_setup_confirm_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(
                Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onConfirm) {
                    Text(stringResource(R.string.action_rerun), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Text(
            stringResource(R.string.rerun_setup_confirm_message),
            color = colors.onSurface,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun PlayPlayerDialog(
    state: MiscUiState,
    apps: List<PlayPlayerApp>,
    selected: String?,
    onSelect: (PlayPlayerApp?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalClintColors.current
    @Composable
    fun Option(label: String, isSelected: Boolean, onClick: () -> Unit) {
        Text(
            label,
            color = if (isSelected) colors.primary else colors.onSurface,
            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
            fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp)
        )
    }
    ClintDialog(
        title = stringResource(R.string.play_player_dialog_title),
        hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
        onDismiss = onDismiss
    ) {
        Option(stringResource(R.string.play_player_default_label), selected == null) { onSelect(null) }
        apps.forEach { app ->
            Option(app.label, selected == app.component.flattenToString()) { onSelect(app) }
        }
        if (apps.isEmpty()) {
            Text(
                stringResource(R.string.play_player_dialog_empty),
                color = colors.secondaryText,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
fun MiscScreen(
    state: MiscUiState,
    onDefaultBrowserClick: () -> Unit,
    playPlayerApps: () -> List<PlayPlayerApp>,
    selectedPlayPlayer: () -> String?,
    onPlayPlayerClick: () -> Unit,
    onPlayPlayerSelect: (PlayPlayerApp?) -> Unit,
    onRerunSetupClick: () -> Unit,
    onRerunSetupConfirm: () -> Unit
) {
    val colors = LocalClintColors.current

    SettingsScreenScaffold(
        overlay = {
            if (state.playPlayerDialogOpen) {
                PlayPlayerDialog(
                    state = state,
                    apps = remember { playPlayerApps() },
                    selected = selectedPlayPlayer(),
                    onSelect = onPlayPlayerSelect,
                    onDismiss = { state.playPlayerDialogOpen = false }
                )
            }
            if (state.rerunSetupConfirmDialogOpen) {
                RerunSetupConfirmDialog(
                    hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onConfirm = onRerunSetupConfirm,
                    onDismiss = { state.rerunSetupConfirmDialogOpen = false }
                )
            }
        }
    ) {
        SettingsSectionLabel(stringResource(R.string.misc_section_app))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.Language,
                title = stringResource(R.string.default_browser_title),
                summary = state.defaultBrowserSummary,
                colors = colors,
                onClick = onDefaultBrowserClick
            )
        }

        SettingsSectionLabel(stringResource(R.string.misc_section_play))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.PlayArrow,
                title = stringResource(R.string.play_player_title),
                summary = state.playPlayerSummary,
                colors = colors,
                onClick = onPlayPlayerClick
            )
            val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
            val prefs = remember { androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext) }
            var sendCookies by remember {
                androidx.compose.runtime.mutableStateOf(prefs.getBoolean(com.jhaiian.clint.browser.delegates.PREF_PLAY_SEND_COOKIES, true))
            }
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.PlayArrow,
                title = stringResource(R.string.play_send_cookies_title),
                summary = stringResource(R.string.play_send_cookies_summary),
                colors = colors,
                onClick = {
                    sendCookies = !sendCookies
                    prefs.edit().putBoolean(com.jhaiian.clint.browser.delegates.PREF_PLAY_SEND_COOKIES, sendCookies).apply()
                },
                trailing = {
                    com.jhaiian.clint.ui.ClintSwitch(checked = sendCookies)
                }
            )
        }

        SettingsSectionLabel(stringResource(R.string.misc_section_setup))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.Refresh,
                title = stringResource(R.string.pref_rerun_setup_title),
                summary = stringResource(R.string.pref_rerun_setup_summary),
                colors = colors,
                onClick = onRerunSetupClick
            )
        }
    }
}
