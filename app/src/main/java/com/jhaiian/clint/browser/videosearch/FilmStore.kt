package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** Dane filmu z listy wyników i z jego strony razem, bez menu serwisu. */
internal data class FilmLabels(
    val tags: List<String>, val people: List<String>, val studios: List<String>, val description: String,
    /** Nazwy są pewne albo menu strony jest już znane, więc wolno na ich podstawie wykluczyć film. */
    val settled: Boolean = true,
    /** Cały opis; [description] jest skrócony. */
    val about: String = "",
    /** Data ze strony filmu. [fakeFrom]: od tego dnia daty tej strony to chwila jej otwarcia, a nie dodania filmu. */
    val added: FilmDate? = null, val fakeFrom: Int = Int.MAX_VALUE,
    /** [allCategories]: to wszystkie kategorie filmu, a nie część z listy wyników. [ownTags]: strona ma tagi osobno od kategorii. */
    val categories: List<String> = emptyList(), val allCategories: Boolean = false, val ownTags: Boolean = false
)

/**
 * Dane odczytane ze stron filmów, zapamiętane na dłużej. Adres filmu jest zapisany jako skrót. Zapamiętane są wszystkie
 * nazwy i zdania ze strony, bo menu i reklamę serwisu da się odróżnić dopiero po kilku filmach ([menu]).
 * [old]: plik wersji 0.9.58–0.9.68, w którym były same tagi.
 */
internal class FilmStore(private val file: File, private val old: File? = null) {
    /** [full]: odczytano wszystko; bez tego z dawnego pliku znane są tylko tagi. [lacks]: pola, których WordPress nie podał, choć strona filmu może je mieć. */
    private class Entry(val at: Long, val info: FilmInfo, val full: Boolean, val lacks: Set<FilmField> = emptySet())
    /** Strona → skrót adresu → dane, od najdawniej zapisanych. */
    private val sites = HashMap<String, LinkedHashMap<String, Entry>>()
    private val menus = HashMap<String, Map<FilmField, Set<String>>>()
    /** Strona → działy ze stron jej filmów, od najdawniej widzianych. */
    private val sections = HashMap<String, LinkedHashMap<String, SectionAddress>>()
    /** Strona i rodzaj → nazwa tagu lub kategorii i jej zapis w adresie, gdy się różnią (klucze [TagIndex.key]). */
    private val aliases = HashMap<Pair<String, SectionKind>, Map<String, Set<String>>>()
    /** Strona → od którego dnia jej daty są tylko chwilą odczytu ([fakeFrom]). */
    private val fakes = HashMap<String, Int>()
    private val own = HashMap<String, Boolean>()
    private var loaded = false
    private var changed = false

    /** Czy strona filmu była już czytana na tyle, że ponowne otwarcie nic nie da dla [needs]. */
    @Synchronized fun known(r: SearchResult, needs: Set<FilmField>): Boolean = entry(r)?.let { (it.full && needs.none { f -> f in it.lacks }) || needs == setOf(FilmField.TAGS) } == true

    /** Czego z [needs] nie wiemy o filmie: przy nieczytanym wszystkiego, przy zapamiętanym tylko pól, których wtedy zabrakło. */
    @Synchronized fun missing(r: SearchResult, needs: Set<FilmField>): Set<FilmField> = entry(r)?.takeIf { it.full }?.let { e -> needs.filterTo(HashSet()) { it in e.lacks } } ?: needs

    /** Dopisuje samą datę do danych, które już znamy. */
    @Synchronized fun putDate(sourceId: String, url: String, date: FilmDate) {
        val old = sites[sourceId]?.get(key(url)) ?: return
        sites.getValue(sourceId)[key(url)] = Entry(old.at, old.info.copy(added = date), old.full, old.lacks - FilmField.DATE)
        fakes.remove(sourceId)
        changed = true
    }

    /**
     * Pierwszy dzień, od którego daty strony nie są datami filmów: część serwisów wpisuje w dane filmu chwilę otwarcia
     * strony. Widać to po tym, że prawie każdy film ma datę z dnia, w którym go odczytano.
     */
    private fun fakeFrom(sourceId: String): Int = fakes.getOrPut(sourceId) {
        val dated = sites[sourceId]?.values.orEmpty().toList().takeLast(SAMPLE).filter { it.info.added?.exact == true }
        val now = dated.filter { e -> e.info.added!!.day >= (e.at / DAY_MS).toInt() }
        if (now.size >= MIN_PAGES && now.size >= dated.size * 0.9f) now.minOf { it.info.added!!.day } else Int.MAX_VALUE
    }

    @Synchronized fun put(sourceId: String, url: String, info: FilmInfo, now: Long = System.currentTimeMillis(), lacks: Set<FilmField> = emptySet()) = add(sourceId, url, Entry(now, info, true, lacks))

