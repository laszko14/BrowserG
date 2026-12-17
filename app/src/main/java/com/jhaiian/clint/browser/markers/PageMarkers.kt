package com.jhaiian.clint.browser.markers

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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

    fun apply(context: Context, profile: String, key: String, url: String, desired: Boolean, slot: Int, title: String = "") {
        val store = SqliteVideoMarkerStore(context.applicationContext)
        val access = VideoMarkerStorage.access(profile, store)
        if (access == null) {
            Toast.makeText(context, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show()
            return
        }
        VideoMarkerStorage.mutate(access, store, key, desired, slot, url, title) { result, _ ->
            if (result == MarkerMutationResult.UNCONFIRMED) Toast.makeText(context, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show()
        }
    }
}

/** Wybór koloru znacznika bieżącej strony; dla już oznaczonej strony zaznacza obecny kolor i daje „Usuń znacznik”. */
@Composable
internal fun PageMarkDialog(currentSlot: Int?, onPick: (Int) -> Unit, onRemove: () -> Unit, onCancel: () -> Unit) {
    val colors = LocalClintColors.current
    val prefs = PreferenceManager.getDefaultSharedPreferences(LocalContext.current)
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.popupBackground,
        title = {
            Text(
                stringResource(if (currentSlot == null) R.string.video_markers_page_mark_title else R.string.video_markers_page_marked_title),
                color = colors.popupText, fontSize = 18.sp
            )
        },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (slot in 0 until MarkerPalette.SLOTS) {
                    val current = currentSlot != null && MarkerPalette.slot(currentSlot) == slot
                    Box(
                        Modifier.clip(CircleShape).clickable { onPick(slot) }.padding(4.dp)
                            .size(48.dp).clip(CircleShape).background(MarkerPalette.color(prefs, slot))
                            .border(BorderStroke(if (current) 4.dp else 2.dp, if (current) colors.popupText else colors.popupStroke), CircleShape)
                    )
                }
            }
        },
        confirmButton = {
            if (currentSlot != null) TextButton(onClick = onRemove) { Text(stringResource(R.string.video_markers_unmark), color = colors.colorError) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}
