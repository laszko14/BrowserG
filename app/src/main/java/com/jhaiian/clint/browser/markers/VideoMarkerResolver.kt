package com.jhaiian.clint.browser.markers

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale

internal object VideoMarkerResolver {
    data class Candidate(val key: String, val canMark: Boolean)
    data class Resolution(val candidate: Candidate?, val reason: String)

    private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com")
    private val youtubeId = Regex("[A-Za-z0-9_-]{11}")
    private val localId = Regex("[A-Za-z0-9_.~-]{1,128}")
    private val year = Regex("(?:19|20)[0-9]{2}")
    private val videoRoutes = setOf("watch", "video", "videos", "film", "films", "movie", "movies", "clip", "clips", "episode", "episodes")
    private val unstableParts = setOf("latest", "random", "trending", "featured", "home", "index", "categories", "category",
        "search", "tag", "tags", "playlist", "playlists", "channel", "channels", "live", "redirect", "placeholder", "about")
    private val streamFile = Regex("(?i)\\.(m3u8?|mpd|ism|mp4|m4v|webm|mkv|ts|aac|mp3|jpg|jpeg|png|webp|gif|svg|avif)(?:/|$)")
    private val ephemeral = setOf("sig", "signature", "token", "access_token", "auth", "authorization", "jwt", "expires",
        "expire", "expiry", "exp", "policy", "key-pair-id", "hdnea", "hdnts", "hmac", "session", "sessionid", "credential",
        "x-amz-signature", "x-goog-signature", "x-ms-signature")
    private val idParams = setOf("v", "id", "video", "video_id")
    private val materialParams = idParams + setOf("part", "episode", "t", "start", "end", "chapter", "clip", "version")
    private val proofs = setOf("LOCAL_ID", "VIDEO_OBJECT", "VIDEO_OBJECT_URL", "VIDEO_POSTER", "EXACT_ONLY")
    private val cardProofs = setOf("COVER_PATH_ID", "FAV_CONTROL_ID", "POST_CARD_ID")
    private val cardId = Regex("[0-9]{1,20}")
    private const val SLUG = "[A-Za-z0-9][A-Za-z0-9_-]*"
    private val invalidSlugSeparator = Regex("[-_]{2}|[-_]$")
    private val coverPath = Regex("/video/($SLUG)-([0-9]{1,20})/?")
    private val favPath = Regex("/video/($SLUG)/?")
    private val postPath = Regex("/($SLUG)/")
    private val nonMaterialSlugs = setOf("feed", "rss", "login", "register", "account", "privacy", "contact",
        "page", "archive", "archives", "sitemap", "wp-admin", "wp-json")
    private val fragmentSeparators = Regex("[?&;]")

    fun target(value: String?): URI? {
        if (value.isNullOrEmpty() || value.length > 4096 || value.toByteArray(Charsets.UTF_8).size > 4096) return null
        return runCatching { URI(value) }.getOrNull()?.takeIf {
            val scheme = it.scheme?.lowercase(Locale.ROOT)
            (scheme == "http" || scheme == "https") && !it.isOpaque && it.host != null &&
                it.rawUserInfo == null && (it.port == -1 || it.port in 1..65535)
        }
    }

