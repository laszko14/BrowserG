package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultMergerTest {
    private var n = 0

    private fun r(title: String, dur: Int, source: String, score: Float = 0.9f) =
        SearchResult("https://$source.example/v/${n++}", title, "", dur, source, source, score)

    private val both = MergeConfig(enabled = true, criterion = MergeCriterion.BOTH)
    private val name = MergeConfig(enabled = true, criterion = MergeCriterion.NAME)
    private val length = MergeConfig(enabled = true, criterion = MergeCriterion.DURATION)

    private fun sizes(rows: List<ResultRow>) = rows.map { it.sources }.sortedDescending()

    @Test fun disabledKeepsEveryResultSeparate() {
        val rows = ResultMerger.group(listOf(r("Kot Filemon", 600, "a"), r("Kot Filemon", 600, "b")), MergeConfig(enabled = false))
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun sameTitleWithDifferentCharactersMerges() {
        val rows = ResultMerger.group(listOf(r("Zażółć gęślą jaźń!", 300, "a"), r("zazolc, gesla jazn", 301, "b")), both)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun typoMerges() {
        val rows = ResultMerger.group(listOf(r("Wielka przygoda Kowalskiego", 900, "a"), r("Wielka przygoda Kowlaskiego", 900, "b")), both)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun wordOrderDoesNotMatter() {
        val rows = ResultMerger.group(listOf(r("Anna i Jan na wakacjach", 1200, "a"), r("Jan Anna wakacjach na", 1200, "b")), both)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun noiseWordsAndSiteNameAreIgnored() {
        val a = r("Podróż w góry HD 1080p", 500, "a").copy(sourceName = "Alfa")
        val b = r("Podróż w góry - Beta FULL", 500, "b").copy(sourceName = "Beta")
        assertEquals(listOf(2), sizes(ResultMerger.group(listOf(a, b), both)))
    }

    @Test fun differentLengthsBlockMergeInBothMode() {
        val rows = ResultMerger.group(listOf(r("Ten sam tytuł", 600, "a"), r("Ten sam tytuł", 1200, "b")), both)
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun nameOnlyIgnoresLength() {
        val rows = ResultMerger.group(listOf(r("Ten sam tytuł", 600, "a"), r("Ten sam tytuł", 1200, "b")), name)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun lengthOnlyMergesDifferentTitles() {
        val rows = ResultMerger.group(listOf(r("Zupełnie inny tytuł", 600, "a"), r("Nic wspólnego", 603, "b")), length)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun lengthToleranceHasLimit() {
        val rows = ResultMerger.group(listOf(r("Aaa", 600, "a"), r("Bbb", 640, "b")), length)
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun missingLengthFallsBackToNameInEveryMode() {
        listOf(both, length, name).forEach { cfg ->
            val rows = ResultMerger.group(listOf(r("Ten sam tytuł filmu", 0, "a"), r("Ten sam tytuł filmu", 777, "b")), cfg)
            assertEquals(listOf(2), sizes(rows))
        }
        val different = ResultMerger.group(listOf(r("Pierwszy film", 0, "a"), r("Drugi obraz", 777, "b")), both)
        assertEquals(listOf(1, 1), sizes(different))
    }

    @Test fun episodeNumbersNeverMerge() {
        val rows = ResultMerger.group(listOf(r("Serial Odcinek 1", 1300, "a"), r("Serial Odcinek 2", 1300, "b")), both)
        assertEquals(listOf(1, 1), sizes(rows))
        val parts = ResultMerger.group(listOf(r("Film część 1/2", 0, "a"), r("Film część 2/2", 0, "b")), name)
        assertEquals(listOf(1, 1), sizes(parts))
    }

    @Test fun sameSourceJoinsOnlyAsRepeatedVideo() {
        // Ta sama strona pokazuje to samo nagranie dwa razy: jedna grupa.
        val repeated = ResultMerger.group(listOf(r("Lani – Cool Mom", 1978, "a"), r("Lani - Cool Mom", 1978, "a")), both)
        assertEquals(1, repeated.size)
        // Podobne, ale różne filmy z jednej strony zostają osobno, także przy scalaniu po samej długości.
        val other = listOf(r("Lani cool mom kitchen", 1978, "a"), r("Lani cool mom garden", 1700, "a"))
        listOf(both, name, length, both.copy(titleLevel = 3)).forEach { assertEquals(2, ResultMerger.group(other, it).size) }
        val sameLength = listOf(r("Rainy city walk", 1978, "a"), r("Lani cool mom garden", 1978, "a"))
        listOf(both, name, length, both.copy(titleLevel = 3)).forEach { assertEquals(2, ResultMerger.group(sameLength, it).size) }
    }

    @Test fun pairsFromUserScreenshotsMerge() {
        val five = listOf("a", "b", "c", "d", "e").map { r("Lani Lust – Threesome With Mom", 1978, it) }
        assertEquals(1, ResultMerger.group(five + r("Lani Lust - Threesome With Mom", 1978, "c"), both).size)
        val cool = listOf(
            r("Lani Lust / Jasjaede – The Cool Mom", 1581, "a"), r("Lani Lust / Jasjaede – The Cool Mom", 1581, "b"),
            r("Lani Lust - The Cool Mom", 1581, "a"), r("Lani Lust - The Cool Mom", 1581, "b"), r("Lani Lust - The Cool Mom", 1581, "c")
        )
        assertEquals(1, ResultMerger.group(cool, both).size)
        assertEquals(1, ResultMerger.group(cool.reversed(), both).size)
    }

    private fun oneGroup(cfg: MergeConfig, dur: Int, vararg titles: String) {
        // Najgorszy przypadek: wszystkie wpisy z jednej strony, dołączają do grupy z innej, w obu kolejnościach.
        val list = titles.mapIndexed { i, t -> r(t, dur, if (i == 0) "other" else "same") }
        assertEquals(titles[0], 1, ResultMerger.group(list, cfg).size)
        assertEquals(titles[0], 1, ResultMerger.group(list.reversed(), cfg).size)
    }

    @Test fun siteNumbersAndExtraTagsFromOneSiteMerge() {
        oneGroup(both, 1085, "FitKatieKarr – StepMommy’s JOI", "FitKatieKarr – StepMommy’s JOI 4238", "FitKatieKarr_-_StepMommy___s_JOI 58718")
        oneGroup(both, 1085, "Fitkatiekarr – Step-Mommy Will Teach You", "FitKatieKarr – Step-Mommy Will Teach You StepMom Teaching Taboo", "FitKatieKarr – Step Mommy Will Teach You StepMommy Teach Roleplay")
        oneGroup(both, 1221, "Fitkatiekarr – Talking Step-Mom Into", "FitKatieKarr – Talking Step-Mom into 4263", "FitKatieKarr – Talking Step-Mom into 991")
        oneGroup(both, 1653, "Fitkatiekarr - Mommys Unclean Thots: Exposure Therapy", "FitKatieKarr – Mommy’s Unclean Thots: Exposure Therapy Extra 1728")
        oneGroup(both, 2782, "Rheasweet – Dr Stepmommys Exam", "RheaSweet – Dr StepMommys Exam 3911", "RheaSweet – Dr StepMommys Exam")
        oneGroup(both, 5899, "Rheasweet - A Story Of Mother And Son", "RheaSweet – Mother and Son Erotic Story 6520")
        oneGroup(both, 1155, "Fitkatiekarr – Sister Shares Step Bro With Gf Virtual Pov", "fitkatiekarr Girls share Step Brother 4")
    }

    @Test fun differentLongNumbersBlockWithoutSameLength() {
        assertEquals(2, ResultMerger.group(listOf(r("Hotel room 1408", 0, "a"), r("Hotel room 1409", 0, "b")), name).size)
        assertEquals(2, ResultMerger.group(listOf(r("Hotel room 1408", 900, "a"), r("Hotel room 1409", 910, "b")), both).size)
        // Numery części blokują nawet przy tej samej długości.
        assertEquals(2, ResultMerger.group(listOf(r("Hotel room part 1", 900, "a"), r("Hotel room part 2", 900, "a")), both.copy(titleLevel = 3)).size)
    }

    @Test fun differentTitlesWithSameLengthMergeOnlyFromLooseLevel() {
        val list = listOf(r("FitKatieKarr – StepMommy’s JOI", 1085, "a"), r("Fitkatiekarr – Step-Mommy Will Teach You Dancing Slowly", 1085, "b"))
        assertEquals(listOf(2, 2, 1, 1), (0..3).map { ResultMerger.group(list, both.copy(titleLevel = it)).size })
        val otherLength = listOf(list[0], list[1].copy(durationSec = 1095))
        assertEquals(2, ResultMerger.group(otherLength, both.copy(titleLevel = 2)).size)
    }

    @Test fun fourTitleLevelsGoFromStrictToVeryLoose() {
        val a = r("red car mountain road", 0, "a")
        val b = r("red car river bridge", 0, "b")
        assertEquals(listOf(2, 2, 2, 1), (0..3).map { ResultMerger.group(listOf(a, b), name.copy(titleLevel = it)).size })
    }

    @Test fun thousandsOfResultsStayFast() {
        val w = listOf("river", "garden", "kitchen", "summer", "night", "party", "secret", "window", "doctor", "teacher", "beach", "winter")
        val rnd = java.util.Random(7)
        val list = (0 until 4000).map { r("mom " + (0 until 5).joinToString(" ") { w[rnd.nextInt(w.size)] + rnd.nextInt(40).let { n -> ('a' + n % 26).toString() + ('a' + n / 26) } }, 300 + rnd.nextInt(3000), "s${it % 10}") }
        val start = System.nanoTime()
        ResultMerger.group(list, name)
        val nameMs = (System.nanoTime() - start) / 1_000_000
        val t2 = System.nanoTime()
        ResultMerger.group(list, both)
        println("4000: name=$nameMs ms both=${(System.nanoTime() - t2) / 1_000_000} ms")
        assertTrue(nameMs < 20_000)
    }

    @Test fun noChainEffect() {
        // A~B i B~C, ale A!~C: C pasuje do B, lecz do kotwicy (A) za słabo, więc nie dołącza łańcuchem.
        val cfg = both.copy(titleLevel = 1)
        // Bez długości (0): sam tytuł, żeby zgodna długość nie obniżała progu.
        val a = r("alfa beta gamma delta epsilon", 0, "a")
        val b = r("alfa beta gamma delta zeta", 0, "b")
        val c = r("alfa beta gamma eta zeta", 0, "c")
        val rows = ResultMerger.group(listOf(a, b, c), cfg)
        assertEquals(listOf(2, 1), sizes(rows))
    }

    @Test fun representativeIsBestScoreOrPreferredSource() {
        val a = r("Film o psach", 600, "a", 0.7f)
        val b = r("Film o psach", 600, "b", 0.95f)
        assertEquals("b", ResultMerger.group(listOf(a, b), both).single().primary.sourceId)
        val preferred = ResultMerger.group(listOf(a, b), both.copy(preferredSourceId = "a")).single()
        assertEquals("a", preferred.primary.sourceId)
        assertEquals(listOf("b"), preferred.alternates.map { it.sourceId })
    }

    @Test fun detachedResultsStaySeparate() {
        val a = r("Film o psach", 600, "a")
        val b = r("Film o psach", 600, "b")
        val rows = ResultMerger.group(listOf(a, b), both, detached = setOf(a.url, b.url))
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun incrementalOrderGivesSameGroupsAndStableKeys() {
        val list = listOf(r("Film o psach", 600, "a"), r("Inny film", 100, "a"), r("Film o psach", 601, "b"), r("Inny film", 100, "c"))
        val half = ResultMerger.group(list.take(3), both)
        val full = ResultMerger.group(list, both)
        assertEquals(listOf(2, 2), sizes(full))
        assertTrue(half.map { it.key }.all { it in full.map { row -> row.key } })
    }

    @Test fun handlesHundredsOfResultsQuickly() {
        val list = (0 until 600).map { r("Film numer ${it % 200} o przygodach", 600 + it % 7, "s${it % 6}") }
        val start = System.nanoTime()
        val rows = ResultMerger.group(list, both)
        assertTrue(rows.isNotEmpty())
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3000)
    }

    @Test fun sortBySourcesAndLength() {
        val rows = ResultMerger.group(listOf(r("Aaa film", 100, "a"), r("Zzz obraz", 900, "a"), r("Zzz obraz", 900, "b")), both)
        assertEquals(2, ResultAggregator.sort(rows, ResultSort.SOURCES_DESC).first().sources)
        assertEquals(900, ResultAggregator.sort(rows, ResultSort.DURATION_DESC).first().primary.durationSec)
        assertEquals(100, ResultAggregator.sort(rows, ResultSort.DURATION_ASC).first().primary.durationSec)
    }

    @Test fun extraWordsOnOneSiteStillMerge() {
        val rows = ResultMerger.group(listOf(
            r("Kelly Payne Stepmom Story", 1500, "a"),
            r("Kelly Payne - Stepmom Story with her new friend [Big Studio] HD", 1502, "b")
        ), both)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun containmentNeedsEnoughWordsWithoutDuration() {
        // Samo „imię nazwisko” nie może łączyć wszystkich filmów tej osoby (bez potwierdzenia długością).
        val rows = ResultMerger.group(listOf(r("Kelly Payne", 0, "a"), r("Kelly Payne in the kitchen again", 0, "b")), name)
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun compoundAndPluralWordsMerge() {
        val rows = ResultMerger.group(listOf(r("Step Mom Stories at Night", 0, "a"), r("Stepmom story at night", 0, "b")), name)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun partPrefixesAndOneSidedYearMerge() {
        val rows = ResultMerger.group(listOf(r("Great Escape Part 2", 900, "a"), r("Great Escape pt2 2024", 901, "b")), both)
        assertEquals(listOf(2), sizes(rows))
        val conflict = ResultMerger.group(listOf(r("Great Escape 2023", 900, "a"), r("Great Escape 2024", 900, "b")), both)
        assertEquals(listOf(1, 1), sizes(conflict))
        val resolution = ResultMerger.group(listOf(r("Great Escape 1080", 900, "a"), r("Great Escape 720p", 900, "b")), both)
        assertEquals(listOf(2), sizes(resolution))
    }

    @Test fun exactDurationLowersTitleThreshold() {
        val a = r("Night swim at the lake house", 1234, "a")
        val b = r("Lake house swim party with friends", 1235, "b")
        assertEquals(listOf(2), sizes(ResultMerger.group(listOf(a, b), both)))
        // Ta sama para bez długości to już za mało podobne tytuły.
        assertEquals(listOf(1, 1), sizes(ResultMerger.group(listOf(a.copy(durationSec = 0), b.copy(durationSec = 0)), both)))
    }

    @Test fun similarThumbnailLowersThreshold() {
        val a = r("Morning walk in the city park", 0, "a").copy(thumbUrl = "t1")
        val b = r("City park morning jog and coffee", 0, "b").copy(thumbUrl = "t2")
        assertEquals(listOf(1, 1), sizes(ResultMerger.group(listOf(a, b), name)))
        val hashes = mapOf("t1" to 0x0F0F_0F0F_0F0F_0F0FL, "t2" to 0x0F0F_0F0F_0F0F_0F0EL)
        assertEquals(listOf(2), sizes(ResultMerger.group(listOf(a, b), name, hashes = hashes)))
    }

    @Test fun dHashIsStableAndComparable() {
        val gray = IntArray(72) { (it * 37) % 255 }
        val h1 = ResultMerger.dHash(gray)
        val h2 = ResultMerger.dHash(IntArray(72) { gray[it] + 3 })
        assertEquals(0, ResultMerger.hashDistance(h1, h2))
        assertTrue(ResultMerger.hashDistance(h1, ResultMerger.dHash(IntArray(72) { 255 - gray[it] })) > 20)
    }

    @Test fun joinsBestMatchingMemberNotOnlyAnchor() {
        val a = r("Summer road trip vlog", 0, "a")
        val b = r("Summer road trip vlog with Anna and Tom", 0, "b")
        val c = r("Road trip with Anna and Tom summer vlog", 0, "c")
        assertEquals(listOf(3), sizes(ResultMerger.group(listOf(a, b, c), name)))
    }

    @Test fun rareWordsWeighMoreWithManyResults() {
        // 30 wyników z pospolitym słowem zapytania; dwa różne filmy z tym słowem nie mogą się łączyć tylko przez nie.
        val filler = (0 until 30).map { r("stepmom filler$it topic$it", 0, "f$it") }
        val a = r("stepmom kitchen surprise morning", 0, "a")
        val b = r("stepmom garden party evening", 0, "b")
        val rows = ResultMerger.group(filler + listOf(a, b), name)
        assertTrue(rows.none { row -> row.members.any { it === a } && row.members.any { it === b } })
    }

    @Test fun nearMissesListCloseButSeparatePairs() {
        val a = r("Night swim at the lake house", 0, "a")
        val b = r("Lake house swim party with friends", 0, "b")
        val near = ResultMerger.nearMisses(listOf(a, b), name)
        assertEquals(1, near.size)
        assertTrue(near.single().contains("Lake house"))
    }
}
