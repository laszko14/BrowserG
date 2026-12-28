package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Spisy stron zapisane w telefonie, po jednym pliku na stronę. Znikają razem ze stroną i przy czyszczeniu pamięci
 * wyszukiwarki. Do kopii zapasowej nie trafiają.
 */
internal object SiteCatalogs {
    private const val DIR = "video_search_catalogs"
    @Volatile private var dir: File? = null
    private val cached = ConcurrentHashMap<String, SiteCatalog>()
    /** Strony, których spisu szukano na dysku, i chwila ostatniej nieudanej próby odczytu. */
    private val looked = ConcurrentHashMap.newKeySet<String>()
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    fun init(context: Context) { if (dir == null) dir = File(context.applicationContext.filesDir, DIR) }

    /** Spis wczytany już do pamięci. */
    fun get(id: String): SiteCatalog? = cached[id]

    private fun file(id: String): File? = dir?.let { File(it, id.filter { c -> c.isLetterOrDigit() || c in "_-" } + ".json") }

    /** Czeka na odczyt, który już trwa: bez tego drugi pytający uznałby, że spisu nie ma, i pobierał go od nowa. */
    suspend fun load(id: String): SiteCatalog? = cached[id] ?: locks.getOrPut(id) { Mutex() }.withLock {
        cached[id] ?: if (!looked.add(id)) null else withContext(Dispatchers.IO) {
            runCatching { file(id)?.takeIf { it.exists() }?.readText() }.getOrNull()?.let { SiteCatalog.parse(it) }?.also { cached[id] = it }
        }
    }

    private suspend fun save(id: String, catalog: SiteCatalog) {
        cached[id] = catalog
        withContext(Dispatchers.IO) { runCatching { file(id)?.apply { parentFile?.mkdirs() }?.writeText(catalog.encode()) } }
    }

    fun forget(id: String) {
        cached.remove(id)
        failedAt.remove(id)
        runCatching { file(id)?.delete() }
    }

    fun clear() {
        cached.clear()
        failedAt.clear()
        runCatching { dir?.deleteRecursively() }
    }

    /** Czy warto czytać spis: nie ma go albo jest stary, a ostatnia próba nie zawiodła przed chwilą. */
    fun due(id: String, now: Long): Boolean = cached[id]?.fresh(now) != true && now - (failedAt[id] ?: 0L) > RETRY_MS

    /**
     * Aktualny spis strony [source]: zapamiętany, a gdy go nie ma, jest stary albo [force], odczytany od nowa ([CatalogBuilder]).
     * Dwie prośby o tę samą stronę czekają na jeden odczyt. Po niepowodzeniu zostaje poprzedni.
     */
    suspend fun current(source: SearchSource, force: Boolean = false, render: suspend (String) -> List<CatalogReader.Link>? = { null }, log: (String) -> Unit): SiteCatalog? {
        val asked = System.currentTimeMillis()
        load(source.id)
        return locks.getOrPut(source.id) { Mutex() }.withLock {
            val old = cached[source.id]
            if (if (force) old != null && old.at >= asked else !due(source.id, asked)) return@withLock old
            val built = CatalogBuilder({ GeckoFetch.page(it, CatalogBuilder.MAX_BYTES).let { p -> CatalogBuilder.Page(p.code, p.url.ifEmpty { it }, p.html, p.challenge) } },
                { String(GeckoFetch.get(it, source.template.substringBefore("{q"), CatalogBuilder.MAX_BYTES).let { a -> if (a.code in 200..299) a.bytes else ByteArray(0) }, Charsets.UTF_8) }, render, log).build(source.template)
            if (built == null) { failedAt[source.id] = System.currentTimeMillis(); old } else { save(source.id, built); built }
        }
    }

    /** Prawdziwy adres działu ze stron filmów i wyników albo ze spisu; null, gdy go nie znamy albo wiadomo, że nie działa. */
    fun address(id: String, kind: SectionKind, name: String): String? =
        SectionMemory.get(id, kind, name) ?: if (SectionMemory.missing(id, kind, name)) null else cached[id]?.find(kind, name)?.url

    /** Karta możliwości strony [source] dla każdego rodzaju. */
    fun abilities(prefs: SharedPreferences, source: SearchSource, now: Long = System.currentTimeMillis()): Map<SectionKind, KindAbility> {
        val fields = SiteFieldsStore.get(prefs, source.id)
        val forced = SiteAbilities.parseForced(SiteProfileStore.text(prefs, SiteProfileStore.PREF_KINDS, source.id))
        return SectionKind.entries.associateWith { kind ->
            val template = source.sectionTemplate(kind).ifEmpty { VideoSearchPrefs.section(prefs, source.id, kind).template }
            SiteAbilities.of(kind, cached[source.id], template.isNotEmpty() && !SectionPatterns.borrowed(template, kind), fields, now, forced[kind])
        }
    }

    fun forced(prefs: SharedPreferences, id: String): Map<SectionKind, Boolean> = SiteAbilities.parseForced(SiteProfileStore.text(prefs, SiteProfileStore.PREF_KINDS, id))

    fun saveForced(prefs: SharedPreferences, id: String, kind: SectionKind, value: Boolean?) {
        val next = forced(prefs, id).let { if (value == null) it - kind else it + (kind to value) }
        SiteProfileStore.saveText(prefs, SiteProfileStore.PREF_KINDS, id, SiteAbilities.encodeForced(next).ifEmpty { null })
    }

    private const val RETRY_MS = 6L * 3_600_000L
}

/**
 * Czyta spis strony: stronę główną, listy nazw WordPressa i strony spisów (`/categories/`). [page] i [data] pobierają samą treść,
 * a [render] otwiera stronę w ukrytej karcie, gdy jej kod nie ma linków, bo listę układa skrypt.
 */
