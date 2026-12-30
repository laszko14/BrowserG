package com.jhaiian.clint.browser.delegates

internal const val MAX_LIVE_BACKGROUND_TABS = 2
private const val GIB = 1024L * 1024L * 1024L

/** Ile kart w tle zostaje wczytanych w trybie „Auto”. [totalMem] równe 0 to brak danych o telefonie. */
internal fun autoLiveTabBudget(lowRam: Boolean, totalMem: Long): Int =
    if (lowRam || totalMem in 1 until 3 * GIB) 1 else MAX_LIVE_BACKGROUND_TABS

/** Czy telefonowi kończy się pamięć. Próg jest wyższy niż systemowy, żeby zdążyć przed zamykaniem procesów stron. */
internal fun isMemoryTight(availMem: Long, threshold: Long, totalMem: Long, lowMemory: Boolean): Boolean =
    lowMemory || totalMem > 0 && availMem < maxOf(threshold * 2, totalMem / 12)
