package com.jhaiian.clint.crash

import android.content.Context
import android.util.Log
import com.jhaiian.clint.browser.logs.BrowserLogs
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CancellationException
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Shared handler for coroutines that have no own try/catch. Logs the exception and stores a
 * diagnostic report instead of letting it reach the thread's uncaught handler (process crash).
 */
object AppCoroutineExceptionHandler {
    @Volatile
    private var appContext: Context? = null

    fun install(context: Context) {
        appContext = context.applicationContext
    }

    val handler: CoroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        Log.e("BrowserG", "Unhandled coroutine exception", throwable)
        BrowserLogs.error("zadanie w tle", throwable)
        val context = appContext ?: return@CoroutineExceptionHandler
        runCatching {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val body = buildString {
                appendLine("============================")
                appendLine("BrowserG NON-FATAL COROUTINE EXCEPTION")
                appendLine("============================")
                CrashHandler.buildDeviceInfo(context).lines().forEach { appendLine(it) }
                appendLine()
                appendLine("--- STACK TRACE ---")
                appendLine(sw.toString())
            }
            CrashHandler.saveReport(context, body)
        }
    }
}
