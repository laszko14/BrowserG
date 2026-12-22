package com.jhaiian.clint.browser.videosearch

import java.util.Locale

/** Czy tekst wskazuje szukaną osobę: na pewno, być może (np. odmiana, drugie imię) albo nie. */
internal enum class NameFit { NO, MAYBE, YES }

/**
 * Dokładne dopasowanie imienia i nazwiska, bez tolerancji literówek. Zapis łączny („krzysztofkrawczyk”), z dowolnym
 * znakiem rozdzielającym i w odwrotnej kolejności to ta sama osoba; samo imię albo podobne nazwisko już nie.
 */
internal object NameMatcher {
    /** Od tylu liter nazwa zapisana łącznie wewnątrz dłuższego słowa coś znaczy. */
    private const val JOINED_MIN = 8
    private val ENDINGS = setOf("a", "u", "y", "i", "e", "o", "em", "iem", "owi", "ie", "ej", "om", "ami", "ach")
    private val PEOPLE = Regex("\\s*(?:[,;&+/|]|(?<![\\p{L}\\p{N}])(?:ft|feat|featuring|and|with|vs|x|i|oraz)(?![\\p{L}\\p{N}])\\.?)\\s*", RegexOption.IGNORE_CASE)
    private val WORD = Regex("[\\p{L}\\p{N}]+")

    /** Szukana nazwa [name] w wolnym tekście, zwykle w tytule filmu. */
    fun title(name: String, text: String): NameFit {
        val p = VideoSearchMatcher.tokens(name)
        val t = VideoSearchMatcher.tokens(text)
        if (p.isEmpty() || t.isEmpty()) return NameFit.NO
        val joined = p.joinToString("")
        // Jedno słowo w tytule to za mało, żeby wiedzieć, że chodzi o tę osobę.
        if (p.size == 1) return if (joined in t) NameFit.MAYBE else NameFit.NO
        if (joined in t || follows(p, t) { a, b -> a == b }) return NameFit.YES
        if (p.size == 2) {
            if (follows(p.reversed(), t) { a, b -> a == b }) return NameFit.YES
            for (i in 0 until t.size - 2) if (t[i] == p[0] && t[i + 2] == p[1]) return if (t[i + 1].length == 1) NameFit.YES else NameFit.MAYBE
        }
        if (follows(p, t, ::inflected)) return NameFit.MAYBE
        return if (joined.length >= JOINED_MIN && t.any { joined in it }) NameFit.MAYBE else NameFit.NO
    }

    /** Szukana nazwa w polu osób: musi zgadzać się cała wartość albo jedna z osób wymienionych razem („A & B”, „A ft. B”). */
    fun person(name: String, value: String): NameFit {
        val whole = one(name, value)
        if (whole == NameFit.YES) return whole
        val parts = value.split(PEOPLE).filter { it.isNotBlank() }
        return if (parts.size < 2) whole else maxOf(whole, parts.maxOf { one(name, it) })
    }

    private fun one(name: String, value: String): NameFit {
        val p = VideoSearchMatcher.tokens(name)
        val t = VideoSearchMatcher.tokens(value)
        if (p.isEmpty() || t.isEmpty()) return NameFit.NO
        if (t.joinToString("") == p.joinToString("") || (p.size == 2 && t == p.reversed())) return NameFit.YES
        return if (p.size > 1 && t.size == p.size + 1 && t.first() == p.first() && t.last() == p.last()) NameFit.MAYBE else NameFit.NO
    }

    /**
     * Czy tytuł wymienia kogoś innego o tym samym imieniu albo nazwisku: obok jednej części nazwy stoi bezpośrednio inne
     * słowo wielką literą („Krzysztof Nowak”). Samo „Krzysztof” niczego nie przesądza. Wołać, gdy [title] dało NO.
     */
    fun someoneElse(name: String, text: String): Boolean {
        val p = VideoSearchMatcher.tokens(name)
        if (p.size < 2) return false
        val words = WORD.findAll(text).toList()
        val plain = words.map { VideoSearchMatcher.normalize(it.value) }
        fun surname(i: Int, gapFrom: Int, gapTo: Int): Boolean {
            val w = words.getOrNull(i)?.value ?: return false
            return text.substring(gapFrom, gapTo).isBlank() && w.length >= 3 && w[0].isUpperCase() && w.drop(1) == w.drop(1).lowercase(Locale.ROOT)
        }
        return words.indices.any { i ->
            (plain[i] == p.first() && i + 1 < words.size && surname(i + 1, words[i].range.last + 1, words[i + 1].range.first)) ||
                (plain[i] == p.last() && i > 0 && surname(i - 1, words[i - 1].range.last + 1, words[i].range.first))
        }
    }

    private fun follows(parts: List<String>, words: List<String>, same: (String, String) -> Boolean): Boolean =
        (0..words.size - parts.size).any { i -> parts.indices.all { same(parts[it], words[i + it]) } }

    /** Polska odmiana: „Krawczykiem”, „Anną”. Krótkich części nie odmieniamy, bo pasowałyby do innych słów. */
    private fun inflected(part: String, word: String): Boolean {
        if (part == word) return true
        val root = if (part.length > 4 && part.endsWith("a")) part.dropLast(1) else part
        return root.length >= 4 && word.startsWith(root) && word.substring(root.length) in ENDINGS
    }
}
