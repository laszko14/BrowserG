package com.jhaiian.clint.browser.logs

/** Jedna linia z raportu awarii: wersja, rodzaj i przyczyna albo miejsce w kodzie, bez treści komunikatu wyjątku. */
internal object CrashSummary {
    private const val MAX_REASON = 160
    private val EXCEPTION = Regex("""^((?:[a-zA-Z_][\w$]*\.)+[A-Z][\w$]*)(?::.*)?$""")

    fun of(report: String): String {
        val lines = report.lines()
        fun field(name: String) = lines.firstOrNull { it.startsWith(name) && ':' in it }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() && it != "unknown" && it != "-" }
        val stack = lines.indexOfFirst { "STACK TRACE ---" in it }.let { if (it < 0) emptyList() else lines.drop(it + 1) }
        val type = stack.firstNotNullOfOrNull { EXCEPTION.find(it.trim()) }?.groupValues?.get(1)?.substringAfterLast('.')
        val place = stack.map { it.trim() }.firstOrNull { it.startsWith("at com.jhaiian.") }?.removePrefix("at ")?.substringBefore('(')?.split('.')?.takeLast(2)?.joinToString(".")
        return listOfNotNull(
            field("App Version")?.let { "wersja $it" },
            when {
                "COROUTINE EXCEPTION" in report -> "zadanie w tle"
                "ENGINE CRASH" in report -> "silnik"
                "CONTENT PROCESS KILLED" in report -> "proces strony zamknięty przez Androida, zwykle brak pamięci"
                else -> "aplikacja"
            },
            field("Process Type")?.let { "proces $it" },
            field("Crash Reason")?.take(MAX_REASON),
            type,
            place?.let { "w $it" }
        ).joinToString()
    }
}
