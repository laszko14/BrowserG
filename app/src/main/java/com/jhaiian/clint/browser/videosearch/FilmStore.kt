package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/** Dane filmu z listy wyników i z jego strony razem, bez menu serwisu. */
internal data class FilmLabels(
    val tags: List<String>, val people: List<String>, val studios: List<String>, val description: String,
    /** Nazwy są pewne albo menu strony jest już znane, więc wolno na ich podstawie wykluczyć film. */
    val settled: Boolean = true
)

/**
 * Dane odczytane ze stron filmów, zapamiętane na dłużej. Adres filmu jest zapisany jako skrót. Zapamiętane są wszystkie
 * nazwy i zdania ze strony, bo menu i reklamę serwisu da się odróżnić dopiero po kilku filmach ([menu]).
 * [old]: plik wersji 0.9.58–0.9.68, w którym były same tagi.
 */
internal class FilmStore(private val file: File, private val old: File? = null) {
    /** [full]: odczytano wszystko; bez tego z dawnego pliku znane są tylko tagi. */
    private class Entry(val at: Long, val info: FilmInfo, val full: Boolean)
    /** Strona → skrót adresu → dane, od najdawniej zapisanych. */
    private val sites = HashMap<String, LinkedHashMap<String, Entry>>()
    private val menus = HashMap<String, Map<FilmField, Set<String>>>()
    /** Strona → działy ze stron jej filmów, od najdawniej widzianych. */
    private val sections = HashMap<String, LinkedHashMap<String, SectionAddress>>()
    private var loaded = false
    private var changed = false

    /** Czy strona filmu była już czytana na tyle, że ponowne otwarcie nic nie da dla [needs]. */
    @Synchronized fun known(r: SearchResult, needs: Set<FilmField>): Boolean = entry(r)?.let { it.full || needs == setOf(FilmField.TAGS) } == true

    @Synchronized fun put(sourceId: String, url: String, info: FilmInfo, now: Long = System.currentTimeMillis()) = add(sourceId, url, Entry(now, info, true))

    private fun add(sourceId: String, url: String, entry: Entry) {
        val list = sites.getOrPut(sourceId) { LinkedHashMap() }
        val k = key(url)
        list.remove(k)
        list[k] = entry
        menus.remove(sourceId)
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
        changed = true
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
        return FilmLabels(tags, people, studios, Descriptions.finish(info?.description.orEmpty(), menu(r.sourceId, FilmField.DESCRIPTION)),
            settled = pages >= MIN_PAGES || (info?.people?.weak.isNullOrEmpty() && page.weak.isEmpty()))
    }

    /** Pola, które podały strony filmów serwisu, i czy jego kanały okazały się wytwórniami. */
    @Synchronized fun seen(sourceId: String): Pair<Set<FilmField>, Boolean> {
        val all = sites[sourceId]?.values.orEmpty().map { it.info }
        fun any(field: FilmField, names: (FilmInfo) -> PageTags, key: (String) -> String) =
            field.takeIf { menu(sourceId, field).let { m -> all.any { i -> names(i).let { p -> p.sure > 0 || (all.size >= MIN_PAGES && p.weak.any { key(it) !in m }) } } } }
        val common = menu(sourceId, FilmField.DESCRIPTION)
        return setOfNotNull(
            any(FilmField.TAGS, { it.tags }) { TagIndex.key(it) }, any(FilmField.PEOPLE, { it.people }) { VideoSearchMatcher.normalize(it) }, any(FilmField.STUDIOS, { it.studios }) { StudioNames.key(it) },
            FilmField.DESCRIPTION.takeIf { all.size >= MIN_PAGES && all.any { Descriptions.finish(it.description, common).isNotEmpty() } }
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
                    "g", "h" -> if (now - p[2].toLong() in 0..KEEP_MS) {
                        val info = FilmInfo(read(p[3]), read(p[4]), read(p[5]), read("0;" + p[6]).names, p[7].replace(LINE, '\n'))
                        // Wiersze „g” (do 0.9.75) mają też nazwy ze stopki strony; długie listy trzeba odczytać od nowa.
                        if (p[0] == "h" || (info.people.weak.size <= MAX_PEOPLE && info.tags.weak.size <= MAX_UNSURE)) list.putIfAbsent(p[1], Entry(p[2].toLong(), info, true))
                    }
                }
            }
        }
        menus.clear()
    }

    /** Zapis: wiersz `s` to strona i jej nazwy, kolejne `h` to filmy z numerami nazw i opisem. */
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
                else listOf("h", k, e.at, write(i.tags), write(i.people), write(i.studios), numbers(i.channels), i.description.replace('\t', ' ').replace('\r', ' ').replace('\n', LINE)).joinToString("\t")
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
        private const val MAX_FILMS = 2000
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
        val next = r.copy(tags = labels.tags, people = labels.people, studios = labels.studios)
        if (!request.sorted) return next.copy(score = request.raised(r.title, labels.description, r.score))
        if (r.proof.confirmed) return next
        // Film „bez szukanych słów” był już potwierdzony pod każdym innym względem.
        val sections = if (r.proof == Proof.NO_WORDS) request.targets.indices.toSet() else r.sections
        val judged = request.judge(r.title, next.people, next.tags, sections, false, next.studios, labels.description) ?: return next
        val better = judged.proof.confirmed || (r.proof == Proof.UNSURE && judged.proof == Proof.OTHER && labels.settled)
        return if (better) next.copy(proof = judged.proof, score = judged.score) else next
    }
}

