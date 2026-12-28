package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** O co pyta test: aktorka, tag, kategoria i film, które na pewno są na stronie. Puste pola test uzupełnia sam. */
internal data class TestInput(val person: String = "", val tag: String = "", val category: String = "", val film: String = "")

/**
 * „Dokładny test strony”: zbiera do logu, jak strona pokazuje aktorki i tagi oraz na którym etapie szukanie je gubi
 * (lista wyników, dział, strona filmu w karcie, jej pobrany kod, odczyt, ocena). Log opisuje budowę strony, a nie jej treść.
 * W odróżnieniu od [SiteChecker] niczego nie uczy: ustawienia strony wracają do stanu sprzed testu.
 */
internal class SiteTester(
    private val engine: VideoSearchEngine, private val prefs: SharedPreferences, private val source: SearchSource, private val input: TestInput,
    private val listener: SearchListener, private val onStage: (TestStage) -> Unit, private val onResult: (TestResult) -> Unit
) {
    private class Halt : Exception()

    private val origin = SiteTemplates.origin(source.template).orEmpty()
    private val tab = engine.SiteTab(source, listener)
    private val names = LinkedHashMap<SectionKind, String>()
    private var home = JSONObject()
    private var pages = 0
    /** Film podany przez użytkownika. */
    private var ownFilm: SearchResult? = null
    /** Nazwy do ukrycia w logu. */
    val secrets = ArrayList<String>()

    private val before = SiteProfileStore.learned(prefs, source.id)
    private var closed = false

    /** Przywraca ustawienia sprzed testu. */
    fun restore() {
        if (closed) return
        closed = true
        SiteProfileStore.restore(prefs, source.id, before)
    }

    private fun note(text: String) = tab.note("test $text")

    suspend fun run() {
        try {
            // Test ma znaleźć działy sam, tak jak przy pierwszym szukaniu.
            SectionMemory.retry(source.id)
            onStage(TestStage.SITE)
            settings()
            site()
            for (kind in TESTED) {
                onStage(when (kind) { SectionKind.PERSON -> TestStage.PERSON; SectionKind.CATEGORY -> TestStage.CATEGORY; else -> TestStage.TAG })
                step(kind.name) { name(kind) }
            }
            onStage(TestStage.BOTH)
            if (SectionKind.PERSON in names) for (kind in listOf(SectionKind.TAG, SectionKind.CATEGORY)) if (kind in names) step("BOTH $kind") { both(kind) }
        } catch (h: Halt) {
            note("stopped: http=${tab.code} challenge=${tab.challenge}")
            onResult(TestResult(null, TestFinding.BLOCKED))
        } finally {
            tab.close()
            restore()
        }
        note("end pages=$pages")
    }

    /** Błąd jednej części nie zabiera wyników pozostałych. */
    private suspend fun step(label: String, block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (h: Halt) { throw h } catch (e: Exception) { note("$label error ${e.javaClass.simpleName}: ${e.message?.take(80)}") }
    }

    private suspend fun open(url: String): JSONObject? {
        delay(PAUSE_MS)
        pages++
        val data = tab.open(url)
        if (tab.code == 429 || tab.challenge) throw Halt()
        return data
    }

    private suspend fun probe(arg: String): JSONObject = tab.script("JavaScript/video_search_probe.js", "__bgvsProbe", arg) ?: JSONObject()

    private fun items(data: JSONObject?): List<JSONObject> = list(data?.optJSONArray("items"))

    private fun list(a: JSONArray?): List<JSONObject> = (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }

    // Ustawienia strony

    private fun settings() {
        val now = System.currentTimeMillis()
        note("settings mode=${source.mode} alwaysTab=${source.alwaysTab} sections=${VideoSearchPrefs.useSections(prefs)} filmPages=${VideoSearchPrefs.readTags(prefs)} fast=${VideoSearchPrefs.fastFetch(prefs)} " +
            "light=${VideoSearchPrefs.route(prefs, source.id).light} needsImages=${VideoSearchPrefs.needsImages(prefs, source.id)} paging=${VideoSearchPrefs.learnedPaging(prefs, source.id)?.mode ?: "-"} " +
            "paused=${VideoSearchPrefs.cooldown(prefs, source.id)?.let { Cooldowns.active(it, now) } == true} checked=${SiteProfileStore.get(prefs, source.id) != null}")
        for (kind in SectionKind.entries) {
            val s = VideoSearchPrefs.section(prefs, source.id, kind)
            note("section $kind manual=${path(source.sectionTemplate(kind))} learned=${path(s.template)} failed=${s.failed.size} pausedMin=${((s.retryAt - now) / 60_000).coerceAtLeast(0)}")
        }
        val f = SiteFieldsStore.get(prefs, source.id)
        note("fields list=${f.list} film=${f.film} channels=${f.channels} ageH=${if (f.at == 0L) -1 else (now - f.at) / 3_600_000}")
    }

    private fun path(template: String) = if (template.isEmpty()) "-" else "/" + template.substringAfter("://").substringAfter('/', "")

    // Budowa strony

    private suspend fun site() {
        val data = open("$origin/")
        note("home code=${tab.code} items=${items(data).size} gate=${tab.gate()?.optString("gate").orEmpty().ifEmpty { "-" }}")
        if (data == null) return
        home = tab.script("JavaScript/video_search_site.js", "__bgvsSite", "home") ?: JSONObject()
        val index = home.optJSONObject("index")
        note("home platform=${home.optString("platform").ifEmpty { "-" }} api=${home.optString("api").isNotEmpty()} input=${home.optBoolean("input")} " +
            "index P=${index?.optJSONArray("p")?.length()} T=${index?.optJSONArray("t")?.length()} S=${index?.optJSONArray("s")?.length()} G=${index?.optJSONArray("g")?.length()} C=${index?.optJSONArray("c")?.length()}")
        map("home", GROUPS)
    }

    private suspend fun map(label: String, groups: Int) {
        val m = probe("map")
        if (!m.optBoolean("ok")) return note("$label map failed ${m.optString("error")}")
        note("$label dom nodes=${m.optInt("nodes")} links=${m.optInt("links")} outside=${m.optInt("outside")} iframes=${m.optInt("frames")} shadow=${m.optInt("shadow")} ldBad=${m.optInt("ldBad")}")
        m.optJSONObject("ld")?.let { o -> o.keys().forEach { note("$label ld $it: ${o.optString(it)}") } }
        m.optJSONObject("metas")?.takeIf { it.length() > 0 }?.let { note("$label meta $it") }
        m.optJSONObject("props")?.takeIf { it.length() > 0 }?.let { note("$label itemprop $it") }
        list(m.optJSONArray("dates")).forEach { d -> note("$label dates ${d.optInt("n")}x ${d.optString("w")} '${d.optString("s")}' at=${d.optString("p").ifEmpty { "-" }}${label(d)}") }
        list(m.optJSONArray("sorts")).forEach { s -> note("$label sort ${s.optString("f")} ${s.optString("v").ifEmpty { "-" }} byDate=${s.optBoolean("d")} sameQuery=${s.optBoolean("q")} at=${s.optString("p")}${label(s)}") }
        list(m.optJSONArray("groups")).take(groups).forEach { g ->
            note("$label links ${g.optInt("n")}x ${g.optString("f")} kind=${g.optString("k")} at=${g.optString("p")}${label(g)} words=${g.optInt("t")}")
        }
    }

    private fun label(o: JSONObject) = (if (o.optString("l").isEmpty()) "" else " label='${o.optString("l")}'") + if (o.optBoolean("m")) " menu" else ""

    /** Gdzie na otwartej stronie jest nazwa. */
    private suspend fun where(label: String, name: String): List<JSONObject> {
        val places = list(probe("where:$name").optJSONArray("places"))
        if (places.isEmpty()) note("$label where: nowhere")
        places.forEach { p -> note("$label where ${p.optInt("n")}x ${p.optString("w")} at=${p.optString("p")} exact=${p.optBoolean("e")} link=${p.optString("f").ifEmpty { "-" }} kind=${p.optString("k").ifEmpty { "-" }}${label(p)}") }
        return places
    }

    // Jedna nazwa: aktorka, tag albo kategoria

    private suspend fun name(kind: SectionKind) {
        val typed = when (kind) { SectionKind.PERSON -> input.person; SectionKind.CATEGORY -> input.category; else -> input.tag }.trim()
        val index = home.optJSONObject("index")?.optJSONArray(kind.key)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        var fromIndex: String? = null
        index.firstOrNull()?.let { url ->
            val data = open(url)
            note("$kind index code=${tab.code} items=${items(data).size}")
            if (data != null) {
                val links = list(tab.script("JavaScript/video_search_site.js", "__bgvsSite", "links")?.optJSONArray("links")).map { it.optString("u") to it.optString("t") }
                val learned = SiteNames.learn(links, kind)
                note("$kind index links=${links.size} names=${learned?.names?.size ?: 0} pattern=${path(learned?.template.orEmpty())} numbered=${learned?.numbered}")
                fromIndex = learned?.names?.let { SiteNames.sample(it, kind) }
                map("$kind index", INDEX_GROUPS)
            }
        }
        val name = typed.ifEmpty { fromIndex.orEmpty() }
        // Strona bez kategorii to nie błąd.
        if (name.isEmpty() && kind == SectionKind.CATEGORY) return note("$kind none on the site")
        if (name.isEmpty()) return onResult(TestResult(kind, TestFinding.NO_NAME))
        secrets += name
        names[kind] = name
        note("$kind name from=${if (typed.isEmpty()) "site" else "user"} words=${VideoSearchMatcher.tokens(name).size}")
        list(kind, name)
        val run = search(kind, name)
        film(kind, name, run)
    }

    /** Lista wyników po wpisaniu samej nazwy: czy strona ją znajduje i czy kafelki podają osoby i tagi. */
    private suspend fun list(kind: SectionKind, name: String) {
        val data = open(source.urlFor(name, 1))
        val all = items(data)
        val main = all.filter { it.optInt("g") == 0 }
        fun with(key: String) = main.count { (it.optJSONArray(key)?.length() ?: 0) > 0 }
        fun hit(key: String) = main.count { o -> VideoSearchPrefs.strings(o.optJSONArray(key)).any { same(kind, name, it) } }
        note("$kind list code=${tab.code} items=${main.size} side=${all.size - main.size} moved=${data != null && PagePatterns.canonical(data.optString("url")) != PagePatterns.canonical(source.urlFor(name, 1))} " +
            "inTitle=${main.count { NameMatcher.title(name, it.optString("t")) == NameFit.YES }} maybe=${main.count { NameMatcher.title(name, it.optString("t")) == NameFit.MAYBE }} someoneElse=${main.count { kind == SectionKind.PERSON && NameMatcher.someoneElse(name, it.optString("t")) }}")
        note("$kind list labels people=${with("a")} tags=${with("k")} categories=${with("y")} studios=${with("w")} channels=${with("c")} name in people=${hit("a")} tags=${hit("k")} categories=${hit("y")} studios=${hit("w")} channels=${hit("c")} sectionLinks=${data?.optJSONArray("sl")?.length() ?: 0}")
        val dates = FilmDates.listed(main.map { it.optString("p") }, FilmDates.today()).filterNotNull()
        note("$kind list dates=${dates.size} of ${main.size} exact=${dates.count { it.exact }} unread=${main.count { it.optString("p").isNotEmpty() } - dates.size}")
        if (data == null) return
        where("$kind list", name)
        map("$kind list", GROUPS)
        val joined = VideoSearchMatcher.tokens(name).takeIf { it.size > 1 }?.joinToString("") ?: return
        if (kind != SectionKind.PERSON || main.any { NameMatcher.title(name, it.optString("t")) == NameFit.YES }) return
        val again = items(open(source.urlFor(joined, 1)))
        note("$kind list joined items=${again.size} inTitle=${again.count { NameMatcher.title(name, it.optString("t")) == NameFit.YES }}")
    }

    private fun same(kind: SectionKind, name: String, value: String) = if (kind == SectionKind.PERSON) NameMatcher.person(name, value) == NameFit.YES else TagIndex.covers(TagIndex.Wanted(name), value)

    /** Zwykłe szukanie, takie jak w wyszukiwarce, razem z działami. Szczegóły dopisuje do logu sam silnik. */
    private suspend fun search(kind: SectionKind, name: String): List<SearchResult> {
        val saved = VideoSearchPrefs.section(prefs, source.id, kind)
        if (source.sectionTemplate(kind).isEmpty() && saved.template.isEmpty() && saved.retryAt > System.currentTimeMillis()) {
            onResult(TestResult(kind, TestFinding.SECTION_PAUSED))
            VideoSearchPrefs.saveSection(prefs, source.id, kind, saved.copy(retryAt = 0L))
        }
        delay(PAUSE_MS)
        val run = tab.run(source, SearchRequest(SearchForm(kind.mode, name)), 1)
        if (run.reason == StopReason.BLOCKED) throw Halt()
        note("$kind search results=${run.results.size} ${proofs(run.results.map { it.proof })} opened=${run.opened} trusted=${run.trusted} section=${path(VideoSearchPrefs.section(prefs, source.id, kind).template)} reason=${run.reason}")
        onResult(TestJudge.search(kind, run.results.count { it.proof.confirmed }, run.results.count { it.proof == Proof.UNSURE }))
        if (VideoSearchPrefs.useSections(prefs)) onResult(TestJudge.section(kind, run.opened, run.trusted))
        return run.results
    }

    private fun proofs(list: List<Proof>) = list.groupingBy { it }.eachCount().entries.joinToString(" ") { "${it.key}=${it.value}" }

    /** Pobrany kod strony filmu: cały i ta część, którą czyta szukanie. */
    private class Code(val bytes: ByteArray, val type: String) {
        val full: String by lazy { PageText.decode(bytes, type) }
        val read: String by lazy { PageSlim.html(if (bytes.size <= LightWork.MAX_PAGE_BYTES) full else PageText.decode(bytes.copyOf(LightWork.MAX_PAGE_BYTES), type)) }
    }

    private suspend fun code(url: String, label: String): Code? {
        delay(PAUSE_MS)
        pages++
        val from = System.nanoTime()
        val page = try { GeckoFetch.get(url, "$origin/", FULL_BYTES, truncate = true) } catch (e: CancellationException) { throw e } catch (e: Throwable) {
            note("$label fetch ${e.javaClass.simpleName}: ${e.message?.take(40)}")
            return null
        }
        if (page.code == 429) throw Halt()
        note("$label fetch code=${page.code} type=${page.type.take(40)} bytes=${page.bytes.size} ms=${(System.nanoTime() - from) / 1_000_000} wp=${WordPressFilms.root(PageText.decode(page.bytes, page.type), url) != null}")
        return if (page.code in 200..299) Code(page.bytes, page.type) else null
    }

    private fun pick() = SiteProfileStore.hint(prefs, source.id)?.optString("desc").orEmpty()

    /** Strona filmu, na której powinna być nazwa: w karcie, w pobranym kodzie i po odczycie. */
    private suspend fun film(kind: SectionKind, name: String, results: List<SearchResult>) {
        val typed = input.film.trim().takeIf { it.isNotEmpty() }?.let { if ("://" in it) it else "https://$it" }?.takeIf { source.host.isNotEmpty() && source.host in it }
        if (input.film.isNotBlank() && typed == null) note("film address is from another site, skipped")
        val known = results.firstOrNull { typed != null && PagePatterns.canonical(it.url) == PagePatterns.canonical(typed) }
        val film = if (typed != null) known else results.minByOrNull { r -> if (r.proof == Proof.FIELD || r.proof == Proof.SECTION) 0 else if (r.proof.confirmed) 1 else 2 }
        val url = typed ?: film?.url ?: return note("$kind film: none to check")
        val label = "$kind film"
        val data = open(url)
        note("$label from=${if (typed != null) "user" else "results"} proof=${film?.proof ?: "-"} path=${VideoSearchLogRedactor.pathShape(url)} code=${tab.code} opened=${data != null}")
        val places = if (data == null) emptyList() else where(label, name).also { map(label, GROUPS) }
        val title = film?.title ?: data?.let { d -> d.optString("hd").ifEmpty { d.optString("title") } }.orEmpty()
        if (typed != null && ownFilm == null && title.isNotEmpty()) ownFilm = known ?: SearchResult(url, title, "", 0, source.id, source.name, 1f, proof = Proof.UNSURE)
        val code = code(url, label)
        val trail = withContext(Dispatchers.Default) {
            // Tytuł innego filmu z tą nazwą nic nie mówi o tym filmie.
            val own = places.filter { it.optString("w") == "text" && !it.optBoolean("m") && (it.optString("f").isEmpty() || it.optString("k").trim('-').isNotEmpty() || it.optBoolean("e")) }
            // Link z samą nazwą mówi więcej niż tytuł innego filmu, w którym ona też jest.
            val link = own.filter { it.optString("f").let { f -> f.isNotEmpty() && f != "other-host" } }.sortedByDescending { it.optBoolean("e") }.firstOrNull { it.optBoolean("e") || "{name" in it.optString("f") }
            val info = code?.let { FilmReader.read(it.read, title, source.name, source.host, pick()) }
            val readAs = if (info == null) emptySet() else listOf(SectionKind.PERSON to info.people.names, SectionKind.TAG to info.tags.names, SectionKind.CATEGORY to info.categories.names, SectionKind.STUDIO to info.studios.names + info.channels)
                .filter { (k, l) -> l.any { same(if (k == SectionKind.PERSON) k else kind, name, it) } }.map { it.first }.toSet()
            val sameFilm = code == null || DurationReader.isAbout(code.read, title)
            if (code != null) note("$label read sameFilm=$sameFilm slim=${code.read.length} " + (info?.let { i ->
                "tags=${i.tags.names.size}(sure ${i.tags.sure}) categories=${i.categories.names.size}(sure ${i.categories.sure}) people=${i.people.names.size}(sure ${i.people.sure}) studios=${i.studios.names.size} channels=${i.channels.size} desc=${i.description.length} duration=${i.duration} date=${i.added?.precision ?: "-"}"
            } ?: "nothing") + " name as=$readAs inDescription=${info != null && StudioNames.mentioned(name, info.description)}")
            if (code != null && info != null) note("$label description from " + FilmReader.descriptionSources(code.read, title, listOf(source.name, source.host), pick()).entries.joinToString(" ") { "${it.key}=${it.value}" }.ifEmpty { "nothing" })
            FilmTrail(
                shown = own.isNotEmpty(), inScript = places.any { it.optString("w").startsWith("script") }, fetched = code != null,
                inCode = code != null && TestJudge.contains(code.full, name), inReadPart = code != null && TestJudge.contains(code.read, name), sameFilm = sameFilm, readAs = readAs,
                link = link?.optString("f").orEmpty(), linkKind = when (link?.optString("k")) { "P" -> SectionKind.PERSON; "T" -> SectionKind.TAG; "S" -> SectionKind.STUDIO; "G" -> SectionKind.CATEGORY; else -> null }
            )
        }
        note("$label trail shown=${trail.shown} script=${trail.inScript} code=${trail.inCode} readPart=${trail.inReadPart} link=${trail.link.ifEmpty { "-" }} linkKind=${trail.linkKind ?: "-"}")
        val result = TestJudge.film(kind, trail)
        onResult(result)
        if (result.finding == TestFinding.FILM_READ && SiteFieldsStore.get(prefs, source.id).lacks(kind.field, System.currentTimeMillis())) onResult(TestResult(kind, TestFinding.SKIPPED_FIELD))
    }

    // Aktorka razem z tagiem albo kategorią

    /** Szukanie aktorki z nazwą rodzaju [kind], a potem odczyt stron kilku filmów i ponowna ocena, tak jak po zwykłym szukaniu. */
    private suspend fun both(kind: SectionKind) {
        val tag = names.getValue(kind)
        val category = kind == SectionKind.CATEGORY
        val request = SearchRequest(SearchChips.form(listOf(SearchChip(PartKind.PERSON, names.getValue(SectionKind.PERSON)), SearchChip(if (category) PartKind.CATEGORY else PartKind.TAG, SearchChips.bare(tag))), false))
        delay(PAUSE_MS)
        val run = tab.run(source, request, 1)
        if (run.reason == StopReason.BLOCKED) throw Halt()
        note("BOTH $kind search results=${run.results.size} ${proofs(run.results.map { it.proof })} withTags=${run.results.count { it.tags.isNotEmpty() }} withPeople=${run.results.count { it.people.isNotEmpty() }}")
        val ready = run.results.count { it.proof.confirmed }
        // Podany film idzie pierwszy: przy nim użytkownik widzi oboje, a pozostałe mogą po prostu nie mieć tego tagu.
        val given = ownFilm?.let { own -> run.results.firstOrNull { PagePatterns.canonical(it.url) == PagePatterns.canonical(own.url) } ?: own.also { note("BOTH given film is not in results") } }
        val films = (listOfNotNull(given) + run.results.filter { it.proof == Proof.UNSURE }).distinctBy { PagePatterns.canonical(it.url) }.take(JUDGED)
        // Ta sama droga co po zwykłym szukaniu, ale z pustą pamięcią, która nigdy nie trafia na dysk.
        val store = FilmStore(File(""))
        val read = films.filter { r ->
            val code = code(r.url, "BOTH film") ?: return@filter false
            withContext(Dispatchers.Default) { FilmFiller.read(store, r, code.read, pick()) != null }.also { if (!it) note("BOTH film other page") }
        }
        var withTag = 0
        val confirmed = withContext(Dispatchers.Default) {
            note("BOTH menu tags=${store.menu(source.id, FilmField.TAGS).size} people=${store.menu(source.id, FilmField.PEOPLE).size}")
            read.count { r ->
                val labels = store.labels(r, request.targets + request.tags + request.categories, false)
                val hasTag = (if (category) labels.categories.ifEmpty { labels.tags } else labels.tags).any { same(kind, tag, it) }
                if (hasTag) withTag++
                val judged = FilmJudge.apply(r, labels, request).proof
                note("BOTH film given=${r === given} tags=${labels.tags.size} categories=${labels.categories.size} people=${labels.people.size} tagFound=$hasTag personFound=${labels.people.any { same(SectionKind.PERSON, names.getValue(SectionKind.PERSON), it) }} proof ${r.proof} -> $judged")
                judged.confirmed
            }
        }
        onResult(when {
            ready > 0 -> TestResult(null, TestFinding.BOTH_OK, ready.toString(), kind)
            confirmed > 0 -> TestResult(null, TestFinding.BOTH_AFTER_PAGES, confirmed.toString(), kind)
            read.isNotEmpty() && withTag == 0 -> TestResult(null, TestFinding.BOTH_NO_TAG, read.size.toString(), kind)
            else -> TestResult(null, TestFinding.BOTH_NONE, "0", kind)
        })
    }

    private companion object {
        const val PAUSE_MS = 700L
        val TESTED = listOf(SectionKind.PERSON, SectionKind.TAG, SectionKind.CATEGORY)
        const val GROUPS = 25
        const val INDEX_GROUPS = 8
        const val JUDGED = 8
        /** Tyle kodu pobiera test, żeby sprawdzić, czy nazwa nie jest za granicą zwykłego odczytu. */
        const val FULL_BYTES = 3_000_000
    }
}