    private fun add(sourceId: String, url: String, entry: Entry) {
        val list = sites.getOrPut(sourceId) { LinkedHashMap() }
        val k = key(url)
        list.remove(k)
        list[k] = entry
        menus.remove(sourceId)
        own.remove(sourceId)
        fakes.remove(sourceId)
        changed = true
    }

    /** Zapamiętuje działy ze strony filmu, żeby szukanie znało ich adresy bez pytania strony. */
    @Synchronized fun putSections(sourceId: String, found: List<SectionAddress>) {
        if (found.isEmpty()) return
        val list = sections.getOrPut(sourceId) { LinkedHashMap() }
        found.forEach { a ->
            val k = a.kind.key + VideoSearchMatcher.normalize(a.name)
            list.remove(k)
            list[k] = a
            SectionMemory.offer(sourceId, a)
        }
        while (list.size > MAX_SECTIONS) list.remove(list.keys.first())
        aliases.keys.removeAll { it.first == sourceId }
        changed = true
    }

    /** Inne zapisy tagów albo kategorii strony: lista podaje bywa skrót z adresu działu, a strona filmu pełną nazwę. */
    private fun aliases(sourceId: String, kind: SectionKind): Map<String, Set<String>> = aliases.getOrPut(sourceId to kind) {
        val out = HashMap<String, HashSet<String>>()
        sections[sourceId]?.values.orEmpty().filter { it.kind == kind }.forEach { a ->
            val name = TagIndex.key(a.name)
            val address = TagIndex.key(SectionPatterns.label(a.url))
            // Sam numer w adresie niczego nie mówi.
            if (name.isNotEmpty() && address.any { it.isLetter() } && name != address) { out.getOrPut(name) { HashSet() } += address; out.getOrPut(address) { HashSet() } += name }
        }
        out
    }

    private fun entry(r: SearchResult): Entry? = sites[r.sourceId]?.get(key(r.url))

    /** Nazwy z linków obecnych przy prawie każdym filmie strony i zdania z ponad połowy opisów: to serwis, a nie film. Pewnych nazw to nie dotyczy. */
    @Synchronized fun menu(sourceId: String, field: FilmField): Set<String> = menus.getOrPut(sourceId) {
        val all = sites[sourceId]?.values.orEmpty().toList().takeLast(SAMPLE).map { it.info }
        fun repeated(names: List<List<String>>, key: (String) -> String): Set<String> {
            val pages = names.filter { it.isNotEmpty() }
            return if (pages.size < MIN_PAGES) emptySet()
            else pages.flatMap { p -> p.map(key).distinct() }.groupingBy { it }.eachCount().filterValues { it >= pages.size * 0.9f }.keys.toSet()
        }
        mapOf(
            FilmField.TAGS to repeated(all.map { it.tags.weak }) { TagIndex.key(it) },
            FilmField.PEOPLE to repeated(all.map { it.people.weak }) { VideoSearchMatcher.normalize(it) },
            FilmField.STUDIOS to repeated(all.map { it.studios.weak + it.channels }) { StudioNames.key(it) },
            FilmField.CATEGORIES to repeated(all.map { it.categories.weak }) { TagIndex.key(it) },
            FilmField.DESCRIPTION to Descriptions.common(all.map { it.description }, MIN_PAGES)
        )
    }.getValue(field)

