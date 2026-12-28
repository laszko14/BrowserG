package com.jhaiian.clint.browser.videosearch

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay

/** Szukanie w opisach rusza dopiero po chwili bez pisania. */
private const val WORDS_DELAY_MS = 150L

/** Grupy na ekranie tagów; na raz widać jedną, żeby nie przewijać całej listy tagów. */
internal enum class TagGroup(val label: Int) {
    TAGS(R.string.video_search_names_tag), CATEGORIES(R.string.video_search_names_category), WORDS(R.string.video_search_names_words), STUDIOS(R.string.video_search_names_studio)
}

/** Jedna pozycja listy: nazwa, liczba filmów i czy jest zaznaczona albo ukryta. */
private class PickRow(val key: String, val name: String, val count: Int?, val on: Boolean, val hidden: Boolean = false, val onHide: (() -> Unit)? = null, val onToggle: () -> Unit)

/** Wszystkie tagi, kategorie, słowa z opisów i wytwórnie. Zaznaczenia działają od razu, więc przycisk na dole zna liczbę filmów; strzałka wraca do okna filtrów. */
@Composable
internal fun ResultTagsScreen(c: VideoSearchController) {
    val colors = LocalClintColors.current
    val tints = partColors()
    val group = c.tagGroup
    // Na niskim ekranie (telefon poziomo) paski dzielą się wierszem, żeby zostało miejsce na listę.
    val low = LocalConfiguration.current.screenHeightDp < 480
    var text by rememberSaveable { mutableStateOf("") }
    val typed = VideoSearchMatcher.normalize(text)
    fun fits(name: String) = typed.isEmpty() || typed in VideoSearchMatcher.normalize(name)
    BackHandler { c.backToFilters() }

    val start = remember(text) { WordPick.part(text) }
    var words by remember { mutableStateOf<List<TagCount>>(emptyList()) }
    LaunchedEffect(start, c.wordTexts) {
        if (start == null) { words = emptyList(); return@LaunchedEffect }
        delay(WORDS_DELAY_MS)
        words = c.wordsLike(start)
    }
    val tags = tagRows(c, typed, ::fits)
    val studios = studioRows(c, typed, ::fits)
    val categories = categoryRows(c, typed, ::fits)
    val found = wordRows(c, words, start)

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().height(RESULTS_BAR_HEIGHT).padding(start = 4.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { c.backToFilters() }, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.video_search_back), tint = colors.onSurface) }
            Text(stringResource(R.string.video_search_open_tags), color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() })
            if (c.tagFilter.isNotEmpty() || c.tagExcluded.isNotEmpty() || c.studioFilter.isNotEmpty() || c.categoryFilter.isNotEmpty() || c.wordFilter.isNotEmpty()) SheetLink(stringResource(R.string.video_search_clear_short)) { c.clearTags() }
        }
        val switch = @Composable { modifier: Modifier -> GroupSwitch(group, listOf(c.tagCounts.count { fits(it.name) }, c.categoryCounts.count { fits(it.name) }, if (start == null) null else words.size, c.studioCounts.count { fits(it.name) }),
            listOf(c.tagFilter.size + c.tagExcluded.size, c.categoryFilter.size, c.wordFilter.size, c.studioFilter.size), modifier) { c.tagGroup = it } }
        if (!low) switch(Modifier.fillMaxWidth().padding(horizontal = 12.dp))
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = if (low) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (low) switch(Modifier.weight(1.4f).padding(end = 10.dp))
            SheetField(text, stringResource(if (group == TagGroup.WORDS) R.string.video_search_words_field else R.string.video_search_list_field), Modifier.weight(1f)) { text = it.take(60) }
            if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.video_search_clear_short), tint = colors.secondaryText, modifier = Modifier.size(19.dp)) }
        }
        val rows = when (group) { TagGroup.TAGS -> tags; TagGroup.CATEGORIES -> categories; TagGroup.WORDS -> found; TagGroup.STUDIOS -> studios }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (group) {
                    TagGroup.TAGS -> stringResource(R.string.video_search_pick_tags)
                    TagGroup.WORDS -> if (c.describable > 0) stringResource(R.string.video_search_words_known, c.described.size, c.describable) else ""
                    TagGroup.CATEGORIES -> stringResource(R.string.video_search_pick_categories)
                    TagGroup.STUDIOS -> stringResource(R.string.video_search_pick_studios)
                }, color = colors.secondaryText, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp)
            )
            // Zaznacza to, co pasuje do wpisanego tekstu.
            val free = rows.filter { !it.on && !it.hidden }
            val chosen = rows.filter { it.on }
            if (group == TagGroup.WORDS) {
                // Wszystkie znalezione słowa to po prostu wpisane litery, więc obejmą też filmy wczytane później.
                if (start != null && free.isNotEmpty()) SheetLink(stringResource(R.string.video_search_select_all)) { c.toggleWord(start.stored) }
            } else if (typed.isNotEmpty() && rows.isNotEmpty()) {
                if (free.isNotEmpty()) SheetLink(stringResource(R.string.video_search_select_all)) { free.map { it.name }.let { when (group) { TagGroup.TAGS -> c.chooseTags(it); TagGroup.CATEGORIES -> c.chooseCategories(it); else -> c.chooseStudios(it) } } }
                else if (chosen.isNotEmpty()) SheetLink(stringResource(R.string.video_search_select_none)) { chosen.map { it.name }.let { when (group) { TagGroup.TAGS -> c.dropTags(it); TagGroup.CATEGORIES -> c.dropCategories(it); else -> c.dropStudios(it) } } }
            }
        }
        // Po zmianie grupy albo tekstu lista zaczyna się od góry.
        key(group, typed) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                pickRows(rows, tints.getValue(when (group) { TagGroup.STUDIOS -> PartKind.STUDIO; TagGroup.CATEGORIES -> PartKind.CATEGORY; else -> PartKind.TAG }))
                if (rows.isEmpty()) item(key = "empty") {
                    Text(stringResource(if (group == TagGroup.WORDS && start == null) R.string.video_search_words_type else if (typed.isNotEmpty()) R.string.video_search_tags_no_match else if (group == TagGroup.STUDIOS) R.string.video_search_studios_none else if (group == TagGroup.CATEGORIES) R.string.video_search_categories_none else R.string.video_search_tags_none),
                        color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
                }
            }
        }
        val show = @Composable { modifier: Modifier -> SheetButton(pluralStringResource(R.plurals.video_search_show_films, c.rows.size, c.rows.size), strong = true, modifier = modifier) { c.closePanel() } }
        if (low) Row(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(end = 12.dp)) { ReadingStatus(c) }
            show(Modifier.weight(1f))
        } else Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 18.dp, vertical = 10.dp)) {
            ReadingStatus(c)
            show(Modifier.fillMaxWidth())
        }
    }
}

