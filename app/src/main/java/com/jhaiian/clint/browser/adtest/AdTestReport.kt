package com.jhaiian.clint.browser.adtest

import java.util.Locale

/** Wnioski z zebranych danych i treść raportu. Bez Androida, żeby dało się to sprawdzić testem. */
internal class AdTestReport(private val data: AdTestData) {

    enum class Cause(val label: String) {
        ALONE("strona otworzyła okno sama, bez dotknięcia"),
        COVER("dotknięcie trafiło w niewidoczną nakładkę"),
        STOLEN_LINK("dotknięcie zwykłego linku zostało przejęte"),
        STOLEN_TAP("skrypt wykorzystał dotknięcie strony"),
        SWAP("dotknięcie linku przejęła reklama: link otworzyła w nowym oknie, żeby podmienić starą kartę"),
        LINK("zwykły link, który otwiera się w nowym oknie"),
        UNKNOWN("po dotknięciu, ale strona nie zdradziła, co je wykorzystało")
    }

    class Finding(val window: WindowEvent, val cause: Cause, val tap: PageNote?, val open: PageNote?) {
        /** Skrypt, który otworzył okno: najpierw obcy, a dopiero potem własny skrypt strony. */
        fun culprit(page: String): String? {
            val scripts = open?.scripts.orEmpty()
            return scripts.firstOrNull { !AdNetworks.sameSite(hostOf(it), page) && !AdNetworks.isLibrary(hostOf(it)) } ?: scripts.firstOrNull()
        }
    }

    private val taps = data.notes.filter { it.type == "scroll" }.map { Triple(it.at, it.frame, it.source) }.toSet().let { scrolls ->
        data.notes.filter { it.type == "tap" && Triple(it.at, it.frame, it.source) !in scrolls }
    }
    private val opens = data.notes.filter { it.type == "open" }

    val findings: List<Finding> = run {
        val free = opens.toMutableList()
        data.windows.map { window -> explain(window, free) }
    }

    /** Wywołania, po których żadne okno nie dotarło do przeglądarki: zatrzymał je dodatek albo sam silnik. */
    val stoppedEarly: List<PageNote> = opens.filter { open -> findings.none { it.open === open } && open.refused }

    val adHosts: List<HostTraffic> = data.traffic
        .filter { it.engineSaysAd || it.videoAd || AdNetworks.of(it.host)?.kind?.ad == true }
        .sortedByDescending { it.all }

    val visibleAds: List<PageNote> = data.notes.filter { it.source == 0 && it.type == "ad" && it.kind != "clear" && (it.width >= 50 && it.height >= 40) }
        .filterNot { it.kind == "frame" && AdNetworks.isLibrary(it.host) }
        .distinctBy { listOf(it.kind, it.element, it.host, it.width, it.height) }

    val covers: List<PageNote> = data.notes.filter { it.source == 0 && it.type == "ad" && it.kind == "clear" }.distinctBy { it.element }

    private fun explain(window: WindowEvent, free: MutableList<PageNote>): Finding {
        val open = free.filter { it.source == window.source && it.host == window.host && window.at - it.at in -OPEN_AFTER_MS..OPEN_BEFORE_MS }.minByOrNull { kotlin.math.abs(window.at - it.at) }
        open?.let(free::remove)
        val at = open?.at ?: window.at
        val tap = taps.filter { it.source == window.source && at - it.at in -TAP_AFTER_MS..TAP_BEFORE_MS }
            .let { near -> near.filter { it.frame == open?.frame }.ifEmpty { near } }.maxByOrNull { it.at }
        val touch = window.touch || open?.touch == true
        val ownLink = tap != null && tap.link.isNotEmpty() && AdNetworks.sameSite(tap.link, window.host)
        val cause = when {
            !touch -> Cause.ALONE
            tap == null -> if (open != null) Cause.STOLEN_TAP else Cause.UNKNOWN
            // Link pokazany na stronie, który otwiera dokładnie to, dokąd prowadzi, nie jest przejęciem dotknięcia.
            ownLink && tap.layer.isEmpty() -> if (open != null && data.moves.any { it.source == window.source && it.app.isEmpty() && (!it.touch || it.fate == MoveFate.STOPPED) && it.at - window.at in -OPEN_AFTER_MS..SWAP_MS }) Cause.SWAP else Cause.LINK
            tap.layer.isNotEmpty() -> Cause.COVER
            tap.link.isNotEmpty() -> Cause.STOLEN_LINK
            open != null -> Cause.STOLEN_TAP
            else -> Cause.UNKNOWN
        }
        return Finding(window, cause, tap, open)
    }

