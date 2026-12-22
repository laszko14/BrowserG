package com.jhaiian.clint.browser.videosearch

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/** Długość filmu z danych jego strony: tylko pola przeznaczone na długość, bez zgadywania z tekstu. Bez zależności od Androida. */
internal object DurationReader {
    private val LD_BLOCK = Regex("<script\\b[^>]*ld\\+json[^>]*>(.*?)</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LD_DURATION = Regex("\"duration\"\\s*:\\s*\"([^\"]{2,30})\"")
    private val LD_NAME = Regex("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){1,300})\"")
    private val META = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ITEM = Regex("<[a-z]+\\b[^>]*\\bitemprop\\s*=\\s*[\"']?duration\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("([\\w:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))")
    private val TITLE = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ISO = Regex("P?(?:0D)?T?(?:(\\d{1,3})H)?(?:(\\d{1,4})M)?(?:(\\d{1,5})(?:\\.\\d+)?S)?", RegexOption.IGNORE_CASE)
    private val CLOCK = Regex("(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})")
    private val UNICODE = Regex("\\\\u([0-9a-fA-F]{4})")
    private val OG = setOf("og:video:duration", "video:duration")
    private const val MIN_TITLE_MATCH = 0.6f

    /**
     * Długość w sekundach albo 0, gdy strona [html] jej nie podaje, podaje kilka różnych (np. także filmów polecanych) lub jest
     * o innym filmie niż [title], np. po przekierowaniu na stronę główną albo do logowania.
     */
    fun read(html: String, title: String): Int {
        if (!isAbout(html, title)) return 0
        return single(videoData(html).flatMap { v -> LD_DURATION.findAll(v).map { it.groupValues[1] }.toList() })
            ?: single(ITEM.findAll(html).map { m -> attributes(m.value).let { it["content"] ?: it["datetime"] ?: "" } }.toList())
            ?: single(metas(html).filter { (it["property"] ?: it["name"]) in OG }.mapNotNull { it["content"] })
            ?: 0
    }

    fun metas(html: String): List<Map<String, String>> = META.findAll(html).map { attributes(it.value) }.toList()

    /** Bloki JSON-LD z opisem filmu. */
    fun videoData(html: String): List<String> = LD_BLOCK.findAll(html).map { it.groupValues[1] }.filter { it.contains("VideoObject") }.toList()

    /** Czy strona jest o filmie [title]: porównuje nazwę w danych filmu, `og:title` i tytuł strony. */
    fun isAbout(html: String, title: String): Boolean {
        val names = videoData(html).flatMap { v -> LD_NAME.findAll(v).map { unescape(it.groupValues[1]) }.toList() } +
            metas(html).filter { it["property"] == "og:title" || it["name"] == "twitter:title" }.mapNotNull { it["content"] } +
            listOfNotNull(TITLE.find(html)?.groupValues?.get(1))
        return names.any { VideoSearchMatcher.score(title, it) >= MIN_TITLE_MATCH }
    }

    private fun single(values: List<String>): Int? = values.map { seconds(it) }.filter { it > 0 }.distinct().singleOrNull()

    /** „PT12M30S”, liczba sekund albo „12:30”; 0, gdy to nie długość filmu. */
    fun seconds(text: String): Int {
        val t = text.trim()
        val value = t.toDoubleOrNull()?.takeIf { it in 0.0..86_400.0 }?.toInt()
            ?: ISO.matchEntire(t)?.let { m -> number(m, 1) * 3600 + number(m, 2) * 60 + number(m, 3) }
            ?: CLOCK.matchEntire(t)?.let { m -> number(m, 1) * 3600 + number(m, 2) * 60 + number(m, 3) }
            ?: 0
        return if (value in 1 until 86_400) value else 0
    }

    private fun number(m: MatchResult, i: Int) = m.groupValues[i].toIntOrNull() ?: 0

    fun attributes(tag: String): Map<String, String> =
        ATTRIBUTE.findAll(tag).associate { m -> m.groupValues[1].lowercase() to m.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty() }

    fun unescape(text: String) = UNICODE.replace(text) { it.groupValues[1].toInt(16).toChar().toString() }.replace("\\/", "/").replace("\\\"", "\"")
}

/** Długości odczytane ze stron filmów. Klucz to skrót adresu, więc plik nie zdradza, czego szukano. */
internal class DurationStore(private val file: File) {
    private class Entry(val sec: Int, val at: Long)
    private val entries = LinkedHashMap<String, Entry>()
    private var changed = false

    /** null = nie sprawdzano; 0 = strona filmu nie podaje długości. */
    @Synchronized fun get(url: String): Int? = entries[key(url)]?.sec

    @Synchronized fun put(url: String, sec: Int) {
        val k = key(url)
        entries.remove(k)
        entries[k] = Entry(sec, System.currentTimeMillis())
        changed = true
    }

