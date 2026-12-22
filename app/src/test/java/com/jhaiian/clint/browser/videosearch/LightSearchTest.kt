package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Odchudzona wyszukiwarka: kolejka i pamięć miniatur, skracanie kodu stron, wybór miniatur do porównania. */
class LightSearchTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun visibleThumbnailsGoBeforeSpareOnes() = runBlocking<Unit> {
        val gate = ThumbGate(limit = 2, perHost = 2, spare = 1)
        val order = ArrayList<String>()
        val hold = HashMap<String, CompletableDeferred<Unit>>()
        fun add(name: String, host: String, urgent: Boolean): ThumbGate.Ticket {
            val ticket = ThumbGate.Ticket(host, urgent)
            val done = CompletableDeferred<Unit>().also { hold[name] = it }
            launch(start = CoroutineStart.UNDISPATCHED) { gate.pass(ticket) { order += name; done.await() } }
            return ticket
        }
        suspend fun settle() = repeat(10) { yield() }
        add("spare1", "a", false)
        add("spare2", "a", false)
        val third = add("spare3", "b", false)
        settle()
        // Na zapas idzie najwyżej jedna, więc drugie miejsce czeka na widoczną.
        assertEquals(listOf("spare1"), order)
        assertFalse(gate.busy)
        add("seen1", "b", true)
        add("seen2", "b", true)
        settle()
        assertEquals(listOf("spare1", "seen1"), order)
        assertTrue(gate.busy)
        gate.promote(third)
        hold.getValue("seen1").complete(Unit)
        settle()
        // Przyspieszona zgłosiła się wcześniej niż druga widoczna.
        assertEquals(listOf("spare1", "seen1", "spare3"), order)
        hold.values.forEach { it.complete(Unit) }
        settle()
        assertEquals(listOf("spare1", "seen1", "spare3", "seen2", "spare2"), order)
        assertFalse(gate.busy)
    }

    @Test fun cancelledDownloadGivesItsPlaceBack() = runBlocking<Unit> {
        val gate = ThumbGate(limit = 1, perHost = 1, spare = 1)
        val never = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { gate.pass(ThumbGate.Ticket("a", true)) { never.await() } }
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { gate.pass(ThumbGate.Ticket("a", true)) { never.await() } }
        waiting.cancel(); waiting.join()
        first.cancel(); first.join()
        var ran = false
        launch(Dispatchers.Default) { gate.pass(ThumbGate.Ticket("a", false)) { ran = true } }.join()
        assertTrue(ran)
        assertFalse(gate.busy)
    }

    @Test fun oneServerCannotTakeAllPlaces() = runBlocking<Unit> {
        val gate = ThumbGate(limit = 3, perHost = 2, spare = 1)
        val started = ArrayList<String>()
        val end = CompletableDeferred<Unit>()
        for (host in listOf("a", "a", "a", "b")) launch(start = CoroutineStart.UNDISPATCHED) { gate.pass(ThumbGate.Ticket(host, true)) { started += host; end.await() } }
        repeat(10) { yield() }
        assertEquals(listOf("a", "a", "b"), started)
        end.complete(Unit)
    }

    @Test fun diskKeepsRecentThumbnailsWithinItsLimit() {
        val dir = folder.newFolder()
        val disk = ThumbDisk(dir, 1000)
        assertNull(disk.get("https://a.example/1.jpg"))
        disk.put("https://a.example/1.jpg", ByteArray(400) { 1 })
        assertArrayEquals(ByteArray(400) { 1 }, disk.get("https://a.example/1.jpg"))
        assertTrue(dir.list()!!.none { "example" in it || it.endsWith(".tmp") })
        disk.put("https://a.example/2.jpg", ByteArray(400) { 2 })
        val now = System.currentTimeMillis()
        dir.listFiles()!!.forEach { if (it.readBytes()[0].toInt() == 1) it.setLastModified(now - 60_000) else it.setLastModified(now - 120_000) }
        disk.put("https://a.example/3.jpg", ByteArray(400) { 3 })
        disk.trim()
        // Najdawniej używana odpadła.
        assertNotNull(disk.get("https://a.example/1.jpg"))
        assertNull(disk.get("https://a.example/2.jpg"))
        disk.trim(now + ThumbDisk.KEEP_MS + 60_000)
        assertEquals(0, dir.list()!!.size)
    }

    @Test fun pageLosesOnlyWhatReadingDoesNotUse() {
        val data = "A".repeat(500)
        val html = "<html><head><style>.a{color:red}</style><script src=\"/wp-includes/a.js\"></script><SCRIPT>if (a<b) document.write('<a href=\"/x\">x</a>');</SCRIPT>" +
            "<script type=\"application/ld+json\">{\"@type\":\"VideoObject\",\"name\":\"A\"}</script></head><body data-x=\"a>b\"><!-- <a href=\"/old\">old</a> -->" +
            "<img src=\"data:image/gif;base64,$data\" data-src=\"/1.jpg\"><img src=\"data:image/gif;base64,R0lG\"><styled-box>x</styled-box><a href=\"/film/1\">Film</a></body></html>"
        assertEquals("<html><head><style></style><script src=\"/wp-includes/a.js\"></script><SCRIPT></SCRIPT>" +
            "<script type=\"application/ld+json\">{\"@type\":\"VideoObject\",\"name\":\"A\"}</script></head><body data-x=\"a>b\">" +
            "<img src=\"data:image/gif;base64,\" data-src=\"/1.jpg\"><img src=\"data:image/gif;base64,R0lG\"><styled-box>x</styled-box><a href=\"/film/1\">Film</a></body></html>", PageSlim.html(html))
    }

    @Test fun cutPageIsStillReadable() {
        assertEquals("", PageSlim.html(""))
        assertEquals("a < b", PageSlim.html("a < b"))
        assertEquals("<p>x</p><script>", PageSlim.html("<p>x</p><script>var a = 1;"))
        assertEquals("<p>x</p>", PageSlim.html("<p>x</p><!-- ucięty"))
        assertEquals("<p>x</p><script src='a", PageSlim.html("<p>x</p><script src='a"))
    }

    @Test fun plainTextIsNormalizedTheSameWay() {
        // Znak spoza ASCII na końcu wymusza dłuższą drogę, a potem znika jako znak przestankowy.
        for (t in listOf("Morning WALK, part 2!", "  --a__b--  ", "", "...", "x", "Don't [HD] 1080p\n"))
            assertEquals(t, VideoSearchMatcher.normalize("$t…"), VideoSearchMatcher.normalize(t))
    }

    private fun film(title: String, sec: Int, source: String, n: Int) =
        SearchResult("https://$source.com/$n", title, "https://$source.com/$n.jpg", sec, source, source, 0.8f)

    @Test fun onlyDecidingThumbnailsAreCompared() {
        val cfg = MergeConfig(enabled = true, criterion = MergeCriterion.NAME)
        val a = film("Morning walk in the city park", 0, "a", 1)
        val near = film("Morning walk in old city streets", 0, "b", 1)
        val other = film("Cooking soup at home", 0, "c", 1)
        val same = film("Morning walk in the city park", 0, "d", 1)
        fun urls(c: MergeConfig, hashes: Map<String, ThumbHash> = emptyMap(), vararg list: SearchResult) = ResultMerger.missingThumbs(list.toList(), c, hashes = hashes).map { it.url }.toSet()
        assertEquals(setOf(a.url, near.url), urls(cfg, emptyMap(), a, near, other))
        // Połączone już po tytule i takie, których miniatury są znane, nie wymagają pobierania.
        assertEquals(emptySet<String>(), urls(cfg, emptyMap(), a, same, other))
        assertEquals(setOf(near.url), urls(cfg, mapOf(a.thumbUrl to ThumbHash(1L, 1L)), a, near))
        assertEquals(emptySet<String>(), urls(cfg.copy(criterion = MergeCriterion.DURATION), emptyMap(), a, near))
        assertEquals(emptySet<String>(), urls(cfg.copy(enabled = false), emptyMap(), a, near))
    }

    @Test fun differentFilmsOfOnePersonStaySeparate() {
        val cfg = MergeConfig(enabled = true, criterion = MergeCriterion.BOTH, titleLevel = 2, queryWords = setOf("acme"))
        fun rows(vararg list: SearchResult) = ResultMerger.group(list.toList(), cfg).size
        val a = film("Acme – Anna Kowalska – Evening Garden Party", 2663, "a", 1)
        // Wspólne są tylko wytwórnia i osoba, a długość podobna, nie ta sama.
        assertEquals(2, rows(a, film("Anna Kowalska – Reading With Anna – Acme", 2700, "b", 1)))
        assertEquals(1, rows(a, film("Anna Kowalska – Evening Garden Party – Acme", 2690, "b", 1)))
        // Tytuł z samej osoby i szukanej wytwórni nie wskazuje jednego filmu.
        assertEquals(2, rows(film("Acme – Anna Kowalska", 0, "a", 1), film("Acme – Anna Kowalska And Jan Nowak – Lake House", 0, "b", 1)))
    }

    @Test fun pageWithOnlyKnownVideosEndsTheSearch() {
        // Te same filmy podał wcześniej dział albo nie ma już linku dalej.
        assertTrue(RepeatedPage.ends(moved = true, proven = false, covered = true, hasNext = true, repeats = 0))
        assertTrue(RepeatedPage.ends(moved = true, proven = false, covered = false, hasNext = false, repeats = 0))
        assertFalse(RepeatedPage.ends(moved = true, proven = true, covered = false, hasNext = true, repeats = 0))
        assertTrue(RepeatedPage.ends(moved = true, proven = true, covered = false, hasNext = true, repeats = 1))
        // Serwer, który pomija numer strony: inny sposób może jeszcze zadziałać, chyba że ten już działał.
        assertFalse(RepeatedPage.ends(moved = false, proven = false, covered = true, hasNext = true, repeats = 0))
        assertTrue(RepeatedPage.ends(moved = false, proven = true, covered = false, hasNext = true, repeats = 0))
    }

    @Test fun singlePageIsRememberedForShortLists() {
        val page = SinglePage(20, 1_000)
        assertTrue(page.covers(11, 2_000))
        assertFalse(page.covers(21, 2_000))
        assertFalse(page.covers(0, 2_000))
        assertFalse(page.covers(11, 2_000 + SinglePage.KEEP_MS))
    }

    private fun titles(rows: List<ResultRow>) = rows.map { row -> row.members.map { it.title }.toSet() }.toSet()

    /** Ta sama strona pokazuje oba tytuły, więc to dwa filmy, choć mają tę samą długość i wspólną wytwórnię albo osobę. */
    @Test fun differentVideosOfOneSiteStayApart() {
        val cfg = MergeConfig(enabled = true, titleLevel = 2, queryWords = ResultMerger.queryWords("wytwornia"))
        for ((x, y) in listOf(
            "Laura Green – She Is No Angel – Wytwornia" to "Anna Wind – Learning With Angel – Wytwornia",
            "Sara Sage – Obedient Student – Wytwornia" to "Sara Sage – Big Problem – Wytwornia"
        )) for (order in listOf(listOf(x to "a", y to "a", x to "b", y to "b"), listOf(x to "a", y to "b", y to "a", x to "b"), listOf(y to "b", x to "a", x to "b", y to "a"))) {
            val rows = ResultMerger.group(order.map { (t, s) -> film(t, 2740, s, if (t == x) 1 else 2) }, cfg)
            assertEquals(setOf(setOf(x), setOf(y)), titles(rows))
        }
    }

    /** Pospolite słowa i ta sama sekunda to za mało; osoba podana w obu tytułach na różnych stronach wystarcza. */
    @Test fun sameLengthNeedsMeaningfulWords() {
        val cfg = MergeConfig(enabled = true, titleLevel = 2, queryWords = ResultMerger.queryWords("kot"))
        val angel = listOf(film("Laura Green Kot And Angel", 900, "a", 1), film("Marta Wind Kot Meets Angel Today", 900, "b", 1))
        assertEquals(2, ResultMerger.group(angel, cfg).size)
        val person = listOf(film("Laura Green – The Garden", 900, "a", 1), film("Kot Laura Green Suburbs Walk", 900, "b", 1))
        assertEquals(1, ResultMerger.group(person, cfg).size)
    }

    /** Wspólne nazwisko i kilka sekund różnicy to dwa filmy tej osoby, a prawie ten sam tytuł nadal łączy. */
    @Test fun sharedNameIsNotTheSameFilm() {
        val cfg = MergeConfig(enabled = true, titleLevel = 2, queryWords = ResultMerger.queryWords("wytwornia"))
        val night = listOf(film("Anna Kowal – Movie Night With Anna – Wytwornia", 2604, "a", 1), film("Anna Kowal – Movie Night with Anna – Wytwornia", 2605, "b", 1))
        assertEquals(2, ResultMerger.group(night + film("Ewa Lis And Anna Kowal – Persuasion PT 3 – Wytwornia", 2608, "c", 1), cfg).size)
        // Przy dłuższej liście wagi słów zależą od ich rzadkości.
        val names = "abcdefghijklmnopqrstuvwxyz".map { "$it$it${it}ora ${it}elt$it" }
        val list = names.mapIndexed { i, who -> film("${who} – Plot${who.takeLast(3)} – Wytwornia", 400 + i * 40, "a", 10 + i) }
        assertEquals(list.size + 2, ResultMerger.group(list + night + film("Ewa Lis And Anna Kowal – Persuasion PT 3 – Wytwornia", 2608, "c", 1), cfg).size)
        assertEquals(1, ResultMerger.group(night + film("Anna Kowal Movie Night Wytwornia", 2608, "c", 1), cfg).size)
        assertEquals(1, ResultMerger.group(listOf(film("Ana Kowal – Obedient Student", 2604, "a", 1), film("Anna Kowal – Obedient Student HD", 2608, "b", 1)), cfg).size)
    }

    @Test fun plainSearchUsesDataFromTheList() {
        val studio = SearchRequest.plain("Wytwornia")
        assertTrue(studio.fieldScore("Nocny spacer", emptyList(), emptyList(), listOf("Wytwornia Studio")) > 0.9f)
        assertEquals(0f, studio.fieldScore("Nocny spacer", listOf("Anna Kowal"), listOf("noc"), listOf("Inna")), 0f)
        assertTrue(studio.fieldScore("Nocny spacer", emptyList(), listOf("Wytwor Nia"), emptyList()) > 0.9f)
        val mixed = SearchRequest.plain("anna spacer")
        assertTrue(mixed.fieldScore("Nocny spacer", listOf("Anna Kowal"), emptyList(), emptyList()) > 0.7f)
        assertEquals(0f, mixed.fieldScore("Nocny bieg", listOf("Anna Kowal"), emptyList(), emptyList()), 0f)
    }

    @Test fun onlyNextLinkProvesTheEnd() {
        assertTrue(LearnedPaging(PagingMode.NEXT).showsNext)
        assertFalse(LearnedPaging(PagingMode.URL).showsNext)
        assertFalse(LearnedPaging(PagingMode.BUTTON).showsNext)
    }

    @Test fun videoInsteadOfThumbnail() {
        fun file(head: String) = head.toByteArray(Charsets.ISO_8859_1).copyOf(64)
        assertTrue(ThumbRoute.isVideo(file("\u0000\u0000\u0000 ftypisom")))
        assertFalse(ThumbRoute.isVideo(file("\u0000\u0000\u0000 ftypavif")))
        assertFalse(ThumbRoute.isVideo(file("\u00FF\u00D8\u00FF\u00E0")))
    }

    /** Miniatura wybrana do porównania rzeczywiście może połączyć parę. */
    @Test fun comparedThumbnailCanMerge() {
        val cfg = MergeConfig(enabled = true, criterion = MergeCriterion.NAME)
        val list = listOf(film("Morning walk in the city park", 0, "a", 1), film("Morning walk in old city streets", 0, "b", 1))
        assertEquals(2, ResultMerger.group(list, cfg).size)
        val hash = ThumbHash(5L, 9L)
        assertEquals(1, ResultMerger.group(list, cfg, hashes = ResultMerger.missingThumbs(list, cfg).associate { it.thumbUrl to hash }).size)
    }
}
