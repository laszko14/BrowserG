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

    private fun run(films: List<SearchResult>, needs: Set<FilmField> = setOf(FilmField.TAGS), page: suspend (SearchResult, Int) -> FetchedBytes): Run = runBlocking {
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
        }, { throw IOException("no data") }, restMs = 200)
        filler.read(films, { "" }, { needs }, { r, _ -> done += r.url }, { _, line -> log = line })
        Run(done, most, asked, log, filler)
    }

    @Test fun deadSiteDoesNotHoldTheRest() {
        val r = run((1..30).map { film(it) }) { _, _ -> throw IOException("lost") }
        // Kilka pobrań mogło już trwać, gdy uzbierało się tyle błędów.
        assertTrue(r.asked.size in FilmFiller.MAX_BROKEN..FilmFiller.MAX_BROKEN + SourcePace.MAX)
        assertTrue("gave up" in r.log && r.filler.refused.isEmpty())
    }

    @Test fun paceGrowsAndBacksOff() {
        val p = SourcePace()
        assertEquals(2, p.parallel)
        repeat(2 * SourcePace.STEP) { p.ok(300) }
        assertEquals(SourcePace.MAX to SourcePace.GAP_MS, p.parallel to p.gapMs)
        repeat(20) { p.ok(300) }
        assertEquals(SourcePace.MAX to SourcePace.FAST_GAP_MS, p.parallel to p.gapMs)
        p.ok(3_000)
        assertEquals(3 to SourcePace.GAP_MS, p.parallel to p.gapMs)
        p.failed()
        assertEquals(1 to SourcePace.SAFE_GAP_MS, p.parallel to p.gapMs)
        repeat(SourcePace.STEP) { p.ok(300) }
        assertEquals(1 to SourcePace.SAFE_GAP_MS / 2, p.parallel to p.gapMs)
    }

    @Test fun oneLostConnectionSlowsOnlyALittle() {
        val p = SourcePace()
        repeat(30) { p.ok(200) }
        p.failed(lost = true)
        assertEquals(2 to SourcePace.LOST_GAP_MS, p.parallel to p.gapMs)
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
        assertEquals(2, refused.asked.size)
        assertEquals(1, run((1..30).map { film(it) }) { _, _ -> FetchedBytes(403, "", ByteArray(0)) }.asked.size)
        // Po jednej prośbie o przerwę czytanie idzie dalej i żaden film nie przepada.
        val busy = run(films) { f, n -> if (f.url.endsWith("-2/") && n == 1) FetchedBytes(429, "", ByteArray(0)) else html(f) }
        assertEquals(films.map { it.url }.toSet(), busy.done.toSet())
        assertFalse("a" in busy.filler.refused)
        assertTrue("a" in refused.filler.refused)
    }

    @Test fun skipsPagesThatGiveNothing() {
        val r = run((1..30).map { film(it) }, setOf(FilmField.PEOPLE)) { f, _ -> delay(20); html(f) }
        assertTrue(r.log, r.asked.size in 6..10)
        assertFalse(r.filler.mayGive("a", setOf(FilmField.PEOPLE)))
        assertTrue(r.filler.mayGive("a", setOf(FilmField.PEOPLE, FilmField.TAGS)))
    }

    @Test fun singleNameNeedsPeopleOnly() {
        val row = ResultRow(film(1, title = "Anna na plaży", tags = listOf("lato")))
        assertEquals(setOf(FilmField.PEOPLE), FilmQueue.needs(row, request("aktorka:Anna #lato")))
        assertTrue(FilmField.DESCRIPTION in FilmQueue.needs(row, request("aktorka:\"Anna Nowak\" #lato")))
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
        fun tags(own: String, asked: String) = store.labels(film(1, tags = listOf(own)), listOf(asked), false).tags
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
        val post = WordPressFilms.Post("", listOf("post-5", "type-post", "format-video", "category-uncategorized", "category-na-zywo", "tag-lato", "actors-anna-nowak"), "<p>Długi spacer po plaży o świcie.</p>")
        val info = WordPressFilms.info(post, "Spacer numer 1", listOf("a.pl"))
        assertEquals(listOf(listOf("lato"), listOf("na zywo"), listOf("anna nowak")), listOf(info.tags.names, info.categories.names, info.people.names))
        assertEquals(1 to 1, info.tags.sure to info.categories.sure)
        assertTrue(info.description.isNotEmpty())
    }

    @Test fun failedPatternGivesWayToTheOther() {
        var s = LearnedSection("https://a.pl/tag/{name}/", last = "https://a.pl/category/{name}/")
        listOf("a", "b", "c").forEach { s = s.failedFor(it) }
        assertEquals("https://a.pl/category/{name}/", s.template)
    }

    @Test fun cutExcerptIsNotTheWholeDescription() {
        fun post(excerpt: String, content: String = "") = WordPressFilms.Post("", emptyList(), excerpt, content)
        assertEquals(listOf(true, true, true, false, false), listOf(post("<p>Długi spacer po [&hellip;]</p>\n"), post("<p>Długi spacer…</p>"), post("Długi spacer&hellip; <a href=\"x\">Czytaj</a></p>"), post("<p>Długi… spacer.</p>"), post("<p>Długi [&hellip;]</p>", "<p>Długi spacer po plaży</p>")).map { it.cut })
        assertEquals("Długi spacer po plaży z hamulcem", WordPressFilms.info(post("<p>Długi spacer po [&hellip;]</p>", "<p>Długi spacer po plaży z hamulcem</p>"), "x", emptyList()).description)
        assertTrue(",content&" in WordPressFilms.address("r", listOf("a"), true) && "content" !in WordPressFilms.address("r", listOf("a")))
    }
}
