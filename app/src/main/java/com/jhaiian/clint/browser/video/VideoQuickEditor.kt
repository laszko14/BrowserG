package com.jhaiian.clint.browser.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.ClintSlider
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlin.math.roundToInt

private const val ALIGN_REACH_DP = 8f

/** Rozmieszczanie guzików na obrazie filmu: przeciąganie palcem, rozmiar i przezroczystość. */
@Composable
internal fun VideoQuickEditor(buttons: List<QuickButton>, rate: Float, saved: QuickLook, onDone: (QuickLook) -> Unit, onCancel: () -> Unit) {
    val density = LocalDensity.current
    val d = density.density
    val colors = LocalClintColors.current
    val insetLeft = WindowInsets.displayCutout.getLeft(density, LocalLayoutDirection.current).toFloat()
    var look by remember { mutableStateOf(saved) }
    BackHandler(onBack = onCancel)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            // Zatrzymuje dotyk, żeby nie trafiał w sterowanie pod spodem.
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val isLandscape = width > height
        val centers = look.centers(buttons, width, height, insetLeft, d)

        Column(
            Modifier
                .align(if (isLandscape) Alignment.CenterEnd else Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(16.dp)
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.popupBackground)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(stringResource(R.string.video_quick_edit_hint), color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            EditorSlider(stringResource(R.string.video_quick_size, look.sizeDp), look.sizeDp, QuickLook.SIZE_RANGE) { look = look.copy(sizeDp = it) }
            EditorSlider(stringResource(R.string.video_quick_opacity, look.opacityPercent), look.opacityPercent, QuickLook.OPACITY_RANGE) { look = look.copy(opacityPercent = it) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { look = QuickLook().withPlaces(!isLandscape, look.places(!isLandscape)) }) {
                    Text(stringResource(R.string.video_quick_reset), color = colors.primary)
                }
                Row {
                    TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel), color = colors.primary) }
                    TextButton(onClick = { onDone(look) }) { Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Bold) }
                }
            }
        }

        buttons.forEachIndexed { index, button ->
            key(button) {
                val size = look.sizeDp * d
                val center by rememberUpdatedState(centers[index])
                // Pierwszy ruch zapisuje miejsca wszystkich guzików, żeby reszta kolumny została tam, gdzie stoi.
                val move by rememberUpdatedState { raw: Offset ->
                    val others = centers.filterIndexed { i, _ -> i != index }
                    val placed = keepOnScreen(alignToOthers(raw, others, ALIGN_REACH_DP * d), size, width, height)
                    val all = buttons.indices.associate { i ->
                        val c = if (i == index) placed else centers[i]
                        buttons[i] to Offset(c.x / width, c.y / height)
                    }
                    look = look.withPlaces(isLandscape, look.places(isLandscape) + all)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .offset { IntOffset((centers[index].x - size / 2f).roundToInt(), (centers[index].y - size / 2f).roundToInt()) }
                        .size(look.sizeDp.dp)
                        .pointerInput(Unit) {
                            var raw = Offset.Zero
                            detectDragGestures(onDragStart = { raw = center }) { change, amount ->
                                change.consume()
                                raw += amount
                                move(raw)
                            }
                        }
                ) {
                    QuickButtonFace(button, rate, look)
                    Box(Modifier.fillMaxSize().border(1.5.dp, colors.primary, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun EditorSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Text(label, color = LocalClintColors.current.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    ClintSlider(value = value.toFloat(), onValueChange = { onChange(it.roundToInt()) }, valueRange = range.first.toFloat()..range.last.toFloat())
}
