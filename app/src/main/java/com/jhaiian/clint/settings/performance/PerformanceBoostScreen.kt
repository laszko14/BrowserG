package com.jhaiian.clint.settings.performance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.preference.PreferenceManager
import com.jhaiian.clint.browser.delegates.DEFAULT_IDLE_HIBERNATE_MINUTES
import com.jhaiian.clint.browser.delegates.PREF_DEFER_BACKGROUND_TAB_LOAD
import com.jhaiian.clint.browser.delegates.PREF_IDLE_HIBERNATE_MINUTES
import com.jhaiian.clint.browser.delegates.PREF_MAX_LIVE_BACKGROUND_TABS
import com.jhaiian.clint.browser.delegates.TabPerfStats
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.webview.PerformancePrefs
import com.jhaiian.clint.settings.SettingsActivity
import com.jhaiian.clint.settings.common.RowDivider
import com.jhaiian.clint.settings.common.SettingsRow
import com.jhaiian.clint.settings.common.SettingsScreenScaffold
import com.jhaiian.clint.settings.common.SettingsSection
import com.jhaiian.clint.settings.common.SettingsSectionLabel
import com.jhaiian.clint.ui.ClintSwitch
import com.jhaiian.clint.ui.theme.LocalClintColors

@Composable
fun PerformanceBoostPane(activity: SettingsActivity) {
    val uiState = remember {
        PerformanceUiState(
            initialReduceBlur = PerformancePrefs.isEnabled(activity, PerformancePrefs.REDUCE_BLUR),
            initialDisableWebGl = PerformancePrefs.isEnabled(activity, PerformancePrefs.DISABLE_WEBGL),
            initialLimitFrameRate = PerformancePrefs.isEnabled(activity, PerformancePrefs.LIMIT_FRAME_RATE),
            initialReduceMotion = PerformancePrefs.isEnabled(activity, PerformancePrefs.REDUCE_MOTION),
            initialStopAnimatedImages = PerformancePrefs.isEnabled(activity, PerformancePrefs.STOP_ANIMATED_IMAGES)
        )
    }
    fun toggle(key: String, current: Boolean, apply: (Boolean) -> Unit) {
        val newValue = !current
        PerformancePrefs.setEnabled(activity, key, newValue)
        apply(newValue)
    }

    PerformanceBoostScreen(
        state = uiState,
        onReduceBlurClick = { toggle(PerformancePrefs.REDUCE_BLUR, uiState.reduceBlur) { uiState.reduceBlur = it } },
        onDisableWebGlClick = { toggle(PerformancePrefs.DISABLE_WEBGL, uiState.disableWebGl) { uiState.disableWebGl = it } },
        onLimitFrameRateClick = { toggle(PerformancePrefs.LIMIT_FRAME_RATE, uiState.limitFrameRate) { uiState.limitFrameRate = it } },
        onReduceMotionClick = { toggle(PerformancePrefs.REDUCE_MOTION, uiState.reduceMotion) { uiState.reduceMotion = it } },
        onStopAnimatedImagesClick = { toggle(PerformancePrefs.STOP_ANIMATED_IMAGES, uiState.stopAnimatedImages) { uiState.stopAnimatedImages = it } },
        extraContent = { TabMemorySection(activity) }
    )
}

@Composable
fun PerformanceBoostScreen(
    state: PerformanceUiState,
    onReduceBlurClick: () -> Unit,
    onDisableWebGlClick: () -> Unit,
    onLimitFrameRateClick: () -> Unit,
    onReduceMotionClick: () -> Unit,
    onStopAnimatedImagesClick: () -> Unit,
    extraContent: @Composable () -> Unit = {}
) {
    val colors = LocalClintColors.current

    SettingsScreenScaffold {
        PerformanceIntroCard()
        SettingsSectionLabel(stringResource(R.string.perf_boost_section_graphics))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.BlurOn,
                title = stringResource(R.string.perf_boost_reduce_blur_title),
                summary = stringResource(R.string.perf_boost_reduce_blur_summary),
                colors = colors,
                onClick = onReduceBlurClick,
                trailing = { ClintSwitch(checked = state.reduceBlur) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.ViewInAr,
                title = stringResource(R.string.perf_boost_disable_webgl_title),
                summary = stringResource(R.string.perf_boost_disable_webgl_summary),
                colors = colors,
                onClick = onDisableWebGlClick,
                trailing = { ClintSwitch(checked = state.disableWebGl) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Speed,
                title = stringResource(R.string.perf_boost_limit_frame_rate_title),
                summary = stringResource(R.string.perf_boost_limit_frame_rate_summary),
                colors = colors,
                onClick = onLimitFrameRateClick,
                trailing = { ClintSwitch(checked = state.limitFrameRate) }
            )
        }
        SettingsSectionLabel(stringResource(R.string.perf_boost_section_motion))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Animation,
                title = stringResource(R.string.perf_boost_reduce_motion_title),
                summary = stringResource(R.string.perf_boost_reduce_motion_summary),
                colors = colors,
                onClick = onReduceMotionClick,
                trailing = { ClintSwitch(checked = state.reduceMotion) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Gif,
                title = stringResource(R.string.perf_boost_stop_animated_images_title),
                summary = stringResource(R.string.perf_boost_stop_animated_images_summary),
                colors = colors,
                onClick = onStopAnimatedImagesClick,
                trailing = { ClintSwitch(checked = state.stopAnimatedImages) }
            )
        }
        extraContent()
    }
}

