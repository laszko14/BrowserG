package com.jhaiian.clint.settings.update

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.settings.common.RowDivider
import com.jhaiian.clint.settings.common.SettingsRow
import com.jhaiian.clint.settings.common.SettingsScreenScaffold
import com.jhaiian.clint.settings.common.SettingsSection
import com.jhaiian.clint.settings.common.SettingsSectionLabel
import com.jhaiian.clint.ui.theme.LocalClintColors

@Composable
fun UpdateSettingsScreen(onViewChangelogClick: () -> Unit) {
    val colors = LocalClintColors.current

    SettingsScreenScaffold {
        SettingsSectionLabel(stringResource(R.string.update_section_updates))
        SettingsSection(colors.cardBackground) {
            Text(
                text = stringResource(R.string.browserg_manual_updates),
                color = colors.onSurface,
                fontSize = 16.sp,
                modifier = Modifier.padding(16.dp)
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.History,
                title = stringResource(R.string.upstream_changelog_title),
                summary = stringResource(R.string.upstream_changelog_summary),
                colors = colors,
                onClick = onViewChangelogClick
            )
        }
    }
}
