package com.jhaiian.clint.browser.videosearch

import java.util.Locale

/** Opis albo tytuł jednego filmu przygotowany do wielu porównań. */
internal class DescriptionText(val text: String) {
    // Liczone dopiero przy pierwszym porównaniu, czasem z dwóch wątków naraz.
    val plain: String by lazy(LazyThreadSafetyMode.PUBLICATION) { " ${VideoSearchMatcher.normalize(text)} " }
}

/**
 * Słowo z tytułu lub opisu wybrane do zawężania listy. [stored]: „hamulec” to dokładnie to słowo, a „ham*” każde, które ma w sobie te litery, także w środku („łyżkahamłyżka”).
 * Kilka słów musi stać obok siebie. Bez zależności od Androida.
 */
internal class WordPick(val stored: String) {
    private val open = stored.endsWith(ANY)
    private val parts = VideoSearchMatcher.tokens(stored)
    private val pattern = Regex(if (open) " [^ ]*" + parts.joinToString("[^ ]* [^ ]*") else " ${parts.joinToString(" ")} ")
    val key: String = parts.joinToString(" ") + if (open) ANY else ""
    val label: String = if (open) "…" + stored.dropLast(1) + "…" else stored
    val isEmpty: Boolean get() = parts.isEmpty()

    fun fits(about: DescriptionText): Boolean = !isEmpty && if (open && parts.size == 1) parts[0] in about.plain else pattern.containsMatchIn(about.plain)

    /** Czy słowo [name] zaczyna się od wpisanych liter; takie są wyżej na liście. */
    fun starts(name: String): Boolean = parts.isNotEmpty() && VideoSearchMatcher.normalize(name).startsWith(parts[0])

    /** Czy to słowo obejmuje też [other], np. „…ham…” obejmuje „hamulec”. */
    fun covers(other: WordPick): Boolean = open && other.parts.size == parts.size && parts.indices.all { parts[it] in other.parts[it] }

    /** Pasujące słowa opisu tak, jak je zapisano, małymi literami. */
    fun found(about: DescriptionText): Sequence<String> {
        if (!fits(about)) return emptySequence()
        val words = WordIndex.words(about.text)
        val plain = words.map { VideoSearchMatcher.normalize(it) }
        return (0..words.size - parts.size).asSequence()
            .filter { i -> parts.indices.all { if (open) parts[it] in plain[i + it] else plain[i + it] == parts[it] } }
            .map { i -> words.subList(i, i + parts.size).joinToString(" ") }
    }

    companion object {
        const val ANY = "*"
        private const val MIN_LETTERS = 2

        /** Wpisany tekst jako część słowa; null, gdy jest za krótki. */
        fun part(typed: String): WordPick? =
            if (VideoSearchMatcher.normalize(typed).length < MIN_LETTERS) null else WordPick(WordIndex.words(typed).joinToString(" ") + ANY).takeUnless { it.isEmpty }
    }
}

/** Słowa z tytułów i opisów znalezionych filmów. Bez zależności od Androida. */
internal object WordIndex {
    private val BETWEEN = Regex("[^\\p{L}\\p{M}\\p{N}]+")
    private const val MAX = 100

    fun words(text: String): List<String> = text.lowercase(Locale.ROOT).split(BETWEEN).filter { it.isNotEmpty() }

    /** Słowa z wpisanymi literami [typed] i liczbą pozycji listy: najpierw te, które się od nich zaczynają, potem od najczęstszych. [rows]: tytuły i opisy każdej pozycji. */
    fun find(rows: List<List<DescriptionText>>, typed: WordPick): List<TagCount> {
        val names = HashMap<String, HashMap<String, Int>>()
        rows.forEach { row ->
            row.flatMap { typed.found(it) }.distinctBy { VideoSearchMatcher.normalize(it) }.forEach { w -> names.getOrPut(VideoSearchMatcher.normalize(w)) { HashMap() }.merge(w, 1, Int::plus) }
        }
        return names.values.map { forms -> TagCount(forms.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key, forms.values.sum()) }
            .sortedWith(compareByDescending<TagCount> { typed.starts(it.name) }.thenByDescending { it.count }.thenBy { it.name }).take(MAX)
    }
}