    @Synchronized fun load() {
        val now = System.currentTimeMillis()
        runCatching {
            val root = JSONObject(file.takeIf { it.exists() }?.readText() ?: return)
            root.keys().asSequence().map { k -> root.getJSONObject(k).let { k to Entry(it.getInt("s"), it.getLong("t")) } }
                .filter { now - it.second.at in 0..KEEP_MS }.sortedBy { it.second.at }.forEach { entries.putIfAbsent(it.first, it.second) }
        }
    }

    @Synchronized fun save() {
        if (!changed) return
        val root = JSONObject()
        entries.entries.sortedBy { it.value.at }.takeLast(MAX).forEach { (k, v) -> root.put(k, JSONObject().put("s", v.sec).put("t", v.at)) }
        if (runCatching { file.writeText(root.toString()) }.isSuccess) changed = false
    }

    private fun key(url: String): String =
        MessageDigest.getInstance("SHA-256").digest(PagePatterns.canonical(url).toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    companion object {
        const val FILE = "video_search_durations.json"
        private const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
        private const val MAX = 2000
    }
}

/**
 * Uzupełnia brakujące długości po zakończeniu szukania, ale tylko tam, gdzie mogą rozstrzygnąć o połączeniu
 * ([ResultMerger.missingDurations]). Osobny obiekt na każde wyszukiwanie: pilnuje, żeby łącznie otworzyć niewiele stron. Kod każdej otwartej strony dostaje też [onPage], żeby nie pobierać jej drugi raz.
 */
internal class DurationFiller(context: Context, private val onPage: (SearchResult, String) -> Unit) {
    private val store = DurationStore(File(context.filesDir, DurationStore.FILE))
    private var loaded = false
    private val asked = HashSet<String>()
    private val perSource = HashMap<String, Int>()
    private val refused = HashSet<String>()

    /**
     * Zwraca długości (adres wyniku → sekundy) dla [wanted], podanych od najważniejszego. Strony różnych domen pobiera
     * naraz, z jednej po kolei z przerwą. [onLog] dostaje (strona, wiersz bez adresu).
     */
    suspend fun fill(wanted: List<SearchResult>, onLog: (String, String) -> Unit): Map<String, Int> {
        if (!loaded) { withContext(Dispatchers.IO) { store.load() }; loaded = true }
        val found = HashMap<String, Int>()
        val picked = ArrayList<SearchResult>()
        for (r in wanted) {
            val saved = store.get(r.url)
            if (saved != null) { if (saved > 0) found[r.url] = saved; continue }
            if (asked.size >= MAX_TOTAL || r.sourceId in refused || (perSource[r.sourceId] ?: 0) >= MAX_PER_SOURCE || !asked.add(r.url)) continue
            perSource.merge(r.sourceId, 1, Int::plus)
            picked += r
        }
        try {
            coroutineScope { picked.groupBy { it.sourceId }.values.map { list -> async { readSource(list, onLog) } }.awaitAll() }.forEach { found += it }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { store.save() }
        }
        return found
    }

    /** Długości poznane przy innej okazji (adres filmu → sekundy). */
    suspend fun learn(found: Map<String, Int>) = withContext(NonCancellable + Dispatchers.IO) {
        if (!loaded) { store.load(); loaded = true }
        found.forEach { (url, sec) -> store.put(url, sec) }
        store.save()
    }

    private suspend fun readSource(list: List<SearchResult>, onLog: (String, String) -> Unit): Map<String, Int> {
        val found = HashMap<String, Int>()
        val notes = ArrayList<String>()
        for ((i, r) in list.withIndex()) {
            if (i > 0) delay(Random.nextLong(PAUSE_MS, PAUSE_MS * 2))
            val page = try {
                GeckoFetch.get(r.url, VideoSearchThumbs.refererOf(r.url), MAX_BYTES, truncate = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                notes += e.message?.take(20) ?: "error"
                continue
            }
            if (page.code !in 200..299) {
                notes += "http ${page.code}"
                // Odmowa: nie pytamy tej strony dalej w tym wyszukiwaniu.
                if (page.code in REFUSALS) { refused += r.sourceId; break }
                continue
            }
            val sec = withContext(Dispatchers.Default) {
                val html = PageText.decode(page.bytes, page.type)
                onPage(r, html)
                DurationReader.read(html, r.title)
            }
            store.put(r.url, sec)
            if (sec > 0) found[r.url] = sec
            notes += if (sec > 0) "${sec}s" else "none"
        }
        onLog(list[0].sourceId, "durations from video pages: ${notes.joinToString(", ")}")
        return found
    }

    private companion object {
        const val MAX_TOTAL = 15
        const val MAX_PER_SOURCE = 5
        const val MAX_BYTES = 1_500_000
        const val PAUSE_MS = 700L
        val REFUSALS = setOf(401, 403, 429, 503)
    }
}