    /**
     * Dane filmu [r]. [asked]: szukane nazwy; powtarzają się przy znalezionych filmach, więc same nie dowodzą menu. Gdy menu
     * jest długie, taka nazwa mogłaby być jego częścią, więc musi ją potwierdzić tytuł filmu.
     * [channels]: kanały tej strony to wytwórnie.
     */
    @Synchronized fun labels(r: SearchResult, asked: List<String>, channels: Boolean): FilmLabels {
        val info = entry(r)?.info
        val pages = sites[r.sourceId]?.size ?: 0
        val titled = asked.filter { NameMatcher.title(it, r.title) != NameFit.NO }
        fun merge(field: FilmField, own: List<String>, page: PageTags, max: Int, key: (String) -> String): List<String> {
            val menu = menu(r.sourceId, field)
            val wanted = (if (menu.size < SMALL_MENU) asked else titled).mapTo(HashSet(), key)
            val sure = page.certain.mapTo(HashSet(), key)
            // Długa lista linków mówi za mało: to menu, którego jeszcze nie znamy, albo polecane.
            val weak = page.weak.filter { key(it) !in menu || key(it) in wanted }.let { if (it.size > max && (field != FilmField.TAGS || pages < MIN_PAGES)) emptyList() else it }
            return (own.filter { t -> key(t).let { it in sure || it !in menu || it in wanted } } + page.certain + weak).distinctBy(key)
        }
        val people = merge(FilmField.PEOPLE, r.people, info?.people ?: PageTags.NONE, MAX_PEOPLE) { VideoSearchMatcher.normalize(it) }
        val given = info?.studios ?: PageTags.NONE
        val page = if (given.sure > 0) PageTags(given.certain, given.sure) else if (channels) PageTags((given.names + info?.channels.orEmpty()).distinctBy { StudioNames.key(it) }, 0) else given
        val studios = merge(FilmField.STUDIOS, r.studios, page, MAX_STUDIOS) { StudioNames.key(it) }
        val taken = studios.mapTo(HashSet()) { StudioNames.key(it) }
        val persons = people.mapTo(HashSet()) { VideoSearchMatcher.normalize(it) }
        val tags = merge(FilmField.TAGS, r.tags, info?.tags ?: PageTags.NONE, MAX_UNSURE) { TagIndex.key(it) }
            .filter { StudioNames.key(it) !in taken && VideoSearchMatcher.normalize(it) !in persons }.take(MAX_TAGS)
            .let { otherNames(r.sourceId, SectionKind.TAG, it, asked) }
        val categories = merge(FilmField.CATEGORIES, r.categories, info?.categories ?: PageTags.NONE, MAX_UNSURE) { TagIndex.key(it) }
            .filter { VideoSearchMatcher.normalize(it) !in persons }.take(MAX_TAGS).let { otherNames(r.sourceId, SectionKind.CATEGORY, it, asked) }.let { SiteCatalogs.get(r.sourceId)?.withParents(it) ?: it }
        val about = Descriptions.whole(info?.description.orEmpty(), menu(r.sourceId, FilmField.DESCRIPTION))
        val fake = fakeFrom(r.sourceId)
        return FilmLabels(tags, people, studios, Descriptions.shown(about),
            settled = pages >= MIN_PAGES || (info?.people?.weak.isNullOrEmpty() && page.weak.isEmpty()), about = about, added = info?.added?.takeIf { it.day < fake }, fakeFrom = fake,
            categories = categories, allCategories = info != null && info.categories.names.isNotEmpty() && (pages >= MIN_PAGES || info.categories.weak.isEmpty()), ownTags = ownTags(r.sourceId))
    }

    /** Szukaną nazwę zapisaną na stronie inaczej dopisujemy tak, jak ją wpisano, więc pasuje do niej i ocena, i zawężanie. */
    private fun otherNames(sourceId: String, kind: SectionKind, list: List<String>, asked: List<String>): List<String> {
        val keys = list.mapTo(HashSet()) { TagIndex.key(it) }
        val other = aliases(sourceId, kind)
        return list + asked.filter { a -> TagIndex.key(a).let { k -> k !in keys && (other[k].orEmpty().any { it in keys } || SectionMemory.get(sourceId, kind, a)?.let { TagIndex.key(SectionPatterns.label(it)) in keys } == true) } }
    }

    /** Czy filmy tej strony mają tagi osobno od kategorii. Wpisy sprzed 0.9.96 mieszały jedne z drugimi, więc nic nie mówią. */
    private fun ownTags(sourceId: String): Boolean = own.getOrPut(sourceId) {
        val menu = menu(sourceId, FilmField.TAGS)
        sites[sourceId]?.values.orEmpty().any { e -> e.full && FilmField.CATEGORIES !in e.lacks && e.info.tags.let { t -> t.sure > 0 || t.weak.any { TagIndex.key(it) !in menu } } }
    }

    /** Pola, które podały strony filmów serwisu, i czy jego kanały okazały się wytwórniami. */
    @Synchronized fun seen(sourceId: String): Pair<Set<FilmField>, Boolean> {
        val all = sites[sourceId]?.values.orEmpty().map { it.info }
        fun any(field: FilmField, names: (FilmInfo) -> PageTags, key: (String) -> String) =
            field.takeIf { menu(sourceId, field).let { m -> all.any { i -> names(i).let { p -> p.sure > 0 || (all.size >= MIN_PAGES && p.weak.any { key(it) !in m }) } } } }
        val common = menu(sourceId, FilmField.DESCRIPTION)
        return setOfNotNull(
            any(FilmField.TAGS, { it.tags }) { TagIndex.key(it) }, any(FilmField.CATEGORIES, { it.categories }) { TagIndex.key(it) }, any(FilmField.PEOPLE, { it.people }) { VideoSearchMatcher.normalize(it) }, any(FilmField.STUDIOS, { it.studios }) { StudioNames.key(it) },
            FilmField.DESCRIPTION.takeIf { all.size >= MIN_PAGES && all.any { Descriptions.finish(it.description, common).isNotEmpty() } },
            FilmField.DATE.takeIf { fakeFrom(sourceId).let { f -> all.any { i -> i.added != null && i.added.day < f } } }
        ) to all.any { it.channelsAreStudios }
    }

