package com.jhaiian.clint.browser.videosearch

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/** Co decyduje o scaleniu dwóch wyników w jedną grupę. */
internal enum class MergeCriterion {
    /** Podobny tytuł. */
    NAME,

    /** Podobna długość filmu. */
    DURATION,

    /** Podobny tytuł i podobna długość. */
    BOTH;

    companion object {
        fun fromIndex(i: Int): MergeCriterion = entries.getOrElse(i) { BOTH }
    }
}

/**
 * Ustawienia scalania. [titleLevel] i [durationLevel] to poziomy 0 (sztywny) .. 3 (bardzo luźny); progi są w [titleThreshold]
 * i [durationTolerance], żeby dało się je później dopracować pod dane konkretnych stron.
 */
internal data class MergeConfig(
    val enabled: Boolean = false,
    val criterion: MergeCriterion = MergeCriterion.BOTH,
    val titleLevel: Int = 1,
    val durationLevel: Int = 1,
    val preferredSourceId: String = "",
    /** Słowa zapytania ([ResultMerger.queryWords]): są w prawie każdym tytule, więc same nie łączą różnych tytułów. */
    val queryWords: Set<String> = emptySet()
) {
    val titleThreshold: Float get() = when (titleLevel) { 0 -> 0.9f; 2 -> 0.65f; 3 -> 0.5f; else -> 0.8f }

    /** Dopuszczalna różnica długości: większa z wartości w sekundach i procentu dłuższego filmu. */
    fun durationTolerance(a: Int, b: Int): Int {
        val absolute = when (durationLevel) { 0 -> 3; 2 -> 15; 3 -> 30; else -> 5 }
        val percent = when (durationLevel) { 0 -> 0.0; 2 -> 0.05; 3 -> 0.10; else -> 0.02 }
        return max(absolute, (max(a, b) * percent).toInt())
    }
}

/**
 * Scalanie wyników z różnych stron. Ocena pary:
 * - tytuły: słowa po normalizacji (odmiana, słowa-wypełniacze, tagi w nawiasach z mniejszą wagą), ważone rzadkością
 *   w bieżących wynikach (rzadkie słowo, np. nazwisko, waży więcej niż pospolite); wynik to większa z miar:
 *   Dice (oba tytuły podobne) i zawieranie (krótszy tytuł prawie cały w dłuższym, gdy jedna strona dopisuje słowa);
 *   zgodność słów dokładna, z literówką albo sklejona („step mom” = „stepmom”);
 * - różne formy tego samego słowa („bro”, „brother”; „mommy”, „mother”) liczą się jako jedno;
 * - liczby: różne numery części/odcinka albo różne lata blokują scalenie; numer tylko po jednej stronie nie;
 *   długie numery (od 4 cyfr, np. „JOI 4238”) to zwykle identyfikator dopisany przez stronę: przy tej samej długości filmu
 *   nic nie znaczą, bez jej potwierdzenia różne nadal blokują;
 * - długość i miniatura obniżają próg: prawie identyczna długość albo bardzo podobna miniatura (odcisk [ThumbHash]).
 * Nowy wynik dołącza do grupy, gdy pasuje do któregokolwiek członka i co najmniej słabo do pierwszego (kotwicy), więc
 * grupy nie rozciągają się łańcuchem. Funkcje są czyste i można je wołać poza głównym wątkiem.
 */
internal object ResultMerger {
    private val noise = setOf(
        "hd", "fhd", "uhd", "hq", "4k", "8k", "full", "video", "wideo", "film", "movie", "online", "official",
        "free", "watch", "new", "nowy", "caly", "cala", "calosc", "dvd", "dvdrip", "hdrip", "webrip", "mp4", "porn", "xxx", "sex"
    )
    private val stopWords = setOf(
        "the", "a", "an", "and", "with", "in", "on", "of", "to", "for", "by", "at", "from", "her", "his", "my", "is", "are",
        "you", "your", "will", "ft", "feat", "featuring", "vs", "z", "i", "w", "na", "do", "ze", "oraz", "the",
        // Przedrostki numerów: liczba za nimi i tak trafia do numerów części.
        "part", "pt", "vol", "volume", "ep", "episode", "odc", "odcinek", "czesc", "cz", "no", "nr", "scene", "sc"
    )
    private val resolution = Regex("^\\d{3,4}p$")
    private val resolutionNumbers = setOf("240", "360", "480", "540", "720", "1080", "1440", "2160", "4320")
    private val year = Regex("^(19[5-9]\\d|20[0-3]\\d)$")
    private val siteNumber = Regex("^\\d{4,}$")
    /** Formy tego samego słowa (po [stem]) sprowadzone do jednej. */
    private val synonyms: Map<String, String> = HashMap<String, String>().apply {
        listOf("mom" to listOf("mommy", "mother", "mum", "mummy", "mama"), "dad" to listOf("daddy", "father"),
            "brother" to listOf("bro"), "sister" to listOf("sis")).forEach { (base, forms) ->
            forms.forEach { put(it, base); put("step$it", "step$base") }
        }
        put("gf", "girlfriend")
        put("bf", "boyfriend")
    }
    private val prefixedNumber = Regex("^(?:part|pt|vol|ep|episode|e|odc|cz|no|nr|sc|scene|p)?0*(\\d{1,3})$")
    private val seasonEpisode = Regex("^s0*(\\d{1,2})e0*(\\d{1,3})$")
    private val bracket = Regex("[\\[(【{][^\\])】}]{0,80}[\\])】}]")

