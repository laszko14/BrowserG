package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/** Tagi ze strony filmu: najpierw [sure] pewnych (dane filmu, linki oznaczone jako tag), potem z linków do działów, wśród których bywa menu. */
internal data class PageTags(val names: List<String>, val sure: Int)

/** Odczyt tagów z kodu strony filmu. Bez zależności od Androida. */
internal object TagReader {
    private val LD_TAGS = Regex("\"(?:keywords|genre)\"\\s*:\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|\\[([^\\]]*)\\])")
    private val STRING = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val LINK = Regex("<a\\b([^>]*)>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MARKUP = Regex("<[^>]*>")
    private val COUNT = Regex("\\s*(?:\\(\\s*[\\d.,\\s]+[kKmM]?\\s*\\)|\\b\\d[\\d.,]*[kKmM]?)\\s*$")
    private val NUMBER = Regex("&#(x[0-9a-fA-F]{1,5}|\\d{1,6});")
    private val META = setOf("video:tag", "og:video:tag", "article:tag")
    private val GENERIC = setOf("all", "more", "video", "videos", "wideo", "film", "filmy", "movie", "movies", "porn", "xxx", "hd", "home", "new", "popular", "wszystkie", "wiecej", "see all", "show more", "all categories", "all tags")
    private const val MAX = 60

    /** null, gdy strona jest o innym filmie niż [title] (np. przekierowanie do logowania). */
    fun read(html: String, title: String): PageTags? {
        if (!DurationReader.isAbout(html, title)) return null
        val sure = ArrayList<String>()
        DurationReader.videoData(html).forEach { v ->
            LD_TAGS.findAll(v).forEach { m ->
                if (m.groupValues[1].isNotEmpty()) sure += DurationReader.unescape(m.groupValues[1]).split(',', ';')
                else STRING.findAll(m.groupValues[2]).forEach { sure += DurationReader.unescape(it.groupValues[1]).split(',') }
            }
        }
        DurationReader.metas(html).filter { (it["property"] ?: it["name"])?.lowercase() in META }.forEach { sure += it["content"].orEmpty().split(',') }
        val links = ArrayList<String>()
        for (m in LINK.findAll(html)) {
            val a = DurationReader.attributes(m.groupValues[1])
            val href = a["href"].orEmpty().replace("&amp;", "&").let { if ("://" in it || it.startsWith("/")) it else "/$it" }
            val marked = a["rel"].orEmpty().lowercase().split(' ').contains("tag")
            if (!marked && !(SectionPatterns.usable(href) && SectionPatterns.rank(href, SectionKind.TAG) == 0)) continue
            // Bez tego link do działu aktorki oznaczony rel="tag" (WordPress) stałby się tagiem.
            if (SectionPatterns.usable(href) && SectionPatterns.rank(href, SectionKind.PERSON) == 0) continue
            (if (marked) sure else links) += m.groupValues[2].replace(MARKUP, " ").replace(COUNT, "")
        }
        val first = clean(sure, title)
        val keys = first.mapTo(HashSet()) { TagIndex.key(it) }
        return PageTags((first + clean(links, title).filter { TagIndex.key(it) !in keys }).take(MAX), minOf(first.size, MAX))
    }

    private fun clean(names: List<String>, title: String): List<String> {
        val film = VideoSearchMatcher.normalize(title)
        return names.map { decode(it).trim().trimStart('#').replace(Regex("\\s+"), " ") }.filter { n ->
            val norm = VideoSearchMatcher.normalize(n)
            norm.length in 2..40 && norm.any { it.isLetter() } && norm.count { it == ' ' } <= 4 && norm != film && norm !in GENERIC && SectionPatterns.kindOf(norm) == null
        }.distinctBy { TagIndex.key(it) }
    }

    private fun decode(text: String): String = NUMBER.replace(text) { m ->
        val n = m.groupValues[1]
        val code = (if (n[0] == 'x') n.drop(1).toIntOrNull(16) else n.toIntOrNull()) ?: 0
        if (code in 32..0xFFFF) code.toChar().toString() else " "
    }.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}

/**
 * Tagi odczytane ze stron filmów, zapamiętane na dłużej. Adres filmu jest zapisany jako skrót. Zapamiętane są wszystkie
 * nazwy ze strony, bo menu serwisu da się odróżnić dopiero po kilku filmach ([usual]).
 */
internal class TagStore(private val file: File) {
    private class Entry(val at: Long, val sure: Int, val names: List<String>)
    /** Strona → skrót adresu → tagi, od najdawniej zapisanych. */
    private val sites = HashMap<String, LinkedHashMap<String, Entry>>()
    private val menus = HashMap<String, Set<String>>()
    private var loaded = false
    private var changed = false

    @Synchronized fun known(r: SearchResult): Boolean = sites[r.sourceId]?.containsKey(key(r.url)) == true

