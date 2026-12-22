package com.jhaiian.clint.browser.videosearch

/**
 * Odchudza kod pobranej strony, zanim trafi do odczytu: bez treści skryptów (poza danymi JSON-LD), stylów, komentarzy
 * i obrazków wpisanych w kod. Zostają same znaczniki, więc odczyt daje to samo, a tekstu jest zwykle kilka razy mniej.
 * Jedno przejście, bez wyrażeń regularnych i bez zależności od Androida.
 */
internal object PageSlim {
    private const val MIN_DATA = 200

    fun html(source: String): String {
        val out = StringBuilder(source.length / 2)
        var from = 0
        var i = 0
        while (true) {
            i = source.indexOf('<', i)
            if (i < 0) break
            if (source.startsWith("<!--", i)) {
                copy(source, from, i, out)
                val end = source.indexOf("-->", i + 4)
                // Niedomknięty komentarz przeglądarka czyta do końca strony.
                if (end < 0) return out.toString()
                from = end + 3
                i = from
                continue
            }
            val name = if (opens(source, i, "script")) "script" else if (opens(source, i, "style")) "style" else null
            if (name == null) { i++; continue }
            val body = tagEnd(source, i)
            if (body < 0) break
            val end = closing(source, body, name)
            if (name == "script" && source.substring(i, body).contains("ld+json", ignoreCase = true)) { i = end; continue }
            copy(source, from, body, out)
            from = end
            i = end
        }
        copy(source, from, source.length, out)
        return out.toString()
    }

    private fun opens(s: String, at: Int, name: String): Boolean =
        s.startsWith(name, at + 1, ignoreCase = true) && s.getOrNull(at + 1 + name.length).let { it == null || it == '>' || it == '/' || it.isWhitespace() }

    /** Miejsce za `>` znacznika; znak `>` w cudzysłowie go nie kończy. */
    private fun tagEnd(s: String, at: Int): Int {
        var quote = ' '
        for (i in at until s.length) {
            val ch = s[i]
            if (quote != ' ') { if (ch == quote) quote = ' ' }
            else if (ch == '>') return i + 1
            else if (ch == '"' || ch == '\'') quote = ch
        }
        return -1
    }

    private fun closing(s: String, from: Int, name: String): Int {
        var i = s.indexOf("</", from)
        while (i >= 0) {
            if (s.startsWith(name, i + 2, ignoreCase = true)) return i
            i = s.indexOf("</", i + 2)
        }
        return s.length
    }

    /** Przepisuje fragment, skracając adresy `data:…;base64,` do samego początku: to zaślepki, a nie miniatury. */
    private fun copy(source: String, from: Int, to: Int, out: StringBuilder) {
        val s = source.substring(from, to)
        var at = 0
        while (true) {
            val mark = s.indexOf(";base64,", at)
            if (mark < 0) break
            val start = mark + 8
            var end = start
            while (end < s.length && (s[end].isLetterOrDigit() || s[end] == '+' || s[end] == '/' || s[end] == '=' || s[end] == '%')) end++
            out.append(s, at, start)
            if (end - start < MIN_DATA) out.append(s, start, end)
            at = end
        }
        out.append(s, at, s.length)
    }
}
