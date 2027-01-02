package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/**
 * Film na liście: miniatura, tytuł, a pod nim strona (albo „4 strony” do rozwinięcia) i data. [sites] większe od zera
 * oznacza film z kilku stron. [extra] to dopisek pod spodem, a [tags] pasujące tagi.
 * [mark] to kolor znacznika filmu, pokazany jako ramka miniatury. [moving] to ruchomy podgląd na miniaturze ([MovingThumb]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ResultItem(
    r: SearchResult, title: AnnotatedString, size: ThumbSize, date: String?, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier,
    sites: Int = 0, open: Boolean = false, onToggle: () -> Unit = {}, tags: List<String> = emptyList(), extra: String? = null, picked: Boolean? = null,
    mark: Color? = null, markWidth: Int = 0, moving: (@Composable () -> Unit)? = null
) {
    val colors = LocalClintColors.current
    Row(
        modifier.fillMaxWidth().background(if (picked == true) colors.primary.copy(alpha = 0.14f) else Color.Transparent).combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(size.width.dp).height(size.height.dp).clip(RoundedCornerShape(10.dp)).background(colors.surface)) {
            RemoteThumbnail(r.thumbUrl, r.url, Modifier.fillMaxSize())
            moving?.invoke()
            // Pod czasem i zaznaczeniem, żeby gruba ramka ich nie zasłaniała.
            if (mark != null) MarkFrame(mark, markWidth, 10.dp, Modifier.fillMaxSize())
            if (r.durationSec > 0) DurationBadge(r.durationSec, Modifier.align(Alignment.BottomEnd))
            if (picked != null) PickMark(picked, Modifier.align(Alignment.TopStart).padding(5.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.onSurface, fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SiteAndDate(r.sourceName, date, sites, open, onToggle)
            if (tags.isNotEmpty()) SmallLine(tags.joinToString(", "), partColors().getValue(PartKind.TAG))
            if (extra != null) SmallLine(extra, colors.secondaryText)
        }
    }
}

/** Czas filmu w rogu miniatury. */
@Composable
internal fun DurationBadge(sec: Int, modifier: Modifier) = Text(
    formatDuration(sec), color = Color.White, fontSize = 11.5.sp, lineHeight = 14.sp,
    modifier = modifier.padding(4.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xB3000000)).padding(horizontal = 5.dp, vertical = 1.dp)
)

/** Wiersz pod tytułem: strona (albo „4 strony” do rozwinięcia) i data. */
@Composable
internal fun SiteAndDate(source: String, date: String?, sites: Int, open: Boolean, onToggle: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        if (sites > 0) {
            Row(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = stringResource(if (open) R.string.video_search_group_hide else R.string.video_search_group_show), onClick = onToggle)
                .padding(top = 6.dp, bottom = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pluralStringResource(R.plurals.video_search_sites, sites, sites), color = colors.primary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = colors.primary, modifier = Modifier.size(18.dp))
            }
        } else Text(source, color = colors.secondaryText, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp))
        if (date != null) Text(date, color = colors.secondaryText, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SmallLine(text: String, color: Color) = Text(text, color = color, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Miejsca na filmy, zanim przyjdą pierwsze wyniki. */
@Composable
internal fun ResultPlaceholder(size: ThumbSize) {
    val tint = LocalClintColors.current.surface
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(size.width.dp).height(size.height.dp).background(tint, RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(13.dp).background(tint, RoundedCornerShape(5.dp)))
            Box(Modifier.fillMaxWidth(0.55f).height(13.dp).background(tint, RoundedCornerShape(5.dp)))
        }
    }
}

/** Rozwinięty film: każda strona z czasem i datą oraz przyciskami otwarcia i MPV; dotknięcie nazwy daje pełne menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GroupSources(c: VideoSearchController, row: ResultRow, picking: Boolean) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp).background(colors.surface, RoundedCornerShape(12.dp)).padding(vertical = 4.dp)) {
        row.members.forEach { m ->
            Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f).heightIn(min = 46.dp).combinedClickable(onLongClick = { c.togglePick(m) }) { if (picking) c.togglePick(m) else c.menuTarget = m }.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(m.sourceName, color = colors.onSurface, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val facts = listOfNotNull(m.durationSec.takeIf { it > 0 }?.let { formatDuration(it) }, dateLabel(m.added)).joinToString(", ")
                    if (facts.isNotEmpty()) SmallLine(facts, colors.secondaryText)
                    // Inny tytuł pomaga ocenić, czy to na pewno ten sam film.
                    if (m.normalizedTitle != row.primary.normalizedTitle) Text(markedTitle(m.title, c.request), color = colors.secondaryText, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (picking) {
                    PickMark(m.url in c.picked, Modifier.padding(horizontal = 10.dp))
                    return@Row
                }
                if (row.sources > 2) GroupIcon(Icons.Filled.LinkOff, stringResource(R.string.video_search_separate_one), colors.secondaryText) { c.separate(row, m) }
                GroupIcon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.video_search_open_short), colors.primary) { c.open(m) }
                GroupIcon(Icons.Filled.PlayArrow, stringResource(R.string.video_search_menu_mpv), colors.primary, 24) { c.sendToMpv(m) }
            }
        }
        if (!picking) Row(Modifier.fillMaxWidth().clickable { c.split(row) }.height(46.dp).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LinkOff, null, tint = colors.primary, modifier = Modifier.size(17.dp))
            Text(stringResource(R.string.video_search_split_different), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun GroupIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, size: Int = 19, onClick: () -> Unit) =
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) { Icon(icon, label, tint = tint, modifier = Modifier.size(size.dp)) }
