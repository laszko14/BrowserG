package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate

class FilmDatesTest {
    private val title = "Spacer nad jeziorem"
    private val today = day("2026-12-25")
    private fun day(iso: String) = LocalDate.parse(iso).toEpochDay().toInt()
    private fun exact(iso: String) = FilmDate(day(iso), DatePrecision.DAY)
    private fun parse(text: String, order: DayOrder? = null) = FilmDates.parse(text, today, order)
    private fun ld(json: String) = "<script type=\"application/ld+json\">$json</script>"
    private fun page(body: String, head: String = "") = "<html><head><title>$title - Filmy</title>$head</head><body><h1>$title</h1>$body</body></html>"
    private fun read(body: String, head: String = "") = FilmDates.read(page(body, head), title, today)
    private fun film(i: Int, added: FilmDate? = null, source: String = "a", score: Float = 0.5f) =
        SearchResult("https://$source.pl/film-$i/", "Spacer numer $i", "", 0, source, "$source.pl", score, proof = Proof.TITLE, added = added)

    @Test fun readsExactDates() {
        val may = listOf("2026-05-04T12:44:38Z", "2026-05-04T12:44:38+02:00", "2026-05-04 12:44:38", "2026-05-04", "20260504", "1777898678", "1777898678000", "May 4, 2026", "May 4th, 2026", "4 May 2026", "4 maja 2026", "Maj 4 2026",
            "04.05.2026", "4.5.2026", "Added: May 4, 2026", "Dodano: 4 maja 2026", "Published on 4 May 2026", "May 4, 2026 at 5:30 pm", "2026/05/04", "&nbsp;May 4,\n 2026 ")
        may.forEach { assertEquals(it, exact("2026-05-04"), parse(it)) }
        assertEquals(exact("2025-12-25"), parse("25/12/2025"))
        assertEquals(exact("2025-12-25"), parse("12/25/2025"))
    }

    @Test fun readsRelativeDates() {
        listOf("yesterday" to 1, "wczoraj" to 1, "today" to 0, "dzisiaj" to 0, "5 days ago" to 5, "5 dni temu" to 5, "an hour ago" to 0, "3 godziny temu" to 0, "30 hours ago" to 1, "a day ago" to 1, "20 min ago" to 0).forEach { (t, n) ->
            assertEquals(t, FilmDate(today - n, DatePrecision.DAY), parse(t))
        }
        listOf("2 weeks ago" to (DatePrecision.WEEK to 14..20), "2 tygodnie temu" to (DatePrecision.WEEK to 14..20), "7 months ago" to (DatePrecision.MONTH to 213..243), "3 mies. temu" to (DatePrecision.MONTH to 91..122), "miesiąc temu" to (DatePrecision.MONTH to 30..61),
            "Added 1 year ago" to (DatePrecision.YEAR to 365..730), "2 lata temu" to (DatePrecision.YEAR to 730..1095), "5 lat temu" to (DatePrecision.YEAR to 1826..2191), "3y ago" to (DatePrecision.YEAR to 1095..1461)).forEach { (t, want) ->
            val d = parse(t)!!
            assertEquals(t, want.first, d.precision)
            assertTrue("$t ${today - d.day}", today - d.day in want.second)
        }
    }

    @Test fun rejectsWhatIsNotADate() {
        listOf("", "1970-01-01", "2031-01-01", "0000-00-00", "0000-00-00 00:00:00", "12:44", "1080p", "2025", "10:30 ago", "25K", "October 2025 compilation", "2025-13-40", "Marathon 12, 2024", "30/02/2025", "120 years ago", "5 stars ago", "1777898678123456").forEach { assertNull(it, parse(it)) }
    }

    @Test fun slashedDateNeedsAnotherDateOfThePage() {
        assertNull(parse("03/04/2025"))
        assertEquals(exact("2025-04-03"), parse("03/04/2025", DayOrder.DAY_FIRST))
        assertEquals(exact("2025-03-04"), parse("03/04/2025", DayOrder.MONTH_FIRST))
        assertEquals(exact("2025-04-04"), parse("04/04/2025"))
        assertEquals(DayOrder.DAY_FIRST, FilmDates.order(listOf("03/04/2025", "25/12/2025")))
        assertEquals(DayOrder.MONTH_FIRST, FilmDates.order(listOf("03/04/2025", "12/25/2025")))
        assertNull(FilmDates.order(listOf("25/12/2025", "12/25/2025")))
        assertNull(FilmDates.order(listOf("03/04/2025")))
    }

