package com.jhaiian.clint.bookmarks

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal val BookmarkDragHandleSize = 48.dp
internal val BookmarkDragHandleEndPadding = 4.dp
internal val BookmarkRowOuterPadding = 10.dp
internal val BookmarkRowInnerPadding = 14.dp

internal class BookmarkPanelDrag(
    val id: Long,
    val original: List<Bookmark>,
    initialY: Float
) {
    var order by mutableStateOf(original)
        private set
    var y by mutableFloatStateOf(initialY)

    fun updateOrder(listState: LazyListState) {
        val layout = listState.layoutInfo
        val listY = y + layout.viewportStartOffset
        val target = layout.visibleItemsInfo
            .filter { it.key is Long }
            .minByOrNull { abs(listY - (it.offset + it.size / 2f)) }?.key ?: return
        val from = order.indexOfFirst { it.id == id }
        val to = order.indexOfFirst { it.id == target }
        if (from == to || from == -1 || to == -1) return
        // Reordering the first visible key must not pull the viewport along with it.
        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        order = order.toMutableList().apply { add(to, removeAt(from)) }
    }
}

@Composable
internal fun bookmarkPanelDragModifier(
    listState: LazyListState,
    drag: BookmarkPanelDrag?,
    enabled: Boolean,
    canDrag: () -> Boolean,
    bookmarks: List<Bookmark>,
    onDragChanged: (BookmarkPanelDrag?) -> Unit,
    onDrop: (BookmarkPanelDrag) -> Unit
): Modifier {
    val latestCanDrag by rememberUpdatedState(canDrag)
    val latestBookmarks by rememberUpdatedState(bookmarks)
    val latestOnDragChanged by rememberUpdatedState(onDragChanged)
    val latestOnDrop by rememberUpdatedState(onDrop)
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    LaunchedEffect(listState, drag, enabled, density) {
        if (drag == null || !enabled) return@LaunchedEffect
        val edge = with(density) { 52.dp.toPx() }
        val speed = with(density) { 650.dp.toPx() }
        var previousFrame = withFrameNanos { it }
        while (latestCanDrag()) {
            val frame = withFrameNanos { it }
            if (!latestCanDrag()) break
            val height = listState.layoutInfo.viewportSize.height
            val top = ((edge - drag.y) / edge).coerceIn(0f, 1f)
            val bottom = ((drag.y - (height - edge)) / edge).coerceIn(0f, 1f)
            val elapsed = ((frame - previousFrame) / 1_000_000_000f).coerceAtMost(0.05f)
            if (top != bottom) {
                listState.scrollBy((bottom - top) * speed * elapsed)
                drag.updateOrder(listState)
            }
            previousFrame = frame
        }
    }
    if (!enabled) return Modifier
    return Modifier.pointerInput(listState, direction) {
        val endInset = BookmarkRowOuterPadding.roundToPx() + BookmarkRowInnerPadding.roundToPx() +
            BookmarkDragHandleEndPadding.roundToPx()
        val handleSize = BookmarkDragHandleSize.toPx()
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            if (!latestCanDrag()) return@awaitEachGesture
            val xFromEnd = if (direction == LayoutDirection.Ltr) size.width - down.position.x else down.position.x
            if (xFromEnd <= endInset || xFromEnd > endInset + handleSize) return@awaitEachGesture
            val layout = listState.layoutInfo
            val listY = down.position.y + layout.viewportStartOffset
            val id = layout.visibleItemsInfo.firstOrNull {
                it.key is Long && abs(listY - (it.offset + it.size / 2f)) <= handleSize / 2
            }?.key as? Long ?: return@awaitEachGesture
            val original = latestBookmarks
            if (original.none { it.id == id }) return@awaitEachGesture
            down.consume()
            var active: BookmarkPanelDrag? = null
            try {
                while (latestCanDrag()) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull()?.takeIf { it.id == down.id } ?: break
                    if (change.isConsumed || !latestCanDrag()) break
                    change.consume()
                    if (!change.pressed) {
                        active?.let(latestOnDrop)
                        break
                    }
                    if (active == null && abs(change.position.y - down.position.y) > touchSlop) {
                        active = BookmarkPanelDrag(id, original, change.position.y)
                        latestOnDragChanged(active)
                    }
                    active?.let {
                        it.y = change.position.y
                        it.updateOrder(listState)
                    }
                }
            } finally {
                if (active != null) latestOnDragChanged(null)
            }
        }
    }
}