    /** Karta zmieniła stronę tuż obok otwarcia okna: reklama podmienia starą kartę, a film otwiera w nowej. */
    private fun swapped(move: MoveEvent) = move.app.isEmpty() &&
        (move.fate == MoveFate.STOPPED || !move.touch && data.windows.any { it.source == move.source && move.at - it.at in -OPEN_AFTER_MS..SWAP_MS })

    fun summary(): List<String> = buildList {
        val opened = findings.count { it.window.fate.opened }
        add(
            when {
                findings.isEmpty() && stoppedEarly.isEmpty() -> "Podczas testu strona nie próbowała otworzyć żadnego okna."
                else -> "Próby otwarcia okna: ${findings.size + stoppedEarly.size}. Otwarte: $opened, zatrzymane: ${findings.size + stoppedEarly.size - opened}."
            }
        )
        val ads = findings.filter { it.cause != Cause.LINK }
        ads.groupingBy { it.cause }.eachCount().maxByOrNull { it.value }?.let { (cause, count) -> add("Najczęstszy powód: ${cause.label} ($count z ${findings.size}).") }
        ads.mapNotNull { it.culprit(data.page) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.let { (script, _) -> add("Okna otwiera: ${scriptText(script)}.") }
        data.moves.filter { it.app.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { add("Próby otwarcia innej aplikacji: ${it.size}.") }
        val swaps = data.moves.filter(::swapped)
        if (swaps.isNotEmpty()) {
            val loaded = swaps.count { it.fate == MoveFate.LOADED }
            add("Próby podmiany karty na reklamę: ${swaps.size}, udane: $loaded.")
        }
        val networks = (adHosts.map { it.host } + swaps.map { it.host }).map { AdNetworks.of(it)?.name ?: it }.distinct()
        if (networks.isNotEmpty()) add("Sieci reklamowe: ${networks.take(5).joinToString()}${if (networks.size > 5) " i ${networks.size - 5} innych" else ""}.")
        val through = adHosts.filter { it.blocked < it.all }.size
        if (adHosts.isNotEmpty()) add("Serwery reklam: ${adHosts.size}, z tego całkiem zablokowane ${adHosts.size - through}.")
        if (visibleAds.isNotEmpty()) add("Obce ramki, banery i pływające okienka na stronie: ${visibleAds.size}.")
        if (data.gap.isNotEmpty()) add("Uwaga: ${data.gap}.")
    }

    /** Co można zrobić. Reguły są do sprawdzenia, bo strona może ich potrzebować do działania. */
    fun advice(): List<String> = buildList {
        val ads = findings.filter { it.cause != Cause.LINK }
        if (data.addonsFirst && ads.any { it.window.fate == WindowFate.OPENED_FOR_ADDONS }) {
            add("Okna otwierają się bez pytania, bo włączone jest „Pozwól rozszerzeniom obsługiwać wyskakujące okna”. Po wyłączeniu przeglądarka zapyta o każde.")
        }
        val site = AdNetworks.site(data.page)
        if (!data.swapGuard && data.moves.any(::swapped)) add("Włącz „Nie pozwalaj reklamom podmieniać karty” w ustawieniach.")
        val rules = buildList {
            if (ads.any { it.window.fate.opened && !AdNetworks.sameSite(it.window.host, data.page) }) add("*\$popup,3p,domain=$site")
            ads.mapNotNull { it.culprit(data.page) }.map(::hostOf).filter { !AdNetworks.sameSite(it, data.page) && !AdNetworks.isLibrary(it) }
                .distinct().forEach { add("||$it^") }
            adHosts.filter { it.blocked < it.all && AdNetworks.of(it.host)?.kind?.ad == true }.map { "||${AdNetworks.site(it.host)}^" }.forEach(::add)
            ads.filter { it.cause == Cause.COVER }.mapNotNull { finding -> finding.tap?.layer?.takeIf { finding.tap.frame.isEmpty() && ('#' in it || '.' in it) } }
                .distinct().forEach { add("$site##$it") }
        }.distinct().take(12)
        if (rules.isNotEmpty()) {
            add("Reguły do wypróbowania w uBlock Origin („Moje filtry”). Jeśli strona po nich nie działa, usuń ostatnio dodaną:")
            rules.forEach { add("    $it") }
        }
    }

    fun text(header: List<String>): String = buildString {
        fun section(title: String, lines: List<String>, empty: String? = null) {
            if (lines.isEmpty() && empty == null) return
            appendLine().appendLine(title)
            lines.ifEmpty { listOf(empty!!) }.forEach { appendLine(it) }
        }
        header.forEach { appendLine(it) }
        appendLine("Strona: ${data.page}")
        appendLine("Czas testu: ${time(data.endedAt)}")
        appendLine("W pliku są nazwy stron i serwerów, ale bez pełnych adresów, tytułów i ciasteczek.")
        section("PODSUMOWANIE", summary().map { "- $it" })
        section("CO MOŻNA ZROBIĆ", advice())
        section("OKNA", findings.flatMapIndexed(::describe), "żadnych prób")
        section("OKNA ZATRZYMANE PRZED PRZEGLĄDARKĄ (dodatek albo silnik)", stoppedEarly.map { "${time(it.at)}  ${it.host.ifEmpty { "bez adresu" }}, otwierał: ${scripts(it)}${inWindow(it.source)}" })
        section("ZMIANY STRONY W KARCIE I INNE APLIKACJE", data.moves.map { move ->
            val what = if (move.app.isNotEmpty()) "próba otwarcia aplikacji (${move.app}:)" else "przejście na ${named(move.host)}"
            "${time(move.at)}  $what${inWindow(move.source)}, ${if (move.touch) "po dotknięciu" else "bez dotknięcia"}" + (if (swapped(move)) ", tuż po otwarciu okna: podmiana na reklamę" else "") + if (move.app.isEmpty()) "; ${move.fate.label}" else ""
        })
        section("PYTANIA I ZGODY", data.notes.filter { it.type == "ask" }.map {
            val what = if (it.how == "notifications") "zgoda na powiadomienia" else "okienko strony (${it.how})"
            "${time(it.at)}  $what, wywołał: ${scripts(it)}${inWindow(it.source)}"
        })
        section("WIDOCZNE OBCE RAMKI, BANERY I PŁYWAJĄCE OKIENKA", visibleAds.map(::describeAd), "nie znaleziono")
        section("NIEWIDOCZNE NAKŁADKI (mogą być też częścią odtwarzacza)", covers.map { "${it.element}, ${it.width}x${it.height}" })
        section("SKRYPTY, KTÓRE SŁUCHAJĄ DOTKNIĘĆ CAŁEJ STRONY", data.notes.filter { it.source == 0 && it.type == "hook" }.groupBy { it.scripts.firstOrNull().orEmpty() to it.frame }.map { (key, list) ->
            scriptText(key.first) + ": " + list.map { it.how }.distinct().joinToString() + inFrame(key.second)
        })
        section("SERWERY REKLAM I ŚLEDZENIA", (adHosts + data.traffic.filter { AdNetworks.of(it.host)?.kind == AdKind.TRACKING }).map(::describeHost), "nie znaleziono")
        section("POZOSTAŁE OBCE SERWERY", data.traffic.filter { it !in adHosts && AdNetworks.of(it.host) == null }.sortedByDescending { it.all }.take(MAX_HOSTS).map(::describeHost))
        section("DOTKNIĘCIA", taps.take(MAX_TAPS).map { tap ->
            "${time(tap.at)}  ${tap.element}" + (if (tap.link.isNotEmpty()) ", link do ${tap.link}" else "") + coverText(tap) + inFrame(tap.frame) + inWindow(tap.source)
        })
    }

    private fun describe(index: Int, finding: Finding): List<String> = buildList {
        val window = finding.window
        val fate = if (window.fate == WindowFate.BLOCKED) "${window.fate.label} (${blockReason(window.blockReason)})" else window.fate.label
        add("${index + 1}. ${time(window.at)}  $fate" + (if (window.closedByAddonAt > 0) ", zamknięte przez dodatek o ${time(window.closedByAddonAt)}" else "") + if (window.source > 0) ", otworzyło je okno ${window.source}" else "")
        add("   Dokąd: " + window.route.ifEmpty { listOf("bez adresu") }.joinToString(" -> ") { if (it == "bez adresu") it else named(it) })
        add("   Dlaczego: ${finding.cause.label}")
        finding.open?.let { add("   Kto: ${scripts(it)}, sposób: ${it.how}${inFrame(it.frame)}") }
        finding.tap?.let { add("   Dotknięte: ${it.element}" + (if (it.link.isNotEmpty()) ", link do ${it.link}" else "") + coverText(it) + inFrame(it.frame)) }
    }

    private fun describeAd(ad: PageNote): String {
        val what = when (ad.kind) {
            "frame" -> "ramka z ${named(ad.host)}"
            "banner" -> "obrazek z linkiem do ${named(ad.host)}"
            else -> "pływające okienko"
        }
        val where = when (ad.place) {
            "cover" -> "zasłania stronę"
            "bottom" -> "przyklejone na dole"
            "top" -> "przyklejone u góry"
            else -> "w treści strony"
        }
        return "$what, ${ad.width}x${ad.height}, $where, ${ad.element}${inFrame(ad.frame)}"
    }

    private fun describeHost(item: HostTraffic): String {
        val network = AdNetworks.of(item.host)
        val what = listOfNotNull(
            network?.let { "${it.name}, ${it.kind.label}" },
            "adres reklamy wideo".takeIf { item.videoAd && network?.kind != AdKind.VIDEO },
            "silnik oznacza jako reklamę".takeIf { item.engineSaysAd && network == null }
        ).joinToString()
        val state = when (item.blocked) {
            0 -> "przeszły wszystkie"
            item.all -> "wszystkie zablokowane"
            else -> "zablokowane ${item.blocked}"
        }
        return item.host + (if (what.isEmpty()) "" else " ($what)") + ": żądania ${item.all}, $state; ${item.types.joinToString()}"
    }

    private fun coverText(tap: PageNote) =
        if (tap.layer.isEmpty()) "" else ", niewidoczna nakładka ${tap.layer} na ${tap.share}% ekranu" + if (tap.under.isEmpty()) "" else ", pod nią ${tap.under}"

    private fun inWindow(source: Int) = if (source == 0) "" else ", w oknie $source"
    private fun inFrame(frame: String) = if (frame.isEmpty()) "" else ", w ramce $frame"
    private fun scripts(note: PageNote) = note.scripts.ifEmpty { listOf("") }.joinToString(" <- ", transform = ::scriptText)
    private fun named(host: String) = AdNetworks.of(host)?.let { "$host (${it.name})" } ?: host

    private fun scriptText(script: String): String {
        val host = hostOf(script)
        return when {
            script.isEmpty() -> "nieznany skrypt"
            script == data.page -> "kod wpisany w samą stronę"
            AdNetworks.sameSite(host, data.page) -> "$script (własny skrypt strony)"
            else -> script + (AdNetworks.of(host)?.let { " (${it.name})" } ?: "")
        }
    }

    private fun time(at: Long): String = ((at - data.startedAt).coerceAtLeast(0) / 1000).let { String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60) }

    companion object {
        private const val OPEN_BEFORE_MS = 3000L
        private const val OPEN_AFTER_MS = 500L
        private const val TAP_BEFORE_MS = 3000L
        private const val TAP_AFTER_MS = 50L
        private const val SWAP_MS = 5000L
        private const val MAX_HOSTS = 60
        private const val MAX_TAPS = 60

        fun hostOf(script: String) = script.substringBefore('/')

        fun blockReason(reason: String) = when (reason) {
            "NO_USER_GESTURE" -> "strona nie czekała na dotknięcie"
            "REPEATED_WINDOW" -> "drugie takie samo okno"
            "SAME_TAB" -> "film otwiera się w tej samej karcie"
            "PAGE_COPY" -> "kopia tej samej strony"
            "FULLSCREEN_GUARD" -> "trwał pełny ekran"
            "FULLSCREEN_EXIT_GUARD" -> "tuż po wyjściu z pełnego ekranu"
            "NOT_TAKEN" -> "pełny ekran albo otwarcie w innej aplikacji"
            "EMPTY_URI", "ABOUT_BLANK" -> "puste okno bez adresu"
            else -> "karta była zamykana"
        }
    }
}
