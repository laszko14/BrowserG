package com.jhaiian.clint.browser.logs

/** Opis błędów i zacięć bez treści komunikatów, bo w nich bywają adresy. Zostaje rodzaj i miejsce w kodzie. */
internal object LogStacks {
    private const val OWN = "com.jhaiian.clint."
    private const val OWN_FRAMES = 4

    fun describe(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.take(4).map { it.javaClass.name.substringAfterLast('.') }.toList()
        val from = place(generateSequence(error) { it.cause }.take(4).map { it.stackTrace }.firstOrNull { it.any(::isOwn) } ?: error.stackTrace)
        return chain.distinct().joinToString(" < ") + if (from.isEmpty()) "" else " w $from"
    }

    /** Najczęstsze miejsce z próbek głównego wątku i liczba próbek, które je pokazały. */
    fun commonPlace(samples: List<Array<StackTraceElement>>): Pair<String, Int>? =
        samples.map(::place).filter { it.isNotEmpty() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.toPair()

    /** Gdzie dokładnie wątek stoi, a potem funkcje BrowserG, które do tego doprowadziły. */
    fun place(stack: Array<StackTraceElement>): String {
        val own = stack.filter(::isOwn).map(::name).distinct().take(OWN_FRAMES)
        val top = stack.firstOrNull()?.let(::name) ?: return ""
        return (listOf(top) + own).distinct().joinToString(" < ")
    }

    private fun isOwn(frame: StackTraceElement) = frame.className.startsWith(OWN) && !frame.className.startsWith(OWN + "browser.logs.")

    private fun name(frame: StackTraceElement): String {
        val type = frame.className.substringAfterLast('.')
        return if (isOwn(frame) && frame.lineNumber > 0) "$type.${frame.methodName}:${frame.lineNumber}" else "$type.${frame.methodName}"
    }
}

/** Zlicza powtarzające się błędy: pierwszy wpis od razu, kolejne razem przy [drain]. */
internal class ErrorCounter(private val limit: Int = 500) {
    private val counts = LinkedHashMap<String, Int>()
    private val seen = HashSet<String>()

    /** Czy to pierwsze wystąpienie, które trzeba zapisać od razu. */
    @Synchronized
    fun first(key: String): Boolean {
        if (seen.size < limit && seen.add(key)) return true
        if (key in counts || counts.size < limit) counts[key] = (counts[key] ?: 0) + 1
        return false
    }

    @Synchronized
    fun drain(): List<Pair<String, Int>> = counts.toList().also { counts.clear() }

    @Synchronized
    fun clear() {
        counts.clear()
        seen.clear()
    }
}
