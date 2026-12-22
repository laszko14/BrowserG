package com.jhaiian.clint.browser.videosearch

/** Ocena listy odczytanej z karty bez obrazków: czy nie brakuje w niej miniatur. Czyste funkcje. */
internal object LightPage {
    /** [thumbs]: ile z [items] pozycji ma własną miniaturę (adres powtórzony co najmniej 3 razy to zaślepka). */
    data class Quality(val items: Int, val thumbs: Int)

    fun quality(images: List<String>): Quality {
        val uses = images.groupingBy { it }.eachCount()
        return Quality(images.size, images.count { it.isNotEmpty() && uses.getValue(it) < 3 })
    }

    /** Pusta lista albo ponad 30% pozycji bez własnej miniatury (przy co najmniej 5 pozycjach). */
    fun suspicious(q: Quality): Boolean = q.items == 0 || (q.items >= 5 && (q.items - q.thumbs) * 10 > q.items * 3)

    /** Czy pełne wczytanie dało wyraźnie więcej: filmy zamiast pustej listy albo o ponad 10 punktów procentowych więcej miniatur. */
    fun better(full: Quality, light: Quality): Boolean = when {
        full.items == 0 -> false
        light.items == 0 -> true
        else -> full.thumbs.toDouble() / full.items - light.thumbs.toDouble() / light.items > 0.1
    }
}
