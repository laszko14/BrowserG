package com.jhaiian.clint.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.delegates.isPlayableVideo
import com.jhaiian.clint.browser.delegates.playCapturedVideo
import com.jhaiian.clint.mediacapture.MediaCaptureStore
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlin.math.roundToInt

private const val POSITION_X_PREF = "media_capture_quick_play_x"
private const val POSITION_Y_PREF = "media_capture_quick_play_y"

@Composable
internal fun QuickPlayFab(
    activity: MainActivity,
    tabId: String,
    leftPx: Int,
    topPx: Int,
    rightPx: Int,
    bottomPx: Int,
    videoBarBounds: Rect?,
    megaFabBounds: Rect?,
    onDrawerBoundsChanged: (Rect?) -> Unit
) {
    val items by remember(tabId) { MediaCaptureStore.observe(tabId) }.collectAsState()
    val tab = activity.tabManager.activeTab ?: return
    val pageUrl = MediaCaptureStore.pageUrlFor(tabId) ?: tab.webView.url
    if (tab.id != tabId || tab.isRefreshLinkTab || items.none { it.isPlayableVideo(pageUrl) }) return

    val colors = LocalClintColors.current
    val density = LocalDensity.current
    val prefs = activity.prefs
    val buttonSize = 56.dp
    val sizePx = with(density) { buttonSize.roundToPx() }
    val marginPx = with(density) { 16.dp.roundToPx() }
    var settled by remember(prefs) {
        mutableStateOf(
            Offset(
                prefs.getFloat(POSITION_X_PREF, 1f).takeIf { it in 0f..1f } ?: 1f,
                prefs.getFloat(POSITION_Y_PREF, 1f).takeIf { it in 0f..1f } ?: 1f
            )
        )
    }
    var rootOrigin by remember { mutableStateOf<Offset?>(null) }
    val currentVideoBarBounds by rememberUpdatedState(videoBarBounds)
    val currentMegaFabBounds by rememberUpdatedState(megaFabBounds)

    fun overlapsFloatingControl(bounds: Rect): Boolean =
        currentVideoBarBounds?.overlaps(bounds) == true || currentMegaFabBounds?.overlaps(bounds) == true
    BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned { rootOrigin = it.positionInRoot() }
    ) {
        val width = constraints.maxWidth - leftPx - rightPx - sizePx
        val height = constraints.maxHeight - topPx - bottomPx - sizePx
        if (width < 0 || height < 0) return@BoxWithConstraints
        val marginX = minOf(marginPx, width / 2)
        val marginY = minOf(marginPx, height / 2)
        val start = IntOffset(leftPx + marginX, topPx + marginY)
        val travel = IntOffset(width - 2 * marginX, height - 2 * marginY)
        var dragDelta by remember(tabId, start, travel) { mutableStateOf<Offset?>(null) }
        fun positionFor(delta: Offset): IntOffset {
            val x = (settled.x * travel.x + delta.x).coerceIn(0f, travel.x.toFloat())
            val y = (settled.y * travel.y + delta.y).coerceIn(0f, travel.y.toFloat())
            return IntOffset(start.x + x.roundToInt(), start.y + y.roundToInt())
        }

        fun boundsAt(origin: Offset, position: IntOffset): Rect = Rect(
            origin + Offset(position.x.toFloat(), position.y.toFloat()),
            Size(sizePx.toFloat(), sizePx.toFloat())
        )

        val position = positionFor(dragDelta ?: Offset.Zero)
        val origin = rootOrigin ?: return@BoxWithConstraints
        val overlapsControl = overlapsFloatingControl(boundsAt(origin, position))
        if (overlapsControl && dragDelta == null) return@BoxWithConstraints

        DisposableEffect(Unit) {
            onDispose { onDrawerBoundsChanged(null) }
        }
        Surface(
            modifier = Modifier.absoluteOffset { position }.size(buttonSize)
                .onGloballyPositioned { onDrawerBoundsChanged(it.boundsInWindow()) }
                .alpha(if (overlapsControl) 0f else 1f),
            shape = RoundedCornerShape(16.dp),
            color = colors.buttonBackground,
            contentColor = colors.buttonIconTint,
            shadowElevation = 6.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(role = Role.Button) { activity.playCapturedVideo(tabId) }
                    .pointerInput(tabId, start, travel, sizePx) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragDelta = Offset.Zero },
                            onDrag = { _, amount ->
                                val movement = (dragDelta ?: Offset.Zero) + amount
                                val settledX = settled.x * travel.x
                                val settledY = settled.y * travel.y
                                dragDelta = Offset(
                                    movement.x.coerceIn(-settledX, travel.x - settledX),
                                    movement.y.coerceIn(-settledY, travel.y - settledY)
                                )
                            },
                            onDragCancel = { dragDelta = null },
                            onDragEnd = {
                                val movement = dragDelta ?: Offset.Zero
                                val finalOrigin = rootOrigin
                                if (movement != Offset.Zero && finalOrigin != null &&
                                    !overlapsFloatingControl(boundsAt(finalOrigin, positionFor(movement)))
                                ) {
                                    settled = Offset(
                                        if (travel.x == 0) settled.x else (settled.x + movement.x / travel.x).coerceIn(0f, 1f),
                                        if (travel.y == 0) settled.y else (settled.y + movement.y / travel.y).coerceIn(0f, 1f)
                                    )
                                    prefs.edit().putFloat(POSITION_X_PREF, settled.x)
                                        .putFloat(POSITION_Y_PREF, settled.y).apply()
                                }
                                dragDelta = null
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.media_capture_play_best))
            }
        }
    }
}
