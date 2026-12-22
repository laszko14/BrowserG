package com.jhaiian.clint.browser.video

import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.MainUiState
import com.jhaiian.clint.browser.delegates.enterVideoTakeover
import com.jhaiian.clint.browser.delegates.showVideoInMpvG
import com.jhaiian.clint.mediacapture.formatMediaPreviewClock
import com.jhaiian.clint.ui.ClintSlider
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

private val LocalPlayerIconColor = compositionLocalOf { Color.White }

private const val HOLD_RATE = 2f

private enum class DragKind { NONE, SEEK, BRIGHTNESS, VOLUME }

private enum class VideoPanel { SPEED, FIT, QUALITY, AUDIO, SUBTITLES }

@Composable
private fun formatRate(rate: Float): String =
    NumberFormat.getInstance(androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).apply { maximumFractionDigits = 2 }.format(rate)

@Composable
internal fun VideoFloatingBar(activity: MainActivity, state: MainUiState, onBoundsChanged: (Rect?) -> Unit) {
    val video = state.video
    val candidate = video.candidate
    val colors = LocalClintColors.current
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                val p = it.positionInWindow()
                origin = IntOffset(p.x.roundToInt(), p.y.roundToInt())
                bounds = it.size
            }
    ) {
        if (candidate == null || candidate.tabId != state.activeTabId || candidate.id == video.dismissedId) return@Box
        val margin = with(density) { 8.dp.roundToPx() }
        val left = candidate.left - origin.x
        val top = candidate.top - origin.y
        val right = candidate.right - origin.x
        val bottom = minOf(candidate.bottom - origin.y, bounds.height - state.contentPaddingBottomPx)
        val y = bottom - barSize.height - margin
        val x = (right - barSize.width - margin).coerceAtLeast(left + margin)
        if (y < maxOf(top, state.contentPaddingTopPx) + margin) return@Box
        DisposableEffect(Unit) {
            onDispose { onBoundsChanged(null) }
        }
        Surface(
            color = colors.popupBackground.copy(alpha = 0.92f),
            shape = RoundedCornerShape(50),
            shadowElevation = 4.dp,
            modifier = Modifier
                .offset { IntOffset(x, y) }
                .onSizeChanged { barSize = it }
                .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                if (activity.canEnterVideoPip()) {
                    IconButton(onClick = { activity.enterVideoTakeover(pip = true) }) {
                        Icon(Icons.Filled.PictureInPictureAlt, stringResource(R.string.video_player_popup), tint = colors.iconTint)
                    }
                }
                IconButton(onClick = { activity.enterVideoTakeover(pip = false) }) {
                    Icon(Icons.Filled.Fullscreen, stringResource(R.string.video_player_fullscreen), tint = colors.iconTint)
                }
                TextButton(onClick = { activity.showVideoInMpvG() }) {
                    Text(stringResource(R.string.remote_video_show), color = colors.iconTint, fontSize = 13.sp)
                }
                IconButton(onClick = { video.dismissedId = candidate.id }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.action_close), tint = colors.iconTint)
                }
            }
        }
    }
}

@Composable
internal fun VideoPlayerOverlay(video: VideoUiState, controller: VideoPlayerController) {
    val context = LocalContext.current
    val colors = LocalClintColors.current
    val accent = remember { VideoPlayerSettings.isAccentIcons(context) }
    CompositionLocalProvider(LocalPlayerIconColor provides if (accent) colors.primary else Color.White) {
        VideoPlayerOverlayContent(video, controller)
    }
}