    @Synchronized fun load() {
        if (loaded) return
        loaded = true
        val now = System.currentTimeMillis()
        val source = if (file.exists()) file else old ?: return
        var names = emptyList<String>()
        var list = LinkedHashMap<String, Entry>()
        // Uszkodzony wiersz pomijamy, reszta pliku nadal się przyda.
        runCatching { if (source.exists()) source.readLines() else emptyList() }.getOrDefault(emptyList()).forEach { line ->
            runCatching {
                val p = line.split('\t')
                fun read(text: String): PageTags {
                    val found = text.substringAfter(';').split(',').mapNotNull { i -> i.toIntOrNull()?.let { names.getOrNull(it) } }
                    return PageTags(found, minOf(text.substringBefore(';').toIntOrNull() ?: 0, found.size))
                }
                when (p[0]) {
                    "s" -> { names = p.drop(2); list = sites.getOrPut(p[1]) { LinkedHashMap() } }
                    // Dział: strona, rodzaj, nazwa, adres.
                    "l" -> SectionKind.entries.firstOrNull { it.key == p[2] }?.let { kind ->
                        val a = SectionAddress(kind, p[3], p[4])
                        sections.getOrPut(p[1]) { LinkedHashMap() }.putIfAbsent(kind.key + VideoSearchMatcher.normalize(a.name), a)
                        SectionMemory.offer(p[1], a)
                    }
                    // Dawny wiersz: skrót, czas, liczba pewnych, tagi.
                    "f" -> if (now - p[2].toLong() in 0..KEEP_MS) list.putIfAbsent(p[1], Entry(p[2].toLong(), FilmInfo(read(p[3] + ";" + p[4])), false))
                    "g", "h", "i" -> if (now - p[2].toLong() in 0..KEEP_MS) {
                        val info = FilmInfo(read(p[3]), read(p[4]), read(p[5]), read("0;" + p[6]).names, p[7].replace(LINE, '\n'), added = FilmDate.decode(p.getOrNull(9).orEmpty()), categories = read(p.getOrNull(10) ?: "0;"))
                        // Wiersze „g” (do 0.9.75) mają też nazwy ze stopki strony; długie listy trzeba odczytać od nowa.
                        if (p[0] != "g" || (info.people.weak.size <= MAX_PEOPLE && info.tags.weak.size <= MAX_UNSURE)) {
                            // Do 0.9.80 opisy były ucinane, więc przed szukaniem w nich trzeba je doczytać. Reszta danych jest dobra.
                            // Do 0.9.83 nie było daty (brak kolumny); pusta kolumna oznacza, że strona jej nie podaje.
                            val noDate = if (p.size > 9) emptySet() else setOf(FilmField.DATE)
                            // Do 0.9.95 kategorie były zapisywane razem z tagami; osobno są dopiero po ponownym odczycie.
                            val mixed = if (p.size > 10) emptySet() else setOf(FilmField.CATEGORIES)
                            val lacks = noDate + mixed + if (p[0] != "i") setOf(FilmField.DESCRIPTION) else p.getOrNull(8).orEmpty().mapNotNull { FilmField.entries.getOrNull(it - '0') }.toSet()
                            list.putIfAbsent(p[1], Entry(p[2].toLong(), info, true, lacks))
                        }
                    }
                }
            }
        }
        menus.clear()
        own.clear()
        aliases.clear()
        fakes.clear()
    }

    /** Zapis: wiersz `s` to strona i jej nazwy, kolejne `i` to filmy z numerami nazw, opisem, numerami brakujących pól, datą dodania i kategoriami. */
    @Synchronized fun save() {
        if (!changed) return
        // Inaczej dane zapisane przed odczytem pliku by go zastąpiły.
        load()
        val oldest = sites.values.flatMap { l -> l.values.map { it.at } }.sortedDescending().getOrNull(MAX_FILMS - 1) ?: 0L
        val out = StringBuilder()
        sites.forEach { (id, list) ->
            val index = LinkedHashMap<String, Int>()
            fun numbers(names: List<String>) = names.joinToString(",") { n -> index.getOrPut(n) { index.size }.toString() }
            fun write(p: PageTags) = "${p.sure};" + numbers(p.names)
            val films = list.filterValues { it.at >= oldest }.map { (k, e) ->
                val i = e.info
                if (!e.full) listOf("f", k, e.at, i.tags.sure, numbers(i.tags.names)).joinToString("\t")
                else listOf("i", k, e.at, write(i.tags), write(i.people), write(i.studios), numbers(i.channels), i.description.replace('\t', ' ').replace('\r', ' ').replace('\n', LINE), e.lacks.joinToString("") { it.ordinal.toString() }, i.added?.encode().orEmpty(), write(i.categories)).joinToString("\t")
            }
            if (films.isNotEmpty()) out.append((listOf("s", id) + index.keys).joinToString("\t")).append('\n').append(films.joinToString("\n")).append('\n')
        }
        sections.forEach { (id, list) -> list.values.forEach { a -> out.append(listOf("l", id, a.kind.key, a.name, a.url).joinToString("\t") { it.replace('\n', ' ') }).append('\n') } }
        if (runCatching { file.writeText(out.toString()) }.isSuccess) { changed = false; runCatching { old?.delete() } }
    }