    /** Waga słowa z nawiasu („[Studio]”, „(HD)”) względem słowa z głównej części tytułu. */
    private const val BRACKET_FACTOR = 0.4f
    /** Ile poniżej progu może być wynik porównania z kotwicą grupy, gdy pasuje do innego członka. */
    private const val CHAIN_SLACK = 0.1f
    private const val MIN_THRESHOLD = 0.35f
    /** O tyle obniża próg ta sama miniatura. */
    private const val THUMB_WEIGHT = 0.3f
    /** Najwyżej tyle słów tytułu: użyte słowa pary są bitami liczby 64-bitowej. */
    private const val MAX_WORDS = 60
    /** Słowo jest pospolite, gdy ma je więcej niż taka część wyników, ale co najmniej tyle filmów. */
    private const val COMMON_SHARE = 0.02f
    private const val COMMON_MIN = 12
    /** Tytuły dwóch filmów jednej strony muszą być tak podobne, żeby uznać je za powtórkę. */
    private const val REPEAT_SCORE = 0.8f
    /** Od tylu wyników wagi słów liczą się z rzadkości; przy mniejszej liczbie każde słowo waży tyle samo. */
    private const val IDF_MIN_RESULTS = 20

    /**
     * Tytuł przygotowany do porównań: słowa (już po odmianie) z mnożnikiem wagi (1 albo [BRACKET_FACTOR]), numery części
     * lub odcinka, lata i odcisk miniatury.
     */
    internal class Prepared(
        val result: SearchResult,
        val words: List<String>,
        val factors: FloatArray,
        val parts: Set<String>,
        val years: Set<String>,
        /** Długie numery, zwykle identyfikator strony. */
        val ids: Set<String>,
        val hash: ThumbHash?
    ) {
        /** Klucz filmu i filmy, od których użytkownik go oddzielił ([NotSame]). */
        var key: String = ""
        var separated: Set<String> = emptySet()

        var weights: FloatArray = factors
            set(value) { field = value; total = value.sum() }
        /** Suma wag wszystkich słów. */
        var total: Float = factors.sum()
            private set

        // Dane policzone raz na tytuł, żeby porównanie pary (miliony par przy wynikach bez limitu) nie tworzyło obiektów.
        val stems: Array<String> = Array(words.size) { canonical(words[it]) }
        /** Sąsiednie słowa sklejone w jedno („step” + „mom”), do porównania z [stems]. */
        val joined: Array<String> = Array((words.size - 1).coerceAtLeast(0)) { canonical(words[it] + words[it + 1]) }
        /** Słowa pospolite w bieżących wynikach („friend”): sama ich zgodność nie łączy różnych tytułów. */
        var common: BooleanArray = BooleanArray(words.size)
        /** Zbiór liter słowa jako bity: literówka zmienia najwyżej dwa bity, więc większość par odpada bez liczenia odległości. */
        val letters: LongArray = LongArray(words.size) { i -> words[i].fold(0L) { m, ch -> m or (1L shl (ch.code and 63)) } }
    }

    /** Wynik oceny pary: podobieństwo tytułów i próg obniżony o zgodną długość lub miniaturę. */
    internal class Verdict(
        val score: Float, val threshold: Float,
        /** Tytuły albo miniatury wystarczają same, bez obniżenia progu za tę samą długość. */
        val strong: Boolean
    ) {
        val accepted: Boolean get() = score >= threshold
        val margin: Float get() = score - threshold
    }

