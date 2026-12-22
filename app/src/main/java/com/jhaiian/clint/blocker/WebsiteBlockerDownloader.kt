package com.jhaiian.clint.blocker

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.logs.BrowserLogs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

object WebsiteBlockerDownloader {
    private const val MAX_LIST_BYTES = 64L * 1024 * 1024
    private val client = OkHttpClient.Builder().followSslRedirects(false).build()

    sealed class Result {
        data class Success(val etag: String?, val lastModified: String?, val bytesWritten: Long) : Result()
        object NotModified : Result()
        data class Failure(@StringRes val messageRes: Int, val httpCode: Int? = null) : Result() {
            fun displayMessage(context: Context): String =
                httpCode?.let { context.getString(messageRes, it) } ?: context.getString(messageRes)
        }
    }

    suspend fun download(
        url: String,
        destination: File,
        etag: String?,
        lastModified: String?,
        onProgress: (bytesRead: Long, contentLength: Long) -> Unit
    ): Result = withContext(Dispatchers.IO) {
        try {
            val requestBuilder = Request.Builder().url(url)
            if (!etag.isNullOrBlank()) requestBuilder.header("If-None-Match", etag)
            if (!lastModified.isNullOrBlank()) requestBuilder.header("If-Modified-Since", lastModified)

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 304) return@withContext Result.NotModified
                if (!response.isSuccessful) return@withContext Result.Failure(R.string.website_blocker_download_http_failed, response.code)

                val body = response.body
                val contentLength = body.contentLength()
                if (contentLength > MAX_LIST_BYTES) {
                    return@withContext Result.Failure(R.string.website_blocker_download_failed)
                }
                val tempFile = File(destination.parentFile, "${destination.name}.tmp")

                var bytesRead = 0L
                try {
                    body.byteStream().use { input ->
                        tempFile.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                bytesRead += read
                                if (bytesRead > MAX_LIST_BYTES) throw java.io.IOException("List too large")
                                output.write(buffer, 0, read)
                                onProgress(bytesRead, contentLength)
                            }
                        }
                    }

                    java.nio.file.Files.move(
                        tempFile.toPath(), destination.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (e: Exception) {
                    tempFile.delete()
                    throw e
                }

                Result.Success(
                    etag = response.header("ETag"),
                    lastModified = response.header("Last-Modified"),
                    bytesWritten = bytesRead
                )
            }
        } catch (e: Exception) {
            BrowserLogs.error("blokada stron, pobieranie listy", e)
            Log.w("WebsiteBlocker", "List download failed: ${e.javaClass.simpleName}")
            Result.Failure(R.string.website_blocker_download_failed)
        }
    }
}