    @Synchronized fun clear() {
        sites.clear()
        sections.clear()
        menus.clear()
        own.clear()
        aliases.clear()
        fakes.clear()
        changed = false
        runCatching { file.delete() }
        runCatching { old?.delete() }
    }

    private fun key(url: String): String = UrlHash.video(url)

    companion object {
        const val FILE = "video_search_films.txt"
        const val OLD_FILE = "video_search_tags.txt"
        private const val LINE = '\u0001'
        private const val KEEP_MS = 90L * 24 * 60 * 60 * 1000
        private const val DAY_MS = 86_400_000L
        private const val MAX_FILMS = 4000
        private const val MIN_PAGES = 4
        private const val MAX_SECTIONS = 500
        private const val SAMPLE = 40
        /** Mniejszy zbiór powtarzających się nazw może wynikać z samego szukania, a nie z menu. */
        private const val SMALL_MENU = 4
        private const val MAX_UNSURE = 25
        private const val MAX_PEOPLE = 8
        private const val MAX_STUDIOS = 3
        private const val MAX_TAGS = 40
    }
}

/** Ocena filmu po odczytaniu jego strony. Bez zależności od Androida. */
internal object FilmJudge {
    /**
     * [r] z danymi [labels] i nową oceną. Potwierdzonego filmu nic już nie odbiera; niepotwierdzony może się potwierdzić albo,
     * przy pewnych danych, okazać się filmem kogoś innego. W zwykłym szukaniu opis może tylko podnieść trafność.
     */
    fun apply(r: SearchResult, labels: FilmLabels, request: SearchRequest): SearchResult {
        val next = r.copy(tags = labels.tags, people = labels.people, studios = labels.studios, added = FilmDates.better(r.added?.takeIf { !it.exact || it.day < labels.fakeFrom }, labels.added), categories = labels.categories)
        if (!request.sorted) return next.copy(score = request.raised(r.title, labels.description, r.score))
        if (r.proof.confirmed) return next
        // Film „bez szukanych słów” był już potwierdzony pod każdym innym względem.
        val sections = if (r.proof == Proof.NO_WORDS) (request.targets.indices + request.conditions.map { it.at }).toSet() else r.sections
        val tags = if (request.mode == SearchMode.TAG) SearchRequest.tagLabels(next.tags, next.categories, labels.ownTags) else next.tags
        val judged = request.judge(r.title, next.people, tags, sections, false, next.studios, labels.description, next.categories, labels.allCategories) ?: return next
        val better = judged.proof.confirmed || (r.proof == Proof.UNSURE && judged.proof == Proof.OTHER && labels.settled)
        return if (better) next.copy(proof = judged.proof, score = judged.score) else next
    }
}

/** Które strony filmów warto otworzyć. Bez zależności od Androida. */
internal object FilmQueue {
    /** Czego brakuje do oceny pozycji [row] w szukaniu [request]; potwierdzonej brakuje najwyżej tagów. [descriptions]: potrzebny jest też opis i dokładna data każdego filmu. */
    fun needs(row: ResultRow, request: SearchRequest, descriptions: Boolean = false): Set<FilmField> {
        val out = HashSet<FilmField>()
        if (row.proof == Proof.OTHER) return out
        if (descriptions) {
            out += FilmField.DESCRIPTION
            if (row.members.any { it.added?.exact != true }) out += FilmField.DATE
        }
        if (row.members.all { it.tags.isEmpty() }) out += FilmField.TAGS
        if (row.proof == Proof.UNSURE) {
            // Bez potwierdzonej osoby reszta nic nie zmieni, a pojedynczego imienia nie potwierdzi ani tytuł, ani opis.
            if (request.mode == SearchMode.PERSON && onlyPeopleHelp(row, request)) return out + FilmField.PEOPLE
            when (request.mode) {
                SearchMode.PERSON -> out += FilmField.PEOPLE
                SearchMode.STUDIO -> out += FilmField.STUDIOS
                SearchMode.TAG, SearchMode.TITLE -> out += FilmField.TAGS
                SearchMode.CATEGORY -> out += FilmField.CATEGORIES
                SearchMode.ALL -> {}
            }
            if (request.studios.isNotEmpty()) out += FilmField.STUDIOS
            if (request.tags.isNotEmpty()) out += FilmField.TAGS
            if (request.categories.isNotEmpty()) out += FilmField.CATEGORIES
        }
        if (!row.proof.confirmed) out += FilmField.DESCRIPTION
        return out
    }

    private fun onlyPeopleHelp(row: ResultRow, request: SearchRequest): Boolean {
        val open = request.targets.indices.filter { i -> row.members.none { m -> i in m.sections || request.judgeOne(i, m.title, m.people, m.tags, categories = m.categories).confirmed } }
        return if (request.anyTarget) open.size == request.targets.size && open.all { single(request.targets[it]) } else open.any { single(request.targets[it]) }
    }

    private fun single(name: String) = VideoSearchMatcher.tokens(name).size == 1

