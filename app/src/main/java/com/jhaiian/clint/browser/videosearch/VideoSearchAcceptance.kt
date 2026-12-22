package com.jhaiian.clint.browser.videosearch

/** Co zrobić z odczytem strony: czekać dalej, pokazać pierwsze wyniki już teraz albo uznać stronę za gotową. */
internal enum class PageVerdict { WAIT, EARLY, DONE }

/**
 * Reguła szybkiego przyjmowania wyników. Lista filmów jest zwykle gotowa dużo wcześniej niż cała strona, bo tę opóźniają
 * reklamy i ramki. Dlatego lista, która przez chwilę się nie zmienia, jest pokazywana od razu ([PageVerdict.EARLY], raz na
 * stronę), a ostateczny odczyt ([PageVerdict.DONE]) dokłada to, co strona dopisała później.
 *
 * Strona bez filmów kończy się tak ostrożnie jak dotąd: dopiero po pełnym wczytaniu i dłuższej ciszy.
 * Czysta logika; czasy w milisekundach z jednego zegara.
 */
internal class PageAcceptance(private val startedAt: Long) {
    private var key = ""
    private var keySince = startedAt
    private var completeSince = NEVER
    private var earlyAt = NEVER
    private var count = 0
    private var quiet = 0L

    /** Nowy odczyt strony: [doc] to identyfikator dokumentu, [quiet] czas od ostatniej zmiany jej zawartości. */
    fun read(now: Long, doc: String, count: Int, lastUrl: String, complete: Boolean, quiet: Long) {
        val k = "$doc\n$count\n$lastUrl"
        if (k != key) { key = k; keySince = now }
        if (!complete) completeSince = NEVER else if (completeSince == NEVER) completeSince = now
        this.count = count
        this.quiet = quiet
    }

    /** Decyzja na podstawie ostatniego odczytu; [challenge]: serwer pokazał wyzwanie dla przeglądarki, które może zaraz zniknąć. */
    fun verdict(now: Long, challenge: Boolean): PageVerdict {
        if (key.isEmpty()) return PageVerdict.WAIT
        val complete = completeSince != NEVER
        val stableComplete = if (complete) now - maxOf(keySince, completeSince) else 0L
        if (count == 0) {
            val done = complete && !challenge && now - startedAt >= EMPTY_MIN_MS && (quiet >= EMPTY_QUIET_MS || stableComplete >= EMPTY_QUIET_MS)
            return if (done) PageVerdict.DONE else PageVerdict.WAIT
        }
        if (complete && (quiet >= QUIET_MS || stableComplete >= STABLE_MS)) return PageVerdict.DONE
        if (now - keySince < EARLY_STABLE_MS) return PageVerdict.WAIT
        if (earlyAt == NEVER) { earlyAt = now; return PageVerdict.EARLY }
        return if (now - earlyAt >= SETTLE_MS) PageVerdict.DONE else PageVerdict.WAIT
    }

    companion object {
        private const val NEVER = -1L
        /** Tyle lista filmów musi stać bez zmian, żeby pokazać ją przed końcem wczytywania. */
        const val EARLY_STABLE_MS = 300L
        /** Najdłużej tyle po pokazaniu pierwszych wyników czekamy na resztę strony. */
        const val SETTLE_MS = 3_000L
        const val QUIET_MS = 800L
        const val STABLE_MS = 1_000L
        const val EMPTY_MIN_MS = 5_000L
        const val EMPTY_QUIET_MS = 2_500L
    }
}

/** Uzupełnienia po ostatecznym odczycie: strona mogła podstawić miniaturę albo długość już po pokazaniu wyników. */
internal object EarlyResults {
    /** Wyniki z [shown], którym [later] (adres kanoniczny → miniatura i długość) daje brakujące dane; tylko zmienione. */
    fun improved(shown: Collection<SearchResult>, later: Map<String, Pair<String, Int>>): List<SearchResult> {
        val uses = shown.groupingBy { it.thumbUrl }.eachCount()
        return shown.mapNotNull { r ->
            val (thumb, duration) = later[PagePatterns.canonical(r.url)] ?: return@mapNotNull null
            // Ten sam adres przy co najmniej 3 filmach to zaślepka, jak w LightPage.
            val poor = r.thumbUrl.isEmpty() || uses.getValue(r.thumbUrl) >= 3
            val next = r.copy(
                thumbUrl = if (poor && thumb.isNotEmpty()) thumb else r.thumbUrl,
                durationSec = if (r.durationSec <= 0 && duration > 0) duration else r.durationSec
            )
            next.takeIf { it != r }
        }
    }
}
