package com.jhaiian.clint.browser.logs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Zapis jednego nagrania w [dir]. Zwykłe wpisy trafiają do kolejnych części i najstarsza część znika po przekroczeniu
 * limitu, a ważne (zacięcia, błędy, awarie, znaczniki) mają własny plik i zostają. [merge] składa z tego jeden plik.
 * Wpisy są w plikach od razu po [flush], więc przetrwają awarię aplikacji. Używać z jednego wątku.
 */
internal class LogStore(
    private val dir: File,
    private val partBytes: Long = 512L * 1024,
    private val maxParts: Int = 7,
    private val keptBytes: Long = 768L * 1024
) {
    private val keptFile = File(dir, KEPT)
    private val partBuffer = StringBuilder()
    private val keptBuffer = StringBuilder()
    private var part = parts().maxOfOrNull { numberOf(it) } ?: 1
    private var partSize = partFile(part).length()
    private var keptSize = keptFile.length()

    init {
        dir.mkdirs()
    }

    fun add(line: String, kept: Boolean) {
        val bytes = line.length + 1L
        if (kept && keptSize + bytes <= keptBytes) {
            keptBuffer.append(line).append('\n')
            keptSize += bytes
            return
        }
        if (partSize > 0 && partSize + bytes > partBytes) {
            flush()
            part++
            partSize = 0
            parts().sortedByDescending(::numberOf).drop(maxParts - 1).forEach {
                if (it.delete()) File(dir, DROPPED).writeText("1")
            }
        }
        partBuffer.append(line).append('\n')
        partSize += bytes
    }

    fun flush() {
        append(keptFile, keptBuffer)
        append(partFile(part), partBuffer)
    }

    private fun append(file: File, buffer: StringBuilder) {
        if (buffer.isEmpty()) return
        try {
            FileOutputStream(file, true).use { it.write(buffer.toString().toByteArray()) }
        } catch (_: IOException) {
            // Brak miejsca w telefonie: zapis nie może przerwać działania przeglądarki.
        }
        buffer.clear()
    }

    /** Składa nagranie w [target]: [header], podsumowanie i wszystkie wpisy po kolei. */
    fun merge(header: List<String>, target: File) {
        flush()
        val kept = lines(keptFile)
        val rest = parts().sortedBy(::numberOf).flatMap(::lines)
        // Wpisy obu plików są już prawie po kolei, a sortowanie zachowuje kolejność tych z tą samą chwilą.
        val all = (kept + rest).map { (LogLine.timeOf(it) ?: 0L) to it }.sortedBy { it.first }.map { it.second }
        val temporary = File(target.parentFile, target.name + ".tmp")
        temporary.bufferedWriter().use { out ->
            header.forEach { out.appendLine(it) }
            if (File(dir, DROPPED).exists()) out.appendLine("Limit pliku: najstarsze zwykłe wpisy zostały usunięte.")
            out.appendLine()
            LogSummary.of(all).forEach { out.appendLine(it) }
            out.appendLine()
            all.forEach { out.appendLine(it) }
        }
        if (!temporary.renameTo(target)) throw IOException("rename")
    }

    // Awaria mogła uciąć ostatnią linię, więc linie bez czasu odpadają.
    private fun lines(file: File): List<String> =
        if (file.isFile) file.readLines().filter { LogLine.parse(it) != null } else emptyList()

    private fun parts(): List<File> = dir.listFiles { file -> PART.matches(file.name) }?.toList().orEmpty()
    private fun partFile(number: Int) = File(dir, "czesc-$number.log")
    private fun numberOf(file: File) = PART.find(file.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private companion object {
        const val KEPT = "wazne.log"
        const val DROPPED = "obciete"
        val PART = Regex("""czesc-(\d{1,9})\.log""")
    }
}

/** Skrót na początku pliku: ile było problemów każdego rodzaju i co powtarzało się najczęściej. */
internal object LogSummary {
    private const val TOP = 8
    private val NUMBER = Regex("""\d+(?:[.,]\d+)?""")
    private val REPEAT = Regex(""", (\d{1,9}) razy$""")

    fun of(lines: List<String>): List<String> {
        val parsed = lines.mapNotNull(LogLine::parse)
        val out = mutableListOf("PODSUMOWANIE")
        val problems = parsed.filter { it.problem }
        if (problems.isEmpty()) out += "Problemów: 0"
        else {
            val byKind = problems.groupBy { it.kind }.entries.sortedByDescending { it.value.size }
            out += "Problemów: ${problems.size} (${byKind.joinToString { "${it.key} ${it.value.size}" }})"
        }
        top(out, "Najczęstsze miejsca zacięć", parsed.filter { it.kind == LogKind.STALL.label && " · " in it.text }) { it.text.substringAfter(" · ") }
        top(out, "Najczęstsze błędy", parsed.filter { it.kind == LogKind.ERROR.label }) { it.text.replace(REPEAT, "") }
        top(out, "Najczęstsze problemy z siecią", problems.filter { it.kind == LogKind.NETWORK.label }) { it.text.replace(NUMBER, "#") }
        top(out, "Odtwarzacze stron", parsed.filter { it.kind == LogKind.PLAYER.label && " · wynik" in it.text }) { it.text.split(" · ").take(3).joinToString(" · ") }
        out += "Wpisów: ${parsed.size}"
        return out
    }

    private fun top(out: MutableList<String>, title: String, entries: List<LogLine.Parts>, key: (LogLine.Parts) -> String) {
        if (entries.isEmpty()) return
        out += "$title:"
        entries.groupBy(key).mapValues { (_, group) -> group.sumOf { REPEAT.find(it.text)?.groupValues?.get(1)?.toInt() ?: 1 } }
            .entries.sortedByDescending { it.value }.take(TOP)
            .forEach { out += "  ${it.value} x ${it.key}" }
    }
}
