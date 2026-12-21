package com.jhaiian.clint.browser.markers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.ui.theme.LocalClintColors

/**
 * Wszystkie tagi jako chipy zawijane do kolejnych wierszy. Zwykły tryb: dotyk przełącza zaznaczenie ([onToggle]).
 * Tryb [reorder]: chip ma uchwyt, a przytrzymanie i przeciągnięcie zmienia jego miejsce; każda zmiana kolejności
 * trafia do [onMove] jako nowa lista (zapis do bazy robi wywołujący).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagChipFlow(
    tags: List<MarkerTag>,
    selected: Set<Long>,
    reorder: Boolean,
    onToggle: (Long) -> Unit,
    onMove: (List<MarkerTag>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalClintColors.current
    var dragId by remember { mutableStateOf<Long?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    val bounds = remember { mutableMapOf<Long, Rect>() }
    val latest by rememberUpdatedState(tags)
    val latestMove by rememberUpdatedState(onMove)
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.forEach { tag ->
            key(tag.id) {
                val on = tag.id in selected
                val tint = if (tag.color != 0) Color(tag.color) else colors.primary
                val dragging = dragId == tag.id
                val shape = RoundedCornerShape(16.dp)
                Row(
                    Modifier
                        .onGloballyPositioned { bounds[tag.id] = it.boundsInRoot() }
                        .then(
                            if (reorder) Modifier.pointerInput(tag.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { offset ->
                                        dragId = tag.id
                                        grab = offset
                                        pointer = (bounds[tag.id]?.topLeft ?: Offset.Zero) + offset
                                    },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        pointer += delta
                                        val list = latest
                                        val from = list.indexOfFirst { it.id == tag.id }
                                        val to = list.indexOfFirst { t -> t.id != tag.id && bounds[t.id]?.contains(pointer) == true }
                                        if (from >= 0 && to >= 0) latestMove(list.toMutableList().apply { add(to, removeAt(from)) })
                                    },
                                    onDragEnd = { dragId = null },
                                    onDragCancel = { dragId = null }
                                )
                            } else Modifier
                        )
                        .graphicsLayer {
                            if (dragging) {
                                val origin = bounds[tag.id]?.topLeft ?: Offset.Zero
                                translationX = pointer.x - grab.x - origin.x
                                translationY = pointer.y - grab.y - origin.y
                                scaleX = 1.06f
                                scaleY = 1.06f
                                shadowElevation = 8f
                            }
                        }
                        .clip(shape)
                        .background(if (on || dragging) tint.copy(alpha = 0.3f) else colors.surfaceVariant)
                        .border(1.5.dp, if (on || dragging) tint else Color.Transparent, shape)
                        .then(if (reorder) Modifier else Modifier.clickable { onToggle(tag.id) })
                        .padding(horizontal = if (reorder) 8.dp else 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (reorder) Icon(Icons.Filled.DragIndicator, null, tint = colors.secondaryText, modifier = Modifier.size(16.dp).padding(end = 2.dp))
                    Text(
                        "#" + tag.name, color = if (on) tint else colors.popupText, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
