package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Menu filmu: co to za film, dwa główne przyciski, a pod nimi otwieranie w grupach kart i reszta. */
@Composable
internal fun FilmSheet(c: VideoSearchController) {
    val film = c.menuTarget ?: return
    val colors = LocalClintColors.current
    val groups = remember { c.groups() }
    val films = listOf(film)
    SearchSheet(null, onDismiss = { c.menuTarget = null }) { close ->
        fun act(action: () -> Unit) = close { c.menuTarget = null; action() }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(136.dp).height(77.dp).clip(RoundedCornerShape(10.dp)).background(colors.background)) {
                RemoteThumbnail(film.thumbUrl, film.url, Modifier.fillMaxSize())
                (c.marks.colors[film.url] ?: c.rowOf(film)?.let { c.marks.of(it) })?.let { MarkFrame(it, c.marks.width, 10.dp, Modifier.fillMaxSize()) }
                if (film.durationSec > 0) Text(formatDuration(film.durationSec), color = Color.White, fontSize = 11.5.sp, lineHeight = 14.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xB3000000)).padding(horizontal = 5.dp, vertical = 1.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(markedTitle(film.title, c.request), color = colors.popupText, fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                // Przy filmie z kilku stron widać, którą z nich otworzy przycisk.
                val row = remember(film) { c.rowOf(film) }
                val sites = row?.sites ?: 1
                Text(listOfNotNull(film.sourceName, if (sites > 1) pluralStringResource(R.plurals.video_search_sites, sites, sites) else null, dateLabel(film.added ?: row?.let { FilmDates.of(it, c.dateOfShown) })).joinToString(", "),
                    color = colors.secondaryText, fontSize = 13.sp, lineHeight = 17.sp)
                if (film.categories.isNotEmpty()) Text(film.categories.joinToString(", "), color = partColors().getValue(PartKind.CATEGORY), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (film.studios.isNotEmpty()) Text(film.studios.joinToString(", "), color = partColors().getValue(PartKind.STUDIO), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val description by produceState("", film) { value = c.description(film) }
        if (description.isNotEmpty()) {
            var whole by remember(film) { mutableStateOf(false) }
            Text(description, color = colors.secondaryText, fontSize = 13.5.sp, lineHeight = 19.sp, maxLines = if (whole) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable { whole = !whole }.padding(start = 18.dp, end = 18.dp, top = 12.dp))
        }
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetButton(stringResource(R.string.video_search_menu_mpv), strong = false, modifier = Modifier.weight(1f), icon = Icons.Filled.PlayArrow) { act { c.sendToMpv(film) } }
            SheetButton(stringResource(R.string.video_search_film_open), strong = true, modifier = Modifier.weight(1f), icon = Icons.AutoMirrored.Filled.OpenInNew) { act { c.open(film) } }
        }
        val current = groups.current
        if (current != null) SheetAction(Icons.Filled.Tab, stringResource(R.string.video_search_film_current_group), current.name) { act { c.openFilms(films, FilmTarget.Group(current.id)) } }
        else SheetAction(Icons.Filled.Tab, stringResource(R.string.video_search_open_loose)) { act { c.openFilms(films, FilmTarget.Loose) } }
        if (groups.enabled) SheetAction(Icons.Filled.Add, stringResource(R.string.video_search_film_new_group)) { act { c.openInNewGroup(films) } }
        if (groups.others.isNotEmpty()) SheetAction(Icons.AutoMirrored.Filled.List, stringResource(R.string.video_search_open_other_group)) { act { c.groupPicker = films } }
        if (c.chosenIds != setOf(film.sourceId) && c.sources.count { it.enabled } > 1 && c.sources.any { it.enabled && it.id == film.sourceId })
            SheetAction(Icons.Filled.Language, stringResource(R.string.video_search_menu_only_site), film.sourceName) { act { c.tapSource(film.sourceId) } }
        SheetAction(Icons.Filled.ContentCopy, stringResource(R.string.video_search_menu_copy)) { act { c.copy(film) } }
    }
}

/** Wiersz menu z ikoną; [note] po prawej mówi, czego dotyczy. */
@Composable
internal fun SheetAction(icon: ImageVector, text: String, note: String? = null, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = colors.secondaryText, modifier = Modifier.size(21.dp))
        Text(text, color = colors.popupText, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 16.dp, end = 10.dp))
        if (note != null) Text(note, color = colors.secondaryText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp))
    }
}

/** Pozostałe grupy kart. */
@Composable
internal fun GroupPickerSheet(c: VideoSearchController) {
    val films = c.groupPicker ?: return
    val colors = LocalClintColors.current
    val groups = remember { c.groups().others }
    SearchSheet(stringResource(R.string.video_search_group_picker_title), onDismiss = { c.groupPicker = null }) { close ->
        groups.forEach { g ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { close { c.groupPicker = null; c.openFilms(films, FilmTarget.Group(g.id)) } }.heightIn(min = 50.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(g.color)))
                Text(g.name, color = colors.popupText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp))
            }
        }
    }
}
