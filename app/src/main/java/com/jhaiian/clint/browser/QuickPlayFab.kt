package com.jhaiian.clint.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.delegates.isPlayableVideo
import com.jhaiian.clint.browser.delegates.mountMediaCaptureDialogForTab
import com.jhaiian.clint.browser.delegates.playCapturedVideo
import com.jhaiian.clint.browser.markers.MarkerPalette
import com.jhaiian.clint.browser.markers.PageMarkDialog
import com.jhaiian.clint.browser.markers.PageMarkers
import com.jhaiian.clint.browser.markers.VideoMarkerStorage
import com.jhaiian.clint.mediacapture.MediaCaptureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.jhaiian.clint.ui.status.formatCompactCount
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlin.math.roundToInt

private const val POSITION_X_PREF = "media_capture_quick_play_x"
private const val POSITION_Y_PREF = "media_capture_quick_play_y"

internal fun quickPlayTravel(
    availablePx: Int,
    startInsetPx: Int,
    endInsetPx: Int,
    controlPx: Int,
    marginPx: Int
): IntRange? {
    val space = availablePx - startInsetPx - endInsetPx - controlPx
    if (space < 0) return null
    val margin = minOf(marginPx, space / 2)
    return (startInsetPx + margin)..(startInsetPx + space - margin)
}

/** Menu otwiera się w górę, a w dół tylko wtedy, gdy nad kółkiem brakuje miejsca i pod nim jest go więcej. */
internal fun quickPlayOpensUp(circleTopPx: Int, circleBottomPx: Int, menuPx: Int, topLimitPx: Int, bottomLimitPx: Int): Boolean {
    val above = circleTopPx - topLimitPx
    return above >= menuPx || above >= bottomLimitPx - circleBottomPx
}

private suspend fun AwaitPointerEventScope.nextQuickPlayChange(pointerId: PointerId): PointerInputChange? {
    val event = awaitPointerEvent()
    if (event.changes.any { it.id != pointerId && it.pressed }) return null
    return event.changes.firstOrNull { it.id == pointerId && !it.isConsumed }
}