    fun resolve(record: JSONObject, documentRoute: URI? = null): Resolution {
        val proof = (record.opt("proof") as? String)?.takeIf { it in proofs || it in cardProofs }
            ?: return Resolution(null, "INVALID_EVIDENCE")
        val uri = target(record.opt("target") as? String) ?: return Resolution(null, "INVALID_TARGET")
        val host = uri.host.lowercase(Locale.ROOT)
        val path = uri.rawPath.ifEmpty { "/" }
        val decodedSegments = path.split('/').filter(String::isNotEmpty).map {
            decode(it, form = false) ?: return Resolution(null, "INVALID_TARGET")
        }
        val lowerSegments = decodedSegments.map { it.lowercase(Locale.ROOT) }
        val query = uri.rawQuery?.split('&')?.map {
            val name = decode(it.substringBefore('='), form = true) ?: return Resolution(null, "INVALID_TARGET")
            val value = decode(it.substringAfter('=', ""), form = true) ?: return Resolution(null, "INVALID_TARGET")
            name to value
        }.orEmpty()
        val parameterNames = query.map { it.first.lowercase(Locale.ROOT) }
        val conflict = query.filter { it.first in materialParams }.groupBy({ it.first }, { it.second })
            .values.any { it.distinct().size > 1 }
        if (conflict) return Resolution(null, "CONFLICTING_PARAMETERS")
        if (parameterNames.any(::isEphemeral) || fragmentHasCredential(uri.rawFragment) ||
            streamFile.containsMatchIn(decodedSegments.joinToString("/"))) return Resolution(null, "EPHEMERAL_OR_RESOURCE")
        val leaf = lowerSegments.lastOrNull()
        if (leaf == null || lowerSegments.any { it in unstableParts } ||
            leaf in videoRoutes && !(leaf == "watch" && query.any { it.first in idParams && localId.matches(it.second) })) {
            return Resolution(null, "NON_VIDEO_ROUTE")
        }
        val cardProof = proof in cardProofs
        if (cardProof && !validCardProof(record, proof, uri, documentRoute)) {
            return Resolution(null, "INVALID_EVIDENCE")
        }

        val kind: String
        val identifier: String
        val explicitProof: Boolean
        if (host in youtubeHosts) {
            val ids = query.filter { it.first == "v" }
            if (!uri.scheme.equals("https", true) || uri.port !in setOf(-1, 443) ||
                path != "/watch" || ids.size != 1 || !youtubeId.matches(ids.single().second) ||
                parameterNames.any { it in setOf("list", "index", "playlist") } ||
                parameterNames.count { it == "v" } != 1) return Resolution(null, "UNSUPPORTED_YOUTUBE_TARGET")
            // The key uses only the video id: playback/tracking parts (pp, t, si, feature, fragment) vary
            // between views of the same video and must not split the mark.
            kind = "youtube.watch"
            identifier = ids.single().second
            explicitProof = true
        } else {
            kind = "exact"
            identifier = ""
            val id = record.opt("videoId") as? String ?: ""
            val matchedId = localId.matches(id) && (decodedSegments.lastOrNull() == id ||
                query.any { (name, value) -> name in idParams && value == id })
            val concreteLeaf = localId.matches(decodedSegments.last()) && !year.matches(leaf)
            val materialPath = lowerSegments.getOrNull(lowerSegments.lastIndex - 1) in videoRoutes && concreteLeaf
            val watchId = leaf == "watch" && query.filter { it.first in idParams }.singleOrNull()?.let {
                localId.matches(it.second) && !year.matches(it.second)
            } == true
            // The content script attests a unique VideoObject URL property within the visual's own card.
            explicitProof = cardProof || proof == "VIDEO_OBJECT_URL" && (materialPath || watchId || matchedId && concreteLeaf)
        }

        val scheme = uri.scheme.lowercase(Locale.ROOT)
        val port = uri.port.takeUnless { it == -1 || scheme == "http" && it == 80 || scheme == "https" && it == 443 }
        val youtubeWatch = kind == "youtube.watch"
        val key = keyOf("BrowserG.MaterialKey", "1", kind, scheme, host, port?.toString(), path,
            if (youtubeWatch) "v=$identifier" else uri.rawQuery, if (youtubeWatch) null else uri.rawFragment, identifier)
        val reason = when {
            explicitProof && kind == "youtube.watch" -> "IDENTIFIED_E4"
            explicitProof -> "IDENTIFIED_E3"
            else -> "EXACT_ONLY_E2"
        }
        // Broader marking (user-approved): a user-initiated mark on any link that passed the route/ephemeral gates
        // and is not a site root is allowed even without an explicit card or VideoObject proof.
        val genericMarkable = kind == "exact" && path.length > 1
        return Resolution(Candidate(key, explicitProof || genericMarkable), reason)
    }

    private fun validCardProof(record: JSONObject, proof: String, uri: URI, documentRoute: URI?): Boolean {
        // The isolated content script attests the branch. Native checks its scope and record.
        if (!sameOrigin(uri, documentRoute) || uri.rawQuery != null || uri.rawFragment != null) return false
        val host = uri.host.lowercase(Locale.ROOT).trimEnd('.')
        if (host in setOf("youtube.com", "youtu.be", "youtube-nocookie.com") ||
            host.endsWith(".youtube.com") || host.endsWith(".youtube-nocookie.com") || host.endsWith(".youtu.be")) return false
        val id = (record.opt("videoId") as? String)?.takeIf(cardId::matches) ?: return false
        val related = record.opt("relatedId")
        val path = when (proof) {
            "COVER_PATH_ID" -> coverPath.matchEntire(uri.rawPath)?.takeIf { related == null && it.groupValues[2] == id }
            "FAV_CONTROL_ID" -> favPath.matchEntire(uri.rawPath)?.takeIf { related is String && related == id }
            "POST_CARD_ID" -> postPath.matchEntire(uri.rawPath)?.takeIf { related is String && related == id }
            else -> null
        } ?: return false
        val slug = path.groupValues[1].lowercase(Locale.ROOT)
        return slug.any { it in 'a'..'z' } && !invalidSlugSeparator.containsMatchIn(slug) &&
            slug !in unstableParts && slug !in videoRoutes && slug !in nonMaterialSlugs
    }

    fun sameOrigin(a: URI?, b: URI?): Boolean {
        if (a == null || b == null) return false
        fun port(uri: URI) = uri.port.takeIf { it != -1 } ?: if (uri.scheme.equals("https", true)) 443 else 80
        return a.scheme.equals(b.scheme, true) && a.host.equals(b.host, true) && port(a) == port(b)
    }

    private fun isEphemeral(name: String): Boolean =
        name in ephemeral || name.startsWith("x-amz-") || name.startsWith("x-goog-")

    private fun fragmentHasCredential(raw: String?): Boolean = raw != null &&
        fragmentSeparators.splitToSequence(raw).any { part ->
            val separator = part.indexOf('=')
            if (separator < 0) false else {
                val name = part.substring(0, separator).substringAfterLast('/').trimStart('!', '#')
                decode(name, form = true)?.lowercase(Locale.ROOT)?.let(::isEphemeral) == true
            }
        }

    private fun decode(value: String, form: Boolean): String? = runCatching {
        URLDecoder.decode(if (form) value else value.replace("+", "%2B"), "UTF-8")
    }.getOrNull()

    private fun keyOf(vararg fields: String?): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { stream ->
            for (field in fields) {
                val utf8 = field?.toByteArray(Charsets.UTF_8)
                stream.writeInt(utf8?.size ?: -1)
                if (utf8 != null) stream.write(utf8)
            }
        }
        return "v1:" + markerSha256(bytes.toByteArray())
    }
}

internal fun markerSha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
