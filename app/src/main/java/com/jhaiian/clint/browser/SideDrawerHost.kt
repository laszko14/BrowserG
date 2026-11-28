package com.jhaiian.clint.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import com.jhaiian.clint.R
import com.jhaiian.clint.bookmarks.BookmarksSidePanel
import com.jhaiian.clint.tabs.TabMenuScreen
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlin.math.roundToInt

private val LocalDrawer = staticCompositionLocalOf<SideDrawerController?> { null }

/** Popups and dialogs owned by a panel can take focus from the activity window. */
@Composable
internal fun DrawerOwnedWindow(visible: Boolean) {
    val drawer = LocalDrawer.current ?: return
    if (visible) {
        val token = remember { Any() }
        DisposableEffect(drawer, token) {
            drawer.ownedWindows.add(token)
            onDispose { drawer.ownedWindows.remove(token) }
        }
    }
}

@Composable
internal fun SideDrawerHost(activity: MainActivity, modifier: Modifier = Modifier) {
    val drawer = activity.sideDrawer
    val source = drawer.source ?: return
    val blocked = activity.drawerBlocked()
    val currentTabId = activity.uiState.activeTabId
    val profileRevision = activity.uiState.profileRevision
    val openingWithIme = !drawer.hasOpened && activity.drawerImeVisible
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val interactive = drawer.interactive
    LaunchedEffect(blocked, openingWithIme, currentTabId, profileRevision, source) {
        val current = activity.drawerSource()
        if (blocked || openingWithIme || current == null || current.profileId != source.profileId ||
            ((!drawer.hasOpened || drawer.side == DrawerSide.RIGHT) && current != source)
        ) activity.resetSideDrawer()
    }
    LaunchedEffect(interactive, source) {
        if (!interactive) {
            focus.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    DisposableEffect(drawer.session) {
        onDispose { drawer.onContentBack = null }
    }

    val colors = LocalClintColors.current
    val density = LocalDensity.current
    val side = drawer.side
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val widthPx = drawerWidthPx(constraints.maxWidth.toFloat(), density.density)
        val width = with(density) { widthPx.toDp() }
        Box(
            Modifier.fillMaxSize()
                .clickable(onClickLabel = stringResource(R.string.action_close)) { drawer.close() }
                .graphicsLayer { alpha = 0.35f * drawer.progress }
                .background(Color.Black)
        )
        Box(
            Modifier
                .align(if (side == DrawerSide.LEFT) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                .absoluteOffset { IntOffset((-side.openingSign * widthPx * (1f - drawer.progress)).roundToInt(), 0) }
                .width(width)
                .fillMaxHeight()
                .background(colors.surface)
                .pointerInput(drawer) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (!drawer.interactive) event.changes.forEach { it.consume() }
                        }
                    }
                }
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {})
        ) {
            if (drawer.hasOpened && !blocked) {
                key(drawer.session) {
                    CompositionLocalProvider(LocalDrawer provides drawer) {
                        when (side) {
                            DrawerSide.LEFT -> TabMenuScreen(activity, drawer = drawer, onDismiss = drawer::close)
                            DrawerSide.RIGHT -> BookmarksSidePanel(activity, source)
                            DrawerSide.NONE -> Unit
                        }
                    }
                }
            }
        }
    }
}