/** Kolejność pozycji trzyma się od otwarcia ekranu, wpisania tekstu albo końca wczytywania filmów. */
@Composable
private fun steady(typed: String, reading: Boolean, first: List<String>, all: List<String>, key: (String) -> String): List<String> {
    val last = remember(typed, reading) { arrayOf(emptyList<String>()) }
    return remember(last, first, all) { PickOrder.merge(last[0], first, all, key).also { last[0] = it } }
}

@Composable
private fun tagRows(c: VideoSearchController, typed: String, fits: (String) -> Boolean): List<PickRow> {
    val counts = remember(c.tagCounts) { c.tagCounts.associateBy { it.key } }
    val wanted = c.tagFilter.mapTo(HashSet()) { TagIndex.key(it) }
    val hidden = c.tagExcluded.mapTo(HashSet()) { TagIndex.key(it) }
    return steady(typed, c.tagProgress != null, (c.tagFilter + c.tagExcluded).filter(fits), c.tagCounts.map { it.name }.filter(fits), TagIndex::key).map { name ->
        val key = TagIndex.key(name)
        PickRow("t-$key", name, counts[key]?.count, key in wanted, key in hidden, onHide = { c.excludeTag(name) }) { if (key in hidden) c.excludeTag(name) else c.toggleTag(name) }
    }
}

@Composable
private fun studioRows(c: VideoSearchController, typed: String, fits: (String) -> Boolean): List<PickRow> {
    val counts = remember(c.studioCounts) { c.studioCounts.associate { StudioNames.key(it.name) to it.count } }
    val wanted = c.studioFilter.mapTo(HashSet()) { StudioNames.key(it) }
    return steady(typed, c.tagProgress != null, c.studioFilter.filter(fits), c.studioCounts.map { it.name }.filter(fits), StudioNames::key).map { name ->
        val key = StudioNames.key(name)
        PickRow("s-$key", name, counts[key], key in wanted) { c.toggleStudio(name) }
    }
}

@Composable
private fun categoryRows(c: VideoSearchController, typed: String, fits: (String) -> Boolean): List<PickRow> {
    val counts = remember(c.categoryCounts) { c.categoryCounts.associate { it.key to it.count } }
    val wanted = c.categoryFilter.mapTo(HashSet()) { TagIndex.key(it) }
    return steady(typed, c.tagProgress != null, c.categoryFilter.filter(fits), c.categoryCounts.map { it.name }.filter(fits), TagIndex::key).map { name ->
        val key = TagIndex.key(name)
        PickRow("g-$key", name, counts[key], key in wanted) { c.toggleCategory(name) }
    }
}