/** Które strony filmów warto otworzyć. Bez zależności od Androida. */
internal object FilmQueue {
    /** Strony, które na liście prawie nigdy nie podają tagów, więc tagi są najwyżej na stronach filmów. [read]: filmy już odczytane, które mają tagi stamtąd. */
    fun withoutTags(rows: List<ResultRow>, read: (SearchResult) -> Boolean): Set<String> =
        rows.flatMap { it.members }.filterNot(read).groupBy { it.sourceId }.filterValues { l -> l.count { it.tags.isEmpty() } * 10 >= l.size * 8 }.keys

    /** Czego brakuje do oceny pozycji [row] w szukaniu [request]; potwierdzonej brakuje najwyżej tagów. */
    fun needs(row: ResultRow, request: SearchRequest): Set<FilmField> {
        val out = HashSet<FilmField>()
        if (row.proof == Proof.OTHER) return out
        if (row.members.all { it.tags.isEmpty() }) out += FilmField.TAGS
        if (row.proof == Proof.UNSURE) {
            when (request.mode) {
                SearchMode.PERSON -> out += FilmField.PEOPLE
                SearchMode.STUDIO -> out += FilmField.STUDIOS
                SearchMode.TAG, SearchMode.TITLE -> out += FilmField.TAGS
                SearchMode.ALL -> {}
            }
            if (request.studios.isNotEmpty()) out += FilmField.STUDIOS
            if (request.tags.isNotEmpty()) out += FilmField.TAGS
        }
        if (!row.proof.confirmed) out += FilmField.DESCRIPTION
        return out
    }

    /** Ile pozycji listy może mieć dane ze stron filmów; bez filmów o kimś innym i ze stron [skipSources]. */
    fun total(rows: List<ResultRow>, skipSources: Set<String>): Int = rows.count { row -> row.proof != Proof.OTHER && row.members.any { it.sourceId !in skipSources } }

    /**
     * Po jednym filmie na pozycję, której czegoś brakuje: najpierw te, których ocena może się zmienić, potem reszta w kolejności
     * listy, najwyżej [perSource] z jednej strony. [useful]: czy strona tego filmu może dać brakujące dane i nie była czytana.
     */
    fun missing(rows: List<ResultRow>, request: SearchRequest, skipSources: Set<String>, perSource: Int, total: Int, useful: (SearchResult, Set<FilmField>) -> Boolean): List<SearchResult> =
        missing(rows, request, skipSources, { perSource }, total, useful)

    fun missing(rows: List<ResultRow>, request: SearchRequest, skipSources: Set<String>, perSource: (String) -> Int, total: Int, useful: (SearchResult, Set<FilmField>) -> Boolean): List<SearchResult> {
        val used = HashMap<String, Int>()
        val out = ArrayList<SearchResult>()
        for (row in rows.sortedBy { if (it.proof.confirmed) 1 else 0 }) {
            if (out.size >= total) break
            val needs = needs(row, request)
            if (needs.isEmpty()) continue
            val r = row.members.firstOrNull { it.sourceId !in skipSources && (used[it.sourceId] ?: 0) < perSource(it.sourceId) && useful(it, needs) } ?: continue
            used.merge(r.sourceId, 1, Int::plus)
            out += r
        }
        return out
    }
}

/** Otwiera strony filmów (sam HTML, bez obrazków) i zapisuje ich dane. Różne serwisy naraz, jeden po kolei z przerwą. */
internal class FilmFiller(private val store: FilmStore) {
    /** Strony, które odmówiły; do końca tego wyszukiwania ich nie pytamy. */
    val refused = HashSet<String>()

    /** [pick]: wskazany przez użytkownika opis danej strony. [onDone] dostaje film i jego długość (0: strona jej nie podaje, null: nie odczytano). */
    suspend fun read(films: List<SearchResult>, pick: (String) -> String, onDone: (SearchResult, Int?) -> Unit, onLog: (String, String) -> Unit) {
        coroutineScope { films.groupBy { it.sourceId }.values.map { list -> async { readSource(list, pick(list[0].sourceId), onDone, onLog) } }.awaitAll() }
    }

    private suspend fun readSource(list: List<SearchResult>, pick: String, onDone: (SearchResult, Int?) -> Unit, onLog: (String, String) -> Unit) {
        val notes = LinkedHashMap<String, Int>()
        val counts = IntArray(4)
        for ((i, r) in list.withIndex()) {
            if (i > 0) delay(Random.nextLong(PAUSE_MS, PAUSE_MS * 2))
            var duration: Int? = null
            val note = try {
                val page = LightWork.filmPage(r)
                if (page.code in REFUSALS) refused += r.sourceId
                if (page.code !in 200..299) "http ${page.code}" else {
                    val info = withContext(Dispatchers.Default) { read(store, r, LightWork.text(page), pick) }
                    if (info == null) "other page" else {
                        duration = info.duration
                        listOf(info.tags.names, info.people.names, info.studios.names).forEachIndexed { n, l -> if (l.isNotEmpty()) counts[n]++ }
                        if (info.description.isNotEmpty()) counts[3]++
                        "ok"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                e.message?.take(20) ?: "error"
            }
            notes.merge(note, 1, Int::plus)
            onDone(r, duration)
            if (r.sourceId in refused) break
        }
        onLog(list[0].sourceId, "video pages: " + notes.entries.joinToString(", ") { "${it.key} x${it.value}" } + " tags=${counts[0]} people=${counts[1]} studios=${counts[2]} desc=${counts[3]}")
    }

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

        private const val PAUSE_MS = 700L
        private val REFUSALS = setOf(401, 403, 429, 503)
    }
}