    /** Prosta odmiana (głównie angielska liczba mnoga i końcówki), żeby „stories” = „story”, „kissing” = „kiss”. */
    internal fun stem(w: String): String = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes") || w.endsWith("sses")) -> w.dropLast(2)
        w.length > 4 && w.endsWith("ed") && !w.endsWith("eed") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") -> w.dropLast(1)
        else -> w
    }

    /** Słowo po odmianie i ujednoliceniu form. */
    internal fun canonical(w: String): String = stem(w).let { synonyms[it] ?: it }

    /** Klasyfikacja tokenu z cyframi: null = pomijamy (rozdzielczość), inaczej (czy rok, wartość). */
    private fun number(t: String): Pair<Boolean, String>? {
        if (resolution.matches(t) || t in resolutionNumbers) return null
        if (year.matches(t)) return true to t
        seasonEpisode.matchEntire(t)?.let { return false to "s${it.groupValues[1]}e${it.groupValues[2]}" }
        prefixedNumber.matchEntire(t)?.let { return false to it.groupValues[1] }
        return false to t
    }

    internal fun prepare(result: SearchResult, siteNoise: Set<String> = siteNoise(result.sourceName), hash: ThumbHash? = null): Prepared {
        val raw = result.title
        val inBrackets = bracket.findAll(raw).joinToString(" ") { it.value }
        val main = bracket.replace(raw, " ")
        val words = ArrayList<String>()
        val factors = ArrayList<Float>()
        val parts = LinkedHashSet<String>()
        val years = LinkedHashSet<String>()
        val ids = LinkedHashSet<String>()
        fun take(text: String, factor: Float) {
            for (t in VideoSearchMatcher.tokens(text)) {
                if (words.size >= MAX_WORDS) return
                if (t.any { it.isDigit() }) {
                    if (siteNumber.matches(t) && t !in resolutionNumbers && !year.matches(t)) { ids += t; continue }
                    val (isYear, value) = number(t) ?: continue
                    if (isYear) years += value else parts += value
                    continue
                }
                if (t.length < 2 || t in noise || t in stopWords || t in siteNoise) continue
                val w = canonical(t)
                if (w in words) continue
                words += w
                factors += factor
            }
        }
        take(main, 1f)
        take(inBrackets, BRACKET_FACTOR)
        if (words.isNotEmpty() && factors.all { it < 1f }) factors.indices.forEach { factors[it] = 1f }
        if (words.isEmpty() && parts.isEmpty() && years.isEmpty() && ids.isEmpty()) {
            // Sam szum: porównujemy surowe słowa, żeby tytuł „HD Video” nie pasował do wszystkiego.
            VideoSearchMatcher.tokens(raw).distinct().take(MAX_WORDS).forEach { words += it; factors += 1f }
        }
        return Prepared(result, words, factors.toFloatArray(), parts, years, ids, hash)
    }

    /** Tokeny nazwy strony (np. „xvideos”, „com”), które nie niosą treści tytułu. */
    fun siteNoise(sourceName: String): Set<String> = VideoSearchMatcher.tokens(sourceName).toSet()

    /** Ustawia wagi słów: rzadkość w bieżących wynikach razy mnożnik (nawias). */
    internal fun applyWeights(all: List<Prepared>) {
        if (all.size < IDF_MIN_RESULTS) { all.forEach { it.weights = it.factors }; return }
        val df = HashMap<String, Int>()
        for (p in all) for (w in p.words) df[w] = (df[w] ?: 0) + 1
        val n = all.size.toFloat()
        for (p in all) p.weights = FloatArray(p.words.size) { i -> p.factors[i] * max(0.3f, ln((n + 1f) / (df[p.words[i]] ?: 1))) }
        val often = max(COMMON_MIN, (all.size * COMMON_SHARE).toInt())
        for (p in all) p.common = BooleanArray(p.words.size) { i -> (df[p.words[i]] ?: 1) > often }
    }

    /**
     * Podobieństwo tytułów 0..1. [allowShortContainment]: zawieranie liczy się już od 2 słów krótszego tytułu (gdy długość
     * filmu potwierdza parę); inaczej od 3, żeby samo „imię nazwisko” nie łączyło wszystkich filmów tej osoby.
     * Słowa zapytania ([queryWords]) są w większości tytułów, więc się tu nie liczą. [minCoverage]: jaka część krótszego
     * tytułu musi się powtórzyć w dłuższym.
     */
    internal fun titleScore(a: Prepared, b: Prepared, allowShortContainment: Boolean = false, queryWords: Set<String> = emptySet(), minCoverage: Float = 0f): Float {
        if (a.words.isEmpty() || b.words.isEmpty()) {
            // Tytuły z samych numerów: muszą być takie same.
            val numbersA = a.parts + a.ids
            return if (a.words.isEmpty() && b.words.isEmpty() && numbersA.isNotEmpty() && numbersA == b.parts + b.ids) 1f else 0f
        }
        val na = a.words.size
        val nb = b.words.size
        var usedA = 0L
        var usedB = 0L
        var ma = 0f
        var mb = 0f
        // 1. Dokładnie te same słowa.
        for (i in 0 until na) for (j in 0 until nb) {
            if (usedB and (1L shl j) != 0L || a.words[i] != b.words[j]) continue
            usedA = usedA or (1L shl i); usedB = usedB or (1L shl j); ma += a.weights[i]; mb += b.weights[j]
            break
        }
        // 2. Słowa sklejone po jednej stronie („step mom” = „stepmom”).
        for (i in 0 until na - 1) {
            if (usedA and (3L shl i) != 0L) continue
            for (j in 0 until nb) {
                if (usedB and (1L shl j) != 0L || a.joined[i] != b.stems[j]) continue
                usedA = usedA or (3L shl i); usedB = usedB or (1L shl j); ma += a.weights[i] + a.weights[i + 1]; mb += b.weights[j]
                break
            }
        }
        for (j in 0 until nb - 1) {
            if (usedB and (3L shl j) != 0L) continue
            for (i in 0 until na) {
                if (usedA and (1L shl i) != 0L || b.joined[j] != a.stems[i]) continue
                usedB = usedB or (3L shl j); usedA = usedA or (1L shl i); mb += b.weights[j] + b.weights[j + 1]; ma += a.weights[i]
                break
            }
        }
        // 3. Literówki.
        for (i in 0 until na) {
            if (usedA and (1L shl i) != 0L) continue
            for (j in 0 until nb) {
                if (usedB and (1L shl j) != 0L || java.lang.Long.bitCount(a.letters[i] xor b.letters[j]) > 4 || !closeWords(a.words[i], b.words[j])) continue
                usedA = usedA or (1L shl i); usedB = usedB or (1L shl j); ma += a.weights[i]; mb += b.weights[j]
                break
            }
        }
        val wa = a.total
        val wb = b.total
        if (wa <= 0f || wb <= 0f) return 0f
        val dice = (ma + mb) / (wa + wb)
        // Zawieranie: jaka część krótszego tytułu (mniej słów) znalazła się w dłuższym.
        val shorterIsA = a.words.size <= b.words.size
        val shortWords = (if (shorterIsA) a else b).stems.count { it !in queryWords }
        val coverage = if (shorterIsA) ma / wa else mb / wb
        val minWords = if (allowShortContainment) 2 else 3
        val contained = if (shortWords >= minWords && coverage >= minCoverage) coverage * 0.95f else 0f
        return max(dice, contained).coerceAtMost(1f)
    }

    /** Literówka: słowa min. 4-literowe, odległość 1 (do 7 liter) lub 2 (dłuższe). */
    private fun closeWords(a: String, b: String): Boolean {
        val longest = max(a.length, b.length)
        if (longest < 4 || abs(a.length - b.length) > 2) return false
        return VideoSearchMatcher.levenshtein(a, b) <= (if (longest <= 7) 1 else 2)
    }

    /**
     * Odcisk dHash miniatury z jasności 9×8 pikseli (wiersz po wierszu): bit = piksel jaśniejszy od prawego sąsiada.
     * Odporny na skalowanie, kompresję i drobne zmiany jasności, więc ta sama klatka z dwóch stron daje bliskie odciski.
     */
    fun dHash(gray: IntArray): Long {
        require(gray.size == 72)
        var h = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            h = h shl 1
            if (gray[y * 9 + x] > gray[y * 9 + x + 1]) h = h or 1L
        }
        return h
    }

    /** Słowa zapytania w postaci porównywanej z tytułami, także sąsiednie sklejone („step mom” → „stepmom”). */
    fun queryWords(query: String): Set<String> {
        val words = VideoSearchMatcher.tokens(query).map { canonical(it) }
        return (words + words.zipWithNext { x, y -> canonical(x + y) }).toSet()
    }

    /**
     * Czy różne tytuły przy długości różnej o [diff] s mają dość wspólnego: dwa wspólne słowa, w tym co najmniej jedno
     * spoza zapytania. Gdy spoza zapytania jest tylko jedno, muszą się zgadzać dwa słowa zapytania (np. imię i nazwisko)
     * i długość co do sekundy. Słowa pospolite w wynikach się nie liczą.
     * Słowa sklejone po jednej stronie też się liczą, a słowa z nawiasów nie.
     */
    private fun sharesTopic(a: Prepared, b: Prepared, diff: Int, queryWords: Set<String>): Boolean {
        var all = 0
        var own = 0
        fun hit(w: String, common: Boolean) { if (w in queryWords) all++ else if (!common) { all++; own++ } }
        for (i in a.stems.indices) if (a.factors[i] >= 1f && (a.stems[i] in b.stems || a.stems[i] in b.joined)) hit(a.stems[i], a.common[i])
        for (w in a.joined) { val j = b.stems.indexOf(w); if (j >= 0) hit(w, b.common[j]) }
        return own >= 2 || (own == 1 && all >= 3 && diff == 0)
    }

    /** Poza słowami zapytania tytuły łączą najwyżej dwa słowa (imię i nazwisko), a każdy ma jeszcze własne. */
    private fun onlyNameInCommon(a: Prepared, b: Prepared, queryWords: Set<String>): Boolean {
        fun own(p: Prepared, other: Prepared) = p.stems.indices.filter { p.factors[it] >= 1f && p.stems[it] !in queryWords && p.stems[it] !in other.joined }
        fun paired(p: Prepared, i: Int, other: Prepared) = other.words.any { it == p.words[i] || closeWords(it, p.words[i]) }
        val (sharedA, restA) = own(a, b).partition { paired(a, it, b) }
        val restB = own(b, a).filterNot { paired(b, it, a) }
        return sharedA.size <= 2 && restA.isNotEmpty() && restB.isNotEmpty()
    }

    /** Ocena pary; null, gdy coś wyklucza scalenie (inne numery, lata albo zbyt różna długość). */
    internal fun evaluate(a: Prepared, b: Prepared, cfg: MergeConfig): Verdict? {
        val da = a.result.durationSec
        val db = b.result.durationSec
        val known = da > 0 && db > 0
        val durationOk = known && abs(da - db) <= cfg.durationTolerance(da, db)
        if (cfg.criterion == MergeCriterion.DURATION && known) return if (durationOk) Verdict(1f, 0f, strong = true) else null
        val useDuration = cfg.criterion == MergeCriterion.BOTH && known
        if (useDuration && !durationOk) return null
        if (a.parts.isNotEmpty() && b.parts.isNotEmpty() && a.parts != b.parts) return null
        if (a.years.isNotEmpty() && b.years.isNotEmpty() && a.years.intersect(b.years).isEmpty()) return null
        val sameLength = known && abs(da - db) <= 2
        if (!sameLength && a.ids.isNotEmpty() && b.ids.isNotEmpty() && a.ids != b.ids) return null
        var threshold = cfg.titleThreshold
        // Prawie identyczna długość (±2 s lub 0,5%) to mocny sygnał: wystarczy słabiej podobny tytuł. Nie wtedy, gdy wspólne jest
        // samo nazwisko, a długość różni się choć trochę: to dwa filmy jednej osoby.
        val close = useDuration && abs(da - db) <= max(2, max(da, db) / 200)
        val certain = close && (abs(da - db) <= 1 || !onlyNameInCommon(a, b, cfg.queryWords))
        val bonus = if (certain) 0.15f else 0f
        if (a.hash != null && b.hash != null) {
            val d = a.hash.distance(b.hash)
            threshold -= when { d <= ThumbHash.SAME -> THUMB_WEIGHT; d <= ThumbHash.SIMILAR -> 0.15f; else -> 0f }
        }
        // Długość podobna, ale nie ta sama, to słaby dowód: dwa filmy jednej osoby mają wspólne nazwisko, a resztę tytułu inną.
        val minCoverage = if (useDuration && !certain) 0.9f else 0f
        val score = titleScore(a, b, allowShortContainment = useDuration, queryWords = cfg.queryWords, minCoverage = minCoverage)
        val strong = score >= max(threshold, MIN_THRESHOLD)
        // Ten sam film pod innym tytułem: od stopnia „luźne” wystarczy ta sama długość (od 5 minut) i wspólny temat
        // ([sharesTopic]), np. imię i nazwisko. Pomyłka jest możliwa, dlatego ostrzejsze stopnie tego nie robią.
        if (useDuration && cfg.titleLevel >= 2 && abs(da - db) <= 1 && da >= 300 && sharesTopic(a, b, abs(da - db), cfg.queryWords)) return Verdict(max(score, MIN_THRESHOLD), MIN_THRESHOLD, strong)
        return Verdict(score, max(threshold - bonus, MIN_THRESHOLD), strong)
    }

    /**
     * Czy dwa wpisy z jednej strony mogą być tym samym nagraniem: ta sama długość (±2 s) i prawie taki sam tytuł. Dwa różne
     * tytuły na jednej stronie to dwa filmy, nawet tej samej osoby i tej samej długości. Bez długości, i przy scalaniu po samej długości, tytuł musi rozstrzygnąć sam.
     */
    private fun repeatedOnSite(a: Prepared, b: Prepared, cfg: MergeConfig): Boolean {
        val da = a.result.durationSec
        val db = b.result.durationSec
        if (da <= 0 || db <= 0) return a.parts == b.parts && a.ids == b.ids && titleScore(a, b) >= 0.98f
        return abs(da - db) <= 2 && titleScore(a, b, allowShortContainment = true, queryWords = cfg.queryWords) >= (if (cfg.criterion == MergeCriterion.DURATION) 0.65f else REPEAT_SCORE)
    }

    private class Group(val anchor: Prepared, val closed: Boolean, val index: Int = 0) {
        val members = ArrayList<SearchResult>()
        val prepared = ArrayList<Prepared>()
        val sourceIds = HashSet<String>()
        fun add(p: Prepared) { members.add(p.result); prepared.add(p); sourceIds.add(p.result.sourceId) }
    }

    /** Grupy ułożone po długości pierwszego filmu, żeby przy tysiącach wyników porównywać tylko te o podobnej długości. */
    private class ByLength(private val cfg: MergeConfig) {
        private val known = java.util.TreeMap<Int, MutableList<Group>>()
        private val unknown = ArrayList<Group>()

        fun add(g: Group) {
            val d = g.anchor.result.durationSec
            if (d > 0) known.getOrPut(d) { ArrayList(1) }.add(g) else unknown.add(g)
        }

        /** Grupy, do których może należeć film [p]; dokładną różnicę długości sprawdza [farApart]. */
        fun near(p: Prepared): Sequence<Group> {
            val d = p.result.durationSec
            val range = if (d <= 0 || cfg.criterion == MergeCriterion.NAME) known else (cfg.durationTolerance(d, d) * 5 / 4 + 2).let { known.subMap(d - it, true, d + it, true) }
            return range.values.asSequence().flatten() + unknown
        }
    }

    /** Szybkie odrzucenie po samej długości, zanim zaczniemy porównywać tytuły. */
    private fun farApart(a: Prepared, b: Prepared, cfg: MergeConfig): Boolean {
        val da = a.result.durationSec
        val db = b.result.durationSec
        return cfg.criterion != MergeCriterion.NAME && da > 0 && db > 0 && abs(da - db) > cfg.durationTolerance(da, db)
    }

    /**
     * Łączy grupy o prawie tej samej długości, których tytuły są podobne za słabo, żeby rozstrzygnąć same. Tylko między
     * różnymi stronami: gdy obie grupy mają filmy z jednej strony, ta strona pokazuje je jako dwa różne nagrania.
     */
    private fun joinByLength(groups: MutableList<Group>, cfg: MergeConfig) {
        if (cfg.criterion != MergeCriterion.BOTH) return
        val ordered = groups.filter { !it.closed && it.anchor.result.durationSec > 0 }.sortedBy { it.anchor.result.durationSec }
        val pairs = ArrayList<Triple<Float, Group, Group>>()
        for (i in ordered.indices) for (j in i + 1 until ordered.size) {
            // Niższy próg dotyczy tylko prawie tej samej długości (zapas na różnice między członkami grupy).
            val longer = ordered[j].anchor.result.durationSec
            if (longer - ordered[i].anchor.result.durationSec > 2 * max(2, longer / 200)) break
            val (first, second) = if (ordered[i].index < ordered[j].index) ordered[i] to ordered[j] else ordered[j] to ordered[i]
            if (first.sourceIds.none { it in second.sourceIds }) closeness(first, second, cfg)?.let { pairs += Triple(it, first, second) }
        }
        // Najpewniejsze pary najpierw; po połączeniu grupa ma więcej stron, więc kolejne sprawdzamy od nowa.
        val movedTo = HashMap<Group, Group>()
        fun current(g: Group): Group { var x = g; while (true) x = movedTo[x] ?: return x }
        for ((_, a, b) in pairs.sortedByDescending { it.first }) {
            val x = current(a)
            val y = current(b)
            if (x === y || x.sourceIds.any { it in y.sourceIds }) continue
            if ((x !== a || y !== b) && closeness(x, y, cfg) == null) continue
            val (kept, gone) = if (x.index < y.index) x to y else y to x
            gone.prepared.forEach { kept.add(it) }
            movedTo[gone] = kept
        }
        if (movedTo.isNotEmpty()) groups.removeAll { it in movedTo }
    }

    /** Najlepszy zapas nad progiem między członkami grup; null, gdy żadna para nie pasuje albo coś wyklucza połączenie. */
    private fun closeness(a: Group, b: Group, cfg: MergeConfig): Float? {
        var best: Float? = null
        for (x in a.prepared) for (y in b.prepared) {
            if (x.separated.isNotEmpty() && y.key in x.separated) return null
            val v = evaluate(x, y, cfg) ?: return null
            if (v.accepted && v.margin > (best ?: Float.NEGATIVE_INFINITY)) best = v.margin
        }
        return best
    }

    /** Najlepsza grupa dla [p] albo null. Każdy członek musi dać się pogodzić z [p] (bez sprzecznych numerów i długości). */
    private fun bestGroup(groups: Sequence<Group>, p: Prepared, cfg: MergeConfig): Group? {
        var best: Group? = null
        var bestMargin = Float.NEGATIVE_INFINITY
        for (g in groups) {
            if (g.closed || farApart(g.anchor, p, cfg)) continue
            if (p.separated.isNotEmpty() && g.prepared.any { it.key in p.separated }) continue
            // Ta sama strona bywa w grupie tylko wtedy, gdy pokazuje to samo nagranie dwa razy.
            if (p.result.sourceId in g.sourceIds && g.prepared.any { it.result.sourceId == p.result.sourceId && !repeatedOnSite(it, p, cfg) }) continue
            val anchor = evaluate(g.anchor, p, cfg) ?: continue
            if (anchor.score < anchor.threshold - CHAIN_SLACK) continue
            var margin = if (anchor.strong) anchor.margin else Float.NEGATIVE_INFINITY
            var rejected = false
            for (m in g.prepared) {
                if (m === g.anchor) continue
                val v = evaluate(m, p, cfg)
                if (v == null) { rejected = true; break }
                if (v.strong && v.margin > margin) margin = v.margin
            }
            if (rejected || margin == Float.NEGATIVE_INFINITY) continue
            if (margin > bestMargin || (margin == bestMargin && g.index < (best?.index ?: 0))) { best = g; bestMargin = margin }
        }
        return best
    }

    /**
     * Odciski bez zaślepek: ten sam obrazek przy co najmniej 3 filmach jednej strony („brak miniatury”, logo) nic nie mówi
     * o filmie, a łączyłby wszystkie takie pozycje.
     */
    private fun distinctive(results: List<SearchResult>, hashes: Map<String, ThumbHash>): Map<String, ThumbHash> {
        if (hashes.isEmpty()) return hashes
        val uses = HashMap<Pair<String, ThumbHash>, Int>()
        for (r in results) hashes[r.thumbUrl]?.let { uses.merge(r.sourceId to it, 1, Int::plus) }
        val repeated = uses.filterValues { it >= 3 }.keys.mapTo(HashSet()) { it.second }
        return if (repeated.isEmpty()) hashes else hashes.filterValues { it !in repeated }
    }

    private fun build(results: List<SearchResult>, cfg: MergeConfig, detached: Set<String>, hashes: Map<String, ThumbHash>, notSame: NotSame): List<Group> {
        val noiseBySource = HashMap<String, Set<String>>()
        val usable = distinctive(results, hashes)
        val prepared = results.map { r ->
            if (!cfg.enabled || r.url in detached) null
            else prepare(r, noiseBySource.getOrPut(r.sourceId) { siteNoise(r.sourceName) }, usable[r.thumbUrl]).also {
                if (notSame.size > 0) { it.key = NotSame.key(r.url); it.separated = notSame.partnersOf(r.url) }
            }
        }
        applyWeights(prepared.filterNotNull())
        val groups = ArrayList<Group>()
        val byLength = ByLength(cfg)
        results.forEachIndexed { i, r ->
            val p = prepared[i]
            if (p == null) {
                groups.add(Group(Prepared(r, emptyList(), FloatArray(0), emptySet(), emptySet(), emptySet(), null), closed = true).also { it.members.add(r); it.sourceIds.add(r.sourceId) })
                return@forEachIndexed
            }
            val best = bestGroup(byLength.near(p), p, cfg)
            if (best != null) best.add(p) else Group(p, closed = false, index = i).also { it.add(p); groups.add(it); byLength.add(it) }
        }
        if (cfg.enabled) joinByLength(groups, cfg)
        return groups
    }

    /**
     * Dzieli [results] na wiersze. [detached] to adresy wyników wyłączonych ze scalania („rozdziel grupę”): zostają osobno
     * i nie przyjmują innych. Wynik z tej samej strony co członek grupy wchodzi do niej tylko jako powtórka ([repeatedOnSite]). [hashes]: odciski miniatur
     * (adres miniatury → [ThumbHash]), jeśli już policzone. [notSame]: zapamiętane decyzje „to nie ten sam film”.
     */
    fun group(results: List<SearchResult>, cfg: MergeConfig, detached: Set<String> = emptySet(), hashes: Map<String, ThumbHash> = emptyMap(), notSame: NotSame = NotSame.EMPTY): List<ResultRow> =
        build(results, cfg, detached, hashes, notSame).map { g ->
            val rep = representative(g.members, cfg.preferredSourceId)
            ResultRow(rep, g.members.filter { it !== rep }.sortedByDescending { it.score }, key = g.members.first().url)
        }

    /**
     * Pary z różnych stron, które nie trafiły do jednej grupy, choć były blisko progu (do logu, żeby dostroić progi).
     * Linie bez adresów: wynik/próg, długości, odległość miniatur, strony i oba tytuły. Jeden tytuł zajmuje najwyżej
     * [perTitle] linii, żeby krótki, ogólny tytuł nie wyparł pozostałych par.
     */
    fun nearMisses(results: List<SearchResult>, cfg: MergeConfig, detached: Set<String> = emptySet(), hashes: Map<String, ThumbHash> = emptyMap(), notSame: NotSame = NotSame.EMPTY, limit: Int = 40, perTitle: Int = 3): List<String> {
        if (!cfg.enabled) return emptyList()
        val groups = build(results, cfg, detached, hashes, notSame)
        val groupOf = HashMap<SearchResult, Int>()
        val all = ArrayList<Prepared>()
        groups.forEachIndexed { gi, g -> g.prepared.forEach { groupOf[it.result] = gi; all += it } }
        val found = ArrayList<Triple<Float, Pair<String, String>, String>>()
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]
            val b = all[j]
            if (a.result.sourceId == b.result.sourceId || groupOf[a.result] == groupOf[b.result]) continue
            if (b.key in a.separated) continue
            val v = evaluate(a, b, cfg) ?: continue
            if (v.score < v.threshold - 0.2f) continue
            val thumb = if (a.hash != null && b.hash != null) a.hash.distance(b.hash).toString() else "-"
            // „group”: para pasuje, ale grupa jej nie przyjęła (inny członek, kotwica albo ta sama strona już w grupie).
            val why = if (v.accepted) "group" else "title"
            found += Triple(abs(v.margin), titleKey(a) to titleKey(b), String.format(java.util.Locale.ROOT, "%.2f<%.2f dur=%d/%d thumb=%s %s/%s (%s) | %s | %s",
                v.score, v.threshold, a.result.durationSec, b.result.durationSec, thumb, a.result.sourceName, b.result.sourceName, why,
                a.result.title.take(70), b.result.title.take(70)))
        }
        val used = HashMap<String, Int>()
        return found.sortedBy { it.first }.filter { (_, titles, _) ->
            val (x, y) = titles
            if ((used[x] ?: 0) >= perTitle || (used[y] ?: 0) >= perTitle) return@filter false
            used[x] = (used[x] ?: 0) + 1
            if (y != x) used[y] = (used[y] ?: 0) + 1
            true
        }.take(limit).map { it.third }
    }

    /**
     * Filmy bez długości, których długość może rozstrzygnąć o połączeniu: para z innej strony ma wynik najwyżej [margin]
     * od progu (po obu jego stronach). Od najbliższych progu; pary, w których brakuje tylko jednej długości, mają pierwszeństwo.
     */
    fun missingDurations(results: List<SearchResult>, cfg: MergeConfig, detached: Set<String> = emptySet(), hashes: Map<String, ThumbHash> = emptyMap(), notSame: NotSame = NotSame.EMPTY, margin: Float = 0.2f): List<SearchResult> {
        if (!cfg.enabled || cfg.criterion != MergeCriterion.BOTH) return emptyList()
        val all = build(results, cfg, detached, hashes, notSame).flatMap { it.prepared }
        val need = LinkedHashMap<SearchResult, Float>()
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]
            val b = all[j]
            val missing = listOf(a.result, b.result).filter { it.durationSec <= 0 }
            if (missing.isEmpty() || a.result.sourceId == b.result.sourceId || b.key in a.separated) continue
            val v = evaluate(a, b, cfg) ?: continue
            val distance = abs(v.margin)
            if (distance > margin) continue
            val rank = if (missing.size == 1) distance else distance + margin
            for (r in missing) need[r] = kotlin.math.min(need[r] ?: Float.MAX_VALUE, rank)
        }
        return need.entries.sortedBy { it.value }.map { it.key }
    }

    /**
     * Wyniki, których miniatury mogą rozstrzygnąć o połączeniu: para z różnych grup, której do progu brakuje najwyżej tyle,
     * o ile obniża go ta sama miniatura. Od najbliższych progu. Reszty miniatur nie trzeba porównywać.
     */
    fun missingThumbs(results: List<SearchResult>, cfg: MergeConfig, detached: Set<String> = emptySet(), hashes: Map<String, ThumbHash> = emptyMap(), notSame: NotSame = NotSame.EMPTY): List<SearchResult> {
        if (!cfg.enabled || cfg.criterion == MergeCriterion.DURATION) return emptyList()
        val groups = build(results, cfg, detached, hashes, notSame).map { g -> g.prepared.filter { it.result.thumbUrl.isNotEmpty() } }
        val need = LinkedHashMap<SearchResult, Float>()
        for (i in groups.indices) for (j in i + 1 until groups.size) for (a in groups[i]) for (b in groups[j]) {
            if ((a.hash != null && b.hash != null) || b.key in a.separated) continue
            if (a.result.sourceId == b.result.sourceId && !repeatedOnSite(a, b, cfg)) continue
            val v = evaluate(a, b, cfg) ?: continue
            val gap = -v.margin
            if (gap > THUMB_WEIGHT || v.score < MIN_THRESHOLD) continue
            for (p in listOf(a, b)) if (p.hash == null) need[p.result] = kotlin.math.min(need[p.result] ?: Float.MAX_VALUE, gap)
        }
        return need.entries.sortedBy { it.value }.map { it.key }
    }

    private fun titleKey(p: Prepared): String = p.stems.sorted().joinToString(" ")

    /**
     * Grupy, w których połączono wyraźnie różne tytuły (do logu, żeby wyłapać błędne scalenia): liczba wpisów i stron,
     * zakres długości i różne tytuły. Grupy o takich samych tytułach są pominięte.
     */
    fun describeGroups(rows: List<ResultRow>, limit: Int = 40): List<String> =
        rows.filter { it.sources > 1 }.mapNotNull { row ->
            val titles = row.members.distinctBy { m -> titleKey(prepare(m)) }
            if (titles.size < 2) return@mapNotNull null
            val known = row.members.map { it.durationSec }.filter { it > 0 }
            val range = if (known.isEmpty()) "-" else "${known.min()}..${known.max()}"
            "n=${row.sources} sites=${row.sites} dur=$range | " + titles.take(4).joinToString(" | ") { it.title.take(70) }
        }.take(limit)

    /** Reprezentant grupy: wynik z preferowanej strony, a w razie braku wynik o najlepszej trafności. */
    fun representative(members: List<SearchResult>, preferredSourceId: String): SearchResult =
        members.firstOrNull { preferredSourceId.isNotEmpty() && it.sourceId == preferredSourceId }
            ?: members.maxByOrNull { it.score } ?: members.first()
}
