package com.jhaiian.clint.browser.videosearch

/** Części „Dokładnego testu strony”, w kolejności przebiegu. */
internal enum class TestStage { SITE, PERSON, TAG, CATEGORY, BOTH }

/** Wniosek testu; teksty w `SiteTestUi.kt`. */
internal enum class TestFinding {
    /** Strona odmówiła, więc dalszych prób nie było. */
    BLOCKED,
    /** Nie podano nazwy i nie udało się jej wziąć ze strony. */
    NO_NAME,
    SEARCH_OK, SEARCH_UNSURE, SEARCH_NONE,
    SECTION_OK, SECTION_UNCONFIRMED, SECTION_NONE,
    FILM_READ, FILM_NO_ANSWER, FILM_OTHER_PAGE, FILM_WITHOUT_NAME, ONLY_SCRIPT, CUT_OFF, UNKNOWN_SECTION, WRONG_KIND, NOT_A_LINK, NOT_READ,
    /** Zapamiętane „strona tego nie podaje” okazało się nieprawdą. */
    SKIPPED_FIELD,
    /** Po nieudanej próbie działy nie są szukane przez dobę. */
    SECTION_PAUSED,
    BOTH_OK, BOTH_AFTER_PAGES, BOTH_NONE, BOTH_NO_TAG;

    val good: Boolean get() = this == SEARCH_OK || this == SECTION_OK || this == FILM_READ || this == BOTH_OK || this == BOTH_AFTER_PAGES
}

/** [name]: której nazwy dotyczy wniosek; null przy całej stronie. [with]: z czym połączono aktorkę przy wnioskach BOTH. */
internal data class TestResult(val name: SectionKind?, val finding: TestFinding, val detail: String = "", val with: SectionKind = SectionKind.TAG)

/** Co wiadomo o jednej nazwie na stronie filmu. */
internal data class FilmTrail(
    /** Strona w karcie pokazuje nazwę: jako tekst lub link, a nie tylko w menu albo skrypcie. */
    val shown: Boolean = false,
    /** Nazwa jest w skrypcie strony. */
    val inScript: Boolean = false,
    /** Kod strony odebrano, a w nim jest nazwa: w całości i w części, którą czyta szukanie. */
    val fetched: Boolean = false, val inCode: Boolean = false, val inReadPart: Boolean = false,
    /** Strona uznana za opis tego filmu. */
    val sameFilm: Boolean = true,
    /** Rodzaj, pod którym odczyt oddał nazwę. */
    val readAs: Set<SectionKind> = emptySet(),
    /** Kształt adresu linku z nazwą i rodzaj jego działu według [SectionPatterns]; null, gdy dział jest nieznany. */
    val link: String = "", val linkKind: SectionKind? = null
)

/** Zamienia zebrane fakty na wnioski. Czyste funkcje, bez Androida. */
internal object TestJudge {
    /** Najważniejsza przyczyna, dla której nazwy nie ma w danych filmu. */
    fun film(kind: SectionKind, t: FilmTrail): TestResult {
        fun result(f: TestFinding, detail: String = "") = TestResult(kind, f, detail)
        return when {
            kind in t.readAs && t.sameFilm -> result(TestFinding.FILM_READ)
            !t.fetched -> result(TestFinding.FILM_NO_ANSWER)
            !t.shown && !t.inCode && !t.inScript -> result(TestFinding.FILM_WITHOUT_NAME)
            !t.inCode -> result(TestFinding.ONLY_SCRIPT)
            !t.inReadPart -> result(TestFinding.CUT_OFF)
            !t.sameFilm -> result(TestFinding.FILM_OTHER_PAGE)
            t.linkKind != null && t.linkKind != kind || t.readAs.isNotEmpty() -> result(TestFinding.WRONG_KIND, t.link)
            t.link.isNotEmpty() && t.linkKind == null -> result(TestFinding.UNKNOWN_SECTION, t.link)
            t.link.isEmpty() -> result(TestFinding.NOT_A_LINK)
            else -> result(TestFinding.NOT_READ, t.link)
        }
    }

    fun search(kind: SectionKind, confirmed: Int, unsure: Int): TestResult = when {
        confirmed > 0 -> TestResult(kind, TestFinding.SEARCH_OK, confirmed.toString())
        unsure > 0 -> TestResult(kind, TestFinding.SEARCH_UNSURE, unsure.toString())
        else -> TestResult(kind, TestFinding.SEARCH_NONE)
    }

    fun section(kind: SectionKind, opened: Boolean, trusted: Boolean): TestResult =
        TestResult(kind, if (trusted) TestFinding.SECTION_OK else if (opened) TestFinding.SECTION_UNCONFIRMED else TestFinding.SECTION_NONE)

    /** Czy [text] zawiera [name] jako całe słowa, także w zapisie adresu (`jan-nowak`) i łącznym. */
    fun contains(text: String, name: String): Boolean {
        val words = VideoSearchMatcher.tokens(name)
        if (words.isEmpty()) return false
        val plain = " " + VideoSearchMatcher.normalize(text) + " "
        return " ${words.joinToString(" ")} " in plain || (words.size > 1 && " ${words.joinToString("")} " in plain)
    }
}