    @Synchronized fun put(sourceId: String, url: String, tags: PageTags, now: Long = System.currentTimeMillis()) {
        val list = sites.getOrPut(sourceId) { LinkedHashMap() }
        val k = key(url)
        list.remove(k)
        list[k] = Entry(now, tags.sure, tags.names)
        menus.remove(sourceId)
        changed = true
    }

    /** Nazwy z linków obecnych przy prawie każdym filmie strony: to jej menu, a nie opis filmu. Pewnych tagów to nie dotyczy. */
    @Synchronized fun usual(sourceId: String): Set<String> = menus.getOrPut(sourceId) {
        val pages = sites[sourceId]?.values.orEmpty().filter { it.names.isNotEmpty() }.toList().takeLast(SAMPLE)
        if (pages.size < MIN_PAGES) emptySet()
        else pages.flatMap { p -> p.names.drop(p.sure).map { TagIndex.key(it) }.distinct() }.groupingBy { it }.eachCount().filterValues { it >= pages.size * 0.9f }.keys.toSet()
    }

    /** Tagi filmu [r]: te z listy wyników i te z jego strony, bez menu serwisu. */
    @Synchronized fun tagsOf(r: SearchResult): List<String> {
        val entry = sites[r.sourceId]?.get(key(r.url))
        val menu = usual(r.sourceId)
        val pages = sites[r.sourceId]?.values?.count { it.names.isNotEmpty() } ?: 0
        // Zanim wiadomo, co jest menu, długa lista działów mówi za mało.
        val page = entry?.let { if (pages < MIN_PAGES && it.names.size - it.sure > MAX_UNSURE) it.names.take(it.sure) else it.names }.orEmpty()
        val sure = entry?.let { it.names.take(it.sure) }.orEmpty().mapTo(HashSet()) { TagIndex.key(it) }
        return (r.tags + page).distinctBy { TagIndex.key(it) }.filter { t -> TagIndex.key(t).let { it in sure || it !in menu } }.take(MAX_TAGS)
    }

    @Synchronized fun load() {
        if (loaded) return
        loaded = true
        val now = System.currentTimeMillis()
        var names = emptyList<String>()
        var list = LinkedHashMap<String, Entry>()
        // Uszkodzony wiersz pomijamy, reszta pliku nadal się przyda.
        runCatching { if (file.exists()) file.readLines() else emptyList() }.getOrDefault(emptyList()).forEach { line ->
            runCatching {
                val p = line.split('\t')
                if (p[0] == "s") {
                    names = p.drop(2)
                    list = sites.getOrPut(p[1]) { LinkedHashMap() }
                } else if (p[0] == "f" && now - p[2].toLong() in 0..KEEP_MS) {
                    val tags = p[4].split(',').mapNotNull { i -> i.toIntOrNull()?.let { names.getOrNull(it) } }
                    list[p[1]] = Entry(p[2].toLong(), minOf(p[3].toInt(), tags.size), tags)
                }
            }
        }
        menus.clear()
    }

    /** Zapis: wiersz `s` to strona i jej nazwy tagów, kolejne `f` to filmy z numerami nazw. */
    @Synchronized fun save() {
        if (!changed) return
        val oldest = sites.values.flatMap { l -> l.values.map { it.at } }.sortedDescending().getOrNull(MAX_FILMS - 1) ?: 0L
        val out = StringBuilder()
        sites.forEach { (id, list) ->
            val index = LinkedHashMap<String, Int>()
            val films = list.filterValues { it.at >= oldest }.map { (k, e) ->
                listOf("f", k, e.at, e.sure, e.names.joinToString(",") { n -> index.getOrPut(n) { index.size }.toString() }).joinToString("\t")
            }
            if (films.isNotEmpty()) out.append((listOf("s", id) + index.keys).joinToString("\t")).append('\n').append(films.joinToString("\n")).append('\n')
        }
        if (runCatching { file.writeText(out.toString()) }.isSuccess) changed = false
    }

    @Synchronized fun clear() {
        sites.clear()
        menus.clear()
        changed = false
        runCatching { file.delete() }
    }

    private fun key(url: String): String =
        MessageDigest.getInstance("SHA-256").digest(PagePatterns.canonical(url).toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    companion object {
        const val FILE = "video_search_tags.txt"
        private const val KEEP_MS = 90L * 24 * 60 * 60 * 1000
        private const val MAX_FILMS = 3000
        private const val MIN_PAGES = 4
        private const val SAMPLE = 40
        private const val MAX_UNSURE = 25
        private const val MAX_TAGS = 40
    }
}

/** Tag na liście do wyboru: nazwa i liczba pasujących pozycji. */
internal data class TagCount(val name: String, val count: Int) {
    val key: String get() = TagIndex.key(name)
}

/** Dopasowanie tagów do pozycji na liście. Bez zależności od Androida. */
internal object TagIndex {
    private const val MAX_COUNTED = 300

    /** Zapis do porównań: bez wielkości liter, odstępów i angielskiej liczby mnogiej, np. „Beach-Parties” i „beach party”. */
    fun key(name: String): String = stems(name).joinToString("")

