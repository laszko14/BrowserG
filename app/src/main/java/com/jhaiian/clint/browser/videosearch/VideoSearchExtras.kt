package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dodatkowa lista filmów jednej strony obok zwykłych wyników: dział osoby lub tagu ([target] to numer szukanej nazwy)
 * albo dodatkowe zapytanie (`target` = [NO_TARGET]). [next] to adres następnej strony tej listy, null na końcu;
 * z listy [once] czytana jest tylko pierwsza strona.
 */
internal class ExtraList(
    val label: String, val target: Int, val name: String, var next: String?, val template: String = "", val learned: Boolean = false, val once: Boolean = false,
    /** Nazwę działu potwierdza tekst linku albo spis strony, a nie sam adres. */
    val named: Boolean = false,
    /** Adres znaleziony przed chwilą na stronie: gdy zawiedzie, nie ma już czego szukać. */
    val fresh: Boolean = false,
    /** Zapytanie z tagiem: jego filmy mają pierwszeństwo przy czytaniu stron filmów. */
    val hint: Boolean = false,
    /** Rodzaj działu, gdy inny niż wynika z trybu szukania: przy dodatkowej kategorii lub tagu [target] to numer z [SearchRequest.conditions]. */
    val kind: SectionKind? = null,
    /** Lista dodatkowego warunku: mówi, które filmy go spełniają, a na ekran trafiają z niej tylko potwierdzone pod każdym względem. */
    val member: Boolean = false,
    /** Filtr samej strony: lista zawężona z tej, na której były filmy [base0]. Taka sama lista oznacza, że filtr nie działa. */
    val base0: Set<String>? = null,
    /** Dział, z którego filtr zawęził listę, więc jego filmy należą też do niego. */
    val also: Int = NO_TARGET
) {
    val address: String = next.orEmpty()
    /** Dział okazał się zły albo go nie ma i nie szukano jeszcze innego. */
    var failed = false
    var page = 0
    /** Końcowy adres pierwszej strony listy. */
    var base = ""
    /** Dowodem jest dział, który zgadza się z nazwą i ma choć jeden film potwierdzony w inny sposób. */
    var trusted = false
    val isSection: Boolean get() = target >= 0
    /** Numery nazw, których dotyczą filmy zaufanej listy. */
    val proves: Set<Int> get() = if (trusted) setOf(target, also).filterTo(HashSet()) { it >= 0 } else emptySet()

    companion object {
        const val NO_TARGET = -1
    }
}

/** Link do działu szukanej nazwy numer [target]; [named] jak w [ExtraList]. */
internal class SectionLink(val target: Int, val url: String, val named: Boolean = false)

/**
 * Adresy działów, których nie da się zbudować z nazwy (np. mają numer), i nazwy, których strona nie ma. Tylko w pamięci:
 * ustawienia strony mają nie znać nazwisk ([LearnedSection]). Adresy ze stron filmów trzyma na dysku [FilmStore], razem z ich
 * danymi, i podaje je tu po odczycie.
 */
internal object SectionMemory {
    private const val MAX = 4000
    private const val NONE = ""
    private val urls = LinkedHashMap<String, String>()

    private fun key(id: String, kind: SectionKind, name: String) = "$id|${kind.key}|${VideoSearchMatcher.normalize(name)}"

    @Synchronized fun get(id: String, kind: SectionKind, name: String): String? = urls[key(id, kind, name)]?.takeIf { it != NONE }

    @Synchronized fun missing(id: String, kind: SectionKind, name: String): Boolean = urls[key(id, kind, name)] == NONE

    /** [url] null: strona nie ma działu [name]. */
    @Synchronized fun put(id: String, kind: SectionKind, name: String, url: String?) {
        val k = key(id, kind, name)
        urls.remove(k)
        urls[k] = url ?: NONE
        if (urls.size > MAX) urls.remove(urls.keys.first())
    }

    /** Adres ze strony filmu: nie zastępuje sprawdzonego. */
    @Synchronized fun offer(id: String, a: SectionAddress) { if (get(id, a.kind, a.name) == null) put(id, a.kind, a.name, a.url) }

    /** Pozwala jeszcze raz poszukać nazw, których strona nie miała. */
    @Synchronized fun retry(id: String) { urls.entries.removeAll { it.key.startsWith("$id|") && it.value == NONE } }

