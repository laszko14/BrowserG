package com.jhaiian.clint.browser.video

import android.content.Context
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Process
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import com.jhaiian.clint.mediacapture.formatMediaPreviewClock
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale

/*
 * HUD w rogach i mini pasek postępu, przeniesione z MpvG (HudOverlay.kt i MiniProgressBar.kt, licencja Apache 2.0).
 * Nie reagują na dotyk, więc nie blokują gestów.
 */

private val HudBackground = Color(0xB30B1220)
private const val EDGE_DP = 8
private const val TOP_CONTROLS_DP = 56
private const val CAPSULE_DP = 40

/**
 * [controlsHeight] = wysokość dolnego sterowania, nad które odsuwają się dolne rogi.
 * [bottomLeftGap] = miejsce dla przycisków z lewej, gdy sterowanie jest widoczne na niskim ekranie.
 */
@Composable
internal fun VideoHud(video: VideoUiState, positionMs: Long, controlsVisible: Boolean, controlsHeight: Dp, bottomLeftGap: Dp, bottomSpace: Dp) {
    val context = LocalContext.current
    val placements = remember { VideoHudSettings.placements(context) }
    var clock by remember { mutableStateOf("") }
    var battery by remember { mutableIntStateOf(-1) }
    var download by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(Unit) {
        val timeFormat = DateFormat.getTimeFormat(context)
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val readDownload = placements.getValue(HudItem.DOWNLOAD).corner != null
        var bytes = -1L
        var readAt = 0L
        while (true) {
            clock = timeFormat.format(Date())
            battery = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (readDownload) {
                // Strona nie podaje prędkości filmu, więc to cały ruch przeglądarki.
                val now = SystemClock.elapsedRealtime()
                val total = TrafficStats.getUidRxBytes(Process.myUid())
                download = megabitsPerSecond(bytes, total, now - readAt)
                bytes = total
                readAt = now
            }
            delay(1000)
        }
    }

    fun textsOf(item: HudItem): List<Pair<String, Color>> {
        val color = Color(item.color)
        return when (item) {
            HudItem.CLOCK -> if (clock.isEmpty()) emptyList() else listOf(clock to color)
            HudItem.BATTERY -> if (battery in 0..100) listOf("$battery%" to color) else emptyList()
            HudItem.SPEED -> listOf(quickValueLabel(QuickButton.SPEED, video.rate) to color)
            HudItem.DOWNLOAD -> download?.let { listOf(String.format(Locale.getDefault(), "%.1f Mb/s", it) to color) }.orEmpty()
            HudItem.ELAPSED -> listOf(formatMediaPreviewClock(positionMs) to color)
            HudItem.REMAINING -> {
                if (video.durationMs <= 0) return emptyList()
                val remaining = (video.durationMs - positionMs).coerceAtLeast(0L)
                listOfNotNull(
                    "\u2212${formatMediaPreviewClock(remaining)}" to Color.White,
                    remainingAtRate(remaining, video.rate)?.let { "\u2212${formatMediaPreviewClock(it)}" to color }
                )
            }
        }
    }

    val topShift by animateDpAsState(if (controlsVisible) TOP_CONTROLS_DP.dp else 0.dp, label = "hudTop")
    val bottomShift by animateDpAsState(if (controlsVisible) controlsHeight else bottomSpace, label = "hudBottom")
    val leftShift by animateDpAsState(if (controlsVisible) bottomLeftGap else 0.dp, label = "hudLeft")
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current.containerSize
    val view = LocalView.current
    // W pionie otwór jest u góry i omija go odstęp całego HUD.
    val sideCutout = WindowInsets.displayCutout.let { it.getLeft(density, direction) > 0 || it.getRight(density, direction) > 0 }
    val holes = remember(sideCutout, window) {
        if (!sideCutout) emptyList()
        else ViewCompat.getRootWindowInsets(view)?.displayCutout?.boundingRects.orEmpty().map { CameraHole(it.left, it.top, it.right, it.bottom) }
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))) {
        HudCorner.entries.forEach { corner ->
            val texts = HudItem.entries.filter { placements.getValue(it).corner == corner }
                .flatMap { item -> textsOf(item).map { Triple(it.first, it.second, placements.getValue(item).scalePercent) } }
            if (texts.isEmpty()) return@forEach
            val fromEdge = EDGE_DP.dp + if (corner.top) topShift else bottomShift
            val camera = with(density) {
                val toEdge = fromEdge + (CAPSULE_DP * texts.maxOf { it.third } / 100).dp
                cameraShift(holes, corner, window.width, window.height, fromEdge.roundToPx(), toEdge.roundToPx()).toDp()
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(
                        when (corner) {
                            HudCorner.TOP_LEFT -> Alignment.TopStart
                            HudCorner.TOP_RIGHT -> Alignment.TopEnd
                            HudCorner.BOTTOM_LEFT -> Alignment.BottomStart
                            HudCorner.BOTTOM_RIGHT -> Alignment.BottomEnd
                        }
                    )
                    .padding(
                        start = EDGE_DP.dp + maxOf(if (corner.left) camera else 0.dp, if (corner == HudCorner.BOTTOM_LEFT) leftShift else 0.dp),
                        end = EDGE_DP.dp + if (corner.left) 0.dp else camera,
                        top = if (corner.top) fromEdge else EDGE_DP.dp,
                        bottom = if (corner.top) EDGE_DP.dp else fromEdge
                    )
                    .background(HudBackground, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                texts.forEach { (text, color, scale) ->
                    Text(text, color = color, fontSize = (14f * scale / 100f).sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** Cienki pasek na dole: pozycja, a jaśniej część już wczytana. */
@Composable
internal fun VideoMiniBar(positionMs: Long, bufferedMs: Long, durationMs: Long, thicknessDp: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(thicknessDp.dp)) {
        val position = size.width * (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val buffered = size.width * bufferedFraction(positionMs, bufferedMs, durationMs)
        drawRect(Color.Black.copy(alpha = 0.32f))
        drawRect(Color.White.copy(alpha = 0.5f), Offset(position, 0f), Size(buffered - position, size.height))
        drawRect(color.copy(alpha = 0.9f), size = Size(position, size.height))
    }
}
