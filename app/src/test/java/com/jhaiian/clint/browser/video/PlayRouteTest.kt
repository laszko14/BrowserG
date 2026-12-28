package com.jhaiian.clint.browser.video

import com.jhaiian.clint.mediacapture.DetectedMedia
import com.jhaiian.clint.mediacapture.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayRouteTest {
    private fun media(id: String, seconds: Double? = null, format: String = "MP4", height: Int? = null, size: Long? = null, refused: Boolean = false, live: Boolean = false) =
        DetectedMedia(
            id = id, url = "https://a.example/$id", kind = MediaKind.VIDEO, format = format, width = height?.let { it * 16 / 9 }, height = height,
            durationSeconds = seconds, sizeBytes = size, refusedOutsidePage = refused, isLive = live
        )

    private val previews = List(54) { media("p$it", 6.0 + it % 6, height = 1080) }
    private val film = PagePlayback(300.0, 1800.0)

    private fun chosen(videos: List<DetectedMedia>, page: PagePlayback?) = (PlayRouter.choose(videos, page) as? PlayRoute.Stream)?.media?.id

    @Test fun previewsWithFilmOnPageOpenPagePlayer() {
        assertEquals(PlayRoute.PagePlayer, PlayRouter.choose(previews, film))
        assertEquals(PlayRoute.PagePlayer, PlayRouter.choose(previews + media("x", size = 900_000), film))
    }

    @Test fun previewsWithoutFilmGiveHint() {
        assertEquals(PlayRoute.OnlyPreviews, PlayRouter.choose(previews, null))
    }

    @Test fun shortAdOnPageDoesNotHideTheFilmStream() {
        assertEquals("film", chosen(previews + media("film", 1800.0, "HLS", 720), PagePlayback(3.0, 15.0)))
        assertEquals(PlayRoute.PagePlayer, PlayRouter.choose(previews, PagePlayback(3.0, 15.0)))
    }

    @Test fun streamOfTheSameLengthWinsOverBetterQuality() {
        val videos = previews + media("other", 2400.0, height = 2160) + media("low", 1800.4, height = 480) + media("high", 1799.8, height = 1080)
        assertEquals("high", chosen(videos, film))
    }

    @Test fun differentFilmIsNotOpenedInsteadOfTheOneOnPage() {
        assertEquals(PlayRoute.PagePlayer, PlayRouter.choose(listOf(media("other", 2400.0, height = 2160)), film))
    }

    @Test fun streamOfUnknownLengthIsStillTried() {
        assertEquals("hls", chosen(previews + media("hls", format = "HLS"), film))
        assertEquals("live", chosen(previews + media("live", 5.0, "HLS", live = true), null))
    }

    @Test fun singleShortClipPlaysAsBefore() {
        assertEquals("clip", chosen(listOf(media("clip", 12.0)), null))
        assertEquals("clip", chosen(listOf(media("clip", 12.0)), PagePlayback(1.0, 12.0)))
    }

    @Test fun trailerLosesToTheFilm() {
        assertEquals("film", chosen(listOf(media("trailer", 60.0, height = 1080), media("film", 1500.0, height = 480)), null))
    }

    @Test fun dashIsOpenedOnlyWhenNothingElseIsFound() {
        val dash = media("dash", 1800.0, "DASH", 1080)
        assertEquals("mp4", chosen(listOf(dash, media("mp4", 1800.0, height = 720)), film))
        assertEquals("mp4", chosen(listOf(dash, media("mp4", size = 400_000_000)), film))
        assertEquals("mp4", chosen(listOf(dash, media("mp4", 1800.0, height = 720)), null))
        assertEquals("dash", chosen(listOf(dash), film))
        assertEquals("dash", chosen(listOf(dash, media("other", 2400.0)), film))
    }

    @Test fun labelGivesQualityWhenFileDataIsMissing() {
        val files = listOf(media("144", 1800.0, height = 144), media("480").copy(label = "480p"), media("720").copy(label = "720p"))
        assertEquals("720", chosen(files, null))
        // Dwa pliki bez odczytanej długości nie wygrywają z tym, który na pewno jest filmem ze strony.
        assertEquals("144", chosen(files, film))
    }

    @Test fun refusedStreamIsLast() {
        assertEquals("ok", chosen(listOf(media("no", format = "HLS", height = 1080, refused = true), media("ok", format = "HLS", height = 480)), null))
        assertEquals("no", chosen(listOf(media("no", format = "HLS", refused = true)), null))
    }

    @Test fun protectedFilmStaysOnPage() {
        val drm = media("drm", 1800.0, "DASH", 1080).copy(isProtected = true)
        assertEquals(PlayRoute.PagePlayer, PlayRouter.choose(listOf(drm), film))
        assertEquals(PlayRoute.Protected, PlayRouter.choose(listOf(drm), null))
        assertEquals("ok", chosen(listOf(drm, media("ok", 1800.0, "HLS")), film))
    }

    @Test fun nothingToOpen() {
        assertNull(PlayRouter.choose(emptyList(), null))
    }

    @Test fun startPositionOnlyForTheSameFilm() {
        assertEquals(300_000, PlayRouter.startPositionMs(media("a", 1801.0), film))
        assertNull(PlayRouter.startPositionMs(media("a", 1810.0), film))
        assertNull(PlayRouter.startPositionMs(media("a"), film))
        assertNull(PlayRouter.startPositionMs(media("a", 1800.0), null))
        assertNull(PlayRouter.startPositionMs(media("a", 1800.0), PagePlayback(2.0, 1800.0)))
        assertNull(PlayRouter.startPositionMs(media("a", 1800.0), PagePlayback(1795.0, 1800.0)))
        assertNull(PlayRouter.startPositionMs(media("a", 1800.0, live = true), film))
    }
}
