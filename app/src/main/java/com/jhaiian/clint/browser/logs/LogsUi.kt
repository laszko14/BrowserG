package com.jhaiian.clint.browser.logs

import android.content.ActivityNotFoundException
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.adtest.AdTest
import com.jhaiian.clint.browser.adtest.beginAdTest
import com.jhaiian.clint.browser.delegates.TabPerfStats
import com.jhaiian.clint.browser.delegates.publishTabStats
import com.jhaiian.clint.browser.markers.MarkersRunPhase
import com.jhaiian.clint.ui.ClintSwitch
import com.jhaiian.clint.ui.theme.LocalClintColors
import com.jhaiian.clint.util.formatFileSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Okno „Logi” z menu i pasek widoczny podczas zapisu. */
@Composable
internal fun LogsUi(activity: MainActivity, modifier: Modifier = Modifier) {
    if (BrowserLogs.recording) RecordingBar(activity, modifier)
    if (activity.uiState.logsWindowOpen) LogsWindow(activity) { activity.uiState.logsWindowOpen = false }
}

@Composable
private fun RecordingBar(activity: MainActivity, modifier: Modifier) {
    val colors = LocalClintColors.current
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(BrowserLogs.startedAt) {
        while (true) {
            seconds = (SystemClock.elapsedRealtime() - BrowserLogs.startedAt) / 1000
            delay(1000)
        }
    }
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = colors.cardBackground, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.logs_bar_time, seconds / 60, seconds % 60), color = colors.secondaryText)
            TextButton(onClick = {
                BrowserLogs.mark("„Zacięło się”")
                Toast.makeText(activity, R.string.logs_marked, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.logs_mark)) }
            TextButton(onClick = { activity.finishLogs() }) { Text(stringResource(R.string.logs_stop)) }
        }
    }
}

private fun MainActivity.beginLogs(players: Boolean) {
    publishTabStats()
    BrowserLogs.start(this, "karty ${TabPerfStats.tabs}, aktywne ${TabPerfStats.liveSessions}, ekran ${Math.round(LogMonitors.refreshRate(this))} Hz", players)
}

private fun MainActivity.finishLogs() {
    val app = applicationContext
    BrowserLogs.stop(app) { file ->
        val message = when {
            file == null -> R.string.logs_failed
            LogFiles.copyToDownloads(app, file) -> R.string.logs_saved
            else -> R.string.logs_saved_in_app
        }
        runOnUiThread {
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            uiState.logsWindowOpen = file != null
        }
    }
}

@Composable
private fun LogsWindow(activity: MainActivity, onClose: () -> Unit) {
    val colors = LocalClintColors.current
    val testPhase = activity.markersTestLab.uiState.phase
    val testRunning = testPhase == MarkersRunPhase.RUNNING || testPhase == MarkersRunPhase.STOPPING
    // Domyślnie wyłączone i zapominane po zamknięciu okna, więc zwykły zapis nigdy nie dołącza skryptów do stron.
    var players by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var reload by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reload, BrowserLogs.recording) { files = withContext(Dispatchers.IO) { LogFiles.saved(activity) } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.logs_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.logs_about), color = colors.secondaryText)
                if (BrowserLogs.recording) {
                    TextButton(onClick = { onClose(); activity.finishLogs() }) { Text(stringResource(R.string.logs_stop_recording)) }
                } else {
                    Row(Modifier.fillMaxWidth().clickable { players = !players }, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.logs_players), Modifier.weight(1f), color = colors.onSurface)
                        ClintSwitch(checked = players)
                    }
                    if (players) Text(stringResource(R.string.logs_players_about), color = colors.secondaryText)
                    TextButton(enabled = !testRunning && !AdTest.running, onClick = { onClose(); activity.beginLogs(players) }) { Text(stringResource(R.string.logs_start)) }
                }
                TextButton(enabled = !BrowserLogs.recording && !testRunning && !AdTest.running, onClick = { onClose(); activity.startMarkersTest() }) {
                    Text(stringResource(R.string.markers_test_start))
                }
                TextButton(enabled = !BrowserLogs.recording && !testRunning && !AdTest.running, onClick = { onClose(); activity.beginAdTest() }) {
                    Text(stringResource(R.string.ad_test_start))
                }
                Text(stringResource(R.string.ad_test_about), color = colors.secondaryText)
                Text(stringResource(R.string.logs_saved_title), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                if (files.isEmpty()) Text(stringResource(R.string.logs_none), color = colors.secondaryText)
                files.forEach { file ->
                    SavedLog(file, onShare = { activity.shareLog(file) }, onDelete = { file.delete(); reload++ })
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.logs_close)) } }
    )
}

@Composable
private fun SavedLog(file: File, onShare: () -> Unit, onDelete: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onShare), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val date = file.name.removePrefix(LogFiles.LOG_PREFIX).removePrefix(LogFiles.AD_TEST_PREFIX).removeSuffix(".txt").replace('_', ' ')
            Text(if (file.name.startsWith(LogFiles.AD_TEST_PREFIX)) stringResource(R.string.ad_test_file, date) else date, color = colors.onSurface)
            Text(formatFileSize(file.length()), color = colors.secondaryText)
        }
        IconButton(onClick = onShare) { Icon(Icons.Filled.Share, stringResource(R.string.logs_share), tint = colors.primary) }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.logs_delete), tint = colors.secondaryText) }
    }
}

internal fun MainActivity.shareLog(file: File) {
    try {
        startActivity(LogFiles.shareIntent(this, file))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.logs_failed, Toast.LENGTH_SHORT).show()
    }
}
