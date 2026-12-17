package com.jhaiian.clint.browser.markers

import android.content.SharedPreferences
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.preference.PreferenceManager
import org.json.JSONArray
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/**
 * Paleta 4 slotów koloru poświaty. W znaczniku zapisywany jest numer slotu (0 = pierwszy, domyślnie zielony, jak przed 0.9.9),
 * a odcień slotu jest w ustawieniach, więc zmiana odcienia przekolorowuje także starsze znaczniki tego slotu.
 */
internal object MarkerPalette {
    const val SLOTS = 4
    private val defaults = intArrayOf(0xFF20BE62.toInt(), 0xFFE5393B.toInt(), 0xFFFF8A00.toInt(), 0xFF2F80ED.toInt())

    fun slot(id: Int): Int = if (id in 0 until SLOTS) id else 0
    private fun key(slot: Int) = "video_marker_color_$slot"

    fun color(prefs: SharedPreferences, slot: Int): Color {
        val id = slot(slot)
        val value = runCatching { prefs.getInt(key(id), defaults[id]) }.getOrDefault(defaults[id])
        return Color(value or 0xFF000000.toInt())
    }

    fun set(prefs: SharedPreferences, slot: Int, color: Color) {
        prefs.edit().putInt(key(slot(slot)), color.toArgb() or 0xFF000000.toInt()).apply()
    }

    fun reset(prefs: SharedPreferences, slot: Int) {
        prefs.edit().remove(key(slot(slot))).apply()
    }

    fun hex(prefs: SharedPreferences, slot: Int): String =
        "#%06x".format(color(prefs, slot).toArgb() and 0xFFFFFF)

    fun allHex(prefs: SharedPreferences): JSONArray = JSONArray((0 until SLOTS).map { hex(prefs, it) })
}

internal object MarkerFrameStyle {
    const val PREF_WIDTH = "video_marker_frame_width"
    const val MIN_WIDTH = 2
    const val MAX_WIDTH = 8
    const val DEFAULT_WIDTH = 3

    fun width(prefs: SharedPreferences): Int =
        runCatching { prefs.getInt(PREF_WIDTH, DEFAULT_WIDTH) }.getOrDefault(DEFAULT_WIDTH)
            .coerceIn(MIN_WIDTH, MAX_WIDTH)
}

/** Zwarte okienko wyboru koloru poświaty, pokazywane po wybraniu „Oznacz film”. Zwraca numer slotu. */
@Composable
internal fun MarkerColorDialog(onPick: (Int) -> Unit, onCancel: () -> Unit) {
    val colors = LocalClintColors.current
    val prefs = PreferenceManager.getDefaultSharedPreferences(LocalContext.current)
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.video_markers_color_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (slot in 0 until MarkerPalette.SLOTS) {
                    Box(
                        Modifier.clip(CircleShape).clickable { onPick(slot) }.padding(4.dp)
                            .size(48.dp).clip(CircleShape).background(MarkerPalette.color(prefs, slot))
                            .border(BorderStroke(2.dp, colors.popupStroke), CircleShape)
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = colors.primary) }
        }
    )
}
