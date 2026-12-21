package com.jhaiian.clint.browser.markers

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import org.json.JSONObject

/**
 * Oznaczanie bieżącej strony z filmem (z pływającego przycisku Play). Klucz liczy ten sam [VideoMarkerResolver]
 * co przy oznaczaniu miniatury, na adresie strony bez fragmentu, więc znacznik pasuje do miniatury tej strony na liście.
 */
internal object PageMarkers {
    /** Adres strony bez fragmentu (#...) albo null, gdy to nie zwykła strona http(s). */
    fun cleanUrl(url: String?): String? {
        if (VideoMarkerResolver.target(url) == null) return null
        return url!!.substringBefore('#')
    }

    fun keyFor(url: String): String? =
        VideoMarkerResolver.resolve(JSONObject().put("proof", "EXACT_ONLY").put("target", url))
            .candidate?.takeIf { it.canMark }?.key

    /** Kolor (numer slotu) zapisanego znacznika albo null; wywołuj poza głównym wątkiem. */
    fun colorOf(context: Context, profile: String, key: String): Int? =
        runCatching { SqliteVideoMarkerStore(context.applicationContext).markedColors(profile, setOf(key))[key] }.getOrNull()

    fun apply(context: Context, profile: String, key: String, url: String, desired: Boolean, slot: Int, title: String = "", tagIds: List<Long> = emptyList()) {
        val store = SqliteVideoMarkerStore(context.applicationContext)
        val access = VideoMarkerStorage.access(profile, store)
        if (access == null) {
            Toast.makeText(context, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show()
            return
        }
        VideoMarkerStorage.mutate(access, store, key, desired, slot, url, title) { result, _ ->
            if (result == MarkerMutationResult.UNCONFIRMED) Toast.makeText(context, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show()
            else if (desired) MarkedVideos.applyTagsAsync(context, profile, key, tagIds)
        }
    }
}

/**
 * Okno oznaczania: kolor (4 pola) i, przy nowym znaczniku, tagi do nadania od razu. Tagi z poprzedniego oznaczenia są
 * domyślnie zaznaczone (można je odznaczyć), nowy tag tworzy pole z ikoną +. Dla już oznaczonej strony zaznacza obecny
 * kolor i daje „Usuń znacznik” ([onRemove] != null).
 */
@Composable
internal fun PageMarkDialog(
    currentSlot: Int?, onPick: (Int, List<Long>) -> Unit, onRemove: (() -> Unit)?, onCancel: () -> Unit, titleRes: Int? = null
) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var tags by remember { mutableStateOf<List<MarkerTag>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var newName by remember { mutableStateOf("") }
    val withTags = currentSlot == null
    LaunchedEffect(withTags) {
        if (!withTags) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { MarkedVideos.allTags(context.applicationContext) }
        tags = loaded
        selected = MarkedVideosPrefs.defaultTags(prefs).filterTo(mutableSetOf()) { id -> loaded.any { it.id == id } }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.popupBackground,
        title = {
            Text(
                stringResource(titleRes ?: if (currentSlot == null) R.string.video_markers_page_mark_title else R.string.video_markers_page_marked_title),
                color = colors.popupText, fontSize = 18.sp
            )
        },
        text = {
            Column {
                if (withTags) Text(stringResource(R.string.video_markers_color_title), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                MarkerPalette.count(prefs)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (rowStart in 0 until MarkerPalette.SLOTS step 4) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            for (slot in rowStart until minOf(rowStart + 4, MarkerPalette.SLOTS)) {
                                val current = currentSlot != null && MarkerPalette.slot(currentSlot) == slot
                                Box(
                                    Modifier.clip(CircleShape).clickable {
                                        if (withTags) MarkedVideosPrefs.saveDefaultTags(prefs, selected)
                                        onPick(slot, if (withTags) selected.toList() else emptyList())
                                    }.padding(4.dp)
                                        .size(48.dp).clip(CircleShape).background(MarkerPalette.color(prefs, slot))
                                        .border(BorderStroke(if (current) 4.dp else 2.dp, if (current) colors.popupText else colors.popupStroke), CircleShape)
                                )
                            }
                        }
                    }
                }
                if (withTags) {
                    Text(stringResource(R.string.marked_videos_tags), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                    if (tags.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            tags.forEach { tag ->
                                val on = tag.id in selected
                                val tint = if (tag.color != 0) Color(tag.color) else colors.primary
                                Box(
                                    Modifier.clip(RoundedCornerShape(16.dp))
                                        .background(if (on) tint.copy(alpha = 0.3f) else colors.surfaceVariant)
                                        .border(1.5.dp, if (on) tint else Color.Transparent, RoundedCornerShape(16.dp))
                                        .clickable { selected = if (on) selected - tag.id else selected + tag.id }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("#" + tag.name, color = if (on) tint else colors.popupText, fontSize = 13.sp, maxLines = 1) }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName, onValueChange = { newName = it.take(MarkedVideos.MAX_TAG_LENGTH) }, singleLine = true,
                            placeholder = { Text(stringResource(R.string.marked_videos_tag_new)) }, modifier = Modifier.weight(1f)
                        )
                        IconButton(enabled = newName.isNotBlank(), onClick = {
                            val name = newName
                            newName = ""
                            scope.launch {
                                val created = withContext(Dispatchers.IO) { MarkedVideos.createTag(context.applicationContext, name) }
                                if (created != null) {
                                    tags = withContext(Dispatchers.IO) { MarkedVideos.allTags(context.applicationContext) }
                                    selected = selected + created.id
                                }
                            }
                        }) {
                            Icon(Icons.Filled.Add, stringResource(R.string.marked_videos_tag_create), tint = if (newName.isNotBlank()) colors.primary else colors.secondaryText)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (onRemove != null && currentSlot != null) TextButton(onClick = onRemove) { Text(stringResource(R.string.video_markers_unmark), color = colors.colorError) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}