    @Test fun filmPageData() {
        assertEquals(exact("2026-05-04"), read("", ld("{\"@type\":\"VideoObject\",\"name\":\"$title\",\"uploadDate\":\"2026-05-04T10:00:00+00:00\",\"datePublished\":\"2026-06-01\"}")))
        // Data polecanego filmu nie jest datą tego filmu.
        assertEquals(exact("2026-05-04"), read("", ld("{\"@graph\":[{\"@type\":\"VideoObject\",\"name\":\"Zupełnie coś innego\",\"uploadDate\":\"2020-01-01\"},{\"@type\":[\"VideoObject\"],\"name\":\"$title\",\"uploadDate\":\"2026-05-04\"}]}")))
        assertNull(read("", ld("{\"@graph\":[{\"@type\":\"VideoObject\",\"name\":\"Inny pierwszy\",\"uploadDate\":\"2020-01-01\"},{\"@type\":\"VideoObject\",\"name\":\"Inny drugi\",\"uploadDate\":\"2021-01-01\"}]}")))
        assertEquals(exact("2026-05-04"), read("<div itemscope><meta itemprop=\"uploadDate\" content=\"2026-05-04\"></div>"))
        assertEquals(exact("2026-05-04"), read("", "<meta property=\"article:published_time\" content=\"2026-05-04T01:00:00+00:00\"><meta property=\"article:modified_time\" content=\"2026-11-11T01:00:00+00:00\">"))
        assertEquals(exact("2026-05-04"), read("", "<meta property=\"video:release_date\" content=\"2026-05-04\">"))
        assertEquals(exact("2026-05-04"), read("", ld("{\"@type\":\"WebPage\",\"name\":\"x\",\"datePublished\":\"2026-05-04\",\"dateModified\":\"2026-11-11\"}")))
        // Zepsute dane nie zabierają pozostałych źródeł.
        assertEquals(exact("2026-05-04"), read("", ld("{ zepsute \"uploadDate\"") + "<meta property=\"video:release_date\" content=\"2026-05-04\">"))
        assertNull(read("", "<meta property=\"article:modified_time\" content=\"2026-11-11T01:00:00+00:00\">" + ld("{\"@type\":\"VideoObject\",\"name\":\"$title\",\"dateModified\":\"2026-11-11\"}")))
    }

    @Test fun filmPageText() {
        listOf("<div class=\"item\"><span>Submitted: <em>May 4, 2026</em></span></div>", "<div id=\"video-date\"><i class=\"fa\"></i> Date: May 4, 2026</div>", "<li><b>Added:</b> 4 May 2026</li>", "<p><strong>Dodano</strong>: 04.05.2026</p>",
            "<span class=\"added\">May 4, 2026</span>", "<time class=\"entry-date published\" datetime=\"2026-05-04T10:00:00\">dawno</time>", "<p>Published on May 4, 2026</p>").forEach { assertEquals(it, exact("2026-05-04"), read(it)) }
        assertEquals(DatePrecision.MONTH, read("<span>Submitted: <em>7 months ago</em></span>")?.precision)
        // Podpisany wiersz filmu wygrywa z datami na kafelkach polecanych.
        assertEquals(exact("2026-05-04"), read("<span>Added: <em>May 4, 2026</em></span><div class=\"added\">2 days ago</div><div class=\"added\">3 years ago</div>"))
        // Kilka różnych dat bez podpisu nic nie mówi o tym filmie, tak samo data w stopce.
        assertNull(read("<div class=\"added\">2 days ago</div><div class=\"added\">3 years ago</div>"))
        assertNull(read("<footer><p>Date: May 4, 2026</p></footer>"))
        assertEquals(exact("2026-04-03"), read("<p>Added: 03/04/2026</p><p>Coś z 25/12/2025 roku</p>"))
    }