private val IDLE_MINUTE_OPTIONS = intArrayOf(0, 5, 10, 20, 30, 60)
private val LIVE_TAB_OPTIONS = intArrayOf(0, 1, 2, 3, 4, 6, 8, 10, 15, 20)

private fun nextOption(options: IntArray, current: Int): Int {
    val index = options.indexOf(current)
    return options[(index + 1) % options.size]
}

/** Background-tab memory options (read by MainActivity from the same default preferences) and measured figures. */
@Composable
fun TabMemorySection(activity: SettingsActivity) {
    val colors = LocalClintColors.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    var idleMinutes by remember { mutableIntStateOf(prefs.getInt(PREF_IDLE_HIBERNATE_MINUTES, DEFAULT_IDLE_HIBERNATE_MINUTES)) }
    var liveTabs by remember { mutableIntStateOf(prefs.getInt(PREF_MAX_LIVE_BACKGROUND_TABS, 0)) }
    var deferLoad by remember { mutableStateOf(prefs.getBoolean(PREF_DEFER_BACKGROUND_TAB_LOAD, true)) }
    val idleText = if (idleMinutes <= 0) stringResource(R.string.perf_tabs_off) else stringResource(R.string.perf_tabs_minutes, idleMinutes)
    val liveText = if (liveTabs <= 0) stringResource(R.string.perf_tabs_auto) else liveTabs.toString()

    SettingsSectionLabel(stringResource(R.string.perf_tabs_section))
    SettingsSection(colors.cardBackground) {
        SettingsRow(
            icon = Icons.Filled.Bedtime,
            title = stringResource(R.string.perf_tabs_idle_title),
            summary = stringResource(R.string.perf_tabs_idle_summary, idleText),
            colors = colors,
            onClick = {
                idleMinutes = nextOption(IDLE_MINUTE_OPTIONS, idleMinutes)
                prefs.edit().putInt(PREF_IDLE_HIBERNATE_MINUTES, idleMinutes).apply()
            }
        )
        RowDivider(colors.divider)
        SettingsRow(
            icon = Icons.Filled.Layers,
            title = stringResource(R.string.perf_tabs_live_title),
            summary = stringResource(R.string.perf_tabs_live_summary, liveText),
            colors = colors,
            onClick = {
                liveTabs = nextOption(LIVE_TAB_OPTIONS, liveTabs)
                prefs.edit().putInt(PREF_MAX_LIVE_BACKGROUND_TABS, liveTabs).apply()
            }
        )
        RowDivider(colors.divider)
        SettingsRow(
            icon = Icons.Filled.Schedule,
            title = stringResource(R.string.perf_tabs_defer_title),
            summary = stringResource(R.string.perf_tabs_defer_summary),
            colors = colors,
            onClick = {
                deferLoad = !deferLoad
                prefs.edit().putBoolean(PREF_DEFER_BACKGROUND_TAB_LOAD, deferLoad).apply()
            },
            trailing = { ClintSwitch(checked = deferLoad) }
        )
    }
    SettingsSectionLabel(stringResource(R.string.perf_tabs_stats_section))
    SettingsSection(colors.cardBackground) {
        val stats = TabPerfStats
        SettingsRow(
            icon = Icons.Filled.Info,
            title = stringResource(R.string.perf_tabs_stats_title),
            summary = stringResource(
                R.string.perf_tabs_stats_summary,
                stats.tabs, stats.liveSessions, (stats.tabs - stats.liveSessions).coerceAtLeast(0),
                stats.restoreMs, stats.saveMs, stats.resumeMs
            ),
            colors = colors,
            onClick = {}
        )
    }
}

@Composable
private fun PerformanceIntroCard() {
    val colors = LocalClintColors.current
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 20.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(lerp(colors.cardBackground, colors.primary, 0.12f))
            .padding(16.dp)
    ) {
        Icon(
            Icons.Filled.Info,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(22.dp)
        )
        Text(
            stringResource(R.string.perf_boost_intro),
            color = colors.onSurface,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(start = 14.dp)
        )
    }
}
