package com.jhaiian.clint.extensions

/**
 * Blokery reklam, którym przeglądarka może oddać decyzję o wyskakujących oknach.
 *
 * Same uprawnienia nie wystarczą: `webRequestBlocking` mają też Violentmonkey, Tampermonkey, Bitwarden i NoScript,
 * a one nie zamykają okien z reklamami. Dodatku spoza listy nie uznajemy za bloker, więc przeglądarka pyta o okno.
 */
internal object ContentBlockers {
    private const val BLOCKING_PERMISSION = "webRequestBlocking"

    // Identyfikatory z addons.mozilla.org.
    private val ids = setOf(
        "uBlock0@raymondhill.net",
        "adnauseam@rednoise.org",
        "adguardadblocker@adguard.com",
        "{d10d0bf8-f5b5-c8b4-a8b2-2b9879e08c5d}", // Adblock Plus
        "jid1-NIfFY2CA8fy1tg@jetpack", // AdBlock
        "adblockultimate@adblockultimate.net",
        "firefox@ghostery.com"
    )

    fun handlesPopups(id: String, permissions: Collection<String>): Boolean =
        id in ids && BLOCKING_PERMISSION in permissions
}