    /** Czego brakuje każdemu filmowi z [rows] (po adresie). */
    fun needsByFilm(rows: List<ResultRow>, request: SearchRequest, descriptions: Boolean = false): Map<String, Set<FilmField>> =
        rows.flatMap { row -> needs(row, request, descriptions).let { n -> row.members.map { it.url to n } } }.toMap()

    /** Ile pozycji listy może mieć dane ze stron filmów; bez filmów o kimś innym i ze stron [skipSources]. Przy [descriptions] liczy się każdy film pozycji, bo każda strona ma własny opis. */
    fun total(rows: List<ResultRow>, skipSources: Set<String>, descriptions: Boolean = false): Int = rows.filter { it.proof != Proof.OTHER }
        .sumOf { row -> row.members.count { it.sourceId !in skipSources }.let { if (descriptions) it else minOf(it, 1) } }

    /**
     * Po jednym filmie na pozycję, której czegoś brakuje: najpierw te, których ocena może się zmienić (na początku filmy z zapytania z tagiem), potem reszta w kolejności
     * listy, najwyżej [perSource] z jednej strony. [useful]: czy strona tego filmu może dać brakujące dane i nie była czytana.
     */
    fun missing(rows: List<ResultRow>, request: SearchRequest, skipSources: Set<String>, perSource: Int, total: Int, descriptions: Boolean = false, useful: (SearchResult, Set<FilmField>) -> Boolean): List<SearchResult> {
        val used = HashMap<String, Int>()
        val out = ArrayList<SearchResult>()
        for (row in rows.sortedBy { row -> if (row.proof.confirmed) 2 else if (row.members.any { it.hinted }) 0 else 1 }) {
            if (out.size >= total) break
            val needs = needs(row, request, descriptions)
            if (needs.isEmpty()) continue
            val r = row.members.firstOrNull { it.sourceId !in skipSources && (used[it.sourceId] ?: 0) < perSource && useful(it, needs) } ?: continue
            used.merge(r.sourceId, 1, Int::plus)
            out += r
        }
        val taken = out.toHashSet()
        // Opisy z pozostałych stron tej samej pozycji na końcu: słowa mają być jak najszybciej z jak największej liczby pozycji.
        if (descriptions) for (row in rows) if (row.proof != Proof.OTHER) for (m in row.members) {
            if (out.size >= total) break
            if (m in taken || m.sourceId in skipSources || (used[m.sourceId] ?: 0) >= perSource || !useful(m, if (m.added?.exact == true) setOf(FilmField.DESCRIPTION) else setOf(FilmField.DESCRIPTION, FilmField.DATE))) continue
            used.merge(m.sourceId, 1, Int::plus)
            out += m
        }
        return out
    }
}

/**
 * Otwiera strony filmów (sam HTML, bez obrazków) i zapisuje ich dane. Różne serwisy naraz, a jeden serwis w tempie [SourcePace].
 * [page] pobiera stronę filmu, [data] odpowiedź interfejsu WordPressa; oba są podmieniane w testach.
 */
