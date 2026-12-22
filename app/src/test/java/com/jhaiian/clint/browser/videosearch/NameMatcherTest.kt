package com.jhaiian.clint.browser.videosearch

import com.jhaiian.clint.browser.videosearch.NameFit.MAYBE
import com.jhaiian.clint.browser.videosearch.NameFit.NO
import com.jhaiian.clint.browser.videosearch.NameFit.YES
import org.junit.Assert.assertEquals
import org.junit.Test

class NameMatcherTest {
    private val k = "Krzysztof Krawczyk"

    @Test fun titles() {
        listOf(
            "Krzysztof Krawczyk - Parostatek" to YES, "krzysztofkrawczyk koncert" to YES, "krzysztof-krawczyk" to YES, "krzysztof_krawczyk_live" to YES,
            "Koncert #KrzysztofKrawczyk" to YES, "Krawczyk Krzysztof 1987" to YES, "Krzysztof J. Krawczyk" to YES, "KRZYSZTOF KRAWCZYK’s best" to YES,
            "Krzysztof Jan Krawczyk" to MAYBE, "Wywiad z Krzysztofem Krawczykiem" to MAYBE, "krzysztofkrawczykfan nagranie" to MAYBE,
            "Krzysztof" to NO, "Krzysztof Nowak koncert" to NO, "Krzysztof Krawczykowski" to NO, "Krzysztof Nowak i Jan Krawczyk" to NO,
            "Krzystof Krawczyk" to NO, "Parostatek" to NO
        ).forEach { (text, fit) -> assertEquals(text, fit, NameMatcher.title(k, text)) }
        assertEquals(YES, NameMatcher.title("Łucja Żółć", "lucja zolc na żywo"))
        assertEquals(NO, NameMatcher.title("Anna Kowalska", "Joanna Kowalska"))
        assertEquals(MAYBE, NameMatcher.title("Shakira", "Taniec Shakira live"))
        assertEquals(NO, NameMatcher.title("Eva", "Evan w trasie"))
        assertEquals(NO, NameMatcher.title(k, ""))
        assertEquals(YES, NameMatcher.title("Anna de Wolf", "Nowy film: Anna De Wolf"))
    }

    @Test fun peopleFields() {
        listOf(
            Triple("Lucja Zolc", "Łucja Żółć", YES), Triple("Justin Bieber", "The Kid LAROI & Justin Bieber", YES), Triple("Justin Bieber", "Justin Bieber ft. Quavo", YES),
            Triple("Shakira", "Shakira", YES), Triple("Shakira", "Shakira Nowak", NO), Triple("Anna Kowalska", "Anna Maria Kowalska", MAYBE),
            Triple("Malcolm X", "Malcolm X", YES), Triple("Anna Kowalska", "Kowalska Anna", YES), Triple("Anna Kowalska", "annakowalska", YES)
        ).forEach { (name, value, fit) -> assertEquals("$name / $value", fit, NameMatcher.person(name, value)) }
    }

    @Test fun someoneElseNeedsAnotherSurname() {
        assertEquals(true, NameMatcher.someoneElse(k, "Krzysztof Nowak koncert"))
        assertEquals(true, NameMatcher.someoneElse(k, "Jan Krawczyk na żywo"))
        assertEquals(false, NameMatcher.someoneElse(k, "Krzysztof"))
        assertEquals(false, NameMatcher.someoneElse(k, "Krawczyk - Parostatek"))
        assertEquals(false, NameMatcher.someoneElse(k, "Parostatek"))
        assertEquals(false, NameMatcher.someoneElse("Shakira", "Shakira Nowak"))
    }
}
