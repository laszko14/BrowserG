package com.jhaiian.clint.browser.videosearch

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Świeże wyniki wystarczą bez pytania stron, starsze pokazują się od razu i są odświeżane, a najstarszych nie ma. */
internal enum class CacheAge { FRESH, STALE, OLD }

/** Zapamiętane szukanie: kiedy ruszyło, wyniki i strony, które odpowiedziały (id → [VideoSearchCache.signature]). */
internal class CachedSearch(val at: Long, val sources: Map<String, String>, val results: List<SearchResult>)

/**
 * Pamięć wyników wyszukiwania: jeden plik na zapytanie i ustawienia, w prywatnym katalogu aplikacji. Nazwa pliku zaczyna się
 * od skrótu zapytania, żeby usunąć je razem z wpisem historii. Funkcje z [Context] wywołuj poza głównym wątkiem.
 */
internal object VideoSearchCache {
    const val FRESH_MS = 30 * 60_000L
    const val KEEP_MS = 24 * 3_600_000L
    const val MAX_SEARCHES = 20
    /** Większych list nie zapisujemy wcale, żeby z pamięci nie wracała ucięta. */
    const val MAX_RESULTS = 1000
    private const val DIR = "video_search_cache"

    fun age(at: Long, now: Long): CacheAge = when (now - at) {
        in 0 until FRESH_MS -> CacheAge.FRESH
        in FRESH_MS until KEEP_MS -> CacheAge.STALE
        else -> CacheAge.OLD
    }

    /** Pliki do usunięcia: przeterminowane i nadmiarowe, od najstarszych. [files]: nazwa → czas zapisu. */
    fun surplus(files: Map<String, Long>, now: Long): Set<String> {
        val alive = files.filterValues { age(it, now) != CacheAge.OLD }.entries.sortedByDescending { it.value }.take(MAX_SEARCHES).map { it.key }
        return files.keys - alive.toSet()
    }

    /** Czego z ustawień strony zależą jej wyniki; po zmianie pytamy ją od nowa. */
    fun signature(s: SearchSource): String = digest((listOf(s.template, s.mode, s.pageStart, s.pageStep, s.personTemplate, s.tagTemplate) + listOf(s.studioTemplate, s.categoryTemplate).filter { it.isNotEmpty() }).joinToString("\n"))

    fun fileName(query: String, settings: String): String = prefix(query) + digest(settings)

    private fun prefix(query: String) = digest(query.trim().lowercase()) + "-"

    private fun digest(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private fun dir(context: Context) = File(context.filesDir, DIR)

    fun load(context: Context, name: String): CachedSearch? = runCatching {
        val file = File(dir(context), name).takeIf { it.exists() } ?: return null
        val root = JSONObject(file.readText())
        val sources = root.getJSONObject("s")
        CachedSearch(root.getLong("at"), sources.keys().asSequence().associateWith { sources.getString(it) }, VideoSearchPrefs.resultsFromJson(root.getJSONArray("r")))
    }.getOrNull()

    fun save(context: Context, name: String, value: CachedSearch, now: Long) {
        runCatching {
            val dir = dir(context).apply { mkdirs() }
            if (value.results.isEmpty() || value.sources.isEmpty() || value.results.size > MAX_RESULTS) File(dir, name).delete()
            else File(dir, name).writeText(JSONObject().put("at", value.at).put("s", JSONObject(value.sources)).put("r", VideoSearchPrefs.resultsToJson(value.results)).toString())
            val files = dir.listFiles().orEmpty()
            val extra = surplus(files.associate { it.name to it.lastModified() }, now)
            files.filter { it.name in extra }.forEach { it.delete() }
        }
    }

    /** Usuwa zapamiętane wyniki jednego zapytania, przy wszystkich ustawieniach. */
    fun remove(context: Context, query: String) {
        val prefix = prefix(query)
        runCatching { dir(context).listFiles().orEmpty().filter { it.name.startsWith(prefix) }.forEach { it.delete() } }
    }

    fun clear(context: Context) { runCatching { dir(context).deleteRecursively() } }
}