internal class FilmFiller(
    private val store: FilmStore,
    private val page: suspend (SearchResult, (Long) -> Unit) -> FetchedBytes = { r, onTime -> LightWork.filmPage(r, onTime) },
    private val data: suspend (String) -> FetchedBytes = { LightWork.data(it, WordPressFilms.MAX_BYTES) },
    private val restMs: Long = REST_MS
) {
    /** Strony, które odmówiły; do końca tego wyszukiwania ich nie pytamy. */
    val refused = HashSet<String>()
    /** Ile stron filmów serwisu odczytano i ile z nich podało dane pole. */
    private val given = ConcurrentHashMap<String, FieldCounts>()

    /** Tempo zostaje na kolejne partie tego szukania. */
    private val paces = ConcurrentHashMap<String, SourcePace>()

    private class FieldCounts { @Volatile var pages = 0; val fields = ConcurrentHashMap<FilmField, Int>() }

    private class Task(val film: SearchResult) { var tries = 0 }

    /** Czy otwarcie kolejnego filmu tej strony ma sens dla [needs]: po [SAMPLE] filmach bez żadnego z tych pól już nie. */
    fun mayGive(sourceId: String, needs: Set<FilmField>): Boolean = given[sourceId].let { g -> g == null || g.pages < SAMPLE || needs.any { (g.fields[it] ?: 0) > 0 } }

    /**
     * [pick]: wskazany przez użytkownika opis danej strony. [needs]: czego brakuje filmowi. [onDone] dostaje film i jego długość
     * (0: strona jej nie podaje, null: nie odczytano).
     */
    suspend fun read(films: List<SearchResult>, pick: (String) -> String, needs: (SearchResult) -> Set<FilmField>, onDone: (SearchResult, Int?) -> Unit, onLog: (String, String) -> Unit) {
        coroutineScope { films.groupBy { it.sourceId }.values.map { list -> async { readSource(list, pick(list[0].sourceId), needs, onDone, onLog) } }.awaitAll() }
    }

    private suspend fun readSource(list: List<SearchResult>, pick: String, needs: (SearchResult) -> Set<FilmField>, onDone: (SearchResult, Int?) -> Unit, onLog: (String, String) -> Unit) {
        val source = list[0].sourceId
        val from = System.nanoTime()
        val notes = LinkedHashMap<String, Int>()
        val counts = given.getOrPut(source) { FieldCounts() }
        val pace = paces.getOrPut(source) { SourcePace() }
        val times = ArrayList<Long>()
        val queue = ArrayDeque(list.map { Task(it) })
        // Prośba serwera o przerwę: raz czekamy i próbujemy dalej w wolnym tempie, przy następnej kończymy.
        var resumeAt = 0L
        var most = 1
        var skipped = 0
        // Serwis, który przestał odpowiadać, zostawiamy; jego filmy dalej czekają na wczytanie.
        var brokenInRow = 0
        var wordPress: String? = null
        var first: Pair<SearchResult, FilmInfo>? = null

        suspend fun open(task: Task) {
            val r = task.film
            var duration: Int? = null
            var retry = false
            var lost = false
            val note = try {
                val answer = page(r) { times += it; pace.ok(it) }
                if (answer.code in BUSY && (resumeAt == 0L || now() < resumeAt)) {
                    if (resumeAt == 0L) { resumeAt = now() + restMs; notes["rest"] = 1 }
                    pace.failed()
                    queue.addFirst(task)
                    return
                }
                if (answer.code in REFUSALS) refused += source
                if (answer.code < 500) brokenInRow = 0
                if (answer.code !in 200..299) { retry = answer.code >= 500; "http ${answer.code}" } else {
                    val (info, root) = LightWork.read { LightWork.text(answer).let { read(store, r, it, pick) to WordPressFilms.root(it, r.url) } }
                    if (info == null) "other page" else {
                        duration = info.duration
                        counts.pages++
                        fields(info).forEach { counts.fields.merge(it, 1, Int::plus) }
                        if (first == null) { first = r to info; wordPress = root }
                        "ok"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                retry = true
                lost = true
                e.message?.take(20) ?: "error"
            }
            if (retry && source !in refused) {
                pace.failed(lost)
                if (++brokenInRow == MAX_BROKEN) notes["gave up"] = 1
                if (task.tries++ == 0) { notes.merge("retry", 1, Int::plus); queue.addLast(task); return }
            }
            notes.merge(note, 1, Int::plus)
            onDone(r, duration)
        }

        if (queue.size >= MIN_BATCH) {
            open(queue.removeFirst())
            val root = wordPress
            val sample = first
            if (root != null && sample != null && source !in refused) {
                val (rest, dateOnly) = queue.map { it.film }.partition { store.missing(it, needs(it)) != setOf(FilmField.DATE) }
                val got = askDates(root, dateOnly) + if (rest.isEmpty()) emptySet() else askWordPress(root, sample.first, sample.second, rest, needs)
                if (got.isNotEmpty()) queue.removeAll { it.film.url in got }
                notes["wp"] = got.size
                list.forEach { if (it.url in got) onDone(it, null) }
            }
        }
        coroutineScope {
            val finished = Channel<Unit>(Channel.UNLIMITED)
            var running = 0
            while (true) {
                while (finished.tryReceive().isSuccess) running--
                if (queue.isNotEmpty() && now() < resumeAt) delay(resumeAt - now())
                val task = if (source !in refused && brokenInRow < MAX_BROKEN && running < pace.parallel) queue.removeFirstOrNull() else null
                if (task != null) {
                    if (!mayGive(source, store.missing(task.film, needs(task.film)))) { skipped++; continue }
                    running++
                    most = maxOf(most, running)
                    launch { try { open(task) } finally { finished.trySend(Unit) } }
                    delay(Random.nextLong(pace.gapMs, pace.gapMs * 3 / 2))
                } else if (running == 0) break
                else { finished.receive(); running-- }
            }
        }
        fun count(f: FilmField) = counts.fields[f] ?: 0
        onLog(source, "video pages: " + notes.entries.joinToString(", ") { "${it.key} x${it.value}" } + " tags=${count(FilmField.TAGS)} categories=${count(FilmField.CATEGORIES)} people=${count(FilmField.PEOPLE)} studios=${count(FilmField.STUDIOS)} desc=${count(FilmField.DESCRIPTION)} dates=${count(FilmField.DATE)}" +
            " skipped=$skipped parallel=$most medianMs=${times.sorted().getOrNull(times.size / 2) ?: 0} totalMs=${(System.nanoTime() - from) / 1_000_000}")
    }

    /**
     * Pyta WordPressa o wszystkie filmy [films] naraz i zapamiętuje te, którym jego odpowiedź daje wszystko, czego brakuje.
     * [sample] z danymi [known] ze swojej strony pokazuje, czego w odpowiedzi nie ma. Zwraca adresy filmów, których nie trzeba już otwierać.
     */
    private suspend fun askWordPress(root: String, sample: SearchResult, known: FilmInfo, films: List<SearchResult>, needs: (SearchResult) -> Set<FilmField>): Set<String> {
        val done = HashSet<String>()
        val whole = films.any { FilmField.DESCRIPTION in needs(it) }
        val bySlug = films.filter { WordPressFilms.slug(it.url).isNotEmpty() }
        for (part in bySlug.chunked(WordPressFilms.BATCH)) {
            val asked = part + sample
            val posts = try {
                val answer = data(WordPressFilms.address(root, asked.map { WordPressFilms.slug(it.url) }, whole))
                if (answer.code !in 200..299) return done
                LightWork.read { WordPressFilms.parse(String(answer.bytes, Charsets.UTF_8)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return done
            }
            val byUrl = posts.associateBy { PagePatterns.canonical(it.link) }
            val infos = LightWork.read { asked.mapNotNull { r -> byUrl[PagePatterns.canonical(r.url)]?.let { r to WordPressFilms.info(it, r.title, listOf(r.sourceName)) } } }
            val there = infos.flatMapTo(HashSet()) { fields(it.second) }
            // Pole jest pełne, gdy odpowiedź je podaje albo nie ma go też na stronie filmu.
            val sure = FilmField.entries.filterTo(HashSet()) { it in there || it !in fields(known) }
            if (FilmField.TAGS !in there && FilmField.CATEGORIES !in there) return done
            infos.forEach { (r, info) ->
                // Uciętą zajawkę trzeba będzie doczytać, gdy opis okaże się potrzebny.
                val whole = if (byUrl[PagePatterns.canonical(r.url)]?.cut == true) sure - FilmField.DESCRIPTION else sure
                if (r.url != sample.url && needs(r).all { it in whole }) { store.put(r.sourceId, r.url, info, lacks = FilmField.entries.toSet() - whole); done += r.url }
            }
        }
        return done
    }

    /** Dopisuje daty filmom, o których resztę już wiemy. Film bez odpowiedzi zostaje do otwarcia. */
    private suspend fun askDates(root: String, films: List<SearchResult>): Set<String> {
        val done = HashSet<String>()
        for (part in films.filter { WordPressFilms.slug(it.url).isNotEmpty() }.chunked(WordPressFilms.BATCH)) {
            val posts = try {
                val answer = data(WordPressFilms.dates(root, part.map { WordPressFilms.slug(it.url) }))
                if (answer.code !in 200..299) return done
                LightWork.read { WordPressFilms.parse(String(answer.bytes, Charsets.UTF_8)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return done
            }
            val byUrl = posts.associateBy { PagePatterns.canonical(it.link) }
            part.forEach { r -> byUrl[PagePatterns.canonical(r.url)]?.let { WordPressFilms.date(it) }?.let { store.putDate(r.sourceId, r.url, it); done += r.url } }
        }
        return done
    }

    private fun fields(info: FilmInfo): Set<FilmField> = setOfNotNull(
        FilmField.TAGS.takeIf { info.tags.names.isNotEmpty() }, FilmField.PEOPLE.takeIf { info.people.names.isNotEmpty() },
        FilmField.STUDIOS.takeIf { info.studios.names.isNotEmpty() || info.channels.isNotEmpty() }, FilmField.DESCRIPTION.takeIf { info.description.isNotEmpty() }, FilmField.DATE.takeIf { info.added != null },
        FilmField.CATEGORIES.takeIf { info.categories.names.isNotEmpty() })

    companion object {
        /** Czyta kod strony filmu [r] i zapamiętuje wynik, także pusty; null, gdy to strona o czymś innym. */
        fun read(store: FilmStore, r: SearchResult, html: String, pick: String): FilmInfo? {
            val host = r.url.substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("www.")
            val info = FilmReader.read(html, r.title, r.sourceName, host, pick)
            store.put(r.sourceId, r.url, info ?: FilmInfo())
            store.putSections(r.sourceId, info?.sections.orEmpty().mapNotNull { a ->
                val url = runCatching { java.net.URI(r.url).resolve(a.url.replace(" ", "%20")).toString() }.getOrNull()
                // Dział innej domeny należy do innej strony.
                url?.takeIf { it.startsWith("http") && it.substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("www.") == host }?.let { a.copy(url = it) }
            })
            return info
        }

        private const val SAMPLE = 6
        /** Od tylu filmów opłaca się pytać WordPressa o wszystkie naraz. */
        private const val MIN_BATCH = 4
        /** Po tylu błędach z rzędu nie otwieramy dalszych filmów serwisu. */
        const val MAX_BROKEN = 8
        private const val REST_MS = 10_000L
        private val BUSY = setOf(429, 503)
        private fun now() = System.nanoTime() / 1_000_000
        private val REFUSALS = setOf(401, 403, 429, 503)
    }
}
