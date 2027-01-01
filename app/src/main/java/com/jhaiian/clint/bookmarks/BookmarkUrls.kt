package com.jhaiian.clint.bookmarks

import java.net.URI
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://")

/** Adres wpisany lub wklejony przez użytkownika w postaci, którą panel umie otworzyć; null, gdy to nie jest adres strony. */
internal fun normalizeBookmarkInput(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val scheme = SCHEME.find(text)?.groupValues?.get(1)
    val url = when (scheme?.lowercase()) {
        null -> "https://$text"
        "http", "https" -> scheme.lowercase() + text.substring(scheme.length)
        else -> return null
    }
    val parsed = url.toHttpUrlOrNull() ?: return null
    // Znaki, których nie przyjmuje URI (np. „|”), trzeba zakodować, inaczej panel nie otworzy zakładki.
    return if (runCatching { URI(url).rawAuthority }.getOrNull().isNullOrBlank()) parsed.toUri().toString() else url
}