private suspend fun AwaitPointerEventScope.awaitQuickPlayTap(down: PointerInputChange): Boolean {
    while (true) {
        val change = nextQuickPlayChange(down.id) ?: return false
        if (change.isOutOfBounds(size, Size.Zero) ||
            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
        ) return false
        if (!change.pressed) {
            change.consume()
            return true
        }
    }
}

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
    val items by key(tabId) { remember(tabId) { MediaCaptureStore.observe(tabId) }.collectAsState() }
    val tab = activity.tabManager.activeTab ?: return
    val pageUrl = MediaCaptureStore.pageUrlFor(tabId) ?: tab.webView.url
    if (tab.id != tabId || tab.isRefreshLinkTab || items.none { it.isPlayableVideo(pageUrl) }) return

    val generation = MediaCaptureStore.generation(tabId)
    val colors = LocalClintColors.current
    val density = LocalDensity.current
    val prefs = activity.prefs
    // Przycisk „Oznacz stronę” (kolor/punkty jak na miniaturach); tylko w zwykłych kartach, gdy znaczniki są włączone.
    val markUrl = remember(pageUrl) { PageMarkers.cleanUrl(pageUrl) }
    val markKey = remember(markUrl) { markUrl?.let(PageMarkers::keyFor) }
    val markAvailable = markKey != null && markUrl != null && !tab.isIncognito &&
        prefs.getBoolean(VideoMarkerStorage.PREF_ENABLED, true)
    val markProfile = tab.profileId
    val appContext = activity.applicationContext
    var markRevision by remember { mutableIntStateOf(0) }
    var markedSlot by remember(markKey, markProfile) { mutableStateOf<Int?>(null) }
    // Stan okna trzyma aktywność: samo okno zabiera fokus oknu aktywności, a MainScreen ukrywa przycisk bez fokusu,
    // więc lokalny stan znikał razem z przyciskiem i okno zamykało się od razu.
    var markDialog by activity.quickPlayMarkDialogOpen
    DisposableEffect(Unit) { onDispose { activity.quickPlayMarkDialogOpen.value = false } }
    DisposableEffect(Unit) {
        val observer: (String?, Long?) -> Unit = { _, _ -> markRevision++ }
        VideoMarkerStorage.observe(observer)
        onDispose { VideoMarkerStorage.removeObserver(observer) }
    }
    LaunchedEffect(markKey, markProfile, markRevision, markAvailable) {
        markedSlot = if (markAvailable && markKey != null) withContext(Dispatchers.IO) { PageMarkers.colorOf(appContext, markProfile, markKey) } else null
    }
    val circlePx = with(density) { CIRCLE.roundToPx() }
    // Licznik wystaje poza kółko w prawym górnym rogu, a całe pole razem z nim jest dotykalne.
    val fieldPx = circlePx + with(density) { BADGE_OUT.roundToPx() }
    val fieldSize = with(density) { fieldPx.toDp() }
    val marginPx = with(density) { 12.dp.roundToPx() }
    val menuPx = circlePx * (if (markAvailable) 2 else 1)
    val playLabel = stringResource(R.string.media_capture_play_best)
    val listLabel = stringResource(R.string.media_capture_quick_open_list)
    val moreLabel = stringResource(R.string.quick_play_more)
    val badgeLabel = stringResource(R.string.media_capture_quick_count, items.size)
    val markLabel = stringResource(if (markedSlot == null) R.string.video_markers_page_mark else R.string.video_markers_page_marked)
    // Bez sprawdzania generacji: wybór i tak czyta bieżącą listę, a dotknięcie nie może przepaść bez śladu.
    val play: () -> Unit = { activity.playCapturedVideo(tabId) }
    val openList: () -> Unit = {
        if (MediaCaptureStore.generation(tabId) == generation) activity.mountMediaCaptureDialogForTab(tabId)
    }
    var settled by remember(prefs) {
        mutableStateOf(
            Offset(
                prefs.getFloat(POSITION_X_PREF, 1f).takeIf { it in 0f..1f } ?: 1f,
                prefs.getFloat(POSITION_Y_PREF, 1f).takeIf { it in 0f..1f } ?: 1f
            )
        )
    }
    var rootOrigin by remember { mutableStateOf<Offset?>(null) }
    var expanded by remember(tabId, pageUrl, generation) { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    BackHandler(enabled = expanded) { expanded = false }
    val currentVideoBarBounds by rememberUpdatedState(videoBarBounds)
    val currentMegaFabBounds by rememberUpdatedState(megaFabBounds)

    fun overlapsFloatingControl(bounds: Rect): Boolean =
        currentVideoBarBounds?.overlaps(bounds) == true || currentMegaFabBounds?.overlaps(bounds) == true

    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { rootOrigin = it.positionInRoot() }, contentAlignment = AbsoluteAlignment.TopLeft) {
        val x = quickPlayTravel(constraints.maxWidth, leftPx, rightPx, fieldPx, marginPx) ?: return@BoxWithConstraints
        val y = quickPlayTravel(constraints.maxHeight, topPx, bottomPx, fieldPx, marginPx) ?: return@BoxWithConstraints
        val travel = IntOffset(x.last - x.first, y.last - y.first)
        var dragDelta by remember(tabId, pageUrl, generation, x, y) { mutableStateOf<Offset?>(null) }

        fun positionFor(delta: Offset): IntOffset {
            val px = (settled.x * travel.x + delta.x).coerceIn(0f, travel.x.toFloat())
            val py = (settled.y * travel.y + delta.y).coerceIn(0f, travel.y.toFloat())
            return IntOffset(x.first + px.roundToInt(), y.first + py.roundToInt())
        }

        fun boundsAt(origin: Offset, position: IntOffset): Rect = Rect(
            origin + Offset(position.x.toFloat(), position.y.toFloat()),
            Size(fieldPx.toFloat(), fieldPx.toFloat())
        )

        val position = positionFor(dragDelta ?: Offset.Zero)
        val origin = rootOrigin ?: return@BoxWithConstraints
        val overlapsControl = overlapsFloatingControl(boundsAt(origin, position))
        if (overlapsControl && dragDelta == null) return@BoxWithConstraints

        DisposableEffect(Unit) {
            onDispose { onDrawerBoundsChanged(null) }
        }
        var fieldBounds by remember { mutableStateOf<Rect?>(null) }
        var menuBounds by remember { mutableStateOf<Rect?>(null) }
        LaunchedEffect(fieldBounds, menuBounds, expanded) {
            val field = fieldBounds
            val menu = menuBounds.takeIf { expanded }
            onDrawerBoundsChanged(
                if (field == null || menu == null) field
                else Rect(minOf(field.left, menu.left), minOf(field.top, menu.top), maxOf(field.right, menu.right), maxOf(field.bottom, menu.bottom))
            )
        }
        val circleTop = position.y + fieldPx - circlePx
        val opensUp = quickPlayOpensUp(circleTop, circleTop + circlePx, menuPx, topPx, constraints.maxHeight - bottomPx)
        // Oznaczona strona ma obwódkę w kolorze znacznika, bo sama zakładka jest dopiero w menu.
        val markColor = markedSlot?.takeIf { markAvailable }?.let { MarkerPalette.color(prefs, it) }

        if (expanded) {
            // Dotknięcie poza menu tylko je zamyka.
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    expanded = false
                }
            })
            Surface(
                modifier = Modifier.absoluteOffset { IntOffset(position.x, if (opensUp) circleTop - menuPx else circleTop) }
                    .size(with(density) { circlePx.toDp() }, with(density) { (circlePx + menuPx).toDp() })
                    .onGloballyPositioned { menuBounds = it.boundsInWindow() },
                shape = CircleShape,
                color = colors.buttonBackground,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                shadowElevation = 6.dp
            ) {
                val openListItem: @Composable () -> Unit = {
                    QuickPlayMenuItem("$listLabel. $badgeLabel", { expanded = false; openList() }) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = null, tint = colors.buttonIconTint, modifier = Modifier.size(22.dp))
                    }
                }
                val markItem: @Composable () -> Unit = {
                    if (markAvailable) QuickPlayMenuItem(markLabel, { expanded = false; markDialog = true }) {
                        Icon(
                            if (markColor == null) Icons.Filled.BookmarkBorder else Icons.Filled.Bookmark,
                            contentDescription = null,
                            tint = markColor ?: colors.buttonIconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column {
                    if (opensUp) { markItem(); openListItem(); Spacer(Modifier.size(CIRCLE)) }
                    else { Spacer(Modifier.size(CIRCLE)); openListItem(); markItem() }
                }
            }
        }
        Box(
            modifier = Modifier.absoluteOffset { position }.size(fieldSize)
                .onGloballyPositioned { fieldBounds = it.boundsInWindow() }
                .alpha(if (overlapsControl) 0f else 1f)
        ) {
            Surface(
                modifier = Modifier.align(AbsoluteAlignment.BottomLeft).size(CIRCLE),
                shape = CircleShape,
                color = colors.buttonBackground,
                border = if (markColor != null) BorderStroke(2.5.dp, markColor) else if (expanded) null else BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                shadowElevation = if (expanded) 0.dp else 6.dp
            ) {}
            Box(
                modifier = Modifier.fillMaxSize()
                    .semantics {
                        role = Role.Button
                        contentDescription = playLabel
                        onClick(label = playLabel) { play(); true }
                        onLongClick(label = moreLabel) { expanded = !expanded; true }
                    }
                    .onKeyEvent { event ->
                        val activation = event.key == Key.Enter || event.key == Key.NumPadEnter ||
                            event.key == Key.Spacebar || event.key == Key.DirectionCenter
                        if (activation && event.type == KeyEventType.KeyUp) play()
                        if (event.key == Key.Menu && event.type == KeyEventType.KeyUp) expanded = !expanded
                        activation || event.key == Key.Menu
                    }
                    .focusable()
                    .pointerInput(tabId, pageUrl, generation, x, y) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            val tapped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                awaitQuickPlayTap(down)
                            }
                            if (tapped != null) {
                                if (tapped) {
                                    expanded = false
                                    play()
                                }
                                return@awaitEachGesture
                            }

                            // Przytrzymanie otwiera menu, a ruch palca zamyka je i przesuwa guzik.
                            val wasExpanded = expanded
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            expanded = true
                            var travelled = Offset.Zero
                            try {
                                while (true) {
                                    val change = nextQuickPlayChange(down.id) ?: return@awaitEachGesture
                                    if (!change.pressed) {
                                        change.consume()
                                        if (dragDelta == null && wasExpanded) expanded = false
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
                                        return@awaitEachGesture
                                    }
                                    val step = change.positionChange()
                                    travelled += step
                                    change.consume()
                                    if (dragDelta == null) {
                                        if (travelled.getDistance() <= viewConfiguration.touchSlop) continue
                                        expanded = false
                                    }
                                    val movement = if (dragDelta == null) travelled else (dragDelta ?: Offset.Zero) + step
                                    val settledX = settled.x * travel.x
                                    val settledY = settled.y * travel.y
                                    dragDelta = Offset(
                                        movement.x.coerceIn(-settledX, travel.x - settledX),
                                        movement.y.coerceIn(-settledY, travel.y - settledY)
                                    )
                                }
                            } finally {
                                dragDelta = null
                            }
                        }
                    },
                contentAlignment = AbsoluteAlignment.BottomLeft
            ) {
                Box(Modifier.size(CIRCLE), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = colors.buttonIconTint, modifier = Modifier.size(26.dp))
                }
            }
            if (!expanded) Box(
                Modifier.align(AbsoluteAlignment.TopRight).height(BADGE).widthIn(min = BADGE).background(colors.buttonIconTint, CircleShape)
                    .border(1.dp, colors.buttonBackground, CircleShape).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = formatCompactCount(items.size.toLong()),
                    color = colors.buttonBackground,
                    // Stały rozmiar: przy dużej czcionce systemowej liczba nie zmieściłaby się w kółku.
                    fontSize = with(density) { 11.dp.toSp() },
                    lineHeight = with(density) { 12.dp.toSp() },
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
    if (markDialog && markAvailable && markKey != null && markUrl != null) {
        PageMarkDialog(
            currentSlot = markedSlot,
            onPick = { slot, tagIds ->
                markDialog = false
                if (markedSlot == null) {
                    // Nowy znacznik: nazwa z tytułu strony (bez dopisku serwisu) i prośba o zatwierdzenie.
                    val host = com.jhaiian.clint.browser.markers.MarkerScoring.hostOf(markUrl)
                    val suggested = com.jhaiian.clint.browser.markers.TitleRules.suggest(prefs, host, tab.title)
                    PageMarkers.apply(appContext, markProfile, markKey, markUrl, true, slot, suggested, tagIds)
                    activity.markNameRequest.value = com.jhaiian.clint.browser.markers.MarkNameRequest(markProfile, markKey, host, tab.title, suggested)
                } else PageMarkers.apply(appContext, markProfile, markKey, markUrl, true, slot)
            },
            onRemove = { markDialog = false; PageMarkers.apply(appContext, markProfile, markKey, markUrl, false, 0) },
            onCancel = { markDialog = false }
        )
    }
}

private val CIRCLE = 44.dp
private val BADGE = 18.dp
private val BADGE_OUT = 6.dp

@Composable
private fun QuickPlayMenuItem(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        modifier = Modifier.size(CIRCLE).clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) { icon() }
}
