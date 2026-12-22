package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPartsTest {
    private val p = PartKind.PERSON
    private val t = PartKind.TITLE
    private val g = PartKind.TAG
    private val x = PartKind.EXCLUDED
    private val all = setOf(p, t, g)

    /** Zapis podziału, np. „P:Jan Nowak T:film”; każdy fragment musi leżeć w swoim miejscu tekstu. */
    private fun show(text: String, filters: Set<PartKind> = all, pins: Map<String, PartKind> = emptyMap(), known: KnownNames = KnownNames()): String {
        val parts = SearchSplitter.split(text, filters, pins, known)
        parts.zipWithNext { a, b -> assertTrue("$text: nakładanie", a.end <= b.start) }
        parts.forEach { assertEquals(VideoSearchMatcher.normalize(it.name), VideoSearchMatcher.normalize(text.substring(it.start, it.end))) }
        return parts.joinToString(" ") { "${when (it.kind) { p -> "P"; t -> "T"; g -> "G"; else -> "X" }}:${it.name}" }
    }

    private fun form(text: String, filters: Set<PartKind> = all, pins: Map<String, PartKind> = emptyMap(), any: Boolean = false) =
        SearchSplitter.form(text, filters, SearchSplitter.split(text, filters, pins), any)

    @Test fun firstTwoUnknownWordsAreThePerson() {
        assertEquals("P:Krzysztof Krawczyk T:brązowo T:niebiesko", show("Krzysztof Krawczyk brązowo niebiesko"))
        assertEquals("P:Krzysztof", show("Krzysztof"))
        assertEquals("P:Krzysztof Krawczyk T:koncert G:lata80 X:wywiad", show("Krzysztof Krawczyk koncert #lata80 -wywiad"))
        assertEquals("G:lata80 P:Krzysztof Krawczyk", show("#lata80 Krzysztof Krawczyk"))
        assertEquals("P:Anna Maria Jopek T:koncert", show("Anna Maria Jopek, koncert"))
        assertEquals("P:Anna Maria Jopek", show("Anna Maria Jopek,"))
        assertEquals("P:Shakira T:koncert", show("\"Shakira\" koncert"))
        assertEquals("P:Jan Nowak G:na żywo", show("Jan Nowak #\"na żywo\""))
    }

    @Test fun onlyEnabledKindsAreUsed() {
        assertEquals("", show("Krzysztof Krawczyk #x", emptySet()))
        assertEquals("T:Krzysztof T:Krawczyk", show("Krzysztof Krawczyk", setOf(t)))
        assertEquals("P:Anna Maria Jopek", show("Anna Maria Jopek", setOf(p)))
        assertEquals("P:Jan Nowak P:Anna Kowalska", show("Jan Nowak, Anna Kowalska", setOf(p)))
        assertEquals("G:koncert G:pop", show("koncert pop", setOf(g)))
        assertEquals("G:na żywo G:pop", show("na żywo, pop", setOf(g)))
        assertEquals("P:Jan Nowak G:koncert", show("Jan Nowak koncert", setOf(p, g)))
        assertEquals("T:kot T:płot", show("kot płot", setOf(t, g)))
    }

    @Test fun knownNamesWinOverTheGuess() {
        val known = KnownNames().plus(listOf("Krzysztof Krawczyk", "Anna Maria Jopek", "Anna"), listOf("na żywo", "pop"))
        assertEquals("T:parostatek P:krzysztof krawczyk", show("parostatek krzysztof krawczyk", known = known))
        assertEquals("P:Anna Maria Jopek T:upojenie G:pop G:na żywo", show("Anna Maria Jopek upojenie pop na zywo".replace("zywo", "żywo"), known = known))
        // Samo znane imię nie może odciąć nazwiska.
        assertEquals("P:Anna Kowalska T:film", show("Anna Kowalska film", known = known))
        assertEquals("P:Shakira T:koncert", show("Shakira koncert", known = known.withFix("shakira", p)))
        assertEquals("T:na T:żywo", show("na żywo", setOf(t), known = known))
    }

    @Test fun tapsFixTheSplit() {
        var pins = SearchSplitter.repin(emptyMap(), "Shakira koncert", t)
        assertEquals("T:Shakira T:koncert T:pop", show("Shakira koncert pop", pins = pins))
        pins = SearchSplitter.repin(pins, "Shakira", p)
        assertEquals("P:Shakira T:koncert T:pop", show("Shakira koncert pop", pins = pins))
        pins = SearchSplitter.repin(pins, "pop", g)
        assertEquals("P:Shakira T:koncert G:pop", show("Shakira koncert pop", pins = pins))
        // Trzecie słowo nazwiska poprawione dotknięciem dołącza do zgadniętych dwóch.
        assertEquals("P:Anna Maria Jopek T:koncert", show("Anna Maria Jopek koncert", pins = SearchSplitter.repin(emptyMap(), "Jopek", p)))
        // Cała nazwa złożona z powrotem z osobnych słów.
        val back = SearchSplitter.repin(SearchSplitter.repin(SearchSplitter.repin(emptyMap(), "Jan Nowak", t), "Jan", p), "Nowak", p)
        assertEquals("P:Jan Nowak", show("Jan Nowak", pins = back))
        assertEquals(listOf(t, g, p), listOf(p, t, g).map { SearchSplitter.nextKind(it, all) })
        assertEquals(p, SearchSplitter.nextKind(p, setOf(p)))
        assertEquals(g, SearchSplitter.nextKind(p, setOf(p, g)))
    }

    @Test fun buildsTheSearchFromParts() {
        assertEquals(SearchForm(SearchMode.PERSON, "Krzysztof Krawczyk", "brązowo niebiesko #lata80 -wywiad"), form("Krzysztof Krawczyk brązowo niebiesko #lata80 -wywiad"))
        assertEquals(SearchForm(SearchMode.TITLE, "kot płot -pies", "#\"na żywo\""), form("kot płot #\"na żywo\" -pies", setOf(t, g)))
        assertEquals(SearchForm(SearchMode.TAG, "koncert, pop", "-pies"), form("koncert pop -pies", setOf(g)))
        assertEquals(SearchForm(SearchMode.ALL, "kot #pies"), form("kot #pies", emptySet()))
        assertEquals(SearchForm(SearchMode.PERSON, "Jan Nowak, Anna Kowalska", "", true), form("Jan Nowak, Anna Kowalska", setOf(p), any = true))
        assertTrue(SearchRequest(form("-pies")).isEmpty)
        assertTrue(SearchRequest(form(" , ")).isEmpty)
    }

    @Test fun historyRestoresTheSameSplit() {
        val texts = listOf(
            SearchForm(SearchMode.PERSON, "Krzysztof Krawczyk", "brązowo niebiesko #lata80 #\"na żywo\" -wywiad"), SearchForm(SearchMode.PERSON, "Anna Maria Jopek", "koncert"),
            SearchForm(SearchMode.PERSON, "Shakira", "\"na żywo\" pop"), SearchForm(SearchMode.PERSON, "Jan Nowak, Anna Kowalska", "film", true), SearchForm(SearchMode.TITLE, "kot płot", "#pop"),
            SearchForm(SearchMode.TAG, "na żywo, pop"), SearchForm(SearchMode.TAG, "na żywo", "-pies"), SearchForm(SearchMode.ALL, "zwykły tekst")
        )
        texts.forEach { f ->
            assertEquals(f, SearchForm.parse(f.toText()))
            val r = SearchSplitter.restore(f)
            assertEquals(f, SearchSplitter.form(r.text, r.filters, SearchSplitter.split(r.text, r.filters, r.pins), f.any))
            if (f.mode != SearchMode.ALL) assertEquals(f, SearchSplitter.form(r.text, all, SearchSplitter.split(r.text, all, r.pins), f.any))
        }
    }

    @Test fun suggestsNamesAtTheCursor() {
        val known = KnownNames().plus(listOf("Krzysztof Krawczyk", "Krzysztof Nowak", "Anna Kowalska"), listOf("koncert"))
        fun hint(text: String, filters: Set<PartKind> = all) = SearchSplitter.hints(text, text.length, filters, known)
        assertEquals(listOf(p to "Krzysztof Krawczyk"), hint("krzysztof kr")!!.second)
        assertEquals(0 until 12, hint("krzysztof kr")!!.first)
        assertEquals(listOf(p to "Anna Kowalska"), hint("film kowal")!!.second)
        assertEquals(5 until 10, hint("film kowal")!!.first)
        assertEquals(listOf(g to "koncert"), hint("Anna Kowalska #ko")!!.second)
        assertNull(hint("Krzysztof Krawczyk"))
        assertNull(hint("krzysztof kr", setOf(t)))
        assertNull(hint("krzysztof "))
        assertNull(hint("film -kon"))
    }

    @Test fun keepsOnlyUsefulNamesFromResults() {
        val (people, tags) = KnownNames.worthKeeping(
            listOf(listOf("Jan Nowak", "Anna"), listOf("jan nowak")), listOf(listOf("Pop", "HD", "Jan Nowak"), listOf("pop", "hd", "jan nowak", "rzadki")), emptyList())
        assertEquals(listOf("Jan Nowak"), people)
        assertEquals(listOf("Pop"), tags)
        val many = KnownNames().plus((1..2000).map { "Osoba Numer$it" }, emptyList())
        assertEquals(KnownNames.MAX_NAMES, many.people.size)
        assertTrue("nowa" in many.plus(listOf("Nowa"), emptyList()).people)
        assertTrue(many.minus(listOf("Osoba Numer1")).people.none { it.key == "osoba numer1" })
    }

    private fun marks(title: String, f: SearchForm) = TitleMarks.of(title, SearchRequest(f)).map { (r, k) -> k to title.substring(r) }

    @Test fun marksMatchingWordsInTitles() {
        val f = SearchForm(SearchMode.PERSON, "Krzysztof Krawczyk", "brązowo niebiesko #koncert")
        assertEquals(listOf(p to "Krzysztof Krawczyk", t to "Brązowo-Niebiesko", g to "koncert"), marks("Krzysztof Krawczyk: Brązowo-Niebiesko (koncert)", f))
        assertEquals(listOf(p to "krzysztofkrawczyk"), marks("Film krzysztofkrawczyk", f))
        assertEquals(emptyList<Any>(), marks("Krzysztof Nowak", f))
        assertEquals(emptyList<Any>(), marks("Krzysztof Krawczyk", SearchForm(SearchMode.ALL, "Krzysztof Krawczyk")))
    }
}