internal class CatalogBuilder(
    private val page: suspend (String) -> Page, private val data: suspend (String) -> String,
    private val render: suspend (String) -> List<CatalogReader.Link>?, private val log: (String) -> Unit, private val pauseMs: Long = 400L
) {
    class Page(val code: Int, val url: String, val html: String, val challenge: Boolean = false)

    private suspend fun <T> attempt(label: String, block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: Throwable) {
        log("catalog $label ${e.javaClass.simpleName}")
        null
    }

    private suspend fun links(url: String): Pair<String, List<CatalogReader.Link>>? {
        val p = attempt("page") { page(url) } ?: return null
        if (p.code !in 200..299 || p.challenge) { log("catalog page code=${p.code} challenge=${p.challenge}"); return null }
        return withContext(Dispatchers.Default) { p.url to CatalogReader.links(p.html, p.url) }
    }

    /** null: strona nie odpowiedziała, więc nic o niej nie wiadomo. */
    suspend fun build(template: String): SiteCatalog? {
        val origin = SiteTemplates.origin(template) ?: return null
        val home = attempt("home") { page("$origin/") } ?: return null
        if (home.code !in 200..299 || home.challenge) { log("catalog home code=${home.code} challenge=${home.challenge}"); return null }
        var links = withContext(Dispatchers.Default) { CatalogReader.links(home.html, home.url) }
        if (links.size < MIN_LINKS) links = attempt("home tab") { render(home.url) }?.takeIf { it.size > links.size } ?: links
        if (links.size < MIN_LINKS) { log("catalog home links=${links.size}, unknown"); return null }
        val lists = HashMap<SectionKind, List<CatalogEntry>>()
        val present = HashSet(CatalogReader.kinds(links))
        val root = WordPressFilms.root(home.html, home.url)
        if (root != null) wordPress(root, home.url).forEach { (kind, list) -> present += kind; if (list.isNotEmpty()) lists[kind] = list }
        val indexes = CatalogReader.indexes(links)
        for (kind in SectionKind.entries) {
            if (lists[kind].orEmpty().size >= ENOUGH) continue
            val found = LinkedHashMap<String, CatalogEntry>()
            lists[kind].orEmpty().forEach { found[it.key] = it }
            for (first in indexes[kind].orEmpty()) {
                index(first, kind).forEach { found.putIfAbsent(it.key, it) }
                if (found.size >= ENOUGH) break
            }
            // Menu strony głównej też bywa pełnym spisem kategorii.
            CatalogReader.entries(links, kind, index = false).forEach { found.putIfAbsent(it.key, it) }
            if (found.isNotEmpty()) lists[kind] = found.values.toList()
        }
        val sorted = lists.mapValues { (kind, l) -> (if (l.any { it.count > 0 }) l.sortedByDescending { it.count } else l).take(if (kind == SectionKind.CATEGORY) MAX_CATEGORIES else MAX_NAMES) }
        log("catalog wp=${root != null} " + SectionKind.entries.joinToString(" ") { k -> "$k=${sorted[k]?.size ?: 0}${if (k in present) "" else "-"}/${sorted[k].orEmpty().count { it.count > 0 }}" })
        return SiteCatalog(System.currentTimeMillis(), sorted, present)
    }

    private suspend fun wordPress(root: String, home: String): Map<SectionKind, List<CatalogEntry>> {
        val bases = attempt("taxonomies") { data("$root/wp/v2/taxonomies") }?.let { CatalogReader.taxonomies(it) }.orEmpty()
        return bases.mapValues { (kind, list) ->
            val out = LinkedHashMap<String, CatalogEntry>()
            for (base in list) for (n in 1..(if (kind == SectionKind.CATEGORY) WP_PAGES else 1)) {
                delay(pauseMs)
                val terms = attempt("terms") { data("$root/wp/v2/$base?per_page=$WP_BATCH&page=$n&orderby=count&order=desc&hide_empty=true&_fields=name,count,link") }?.let { CatalogReader.terms(it, home) }.orEmpty()
                terms.forEach { out.putIfAbsent(it.key, it) }
                if (terms.size < WP_BATCH / 2) break
            }
            out.values.toList()
        }.filterValues { it.isNotEmpty() }
    }

    private suspend fun index(first: String, kind: SectionKind): List<CatalogEntry> {
        val out = LinkedHashMap<String, CatalogEntry>()
        var url = first
        var base = ""
        for (n in 1..(if (kind == SectionKind.CATEGORY) INDEX_PAGES else 1)) {
            delay(pauseMs)
            val (at, links) = links(url) ?: break
            if (n == 1) base = at
            var entries = withContext(Dispatchers.Default) { CatalogReader.entries(links, kind, index = true) }
            if (n == 1 && entries.size < ENOUGH) entries = attempt("tab") { render(at) }?.let { CatalogReader.entries(it, kind, index = true) }?.takeIf { it.size > entries.size } ?: entries
            val before = out.size
            entries.forEach { out.putIfAbsent(it.key, it) }
            // Strona bez nowych nazw to koniec spisu albo serwer, który pomija numer.
            if (out.size == before) break
            url = CatalogReader.nextPage(base, at, links, n) ?: break
        }
        return out.values.toList()
    }

    companion object {
        const val MAX_BYTES = 3_000_000
        private const val MIN_LINKS = 10
        private const val ENOUGH = 5
        private const val INDEX_PAGES = 12
        private const val WP_BATCH = 100
        private const val WP_PAGES = 5
        private const val MAX_CATEGORIES = 1000
        private const val MAX_NAMES = 200
    }
}
