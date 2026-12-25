package com.jhaiian.clint.browser.adtest

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Rodzaj obcego serwera. [ad]: serwer liczy się jako reklama, a nie tylko śledzenie. */
internal enum class AdKind(val label: String, val ad: Boolean = true) {
    WINDOWS("reklamy w nowych oknach"),
    BANNERS("banery i reklamy na stronie"),
    VIDEO("reklamy przed filmem"),
    CAMS("reklamy serwisów z kamerkami"),
    TRACKING("śledzenie", ad = false)
}

internal class AdNetwork(val name: String, val kind: AdKind)

/** Znane sieci reklamowe po adresie serwera. Brak na liście nie znaczy, że serwer jest uczciwy: okna często mają losowe adresy. */
internal object AdNetworks {
    private val known: Map<String, AdNetwork> = buildMap {
        fun add(name: String, kind: AdKind, vararg hosts: String) = AdNetwork(name, kind).let { network -> hosts.forEach { put(it, network) } }
        add("PopAds", AdKind.WINDOWS, "popads.net", "popadscdn.net")
        add("PopCash", AdKind.WINDOWS, "popcash.net")
        add("PropellerAds / Monetag", AdKind.WINDOWS, "propellerads.com", "propellerclick.com", "onclickads.net", "onclkds.com", "monetag.com")
        add("Adsterra", AdKind.WINDOWS, "adsterra.com", "adsterratools.com", "highperformanceformat.com", "effectivegatecpm.com", "profitablecpmrate.com", "highcpmgate.com", "profitableratecpm.com")
        add("HilltopAds", AdKind.WINDOWS, "hilltopads.com", "hilltopads.net")
        add("Clickadu", AdKind.WINDOWS, "clickadu.com", "clickadu.net")
        add("AdMaven", AdKind.WINDOWS, "ad-maven.com", "admaven.com")
        add("Adcash", AdKind.WINDOWS, "adcash.com", "acscdn.com")
        add("PlugRush", AdKind.WINDOWS, "plugrush.com")
        add("ExoClick", AdKind.BANNERS, "exoclick.com", "exosrv.com", "exdynsrv.com", "realsrv.com", "magsrv.com", "pemsrv.com", "opoxv.com", "exacdn.com", "smartfloralab.com")
        add("TrafficStars", AdKind.BANNERS, "trafficstars.com", "tsyndicate.com")
        add("JuicyAds", AdKind.BANNERS, "juicyads.com", "jads.co")
        add("TrafficJunky", AdKind.BANNERS, "trafficjunky.com", "trafficjunky.net")
        add("EroAdvertising", AdKind.BANNERS, "eroadvertising.com", "ero-advertising.com")
        add("TrafficFactory", AdKind.BANNERS, "trafficfactory.biz")
        add("Twinred", AdKind.BANNERS, "twinred.com", "twinrdsrv.com")
        add("Google Ads", AdKind.BANNERS, "doubleclick.net", "googlesyndication.com", "googleadservices.com")
        add("Taboola", AdKind.BANNERS, "taboola.com")
        add("Outbrain", AdKind.BANNERS, "outbrain.com")
        add("MGID", AdKind.BANNERS, "mgid.com")
        add("Criteo", AdKind.BANNERS, "criteo.com", "criteo.net")
        add("Xandr", AdKind.BANNERS, "adnxs.com")
        add("Amazon Ads", AdKind.BANNERS, "amazon-adsystem.com")
        add("inna giełda reklam", AdKind.BANNERS, "pubmatic.com", "rubiconproject.com", "openx.net", "adform.net", "smartadserver.com", "revcontent.com", "a-ads.com")
        add("Google IMA", AdKind.VIDEO, "imasdk.googleapis.com")
        add("Chaturbate", AdKind.CAMS, "chaturbate.com")
        add("Stripchat", AdKind.CAMS, "stripchat.com", "strpst.com", "whitetrafsa.com")
        add("BongaCams", AdKind.CAMS, "bongacams.com")
        add("LiveJasmin", AdKind.CAMS, "livejasmin.com", "awempire.com")
        add("Google Analytics", AdKind.TRACKING, "google-analytics.com", "googletagmanager.com", "analytics.google.com")
        add("Yandex Metrica", AdKind.TRACKING, "mc.yandex.ru", "mc.yandex.com")
        add("inne statystyki", AdKind.TRACKING, "hotjar.com", "clarity.ms", "histats.com", "scorecardresearch.com", "statcounter.com")
    }

    /** Serwery bibliotek i zwykłych usług: skrypt stamtąd nie jest winny, nawet gdy pośredniczy w otwarciu okna. */
    private val libraries = listOf("cloudflare.com", "jsdelivr.net", "unpkg.com", "jquery.com", "gstatic.com", "googleapis.com", "bootstrapcdn.com", "google.com")

    fun of(host: String): AdNetwork? = suffixes(host).firstNotNullOfOrNull(known::get)

    fun isLibrary(host: String): Boolean = suffixes(host).any { it in libraries }

    private fun suffixes(host: String) = generateSequence(host) { it.substringAfter('.', "").takeIf(String::isNotEmpty) }

    private val SECOND_LEVEL = setOf("co", "com", "org", "net", "gov", "edu", "ac")

    /** Domena bez subdomeny, np. „a.b.example.co.uk” -> „example.co.uk”. */
    fun site(host: String): String = try {
        "https://$host/".toHttpUrlOrNull()?.topPrivateDomain() ?: host
    } catch (_: IllegalStateException) {
        // Lista domen OkHttp jest zasobem Androida, którego nie ma np. w testach.
        val parts = host.split('.')
        val short = parts.size > 2 && parts.last().length == 2 && parts[parts.size - 2] in SECOND_LEVEL
        parts.takeLast(if (short) 3 else 2).joinToString(".")
    }

    fun sameSite(a: String, b: String): Boolean = a.isNotEmpty() && b.isNotEmpty() && site(a) == site(b)
}
