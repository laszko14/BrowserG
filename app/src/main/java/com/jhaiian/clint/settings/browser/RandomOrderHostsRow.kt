package com.jhaiian.clint.settings.browser

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.delegates.RandomOrderHosts
import com.jhaiian.clint.settings.common.SettingsRow
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Lista serwisów (hostów), na których przycisk losowej kolejności jest wyłączony. */
@Composable
internal fun RandomOrderHostsRow() {
    val colors = LocalClintColors.current
    val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(androidx.compose.ui.platform.LocalContext.current)
    var hosts by remember { mutableStateOf(RandomOrderHosts.parse(prefs.getString(RandomOrderHosts.PREF, ""))) }
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    SettingsRow(
        icon = Icons.Filled.VisibilityOff,
        title = stringResource(R.string.random_order_hosts_title),
        summary = if (hosts.isEmpty()) stringResource(R.string.random_order_hosts_none)
        else stringResource(R.string.random_order_hosts_count, hosts.size),
        colors = colors,
        onClick = { draft = hosts.joinToString("\n"); editing = true }
    )
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.random_order_hosts_title), color = colors.popupText, fontSize = 18.sp) },
            text = {
                TextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text(stringResource(R.string.random_order_hosts_hint)) },
                    minLines = 3
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    hosts = RandomOrderHosts.parse(draft)
                    prefs.edit().putString(RandomOrderHosts.PREF, hosts.joinToString("\n")).apply()
                    editing = false
                }) { Text(stringResource(R.string.action_ok), color = colors.primary) }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text(stringResource(R.string.action_cancel), color = colors.primary) }
            }
        )
    }
}