    @Test fun moreExactDateWins() {
        val about = FilmDate(day("2026-05-20"), DatePrecision.MONTH)
        assertEquals(exact("2026-05-04"), FilmDates.better(about, exact("2026-05-04")))
        assertEquals(exact("2026-05-04"), FilmDates.better(exact("2026-05-04"), about))
        assertEquals(about, FilmDates.better(about, null))
        assertEquals(exact("2026-05-05"), FilmDates.better(exact("2026-05-04"), exact("2026-05-05")))
    }

    @Test fun mergedRowTakesTheEarliestDate() {
        fun of(vararg d: FilmDate?, shown: Boolean = false) = FilmDates.of(ResultRow(film(1, d[0]), d.drop(1).mapIndexed { i, x -> film(i + 2, x, "b") }), shown)
        assertEquals(exact("2024-01-01"), of(exact("2026-05-04"), null, exact("2024-01-01")))
        assertEquals(exact("2026-05-04"), of(exact("2026-05-04"), exact("2024-01-01"), shown = true))
        // Przybliżona data tego samego okresu ustępuje dokładnej.
        assertEquals(exact("2026-05-24"), of(FilmDate(day("2026-05-15"), DatePrecision.MONTH), exact("2026-05-24")))
        assertEquals(FilmDate(day("2023-06-15"), DatePrecision.YEAR), of(FilmDate(day("2023-06-15"), DatePrecision.YEAR), exact("2026-05-24")))
        assertNull(of(null, null))
    }

    @Test fun undatedFilmsStayLast() {
        val rows = listOf(film(1), film(2, exact("2024-01-01")), film(3, exact("2026-01-01"), score = 0.4f), film(4, exact("2026-01-01"), score = 0.9f), film(5, score = 0.9f)).map { ResultRow(it) }
        fun order(s: ResultSort) = ResultAggregator.sort(rows, s).map { it.primary.title.last().digitToInt() }
        assertEquals(listOf(4, 3, 2, 5, 1), order(ResultSort.DATE_DESC))
        assertEquals(listOf(2, 4, 3, 5, 1), order(ResultSort.DATE_ASC))
    }

    @Test fun arrangedListWaitsForTheUser() {
        val old = listOf(film(1, exact("2024-01-01")), film(2))
        val order = DateOrder.of(old)
        val now = listOf(film(1, exact("2024-01-01")), film(2, exact("2026-01-01")), film(3, exact("2025-01-01"))).map { ResultRow(it) }
        val rows = ResultAggregator.sort(now, ResultSort.DATE_DESC) { order.date(it, false) }
        assertEquals(listOf("3", "1", "2"), rows.map { it.primary.title.takeLast(1) })
        assertEquals(1, order.moved(rows, false))
        assertEquals(2, order.undatedFrom(rows, false))
        assertEquals(0, DateOrder.of(now.map { it.primary }).moved(rows, false))
        assertEquals(-1, DateOrder.of(now.map { it.primary }).undatedFrom(rows, false))
    }

    @Test fun savedResultsKeepTheDate() {
        val list = listOf(film(1, exact("2026-05-04")), film(2, FilmDate(day("2026-05-15"), DatePrecision.MONTH)), film(3))
        assertEquals(list.map { it.added }, VideoSearchPrefs.resultsFromJson(VideoSearchPrefs.resultsToJson(list)).map { it.added })
        assertNull(FilmDate.decode("x"))
        assertNull(FilmDate.decode(""))
    }

    // Pamięć stron filmów

    @Test fun storeKeepsTheDate() {
        val file = File.createTempFile("films", ".txt")
        FilmStore(file).apply { put("a", film(1).url, FilmInfo(tags = PageTags(listOf("lato"), 1), added = exact("2026-05-04"))); put("a", film(2).url, FilmInfo(tags = PageTags(listOf("zima"), 1))); save() }
        val store = FilmStore(file).apply { load() }
        assertEquals(exact("2026-05-04"), store.labels(film(1), emptyList(), false).added)
        // Strona bez daty też jest już sprawdzona.
        assertTrue(store.known(film(2), setOf(FilmField.DATE)))
        assertTrue(FilmField.DATE in store.seen("a").first)
    }

