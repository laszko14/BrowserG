package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPartsTest {
    private val p = PartKind.PERSON
    private val t = PartKind.TITLE
    private val g = PartKind.TAG
    private val x = PartKind.EXCLUDED

    /** Zapis etykiet, np. „P:Jan Nowak T:film”. */
    private fun show(text: String, kind: PartKind) = SearchChips.of(text, kind).joinToString(" ") { "${when (it.kind) { p -> "P"; t -> "T"; g -> "G"; else -> "X" }}:${it.name}" }

    private fun form(vararg chips: SearchChip, any: Boolean = false) = SearchChips.form(chips.toList(), any)

    @Test fun typedTextGetsTheChosenKind() {
        assertEquals("P:Anna Maria Jopek", show("  Anna  Maria Jopek ", p))
        assertEquals("P:Jan Nowak P:Anna Kowalska", show("Jan Nowak, Anna Kowalska,", p))
        assertEquals("G:na żywo G:pop", show("na żywo, pop", g))
        assertEquals("T:brązowo niebiesko", show("brązowo niebiesko", t))
        assertEquals("T:\"na żywo\" pop", show("„na żywo” pop", t))
        assertEquals("P:Shakira P:Jan", show("\"Shakira\" Jan", p))
        assertEquals("P:Kowalska-Nowak", show("Kowalska-Nowak", p))
        assertEquals("", show(" , # - \"", p))
    }

    @Test fun signsWorkInEveryKind() {
        assertEquals("T:koncert G:lata80 X:wywiad", show("koncert #lata80 -wywiad", t))
        assertEquals("P:Jan Nowak G:na żywo X:pies kot", show("Jan Nowak #\"na żywo\" -\"pies kot\"", p))
        assertEquals("T:kot T:płot X:pies", show("kot, płot -pies", t))
        // Myślnik w cudzysłowie należy do frazy.
        assertEquals("T:\"kot -pies\"", show("\"kot -pies\"", t))
    }

    @Test fun commaClosesTheName() {
        assertTrue(SearchChips.closed("Jan Nowak,"))
        assertTrue(!SearchChips.closed("Jan Nowak"))
        assertTrue(!SearchChips.closed("\"kot, pies"))
        assertTrue(SearchChips.closed("\"kot, pies\""))
    }

    @Test fun addsWithoutRepeatsAndOverLimit() {
        val one = listOf(SearchChip(p, "Jan Nowak"))
        assertEquals(one, SearchChips.plus(one, listOf(SearchChip(p, "jan nowak"))))
        assertEquals(2, SearchChips.plus(one, listOf(SearchChip(t, "Jan Nowak"))).size)
        assertEquals(SearchForm.MAX_NAMES, SearchChips.plus(emptyList(), (1..9).map { SearchChip(g, "tag$it") }).size)
        assertEquals(9, SearchChips.plus(emptyList(), (1..9).map { SearchChip(t, "słowo$it") }).size)
    }

    @Test fun kindCanBeChangedLater() {
        val chips = listOf(SearchChip(p, "Jan Nowak"), SearchChip(t, "\"na żywo\""))
        assertEquals(listOf(chips[0], SearchChip(g, "na żywo")), SearchChips.change(chips, chips[1], g))
        assertEquals(listOf(SearchChip(t, "Jan Nowak"), chips[1]), SearchChips.change(chips, chips[0], t))
        val same = listOf(SearchChip(g, "pop"), SearchChip(t, "pop"))
        assertEquals(listOf(SearchChip(g, "pop")), SearchChips.change(same, same[1], g))
    }

    @Test fun buildsTheSearchFromChips() {
        assertEquals(SearchForm(SearchMode.PERSON, "Krzysztof Krawczyk", "brązowo niebiesko #lata80 -wywiad"),
            form(SearchChip(g, "lata80"), SearchChip(t, "brązowo niebiesko"), SearchChip(p, "Krzysztof Krawczyk"), SearchChip(x, "wywiad")))
        assertEquals(SearchForm(SearchMode.TITLE, "kot płot -pies", "#\"na żywo\""), form(SearchChip(t, "kot płot"), SearchChip(g, "na żywo"), SearchChip(x, "pies")))
        assertEquals(SearchForm(SearchMode.TAG, "koncert, pop", "-pies"), form(SearchChip(g, "koncert"), SearchChip(g, "pop"), SearchChip(x, "pies")))
        assertEquals(SearchForm(SearchMode.PERSON, "Jan Nowak, Anna Kowalska", "", true), form(SearchChip(p, "Jan Nowak"), SearchChip(p, "Anna Kowalska"), any = true))
        assertTrue(SearchRequest(form(SearchChip(x, "pies"))).isEmpty)
        assertTrue(SearchRequest(form()).isEmpty)
    }

    @Test fun historyRestoresTheSameChips() {
        listOf(
            SearchForm(SearchMode.PERSON, "Krzysztof Krawczyk", "brązowo niebiesko #lata80 #\"na żywo\" -wywiad"), SearchForm(SearchMode.PERSON, "Anna Maria Jopek", "koncert"),
            SearchForm(SearchMode.PERSON, "Shakira", "\"na żywo\" pop"), SearchForm(SearchMode.PERSON, "Jan Nowak, Anna Kowalska", "film", true), SearchForm(SearchMode.TITLE, "kot płot", "#pop"),
            SearchForm(SearchMode.TITLE, "kot -\"zły pies\""), SearchForm(SearchMode.TAG, "na żywo, pop"), SearchForm(SearchMode.TAG, "na żywo", "-pies")
        ).forEach { f ->
            assertEquals(f, SearchForm.parse(f.toText()))
            assertEquals(f, SearchChips.form(SearchChips.restore(f), f.any))
        }
        assertEquals(emptyList<SearchChip>(), SearchChips.restore(SearchForm(SearchMode.ALL, "zwykły tekst")))
    }

    @Test fun suggestsNamesOfTheChosenKind() {
        val known = KnownNames().plus(listOf("Krzysztof Krawczyk", "Krzysztof Nowak", "Anna Kowalska"), listOf("koncert"))
        fun hint(text: String, kind: PartKind) = known.startingWith(text, setOf(kind), 6).map { it.second }
        assertEquals(listOf("Krzysztof Krawczyk"), hint("krzysztof kr", p))
        assertEquals(listOf("Anna Kowalska"), hint("kowal", p))
        assertEquals(listOf("koncert"), hint("ko", g))
        assertEquals(emptyList<String>(), hint("koncert", g))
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
