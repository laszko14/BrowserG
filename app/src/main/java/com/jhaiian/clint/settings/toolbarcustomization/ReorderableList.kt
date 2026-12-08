package com.jhaiian.clint.settings.toolbarcustomization

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal val ReorderRowHeight = 56.dp

@Composable
internal fun <T : Any> ReorderableList(
    items: MutableList<T>,
    onChanged: () -> Unit,
    icon: (T) -> ImageVector,
    title: @Composable (T) -> String,
    scrollState: ScrollState? = null,
    viewportInWindow: () -> Rect? = { null },
    trailing: @Composable (T) -> Unit
) {
    val colors = LocalClintColors.current
    val rowHeightPx = with(LocalDensity.current) { ReorderRowHeight.toPx() }
    var dragging by remember { mutableStateOf<T?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    val onOrderChanged by rememberUpdatedState(onChanged)
    val currentItems by rememberUpdatedState(items)
    val viewport by rememberUpdatedState(viewportInWindow)
    val edgePx = with(LocalDensity.current) { 40.dp.toPx() }
    val speedPx = with(LocalDensity.current) { 16.dp.toPx() }

    fun moveDragged(item: T, deltaY: Float) {
        val current = currentItems.indexOf(item)
        if (current < 0) return
        dragOffset += deltaY
        val target = (current + (dragOffset / rowHeightPx).roundToInt()).coerceIn(0, currentItems.lastIndex)
        if (target != current) {
            currentItems.add(target, currentItems.removeAt(current))
            dragOffset -= (target - current) * rowHeightPx
        }
        if (scrollState != null && (target == 0 || target == currentItems.lastIndex)) {
            dragOffset = dragOffset.coerceIn(-rowHeightPx / 2, rowHeightPx / 2)
        }
    }

    LaunchedEffect(dragging, scrollState) {
        val item = dragging ?: return@LaunchedEffect
        val scroll = scrollState ?: return@LaunchedEffect
        while (dragging == item) {
            delay(16)
            val bounds = viewport() ?: continue
            val band = edgePx.coerceAtMost(bounds.height / 3)
            if (band <= 0f) continue
            val direction = when {
                pointerY < bounds.top + band -> (pointerY - bounds.top - band) / band
                pointerY > bounds.bottom - band -> (pointerY - bounds.bottom + band) / band
                else -> 0f
            }
            if (direction != 0f) moveDragged(item, scroll.scrollBy(direction.coerceIn(-1f, 1f) * speedPx))
        }
    }
    val moveUp = stringResource(R.string.link_context_move_up)
    val moveDown = stringResource(R.string.link_context_move_down)
    Column {
        items.toList().forEach { item ->
            key(item) {
                val isDragging = dragging == item
                var handle by remember { mutableStateOf<LayoutCoordinates?>(null) }
                val index = items.indexOf(item)
                val moves = if (scrollState != null) buildList {
                    fun moveTo(target: Int): Boolean {
                        val current = items.indexOf(item)
                        if (current < 0 || target !in items.indices) return false
                        items.add(target, items.removeAt(current))
                        onOrderChanged()
                        return true
                    }
                    if (index > 0) add(CustomAccessibilityAction(moveUp) { moveTo(items.indexOf(item) - 1) })
                    if (index < items.lastIndex) add(CustomAccessibilityAction(moveDown) { moveTo(items.indexOf(item) + 1) })
                } else emptyList()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(ReorderRowHeight)
                        .then(if (moves.isEmpty()) Modifier else Modifier.semantics(mergeDescendants = true) { customActions = moves })
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffset else 0f
                            val lift = if (isDragging) 1.03f else 1f
                            scaleX = lift
                            scaleY = lift
                        }
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDragging) colors.surface else colors.surfaceVariant)
                        .padding(start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .then(if (scrollState == null) Modifier else Modifier.onGloballyPositioned { handle = it })
                            .pointerInput(item, items, scrollState) {
                                detectDragGestures(
                                    onDragStart = { position ->
                                        pointerY = handle?.takeIf { it.isAttached }?.localToWindow(position)?.y ?: 0f
                                        dragging = item
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        pointerY += amount.y
                                        moveDragged(item, amount.y)
                                    },
                                    onDragEnd = {
                                        dragging = null
                                        dragOffset = 0f
                                        onOrderChanged()
                                    },
                                    onDragCancel = {
                                        dragging = null
                                        dragOffset = 0f
                                        onOrderChanged()
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.DragIndicator,
                            contentDescription = stringResource(R.string.menu_customization_drag_handle_desc),
                            tint = colors.secondaryText,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(colors.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon(item), contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        title(item),
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                    )
                    trailing(item)
                }
            }
        }
    }
}

