package com.jhaiian.clint.browser.markers

import org.json.JSONObject

fun main() {
    val origin = "https://marker.invalid"
    val route = "$origin/list/"
    val cover = "$origin/video/blue-film-123"
    val fav = "$origin/video/favourite"
    val post = "$origin/film-picture/"
    var failures = 0

    fun expect(name: String, ok: Boolean, evidence: String = "") {
        println((if (ok) "PASS " else "FAIL ") + name + if (evidence.isEmpty()) "" else " $evidence")
        if (!ok) failures++
    }

    fun resolve(
        url: String,
        proof: Any = "EXACT_ONLY",
        id: Any? = null,
        related: Any? = null,
        page: String? = route
    ): VideoMarkerResolver.Resolution {
        val fields = mutableMapOf<String, Any>("target" to url, "proof" to proof)
        if (id != null) fields["videoId"] = id
        if (related != null) fields["relatedId"] = related
        return VideoMarkerResolver.resolve(JSONObject(fields), VideoMarkerResolver.target(page))
    }

    val gold = listOf(
        cover to "b9fd16f99def30f85a00b0d740ccb37da840f1f17719860df5453590f02085e0",
        fav to "d39ab18f13a069b09eb1baeb460650eec3949dae226345e248a8adbb6d8df470",
        post to "c6c0a65499985b144db81975e46c0afef2fa4ef39bc896c05eafa5f347241d2f",
        "$origin:444/video/A%2FB?part=1&label=A+B&tag=z&tag=y#!scene%2F2" to
            "02a2d65acd15be3a01a96e9fa05072f092c2f2eeed135f52285b994eb22a6d02",
        "https://www.youtube.com/watch?v=abcdefghijk&t=45#chapter2" to
            "4ee64954d6cf7922824accde8da2adc69de65bf746429c0198abc08a27191026",
        "https://other.invalid/film-picture/" to "1b29dd4602df6c02a90f97055a0a112319d4a416222c9f3ce39b3be2b24e5659",
        "$cover/" to "41ce0a2e69b51f69c154c6f9bbfa72fe382c61aba3d66d9791269b10be23b849"
    )
    for ((index, vector) in gold.withIndex()) {
        val actual = resolve(vector.first).candidate?.key
        expect("M06 golden ${index + 1}", actual == "v1:${vector.second}", actual ?: "no key")
    }

    val coverStrong = resolve(cover, "COVER_PATH_ID", "123")
    val favStrong = resolve(fav, "FAV_CONTROL_ID", "0091", "0091")
    val postStrong = resolve(post, "POST_CARD_ID", "41", "41")
    for ((index, pair) in listOf(cover to coverStrong, fav to favStrong, post to postStrong).withIndex()) {
        val exact = resolve(pair.first)
        val strong = pair.second
        expect("M0${index + 1}/M06 structural E3 shares the legacy E2 key",
            strong.reason == "IDENTIFIED_E3" && strong.candidate?.canMark == true &&
                strong.candidate.key == exact.candidate?.key && exact.candidate.canMark == false)
    }
    expect("M01 optional trailing slash retained in raw key",
        resolve("$cover/", "COVER_PATH_ID", "123").candidate?.let {
            it.canMark && it.key == "v1:${gold.last().second}" && it.key != coverStrong.candidate?.key
        } == true)
    expect("M04 equal post ID at two origins has different keys",
        resolve("https://other.invalid/film-picture/", "POST_CARD_ID", "41", "41", "https://other.invalid/list/").candidate?.let {
            it.canMark && it.key == "v1:${gold[5].second}" && it.key != postStrong.candidate?.key
        } == true)

    val failuresByRoute = mapOf(
        "/category/" to "NON_VIDEO_ROUTE",
        "/feed/" to "INVALID_EVIDENCE",
        "/" to "NON_VIDEO_ROUTE",
        "/movie.jpg/" to "EPHEMERAL_OR_RESOURCE",
        "/my-film/?sig=fixture" to "EPHEMERAL_OR_RESOURCE",
        "/my-film/#access_token=fixture" to "EPHEMERAL_OR_RESOURCE",
        "/my-film/?id=a&id=b" to "CONFLICTING_PARAMETERS",
        "/my-film/?part=2" to "INVALID_EVIDENCE",
        "/my-film/?" to "INVALID_EVIDENCE",
        "/my-film/#" to "INVALID_EVIDENCE",
        "/my-film/#part=2" to "INVALID_EVIDENCE",
        "/encoded%2Dtitle/" to "INVALID_EVIDENCE",
        "/my-film" to "INVALID_EVIDENCE",
        "/%QQ/" to "INVALID_TARGET"
    )
    for ((index, pair) in failuresByRoute.entries.withIndex()) {
        val result = resolve(origin + pair.key, "POST_CARD_ID", "41", "41")
        expect("M05 route rejection ${index + 1}", result.candidate == null && result.reason == pair.value, result.reason)
    }

    for ((name, page) in listOf(
        "different host" to "https://other.invalid/list/", "different port" to "$origin:444/list/",
        "different scheme" to "http://marker.invalid/list/", "missing trusted route" to null,
        "userinfo on route" to "https://fixture@marker.invalid/list/"
    )) {
        expect("M05/M09 $name", resolve(post, "POST_CARD_ID", "41", "41", page).candidate == null)
    }
    expect("M05 default port is same-origin",
        resolve("$origin:443/film-picture/", "POST_CARD_ID", "41", "41").candidate == postStrong.candidate &&
            postStrong.candidate?.canMark == true)
    expect("M05 credentials and invalid port in target",
        resolve("https://fixture@marker.invalid/film-picture/", "POST_CARD_ID", "41", "41").reason == "INVALID_TARGET" &&
        resolve("$origin:65536/film-picture/", "POST_CARD_ID", "41", "41").reason == "INVALID_TARGET")

    for ((name, result) in listOf(
        "proof type" to resolve(post, 1, "41", "41"),
        "unknown proof" to resolve(post, "ARBITRARY", "41", "41"),
        "missing proof fields" to resolve(post, "POST_CARD_ID"),
        "numeric JSON ID" to resolve(post, "POST_CARD_ID", 41, "41"),
        "numeric JSON secondary" to resolve(post, "POST_CARD_ID", "41", 41),
        "too long ID" to resolve(post, "POST_CARD_ID", "1".repeat(21), "1".repeat(21)),
        "unicode numeric ID" to resolve(post, "POST_CARD_ID", "٤١", "٤١"),
        "zero padded mismatch" to resolve(post, "POST_CARD_ID", "041", "41"),
        "cover has unexpected field" to resolve(cover, "COVER_PATH_ID", "123", "123"),
        "cover and path disagree" to resolve(cover, "COVER_PATH_ID", "124"),
        "fav missing one control" to resolve(fav, "FAV_CONTROL_ID", "91"),
        "fav disagrees" to resolve(fav, "FAV_CONTROL_ID", "91", "92"),
        "wrong path family" to resolve(post, "FAV_CONTROL_ID", "91", "91")
    )) {
        expect("M11 $name fails closed", result.reason == "INVALID_EVIDENCE" && result.candidate == null)
    }

    val legacy = resolve(cover).candidate
    val current = coverStrong.candidate
    val store = FixtureVideoMarkerStore()
    if (legacy != null && current != null) {
        expect("M06 unmarked E2 cannot create state", !legacy.canMark && store.marked("p", setOf(legacy.key)).isEmpty())
        store.setDesiredState("p", legacy.key, true)
        expect("M06 existing mark visible through E2 and E3",
            store.marked("p", setOf(legacy.key, current.key)) == setOf(current.key) && current.canMark)
        expect("M12 test store keeps profiles separate", store.marked("other", setOf(current.key)).isEmpty())
        store.setDesiredState("p", current.key, false)
        expect("M06 exact unmark clears both lookups", store.marked("p", setOf(legacy.key, current.key)).isEmpty())
    } else {
        expect("M06 both same-target candidates required for store check", false)
    }

    expect("M13 legacy YouTube E4 and VideoObject E3 retain their gates",
        resolve(gold[4].first).reason == "IDENTIFIED_E4" &&
            resolve(cover, "VIDEO_OBJECT_URL").reason == "IDENTIFIED_E3" &&
            resolve("https://www.youtube.com/video/example", "FAV_CONTROL_ID", "1", "1",
                "https://www.youtube.com/results").candidate == null)
    expect("M13 TestLab target does not accept a structural proof without production scope",
        resolve("https://browserg-marker.invalid/video/fixture-1", "COVER_PATH_ID", "1", page = null).candidate == null)

    check(failures == 0) { "$failures resolver checks failed" }
}
