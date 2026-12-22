package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Podpowiedź w polu, zależna od włączonych filtrów. */
@Composable
internal fun searchHint(filters: Set<PartKind>): String = stringResource(
    when {
        filters.size > 1 -> R.string.video_search_hint_parts
        PartKind.PERSON in filters -> R.string.video_search_hint_person
        PartKind.TITLE in filters -> R.string.video_search_hint_title
        PartKind.TAG in filters -> R.string.video_search_hint_tag
        else -> R.string.video_search_hint
    }
)

/** Kolory rodzajów, osobne dla ciemnego i jasnego tła, żeby tekst był czytelny. */
@Composable
internal fun partColors(): Map<PartKind, Color> {
    val colors = LocalClintColors.current
    return remember(colors.surface, colors.secondaryText) {
        val dark = colors.surface.luminance() < 0.5f
        mapOf(
            PartKind.PERSON to if (dark) Color(0xFF81C995) else Color(0xFF137333),
            PartKind.TITLE to if (dark) Color(0xFFFF8A80) else Color(0xFFC5221F),
            PartKind.TAG to if (dark) Color(0xFF8AB4F8) else Color(0xFF1A56C4),
            PartKind.EXCLUDED to colors.secondaryText
        )
    }
}

private fun style(kind: PartKind, colors: Map<PartKind, Color>) =
    SpanStyle(color = colors.getValue(kind), textDecoration = if (kind == PartKind.EXCLUDED) TextDecoration.LineThrough else null)

/** Koloruje tekst w polu, nie zmieniając znaków, więc kursor i podpowiedzi klawiatury działają jak bez kolorów. */
internal class PartsTransformation(private val parts: List<TextPart>, private val colors: Map<PartKind, Color>) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(
        buildAnnotatedString {
            append(text)
            parts.forEach { p -> if (p.end <= text.length) addStyle(style(p.kind, colors), p.start, p.end) }
        }, OffsetMapping.Identity
    )

    override fun equals(other: Any?) = other is PartsTransformation && other.parts == parts && other.colors == colors
    override fun hashCode() = parts.hashCode()
}

/** Wpis historii w kolorach pola, bez słów „aktorka:” i „tytuł:”. */
@Composable
internal fun historyText(entry: String): AnnotatedString {
    val colors = partColors()
    return remember(entry, colors) {
        val r = SearchSplitter.restore(SearchForm.parse(entry))
        PartsTransformation(SearchSplitter.split(r.text, r.filters, r.pins), colors).filter(AnnotatedString(r.text)).text
    }
}

/** Tytuł filmu z zaznaczonymi słowami, które pasują do zapytania. */
@Composable
internal fun markedTitle(title: String, request: SearchRequest): AnnotatedString {
    val colors = partColors()
    return remember(title, request, colors) {
        buildAnnotatedString {
            append(title)
            TitleMarks.of(title, request).forEach { (range, kind) -> addStyle(style(kind, colors), range.first, range.last + 1) }
        }
    }
}

/** Filtry (można łączyć), etykiety rozpoznanych fragmentów, podpowiedzi nazw i „Wszystkie / Dowolna” przy kilku osobach. */
@Composable
internal fun SearchFilterBar(c: VideoSearchController) {
    val tints = partColors()
    ChipRow {
        Chip(stringResource(R.string.video_search_kind_all), c.filters.isEmpty()) { c.toggleFilter(null) }
        listOf(PartKind.PERSON to R.string.video_search_kind_person, PartKind.TITLE to R.string.video_search_kind_title, PartKind.TAG to R.string.video_search_kind_tag).forEach { (kind, label) ->
            Chip(stringResource(label), kind in c.filters, tints[kind]) { c.toggleFilter(kind) }
        }
    }
    if (c.filters.isEmpty()) return
    val hints = remember(c.typed, c.history, c.filters, c.parts) { c.hints() }
    if (hints.isNotEmpty() && !c.searching) ChipRow { hints.forEach { (kind, name) -> Hint(name, tints.getValue(kind)) { c.pickHint(kind, name) } } }
    // Przy jednym filtrze nie ma na co zmieniać, a kolor widać już w polu.
    if (c.filters.size > 1 && c.parts.isNotEmpty()) {
        ChipRow {
            c.parts.forEach { p ->
                val label = p.name + if (p.kind == PartKind.EXCLUDED) "" else " · " + stringResource(kindLabel(p.kind))
                if (p.kind == PartKind.EXCLUDED) Text("-$label", color = tints.getValue(p.kind), fontSize = 12.sp, textDecoration = TextDecoration.LineThrough)
                else Chip(label, true, tints[p.kind]) { c.changeKind(p) }
            }
        }
        if (!c.searched) Text(stringResource(R.string.video_search_parts_help), color = LocalClintColors.current.secondaryText, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 14.dp))
    }
    if (c.parts.count { it.kind == PartKind.PERSON } > 1) ChipRow {
        Chip(stringResource(R.string.video_search_people_all), !c.anyPerson) { c.anyPerson = false }
        Chip(stringResource(R.string.video_search_people_any), c.anyPerson) { c.anyPerson = true }
    }
}

private fun kindLabel(kind: PartKind): Int = when (kind) {
    PartKind.PERSON -> R.string.video_search_part_person
    PartKind.TAG -> R.string.video_search_part_tag
    else -> R.string.video_search_part_title
}

/** Podpowiedź nazwy: sama treść w kolorze rodzaju, żeby odróżniała się od etykiet wpisanych już fragmentów. */
@Composable
private fun Hint(name: String, tint: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(name, color = tint, fontSize = 12.sp, maxLines = 1, modifier = Modifier.clip(shape).border(1.dp, LocalClintColors.current.divider, shape).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp))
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