    @Synchronized fun forget(id: String, kind: SectionKind, name: String) { urls.remove(key(id, kind, name)) }

    @Synchronized fun clear(id: String? = null) { if (id == null) urls.clear() else urls.keys.removeAll { it.startsWith("$id|") } }
}

/** Czyste funkcje do czytania działów. */
internal object ExtraLists {
    /**
     * Czy pobrana strona to naprawdę dział [name]: nazwa w końcowym adresie (albo adres dokładnie z [template]) oraz w nagłówku
     * lub tytule. [requested]: adres, którego dział potwierdził już tekst linku; wystarczy, że strona go nie zmieniła. Liczba z adresu, która stoi też w nagłówku („Top 10”), należy do nazwy, więc to inny dział.
     */
    fun belongsTo(name: String, url: String, title: String, heading: String, template: String = "", requested: String = ""): Boolean =
        (SectionPatterns.names(url, name) || (requested.isNotEmpty() && PagePatterns.canonical(url) == PagePatterns.canonical(requested)) || (template.isNotEmpty() && PagePatterns.canonical(url) == PagePatterns.canonical(SectionPatterns.urlFor(template, name)))) &&
            listOf(title, heading).any { mentions(name, it) } && SectionPatterns.number(url, name).let { n -> n == null || listOf(title, heading).none { mentions("$name $n", it) || mentions("$n $name", it) } }

    private fun mentions(name: String, text: String): Boolean {
        val words = VideoSearchMatcher.tokens(text)
        val n = VideoSearchMatcher.tokens(name)
        val joined = n.joinToString("")
        return joined in words || " ${n.joinToString(" ")} " in " ${words.joinToString(" ")} "
    }

    /** Adres następnej strony działu: link „Następna” albo numer z paginacji, tylko w obrębie tego samego działu. */
    fun nextPage(first: String, current: String, data: JSONObject, page: Int): String? {
        val links = data.optJSONArray("pl")
        val numbered = (0 until (links?.length() ?: 0)).mapNotNull { links?.optJSONObject(it) }.map { it.optString("u") to it.optInt("n") }
        return nextPage(first, current, data.optString("next"), numbered, page)
    }

    fun nextPage(first: String, current: String, next: String, numbered: List<Pair<String, Int>>, page: Int): String? {
        val base = PagePatterns.canonical(first.substringBefore('?')).trimEnd('/')
        return (listOf(next) + numbered.filter { it.second == page + 1 }.map { it.first })
            .firstOrNull { it.startsWith("http") && PagePatterns.canonical(it).startsWith(base) && PagePatterns.canonical(it) !in setOf(PagePatterns.canonical(first), PagePatterns.canonical(current)) }
    }

    /** Adres [url] zawężony parametrami, które WordPress rozumie na każdej liście: `category_name` i `tag`. Kilka nazw po przecinku: dowolna. */
    fun wordPressFilter(url: String, categories: List<String>, tags: List<String>): String? {
        fun value(names: List<String>) = names.joinToString(",") { java.net.URLEncoder.encode(it, "UTF-8") }
        val args = listOfNotNull(value(categories).takeIf { it.isNotEmpty() }?.let { "category_name=$it" }, value(tags).takeIf { it.isNotEmpty() }?.let { "tag=$it" })
        return if (args.isEmpty()) null else url.substringBefore('#') + (if ('?' in url) "&" else "?") + args.joinToString("&")
    }

    /** Skrót nazwy używany przez stronę: z adresu jej działu, a bez niego zbudowany z samej nazwy. */
    fun slug(address: String?, name: String): String =
        address?.substringBefore('#')?.substringBefore('?')?.trimEnd('/')?.substringAfterLast('/')?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }?.takeIf { it.isNotEmpty() && ':' !in it }
            ?: VideoSearchMatcher.tokens(name).joinToString("-")

    /** Adresy działów z odpowiedzi WordPressa (`/wp/v2/search?type=term`), których nazwa to dokładnie [name]. */
    fun wordPressTerms(json: String, name: String): List<String> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { NameMatcher.person(name, unescape(it.optString("title"))) == NameFit.YES }
            .map { it.optString("url") }.filter { it.startsWith("http") }
    }.getOrDefault(emptyList())

    private fun unescape(text: String) = text.replace("&amp;", "&").replace("&#8217;", "'").replace("&#039;", "'")
}
