package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Pasek u góry w trybie zaznaczania; ma wysokość paska wyników, więc lista się nie przesuwa. */
@Composable
internal fun PickBar(c: VideoSearchController) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().height(RESULTS_BAR_HEIGHT).background(colors.surface).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { c.clearPicks() }, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Filled.Close, stringResource(R.string.video_search_pick_clear), tint = colors.onSurface)
        }
        Text(stringResource(R.string.video_search_picked, c.picked.size), color = colors.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Przyciski pod listą: dokąd otworzyć zaznaczone filmy. */
@Composable
internal fun PickActions(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val groups = remember { c.groups() }
    val films = c.picked.values.toList()
    Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val current = groups.current
            if (current != null) PickButton(stringResource(R.string.video_search_open_current_group), current.name, false, Modifier.weight(1f)) { c.openFilms(films, FilmTarget.Group(current.id)) }
            else PickButton(stringResource(R.string.video_search_open_loose), stringResource(R.string.video_search_open_loose_note), !groups.enabled, Modifier.weight(1f)) { c.openFilms(films, FilmTarget.Loose) }
            if (groups.enabled) PickButton(stringResource(R.string.video_search_open_new_group), null, true, Modifier.weight(1f)) { c.openInNewGroup(films) }
        }
        if (groups.others.isNotEmpty()) {
            Text(stringResource(R.string.video_search_open_other_group), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable { c.groupPicker = films }.padding(vertical = 10.dp))
        }
    }
}

@Composable
private fun PickButton(text: String, note: String?, strong: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(13.dp)
    val ink = if (strong) colors.onPrimary else colors.primary
    Column(
        modifier.height(52.dp).clip(shape).background(if (strong) colors.primary else Color.Transparent).border(1.dp, colors.primary, shape)
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Text(text, color = ink, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = if (note == null) 2 else 1, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, color = ink, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Kółko zaznaczenia; tło jest ciemne, bo leży też na miniaturach. */
@Composable
internal fun PickMark(on: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalClintColors.current
    Box(
        modifier.size(22.dp).clip(CircleShape).background(if (on) colors.primary else Color(0x80000000)).border(1.5.dp, if (on) colors.primary else Color.White, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (on) Icon(Icons.Filled.Check, stringResource(R.string.video_search_pick_on), tint = colors.onPrimary, modifier = Modifier.size(16.dp))
    }
}
