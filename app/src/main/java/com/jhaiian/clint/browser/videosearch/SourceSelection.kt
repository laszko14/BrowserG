package com.jhaiian.clint.browser.videosearch

/** Wybór stron nad wynikami; null to wszystkie włączone. Bez zależności od Androida. */
internal object SourceSelection {
    /** Dotknięcie: tylko ta strona, a dotknięcie jedynej wybranej wraca do wszystkich. */
    fun tap(id: String, current: Set<String>?, enabled: Set<String>): Set<String>? {
        val now = known(current, enabled)
        return if (id !in enabled || enabled.size == 1 || now == setOf(id)) null else setOf(id)
    }

    /** Zaznaczone w oknie stron; komplet i brak zaznaczenia to wszystkie. */
    fun of(ids: Set<String>, enabled: Set<String>): Set<String>? = known(ids, enabled)?.takeIf { it != enabled }

    /** Wybór bez stron, które usunięto albo wyłączono; pusty to wszystkie. */
    fun known(current: Set<String>?, enabled: Set<String>): Set<String>? = current?.filterTo(LinkedHashSet()) { it in enabled }?.takeIf { it.isNotEmpty() }
}
