package com.jhaiian.clint.browser.videosearch

import java.io.File

/** Dane filmu z listy wyników i z jego strony razem, bez menu serwisu. */
internal data class FilmLabels(
    val tags: List<String>, val people: List<String>,
    /** Nazwy są pewne albo menu strony jest już znane, więc wolno na ich podstawie wykluczyć film. */
    val settled: Boolean = true,
    /** Data ze strony filmu. [fakeFrom]: od tego dnia daty tej strony to chwila jej otwarcia, a nie dodania filmu. */
    val added: FilmDate? = null, val fakeFrom: Int = Int.MAX_VALUE,
    /** [allCategories]: to wszystkie kategorie filmu, a nie część z listy wyników. [ownTags]: strona ma tagi osobno od kategorii. */
    val categories: List<String> = emptyList(), val allCategories: Boolean = false, val ownTags: Boolean = false
)

/**
 * Dane odczytane ze stron filmów, zapamiętane na dłużej. Adres filmu jest zapisany jako skrót. Zapamiętane są wszystkie
 * nazwy ze strony, bo menu serwisu da się odróżnić dopiero po kilku filmach ([menu]).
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

    /** Nazwy z linków obecnych przy prawie każdym filmie strony: to serwis, a nie film. Pewnych nazw to nie dotyczy. */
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
            FilmField.CATEGORIES to repeated(all.map { it.categories.weak }) { TagIndex.key(it) }
        )
    }.getValue(field)

    /**
     * Dane filmu [r]. [asked]: szukane nazwy; powtarzają się przy znalezionych filmach, więc same nie dowodzą menu. Gdy menu
     * jest długie, taka nazwa mogłaby być jego częścią, więc musi ją potwierdzić tytuł filmu.
     */
    @Synchronized fun labels(r: SearchResult, asked: List<String>): FilmLabels {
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
        val persons = people.mapTo(HashSet()) { VideoSearchMatcher.normalize(it) }
        val tags = merge(FilmField.TAGS, r.tags, info?.tags ?: PageTags.NONE, MAX_UNSURE) { TagIndex.key(it) }
            .filter { VideoSearchMatcher.normalize(it) !in persons }.take(MAX_TAGS)
            .let { otherNames(r.sourceId, SectionKind.TAG, it, asked) }
        val categories = merge(FilmField.CATEGORIES, r.categories, info?.categories ?: PageTags.NONE, MAX_UNSURE) { TagIndex.key(it) }
            .filter { VideoSearchMatcher.normalize(it) !in persons }.take(MAX_TAGS).let { otherNames(r.sourceId, SectionKind.CATEGORY, it, asked) }.let { SiteCatalogs.get(r.sourceId)?.withParents(it) ?: it }
        val fake = fakeFrom(r.sourceId)
        return FilmLabels(tags, people,
            settled = pages >= MIN_PAGES || info?.people?.weak.isNullOrEmpty(), added = info?.added?.takeIf { it.day < fake }, fakeFrom = fake,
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

    /** Pola, które podały strony filmów serwisu. */
    @Synchronized fun seen(sourceId: String): Set<FilmField> {
        val all = sites[sourceId]?.values.orEmpty().map { it.info }
        fun any(field: FilmField, names: (FilmInfo) -> PageTags, key: (String) -> String) =
            field.takeIf { menu(sourceId, field).let { m -> all.any { i -> names(i).let { p -> p.sure > 0 || (all.size >= MIN_PAGES && p.weak.any { key(it) !in m }) } } } }
        return setOfNotNull(
            any(FilmField.TAGS, { it.tags }) { TagIndex.key(it) }, any(FilmField.CATEGORIES, { it.categories }) { TagIndex.key(it) }, any(FilmField.PEOPLE, { it.people }) { VideoSearchMatcher.normalize(it) },
            FilmField.DATE.takeIf { fakeFrom(sourceId).let { f -> all.any { i -> i.added != null && i.added.day < f } } }
        )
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
                    // Wiersze sprzed 0.9.97 mają jeszcze wytwórnie, kanały i opis; pomijamy je.
                    "g", "h", "i", "j" -> if (now - p[2].toLong() in 0..KEEP_MS) {
                        val at = if (p[0] == "j") 5 else 8
                        val info = FilmInfo(read(p[3]), read(p[4]), added = FilmDate.decode(p.getOrNull(at + 1).orEmpty()), categories = read(p.getOrNull(at + 2) ?: "0;"))
                        // Wiersze „g” (do 0.9.75) mają też nazwy ze stopki strony; długie listy trzeba odczytać od nowa.
                        if (p[0] != "g" || (info.people.weak.size <= MAX_PEOPLE && info.tags.weak.size <= MAX_UNSURE)) {
                            // Do 0.9.83 nie było daty (brak kolumny); pusta kolumna oznacza, że strona jej nie podaje.
                            val noDate = if (p.size > at + 1) emptySet() else setOf(FilmField.DATE)
                            // Do 0.9.95 kategorie były zapisywane razem z tagami; osobno są dopiero po ponownym odczycie.
                            val mixed = if (p.size > at + 2) emptySet() else setOf(FilmField.CATEGORIES)
                            val lacks = noDate + mixed + (if (p[0] == "g" || p[0] == "h") emptyList() else p.getOrNull(at).orEmpty().mapNotNull { d -> FilmField.entries.firstOrNull { it.digit == d } })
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

    /** Zapis: wiersz `s` to strona i jej nazwy, kolejne `j` to filmy z numerami nazw, numerami brakujących pól, datą dodania i kategoriami. */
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
                else listOf("j", k, e.at, write(i.tags), write(i.people), e.lacks.map { it.digit }.joinToString(""), i.added?.encode().orEmpty(), write(i.categories)).joinToString("\t")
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
        private const val KEEP_MS = 90L * 24 * 60 * 60 * 1000
        private const val DAY_MS = 86_400_000L
        private const val MAX_FILMS = 12_000
        private const val MIN_PAGES = 4
        private const val MAX_SECTIONS = 500
        private const val SAMPLE = 40
        /** Mniejszy zbiór powtarzających się nazw może wynikać z samego szukania, a nie z menu. */
        private const val SMALL_MENU = 4
        private const val MAX_UNSURE = 25
        private const val MAX_PEOPLE = 8
        private const val MAX_TAGS = 40
    }
}

/** Ocena filmu po odczytaniu jego strony. Bez zależności od Androida. */
internal object FilmJudge {
    /**
     * [r] z danymi [labels] i nową oceną. Potwierdzonego filmu nic już nie odbiera; niepotwierdzony może się potwierdzić albo,
     * przy pewnych danych, okazać się filmem kogoś innego.
     */
    fun apply(r: SearchResult, labels: FilmLabels, request: SearchRequest): SearchResult {
        val next = r.copy(tags = labels.tags, people = labels.people, added = FilmDates.better(r.added?.takeIf { !it.exact || it.day < labels.fakeFrom }, labels.added), categories = labels.categories)
        if (!request.sorted) return next
        if (r.proof.confirmed) return next
        // Film „bez szukanych słów” był już potwierdzony pod każdym innym względem.
        val sections = if (r.proof == Proof.NO_WORDS) (request.targets.indices + request.conditions.map { it.at }).toSet() else r.sections
        val tags = if (request.mode == SearchMode.TAG) SearchRequest.tagLabels(next.tags, next.categories, labels.ownTags) else next.tags
        val judged = request.judge(r.title, next.people, tags, sections, false, next.categories, labels.allCategories) ?: return next
        val better = judged.proof.confirmed || (r.proof == Proof.UNSURE && judged.proof == Proof.OTHER && labels.settled)
        return if (better) next.copy(proof = judged.proof, score = judged.score) else next
    }
}

/** Które strony filmów warto otworzyć. Bez zależności od Androida. */
internal object FilmQueue {
    /**
     * Czego brakuje do oceny i filtrowania pozycji [row] w szukaniu [request]: tagów i kategorii, a przy niepotwierdzonej także tego, co
     * może ją potwierdzić. [dates]: lista stoi według dat, więc potrzebna jest też dokładna data.
     */
    fun needs(row: ResultRow, request: SearchRequest, dates: Boolean = false): Set<FilmField> {
        val out = HashSet<FilmField>()
        if (row.proof == Proof.OTHER) return out
        if (dates && row.members.any { it.added?.exact != true }) out += FilmField.DATE
        if (row.members.all { it.tags.isEmpty() }) out += FilmField.TAGS
        // Bez potwierdzonej osoby reszta nic nie zmieni, a pojedynczego imienia nie potwierdzi sam tytuł.
        if (row.proof == Proof.UNSURE && request.mode == SearchMode.PERSON && onlyPeopleHelp(row, request)) return out + FilmField.PEOPLE
        if (row.members.all { it.categories.isEmpty() }) out += FilmField.CATEGORIES
        if (row.proof == Proof.UNSURE) {
            when (request.mode) {
                SearchMode.PERSON -> out += FilmField.PEOPLE
                SearchMode.TAG, SearchMode.TITLE -> out += FilmField.TAGS
                SearchMode.CATEGORY -> out += FilmField.CATEGORIES
                SearchMode.ALL -> {}
            }
            if (request.tags.isNotEmpty()) out += FilmField.TAGS
            if (request.categories.isNotEmpty()) out += FilmField.CATEGORIES
        }
        return out
    }

    /** Czego brakuje samemu filmowi [r], bez patrzenia na resztę jego pozycji. */
    private fun own(r: SearchResult, dates: Boolean): Set<FilmField> = setOfNotNull(
        FilmField.TAGS.takeIf { r.tags.isEmpty() }, FilmField.CATEGORIES.takeIf { r.categories.isEmpty() }, FilmField.DATE.takeIf { dates && r.added?.exact != true })

    private fun onlyPeopleHelp(row: ResultRow, request: SearchRequest): Boolean {
        val open = request.targets.indices.filter { i -> row.members.none { m -> i in m.sections || request.judgeOne(i, m.title, m.people, m.tags, categories = m.categories).confirmed } }
        return if (request.anyTarget) open.size == request.targets.size && open.all { single(request.targets[it]) } else open.any { single(request.targets[it]) }
    }

    private fun single(name: String) = VideoSearchMatcher.tokens(name).size == 1

    /** Czego brakuje każdemu filmowi z [rows] (po adresie). */
    fun needsByFilm(rows: List<ResultRow>, request: SearchRequest, dates: Boolean = false, everyFilm: Boolean = false): Map<String, Set<FilmField>> =
        rows.flatMap { row -> needs(row, request, dates).let { n -> row.members.map { it.url to if (everyFilm && row.proof != Proof.OTHER) n + own(it, dates) else n } } }.toMap()

    /** Ile pozycji listy może mieć dane ze stron filmów; bez filmów o kimś innym i ze stron [skipSources]. Przy [everyFilm] liczy się każdy film pozycji. */
    fun total(rows: List<ResultRow>, skipSources: Set<String>, everyFilm: Boolean = false): Int = rows.filter { it.proof != Proof.OTHER }
        .sumOf { row -> row.members.count { it.sourceId !in skipSources }.let { if (everyFilm) it else minOf(it, 1) } }

    /**
     * Po jednym filmie na pozycję, której czegoś brakuje: najpierw te, których ocena może się zmienić (na początku filmy z zapytania z tagiem), potem reszta w kolejności
     * listy, najwyżej [perSource] z jednej strony. [everyFilm]: na końcu także pozostałe filmy pozycji, bo mogą być czymś innym albo mieć inną datę.
     * [useful]: czy strona tego filmu może dać brakujące dane i nie była czytana.
     */
    fun missing(rows: List<ResultRow>, request: SearchRequest, skipSources: Set<String>, perSource: Int, total: Int, dates: Boolean = false, everyFilm: Boolean = false, useful: (SearchResult, Set<FilmField>) -> Boolean): List<SearchResult> {
        val used = HashMap<String, Int>()
        val out = ArrayList<SearchResult>()
        for (row in rows.sortedBy { row -> if (row.proof.confirmed) 2 else if (row.members.any { it.hinted }) 0 else 1 }) {
            if (out.size >= total) break
            val needs = needs(row, request, dates)
            if (needs.isEmpty()) continue
            val r = row.members.firstOrNull { it.sourceId !in skipSources && (used[it.sourceId] ?: 0) < perSource && useful(it, needs) } ?: continue
            used.merge(r.sourceId, 1, Int::plus)
            out += r
        }
        if (!everyFilm) return out
        val taken = out.mapTo(HashSet()) { it.url }
        for (row in rows) if (row.proof != Proof.OTHER && row.members.size > 1) for (m in row.members) {
            if (out.size >= total) return out
            if (m.url in taken || m.sourceId in skipSources || (used[m.sourceId] ?: 0) >= perSource) continue
            val needs = own(m, dates)
            if (needs.isEmpty() || !useful(m, needs)) continue
            used.merge(m.sourceId, 1, Int::plus)
            out += m
        }
        return out
    }
}
