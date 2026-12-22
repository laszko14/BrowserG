package com.jhaiian.clint.browser.videosearch

import kotlin.math.roundToLong

/**
 * Czasy jednej strony od dotknięcia „Szukaj”, w milisekundach, do logu diagnostycznego. Pokazują, gdzie mija czas:
 * w kolejce, przy starcie karty, w sieci, na liście filmów czy dopiero na reklamach. Bez adresów i treści.
 *
 * [clickAt] i pozostałe czasy aplikacji są z zegara działania telefonu, a czasy strony z zegara kalendarzowego,
 * więc [wallClickAt] to ta sama chwila na tym drugim zegarze.
 */
internal class SourceTiming(private val clickAt: Long, private val wallClickAt: Long) {
    private val marks = LinkedHashMap<String, Long>()

    /** Zapisuje chwilę [at] pod nazwą [name]; liczy się pierwszy zapis. */
    fun mark(name: String, at: Long) { marks.putIfAbsent(name, at - clickAt) }

    fun get(name: String): Long? = marks[name]

    /** Czasy z Navigation Timing: początek [origin] (zegar kalendarzowy) i przesunięcia względem niego; 0 = jeszcze nieznane. */
    fun page(origin: Double, firstByte: Double, dom: Double, complete: Double) {
        if (origin <= 0) return
        // Każdy dokument (np. po przekierowaniu skryptem) nadpisuje poprzedni: liczy się ten, z którego są wyniki.
        val base = origin.roundToLong() - wallClickAt
        marks[START] = base
        listOf(NAV to firstByte, DOM to dom, COMPLETE to complete).forEach { (name, at) ->
            if (at > 0) marks[name] = base + at.roundToLong() else marks.remove(name)
        }
    }

    /** Wiersz logu; „-” oznacza, że do tej chwili nie doszło. */
    fun line(): String = "time " + ORDER.joinToString(" ") { "$it=${marks[it] ?: "-"}" }

    companion object {
        const val QUEUE = "queue"
        const val TAB = "tab"
        const val START = "start"
        const val NAV = "nav"
        const val DOM = "dom"
        const val CARDS = "cards"
        const val COMPLETE = "complete"
        const val ACCEPT = "accept"
        const val FIRST = "first"
        const val SETTLED = "settled"
        const val END = "end"
        private val ORDER = listOf(QUEUE, TAB, START, NAV, DOM, CARDS, COMPLETE, ACCEPT, FIRST, SETTLED, END)
    }
}
