package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Rodzaj szukania odpowiadający działowi strony i odwrotnie; tytuł działu nie ma. */
internal val PartKind.section: SectionKind? get() = when (this) {
    PartKind.PERSON -> SectionKind.PERSON
    PartKind.TAG -> SectionKind.TAG
    PartKind.STUDIO -> SectionKind.STUDIO
    PartKind.CATEGORY -> SectionKind.CATEGORY
    PartKind.TITLE, PartKind.EXCLUDED -> null
}

/** Reguły wyboru rodzajów i pozycji spisu przy wybranych stronach. Bez Androida. */
internal object KindRules {
    /** Przyciski do pokazania. [started]: wybrano już coś innego, więc rodzajem podawanym tylko przy filmach da się zawęzić. */
    fun visible(abilities: List<Map<SectionKind, KindAbility>>, started: Boolean): List<PartKind> =
        SiteAbilities.visible(abilities, started).let { on -> PartKind.FILTERS.filter { k -> k.section.let { it == null || it in on } } }

    /** Etykiety, które na wybranych stronach coś znaczą; bez żadnej takiej zostają wszystkie, żeby było czego szukać. */
    fun usable(chips: List<SearchChip>, abilities: List<Map<SectionKind, KindAbility>>): List<SearchChip> =
        chips.filterNot { unsupported(it, chips, abilities) }.let { left -> if (left.none { it.kind != PartKind.EXCLUDED }) chips else left }

    fun unsupported(chip: SearchChip, chips: List<SearchChip>, abilities: List<Map<SectionKind, KindAbility>>): Boolean {
        val section = chip.kind.section ?: return false
        return section !in SiteAbilities.visible(abilities, started = chips.any { it.kind != chip.kind && it.kind != PartKind.EXCLUDED })
    }

    /** Czy o rodzaju nic nie wiadomo na żadnej z wybranych stron. */
    fun unchecked(kind: PartKind, abilities: List<Map<SectionKind, KindAbility>>): Boolean {
        val section = kind.section ?: return false
        return abilities.isNotEmpty() && abilities.all { a -> a[section].let { it == null || (it.start == Ability.UNKNOWN && it.narrow != Ability.YES) } }
    }

    /** Pozycje spisów [catalogs] z wpisanym tekstem; ta sama nazwa z kilku stron jest raz, z łączną liczbą filmów. Początek nazwy ma pierwszeństwo. */
    fun listed(catalogs: List<SiteCatalog>, kind: SectionKind, typed: String, used: Set<String>, max: Int): List<TagCount> {
        val out = LinkedHashMap<String, TagCount>()
        val single = catalogs.size == 1
        catalogs.forEach { c -> c.entries(kind).forEach { e -> out[e.key] = out[e.key]?.let { it.copy(count = it.count + e.count) } ?: TagCount(e.name, e.count) } }
        val all = out.entries.asSequence().filter { it.key !in used && it.key.isNotEmpty() }.map { it.value }.toList()
        val sorted = if (single) all else all.sortedByDescending { it.count }
        if (typed.isEmpty()) return sorted.take(max)
        val (first, rest) = sorted.map { it to VideoSearchMatcher.normalize(it.name) }.filter { typed in it.second }.partition { it.second.startsWith(typed) }
        return (first + rest).map { it.first }.take(max)
    }
}

/** Spisy i karty możliwości stron na ekranie szukania. Stan zmienia się tylko na głównym wątku. */
internal class SiteOptions(private val prefs: SharedPreferences) {
    private var abilities by mutableStateOf<Map<String, Map<SectionKind, KindAbility>>>(emptyMap())
    private var catalogs by mutableStateOf<Map<String, SiteCatalog>>(emptyMap())
    /** Strona, której spis jest właśnie czytany, i strony, których spisu nie udało się odczytać. */
    var reading by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Wczytuje zapamiętane spisy stron [sources] i liczy ich karty od nowa, np. po zmianie ustawień. */
    suspend fun load(sources: List<SearchSource>) {
        catalogs = sources.mapNotNull { s -> SiteCatalogs.load(s.id)?.let { s.id to it } }.toMap()
        refresh(sources)
    }

    fun refresh(sources: List<SearchSource>) { abilities = sources.associate { it.id to SiteCatalogs.abilities(prefs, it) } }

    /** Czyta brakujący albo stary spis wybranej strony; [again]: na prośbę użytkownika, także świeży. */
    fun read(source: SearchSource, engine: VideoSearchEngine?, again: Boolean, onLog: (String, String) -> Unit) {
        if (engine == null || reading == source.id || (!again && !SiteCatalogs.due(source.id, System.currentTimeMillis()))) return
        reading = source.id
        failed = failed - source.id
        engine.readCatalog(source, again, onLog) { found ->
            if (reading == source.id) reading = null
            if (found == null) failed = failed + source.id else catalogs = catalogs + (source.id to found)
            abilities = abilities + (source.id to SiteCatalogs.abilities(prefs, source))
        }
    }

    /** Ekran zniknął, więc odczytu już nie ma. */
    fun stop() { reading = null }

    fun of(sources: List<SearchSource>): List<Map<SectionKind, KindAbility>> = sources.mapNotNull { abilities[it.id] }

    fun catalogs(sources: List<SearchSource>): List<SiteCatalog> = sources.mapNotNull { catalogs[it.id] }

    fun clear() {
        catalogs = emptyMap()
        failed = emptySet()
    }
}
