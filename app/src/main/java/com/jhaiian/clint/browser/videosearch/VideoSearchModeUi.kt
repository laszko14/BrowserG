package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Podpowiedź w głównym polu, zależna od trybu. */
@Composable
internal fun searchHint(mode: SearchMode): String = stringResource(
    when (mode) {
        SearchMode.ALL -> R.string.video_search_hint
        SearchMode.PERSON -> R.string.video_search_hint_person
        SearchMode.TITLE -> R.string.video_search_hint_title
        SearchMode.TAG -> R.string.video_search_hint_tag
    }
)

/** Wybór, czego dotyczy wpisany tekst; przy osobie także dodatkowe słowa, podpowiedzi i „Wszystkie / Dowolna”. */
@Composable
internal fun SearchModeBar(c: VideoSearchController, onSubmit: () -> Unit) {
    val modes = listOf(
        SearchMode.ALL to R.string.video_search_kind_all, SearchMode.PERSON to R.string.video_search_kind_person,
        SearchMode.TITLE to R.string.video_search_kind_title, SearchMode.TAG to R.string.video_search_kind_tag
    )
    ChipRow { modes.forEach { (m, label) -> Chip(stringResource(label), c.mode == m) { c.mode = m } } }
    if (c.mode != SearchMode.PERSON) return
    val hints = remember(c.query, c.history, c.mode) { c.peopleHints() }
    if (hints.isNotEmpty() && !c.searching) ChipRow { hints.forEach { name -> Chip(name, false) { c.pickPerson(name) } } }
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).height(38.dp).clip(shape).background(colors.surface)
            .border(1.dp, colors.divider, shape).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (c.extra.isEmpty()) Text(stringResource(R.string.video_search_hint_extra), color = colors.secondaryText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = c.extra, onValueChange = { c.extra = it.take(200) }, singleLine = true,
                textStyle = TextStyle(color = colors.onSurface, fontSize = 13.sp), cursorBrush = SolidColor(colors.primary), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSubmit() })
            )
        }
    }
    if (remember(c.query) { SearchForm.parts(c.query).size } > 1) ChipRow {
        Chip(stringResource(R.string.video_search_people_all), !c.anyPerson) { c.anyPerson = false }
        Chip(stringResource(R.string.video_search_people_any), c.anyPerson) { c.anyPerson = true }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

/** Nagłówek zwijanej sekcji „Niepotwierdzone” albo „Ukryte”. */
@Composable
internal fun ResultSectionHeader(title: String, help: String, open: Boolean, onToggle: () -> Unit) {
    val colors = LocalClintColors.current
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(title + if (open) "  ▴" else "  ▾", color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        if (open) Text(help, color = colors.secondaryText, fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Skąd wiadomo, że film pasuje; null, gdy nie ma czego dopisać. */
@Composable
internal fun proofLabel(proof: Proof, person: Boolean): String? = when (proof) {
    Proof.TITLE -> stringResource(R.string.video_search_proof_title)
    Proof.SECTION -> stringResource(if (person) R.string.video_search_proof_section_person else R.string.video_search_proof_section_tag)
    Proof.FIELD -> stringResource(R.string.video_search_proof_field)
    else -> null
}
