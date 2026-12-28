package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Koniec sprawdzania. [template]: znaleziony adres, inny niż zapisany, i ustawienia, których nauczono się przy nim ([learned]). */
internal class CheckOutcome(val results: List<CheckResult>, val name: String, val template: String, val base: SiteBase, val before: String, val learned: String)

/**
 * „Sprawdź stronę”: po kolei otwiera stronę, dobiera słowa z jej tytułów, znajduje wyszukiwarkę i sprawdza filmy, kolejne
 * strony, stronę filmu, działy oraz szybki odczyt. Do nauki używa tych samych dróg co zwykłe szukanie ([VideoSearchEngine]).
 * Przerwane sprawdzanie zostawia ustawienia sprzed niego.
 */
internal class SiteChecker(
    private val engine: VideoSearchEngine, private val prefs: SharedPreferences, private var source: SearchSource, private val origin: String,
    private val ownWord: String, private val listener: SearchListener, private val onResult: (List<CheckResult>) -> Unit
) {
    /** Strona odmówiła albo prosi o reakcję: dalsze próby nie mają sensu. */
    private class Halt(val status: CheckStatus, val note: Note) : Exception()

    private var results = CheckStep.entries.map { CheckResult(it) }
    private var tab = engine.SiteTab(source, listener)
    /** Wszystko, co trzeba ukryć w logu. */
    val secrets = ArrayList<String>()
    val indexed = HashMap<SectionKind, List<String>>()
    private var name = source.name
    private var home = JSONObject()
    private var titles = emptyList<String>()
    private var words = emptyList<String>()
    private var reads = emptyList<JSONObject>()
    private var tabMs = 0L
    private var filmLinks = emptyList<Pair<String, String>>()
    private var pagesWork = false
    /** Porównane strony filmów, spisy działów znalezione na jednej z nich i pola podane przy filmach na liście. */
    private var facts: FilmFacts? = null
    private var filmIndex: JSONObject? = null
    private val listed = HashSet<FilmField>()
    private var taxonomies: JSONObject? = null
    /** Druga nazwa działu, gdy pierwsza zawiodła: raz na całe sprawdzenie, żeby nie obciążać strony. */
    private var secondTry = true
    private var catalogRead = false
    private var catalog: SiteCatalog? = null

    private fun set(step: CheckStep, status: CheckStatus, vararg notes: Note) {
        results = results.map { if (it.step == step) CheckResult(step, status, notes.toList()) else it }
        if (status != CheckStatus.RUNNING) tab.note("check $step $status ${notes.joinToString(" ") { it.id.name }}")
        onResult(results)
    }

    private val before = SiteProfileStore.learned(prefs, source.id)
    private var closed = false

    /** Przywraca ustawienia sprzed przerwanego sprawdzania. Po zakończeniu nic nie robi. */
    fun abort() {
        if (closed) return
        closed = true
        SiteProfileStore.restore(prefs, source.id, before)
    }

    suspend fun run(): CheckOutcome {
        val oldTemplate = source.template
        try {
            VideoSearchPrefs.saveCooldown(prefs, source.id, null)
            VideoSearchPrefs.saveNeedsImages(prefs, source.id, null)
            SectionMemory.retry(source.id)
            for (step in CheckStep.entries) {
                set(step, CheckStatus.RUNNING)
                try {
                    when (step) {
                        CheckStep.ENTRY -> entry()
                        CheckStep.SEARCH -> search()
                        CheckStep.FILMS -> films()
                        CheckStep.PAGES -> pages()
                        CheckStep.VIDEO -> video()
                        CheckStep.DESCRIPTION -> description()
                        CheckStep.DATE -> dates()
                        CheckStep.PERSON -> section(step, SectionKind.PERSON)
                        CheckStep.STUDIO -> section(step, SectionKind.STUDIO)
                        CheckStep.TAG -> section(step, SectionKind.TAG)
                        CheckStep.CATEGORY -> category()
                        CheckStep.COMBINE -> combine()
                        CheckStep.SPEED -> speed()
                    }
                } catch (h: Halt) {
                    set(step, h.status, h.note)
                    CheckStep.entries.filter { it > step }.forEach { set(it, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED)) }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Nieprzewidziany błąd jednej próby nie zabiera wyników pozostałych.
                    tab.note("check $step error ${e.javaClass.simpleName}")
                    set(step, CheckStatus.UNCHECKED, Note(CheckNote.NO_ANSWER))
                }
            }
            // Jeden film nie pokaże, co jest menu, więc nie dowodzi też, czego strona nie podaje.
            facts?.takeIf { it.films > 1 }?.let { SiteFieldsStore.save(prefs, source.id, SiteFields(System.currentTimeMillis(), listed, it.fields, it.channelsAreStudios)) }
            closed = true
        } finally {
            tab.close()
            abort()
        }
        val main = reads.firstOrNull()?.let { films(it) }.orEmpty()
        val base = SiteBase(main.size, if (main.isEmpty()) 0 else main.count { it.optString("i").isNotEmpty() } * 100 / main.size, pagesWork)
        val learned = SiteProfileStore.learned(prefs, source.id)
        return CheckOutcome(results, name, source.template.takeIf { it != oldTemplate }.orEmpty(), base, before, learned)
    }

    /** Wczytanie z przerwą między stronami; odmowa kończy sprawdzanie. */
    private suspend fun open(url: String, images: Boolean = false): JSONObject? {
        delay(PAUSE_MS)
        val data = tab.open(url, images)
        if (tab.code == 429) throw Halt(CheckStatus.UNCHECKED, Note(CheckNote.TOO_MANY))
        return data
    }

    private suspend fun site(action: String): JSONObject = tab.script("JavaScript/video_search_site.js", "__bgvsSite", action) ?: JSONObject()

    private suspend fun entry() {
        val data = open("$origin/")
        val code = tab.code
        val gate = tab.gate()?.optString("gate").orEmpty()
        when {
            data == null -> {
                // Sama strona główna może wisieć na reklamach, a wyszukiwarka działać.
                if (source.template.isEmpty()) throw Halt(CheckStatus.UNCHECKED, Note(CheckNote.NO_ANSWER))
                return set(CheckStep.ENTRY, CheckStatus.PART, Note(CheckNote.NO_ANSWER))
            }
            tab.challenge || code == 403 || code == 401 -> throw Halt(CheckStatus.UNCHECKED, Note(CheckNote.BLOCKED))
            // Pytanie o wiek nad gotową listą nie przeszkadza w czytaniu; bez listy trzeba na nie odpowiedzieć.
            gate == "age" && films(data).size < MIN_FILMS -> throw Halt(CheckStatus.UNCHECKED, Note(CheckNote.AGE))
        }
        home = site("home")
        titles = films(data).map { it.optString("t") }
        val form = tab.script("JavaScript/video_search_form.js", "__bgvsNone", "")
        home.put("form", form?.optString("template").orEmpty())
        if (name.isBlank()) name = form?.optString("name").orEmpty().ifBlank { origin.substringAfter("://").removePrefix("www.") }
        if (code >= 400) return set(CheckStep.ENTRY, CheckStatus.PART, Note(CheckNote.HTTP, code))
        val host = home.optString("origin").substringAfter("://").removePrefix("www.")
        val moved = host.isNotEmpty() && host != origin.substringAfter("://").removePrefix("www.")
        val notes = listOfNotNull(
            Note(CheckNote.ENTRY_OK, home.optString("platform")).takeIf { !moved }, Note(CheckNote.MOVED, host).takeIf { moved }, Note(CheckNote.CONSENT).takeIf { gate == "consent" }
        )
        set(CheckStep.ENTRY, if (moved) CheckStatus.PART else CheckStatus.OK, *notes.toTypedArray())
    }

    private suspend fun search() {
        val site = home.optString("origin").ifEmpty { origin }
        words = pickWords()
        if (words.isEmpty() && source.template.isNotEmpty()) {
            // Strona główna bez filmów: tytuły bierzemy z wyszukiwarki, którą i tak sprawdzamy.
            titles = open(source.urlFor("video", 1))?.let { d -> films(d).map { it.optString("t") } }.orEmpty()
            words = pickWords()
        }
        if (words.size < 2) return set(CheckStep.SEARCH, CheckStatus.UNCHECKED, Note(CheckNote.NEED_WORD))
        secrets += words
        val tried = HashSet<String>()
        var worst: Note? = null
        suspend fun attempt(template: String): Boolean {
            if (!VideoSearchPrefs.isValidTemplate(template) || !tried.add(template) || tried.size > MAX_TEMPLATES) return false
            val candidate = source.copy(template = template)
            val started = SystemClock.elapsedRealtime()
            val first = open(candidate.urlFor(words[0], 1), images = true) ?: return false
            val code = tab.code
            if (code == 404 || code == 410) { tab.note("template ${tried.size} http $code"); return false }
            val second = open(candidate.urlFor(words[1], 1)) ?: return false
            val verdict = SearchJudge.judge(probe(words[0], first), probe(words[1], second))
            tab.note("template ${tried.size} $verdict items=${films(first).size}/${films(second).size}")
            when (verdict) {
                SearchVerdict.NOTHING -> return false
                SearchVerdict.IGNORES -> { worst = Note(CheckNote.SEARCH_IGNORES); return false }
                SearchVerdict.UNCLEAR -> if (template != source.template) { worst = worst ?: Note(CheckNote.SEARCH_NO_WORD); return false }
                SearchVerdict.WORKS -> {}
            }
            tabMs = (SystemClock.elapsedRealtime() - started - PAUSE_MS * 2) / 2
            reads = listOf(first, second)
            val changed = template != source.template
            // Kolejne strony starego adresu nic nie mówią o nowym.
            if (changed) VideoSearchPrefs.saveLearnedPaging(prefs, source.id, null)
            source = candidate
            val counts = listOf(films(first).size, films(second).size)
            val odd = open(candidate.urlFor(SiteWords.NONSENSE, 1))?.let { films(it) }.orEmpty()
            val notes = listOfNotNull(
                if (verdict == SearchVerdict.UNCLEAR) Note(CheckNote.SEARCH_NO_WORD) else if (counts.any { it == 0 }) Note(CheckNote.SEARCH_ONE, counts.max()) else Note(CheckNote.SEARCH_OK, counts[0], counts[1]),
                Note(CheckNote.SEARCH_FOUND, template.substringAfter("://").substringAfter('/', "").let { "/$it" }).takeIf { changed },
                Note(if (odd.isEmpty()) CheckNote.EMPTY_CLEAN else CheckNote.EMPTY_FILLED)
            )
            set(CheckStep.SEARCH, if (verdict == SearchVerdict.WORKS) CheckStatus.OK else CheckStatus.PART, *notes.toTypedArray())
            return true
        }
        if (attempt(source.template)) return
        home.optString("osd").takeIf { it.isNotEmpty() }?.let { url ->
            val xml = try { GeckoFetch.get(url, "$site/", 100_000).let { if (it.code in 200..299) String(it.bytes, Charsets.UTF_8) else "" } } catch (e: CancellationException) { throw e } catch (e: Throwable) { "" }
            if (attempt(SiteTemplates.fromOpenSearch(xml).orEmpty())) return
        }
        for (t in listOf(home.optString("action"), home.optString("form")) + SiteTemplates.typical(site, home.optString("platform"))) if (attempt(t)) return
        if (home.optBoolean("input") && open("$site/") != null) {
            // Dwa słowa pokazują też, jak strona zapisuje w adresie spację.
            val phrase = words.joinToString(" ")
            if (site("submit:$phrase").optBoolean("ok")) tab.awaitAddress(phrase)?.let { url -> if (attempt(PagePatterns.generalize(url, phrase).orEmpty())) return }
        }
        for (t in SiteTemplates.common(site)) if (attempt(t)) return
        set(CheckStep.SEARCH, CheckStatus.FAIL, worst ?: Note(CheckNote.SEARCH_NOTHING))
    }

    private fun pickWords(): List<String> {
        val auto = SiteWords.pick(titles, origin.substringAfter("://"))
        return if (ownWord.isBlank()) auto else (listOf(ownWord.trim()) + auto.filter { it != VideoSearchMatcher.normalize(ownWord) }).take(2)
    }

    private fun probe(word: String, data: JSONObject): SearchProbe = SearchProbe(word, engine.mainKeys(data), films(data).map { it.optString("t") })

    /** Główna lista filmów z odczytu. */
    private fun films(data: JSONObject): List<JSONObject> = all(data).filter { it.optInt("g") == 0 }

    private fun all(data: JSONObject): List<JSONObject> = data.optJSONArray("items").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) } }

    private fun richer(): JSONObject? = reads.maxByOrNull { films(it).size + if (it.optString("next").isNotEmpty() || (it.optJSONArray("pl")?.length() ?: 0) > 0) 1000 else 0 }

    private fun films() {
        val data = reads.maxByOrNull { films(it).size } ?: return set(CheckStep.FILMS, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        val list = films(data)
        if (list.isEmpty()) return set(CheckStep.FILMS, CheckStatus.FAIL, Note(CheckNote.NO_FILMS))
        val thumbs = list.count { it.optString("i").isNotEmpty() }
        val durations = list.count { it.optInt("d") > 0 }
        val side = all(data).size - list.size
        val notes = listOfNotNull(
            Note(CheckNote.FILMS, list.size), Note(CheckNote.THUMBS, thumbs, list.size), Note(CheckNote.DURATIONS, durations, list.size),
            Note(CheckNote.SIDE, side).takeIf { side > 0 }, Note(CheckNote.IMAGES_NEEDED).takeIf { VideoSearchPrefs.needsImages(prefs, source.id) == true }
        )
        set(CheckStep.FILMS, if (thumbs * 10 >= list.size * 8 && durations * 2 >= list.size) CheckStatus.OK else CheckStatus.PART, *notes.toTypedArray())
    }

    private suspend fun pages() {
        val data = richer() ?: return set(CheckStep.PAGES, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        delay(PAUSE_MS)
        val run = tab.run(source, SearchRequest.plain(words[reads.indexOf(data)]), 3)
        stopIfRefused(run)
        pagesWork = run.pages > 1
        val more = data.optString("next").isNotEmpty() || (data.optJSONArray("pl")?.length() ?: 0) > 0 || data.optString("more").isNotEmpty()
        when {
            run.pages >= 3 -> set(CheckStep.PAGES, CheckStatus.OK, Note(CheckNote.PAGES_OK, run.mode?.name.orEmpty(), run.pages))
            run.pages == 2 -> set(CheckStep.PAGES, CheckStatus.OK, Note(CheckNote.PAGES_END, run.mode?.name.orEmpty()))
            !more && films(data).size < SHORT_LIST -> set(CheckStep.PAGES, CheckStatus.UNCHECKED, Note(CheckNote.PAGES_SHORT))
            else -> set(CheckStep.PAGES, CheckStatus.FAIL, Note(CheckNote.PAGES_FAILED))
        }
    }

    private fun stopIfRefused(run: VideoSearchEngine.SiteRun) {
        if (run.reason == StopReason.BLOCKED) throw Halt(CheckStatus.UNCHECKED, Note(CheckNote.TOO_MANY))
    }

    private suspend fun links(): List<Pair<String, String>> {
        val a = site("links").optJSONArray("links") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("u") to it.optString("t") }
    }

    private suspend fun video() {
        val films = reads.flatMap { r -> films(r).withIndex() }.sortedBy { it.index }.map { it.value }
            .filter { !ResultFilter.isJunk(it.optString("u"), source.host, 0) }.distinctBy { PagePatterns.canonical(it.optString("u")) }.take(COMPARED)
        if (films.isEmpty()) return set(CheckStep.VIDEO, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        // Karta pokazuje też linki dopisane skryptem; dane filmu czyta ten sam kod co zwykłe szukanie.
        if (open(films[0].optString("u")) != null) {
            filmLinks = links()
            filmIndex = site("home").optJSONObject("index")
        }
        val pick = SiteProfileStore.hint(prefs, source.id)?.optString("desc").orEmpty()
        val infos = films.mapNotNull { film ->
            delay(PAUSE_MS)
            val url = film.optString("u")
            val page = try { GeckoFetch.get(url, "$origin/", LightWork.MAX_PAGE_BYTES, truncate = true) } catch (e: CancellationException) { throw e } catch (e: Throwable) { return@mapNotNull null }
            if (page.code == 429) throw Halt(CheckStatus.UNCHECKED, Note(CheckNote.TOO_MANY))
            if (page.code !in 200..299) null else withContext(Dispatchers.Default) { FilmReader.read(LightWork.text(page), film.optString("t"), name, source.host, pick) }
        }
        if (infos.isEmpty()) return set(CheckStep.VIDEO, CheckStatus.UNCHECKED, Note(CheckNote.NO_ANSWER))
        val f = FilmFacts(infos).also { facts = it }
        tab.note("films compared=${f.films} durations=${f.durations} desc=${f.descriptions} " + SectionKind.entries.joinToString(" ") { "$it=${f.count(it)}" } + " channels=${f.channelsAreStudios}")
        val anything = f.fields.isNotEmpty()
        val notes = listOfNotNull(
            Note(CheckNote.VIDEO_DURATIONS, f.durations, f.films).takeIf { f.durations > 0 }, Note(CheckNote.VIDEO_NO_DURATION).takeIf { f.durations == 0 && anything },
            Note(CheckNote.VIDEO_NOTHING).takeIf { f.durations == 0 && !anything }, Note(CheckNote.VIDEO_COMPARED, f.films)
        )
        set(CheckStep.VIDEO, if (f.durations > 0) CheckStatus.OK else if (anything) CheckStatus.PART else CheckStatus.NONE, *notes.toTypedArray())
    }

    private fun description() {
        val f = facts ?: return set(CheckStep.DESCRIPTION, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        if (f.descriptions == 0) set(CheckStep.DESCRIPTION, CheckStatus.NONE, Note(CheckNote.DESCRIPTION_NONE))
        else set(CheckStep.DESCRIPTION, CheckStatus.OK, Note(CheckNote.DESCRIPTION_OK, f.descriptions, f.films))
    }

    /** Data dodania na liście i na stronach filmów. */
    private fun dates() {
        if (reads.isEmpty()) return set(CheckStep.DATE, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        val list = reads.flatMap { films(it) }
        val onList = FilmDates.listed(list.map { it.optString("p") }, FilmDates.today()).filterNotNull()
        if (onList.isNotEmpty()) listed += FilmField.DATE
        val f = facts
        val exact = onList.any { it.exact } || (f?.exactDates ?: 0) > 0
        tab.note("dates list=${onList.size}/${list.size} film=${f?.dates ?: 0}/${f?.films ?: 0} exact=$exact")
        val notes = listOfNotNull(
            Note(CheckNote.DATE_LIST, onList.size, list.size).takeIf { onList.isNotEmpty() }, f?.takeIf { it.dates > 0 }?.let { Note(CheckNote.DATE_FILM, it.dates, it.films) }
        )
        if (notes.isEmpty()) set(CheckStep.DATE, if (f == null) CheckStatus.UNCHECKED else CheckStatus.NONE, Note(if (f == null) CheckNote.NOT_REACHED else CheckNote.DATE_NONE))
        else set(CheckStep.DATE, if (exact) CheckStatus.OK else CheckStatus.PART, *(notes + listOfNotNull(Note(CheckNote.DATE_ROUGH).takeIf { !exact })).toTypedArray())
    }

    /** Nazwy rodzaju [kind] przy jednym filmie z listy. */
    private fun labels(item: JSONObject, kind: SectionKind): List<String> = when (kind) {
        SectionKind.PERSON -> VideoSearchPrefs.strings(item.optJSONArray("a"))
        SectionKind.TAG -> VideoSearchPrefs.strings(item.optJSONArray("k"))
        SectionKind.CATEGORY -> VideoSearchPrefs.strings(item.optJSONArray("y"))
        SectionKind.STUDIO -> StudioNames.clean(
            VideoSearchPrefs.strings(item.optJSONArray("w")).ifEmpty { if (facts?.channelsAreStudios == true) VideoSearchPrefs.strings(item.optJSONArray("c")) else emptyList() }, name, source.host)
    }

    /** Adresy spisów: ze strony głównej i ze strony filmu. Spis kanałów tylko z dowodem, że to wytwórnie. */
    private fun indexUrls(kind: SectionKind): List<String> {
        fun urls(o: JSONObject?, key: String) = o?.optJSONArray(key).let { a -> (0 until (a?.length() ?: 0)).map { a!!.optString(it) } }
        val keys = listOfNotNull(kind.key, "c".takeIf { kind == SectionKind.STUDIO && facts?.channelsAreStudios == true })
        return keys.flatMap { urls(home.optJSONObject("index"), it) + urls(filmIndex, it) }.distinctBy { PagePatterns.canonical(it) }
    }

    /** Gdzie strona podaje nazwy: przy filmach na liście i na stronach filmów. */
    private fun whereNotes(kind: SectionKind): List<Note> {
        val list = reads.flatMap { films(it) }
        val onList = list.count { labels(it, kind).isNotEmpty() }
        val f = facts
        return listOfNotNull(
            if (onList > 0) Note(CheckNote.ON_LIST, onList, list.size) else Note(CheckNote.NO_LABELS),
            if (f == null) null else if (f.count(kind) > 0) Note(CheckNote.ON_FILM, f.count(kind), f.films) else Note(CheckNote.NOT_ON_FILM)
        )
    }

    private suspend fun section(step: CheckStep, kind: SectionKind) {
        if (reads.isEmpty()) return set(step, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        val onFilms = facts?.names(kind).orEmpty().flatten().distinct()
        val labels = reads.flatMap { all(it) }.flatMap { labels(it, kind) }.distinct()
        if (reads.any { r -> films(r).any { labels(it, kind).isNotEmpty() } }) listed += kind.field
        if (!VideoSearchPrefs.useSections(prefs)) return set(step, CheckStatus.UNCHECKED, Note(CheckNote.SECTION_OFF), *whereNotes(kind).toTypedArray())
        val manual = source.sectionTemplate(kind)
        val index = indexUrls(kind)
        var learned: LearnedNames? = null
        for (url in index.take(2)) {
            if (open(url) == null) continue
            val found = SiteNames.learn(links(), kind) ?: continue
            if (learned == null || learned.numbered) learned = found
            if (!found.numbered) break
        }
        if (learned == null || learned.numbered) wordPress(kind)?.let { learned = it }
        if (learned == null) learned = SiteNames.learn(filmLinks, kind, need = 2)
        val known = learned?.names.orEmpty().ifEmpty { labels }.ifEmpty { onFilms }.ifEmpty { filmLinks.filter { SectionPatterns.rank(it.first, kind) == 0 && SectionPatterns.names(it.first, it.second) }.map { it.second } }
        // Spis pewnego działu to także nazwy do rozpoznawania w polu szukania.
        if (learned != null) indexed[kind] = known
        val name = SiteNames.sample(known, kind)
        tab.note("sections $kind index=${index.size} names=${known.size} pattern=${learned?.template?.isNotEmpty() == true} numbered=${learned?.numbered == true}")
        if (name == null) return if (index.isEmpty()) set(step, CheckStatus.NONE, Note(CheckNote.SECTION_NO_INDEX)) else set(step, CheckStatus.FAIL, Note(CheckNote.SECTION_UNKNOWN), *whereNotes(kind).toTypedArray())
        secrets += name
        val previous = VideoSearchPrefs.section(prefs, source.id, kind)
        val pattern = learned?.template.orEmpty()
        if (manual.isEmpty() && pattern.isNotEmpty()) VideoSearchPrefs.saveSection(prefs, source.id, kind, LearnedSection(pattern))
        else if (manual.isEmpty()) VideoSearchPrefs.saveSection(prefs, source.id, kind, previous.copy(retryAt = 0L))
        delay(PAUSE_MS)
        var run = tab.run(source, SearchRequest(SearchForm(kind.mode, name)), 1)
        stopIfRefused(run)
        // Pierwsza nazwa mogła być pechowa: bez filmów albo zapisana w adresie inaczej.
        val other = if (run.trusted || !secondTry || (index.isEmpty() && pattern.isEmpty() && manual.isEmpty())) null else SiteNames.sample(known.filter { it != name }, kind)
        if (other != null) {
            secondTry = false
            secrets += other
            delay(PAUSE_MS)
            val again = tab.run(source, SearchRequest(SearchForm(kind.mode, other)), 1)
            stopIfRefused(again)
            tab.note("sections $kind second name trusted=${again.trusted} opened=${again.opened}")
            if (again.trusted || (again.opened && !run.opened)) run = again
        }
        // Wzorzec, który nie otworzył działu, nie może zastąpić dawnego.
        if (manual.isEmpty() && !run.opened) VideoSearchPrefs.saveSection(prefs, source.id, kind, previous)
        val byName = run.results.count { it.proof == Proof.TITLE || it.proof == Proof.FIELD }
        val template = manual.ifEmpty { VideoSearchPrefs.section(prefs, source.id, kind).template }
        val notes = ArrayList<Note>()
        val status = when {
            run.trusted -> { notes += Note(CheckNote.SECTION_OK, path(template)); CheckStatus.OK }
            run.opened -> { notes += Note(CheckNote.SECTION_UNCONFIRMED, path(template)); CheckStatus.PART }
            else -> {
                notes += Note(if (learned?.numbered == true) CheckNote.SECTION_NUMBERS else if (manual.isNotEmpty() || pattern.isNotEmpty()) CheckNote.SECTION_REJECTED else if (index.isEmpty()) CheckNote.SECTION_NO_INDEX else CheckNote.SECTION_UNKNOWN)
                if (byName > 0) CheckStatus.PART else CheckStatus.FAIL
            }
        }
        notes += if (byName > 0) Note(CheckNote.BY_SEARCH, byName) else Note(CheckNote.NOT_BY_SEARCH)
        notes += whereNotes(kind)
        if (kind == SectionKind.PERSON) {
            val joined = VideoSearchMatcher.tokens(name).takeIf { it.size > 1 }?.joinToString("")
            if (joined != null) {
                secrets += joined
                val found = open(source.urlFor(joined, 1))?.let { d -> films(d).count { NameMatcher.title(name, it.optString("t")) == NameFit.YES } } ?: 0
                notes += Note(if (found > 0) CheckNote.JOINED else CheckNote.NOT_JOINED)
            }
        }
        set(step, status, *notes.toTypedArray())
    }

    /** Spis strony odczytany od nowa, raz na całe sprawdzenie. */
    private suspend fun catalog(): SiteCatalog? {
        if (catalogRead) return catalog
        catalogRead = true
        catalog = SiteCatalogs.current(source, force = true, render = { url ->
            open(url)?.let { links().map { (u, text) -> CatalogReader.split(text).let { (n, count) -> CatalogReader.Link(u, n, count) } } }
        }) { tab.note(it) }
        return catalog
    }

    /** Spis kategorii i jedna z nich otwarta tak, jak przy wybraniu jej w wyszukiwarce, razem z drugą stroną. */
    private suspend fun category() {
        val step = CheckStep.CATEGORY
        val kind = SectionKind.CATEGORY
        if (reads.isEmpty()) return set(step, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        if (reads.any { r -> films(r).any { labels(it, kind).isNotEmpty() } }) listed += kind.field
        if (!VideoSearchPrefs.useSections(prefs)) return set(step, CheckStatus.UNCHECKED, Note(CheckNote.SECTION_OFF), *whereNotes(kind).toTypedArray())
        val entries = catalog()?.entries(kind).orEmpty()
        val manual = source.sectionTemplate(kind)
        val known = entries.map { it.name }.ifEmpty { reads.flatMap { all(it) }.flatMap { labels(it, kind) }.distinct() }.ifEmpty { facts?.names(kind).orEmpty().flatten().distinct() }
        if (entries.isNotEmpty()) indexed[kind] = known.take(MAX_INDEXED)
        // Największa bywa zbiorem wszystkiego, a ostatnie prawie puste, więc próbą jest jedna z pierwszych.
        val name = SiteNames.sample(known.take(5), kind)
        tab.note("category names=${known.size} catalog=${entries.size} counts=${entries.count { it.count > 0 }} manual=${manual.isNotEmpty()}")
        if (name == null) return set(step, CheckStatus.NONE, Note(CheckNote.SECTION_NO_INDEX))
        secrets += name
        delay(PAUSE_MS)
        val run = tab.run(source, SearchRequest(SearchForm(SearchMode.CATEGORY, SearchChips.bare(name))), 2)
        stopIfRefused(run)
        val found = run.results.count { it.proof.confirmed }
        val size = entries.firstOrNull { it.name == name }?.count ?: 0
        tab.note("category opened=${run.opened} pages=${run.pages} films=$found of $size")
        val notes = ArrayList<Note>()
        val status = when {
            !run.opened || found == 0 -> { notes += Note(CheckNote.CATEGORY_FAILED); CheckStatus.FAIL }
            run.pages >= 2 -> { notes += Note(CheckNote.CATEGORY_OK, found); CheckStatus.OK }
            // Mała kategoria ma jedną stronę i to też jest komplet.
            (size in 1..found) || found < SHORT_LIST -> { notes += Note(CheckNote.CATEGORY_SHORT, found); CheckStatus.OK }
            else -> { notes += Note(CheckNote.CATEGORY_ONE_PAGE, found); CheckStatus.PART }
        }
        if (entries.isNotEmpty()) notes += Note(if (entries.any { it.count > 0 }) CheckNote.CATALOG_COUNTS else CheckNote.CATALOG, entries.size)
        notes += whereNotes(kind)
        set(step, status, *notes.toTypedArray())
    }

    /** Kategoria razem z aktorką i razem z tagiem, na nazwach z prawdziwego filmu, więc co najmniej jeden film musi pasować. */
    private suspend fun combine() {
        val step = CheckStep.COMBINE
        val f = facts ?: return set(step, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        if (!VideoSearchPrefs.useSections(prefs)) return set(step, CheckStatus.UNCHECKED, Note(CheckNote.SECTION_OFF))
        val categories = f.names(SectionKind.CATEGORY)
        val notes = ArrayList<Note>()
        val states = ArrayList<CheckStatus>()
        for ((kind, part) in listOf(SectionKind.PERSON to PartKind.PERSON, SectionKind.TAG to PartKind.TAG)) {
            // Tag o tej samej nazwie co kategoria niczego by nie sprawdził.
            val pair = categories.zip(f.names(kind)).firstNotNullOfOrNull { (c, n) -> c.firstNotNullOfOrNull { cat -> n.firstOrNull { TagIndex.key(it) != TagIndex.key(cat) }?.let { cat to it } } } ?: continue
            secrets += listOf(pair.first, pair.second)
            delay(PAUSE_MS)
            val form = SearchChips.form(listOf(SearchChip(part, SearchChips.bare(pair.second)), SearchChip(PartKind.CATEGORY, SearchChips.bare(pair.first))), false)
            val run = tab.run(source, SearchRequest(form), 1)
            stopIfRefused(run)
            val sure = run.results.count { it.proof.confirmed }
            val unsure = run.results.count { it.proof == Proof.UNSURE }
            tab.note("combine $kind confirmed=$sure unsure=$unsure opened=${run.opened}")
            val person = kind == SectionKind.PERSON
            states += when {
                sure > 0 -> { notes += Note(if (person) CheckNote.PAIR_PERSON else CheckNote.PAIR_TAG, sure); CheckStatus.OK }
                unsure > 0 -> { notes += Note(if (person) CheckNote.PAIR_PERSON_UNSURE else CheckNote.PAIR_TAG_UNSURE, unsure); CheckStatus.PART }
                else -> { notes += Note(if (person) CheckNote.PAIR_PERSON_NONE else CheckNote.PAIR_TAG_NONE); CheckStatus.FAIL }
            }
        }
        if (states.isEmpty()) return set(step, if (categories.all { it.isEmpty() }) CheckStatus.NONE else CheckStatus.UNCHECKED, Note(CheckNote.PAIR_NO_FILM))
        set(step, if (states.all { it == CheckStatus.OK }) CheckStatus.OK else if (states.all { it == CheckStatus.FAIL }) CheckStatus.FAIL else CheckStatus.PART, *notes.toTypedArray())
    }

    private fun path(template: String) = template.substringAfter("://").substringAfter('/', "").let { if (it.isEmpty()) "" else "/$it" }

    /** Spis działów z interfejsu WordPressa: własna taksonomia (np. „actors”) i jej najczęstsze nazwy. */
    private suspend fun wordPress(kind: SectionKind): LearnedNames? {
        val api = home.optString("api").takeIf { it.isNotEmpty() } ?: return null
        suspend fun get(path: String, query: String): String {
            delay(PAUSE_MS)
            val url = api + path + (if (query.isEmpty()) "" else (if ('?' in api) "&" else "?") + query)
            return try { GeckoFetch.get(url, "$origin/", 300_000).let { if (it.code in 200..299) String(it.bytes, Charsets.UTF_8) else "" } } catch (e: CancellationException) { throw e } catch (e: Throwable) { "" }
        }
        val all = taxonomies ?: (runCatching { JSONObject(get("wp/v2/taxonomies", "")) }.getOrNull() ?: JSONObject()).also { taxonomies = it }
        val base = all.keys().asSequence().mapNotNull { key ->
            val rest = all.optJSONObject(key)?.optString("rest_base").orEmpty()
            rest.takeIf { it.isNotEmpty() && listOf(key, it).any { w -> w.split('_', '-').any { p -> SectionPatterns.kindOf(p) == kind } } }
        }.sortedBy { if ("tag" in it) 0 else 1 }.firstOrNull() ?: return null
        val terms = runCatching { JSONArray(get("wp/v2/$base", "per_page=30&orderby=count&order=desc&_fields=name,link")) }.getOrNull() ?: return null
        val links = (0 until terms.length()).mapNotNull { terms.optJSONObject(it) }.map { it.optString("link") to it.optString("name").replace("&amp;", "&") }
        // Adres działu może mieć dowolną nazwę („/gwiazda/”), ale to na pewno ta taksonomia.
        val templates = links.mapNotNull { (u, n) -> SiteNames.single(u, n)?.let { it to n } }.groupBy({ it.first }, { it.second })
        return templates.maxByOrNull { it.value.size }?.takeIf { it.value.size >= 3 }?.let { LearnedNames(it.key, it.value, false) }
    }

    private suspend fun speed() {
        if (reads.isEmpty()) return set(CheckStep.SPEED, CheckStatus.UNCHECKED, Note(CheckNote.NOT_REACHED))
        if (source.alwaysTab) return set(CheckStep.SPEED, CheckStatus.NONE, Note(CheckNote.LIGHT_MANUAL))
        if (VideoSearchPrefs.needsImages(prefs, source.id) == true) return set(CheckStep.SPEED, CheckStatus.NONE, Note(CheckNote.LIGHT_IMAGES))
        tab.close()
        val hint = SiteProfileStore.hint(prefs, source.id)
        val pairs = reads.zip(words).filter { films(it.first).isNotEmpty() }
        val light = pairs.map { (data, word) ->
            delay(PAUSE_MS)
            val r = LightReader.read(source.urlFor(word, 1), emptyList(), hint)
            if (r.optInt("code") == 429) throw Halt(CheckStatus.UNCHECKED, Note(CheckNote.TOO_MANY))
            val same = r.optInt("code") in 200..299 && !r.optBoolean("cf") && RouteInfo.same(engine.mainKeys(data), engine.itemKeys(r)) && all(r).let { l -> l.count { it.optString("i").isNotEmpty() } * 10 >= l.size * 7 }
            tab.note("light same=$same code=${r.optInt("code")} items=${all(r).size} ms=${r.optInt("ms")} ${r.optString("error")}")
            same to r.optInt("ms")
        }
        val works = light.isNotEmpty() && light.all { it.first }
        val now = System.currentTimeMillis()
        val kept = VideoSearchPrefs.route(prefs, source.id).firstMs
        // Dwie zgodne próby (albo dwa niepowodzenia) rozstrzygają od razu, bez czekania na zwykłe szukania.
        val ms = light.maxOfOrNull { it.second } ?: 0
        VideoSearchPrefs.saveRoute(prefs, source.id, RouteInfo(firstMs = kept).after(works, ms, now).after(works, ms, now))
        if (works) set(CheckStep.SPEED, CheckStatus.OK, Note(CheckNote.LIGHT_OK, seconds(light.map { it.second.toLong() }.average().toLong()), seconds(tabMs)))
        else set(CheckStep.SPEED, CheckStatus.NONE, Note(CheckNote.LIGHT_DIFFERENT, seconds(tabMs)))
    }

    private fun seconds(ms: Long): String = String.format(Locale.getDefault(), "%.1f s", ms / 1000.0)

    private companion object {
        const val PAUSE_MS = 700L
        const val MIN_FILMS = 5
        const val COMPARED = 3
        const val MAX_TEMPLATES = 8
        /** Krótsza lista bez paginacji to po prostu mało wyników. */
        const val SHORT_LIST = 12
        /** Tyle kategorii ze spisu trafia do podpowiedzi; pełny spis i tak jest zapisany osobno. */
        const val MAX_INDEXED = 200
    }
}
