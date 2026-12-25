package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.markers.MarkedVideo
import com.jhaiian.clint.browser.markers.MarkedVideos
import com.jhaiian.clint.browser.markers.MarkerFrameStyle
import com.jhaiian.clint.browser.markers.MarkerPalette
import com.jhaiian.clint.browser.markers.PageMarkers
import com.jhaiian.clint.browser.markers.SqliteVideoMarkerStore
import com.jhaiian.clint.browser.markers.VideoMarkerStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Kolory oznaczonych filmów (adres filmu -> kolor) i grubość ramki, jak na miniaturach na stronach. Tylko do pokazania. */
internal data class FilmMarks(val colors: Map<String, Color> = emptyMap(), val width: Int = MarkerFrameStyle.DEFAULT_WIDTH) {
    /** Film z kilku stron jest oznaczony, gdy oznaczono go na którejkolwiek; pierwszeństwo ma strona widoczna na liście. */
    fun of(row: ResultRow): Color? = if (colors.isEmpty()) null else row.members.firstNotNullOfOrNull { colors[it.url] }
}

/**
 * Zapisane znaczniki do porównania z wynikami. Najpierw ten sam klucz co na stronach, potem adres bez różnic,
 * które nie zmieniają filmu (www, http i https, ukośnik na końcu, parametry śledzące).
 * Stare znaczniki nie mają adresu, więc działa dla nich sam klucz.
 */
internal class MarkIndex(marked: List<MarkedVideo>) {
    private val byKey = marked.associate { it.key to it.color }
    private val byAddress = HashMap<String, Int>().apply {
        marked.sortedByDescending { it.markedAt }.forEach { m -> address(m.url)?.let { putIfAbsent(it, m.color) } }
    }

    val isEmpty: Boolean get() = byKey.isEmpty()

    /** Numer koloru zapisany dla filmu albo null, gdy film nie jest oznaczony. */
    fun slot(url: String): Int? = PageMarkers.keyFor(url)?.let { byKey[it] } ?: address(url)?.let { byAddress[it] }

    private fun address(url: String): String? {
        // Po „#/” bywa cały adres filmu, a skrócony adres by go zgubił.
        if (url.isEmpty() || '/' in url.substringAfter('#', "")) return null
        return PagePatterns.canonical(url).takeIf { '/' in it || '?' in it }
    }
}

/** Czyta znaczniki przy każdym pokazaniu ekranu (także po powrocie ze strony) i dopasowuje je do wyników w miarę ich przychodzenia. */
@Composable
internal fun KeepFilmMarks(c: VideoSearchController, context: Context) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(c, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val width = MarkerFrameStyle.width(c.prefs)
            val index = if (c.prefs.getBoolean(VideoMarkerStorage.PREF_ENABLED, true)) load(context.applicationContext, c.profile) else null
            if (index == null || index.isEmpty) {
                c.marks = FilmMarks(width = width)
                return@repeatOnLifecycle
            }
            val slots = HashMap<String, Int?>()
            snapshotFlow { c.results }.conflate().collect { results ->
                c.marks = withContext(Dispatchers.Default) { FilmMarks(colorsOf(results, index, slots, c.prefs), width) }
                // W trakcie szukania wyniki przychodzą seriami.
                delay(REFRESH_MS)
            }
        }
    }
}

private const val REFRESH_MS = 250L

/** [slots] pamięta sprawdzone już adresy, także te bez znacznika. */
private fun colorsOf(results: List<SearchResult>, index: MarkIndex, slots: HashMap<String, Int?>, prefs: SharedPreferences): Map<String, Color> = buildMap {
    results.forEach { r ->
        if (r.url !in slots) slots[r.url] = index.slot(r.url)
        slots[r.url]?.let { put(r.url, MarkerPalette.color(prefs, it)) }
    }
}

/** W tej samej kolejce co zapis znaczników, więc znacznik postawiony tuż przed powrotem jest już widoczny. */
private suspend fun load(context: Context, profile: String): MarkIndex? = suspendCancellableCoroutine { next ->
    val access = VideoMarkerStorage.access(profile, SqliteVideoMarkerStore(context))
    if (access == null) next.resume(null)
    else VideoMarkerStorage.read(access, { MarkIndex(MarkedVideos.list(context, profile)) }) { result, _ -> if (next.isActive) next.resume(result.getOrNull()) }
}

/** Ramka w kolorze znacznika na miniaturze. */
@Composable
internal fun MarkFrame(color: Color, width: Int, corner: Dp, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.video_search_marked)
    Box(modifier.semantics { contentDescription = label }.border(width.dp, color, RoundedCornerShape(corner)))
}
