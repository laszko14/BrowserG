package com.jhaiian.clint.browser.videosearch

/** Ekrany ustawień wyszukiwarki; [up] to ekran, na który wraca „Wstecz”. */
internal enum class SettingsPage {
    MAIN, SITES, SITE, ADVANCED, RESULTS, MERGE, SPEED;

    val up: SettingsPage?
        get() = when (this) {
            MAIN -> null
            SITE -> SITES
            ADVANCED -> SITE
            else -> MAIN
        }
}

/** Kroki przycisków „mniej” i „więcej” dla liczb, przy których 0 oznacza „bez limitu”. */
internal object NumberSteps {
    /** Najbliższa mniejsza wielokrotność [step], ale nie zero. Od „bez limitu” schodzi się do [default]. */
    fun less(value: Int, step: Int, default: Int): Int = if (value == VideoSearchPrefs.UNLIMITED) default else ((value - 1) / step * step).coerceAtLeast(1)

    /** Najbliższa większa wielokrotność [step], najwyżej [max]. */
    fun more(value: Int, step: Int, max: Int): Int = if (value == VideoSearchPrefs.UNLIMITED) value else ((value / step + 1) * step).coerceAtMost(max)
}

/** Wynik sprawdzenia strony w kilku słowach: czego nie ma, a co zawodzi. */
internal data class SiteSummary(val missing: List<CheckStep>, val partly: List<CheckStep>, val failing: List<CheckStep>, val untested: List<CheckStep>) {
    val allGood: Boolean get() = missing.isEmpty() && partly.isEmpty() && failing.isEmpty() && untested.isEmpty()

    companion object {
        fun of(results: List<CheckResult>): SiteSummary {
            fun steps(status: CheckStatus) = results.filter { it.status == status }.map { it.step }
            return SiteSummary(steps(CheckStatus.NONE), steps(CheckStatus.PART), steps(CheckStatus.FAIL), steps(CheckStatus.UNCHECKED))
        }
    }
}
