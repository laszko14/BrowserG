package com.jhaiian.clint.browser.videosearch

/**
 * Stałe części strony (stopka, nagłówek, menu) w kodzie strony filmu. Ich linki do aktorek i tagów są takie same przy każdym
 * filmie, więc o filmie nic nie mówią. Bez zależności od Androida.
 */
internal object PageFrame {
    private val TAG = Regex("<(/?)(article|main|footer|header|nav|div|ul|section|aside)\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>", RegexOption.IGNORE_CASE)
    private val FOOTER = Regex("(?:^|[\\s_-])footer(?:[\\s_-]|$)", RegexOption.IGNORE_CASE)
    private val CRUMBS = Regex("breadcrumb|crumbs|tag|categor|model|actor|actress", RegexOption.IGNORE_CASE)

    /**
     * [html] bez stałych części. Stopka lub nagłówek wewnątrz `<article>` albo `<main>` należą do filmu (WordPress ma tam tagi),
     * więc zostają, tak samo jak nagłówek strony z tytułem filmu i menu, które opisuje film (okruszki, lista tagów).
     */
    fun own(html: String): String {
        val tags = TAG.findAll(html).toList()
        val out = StringBuilder(html.length)
        var from = 0
        var inside = 0
        var i = 0
        while (i < tags.size) {
            val t = tags[i]
            val name = t.groupValues[2].lowercase()
            val closing = t.groupValues[1].isNotEmpty()
            if (name == "article" || name == "main") {
                inside = maxOf(0, inside + if (closing) -1 else 1)
                i++
                continue
            }
            if (closing || inside > 0 || !fixed(name, t.groupValues[3])) { i++; continue }
            var depth = 1
            var j = i + 1
            while (j < tags.size) {
                if (tags[j].groupValues[2].equals(name, ignoreCase = true)) depth += if (tags[j].groupValues[1].isEmpty()) 1 else -1
                if (depth == 0) break
                j++
            }
            // Stopka jest na końcu, więc niedomknięta (ucięty kod) sięga do końca. Inna niedomknięta część zostaje.
            if (j == tags.size && name != "footer") { i++; continue }
            val end = if (j == tags.size) html.length else tags[j].range.last + 1
            if (name == "header" && html.substring(t.range.first, end).contains("<h1", ignoreCase = true)) { i++; continue }
            out.append(html, from, t.range.first).append(' ')
            from = end
            i = if (j == tags.size) j else j + 1
        }
        return out.append(html, from, html.length).toString()
    }

    private fun fixed(name: String, attributes: String): Boolean {
        val a = DurationReader.attributes(attributes)
        val names = a["class"].orEmpty() + " " + a["id"].orEmpty()
        return when (name) {
            "footer", "header" -> true
            "nav" -> !CRUMBS.containsMatchIn(names)
            else -> FOOTER.containsMatchIn(names)
        }
    }
}