    @Test fun filmsFromOlderVersionsStillNeedTheDate() {
        val file = File.createTempFile("films", ".txt")
        val at = System.currentTimeMillis()
        file.writeText("s\ta\tlato\ni\t${UrlHash.video(film(1).url)}\t$at\t1;0\t0;\t0;\t\tDługi opis spaceru po plaży\t\n")
        val store = FilmStore(file).apply { load() }
        val all = setOf(FilmField.TAGS, FilmField.DESCRIPTION, FilmField.DATE)
        assertFalse(store.known(film(1), all))
        assertTrue(store.known(film(1), setOf(FilmField.TAGS, FilmField.DESCRIPTION)))
        assertEquals(setOf(FilmField.DATE), store.missing(film(1), all))
        assertEquals(all, store.missing(film(2), all))
        store.putDate("a", film(1).url, exact("2026-05-04"))
        assertTrue(store.known(film(1), all))
        assertEquals("Długi opis spaceru po plaży" to exact("2026-05-04"), store.labels(film(1), emptyList(), false).let { it.about to it.added })
    }

    @Test fun dateOfOpeningThePageIsNotADate() {
        val store = FilmStore(File(""))
        val now = System.currentTimeMillis()
        val read = FilmDate((now / 86_400_000).toInt(), DatePrecision.DAY)
        (1..3).forEach { store.put("a", film(it).url, FilmInfo(added = read), now) }
        assertEquals(read, store.labels(film(1), emptyList(), false).added)
        store.put("a", film(4).url, FilmInfo(added = read), now)
        val labels = store.labels(film(1), emptyList(), false)
        assertNull(labels.added)
        assertNull(FilmJudge.apply(film(1, read), labels, SearchRequest.plain("spacer")).added)
        assertEquals(exact("2020-01-01"), FilmJudge.apply(film(1, exact("2020-01-01")), labels, SearchRequest.plain("spacer")).added)
        // Masowo dodane filmy z jedną dawną datą są prawdziwe.
        (1..6).forEach { store.put("b", film(it, source = "b").url, FilmInfo(added = exact("2026-02-19")), now) }
        assertEquals(exact("2026-02-19"), store.labels(film(1, source = "b"), emptyList(), false).added)
    }

    @Test fun onlyMissingOrRoughDatesNeedThePage() {
        fun needs(r: SearchResult) = FilmField.DATE in FilmQueue.needs(ResultRow(r), SearchRequest.plain("spacer"), descriptions = true)
        assertEquals(listOf(true, false, true), listOf(film(1), film(1, exact("2026-05-04")), film(1, FilmDate(today, DatePrecision.MONTH))).map { needs(it) })
        assertFalse(FilmField.DATE in FilmQueue.needs(ResultRow(film(1)), SearchRequest.plain("spacer")))
    }

    // WordPress

    @Test fun wordPressDates() {
        val json = "[{\"link\":\"https://a.pl/film-1/\",\"date\":\"2026-05-05T01:00:00\",\"date_gmt\":\"2026-05-04T23:00:00\"},{\"link\":\"https://a.pl/film-2/\",\"date\":\"2026-05-05T01:00:00\"},{\"link\":\"https://a.pl/film-3/\",\"date_gmt\":\"0000-00-00T00:00:00\"}]"
        assertEquals(listOf(exact("2026-05-04"), exact("2026-05-05"), null), WordPressFilms.parse(json).map { WordPressFilms.info(it, "x", emptyList()).added })
        assertTrue("date_gmt" in WordPressFilms.address("r", listOf("a"), true))
        assertEquals("r/wp/v2/posts?per_page=100&_fields=link,date,date_gmt&slug=a,b", WordPressFilms.dates("r", listOf("a", "b")))
    }

