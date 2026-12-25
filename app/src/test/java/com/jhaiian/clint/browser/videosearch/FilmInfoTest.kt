package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FilmInfoTest {
    private val title = "Spacer nad jeziorem"
    private val now = System.currentTimeMillis()
    private fun read(body: String, head: String = "", pick: String = "") = FilmReader.read("<html><head><title>$title - Filmy</title>$head</head><body>$body</body></html>", title, "Filmy", "filmy.example", pick)!!
    private fun ld(json: String) = "<script type=\"application/ld+json\">{\"@type\":\"VideoObject\",\"name\":\"$title\",$json}</script>"
    private fun film(i: Int, source: String = "s", proof: Proof = Proof.NONE, people: List<String> = emptyList(), tags: List<String> = emptyList(), title: String = "Film $i") =
        SearchResult("https://strona.example/film/$i", title, "", 0, source, source, 0.5f, people = people, tags = tags, proof = proof)
    private fun request(text: String) = SearchRequest(SearchForm.parse(text))

    @Test fun readsEverythingAtOnce() {
        val i = read("<a href=\"/models/ola-lis/\">Ola Lis (12)</a><a href=\"/studios/z-menu/\">Z Menu</a><a href=\"/tags/jezioro\">Jezioro</a><a href=\"/tags/dobra\">Dobra Wytwórnia</a><a href=\"/channels/kanal\">Kanał</a>",
            ld("\"actor\":[{\"@type\":\"Person\",\"name\":\"Jan Nowak\"}],\"productionCompany\":{\"@type\":\"Organization\",\"name\":\"Dobra Wytwórnia\"},\"publisher\":{\"@type\":\"Organization\",\"name\":\"Ktoś Inny\"},\"description\":\"Długi spacer brzegiem wody. Potem ognisko.\",\"duration\":\"PT10M\""))
        assertEquals(PageTags(listOf("Jan Nowak", "Ola Lis"), 1), i.people)
        assertEquals(PageTags(listOf("Dobra Wytwórnia", "Z Menu"), 1), i.studios)
        assertEquals(listOf("Jezioro"), i.tags.names)
        assertEquals(listOf("Kanał"), i.channels)
        assertEquals("Długi spacer brzegiem wody.\nPotem ognisko.", i.description)
        assertEquals(600, i.duration)
        assertNull(FilmReader.read("<title>Zaloguj się</title>", title, "Filmy", "filmy.example"))
    }

    @Test fun labelledRowsNameTheStudio() {
        listOf("<div><b>Studio:</b> <a href=\"/x/1\">Dobra Wytwórnia</a></div>", "<li><span>Wytwórnia</span>: Dobra Wytwórnia</li>", "<p>Network: <span><a href='/n'>Dobra Wytwórnia</a></span></p>", "<tr><td>Label:</td><td>Dobra Wytwórnia</td></tr>").forEach {
            assertEquals(it, listOf("Dobra Wytwórnia"), read(it).studios.certain)
        }
        // Nazwa samej strony ani długi tekst nie są wytwórnią.
        assertTrue(read("<p>Studio: Filmy</p><p>Producer: filmy.example</p>").studios.names.isEmpty())
        assertTrue(read("<p>Studio: to bardzo długi tekst, który opisuje zupełnie coś innego niż nazwę</p>").studios.names.isEmpty())
    }

    @Test fun channelsNeedEvidence() {
        val body = "<a href=\"/channels/dobra/\">Dobra Wytwórnia</a>"
        assertFalse(read(body).channelsAreStudios)
        assertTrue(read("$body<p>Studio: DobraWytwornia</p>").channelsAreStudios)
        val store = FilmStore(File.createTempFile("films", ".txt"))
        store.put("s", film(1).url, read(body), now)
        assertTrue(store.labels(film(1), emptyList(), false).studios.isEmpty())
        assertEquals(listOf("Dobra Wytwórnia"), store.labels(film(1), emptyList(), true).studios)
    }

    @Test fun descriptionSources() {
        val text = "Jan Nowak idzie brzegiem wody"
        assertEquals(text, read("<div class=\"video-description\"><p>$text</p><script>var x = 1;</script></div><p>stopka strony</p>").description)
        assertEquals("$text i wraca", read("<div id=\"opis\"><div>$text</div> <div>i wraca</div></div><div>dalej</div>").description.replace('\n', ' '))
        assertEquals(text, read("", "<meta property=\"og:description\" content=\"$title - $text. https://filmy.example/x\">").description.trimEnd('.'))
        assertEquals("Wskazany tekst o wodzie", read("<div class=\"a b-1 c\">Wskazany tekst o wodzie</div>", "<meta name=\"description\" content=\"$text\">", pick = "div.a.b-1").description)
        assertEquals("", read("<div class=\"description\">woda, lato, las, plaża, słońce, rejs, łódka</div>").description)
        assertEquals("", read("<div class=\"description\">$title</div>").description)
        val long = read("<div class=\"description\">${"Bardzo długie słowa o wodzie ".repeat(60)}</div>").description
        assertTrue(long.length in 1400..1500 && long.endsWith("…"))
    }

    @Test fun labelledRowAndLongerSourceWin() {
        val text = "Jan Nowak idzie brzegiem wody"
        assertEquals("$text i hamuje. Potem wraca", read("<div class=\"item\">Description: <em>$text i hamuje.<br>Potem wraca</em></div><div class=\"item\">Tags: <a href=\"/tags/woda/\">woda</a></div>", "<meta property=\"og:description\" content=\"Oglądaj najlepsze filmy w sieci\">").description.replace('\n', ' '))
        assertEquals("$text i hamuje rower", read("<div class=\"video-description\">$text i hamuje rower</div>", "<script type=\"application/ld+json\">{\"@type\":\"VideoObject\",\"name\":\"$title\",\"description\":\"$text i ham...\"}</script>").description)
        // Inny tekst nie zastępuje opisu tylko dlatego, że jest dłuższy.
        assertEquals(text, read("<div class=\"video-description\">$text</div>", "<meta property=\"og:description\" content=\"Oglądaj najlepsze filmy w sieci, codziennie nowe nagrania\">").description)
        assertEquals(mapOf("row" to text.length, "og" to 0), FilmReader.descriptionSources("<html><head><meta property=\"og:description\" content=\"\"></head><div><b>Opis</b>: $text</div>", title, emptyList(), ""))
    }

    @Test fun repeatedSentencesAreAds() {
        val ad = "Oglądaj najlepsze filmy za darmo"
        val pages = (1..4).map { "Film $it opowiada o wodzie.\n$ad" } + ad
        val common = Descriptions.common(pages, 4)
        assertEquals("Film 1 opowiada o wodzie.", Descriptions.finish(pages[0], common))
        assertEquals("", Descriptions.finish(ad, common))
        assertTrue(Descriptions.common(pages.take(3), 4).isEmpty())
    }

    @Test fun siteMenuIsNotFilmData() {
        val file = File.createTempFile("films", ".txt").apply { delete() }
        val store = FilmStore(file)
        val menu = (1..30).map { "menu $it" }
        fun info(i: Int, vararg more: String) = FilmInfo(PageTags(listOf("tag$i") + more + menu, 1), PageTags(listOf("Osoba $i", "Gwiazda Menu"), 1), PageTags(listOf("Studio Własne $i", "Menu Studio"), 1), listOf("Kanał"), "Opis filmu numer $i\nReklama strony tutaj")
        fun labels(i: Int, tags: List<String> = emptyList(), s: FilmStore = store, source: String = "s") = s.labels(film(i, source, tags = tags), emptyList(), false)
        (1..3).forEach { store.put("s", film(it).url, info(it), now) }
        // Za mało filmów, żeby poznać menu: z długiej listy zostają tylko pewne tagi, a słabe nazwy nikogo nie wykluczają.
        assertEquals(listOf("tag1"), labels(1).tags)
        assertFalse(labels(1).settled)
        store.put("s", film(4).url, info(4, "wspólny"), now)
        val l = labels(4)
        assertEquals(listOf("tag4", "wspólny"), l.tags)
        assertEquals(listOf("Osoba 4"), l.people)
        assertEquals(listOf("Studio Własne 4"), l.studios)
        assertEquals("Opis filmu numer 4", l.description)
        assertTrue(l.settled)
        assertEquals(listOf("z listy", "tag1"), labels(1, listOf("z listy", "Menu 3")).tags)
        assertEquals(setOf(FilmField.TAGS, FilmField.PEOPLE, FilmField.STUDIOS, FilmField.DESCRIPTION), store.seen("s").first)
        // Pewny tag zostaje, nawet gdy mają go wszystkie filmy.
        (6..10).forEach { store.put("p", film(it).url, FilmInfo(PageTags(listOf("koncert"), 1)), now) }
        assertEquals(listOf("koncert"), labels(6, source = "p").tags)
        store.save()
        val again = FilmStore(file).apply { load() }
        assertEquals(l, labels(4, s = again))
        assertTrue(again.known(film(4), setOf(FilmField.STUDIOS)))
        again.clear()
        assertFalse(again.known(film(4), setOf(FilmField.TAGS)) || file.exists())
    }

    @Test fun searchedNameIsNotMenu() {
        val store = FilmStore(File.createTempFile("films", ".txt"))
        // Wszystkie filmy na liście są tej samej osoby, bo właśnie jej szukano.
        (1..6).forEach { store.put("s", film(it).url, FilmInfo(people = PageTags(listOf("Jan Nowak"), 0)), now) }
        assertEquals(listOf("Jan Nowak"), store.labels(film(1), listOf("jan nowak"), false).people)
        assertTrue(store.labels(film(1), emptyList(), false).people.isEmpty())
    }

    @Test fun oldTagFileStillWorks() {
        val file = File.createTempFile("films", ".txt").apply { delete() }
        val old = File.createTempFile("tags", ".txt")
        val writer = FilmStore(file).apply { put("s", film(1).url, FilmInfo(), now); save() }
        assertTrue(writer.known(film(1), setOf(FilmField.TAGS)))
        val key = file.readLines()[1].split('\t')[1]
        file.delete()
        old.writeText("s\ts\tkoncert\tlato\nf\t$key\t$now\t2\t0,1\nzły wiersz\n")
        val store = FilmStore(file, old).apply { load() }
        assertEquals(listOf("koncert", "lato"), store.labels(film(1), emptyList(), false).tags)
        // Tagi są znane, ale po wytwórnię trzeba film otworzyć.
        assertTrue(store.known(film(1), setOf(FilmField.TAGS)))
        assertFalse(store.known(film(1), setOf(FilmField.TAGS, FilmField.STUDIOS)))
        store.put("s", film(2).url, FilmInfo(PageTags(listOf("nowy"), 1)), now)
        store.save()
        assertFalse(old.exists())
        val again = FilmStore(file, old).apply { load() }
        assertEquals(listOf("koncert", "lato"), again.labels(film(1), emptyList(), false).tags)
        assertFalse(again.known(film(1), setOf(FilmField.STUDIOS)))
    }

    @Test fun savingBeforeLoadingKeepsTheFile() {
        val file = File.createTempFile("films", ".txt").apply { delete() }
        FilmStore(file).apply { put("s", film(1).url, FilmInfo(PageTags(listOf("a1"), 1)), now); save() }
        FilmStore(file).apply { put("s", film(2).url, FilmInfo(PageTags(listOf("b2"), 1)), now); save() }
        val store = FilmStore(file).apply { load() }
        assertEquals(listOf("a1") to listOf("b2"), store.labels(film(1), emptyList(), false).tags to store.labels(film(2), emptyList(), false).tags)
    }

    @Test fun filmPageChangesTheVerdict() {
        val q = request("aktorka:\"Jan Nowak\" rejs #lato")
        fun labels(people: List<String> = emptyList(), tags: List<String> = emptyList(), description: String = "", settled: Boolean = true) = FilmLabels(tags, people, emptyList(), description, settled)
        fun after(r: SearchResult, l: FilmLabels) = FilmJudge.apply(r, l, q).proof
        val unsure = film(1, proof = Proof.UNSURE, title = "Rejs")
        assertEquals(Proof.FIELD, after(unsure, labels(listOf("Jan Nowak"), listOf("lato"))))
        assertEquals(Proof.OTHER, after(unsure, labels(listOf("Ola Lis"), listOf("lato"))))
        assertEquals(Proof.UNSURE, after(unsure, labels(listOf("Ola Lis"), listOf("lato"), settled = false)))
        assertEquals(Proof.DESCRIPTION, after(unsure, labels(description = "Jan Nowak spędza lato na wodzie")))
        // Dział osoby jest dowodem także później, gdy strona filmu potwierdzi resztę.
        assertEquals(Proof.SECTION, after(unsure.copy(sections = setOf(0)), labels(tags = listOf("lato"))))
        // Słowa tylko w opisie: film przechodzi z „bez szukanych słów” do potwierdzonych.
        assertEquals(Proof.DESCRIPTION, after(film(1, proof = Proof.NO_WORDS, people = listOf("Jan Nowak"), tags = listOf("lato")), labels(listOf("Jan Nowak"), listOf("lato"), "Nocny rejs po jeziorze")))
        assertEquals(Proof.FIELD, after(film(1, proof = Proof.FIELD), labels(listOf("Ola Lis"))))
        val plain = film(1, title = "Nocny wyjazd")
        assertEquals(0.8f, FilmJudge.apply(plain, labels(description = "Długi rejs"), request("nocny rejs")).score, 0.001f)
        assertEquals(0.5f, FilmJudge.apply(plain, labels(description = "Długi spacer"), request("nocny rejs")).score, 0.001f)
    }

    @Test fun opensOnlyUsefulPages() {
        val group = ResultRow(film(1, "a"), listOf(film(1, "b")))
        val list = listOf(ResultRow(film(9, "a", tags = listOf("x"))), group, ResultRow(film(2, "a")), ResultRow(film(3, "a")), ResultRow(film(4, "c")))
        fun pick(rows: List<ResultRow>, q: String, per: Int, total: Int, skip: Set<String> = emptySet(), useful: (SearchResult, Set<FilmField>) -> Boolean = { _, _ -> true }) =
            FilmQueue.missing(rows, request(q), skip, per, total, useful = useful).map { it.sourceId + it.title.last() }
        assertEquals(listOf("a1", "a2", "c4"), pick(list, "x", 2, 10))
        assertEquals(listOf("a1"), pick(list, "x", 2, 1))
        assertEquals(listOf("b1", "c4"), pick(list, "x", 5, 10, setOf("a")))
        assertEquals(listOf("b1", "a2", "a3", "c4"), pick(list, "x", 5, 10) { r, _ -> r.sourceId != "a" || r.title != "Film 1" })
        val tagged = listOf("t")
        val judged = listOf(film(1, proof = Proof.FIELD), film(2, proof = Proof.OTHER), film(3, proof = Proof.UNSURE, tags = tagged), film(4, proof = Proof.NO_WORDS, tags = tagged), film(5, proof = Proof.FIELD, tags = tagged)).map { ResultRow(it) }
        // Najpierw te, których ocena może się zmienić; pewne z tagami i niepasujące zostają zamknięte.
        assertEquals(listOf("s3", "s4", "s1"), pick(judged, "aktorka:\"Jan Nowak\" rejs", 9, 9))
        // „Wczytane X z Y”: cała lista bez niepasujących i bez pominiętych stron.
        assertEquals(listOf(5, 2, 4), listOf(FilmQueue.total(list, emptySet()), FilmQueue.total(list, setOf("a")), FilmQueue.total(judged, emptySet())))
        assertEquals(setOf(FilmField.STUDIOS, FilmField.DESCRIPTION), FilmQueue.needs(judged[2], request("wytwórnia:Inna")))
    }

    @Test fun threeFilmsShowTheMenu() {
        fun info(i: Int) = FilmInfo(PageTags(listOf("menu", "tag$i"), 0), PageTags.NONE, PageTags(listOf("Stałe", "Własne$i"), 0), emptyList(), if (i == 1) "Zawsze to samo zdanie" else "Zawsze to samo zdanie\nOpis filmu numer $i", 60 * i)
        val f = FilmFacts(listOf(info(0), info(1), info(2)))
        assertEquals(listOf(listOf("tag0"), listOf("tag1"), listOf("tag2")), f.names(SectionKind.TAG))
        assertEquals(listOf(3, 0, 2, 2), listOf(f.count(SectionKind.STUDIO), f.count(SectionKind.PERSON), f.descriptions, f.durations))
        assertEquals(setOf(FilmField.TAGS, FilmField.STUDIOS, FilmField.DESCRIPTION), f.fields)
    }

    @Test fun missingFieldsExpire() {
        val day = 24 * 3_600_000L
        val f = SiteFields(now, setOf(FilmField.TAGS), setOf(FilmField.TAGS, FilmField.PEOPLE), true)
        assertEquals(f, SiteFields.parse(f.encode()))
        assertTrue(f.lacks(FilmField.STUDIOS, now + 29 * day))
        assertFalse(f.lacks(FilmField.STUDIOS, now + 31 * day) || f.lacks(FilmField.TAGS, now))
        assertFalse(SiteFields.parse("").lacks(FilmField.TAGS, now))
    }
}
