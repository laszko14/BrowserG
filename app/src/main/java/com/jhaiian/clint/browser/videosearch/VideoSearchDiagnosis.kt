package com.jhaiian.clint.browser.videosearch

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Co wiadomo o pierwszej stronie wyników, z której nie ma żadnego pasującego filmu. Bez adresów i treści strony. */
internal data class PageFacts(
    /** Kod HTTP albo 0, gdy nieznany. */
    val code: Int,
    /** Serwer oznaczył odpowiedź jako wyzwanie dla przeglądarki. */
    val challenge: Boolean,
    val title: String,
    val query: String,
    /** Liczba kafelków z filmami, także niepasujących do zapytania. */
    val items: Int,
    /** Okno zasłaniające stronę: „age”, „consent” albo puste. */
    val gate: String,
    /** Strona sama pisze, że nic nie znalazła. */
    val noResults: Boolean
)

/** Rozpoznanie, dlaczego strona nie dała wyników. Czyste funkcje. */
internal object PageDiagnosis {
    private val BLOCK_TITLE = Regex(
        "(just a moment|attention required|access denied|forbidden|captcha|verify you are human|are you a robot|ddos|cloudflare|too many requests|^\\s*(403|429)\\b)",
        RegexOption.IGNORE_CASE
    )

    /** Czy tytuł wygląda na stronę blokady; słowa zapytania się nie liczą, bo strony wpisują je do tytułu. */
    fun blockedTitle(title: String, query: String): Boolean {
        val rest = if (query.isBlank()) title else title.replace(query.trim(), " ", ignoreCase = true)
        return BLOCK_TITLE.containsMatchIn(rest)
    }

    fun explain(f: PageFacts): StopReason = when {
        f.challenge || f.code == 429 -> StopReason.BLOCKED
        // Kafelki są, tylko żaden nie pasuje: strona działa i podsuwa inne filmy.
        f.items > 0 -> StopReason.NO_RESULTS
        f.code == 401 || f.code == 403 || blockedTitle(f.title, f.query) -> StopReason.BLOCKED
        // Wyraźny komunikat strony jest pewniejszy niż okno, które pokazuje się przy każdym wejściu.
        f.noResults -> StopReason.NO_RESULTS
        f.gate == "age" -> StopReason.AGE
        f.gate == "consent" -> StopReason.CONSENT
        f.code >= 400 -> StopReason.SITE_ERROR
        else -> StopReason.UNKNOWN_LAYOUT
    }
}

/** Przerwa w odpytywaniu strony: do kiedy ([until], ms) i która z rzędu ([level]). */
internal data class Cooldown(val until: Long, val level: Int)

/** Jak długo nie pytać strony, która odmówiła. Czyste funkcje; ręczne „Ponów” zawsze omija przerwę. */
internal object Cooldowns {
    private const val MINUTE = 60_000L
    const val MAX_MS = 60 * MINUTE
    private const val MIN_MS = 10_000L
    /** Kolejne przerwy przy przeciążeniu (429) bez podanego czasu. */
    private val STEPS = longArrayOf(3 * MINUTE, 10 * MINUTE, 30 * MINUTE)
    /** Po tylu ms spokoju od końca przerwy liczymy od nowa. */
    private const val FORGET_MS = 2 * 60 * MINUTE

    /** Następna przerwa po odmowie; null, gdy kod [code] nie jest odmową (brak odpowiedzi i brak sieci nie karzą strony). */
    fun next(previous: Cooldown?, code: Int, challenge: Boolean, retryAfter: String, now: Long): Cooldown? {
        if (!challenge && code != 429 && code != 403 && code != 503) return null
        val asked = parseRetryAfter(retryAfter, now)
        if (code == 503 && !challenge && asked == null) return null
        val level = if (previous != null && now - previous.until < FORGET_MS) previous.level + 1 else 0
        val length = when {
            asked != null -> asked.coerceIn(MIN_MS, MAX_MS)
            challenge -> MAX_MS
            code == 429 -> STEPS[level.coerceAtMost(STEPS.size - 1)]
            else -> STEPS[0]
        }
        return Cooldown(now + length, level)
    }

    /** Czy przerwa trwa; wpis z zegara przestawionego do przodu nie blokuje dłużej niż [MAX_MS]. */
    fun active(c: Cooldown?, now: Long): Boolean = c != null && c.until > now && c.until - now <= MAX_MS

    /** Nagłówek `Retry-After`: liczba sekund albo data; wynik w ms od teraz. Null, gdy go nie ma lub jest niezrozumiały. */
    fun parseRetryAfter(value: String, now: Long): Long? {
        val text = value.trim()
        if (text.isEmpty()) return null
        text.toLongOrNull()?.let { return if (it in 0..86_400) it * 1000 else if (it > 0) MAX_MS else null }
        val at = runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull() ?: return null
        return (at - now).coerceAtLeast(0)
    }
}