    @Test fun knownFilmsAskWordPressOnlyForDates() = runBlocking {
        val films = (1..6).map { film(it) }
        val file = File.createTempFile("films", ".txt")
        file.writeText("s\ta\tlato\n" + films.joinToString("") { "i\t${UrlHash.video(it.url)}\t${System.currentTimeMillis()}\t1;0\t0;\t0;\t\tDługi opis spaceru po plaży\t\n" })
        val store = FilmStore(file).apply { load() }
        val opened = ArrayList<String>()
        val asked = ArrayList<String>()
        val filler = FilmFiller(store, { r, _ ->
            opened += r.url
            FetchedBytes(200, "text/html", "<html><head><title>${r.title}</title><link rel='https://api.w.org/' href='https://a.pl/wp-json/' /></head><body><h1>${r.title}</h1></body></html>".toByteArray())
        }, { url ->
            asked += url
            FetchedBytes(200, "application/json", films.joinToString(",", "[", "]") { "{\"link\":\"${it.url}\",\"date_gmt\":\"2026-05-04T10:00:00\"}" }.toByteArray())
        })
        val needs = setOf(FilmField.TAGS, FilmField.DESCRIPTION, FilmField.DATE)
        filler.read(films, { "" }, { needs }, { _, _ -> }, { _, _ -> })
        assertEquals(1, opened.size)
        assertEquals(1, asked.size)
        assertFalse(asked[0], "content" in asked[0])
        films.drop(1).forEach { assertEquals(exact("2026-05-04") to listOf("lato"), store.labels(it, emptyList(), false).let { l -> l.added to l.tags }) }
    }

    @Test fun refusedWordPressLeavesThePages() = runBlocking {
        val films = (1..5).map { film(it) }
        val store = FilmStore(File(""))
        films.forEach { store.put("a", it.url, FilmInfo(tags = PageTags(listOf("lato"), 1)), lacks = setOf(FilmField.DATE)) }
        val opened = ArrayList<String>()
        val filler = FilmFiller(store, { r, _ ->
            opened += r.url
            FetchedBytes(200, "text/html", "<html><head><title>${r.title}</title><meta property=\"article:published_time\" content=\"2026-05-04\"><link rel='https://api.w.org/' href='https://a.pl/wp-json/' /></head><body></body></html>".toByteArray())
        }, { throw IOException("no data") })
        filler.read(films, { "" }, { setOf(FilmField.DATE) }, { _, _ -> }, { _, _ -> })
        assertEquals(5, opened.size)
        films.forEach { assertEquals(exact("2026-05-04"), store.labels(it, emptyList(), false).added) }
    }

    @Test fun siteWithoutDatesIsNotReadAgainForThem() = runBlocking {
        val films = (1..30).map { film(it) }
        val store = FilmStore(File(""))
        films.take(29).forEach { store.put("a", it.url, FilmInfo(tags = PageTags(listOf("lato"), 1)), lacks = setOf(FilmField.DATE)) }
        val opened = ArrayList<String>()
        val filler = FilmFiller(store, { r, _ ->
            opened += r.url
            FetchedBytes(200, "text/html", "<html><head><title>${r.title}</title></head><body><a href=\"/tag/lato/\">Lato</a></body></html>".toByteArray())
        }, { throw IOException("no data") })
        filler.read(films, { "" }, { setOf(FilmField.TAGS, FilmField.DATE) }, { _, _ -> }, { _, _ -> })
        assertTrue("${opened.size}", opened.size in 7..12)
        // Film, o którym nic jeszcze nie wiemy, i tak zostaje otwarty.
        assertTrue(films.last().url in opened)
    }

    // Lista wyników i log testu

    @Test fun listedDatesUseEachOther() {
        assertEquals(listOf(exact("2025-04-03"), exact("2025-12-25"), null), FilmDates.listed(listOf("03/04/2025", "25/12/2025", ""), today))
    }

    @Test fun oldSiteCheckSaysNothingAboutDates() {
        fun fields(at: Long) = SiteFields(at, film = setOf(FilmField.TAGS))
        val old = java.time.Instant.parse("2026-12-25T09:00:00Z").toEpochMilli()
        val new = java.time.Instant.parse("2026-12-27T09:00:00Z").toEpochMilli()
        assertFalse(fields(old).lacks(FilmField.DATE, old + 1000))
        assertTrue(fields(new).lacks(FilmField.DATE, new + 1000))
        assertTrue(FilmField.DATE in FilmFacts(listOf(FilmInfo(added = exact("2026-05-04")), FilmInfo())).fields)
    }
}
