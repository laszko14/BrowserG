package com.jhaiian.clint.browser.logs

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.jhaiian.clint.crash.CrashHandler

/** Dlaczego Android zamknął procesy BrowserG i ile jest raportów awarii. */
internal object LogExits {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val MAX = 12
    private const val MAX_REPORT = 40_000

    fun recent(context: Context, now: Long): List<String> = collect(context, now - DAY_MS) { "${(now - it) / 60_000} min przed zapisem" }

    fun since(context: Context, from: Long): List<String> = collect(context, from) { "${(it - from) / 1000} s od początku zapisu" }

    private fun collect(context: Context, from: Long, time: (Long) -> String): List<String> {
        val reports = CrashHandler.getCrashFiles(context).filter { it.lastModified() >= from }
        val described = reports.take(MAX).map { "raport awarii: ${runCatching { CrashSummary.of(it.readText().take(MAX_REPORT)) }.getOrDefault("nieczytelny")}, ${time(it.lastModified())}" } +
            listOfNotNull((reports.size - MAX).takeIf { it > 0 }?.let { "raport awarii: jeszcze $it starszych" })
        return (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) exits(context, from, time) else emptyList()) + described
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exits(context: Context, from: Long, time: (Long) -> String): List<String> =
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, MAX)
            .filter { it.timestamp >= from }
            .map {
                // Android często nie zna już pamięci zamkniętego procesu i podaje zero.
                val memory = maxOf(it.pss, it.rss) / 1024
                "zamknięty proces ${processLabel(it.processName)}, ${reason(it.reason)}, ${if (memory > 0) "pamięć $memory MB, " else ""}ważność ${it.importance}, ${time(it.timestamp)}"
            }

    /** Krótka nazwa procesu: silnik dopisuje do niej ustawienia i klasę usługi, a tak długą log by ukrył. */
    internal fun processLabel(name: String): String {
        val own = name.substringAfter(':', "").substringBefore(':').substringBefore("_disable_")
        return if (own.isEmpty()) "główny" else if (own.contains("tab", ignoreCase = true) || own.contains("isolated", ignoreCase = true)) "strony ($own)" else own
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun reason(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_ANR -> "aplikacja nie odpowiadała (ANR)"
        ApplicationExitInfo.REASON_CRASH -> "błąd aplikacji"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "błąd silnika"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "brak pamięci"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "za duże zużycie zasobów"
        ApplicationExitInfo.REASON_EXIT_SELF -> "zamknął się sam"
        ApplicationExitInfo.REASON_SIGNALED -> "zatrzymany przez system"
        ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "zamknięty przez użytkownika"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "padł proces, z którym był związany"
        else -> "powód $code"
    }
}
