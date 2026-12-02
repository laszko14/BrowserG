package com.jhaiian.clint.browser.markers

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.InputStream

internal enum class MarkerExportWrite { WRITTEN, CANCELLED, OPEN_FAILED, WRITE_FAILED }
internal enum class MarkerExportClose { CLOSED, CLOSE_FAILED, NOT_ATTEMPTED }
internal enum class MarkerExportRead { MATCHED, MISMATCH, UNAVAILABLE, NOT_ATTEMPTED }

internal data class MarkerReportMetadata(
    val runId: String,
    val schemaVersion: Int,
    val size: Int,
    val sha256: String
)

internal data class MarkerReportExport(
    val metadata: MarkerReportMetadata,
    val write: MarkerExportWrite,
    val close: MarkerExportClose,
    val read: MarkerExportRead
)

internal suspend fun markerReportMetadata(json: String): MarkerReportMetadata =
    withContext(Dispatchers.IO) { describeReport(json, json.toByteArray(Charsets.UTF_8)) }

private fun describeReport(json: String, bytes: ByteArray): MarkerReportMetadata {
    val report = JSONObject(json)
    return MarkerReportMetadata(report.getString("runId"), report.getInt("schemaVersion"), bytes.size, markerSha256(bytes))
}

internal suspend fun exportMarkerReport(resolver: ContentResolver, uri: Uri?, json: String): MarkerReportExport =
    withContext(Dispatchers.IO) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        var write = MarkerExportWrite.CANCELLED
        var close = MarkerExportClose.NOT_ATTEMPTED
        var read = MarkerExportRead.NOT_ATTEMPTED
        if (uri != null) {
            val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            if (stream == null) {
                write = MarkerExportWrite.OPEN_FAILED
            } else {
                try {
                    stream.write(bytes)
                    stream.flush()
                    write = MarkerExportWrite.WRITTEN
                } catch (_: Exception) {
                    write = MarkerExportWrite.WRITE_FAILED
                } finally {
                    close = if (runCatching { stream.close() }.isSuccess) MarkerExportClose.CLOSED
                    else MarkerExportClose.CLOSE_FAILED
                }
                if (write == MarkerExportWrite.WRITTEN && close == MarkerExportClose.CLOSED) {
                    read = runCatching {
                        val input = resolver.openInputStream(uri) ?: return@runCatching MarkerExportRead.UNAVAILABLE
                        input.use {
                            if (matchesBytes(it, bytes)) MarkerExportRead.MATCHED else MarkerExportRead.MISMATCH
                        }
                    }.getOrDefault(MarkerExportRead.UNAVAILABLE)
                }
            }
        }
        MarkerReportExport(describeReport(json, bytes), write, close, read)
    }

private fun matchesBytes(stream: InputStream, expected: ByteArray): Boolean {
    val buffer = ByteArray(8192)
    var offset = 0
    while (offset < expected.size) {
        val count = stream.read(buffer, 0, minOf(buffer.size, expected.size - offset))
        if (count <= 0) return false
        for (i in 0 until count) if (buffer[i] != expected[offset + i]) return false
        offset += count
    }
    return stream.read() == -1
}
