package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class FastFilmsTest {
    private fun film(i: Int, proof: Proof = Proof.UNSURE, tags: List<String> = emptyList(), title: String = "Spacer numer $i") =
        SearchResult("https://a.pl/film-$i/", title, "", 0, "a", "a.pl", 0.5f, tags = tags, proof = proof)
    private fun request(text: String) = SearchRequest(SearchForm.parse(text))
    private fun html(r: SearchResult, body: String = "<div><a href=\"/tag/lato-${r.url.length}/\">Lato</a></div>") =
        FetchedBytes(200, "text/html", "<html><head><title>${r.title}</title></head><body><h1>${r.title}</h1>$body</body></html>".toByteArray())

    private class Run(val done: List<String>, val most: Int, val asked: List<String>, val log: String, val filler: FilmFiller)

    private fun run(films: List<SearchResult>, needs: Set<FilmField> = setOf(FilmField.TAGS), restMs: Long = 200, page: suspend (SearchResult, Int) -> FetchedBytes): Run = runBlocking {
        val asked = ArrayList<String>()
        val done = ArrayList<String>()
        var now = 0
        var most = 0
        var log = ""
        val filler = FilmFiller(FilmStore(File("")), { r, onTime ->
            asked += r.url
            now++
            most = maxOf(most, now)
            try { page(r, asked.count { it == r.url }).also { onTime(300) } } finally { now-- }
        }, { throw IOException("no data") }, restMs = restMs)
        filler.read(films, { needs }, { r, _ -> done += r.url }, { _, line -> log = line })
        Run(done, most, asked, log, filler)
    }

    @Test fun deadSiteDoesNotHoldTheRest() {
        val r = run((1..30).map { film(it) }) { _, _ -> throw IOException("lost") }
        // Kilka pobrań mogło już trwać, gdy uzbierało się tyle błędów; potem po jednej próbie na przerwę.
        assertTrue("${r.asked.size}", r.asked.size in FilmFiller.MAX_BROKEN..FilmFiller.MAX_BROKEN + SourcePace.MAX + FilmFiller.FIRST_RESTS)
        assertTrue("gave up" in r.log && r.filler.refused.isEmpty())
    }

    @Test fun paceGrowsAndBacksOff() {
        val p = SourcePace()
        assertEquals(SourcePace.START to SourcePace.GAP_MS, p.parallel to p.gapMs)
        repeat((SourcePace.MAX - SourcePace.START) * SourcePace.STEP) { p.ok(300) }
        assertEquals(SourcePace.MAX to SourcePace.GAP_MS, p.parallel to p.gapMs)
        repeat(20) { p.ok(300) }
        assertEquals(SourcePace.MAX to SourcePace.FAST_GAP_MS, p.parallel to p.gapMs)
        p.ok(3_000)
        assertEquals(SourcePace.MAX - 1 to SourcePace.GAP_MS, p.parallel to p.gapMs)
        p.failed()
        assertEquals(1 to SourcePace.SAFE_GAP_MS, p.parallel to p.gapMs)
        repeat(SourcePace.STEP) { p.ok(300) }
        assertEquals(1 to SourcePace.SAFE_GAP_MS / 2, p.parallel to p.gapMs)
    }

    @Test fun paceRemembersWhereTheServerFailed() {
        val p = SourcePace()
        repeat(12) { p.ok(300) }
        // Osiem stron zawodzi razem: to jeden błąd, więc granica spada o połowę, a nie do zera.
        repeat(8) { p.failed() }
        assertEquals(4, p.ceiling)
        repeat(39) { p.ok(300) }
        assertEquals(4 to 4, p.ceiling to p.parallel)
        repeat(6) { p.ok(300) }
        assertEquals(5 to 5, p.ceiling to p.parallel)
    }

    @Test fun oneLostConnectionSlowsOnlyALittle() {
        val p = SourcePace()
        repeat(30) { p.ok(200) }
        p.failed(lost = true)
        assertEquals(Triple(4, SourcePace.LOST_GAP_MS, SourcePace.MAX), Triple(p.parallel, p.gapMs, p.ceiling))
        p.failed(lost = true)
        assertEquals(1 to SourcePace.SAFE_GAP_MS, p.parallel to p.gapMs)
    }

    @Test fun readsSeveralFilmsAtOnce() {
        val films = (1..24).map { film(it) }
        val r = run(films) { f, _ -> delay(700); html(f) }
        assertEquals(films.map { it.url }.toSet(), r.done.toSet())
        assertEquals(24, r.asked.size)
        assertEquals(SourcePace.MAX, r.most)
    }

    @Test fun retriesOnceAndStopsOnRefusal() {
        val films = (1..5).map { film(it) }
        val r = run(films) { f, n -> if (f.url.endsWith("-3/") && n == 1 || f.url.endsWith("-4/")) throw IOException("net") else html(f) }
        assertEquals(films.map { it.url }.toSet(), r.done.toSet())
        assertEquals(listOf(1, 2, 2), listOf("-2/", "-3/", "-4/").map { e -> r.asked.count { it.endsWith(e) } })
        val refused = run((1..30).map { film(it) }) { _, _ -> FetchedBytes(429, "", ByteArray(0)) }
        // Pierwsza strona idzie sama, potem dwie coraz dłuższe przerwy, każda po jednej próbie.
        assertEquals(1 + FilmFiller.FIRST_RESTS, refused.asked.size)
        assertEquals(1, run((1..30).map { film(it) }) { _, _ -> FetchedBytes(403, "", ByteArray(0)) }.asked.size)
        // Po jednej prośbie o przerwę czytanie idzie dalej i żaden film nie przepada.
        val busy = run(films) { f, n -> if (f.url.endsWith("-2/") && n == 1) FetchedBytes(429, "", ByteArray(0)) else html(f) }
        assertEquals(films.map { it.url }.toSet(), busy.done.toSet())
        assertFalse("a" in busy.filler.refused)
        assertTrue("a" in refused.filler.refused)
    }

    /** Serwer oddaje 15 stron z rzędu, a potem przez kilka sekund zrywa połączenia albo odmawia. */
    @Test fun limitedServerIsReadToTheEnd() {
        // Każda odpowiedź w swoim wątku, bo test czeka na prawdziwe przerwy.
        val runs = listOf(0, 403, 429, 502).map { answer -> java.util.concurrent.CompletableFuture.runAsync({ limited(answer) }, { Thread(it).start() }) }
        runs.forEach { it.get() }
    }

    private fun limited(answer: Int) {
        val films = (1..32).map { film(it) }
        var given = 0
        var blockedTo = 0L
        val r = run(films, restMs = 400) { f, _ ->
            delay(5)
            val now = System.nanoTime() / 1_000_000
            if (now >= blockedTo && given == 15) { given = 0; blockedTo = now + 3_500 }
            if (now >= blockedTo) { given++; html(f) } else if (answer == 0) throw IOException("reset") else FetchedBytes(answer, "", ByteArray(0))
        }
        assertEquals("$answer: ${r.log}", films.map { it.url }.toSet(), r.done.toSet())
        assertTrue("$answer: ${r.log}", "ok x32" in r.log && "gave up" !in r.log && r.filler.refused.isEmpty())
    }

    @Test fun siteThatDiesHalfwayIsLeft() {
        val r = run((1..60).map { film(it) }, restMs = 20) { f, _ -> if (f.url.removeSuffix("/").substringAfterLast('-').toInt() > 20) throw IOException("lost") else html(f) }
        assertTrue(r.log, "gave up" in r.log)
        assertTrue(r.log, r.asked.size < 60)
    }

    @Test fun oneWordPressSlipDoesNotOpenEveryFilm() = runBlocking {
        val films = (1..300).map { film(it) }
        var opened = 0
        var asked = 0
        val filler = FilmFiller(FilmStore(File("")), { r, _ ->
            opened++
            FetchedBytes(200, "text/html", "<html><head><title>${r.title}</title><link rel='https://api.w.org/' href='https://a.pl/wp-json/' /></head><body><a href=\"/tag/lato/\">lato</a></body></html>".toByteArray())
        }, { url ->
            if (++asked == 2) throw IOException("reset")
            FetchedBytes(200, "application/json", url.substringAfter("slug=").split(',').joinToString(",", "[", "]") { "{\"link\":\"https://a.pl/$it/\",\"class_list\":[\"tag-lato\"]}" }.toByteArray())
        }, restMs = 40)
        filler.read(films, { setOf(FilmField.TAGS) }, { _, _ -> }, { _, _ -> })
        assertEquals(1 to 5, opened to asked)
    }

    @Test fun skipsPagesThatGiveNothing() {
        val r = run((1..30).map { film(it) }, setOf(FilmField.PEOPLE)) { f, _ -> delay(20); html(f) }
        assertTrue(r.log, r.asked.size in 6..6 + SourcePace.MAX)
        assertFalse(r.filler.mayGive("a", setOf(FilmField.PEOPLE)))
        assertTrue(r.filler.mayGive("a", setOf(FilmField.PEOPLE, FilmField.TAGS)))
    }

    @Test fun singleNameNeedsPeopleOnly() {
        val row = ResultRow(film(1, title = "Anna na plaży", tags = listOf("lato")))
        assertEquals(setOf(FilmField.PEOPLE), FilmQueue.needs(row, request("aktorka:Anna #lato")))
        assertEquals(setOf(FilmField.PEOPLE, FilmField.TAGS, FilmField.CATEGORIES), FilmQueue.needs(row, request("aktorka:\"Anna Nowak\" #lato")))
        val section = ResultRow(film(1, title = "Anna na plaży", tags = listOf("lato")).copy(sections = setOf(0)))
        assertTrue(FilmField.TAGS in FilmQueue.needs(section, request("aktorka:Anna #zima")))
        // Samo imię w tytule nie potwierdza osoby.
        assertEquals(Proof.UNSURE, request("aktorka:Anna #lato").judge("Anna na plaży", emptyList(), listOf("lato"), emptySet(), false)?.proof)
    }

    @Test fun hintedFilmsGoFirst() {
        val rows = listOf(film(1), film(2), film(3).copy(hinted = true), film(4, Proof.TITLE)).map { ResultRow(it) }
        assertEquals(listOf("3", "1", "2", "4"), FilmQueue.missing(rows, request("aktorka:\"Anna Nowak\" #lato"), emptySet(), 9, 9) { _, _ -> true }.map { it.title.takeLast(1) })
        assertEquals("Anna Nowak lato", request("aktorka:\"Anna Nowak\" #lato #zima").tagText)
        assertNull(request("aktorka:\"Anna Nowak\"").tagText)
        assertNull(request("aktorka:\"Anna Nowak\" koncert #lato").tagText)
    }

    @Test fun longerAndOtherwiseWrittenTagsFit() {
        fun proof(tag: String, label: String) = request("aktorka:\"Anna Nowak\" #\"$tag\"").judge("Anna Nowak", listOf("Anna Nowak"), listOf(label), emptySet(), false)?.proof
        assertEquals(listOf(Proof.FIELD, Proof.FIELD, Proof.FIELD, Proof.UNSURE, Proof.UNSURE), listOf(proof("plaża", "Plaża nocą"), proof("party", "Beach Parties"), proof("beachparty", "Beach Party"), proof("plaża nocą", "Plaża"), proof("art", "Party")))
        val store = FilmStore(File(""))
        store.putSections("a", listOf(SectionAddress(SectionKind.TAG, "Rock & Roll", "https://a.pl/category/rock-and-roll-12/"), SectionAddress(SectionKind.TAG, "Lato", "https://a.pl/tag/77/")))
        fun tags(own: String, asked: String) = store.labels(film(1, tags = listOf(own)), listOf(asked)).tags
        assertEquals(listOf("rock and roll", "Rock & Roll"), tags("rock and roll", "Rock & Roll"))
        assertEquals(listOf("Rock & Roll", "rock and roll"), tags("Rock & Roll", "rock and roll"))
        assertEquals(listOf("lato"), tags("lato", "Rock & Roll"))
    }

    @Test fun wordPressGivesTagsAndPeople() {
        val head = "<html><head><link rel='https://api.w.org/' href='https://a.pl/wp-json/' /></head>"
        assertEquals("https://a.pl/wp-json", WordPressFilms.root(head, "https://www.a.pl/film-1/"))
        assertNull(WordPressFilms.root(head, "https://b.pl/film-1/"))
        assertNull(WordPressFilms.root("<html></html>", "https://a.pl/film-1/"))
        assertEquals(listOf("film-1", "film-2", "", "", ""), listOf("https://a.pl/film-1/", "https://a.pl/x/film-2?a=1", "https://a.pl/", "https://a.pl/77/", "https://a.pl/film.html").map { WordPressFilms.slug(it) })
        val post = WordPressFilms.Post("", listOf("post-5", "type-post", "format-video", "category-uncategorized", "category-na-zywo", "tag-lato", "actors-anna-nowak"))
        val info = WordPressFilms.info(post, "Spacer numer 1")
        assertEquals(listOf(listOf("lato"), listOf("na zywo"), listOf("anna nowak")), listOf(info.tags.names, info.categories.names, info.people.names))
        assertEquals(1 to 1, info.tags.sure to info.categories.sure)
    }

    @Test fun failedPatternGivesWayToTheOther() {
        var s = LearnedSection("https://a.pl/tag/{name}/", last = "https://a.pl/category/{name}/")
        listOf("a", "b", "c").forEach { s = s.failedFor(it) }
        assertEquals("https://a.pl/category/{name}/", s.template)
    }

    @Test fun wordPressAsksInShortBatches() {
        val films = (1..200).map { film(it) } + film(1).copy(url = "https://a.pl/77/")
        assertEquals(listOf(90, 90, 20), WordPressFilms.batches(films).map { it.size })
        val long = (1..60).map { film(it).copy(url = "https://a.pl/" + "x".repeat(200) + "-$it/") }
        val parts = WordPressFilms.batches(long)
        assertTrue(parts.all { p -> p.sumOf { WordPressFilms.slug(it.url).length + 1 } <= WordPressFilms.MAX_ADDRESS })
        assertEquals(long, parts.flatten())
        assertEquals("r/wp/v2/posts?per_page=100&_fields=link,class_list,date,date_gmt&slug=a,b", WordPressFilms.address("r", listOf("a", "b")))
        assertTrue(WordPressFilms.batches(emptyList()).isEmpty())
    }

    /** Dwa tysiące filmów z WordPressa: jedna otwarta strona i dwadzieścia kilka krótkich zapytań. */
    @Test fun thousandsOfFilmsNeedFewRequests() = runBlocking {
        val films = (1..2000).map { film(it) }
        val store = FilmStore(File(""))
        var opened = 0
        var asked = 0
        var now = 0
        var most = 0
        val filler = FilmFiller(store, { r, _ ->
            opened++
            FetchedBytes(200, "text/html", "<html><head><title>${r.title}</title><link rel='https://api.w.org/' href='https://a.pl/wp-json/' /></head><body><a href=\"/tag/lato/\">lato</a></body></html>".toByteArray())
        }, { url ->
            asked++
            most = maxOf(most, ++now)
            delay(5)
            now--
            FetchedBytes(200, "application/json", url.substringAfter("slug=").split(',').joinToString(",", "[", "]") { "{\"link\":\"https://a.pl/$it/\",\"class_list\":[\"tag-lato\",\"category-morze\"]}" }.toByteArray())
        })
        val done = HashSet<String>()
        filler.read(films, { setOf(FilmField.TAGS, FilmField.CATEGORIES) }, { r, _ -> done += r.url }, { _, _ -> })
        assertEquals(2000, done.size)
        assertEquals(listOf(1, 23, WordPressFilms.PARALLEL), listOf(opened, asked, most))
        assertEquals(listOf("lato") to listOf("morze"), store.labels(films[1500], emptyList()).let { it.tags to it.categories })
    }

    @Test fun nextPortionRemembersTheSite() = runBlocking {
        var now = 0
        var most = 0
        val filler = FilmFiller(FilmStore(File("")), { r, onTime -> most = maxOf(most, ++now); delay(300); now--; onTime(300); html(r) }, { throw IOException("no data") })
        filler.read((1..40).map { film(it) }, { setOf(FilmField.TAGS) }, { _, _ -> }, { _, _ -> })
        most = 0
        filler.read((41..60).map { film(it) }, { setOf(FilmField.TAGS) }, { _, _ -> }, { _, _ -> })
        assertEquals("druga partia od razu pełnym tempem", SourcePace.MAX, most)
    }
}