    private fun stems(text: String): List<String> = VideoSearchMatcher.tokens(text).map { w ->
        when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            else -> w
        }
    }

    /** Tagi i tytuły jednej pozycji przygotowane do wielu porównań. */
    class Prepared(val row: ResultRow) {
        private val tags = row.members.flatMap { it.tags }.map { stems(it) }
        private val keys = tags.mapTo(HashSet()) { it.joinToString("") }
        private val titles = row.members.map { m -> " " + stems(m.title).joinToString(" ") + " " }
        val hasTags: Boolean get() = tags.isNotEmpty()

        /** Ten sam tag, dłuższy tag z tymi słowami („plaża” i „plaża nocą”) albo te słowa w tytule. */
        fun fits(tag: String): Boolean {
            val words = stems(tag)
            if (words.isEmpty()) return true
            return words.joinToString("") in keys || tags.any { it.size > words.size && it.containsAll(words) } || titles.any { " ${words.joinToString(" ")} " in it }
        }
    }

    /** Tagi pozycji [rows], od najczęstszych, a na końcu te, które mają wszystkie pozycje, bo niczego nie zawężą; bez nazw z [skip] (np. szukana osoba) i bez osób podanych przy filmach. */
    fun count(rows: List<Prepared>, skip: List<String>): List<TagCount> {
        val hidden = (skip + rows.flatMap { r -> r.row.members.flatMap { it.people } }.distinct()).mapTo(HashSet()) { key(it) }
        val names = LinkedHashMap<String, HashMap<String, Int>>()
        rows.forEach { r ->
            r.row.members.flatMap { it.tags }.distinctBy { key(it) }.forEach { t ->
                val k = key(t)
                if (k.isNotEmpty() && k !in hidden) names.getOrPut(k) { HashMap() }.merge(t, 1, Int::plus)
            }
        }
        return names.values.sortedByDescending { it.values.sum() }.take(MAX_COUNTED).map { forms ->
            val name = forms.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key
            TagCount(name, rows.count { it.fits(name) })
        }.sortedWith(compareBy<TagCount> { it.count == rows.size }.thenByDescending { it.count }.thenBy { it.name.lowercase() })
    }

    /** Filmy, których strony warto otworzyć: po jednym na pozycję bez tagów, w kolejności listy, najwyżej [perSource] z jednej strony. */
    fun missing(rows: List<ResultRow>, skipSources: Set<String>, perSource: Int, total: Int, known: (SearchResult) -> Boolean): List<SearchResult> {
        val used = HashMap<String, Int>()
        val out = ArrayList<SearchResult>()
        for (row in rows) {
            if (out.size >= total) break
            if (row.members.any { it.tags.isNotEmpty() }) continue
            val r = row.members.firstOrNull { it.sourceId !in skipSources && (used[it.sourceId] ?: 0) < perSource && !known(it) } ?: continue
            used.merge(r.sourceId, 1, Int::plus)
            out += r
        }
        return out
    }
}

/** Otwiera strony filmów (sam HTML, bez obrazków) i zapisuje ich tagi. Różne serwisy naraz, jeden po kolei z przerwą. */
internal class TagFiller(private val store: TagStore) {
    /** Strony, które odmówiły; do końca tego wyszukiwania ich nie pytamy. */
    val refused = HashSet<String>()

    suspend fun read(films: List<SearchResult>, onDone: () -> Unit, onLog: (String, String) -> Unit) {
        coroutineScope { films.groupBy { it.sourceId }.values.map { list -> async { readSource(list, onDone, onLog) } }.awaitAll() }
    }

    private suspend fun readSource(list: List<SearchResult>, onDone: () -> Unit, onLog: (String, String) -> Unit) {
        val notes = LinkedHashMap<String, Int>()
        for ((i, r) in list.withIndex()) {
            if (i > 0) delay(Random.nextLong(PAUSE_MS, PAUSE_MS * 2))
            val note = try {
                val page = GeckoFetch.get(r.url, VideoSearchThumbs.refererOf(r.url), MAX_BYTES, truncate = true)
                if (page.code in REFUSALS) refused += r.sourceId
                if (page.code !in 200..299) "http ${page.code}" else {
                    val tags = withContext(Dispatchers.Default) { TagReader.read(PageText.decode(page.bytes, page.type), r.title) }
                    store.put(r.sourceId, r.url, tags ?: PageTags(emptyList(), 0))
                    if (tags == null) "other page" else if (tags.names.isEmpty()) "none" else "ok"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                e.message?.take(20) ?: "error"
            }
            notes.merge(note, 1, Int::plus)
            onDone()
            if (r.sourceId in refused) break
        }
        onLog(list[0].sourceId, "tags from video pages: " + notes.entries.joinToString(", ") { "${it.key} x${it.value}" } + " menu=" + store.usual(list[0].sourceId).size)
    }

    private companion object {
        const val MAX_BYTES = 1_500_000
        const val PAUSE_MS = 700L
        val REFUSALS = setOf(401, 403, 429, 503)
    }
}
