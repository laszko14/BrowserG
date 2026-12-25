package com.jhaiian.clint.browser.logs

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/** Gotowe pliki logów: kopia w pamięci aplikacji i kopia w Pobranych. */
internal object LogFiles {
    const val LOG_PREFIX = "BrowserG-log-"
    const val AD_TEST_PREFIX = "BrowserG-reklamy-"
    private const val MAX_FILES = 10
    private const val MIME = "text/plain"

    fun dir(context: Context) = File(context.applicationContext.filesDir, "logs").apply { mkdirs() }

    fun saved(context: Context): List<File> =
        dir(context).listFiles { file -> file.isFile && file.name.endsWith(".txt") }?.sortedByDescending { it.lastModified() }.orEmpty()

    fun prune(context: Context) = saved(context).drop(MAX_FILES).forEach { it.delete() }

    /** Kopia w katalogu Pobrane. Od Androida 10 nie wymaga żadnego pozwolenia; starszy zwraca false i zostaje „Udostępnij”. */
    fun copyToDownloads(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try { resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) } catch (_: RuntimeException) { null } ?: return false
        return try {
            (resolver.openOutputStream(uri) ?: throw IOException("no stream")).use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType(MIME).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, null)
    }
}
