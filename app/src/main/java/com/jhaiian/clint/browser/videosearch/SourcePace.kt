package com.jhaiian.clint.browser.videosearch

/**
 * Tempo czytania stron filmów jednego serwisu: ile naraz i jak często zaczynać następną. Przyspiesza, gdy serwer odpowiada
 * sprawnie, a po błędzie zwalnia do jednej strony i pamięta, przy ilu naraz serwer odmówił ([ceiling]). Bez zależności od Androida.
 */
internal class SourcePace {
    var parallel = START
        private set
    /** Odstęp między początkami kolejnych pobrań. */
    var gapMs = GAP_MS
        private set
    /** Do tylu naraz wolno przyspieszyć: połowa tego, przy czym serwer zawiódł; po długiej dobrej passie rośnie. */
    var ceiling = MAX
        private set
    private var best = Long.MAX_VALUE
    private var good = 0
    /** Dobre odpowiedzi od ostatniego błędu. */
    private var calm = 0

    /** Strona odebrana w [ms]. */
    fun ok(ms: Long) {
        best = minOf(best, ms)
        calm++
        if (ms > SLOW_MS && ms > best * SLOW_TIMES) {
            good = 0
            parallel = maxOf(1, parallel - 1)
            gapMs = maxOf(gapMs, GAP_MS)
            return
        }
        if (calm % RAISE_AFTER == 0 && ceiling < MAX) ceiling++
        if (++good < STEP) return
        good = 0
        if (gapMs > GAP_MS) gapMs = maxOf(GAP_MS, gapMs / 2) else if (parallel < ceiling) parallel++ else gapMs = maxOf(FAST_GAP_MS, gapMs * 2 / 3)
    }

    /** Błąd serwera albo kolejny brak odpowiedzi. Pojedyncze zerwane połączenie ([lost]) po dobrej passie to zwykle sieć telefonu, więc zwalniamy tylko trochę. */
    fun failed(lost: Boolean = false) {
        val once = lost && calm >= STEP
        // Kilka stron pobieranych naraz zawodzi razem; to jeden błąd, a nie kilka.
        if (!once && calm > 0) ceiling = maxOf(1, minOf(ceiling, parallel) / 2)
        good = 0
        calm = 0
        if (once) {
            parallel = maxOf(1, parallel / 2)
            gapMs = maxOf(gapMs, LOST_GAP_MS)
            return
        }
        parallel = 1
        gapMs = SAFE_GAP_MS
    }

    companion object {
        const val START = 4
        const val MAX = 8
        const val GAP_MS = 40L
        /** Najkrótszy odstęp, dopiero gdy przy [MAX] naraz serwer nadal odpowiada szybko. */
        const val FAST_GAP_MS = 15L
        const val LOST_GAP_MS = 160L
        const val SAFE_GAP_MS = 800L
        /** Po tylu dobrych odpowiedziach z rzędu tempo rośnie o krok. */
        const val STEP = 3
        /** Po tylu dobrych odpowiedziach bez błędu wolno spróbować o jedną stronę więcej naraz. */
        const val RAISE_AFTER = 40
        private const val SLOW_MS = 1_500L
        private const val SLOW_TIMES = 3
    }
}
