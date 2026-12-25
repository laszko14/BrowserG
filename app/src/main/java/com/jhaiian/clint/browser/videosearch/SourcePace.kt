package com.jhaiian.clint.browser.videosearch

/**
 * Tempo czytania stron filmów jednego serwisu: ile naraz i jak często zaczynać następną. Przyspiesza, gdy serwer odpowiada
 * sprawnie, a po błędzie albo wyraźnie wolniejszych odpowiedziach zwalnia do jednej strony. Bez zależności od Androida.
 */
internal class SourcePace {
    var parallel = START
        private set
    /** Odstęp między początkami kolejnych pobrań. */
    var gapMs = GAP_MS
        private set
    private var best = Long.MAX_VALUE
    private var good = 0

    /** Strona odebrana w [ms]. */
    fun ok(ms: Long) {
        best = minOf(best, ms)
        if (ms > SLOW_MS && ms > best * SLOW_TIMES) {
            good = 0
            parallel = maxOf(1, parallel - 1)
            gapMs = maxOf(gapMs, GAP_MS)
            return
        }
        if (++good < STEP) return
        good = 0
        if (gapMs > GAP_MS) gapMs = maxOf(GAP_MS, gapMs / 2) else if (parallel < MAX) parallel++ else gapMs = maxOf(FAST_GAP_MS, gapMs * 2 / 3)
    }

    /** Brak odpowiedzi albo błąd serwera. */
    fun failed() {
        good = 0
        parallel = 1
        gapMs = SAFE_GAP_MS
    }

    companion object {
        const val START = 2
        const val MAX = 4
        const val GAP_MS = 120L
        /** Najkrótszy odstęp, dopiero gdy przy [MAX] naraz serwer nadal odpowiada szybko. */
        const val FAST_GAP_MS = 50L
        const val SAFE_GAP_MS = 1_200L
        /** Po tylu dobrych odpowiedziach z rzędu tempo rośnie o krok. */
        const val STEP = 4
        private const val SLOW_MS = 1_500L
        private const val SLOW_TIMES = 3
    }
}
