package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Kilka filmów obok siebie; brakujące miejsca w ostatnim rzędzie zostają puste. */
@Composable
internal fun <T> TileRow(films: List<T>, columns: Int, tile: @Composable (T, Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        films.forEach { tile(it, Modifier.weight(1f)) }
        repeat(columns - films.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Film w siatce: miniatura z czasem, pod nią tytuł, strona i data. Parametry jak w [ResultItem]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ResultTile(
    r: SearchResult, title: AnnotatedString, date: String?, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier,
    sites: Int = 0, open: Boolean = false, onToggle: () -> Unit = {}, tags: List<String> = emptyList(), extra: String? = null, picked: Boolean? = null,
    mark: Color? = null, markWidth: Int = 0, moving: (@Composable () -> Unit)? = null
) {
    val colors = LocalClintColors.current
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (picked == true) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(4.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(colors.surface)) {
            RemoteThumbnail(r.thumbUrl, r.url, Modifier.fillMaxSize())
            moving?.invoke()
            // Pod czasem i zaznaczeniem, żeby gruba ramka ich nie zasłaniała.
            if (mark != null) MarkFrame(mark, markWidth, 10.dp, Modifier.fillMaxSize())
            if (r.durationSec > 0) DurationBadge(r.durationSec, Modifier.align(Alignment.BottomEnd))
            if (picked != null) PickMark(picked, Modifier.align(Alignment.TopStart).padding(5.dp))
        }
        Text(title, color = colors.onSurface, fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        SiteAndDate(r.sourceName, date, sites, open, onToggle)
        if (tags.isNotEmpty()) SmallLine(tags.joinToString(", "), partColors().getValue(PartKind.TAG))
        if (extra != null) SmallLine(extra, colors.secondaryText)
    }
}

/** Miejsce w siatce, zanim przyjdą pierwsze wyniki. */
@Composable
internal fun TilePlaceholder(modifier: Modifier) {
    val tint = LocalClintColors.current.surface
    Column(modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(tint, RoundedCornerShape(10.dp)))
        Box(Modifier.fillMaxWidth().height(12.dp).background(tint, RoundedCornerShape(5.dp)))
        Box(Modifier.fillMaxWidth(0.55f).height(12.dp).background(tint, RoundedCornerShape(5.dp)))
    }
}