/** Zaznaczone słowa, których nie ma wśród znalezionych, są na górze; znalezione zostają na swoich miejscach. */
private fun wordRows(c: VideoSearchController, words: List<TagCount>, start: WordPick?): List<PickRow> {
    val chosen = c.wordFilter.map { WordPick(it) }
    val keys = chosen.mapTo(HashSet()) { it.key }
    // Słowa objęte zaznaczoną częścią („…ham…”) są już wybrane razem z nią.
    val listed = (if (start == null) emptyList() else words).map { it to WordPick(it.name) }.filter { (_, w) -> w.key in keys || chosen.none { it.covers(w) } }.distinctBy { it.second.key }
    val inList = listed.mapTo(HashSet()) { it.second.key }
    return chosen.filter { it.key !in inList }.distinctBy { it.key }.map { w -> PickRow("w-" + w.key, w.label, null, true) { c.toggleWord(w.stored) } } +
        listed.map { (t, w) -> PickRow("w-" + w.key, t.name, t.count, w.key in keys) { c.toggleWord(t.name) } }
}

private fun LazyListScope.pickRows(rows: List<PickRow>, tint: Color) = items(rows, key = { it.key }) { r ->
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).toggleable(r.on, role = Role.Checkbox) { r.onToggle() }.padding(start = 18.dp, end = if (r.onHide == null) 18.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(r.on, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = colors.primary, checkmarkColor = colors.onPrimary, uncheckedColor = colors.secondaryText))
            Text(r.name, color = if (r.hidden) colors.secondaryText else if (r.on) tint else colors.onSurface, fontSize = 15.sp, fontWeight = if (r.on) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (r.hidden) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f).padding(start = 14.dp, end = 8.dp))
            if (r.count != null && !r.hidden) Text(r.count.toString(), color = colors.secondaryText, fontSize = 13.sp)
        }
        if (r.onHide != null) Text(
            stringResource(if (r.hidden) R.string.video_search_hidden else R.string.video_search_hide), color = if (r.hidden) colors.colorError else colors.secondaryText, fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 1,
            modifier = Modifier.clickable(onClickLabel = stringResource(R.string.video_search_tag_exclude, r.name), role = Role.Button, onClick = r.onHide).widthIn(min = 68.dp).padding(start = 8.dp, end = 18.dp, top = 15.dp, bottom = 15.dp)
        )
    }
}

/** Trwające wczytywanie danych filmów z „×”, które je przerywa, albo przycisk wczytania pozostałych. */
@Composable
internal fun ReadingStatus(c: VideoSearchController, modifier: Modifier = Modifier) {
    val colors = LocalClintColors.current
    val reading = c.tagProgress
    if (reading != null) Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.primary)
        Text(stringResource(R.string.video_search_tags_progress, reading.first, reading.second), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
        IconButton(onClick = { c.stopReading() }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.video_search_tags_stop), tint = colors.secondaryText, modifier = Modifier.size(17.dp)) }
    } else if (!c.searching && c.tagsLeft > 0) Text(stringResource(R.string.video_search_tags_check, c.tagsLeft), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = modifier.clickable(role = Role.Button) { c.readMoreFilms() }.padding(vertical = 11.dp))
}

/** Przełącznik grup: pod nazwą liczba pozycji ([found], null: jeszcze nie szukano), a po „✓” liczba wybranych ([chosen]). */
@Composable
private fun GroupSwitch(group: TagGroup, found: List<Int?>, chosen: List<Int>, modifier: Modifier, onPick: (TagGroup) -> Unit) {
    val colors = LocalClintColors.current
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(colors.surface).padding(3.dp)) {
        TagGroup.entries.forEachIndexed { i, g ->
            val on = g == group
            val label = stringResource(g.label)
            Column(
                // Dłuższa nazwa dostaje więcej miejsca, żeby nie była ucinana.
                Modifier.weight(label.length + 6f).clip(RoundedCornerShape(9.dp)).background(if (on) colors.primary else Color.Transparent).selectable(selected = on, role = Role.Tab) { onPick(g) }.padding(horizontal = 2.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(label, color = if (on) colors.onPrimary else colors.onSurface, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(found[i]?.toString(), chosen[i].takeIf { it > 0 }?.let { "✓ $it" }).joinToString(" · ").ifEmpty { "–" }, color = if (on) colors.onPrimary else colors.secondaryText, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
            }
        }
    }
}
