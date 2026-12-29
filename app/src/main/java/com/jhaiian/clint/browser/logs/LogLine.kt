package com.jhaiian.clint.browser.logs

import java.util.Locale

/** Rodzaj wpisu. [kept]: wpisy, które zostają, gdy plik dojdzie do limitu. */
internal enum class LogKind(val label: String, val kept: Boolean = false) {
    INFO("INFO", kept = true),
    MARK("ZNACZNIK", kept = true),
    STALL("ZACIECIE", kept = true),
    ERROR("BLAD", kept = true),
    CRASH("AWARIA", kept = true),
    PLAYER("ODTWARZACZ", kept = true),
    ACTION("DZIALANIE"),
    PAGE("STRONA"),
    FRAMES("KLATKI"),
    UI("INTERFEJS"),
    NETWORK("SIEC"),
    VIDEO("FILM"),
    SYSTEM("SYSTEM")
}

/** Jedna linia pliku: czas od początku zapisu, „!” przy problemie, rodzaj, karta i treść. */
internal object LogLine {
    private const val KIND_WIDTH = 10
    private const val TAB_WIDTH = 4
    private const val MAX_TEXT = 700
    private val TIME = Regex("""^(\d{2,}):(\d{2})\.(\d{3}) """)
    private val PARTS = Regex("""^\d{2,}:\d{2}\.\d{3} ([! ]) (\S+) +(\S+) +(.*)$""")

    class Parts(val problem: Boolean, val kind: String, val tab: String, val text: String)

    fun format(atMs: Long, kind: LogKind, tab: String?, text: String, problem: Boolean): String {
        val at = atMs.coerceAtLeast(0)
        val time = String.format(Locale.ROOT, "%02d:%02d.%03d", at / 60_000, at / 1000 % 60, at % 1000)
        val clean = LogCleaner.clean(text).take(MAX_TEXT)
        return "$time ${if (problem) '!' else ' '} ${kind.label.padEnd(KIND_WIDTH)} ${(tab ?: "-").padEnd(TAB_WIDTH)} $clean"
    }

    fun timeOf(line: String): Long? {
        val (minutes, seconds, millis) = TIME.find(line)?.destructured ?: return null
        return (minutes.toLongOrNull() ?: return null) * 60_000 + seconds.toLong() * 1000 + millis.toLong()
    }

    fun parse(line: String): Parts? {
        val (flag, kind, tab, text) = PARTS.find(line)?.destructured ?: return null
        return Parts(flag == "!", kind, tab, text)
    }
}

/**
 * Ostatnia zapora przed zapisem do pliku. Miejsca, które tworzą wpisy, i tak nie podają adresów ani treści
 * komunikatów, ale gdyby coś się przedostało, tutaj znika.
 */
internal object LogCleaner {
    private val ADDRESS = Regex("""\b[a-z][a-z0-9+.-]{1,20}://\S+|\b(?:data|blob|about|javascript|content):\S+""", RegexOption.IGNORE_CASE)
    private val MAIL = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
    private val HOST = Regex(
        """(?<![\w.])(?:[a-z0-9-]+\.)+(?:com|net|org|info|biz|xxx|porn|sex|tube|video|live|online|site|app|dev|io|co|me|tv|cc|to|ws|fm|gg|xyz|club|top|vip|pro|eu|pl|de|uk|fr|es|it|nl|cz|sk|ru|ua|jp|cn|kr|in|br|us|ca|au)(?![\w.]*\w)(?:[:/]\S*)?""",
        RegexOption.IGNORE_CASE
    )
    private val IP = Regex("""(?<![\d.])\d{1,3}(?:\.\d{1,3}){3}(?![\d.])(?:[:/]\S*)?""")
    private val SECRET = Regex("""\b(cookie|set-cookie|authorization|token|signature|password|passwd|session|api_?key)\s*[=:]\s*\S.*""", RegexOption.IGNORE_CASE)
    private val LONG_TOKEN = Regex("""(?<![\w.$])(?=[A-Za-z_-]*\d)[A-Za-z0-9_-]{28,}(?![\w.$])""")

    fun clean(text: String): String = text
        .replace(Regex("""[\r\n\t]+"""), " ")
        .replace(ADDRESS, "[adres]")
        .replace(MAIL, "[adres]")
        .replace(HOST, "[adres]")
        .replace(IP, "[adres]")
        .replace(SECRET) { "${it.groupValues[1]}=[ukryte]" }
        .replace(LONG_TOKEN, "[ukryte]")
        .trim()
}

/** Krótkie oznaczenia zamiast kart i stron. Prawdziwe nazwy zostają tylko w pamięci, do końca zapisu. */
internal class LogAliases(private val prefix: String, private val limit: Int = 2000) {
    private val names = HashMap<String, String>()
    private var next = 1

    @Synchronized
    fun of(key: String): String {
        names[key]?.let { return it }
        if (names.size >= limit) return prefix + "inna"
        return (prefix + next++).also { names[key] = it }
    }

    @Synchronized
    fun clear() {
        names.clear()
        next = 1
    }
}
