package com.jhaiian.clint.browser.videosearch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextDecoration
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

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
            PartKind.STUDIO to if (dark) Color(0xFFC58AF9) else Color(0xFF8430CE),
            PartKind.CATEGORY to if (dark) Color(0xFFFFB074) else Color(0xFFB3500A),
            PartKind.EXCLUDED to colors.secondaryText
        )
    }
}

private fun style(kind: PartKind, colors: Map<PartKind, Color>) =
    SpanStyle(color = colors.getValue(kind), textDecoration = if (kind == PartKind.EXCLUDED) TextDecoration.LineThrough else null)

/** Wpis historii w kolorach etykiet, bez słów „aktorka:” i „tytuł:”. */
@Composable
internal fun historyText(entry: String): AnnotatedString {
    val colors = partColors()
    return remember(entry, colors) {
        val form = SearchForm.parse(entry)
        val chips = SearchChips.restore(form)
        buildAnnotatedString {
            if (chips.isEmpty()) append(form.main)
            chips.forEachIndexed { i, chip ->
                if (i > 0) append(if (chips[i - 1].kind == chip.kind) ", " else " ")
                withStyle(style(chip.kind, colors)) { append(chip.name) }
            }
        }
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

/** Nagłówek części listy: nazwa, liczba filmów i co w niej jest. Bez [open] część jest zawsze rozwinięta. */
@Composable
internal fun ResultSectionHeader(title: String, count: Int, help: String, open: Boolean? = null, onToggle: () -> Unit = {}) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.divider.copy(alpha = 0.5f))
        Row(Modifier.fillMaxWidth().then(if (open == null) Modifier else Modifier.clickable(onClick = onToggle)).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(buildAnnotatedString { append(title); withStyle(SpanStyle(color = colors.secondaryText, fontWeight = FontWeight.Normal)) { append("  $count") } }, color = colors.onSurface, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                Text(help, color = colors.secondaryText, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
            }
            if (open != null) Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = colors.onSurface, modifier = Modifier.size(22.dp))
        }
    }
}

/** Skąd wiadomo, że film pasuje; null, gdy nie ma czego dopisać. */
@Composable
internal fun proofLabel(proof: Proof, mode: SearchMode): String? = when (proof) {
    Proof.TITLE -> stringResource(R.string.video_search_proof_title)
    Proof.SECTION -> stringResource(when (SectionKind.of(mode)) {
        SectionKind.PERSON -> R.string.video_search_proof_section_person
        SectionKind.TAG -> R.string.video_search_proof_section_tag
        SectionKind.STUDIO -> R.string.video_search_proof_section_studio
        SectionKind.CATEGORY -> R.string.video_search_proof_section_category
    })
    Proof.FIELD -> stringResource(R.string.video_search_proof_field)
    Proof.DESCRIPTION -> stringResource(R.string.video_search_proof_description)
    Proof.NONE, Proof.NO_WORDS, Proof.UNSURE, Proof.OTHER -> null
}
