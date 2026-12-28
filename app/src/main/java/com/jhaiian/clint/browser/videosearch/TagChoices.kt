package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Tagi i słowa z tytułów ([words], zapis: [WordPick]) wybrane do zawężania listy, z których wystarczy jedno, i tagi wykluczone ([excluded], film nie może mieć żadnego). */
internal data class TagChoice(val wanted: List<String> = emptyList(), val excluded: List<String> = emptyList(), val words: List<String> = emptyList()) {
    val isEmpty: Boolean get() = wanted.isEmpty() && excluded.isEmpty() && words.isEmpty()

    /** Dotknięcie tagu: wybrany wraca do zwykłych, a wykluczony i zwykły staje się wybranym. */
    fun toggled(name: String): TagChoice = if (has(wanted, name)) copy(wanted = without(wanted, name)) else copy(wanted = wanted + name, excluded = without(excluded, name))

    /** Małe „×” przy tagu: wyklucza go, a przy wykluczonym cofa wykluczenie. */
    fun excluding(name: String): TagChoice = if (has(excluded, name)) copy(excluded = without(excluded, name)) else copy(wanted = without(wanted, name), excluded = excluded + name)

    /** „Zaznacz wszystko” i „Odznacz wszystko”. */
    fun adding(names: List<String>): TagChoice = names.fold(this) { c, n -> if (has(c.wanted, n)) c else c.toggled(n) }
    fun dropping(names: List<String>): TagChoice = copy(wanted = names.fold(wanted, ::without))

    /** Wybór słowa z tytułu; początek słowa zastępuje wybrane wcześniej słowa, które obejmuje. */
    fun toggledWord(stored: String): TagChoice = WordPick(stored).let { w ->
        val rest = words.filter { WordPick(it).key != w.key }
        copy(words = if (rest.size < words.size) rest else rest.filterNot { w.covers(WordPick(it)) } + stored)
    }

    private fun has(list: List<String>, name: String) = TagIndex.key(name).let { k -> list.any { TagIndex.key(it) == k } }
    private fun without(list: List<String>, name: String) = TagIndex.key(name).let { k -> list.filter { TagIndex.key(it) != k } }
}

/** Wybór tagów zapamiętany dla szukanej aktorki. Znika razem z jej wpisami w historii szukania. */
internal object TagChoices {
    const val PREF = "video_search_tag_choices"
    private const val MAX = 100

    /** Klucz szukania: aktorki niezależnie od kolejności i reszty zapytania; null, gdy to nie jest szukanie aktorki. */
    fun key(form: SearchForm): String? = form.people.map { VideoSearchMatcher.normalize(it) }.sorted().joinToString("|").ifEmpty { null }

    fun get(raw: String?, key: String): TagChoice = runCatching {
        val o = JSONObject(raw ?: return TagChoice()).optJSONObject(key) ?: return TagChoice()
        TagChoice(VideoSearchPrefs.strings(o.optJSONArray("t")), VideoSearchPrefs.strings(o.optJSONArray("x")), VideoSearchPrefs.strings(o.optJSONArray("w")))
    }.getOrDefault(TagChoice())

    /** Najdawniej zmieniane wybory odpadają powyżej [MAX]. */
    fun put(raw: String?, key: String, choice: TagChoice): String {
        val root = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
        root.remove(key)
        if (!choice.isEmpty) root.put(key, JSONObject().put("t", JSONArray(choice.wanted)).put("x", JSONArray(choice.excluded)).put("w", JSONArray(choice.words)).put("at", System.currentTimeMillis()))
        while (root.length() > MAX) root.remove(root.keys().asSequence().minBy { root.optJSONObject(it)?.optLong("at") ?: 0L })
        return root.toString()
    }

    fun load(prefs: SharedPreferences, form: SearchForm): TagChoice = key(form)?.let { get(prefs.getString(PREF, null), it) } ?: TagChoice()

    fun save(prefs: SharedPreferences, form: SearchForm, choice: TagChoice) {
        val key = key(form) ?: return
        prefs.edit().putString(PREF, put(prefs.getString(PREF, null), key, choice)).apply()
    }
}
