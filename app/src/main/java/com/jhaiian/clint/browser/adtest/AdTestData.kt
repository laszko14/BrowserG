package com.jhaiian.clint.browser.adtest

import org.json.JSONArray
import org.json.JSONObject

/** Zgłoszenie ze strony. Pola jak w `ad_test.js`; czas [at] to zegar telefonu w ms, wspólny ze zdarzeniami aplikacji. */
internal class PageNote(
    val type: String,
    val at: Long,
    /** Serwer ramki, z której przyszło zgłoszenie; pusty dla samej strony. */
    val frame: String = "",
    val host: String = "",
    val link: String = "",
    val scripts: List<String> = emptyList(),
    val how: String = "",
    val kind: String = "",
    val place: String = "",
    val element: String = "",
    val layer: String = "",
    val share: Int = 0,
    val under: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val touch: Boolean = false,
    val refused: Boolean = false,
    val newWindow: Boolean = false,
    /** 0: karta testu, dalej numer okna z raportu. */
    val source: Int = 0
) {
    companion object {
        fun parse(item: JSONObject, source: Int) = PageNote(
            type = item.optString("t"),
            at = item.optLong("at"),
            frame = item.optString("frame"),
            host = item.optString("host"),
            link = item.optString("link"),
            scripts = item.optJSONArray("scripts").let { list -> if (list == null) emptyList() else (0 until list.length()).map(list::optString) },
            how = item.optString("how").ifEmpty { item.optString("what") }.ifEmpty { item.optString("type") },
            kind = item.optString("kind"),
            place = item.optString("place"),
            element = item.optString("el"),
            layer = item.optString("layer"),
            share = item.optInt("share"),
            under = item.optString("under"),
            width = item.optInt("w"),
            height = item.optInt("h"),
            touch = item.optBoolean("touch"),
            refused = item.optBoolean("refused"),
            newWindow = item.optBoolean("blank"),
            source = source
        )
    }
}

/** Żądania strony do jednego obcego serwera, licznik od początku testu. */
internal class HostTraffic(val host: String, val all: Int, val blocked: Int, val engineSaysAd: Boolean, val videoAd: Boolean, val types: List<String>) {
    companion object {
        fun parse(item: JSONObject) = HostTraffic(
            item.optString("host"), item.optInt("all"), item.optInt("blocked"), item.optBoolean("ad"), item.optBoolean("video"),
            item.optJSONArray("types").let { list: JSONArray? -> if (list == null) emptyList() else (0 until list.length()).map(list::optString) }
        )
    }
}

/** Co przeglądarka zrobiła z oknem. */
internal enum class WindowFate(val label: String, val opened: Boolean) {
    /** Dodatek dostał pierwszeństwo, więc nie było pytania. */
    OPENED_FOR_ADDONS("otwarte bez pytania", true),
    OPENED_SAME_SITE("otwarte bez pytania, bo to ta sama strona", true),
    ASKED("przeglądarka zapytała, bez odpowiedzi", false),
    ACCEPTED("przeglądarka zapytała, okno otwarte", true),
    DECLINED("przeglądarka zapytała, okno odrzucone", false),
    BLOCKED("zablokowane przez przeglądarkę", false)
}

/** [source]: kto je otworzył, 0 to karta testu, dalej numer okna. */
internal class WindowEvent(val at: Long, val host: String, val touch: Boolean, val source: Int = 0) {
    var fate = WindowFate.OPENED_SAME_SITE
    var blockReason = ""
    /** Kiedy zamknął je dodatek; 0, gdy nie zamknął. */
    var closedByAddonAt = 0L
    /** Kolejne serwery, przez które okno przeszło. */
    val route = mutableListOf<String>().apply { if (host.isNotEmpty()) add(host) }
}

/** Karta albo okno [source] samo przeszło na inną stronę albo próbowała otworzyć aplikację ([app] to początek adresu, np. „market”). */
internal class MoveEvent(val at: Long, val host: String, val touch: Boolean, val app: String = "", val source: Int = 0) {
    var fate = MoveFate.STAYED
}

internal enum class MoveFate(val label: String) {
    /** Karta nie zgłosiła nowej strony, np. dodatek przerwał wczytywanie. */
    STAYED("karta została na miejscu"),
    LOADED("strona się zmieniła"),
    STOPPED("zatrzymane przez przeglądarkę"),
    ADDON("zatrzymane przez dodatek")
}

internal class AdTestData(
    val page: String,
    val startedAt: Long,
    val endedAt: Long,
    val windows: List<WindowEvent>,
    val moves: List<MoveEvent>,
    val notes: List<PageNote>,
    val traffic: List<HostTraffic>,
    /** Czego test nie mógł zmierzyć; pusty, gdy wszystko działało. */
    val gap: String = "",
    val addonsFirst: Boolean = false,
    /** Włączona blokada podmiany karty. */
    val swapGuard: Boolean = true
)
