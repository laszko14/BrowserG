package com.jhaiian.clint.downloads

import com.jhaiian.clint.util.formatFileSize
import android.content.Context
import androidx.annotation.StringRes
import com.jhaiian.clint.R
import com.jhaiian.clint.util.formatUiFileSize

data class DownloadFailureLabel(@StringRes val resource: Int, val arguments: List<Any> = emptyList()) {
    internal data class FileSize(val bytes: Long)

    internal fun text(context: Context, diagnostic: Boolean = false): String = context.getString(
        resource,
        *arguments.map {
            when {
                it !is FileSize -> it
                diagnostic -> formatFileSize(it.bytes)
                else -> formatUiFileSize(context, it.bytes)
            }
        }.toTypedArray()
    )

    companion object {
        private val serverResponse = Regex("""Server error (\d+)""")

        internal fun fromDiagnostic(message: String): DownloadFailureLabel? =
            serverResponse.find(message)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it in 100..599 }?.let { DownloadFailureLabel(R.string.download_error_http, listOf(it)) }
    }
}

internal fun DownloadItem.localizedFailure(context: Context): String {
    val label = failureLabel
        ?: errorMessage?.let { DownloadFailureLabel.fromDiagnostic(it) }
        ?: when {
            status == DownloadStatus.RETRYING -> DownloadFailureLabel(R.string.download_error_retry_generic)
            else -> DownloadFailureLabel(R.string.download_error_unknown)
        }
    return label.text(context)
}
