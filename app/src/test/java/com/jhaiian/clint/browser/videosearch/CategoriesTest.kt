package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CategoriesTest {
    private fun request(text: String) = SearchRequest(SearchForm.parse(text))
    private fun chips(vararg c: Pair<PartKind, String>) = c.map { SearchChip(it.first, it.second) }
    private fun proof(r: SearchRequest, categories: List<String> = emptyList(), tags: List<String> = emptyList(), title: String = "Film", people: List<String> = emptyList(), whole: Boolean = false, sections: Set<Int> = emptySet()) =
        r.judge(title, people, tags, sections, false, categories = categories, whole = whole)?.proof
    private fun link(url: String, name: String, count: Int = 0) = CatalogReader.Link(url, name, count)

    // Zapis i kolejność

    @Test fun categorySurvivesHistoryAndKeepsItsKind() {
        val all = chips(PartKind.PERSON to "Anna Nowak", PartKind.TITLE to "spacer", PartKind.CATEGORY to "Nad wodą", PartKind.TAG to "Nad wodą", PartKind.EXCLUDED to "zwiastun")
        val text = SearchChips.form(all, false).toText()
        assertEquals(all.map { it.key }.toSet(), SearchChips.restore(SearchForm.parse(text)).map { it.key }.toSet())
        val only = SearchChips.form(chips(PartKind.CATEGORY to "Nad wodą", PartKind.TAG to "lato"), false)
        assertEquals(SearchMode.CATEGORY, only.mode)
        assertEquals(listOf("Nad wodą") to listOf("lato"), only.categoryNames to only.tagNames)
        assertEquals(SearchMode.CATEGORY, SearchForm.parse(only.toText()).mode)
    }

    @Test fun orderOfChoosingDoesNotMatter() {
        val a = chips(PartKind.CATEGORY to "Koncerty", PartKind.PERSON to "Anna Nowak")
        assertEquals(SearchChips.form(a, false).toText(), SearchChips.form(a.reversed(), false).toText())
        val b = chips(PartKind.CATEGORY to "Koncerty", PartKind.TAG to "lato")
        assertEquals(SearchChips.form(b, false).toText(), SearchChips.form(b.reversed(), false).toText())
    }

    @Test fun oldHistoryStaysTheSame() {
        listOf("spacer po plaży", "aktorka:\"Anna Nowak\" #lato", "tag:\"lato\"", "tytuł:\"spacer\" @\"Dobra Wytwórnia\"").forEach { t ->
            assertTrue(t, SearchForm.parse(t).categoryNames.isEmpty())
            assertEquals(t, SearchForm.parse(t).toText(), SearchForm.parse(SearchForm.parse(t).toText()).toText())
        }
        // Falka w zwykłym tekście to nadal zwykły tekst.
        assertTrue(request("poczta ~jan").categories.isEmpty())
    }

    // Ocena filmu

    @Test fun categoryAndTagWithOneNameAreDifferent() {
        val category = request(SearchChips.form(chips(PartKind.CATEGORY to "Koncerty"), false).toText())
        val tag = request(SearchChips.form(chips(PartKind.TAG to "Koncerty"), false).toText())
        assertEquals(Proof.FIELD, proof(category, categories = listOf("koncerty")))
        assertEquals("tag to nie kategoria", Proof.UNSURE, proof(category, categories = listOf("Inne"), tags = listOf("Koncerty")))
        assertEquals("kategoria to nie tag", Proof.UNSURE, proof(tag, categories = listOf("Koncerty"), tags = listOf("Inne")))
        assertEquals("strona bez kategorii: tag o tej nazwie", Proof.FIELD, proof(category, tags = listOf("Koncerty")))
        assertEquals("słowo z tytułu nie dowodzi kategorii", Proof.UNSURE, proof(category, title = "Koncerty nad morzem"))
        assertEquals("inne kategorie i to wszystkie", Proof.OTHER, proof(category, categories = listOf("Inne"), whole = true))
    }

    @Test fun anyOfTwoCategoriesIsEnoughAndPersonStaysRequired() {
        val two = SearchRequest(SearchChips.form(chips(PartKind.CATEGORY to "Koncerty", PartKind.CATEGORY to "Podróże"), false))
        assertTrue(two.anyTarget)
        assertEquals(Proof.FIELD, proof(two, categories = listOf("Podróże"), whole = true))
        val both = SearchRequest(SearchChips.form(chips(PartKind.PERSON to "Anna Nowak", PartKind.CATEGORY to "Koncerty"), false))
        assertEquals(listOf(Proof.FIELD, Proof.OTHER, Proof.UNSURE), listOf(
            proof(both, listOf("Koncerty"), people = listOf("Anna Nowak")), proof(both, listOf("Koncerty"), people = listOf("Ola Lis")), proof(both, people = listOf("Anna Nowak"))))
        assertTrue("dział dowodzi kategorii", proof(both, people = listOf("Anna Nowak"), sections = setOf(SearchRequest.CATEGORY_AT))!!.confirmed)
    }

    @Test fun categoriesNarrowTheList() {
        fun row(i: Int, categories: List<String>, tags: List<String> = emptyList()) = ResultRow(SearchResult("https://a.example/f/$i", "Film $i", "", 0, "s", "S", 1f, tags = tags, categories = categories))
        val rows = listOf(row(1, listOf("Koncerty")), row(2, listOf("koncerty", "Lato")), row(3, emptyList(), listOf("Koncerty")), row(4, emptyList()))
        assertEquals(listOf(true, true, true, false), rows.map { CategoryIndex.fits(it, listOf("Koncerty")) })
        assertEquals(listOf("koncerty" to 2, "lato" to 1), CategoryIndex.count(rows, emptyList()).map { it.name.lowercase() to it.count })
        assertEquals(listOf("lato"), CategoryIndex.count(rows, listOf("Koncerty")).map { it.name.lowercase() })
    }

    // Spis strony

    @Test fun readsNamesNumbersAndRealAddresses() {
        val html = """<nav><a href="/categories/">Kategorie</a><a href="/tags">Tagi</a><a href="/film/1">Jakiś film</a></nav>
            <a href="/category/12/koncerty/"><img alt="x"><span>Koncerty</span> <em>(1 234)</em></a><a href='/category/7/lata-80/'>Lata 80</a><a href=/category/9/podroze/>Podróże</a> (56)
            <a href="/category/11/lato/">Lato 12K videos</a><a href="/category/11/lato/">Lato</a><a href="https://obca.example/category/x/">Obca</a><a href="/category/30/morze/" title="Wszystkie: morze"><img src="m.jpg" alt="Morze"></a>"""
        val links = CatalogReader.links(html, "https://www.a.example/")
        assertEquals(mapOf(SectionKind.CATEGORY to listOf("https://www.a.example/categories/"), SectionKind.TAG to listOf("https://www.a.example/tags")), CatalogReader.indexes(links))
        assertEquals(setOf(SectionKind.CATEGORY, SectionKind.TAG), CatalogReader.kinds(links))
        val entries = CatalogReader.entries(links, SectionKind.CATEGORY, index = false).associateBy { it.name }
        assertEquals(listOf(1234, 0, 56, 12000), listOf("Koncerty", "Lata 80", "Podróże", "Lato").map { entries.getValue(it).count })
        assertEquals("https://www.a.example/category/12/koncerty/", entries.getValue("Koncerty").url)
        assertEquals(5, entries.size)
        assertEquals(listOf("Koncerty" to 0, "Koncerty" to 12, "Koncerty" to 3400, "Top 10" to 0), listOf("Koncerty", "Koncerty [12]", "3.4k filmy Koncerty", "Top 10").map { CatalogReader.split(it) })
    }

    @Test fun catalogIsKeptWithItsKinds() {
        val c = SiteCatalog(5, mapOf(SectionKind.CATEGORY to listOf(CatalogEntry("Muzyka", "https://a.example/category/muzyka/", 9), CatalogEntry("Jazz", "https://a.example/category/muzyka/jazz/"))), setOf(SectionKind.CATEGORY, SectionKind.PERSON))
        val again = SiteCatalog.parse(c.encode())!!
        assertEquals(c.lists, again.lists)
        assertEquals(c.present, again.present)
        assertEquals(9, again.find(SectionKind.CATEGORY, "MUZYKA")?.count)
        assertEquals(listOf("jazz", "Muzyka"), again.withParents(listOf("jazz")))
        assertTrue(again.has(SectionKind.PERSON))
        assertFalse(again.has(SectionKind.TAG))
        assertTrue(again.fresh(6))
        assertFalse(again.fresh(6 + SiteCatalog.KEEP_MS))
        assertNull(SiteCatalog.parse("{"))
    }

    private fun builder(pages: Map<String, String>, data: Map<String, String> = emptyMap(), render: suspend (String) -> List<CatalogReader.Link>? = { null }) = CatalogBuilder(
        { url -> pages[url]?.let { CatalogBuilder.Page(200, url, it) } ?: CatalogBuilder.Page(404, url, "") }, { data[it].orEmpty() }, render, {}, 0L)

    private fun a(url: String, name: String) = "<a href=\"$url\">$name</a>"
    private val menu = (1..12).joinToString("") { a("/film/$it", "Film numer $it") }

    @Test fun buildsTheListFromSeveralPages() = runBlocking {
        val site = "https://a.example"
        fun part(from: Int) = (from until from + 6).joinToString("") { a("/category/$it/dzial-${'a' + it}/", "Dział ${'a' + it} (${it + 1})") }
        val c = builder(mapOf("$site/" to menu + a("/categories/", "Kategorie") + a("/models/", "Modelki"), "$site/categories/" to part(0) + a("/categories/2/", "2"), "$site/categories/2/" to part(6) + a("/categories/2/", "2")))
            .build("$site/?s={q}")!!
        assertEquals(12, c.entries(SectionKind.CATEGORY).size)
        assertEquals("od największej", 12, c.entries(SectionKind.CATEGORY).first().count)
        assertTrue("dział aktorek jest, choć spisu nie odczytano", c.has(SectionKind.PERSON))
        assertFalse(c.has(SectionKind.TAG))
    }

    @Test fun readsWordPressAndUsesTheTabForScriptedPages() = runBlocking {
        val site = "https://a.example"
        val home = "<html><head><link rel='https://api.w.org/' href='$site/wp-json/' /></head>$menu</html>"
        val terms = (1..6).joinToString(",", "[", "]") { """{"name":"Kat $it &amp; co","count":$it,"link":"$site/kat/$it/"}""" }
        val api = "$site/wp-json/wp/v2/"
        val c = builder(mapOf("$site/" to home), mapOf(api + "taxonomies" to """{"category":{"rest_base":"categories"},"post_format":{"rest_base":"formats"}}""",
            api + "categories?per_page=100&page=1&orderby=count&order=desc&hide_empty=true&_fields=name,count,link" to terms)).build("$site/?s={q}")!!
        assertEquals("Kat 6 & co" to "$site/kat/6/", c.entries(SectionKind.CATEGORY).first().let { it.name to it.url })
        assertEquals(setOf(SectionKind.CATEGORY), c.present)
        val scripted = builder(mapOf("$site/" to "<div id=app></div>"), render = { url -> if (url == "$site/") (1..12).map { link("$site/category/k$it/", "Kategoria ${'a' + it}") } else null }).build("$site/?s={q}")!!
        assertEquals(12, scripted.entries(SectionKind.CATEGORY).size)
        assertNull("strona bez odpowiedzi nic nie mówi", builder(emptyMap()).build("$site/?s={q}"))
    }

    // Karta możliwości

    @Test fun kindsFollowWhatTheSiteHas() {
        val now = 1_800_000_000_000L
        val catalog = SiteCatalog(now, mapOf(SectionKind.CATEGORY to listOf(CatalogEntry("Koncerty", "https://a.example/category/k/", 3))), setOf(SectionKind.CATEGORY, SectionKind.TAG))
        fun card(c: SiteCatalog?, fields: SiteFields = SiteFields(), forced: Map<SectionKind, Boolean> = emptyMap()) = SectionKind.entries.associateWith { SiteAbilities.of(it, c, false, fields, now, forced[it]) }
        val checked = card(catalog, SiteFields(now, emptySet(), setOf(FilmField.PEOPLE)))
        assertEquals(listOf(PartKind.PERSON, PartKind.TITLE, PartKind.TAG, PartKind.CATEGORY), KindRules.visible(listOf(checked), started = false))
        val noPeople = card(catalog, SiteFields(now, emptySet(), emptySet()))
        assertEquals(KindAbility(Ability.NO, Ability.NO), noPeople.getValue(SectionKind.PERSON))
        assertFalse(PartKind.PERSON in KindRules.visible(listOf(noPeople), started = false))
        assertFalse("aktorki tylko przy filmach: dopiero po wybraniu czegoś innego", checked.getValue(SectionKind.PERSON) == noPeople.getValue(SectionKind.PERSON))
        assertEquals("nic nie wiadomo: wszystko widać", PartKind.FILTERS, KindRules.visible(listOf(card(null)), started = false))
        assertTrue(KindRules.unchecked(PartKind.CATEGORY, listOf(card(null))))
        assertFalse(KindRules.unchecked(PartKind.CATEGORY, listOf(checked)))
        assertFalse(PartKind.CATEGORY in KindRules.visible(listOf(card(catalog, forced = mapOf(SectionKind.CATEGORY to false))), started = true))
        assertTrue("wystarczy jedna strona", PartKind.PERSON in KindRules.visible(listOf(noPeople, card(catalog, forced = mapOf(SectionKind.PERSON to true))), started = false))
        val saved = mapOf(SectionKind.PERSON to true, SectionKind.CATEGORY to false)
        assertEquals(saved, SiteAbilities.parseForced(SiteAbilities.encodeForced(saved)))
    }

    @Test fun unsupportedChipIsSkippedButNotLost() {
        val now = 1_800_000_000_000L
        val cards = listOf(SectionKind.entries.associateWith { SiteAbilities.of(it, SiteCatalog(now, emptyMap(), setOf(SectionKind.TAG, SectionKind.PERSON)), false, SiteFields(now, emptySet(), setOf(FilmField.TAGS, FilmField.PEOPLE)), now) })
        val all = chips(PartKind.PERSON to "Anna Nowak", PartKind.CATEGORY to "Koncerty", PartKind.EXCLUDED to "zwiastun")
        assertEquals(listOf(PartKind.PERSON, PartKind.EXCLUDED), KindRules.usable(all, cards).map { it.kind })
        assertEquals("bez innej etykiety zostaje, żeby było czego szukać", chips(PartKind.CATEGORY to "Koncerty"), KindRules.usable(chips(PartKind.CATEGORY to "Koncerty"), cards))
        assertEquals(all, KindRules.usable(all, emptyList()))
    }

    @Test fun listedNamesStartWithTheTypedOnes() {
        val one = SiteCatalog(1, mapOf(SectionKind.CATEGORY to listOf(CatalogEntry("Muzyka na żywo", "u1", 5), CatalogEntry("Żywioły", "u2", 3), CatalogEntry("Lato", "u3", 9))), emptySet())
        val two = SiteCatalog(1, mapOf(SectionKind.CATEGORY to listOf(CatalogEntry("lato", "v1", 100))), emptySet())
        assertEquals(listOf("Żywioły", "Muzyka na żywo"), KindRules.listed(listOf(one), SectionKind.CATEGORY, "zyw", emptySet(), 10).map { it.name })
        assertEquals(listOf("Lato" to 109, "Muzyka na żywo" to 5), KindRules.listed(listOf(one, two), SectionKind.CATEGORY, "", setOf(TagIndex.key("Żywioły")), 10).map { it.name to it.count })
    }

    // Dane filmów i adresy

    @Test fun filmPageGivesCategoriesApartFromTags() {
        val html = "<html><head><title>Spacer nad rzeką</title></head><body><h1>Spacer nad rzeką</h1><div><a href=\"/category/12/koncerty/\" rel=\"tag\">Koncerty</a> <a href=\"/tag/lato/\" rel=\"tag\">lato</a></div></body></html>"
        val info = FilmReader.read(html, "Spacer nad rzeką")!!
        assertEquals(listOf("Koncerty") to listOf("lato"), info.categories.names to info.tags.names)
        val file = File.createTempFile("films", ".txt").apply { delete() }
        val film = SearchResult("https://a.example/video/spacer-1", "Spacer nad rzeką", "", 0, "s", "S", 1f, proof = Proof.UNSURE)
        FilmStore(file).apply { FilmFiller.save(this, film, FilmReader.read(html, film.title)); save() }
        val labels = FilmStore(file).apply { load() }.labels(film, emptyList())
        assertEquals("po ponownym wczytaniu z dysku", listOf("Koncerty") to listOf("lato"), labels.categories to labels.tags)
    }

    @Test fun oldSavedFilmsAreReadAgainForCategories() {
        val file = File.createTempFile("films", ".txt").apply { delete() }
        val film = SearchResult("https://a.example/video/spacer-1", "Spacer nad rzeką", "", 0, "s", "S", 1f, proof = Proof.UNSURE)
        val html = "<html><head><title>Spacer nad rzeką</title></head><body><h1>Spacer nad rzeką</h1><a href=\"/tag/lato/\" rel=\"tag\">lato</a></body></html>"
        FilmStore(file).apply { FilmFiller.save(this, film, FilmReader.read(html, film.title)); save() }
        // Zapis sprzed kategorii: wiersz „i” z wytwórniami, kanałami i opisem, bez ostatniej kolumny.
        file.writeText(file.readLines().joinToString("\n") { l -> if (l.startsWith("j\t")) "i" + l.split('\t').take(5).joinToString("\t").drop(1) + "\t0;\t\tOpis filmu\t\t" else l })
        val store = FilmStore(file).apply { load() }
        assertTrue("stare dane dalej służą", store.known(film, setOf(FilmField.TAGS)))
        assertFalse(store.known(film, setOf(FilmField.CATEGORIES)))
    }

    @Test fun siteFilterAddresses() {
        assertEquals("https://a.example/actors/anna/?category_name=koncerty&tag=lato", ExtraLists.wordPressFilter("https://a.example/actors/anna/", listOf("koncerty"), listOf("lato")))
        assertEquals("https://a.example/?s=anna&tag=lato,na-zywo".replace(",", ","), ExtraLists.wordPressFilter("https://a.example/?s=anna", emptyList(), listOf("lato", "na-zywo")))
        assertNull(ExtraLists.wordPressFilter("https://a.example/", emptyList(), emptyList()))
        assertEquals("nad-woda", ExtraLists.slug("https://a.example/category/x/nad-woda/", "Nad wodą"))
        assertEquals("nad-woda", ExtraLists.slug(null, "Nad wodą"))
    }

    @Test fun sectionsOfTagsAndCategoriesAreTwins() {
        val url = "https://a.example/category/{name}/"
        assertEquals(0, SectionPatterns.rank("https://a.example/category/koncerty/", SectionKind.CATEGORY))
        assertTrue(SectionPatterns.rank("https://a.example/category/koncerty/", SectionKind.TAG) > 0)
        assertTrue(SectionPatterns.borrowed(url, SectionKind.TAG))
        assertFalse(SectionPatterns.borrowed(url, SectionKind.CATEGORY))
        assertEquals(SectionKind.CATEGORY, SectionPatterns.kindOf("gatunki"))
    }
}
