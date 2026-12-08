package com.jhaiian.clint.browser.markers

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.launch

@Composable
internal fun MarkersTestLabUi(activity: MainActivity, modifier: Modifier = Modifier) {
    val state = activity.markersTestLab.uiState
    val colors = LocalClintColors.current
    if (state.phase == MarkersRunPhase.RUNNING || state.phase == MarkersRunPhase.STOPPING) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(14.dp),
            color = colors.cardBackground,
            shadowElevation = 4.dp
        ) {
            Row(
                Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column {
                    Text(stringResource(R.string.markers_test_running), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(
                            R.string.markers_test_status,
                            (state.remainingMs / 1_000L).toInt(),
                            state.candidateCount,
                            state.eventCount
                        ),
                        color = colors.secondaryText
                    )
                }
                TextButton(
                    enabled = state.phase == MarkersRunPhase.RUNNING,
                    onClick = { activity.markersTestLab.requestStop("MANUAL") }
                ) { Text(stringResource(R.string.markers_test_stop)) }
            }
        }
    }

    val report = state.reportJson
    if (state.phase == MarkersRunPhase.FINISHED && report != null) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var exporting by remember(state.runId) { mutableStateOf(false) }
        var exported by remember(state.runId) { mutableStateOf<MarkerReportExport?>(null) }
        var metadata by remember(state.runId) { mutableStateOf<MarkerReportMetadata?>(null) }
        LaunchedEffect(report) { metadata = markerReportMetadata(report) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            scope.launch {
                try {
                    exported = exportMarkerReport(context.contentResolver, uri, report)
                } finally {
                    exporting = false
                }
            }
        }
        AlertDialog(
            onDismissRequest = { if (!exporting) activity.markersTestLab.closeReport() },
            title = { Text(stringResource(R.string.markers_test_report_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.markers_test_result_reason, stringResource(markerStopReasonRes(state.stopReason))))
                    Text(stringResource(R.string.markers_test_result_counts, state.candidateCount, state.eventCount))
                    Text(
                        stringResource(
                            if (state.cleanupConfirmed == true) R.string.markers_test_cleanup_confirmed
                            else R.string.markers_test_cleanup_unconfirmed
                        )
                    )
                    Text(stringResource(R.string.markers_test_report_coverage_note), color = colors.secondaryText)
                    TextButton(
                        enabled = !exporting,
                        onClick = {
                            exporting = true
                            launcher.launch("browserg-testlab-${state.runId}.json")
                        }
                    ) { Text(stringResource(R.string.video_markers_save_json)) }
                    (exported?.metadata ?: metadata)?.let {
                        SelectionContainer {
                            Text(stringResource(R.string.video_markers_report_metadata, it.runId, it.schemaVersion, it.size, it.sha256))
                        }
                    }
                    exported?.let { MarkerExportDetails(it) }
                    TextButton(enabled = !exporting, onClick = { activity.startMarkerFixture() }) {
                        Text(stringResource(R.string.video_markers_start_fixture))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    manager.setPrimaryClip(android.content.ClipData.newPlainText(activity.getString(R.string.markers_test_clip_label), report))
                }) { Text(stringResource(R.string.markers_test_copy_json)) }
            },
            dismissButton = {
                TextButton(enabled = !exporting, onClick = { activity.markersTestLab.closeReport() }) {
                    Text(stringResource(R.string.markers_test_close))
                }
            }
        )
    }
}

@Composable
private fun MarkerExportDetails(result: MarkerReportExport) {
    val write = stringResource(when (result.write) {
        MarkerExportWrite.WRITTEN -> R.string.video_markers_export_written
        MarkerExportWrite.CANCELLED -> R.string.video_markers_export_cancelled
        MarkerExportWrite.OPEN_FAILED -> R.string.video_markers_export_open_failed
        MarkerExportWrite.WRITE_FAILED -> R.string.video_markers_export_write_failed
    })
    val close = stringResource(when (result.close) {
        MarkerExportClose.CLOSED -> R.string.video_markers_export_closed
        MarkerExportClose.CLOSE_FAILED -> R.string.video_markers_export_close_failed
        MarkerExportClose.NOT_ATTEMPTED -> R.string.video_markers_export_not_attempted
    })
    val read = stringResource(when (result.read) {
        MarkerExportRead.MATCHED -> R.string.video_markers_export_matched
        MarkerExportRead.MISMATCH -> R.string.video_markers_export_mismatch
        MarkerExportRead.UNAVAILABLE -> R.string.video_markers_export_read_unavailable
        MarkerExportRead.NOT_ATTEMPTED -> R.string.video_markers_export_not_attempted
    })
    Text(stringResource(R.string.video_markers_export_details, write, close, read))
}

private fun markerStopReasonRes(reason: String?): Int = when (reason) {
    "MANUAL" -> R.string.markers_stop_manual
    "DEADLINE" -> R.string.markers_stop_deadline
    "TAB_DEACTIVATED" -> R.string.markers_stop_tab
    "SESSION_DESTROYED" -> R.string.markers_stop_session
    "OWNER_DESTROYED" -> R.string.markers_stop_owner
    "ON_PAUSE", "ON_STOP" -> R.string.markers_stop_background
    "PROFILE_CHANGED" -> R.string.markers_stop_profile
    "DOCUMENT_PORT_SCOPE_UNVERIFIED" -> R.string.markers_stop_scope
    "UNRELATED_TAB" -> R.string.markers_stop_unrelated_tab
    "HANDOVER_UNCONFIRMED" -> R.string.markers_stop_handover
    "MPV_HANDOFF" -> R.string.markers_stop_mpv
    else -> R.string.markers_stop_unknown
}