@Composable
private fun VideoPlayerOverlayContent(video: VideoUiState, controller: VideoPlayerController) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    val iconColor = LocalPlayerIconColor.current
    val activeColor = if (iconColor == Color.White) colors.primary else Color.White
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val rememberLevels = remember { VideoPlayerSettings.isRememberLevels(context) }
    val gestures = remember { VideoPlayerSettings.isGestures(context) }
    val doubleTap = remember { VideoPlayerSettings.isDoubleTap(context) }
    val holdBoost = remember { VideoPlayerSettings.isHoldBoost(context) }
    val skip = remember { VideoPlayerSettings.skipSeconds(context) }
    val seekStyle = remember { VideoPlayerSettings.seekStyle(context) }
    val hideDelayMs = remember { VideoPlayerSettings.hideDelaySeconds(context) * 1000L }
    val hidden = remember { VideoPlayerSettings.hiddenButtons(context) }
    val skipBackIcon = when (skip) {
        5 -> Icons.Filled.Replay5
        30 -> Icons.Filled.Replay30
        else -> Icons.Filled.Replay10
    }
    val skipForwardIcon = when (skip) {
        5 -> Icons.Filled.Forward5
        30 -> Icons.Filled.Forward30
        else -> Icons.Filled.Forward10
    }
    val canPip = controller.canPip && VideoButton.PIP.key !in hidden
    val canBackground = controller.canBackground && VideoButton.BACKGROUND.key !in hidden
    val canRotate = VideoButton.ROTATE.key !in hidden &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA || LocalConfiguration.current.smallestScreenWidthDp < 600)
    val quickMenu = remember { QuickMenuState() }
    val quickButtons = remember { QuickButton.entries.filter { it.setting.key !in hidden } }
    val quickAlways = remember { VideoPlayerSettings.isQuickAlways(context) }
    var ambient by remember { mutableStateOf(VideoPlayerSettings.isAmbient(context)) }
    var quickLook by remember { mutableStateOf(QuickLook.load(context)) }
    var quickEditing by remember { mutableStateOf(false) }
    val hudEnabled = remember { VideoHudSettings.isEnabled(context) }
    val miniBar = remember { VideoHudSettings.isMiniBar(context) }
    val miniBarThickness = remember { VideoHudSettings.miniBarThickness(context) }
    val miniBarColor = remember { Color(VideoHudSettings.miniBarColor(context)) }
    var bottomControlsPx by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf<VideoPanel?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackStamp by remember { mutableIntStateOf(0) }
    var touchStamp by remember { mutableIntStateOf(0) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var boosting by remember { mutableStateOf(false) }
    var boostRestore by remember { mutableFloatStateOf(1f) }
    var boostRate by remember { mutableFloatStateOf(HOLD_RATE) }
    val title = controller.title

    LaunchedEffect(controlsVisible, video.paused, touchStamp, panel, quickMenu.button, quickEditing) {
        if (controlsVisible && panel == null && quickMenu.button == null && !quickEditing && !video.paused) {
            delay(hideDelayMs)
            controlsVisible = false
        }
    }
    LaunchedEffect(Unit) {
        if (!rememberLevels || video.levelsRestored) return@LaunchedEffect
        video.levelsRestored = true
        VideoPlayerSettings.savedBrightness(context)?.let { controller.setBrightness(it) }
        VideoPlayerSettings.savedVolume(context)?.let {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * maxVolume).roundToInt().coerceIn(0, maxVolume), 0) }
        }
    }
    LaunchedEffect(feedbackStamp) {
        if (feedback != null) {
            delay(800)
            feedback = null
        }
    }

    fun showFeedback(text: String) {
        feedback = text
        feedbackStamp++
    }

    val gestureActions = remember(controller, video) { object : VideoGestureActions {
        private var kind = DragKind.NONE
        private var startPosition = 0L
        private var startBrightness = 0f
        private var startVolume = 0
        private var seekSeconds = 0f
        private var fingerSpeed = 0f
        private var skipped = 0
        private var skippedAt = 0L

        override fun onTap() {
            controlsVisible = !controlsVisible
            panel = null
            touchStamp++
        }

        override fun onDoubleTap(zone: VideoTapZone): Boolean {
            if (zone == VideoTapZone.CENTER) {
                controller.setPaused(!video.paused)
                return false
            }
            val step = if (zone == VideoTapZone.RIGHT) skip else -skip
            val now = android.os.SystemClock.uptimeMillis()
            val continues = now - skippedAt < 800 && (skipped > 0) == (step > 0)
            skipped = if (continues) skipped + step else step
            skippedAt = now
            controller.skip(step)
            showFeedback(context.getString(if (step > 0) R.string.video_player_skip_forward else R.string.video_player_skip_back, abs(skipped)))
            return true
        }

        override fun onHoldStart(): Boolean {
            if (video.paused) return false
            boostRestore = video.rate
            boostRate = HOLD_RATE
            boosting = true
            controller.setRate(HOLD_RATE)
            return true
        }

        override fun onHoldMove(movedFraction: Float) {
            val rate = VideoGestureMath.holdRate(HOLD_RATE, movedFraction)
            if (rate == boostRate) return
            boostRate = rate
            controller.setRate(rate)
        }

        override fun onHoldEnd() {
            boosting = false
            controller.setRate(boostRestore)
        }

        override fun onDragStart(start: Offset, moved: Offset, size: IntSize) {
            kind = when {
                abs(moved.x) > abs(moved.y) -> if (video.durationMs > 0) DragKind.SEEK else DragKind.NONE
                start.x < size.width / 2f -> DragKind.BRIGHTNESS
                else -> DragKind.VOLUME
            }
            startPosition = video.positionMs
            startBrightness = controller.brightness()
            startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            seekSeconds = 0f
            fingerSpeed = 0f
        }

        override fun onDrag(change: PointerInputChange, moved: Offset, size: IntSize) {
            when (kind) {
                DragKind.SEEK -> {
                    val pxPerCm = (context.resources.displayMetrics.xdpi / 2.54f).coerceAtLeast(1f)
                    val cm = (change.position.x - change.previousPosition.x) / pxPerCm
                    fingerSpeed = VideoGestureMath.fingerSpeed(fingerSpeed, cm, change.uptimeMillis - change.previousUptimeMillis)
                    seekSeconds += VideoGestureMath.seekSeconds(cm, fingerSpeed, size.width / pxPerCm)
                    val target = (startPosition + (seekSeconds * 1000f).toLong()).coerceIn(0L, video.durationMs.coerceAtLeast(0L))
                    scrubMs = target
                    showFeedback(context.getString(R.string.video_player_time, formatMediaPreviewClock(target), formatMediaPreviewClock(video.durationMs)))
                }
                DragKind.BRIGHTNESS -> {
                    val value = (startBrightness - moved.y / size.height).coerceIn(0.01f, 1f)
                    controller.setBrightness(value)
                    showFeedback(context.getString(R.string.video_player_brightness, (value * 100).roundToInt()))
                }
                DragKind.VOLUME -> {
                    val value = (startVolume - moved.y / size.height * maxVolume * 1.2f).roundToInt().coerceIn(0, maxVolume)
                    runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0) }
                    showFeedback(context.getString(R.string.video_player_volume, value * 100 / maxVolume))
                }
                DragKind.NONE -> Unit
            }
        }

        override fun onDragEnd(cancelled: Boolean) {
            if (kind == DragKind.SEEK && !cancelled) scrubMs?.let { controller.seek(it) }
            if (rememberLevels) {
                if (kind == DragKind.BRIGHTNESS) VideoPlayerSettings.saveBrightness(context, controller.brightness())
                if (kind == DragKind.VOLUME) VideoPlayerSettings.saveVolume(context, audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume)
            }
            scrubMs = null
            kind = DragKind.NONE
        }
    }}

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectVideoGestures(
                        doubleTap = doubleTap,
                        hold = holdBoost,
                        drag = gestures,
                        actions = gestureActions
                    )
                }
        )

        val shownPosition = scrubMs ?: video.positionMs
        if (hudEnabled) VideoHud(
            video = video,
            positionMs = shownPosition,
            controlsVisible = controlsVisible,
            controlsHeight = with(LocalDensity.current) { bottomControlsPx.toDp() },
            bottomLeftGap = if (quickButtons.isNotEmpty() && quickLook.landscape.isEmpty() && LocalConfiguration.current.screenHeightDp < 480) (quickLook.sizeDp + 16).dp else 0.dp,
            bottomSpace = if (miniBar) miniBarThickness.dp else 0.dp
        )
        if (miniBar && !controlsVisible && video.durationMs > 0) {
            VideoMiniBar(shownPosition, video.bufferedMs, video.durationMs, miniBarThickness, miniBarColor, Modifier.align(Alignment.BottomCenter))
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)))
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    PlayerIcon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.video_player_exit)) { controller.exit() }
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    val trackButtons = listOf(
                        Triple(VideoPanel.SUBTITLES, Icons.Filled.ClosedCaption, R.string.video_player_subtitles) to video.subtitles,
                        Triple(VideoPanel.AUDIO, Icons.Filled.Audiotrack, R.string.video_player_audio) to video.audioTracks,
                        Triple(VideoPanel.QUALITY, Icons.Filled.HighQuality, R.string.video_player_quality) to video.qualities
                    )
                    trackButtons.forEach { (button, options) ->
                        if (options.size > 1) {
                            PlayerIcon(
                                button.second,
                                stringResource(button.third),
                                tint = if (panel == button.first) activeColor else iconColor
                            ) {
                                touchStamp++
                                panel = if (panel == button.first) null else button.first
                            }
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    PlayerIcon(skipBackIcon, stringResource(R.string.video_player_rewind)) {
                        touchStamp++
                        controller.skip(-skip)
                    }
                    IconButton(
                        onClick = {
                            touchStamp++
                            controller.setPaused(!video.paused)
                        },
                        modifier = Modifier.size(64.dp).clip(CircleShape).background(colors.primary)
                    ) {
                        Icon(
                            if (video.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            stringResource(if (video.paused) R.string.media_action_play else R.string.media_action_pause),
                            tint = colors.onPrimary,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    PlayerIcon(skipForwardIcon, stringResource(R.string.video_player_forward)) {
                        touchStamp++
                        controller.skip(skip)
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { bottomControlsPx = it.height }
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    when (panel) {
                        VideoPanel.SPEED -> ChoiceRow(
                            options = SPEEDS,
                            selected = { it == video.rate },
                            label = { stringResource(R.string.video_player_speed_value, formatRate(it)) },
                            onSelect = {
                                touchStamp++
                                controller.setRate(it)
                            }
                        )
                        VideoPanel.FIT -> ChoiceRow(
                            options = VideoFit.entries,
                            selected = { it == video.fit },
                            label = { stringResource(it.label) },
                            onSelect = {
                                touchStamp++
                                controller.setFit(it)
                            }
                        )
                        VideoPanel.QUALITY -> TrackChoiceRow(video.qualities) {
                            touchStamp++
                            controller.selectQuality(it)
                        }
                        VideoPanel.AUDIO -> TrackChoiceRow(video.audioTracks) {
                            touchStamp++
                            controller.selectAudio(it)
                        }
                        VideoPanel.SUBTITLES -> TrackChoiceRow(video.subtitles) {
                            touchStamp++
                            controller.selectSubtitle(it)
                        }
                        null -> Unit
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val position = scrubMs ?: video.positionMs
                        if (video.durationMs > 0) {
                            Text(
                                stringResource(R.string.video_player_time, formatMediaPreviewClock(position), formatMediaPreviewClock(video.durationMs)),
                                color = Color.White,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.width(12.dp))
                            PlayerSeekBar(
                                style = seekStyle,
                                value = (position.toFloat() / video.durationMs).coerceIn(0f, 1f),
                                onValueChange = {
                                    touchStamp++
                                    scrubMs = (it * video.durationMs).toLong()
                                },
                                onValueChangeFinished = {
                                    scrubMs?.let { controller.seek(it) }
                                    scrubMs = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Text(
                                stringResource(R.string.video_player_live),
                                color = colors.onPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(colors.primary)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                            Spacer(Modifier.weight(1f))
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                        // Na wąskim ekranie komplet przycisków może się nie zmieścić.
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        if (VideoButton.SPEED.key !in hidden) Text(
                            stringResource(R.string.video_player_speed_value, formatRate(video.rate)),
                            color = if (panel == VideoPanel.SPEED) activeColor else iconColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    touchStamp++
                                    panel = if (panel == VideoPanel.SPEED) null else VideoPanel.SPEED
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        )
                        if (VideoButton.FIT.key !in hidden) PlayerIcon(
                            Icons.Filled.AspectRatio,
                            stringResource(R.string.video_player_fit),
                            tint = if (panel == VideoPanel.FIT) activeColor else iconColor
                        ) {
                            touchStamp++
                            panel = if (panel == VideoPanel.FIT) null else VideoPanel.FIT
                        }
                        if (controller.canAmbient && VideoButton.AMBIENT.key !in hidden) PlayerIcon(
                            Icons.Filled.BlurOn,
                            stringResource(R.string.video_ambient),
                            tint = if (ambient) activeColor else iconColor
                        ) {
                            touchStamp++
                            ambient = !ambient
                            controller.switchAmbient(ambient)
                            showFeedback(context.getString(if (ambient) R.string.video_ambient_on else R.string.video_ambient_off))
                        }
                        if (canPip) {
                            PlayerIcon(Icons.Filled.PictureInPictureAlt, stringResource(R.string.video_player_popup)) { controller.enterPip() }
                        }
                        if (canBackground) {
                            PlayerIcon(Icons.Filled.Headphones, stringResource(R.string.video_player_background)) { controller.playInBackground() }
                        }
                        if (canRotate) PlayerIcon(Icons.Filled.ScreenRotation, stringResource(R.string.video_player_rotate)) {
                            touchStamp++
                            controller.toggleRotation()
                        }
                        if (quickButtons.isNotEmpty() && VideoButton.QUICK_EDIT.key !in hidden) {
                            PlayerIcon(Icons.Filled.OpenWith, stringResource(R.string.video_quick_edit)) {
                                panel = null
                                quickEditing = true
                            }
                        }
                    }
                }
            }
        }

        // Osobno od reszty sterowania, bo mogą zostać na ekranie na stałe. Otwarty panel na dole potrzebuje ich miejsca.
        AnimatedVisibility(
            visible = quickButtons.isNotEmpty() && panel == null && !quickEditing && (controlsVisible || quickAlways),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            VideoQuickButtons(quickButtons, video.rate, quickLook, quickMenu) { button, value ->
                touchStamp++
                when (button) {
                    QuickButton.SPEED -> controller.setRate(value)
                    QuickButton.BACK -> controller.skip(-value.roundToInt())
                    QuickButton.FORWARD -> controller.skip(value.roundToInt())
                }
                showFeedback(quickValueLabel(button, value))
            }
        }
        if (quickEditing) VideoQuickEditor(
            buttons = quickButtons,
            rate = video.rate,
            saved = quickLook,
            onDone = {
                QuickLook.save(context, it)
                quickLook = it
                quickEditing = false
            },
            onCancel = { quickEditing = false }
        )

        if (boosting) {
            OverlayChip(
                text = stringResource(R.string.video_player_speed_value, formatRate(boostRate)),
                icon = Icons.Filled.FastForward,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp)
            )
        }
        feedback?.let {
            OverlayChip(text = it, modifier = Modifier.align(Alignment.TopCenter).padding(top = if (boosting) 104.dp else 56.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSeekBar(
    style: VideoSeekStyle,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (style == VideoSeekStyle.SLIDER) {
        ClintSlider(value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished, modifier = modifier)
        return
    }
    if (style != VideoSeekStyle.THIN && style != VideoSeekStyle.BAR) {
        CanvasSeekBar(style, value, onValueChange, onValueChangeFinished, modifier)
        return
    }
    val colors = LocalClintColors.current
    val thin = style == VideoSeekStyle.THIN
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier,
        thumb = {
            if (thin) Box(Modifier.size(12.dp).clip(CircleShape).background(colors.primary))
            else Spacer(Modifier.size(width = 4.dp, height = 14.dp))
        },
        track = { state ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (thin) 3.dp else 14.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.3f))
            ) {
                Box(Modifier.fillMaxWidth(state.value.coerceIn(0f, 1f)).fillMaxHeight().background(colors.primary))
            }
        }
    )
}

@Composable
private fun PlayerIcon(icon: ImageVector, description: String, tint: Color = LocalPlayerIconColor.current, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, description, tint = tint)
    }
}

@Composable
private fun OverlayChip(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (icon != null) {
            Icon(icon, null, tint = LocalClintColors.current.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TrackChoiceRow(options: List<VideoTrackOption>, onSelect: (String) -> Unit) {
    ChoiceRow(
        options = options,
        selected = { it.selected },
        label = { it.label },
        onSelect = { onSelect(it.id) }
    )
}

@Composable
private fun <T> ChoiceRow(
    options: List<T>,
    selected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    val colors = LocalClintColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 6.dp)
    ) {
        options.forEach { option ->
            val isSelected = selected(option)
            Text(
                label(option),
                color = if (isSelected) colors.onPrimary else Color.White,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) colors.primary else Color.White.copy(alpha = 0.16f))
                    .clickable { onSelect(option) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}
