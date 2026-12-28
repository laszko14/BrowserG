package com.jhaiian.clint.browser.video

import com.jhaiian.clint.mediacapture.DetectedMedia
import com.jhaiian.clint.mediacapture.MediaCaptureSort
import com.jhaiian.clint.mediacapture.sortMediaCapture
import kotlin.math.abs

/** Film widoczny na stronie. [durationSeconds] poniżej zera oznacza nieznaną długość. */
internal data class PagePlayback(val positionSeconds: Double, val durationSeconds: Double)

internal sealed interface PlayRoute {
    /** Wykryty strumień dla MpvG. */
    data class Stream(val media: DetectedMedia) : PlayRoute

    /** Strumienia filmu nie ma, ale film jest na stronie: odtwarzacz BrowserG. */
    data object PagePlayer : PlayRoute

    /** Są tylko krótkie podglądy, a na stronie nie widać uruchomionego filmu. */
    data object OnlyPreviews : PlayRoute

    /** Wykryty film ma DRM, a na stronie nie widać uruchomionego. */
    data object Protected : PlayRoute
}

/** Wybór tego, co otwiera Play, gdy użytkownik nie wskazał konkretnej pozycji. Bez zależności od Androida. */
internal object PlayRouter {
    private const val PREVIEW_SECONDS = 30.0
    private const val FILM_SECONDS = 60.0
    private const val MANY_PREVIEWS = 3
    private const val SMALL_FILE_BYTES = 3_000_000L
    private const val MIN_FILM_BITS_PER_SECOND = 100_000.0
    private const val SAME_VIDEO_SECONDS = 3.0
    private const val MIN_START_SECONDS = 5.0
    private const val END_MARGIN_SECONDS = 10.0

    /** [page] to film, który strona właśnie pokazuje, albo null. Zwraca null, gdy nie ma czego otworzyć. */
    fun choose(found: List<DetectedMedia>, page: PagePlayback?): PlayRoute? {
        // Filmu z DRM nie odtworzy nic poza stroną.
        val videos = found.filterNot { it.isProtected }
        if (videos.isEmpty()) return if (page != null) PlayRoute.PagePlayer else if (found.isNotEmpty()) PlayRoute.Protected else null
        // Krótki film na stronie to zwykle reklama przed właściwym, więc jego długość niczego nie rozstrzyga.
        val filmSeconds = page?.durationSeconds?.takeIf { it >= FILM_SECONDS }
        val known = videos.mapNotNull { it.knownSeconds() }
        val shortCount = known.count { it <= PREVIEW_SECONDS }
        val longest = known.maxOrNull() ?: 0.0
        val films = videos.filterNot { isOther(it, filmSeconds, shortCount, longest) }

        // MpvG nie otwiera list DASH, więc są ostatnim wyborem, także przed plikiem o nieznanej długości.
        val direct = films.filterNot { it.format.equals("DASH", true) }
        for (group in listOf(direct, films)) {
            if (filmSeconds != null) best(group.filter { it.knownSeconds() != null })?.let { return PlayRoute.Stream(it) }
            best(group)?.let { return PlayRoute.Stream(it) }
        }
        if (filmSeconds == null && videos.size < MANY_PREVIEWS) best(videos)?.let { return PlayRoute.Stream(it) }
        return if (page != null) PlayRoute.PagePlayer else PlayRoute.OnlyPreviews
    }

    /** Miejsce startu dla MpvG w milisekundach, tylko gdy strumień to na pewno ten sam film co na stronie. */
    fun startPositionMs(media: DetectedMedia, page: PagePlayback?): Int? {
        val seconds = media.knownSeconds() ?: return null
        if (page == null || media.isLive || abs(seconds - page.durationSeconds) >= SAME_VIDEO_SECONDS) return null
        val position = page.positionSeconds
        if (position < MIN_START_SECONDS || position > seconds - END_MARGIN_SECONDS) return null
        return (position * 1000).toInt()
    }

    /** Podgląd, reklama albo inny film niż ten na stronie. */
    private fun isOther(media: DetectedMedia, filmSeconds: Double?, shortCount: Int, longest: Double): Boolean {
        if (media.isLive) return false
        val seconds = media.knownSeconds()
        if (seconds != null) {
            if (filmSeconds != null) return abs(seconds - filmSeconds) > maxOf(5.0, filmSeconds * 0.02)
            return seconds <= PREVIEW_SECONDS || seconds < longest / 10
        }
        if (media.format.equals("HLS", true) || media.format.equals("DASH", true)) return false
        val size = media.sizeBytes?.takeIf { it > 0 } ?: return shortCount >= MANY_PREVIEWS
        if (filmSeconds != null) return size * 8 / filmSeconds < MIN_FILM_BITS_PER_SECOND
        return shortCount >= MANY_PREVIEWS && size < SMALL_FILE_BYTES
    }

    /** Adresy, których serwer nie wydał poza stroną, są na końcu. */
    private fun best(videos: List<DetectedMedia>): DetectedMedia? =
        sortMediaCapture(videos, MediaCaptureSort.QUALITY).let { sorted -> sorted.firstOrNull { !it.refusedOutsidePage } ?: sorted.firstOrNull() }

    private fun DetectedMedia.knownSeconds(): Double? = durationSeconds?.takeIf { it > 0.0 }
}
