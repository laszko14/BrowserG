package com.jhaiian.clint.settings.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.markers.MarkerPalette
import com.jhaiian.clint.browser.markers.MarkerFrameStyle
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Suwak grubości ramki znacznika z podglądem na żywo: trzy miniatury w trzech kolorach poświaty. */
@Composable
internal fun MarkerFrameWidthRow(width: Int, onWidthChange: (Int) -> Unit, onWidthCommitted: (Int) -> Unit) {
    val colors = LocalClintColors.current
    val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(androidx.compose.ui.platform.LocalContext.current)
    var count by remember { mutableStateOf(MarkerPalette.count(prefs)) }
    val slotColors = remember { mutableStateListOf<Color>().also { l -> repeat(MarkerPalette.count(prefs)) { l.add(MarkerPalette.color(prefs, it)) } } }
    var editing by remember { mutableStateOf<Int?>(null) }
    var slider by remember(width) { mutableFloatStateOf(width.toFloat()) }
    val shown = slider.toInt().coerceIn(MarkerFrameStyle.MIN_WIDTH, MarkerFrameStyle.MAX_WIDTH)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.video_markers_frame_width_title), color = colors.onSurface,
            fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        Text(stringResource(R.string.video_markers_frame_width_summary, shown), color = colors.secondaryText,
            fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        Slider(
            value = slider,
            onValueChange = { slider = it; onWidthChange(it.toInt()) },
            onValueChangeFinished = { onWidthCommitted(slider.toInt().coerceIn(MarkerFrameStyle.MIN_WIDTH, MarkerFrameStyle.MAX_WIDTH)) },
            valueRange = MarkerFrameStyle.MIN_WIDTH.toFloat()..MarkerFrameStyle.MAX_WIDTH.toFloat(),
            steps = MarkerFrameStyle.MAX_WIDTH - MarkerFrameStyle.MIN_WIDTH - 1,
            colors = SliderDefaults.colors(thumbColor = colors.primary, activeTrackColor = colors.primary),
            modifier = Modifier.padding(top = 4.dp)
        )
        for (rowStart in 0 until count step 4) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (slot in rowStart until rowStart + 4) {
                    if (slot < count) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            SampleThumbnail(slotColors[slot], shown)
                            IconButton(onClick = { editing = slot }) {
                                Icon(Icons.Filled.Palette, contentDescription = stringResource(R.string.video_markers_color_slot, slot + 1),
                                    tint = colors.primary)
                            }
                        }
                    } else Spacer(Modifier.weight(1f))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.video_markers_color_count, count), color = colors.secondaryText,
                fontSize = 13.sp, modifier = Modifier.weight(1f))
            IconButton(enabled = count > MarkerPalette.MIN_SLOTS, onClick = {
                count -= 1; slotColors.removeAt(slotColors.lastIndex); MarkerPalette.setCount(prefs, count)
            }) { Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.video_markers_color_remove), tint = colors.primary) }
            IconButton(enabled = count < MarkerPalette.MAX_SLOTS, onClick = {
                slotColors.add(MarkerPalette.color(prefs, count)); count += 1; MarkerPalette.setCount(prefs, count)
            }) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.video_markers_color_add), tint = colors.primary) }
        }
    }
    editing?.let { slot ->
        MarkerShadeDialog(
            initial = slotColors[slot],
            onPick = { picked ->
                MarkerPalette.set(prefs, slot, picked)
                slotColors[slot] = MarkerPalette.color(prefs, slot)
                editing = null
            },
            onReset = {
                MarkerPalette.reset(prefs, slot)
                slotColors[slot] = MarkerPalette.color(prefs, slot)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
}

/** Paleta: gotowe odcienie plus suwaki odcienia i jasności dla dokładnego koloru. */
@Composable
private fun MarkerShadeDialog(initial: Color, onPick: (Color) -> Unit, onReset: () -> Unit, onDismiss: () -> Unit) {
    val colors = LocalClintColors.current
    val start = remember(initial) { FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) } }
    var hue by remember(initial) { mutableFloatStateOf(start[0]) }
    var value by remember(initial) { mutableFloatStateOf(start[2].coerceIn(0.35f, 1f)) }
    var sat by remember(initial) { mutableFloatStateOf(start[1].coerceIn(0.3f, 1f)) }
    val current = Color.hsv(hue, sat, value)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.video_markers_color_pick_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp)).background(current))
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (rowStart in 0 until 12 step 6) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            for (i in rowStart until rowStart + 6) {
                                val preset = Color.hsv(i * 30f, 0.85f, 0.95f)
                                Box(Modifier.size(36.dp).clip(CircleShape).background(preset).clickable {
                                    hue = i * 30f; sat = 0.85f; value = 0.95f
                                })
                            }
                        }
                    }
                }
                Text(stringResource(R.string.video_markers_color_hue), color = colors.popupText, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp))
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(
                    Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, sat, value) })))
                Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..359f,
                    colors = SliderDefaults.colors(thumbColor = current, activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent))
                Text(stringResource(R.string.video_markers_color_brightness), color = colors.popupText, fontSize = 13.sp)
                Slider(value = value, onValueChange = { value = it }, valueRange = 0.35f..1f,
                    colors = SliderDefaults.colors(thumbColor = current, activeTrackColor = current))
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(current) }) { Text(stringResource(R.string.action_ok), color = colors.primary) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onReset) { Text(stringResource(R.string.video_markers_color_reset), color = colors.primary) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = colors.primary) }
            }
        }
    )
}

@Composable
private fun SampleThumbnail(frame: Color, widthDp: Int) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(4.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3B4A63), Color(0xFF1B2230))))
            .border(widthDp.dp, frame),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White.copy(alpha = 0.8f),
            modifier = Modifier.size(28.dp))
    }
}
