package com.jhaiian.clint.remotevideo

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.delegates.seekVideo
import com.jhaiian.clint.browser.delegates.setVideoPaused
import com.jhaiian.clint.browser.delegates.setVideoRate

/** Film ze strony widziany jako odtwarzacz Media3: stan bierze z przejętego `<video>`, a polecenia odsyła do strony. */
@OptIn(UnstableApi::class)
internal class RemoteVideoPlayer(private val activity: MainActivity, title: String) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val item = MediaItem.Builder()
        .setMediaId(ITEM_ID)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
        .build()

    fun refresh() = invalidateState()

    override fun getState(): State {
        val video = activity.uiState.video
        val rate = video.rate.coerceIn(MIN_RATE, MAX_RATE)
        val position = video.positionMs.coerceAtLeast(0L)
        val playing = video.active && !video.paused
        return State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlaylist(
                listOf(
                    MediaItemData.Builder(ITEM_ID)
                        .setMediaItem(item)
                        .setMediaMetadata(item.mediaMetadata)
                        .setDurationUs(if (video.durationMs > 0) video.durationMs * 1000 else C.TIME_UNSET)
                        .setIsSeekable(video.durationMs > 0)
                        .build()
                )
            )
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(if (video.active) Player.STATE_READY else Player.STATE_BUFFERING)
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(PlaybackParameters(rate))
            .setVideoSize(VideoSize(video.videoWidth.coerceAtLeast(0), video.videoHeight.coerceAtLeast(0)))
            .setContentPositionMs(
                if (playing) PositionSupplier.getExtrapolating(position, rate) else PositionSupplier.getConstant(position)
            )
            .setContentBufferedPositionMs(PositionSupplier.getConstant(maxOf(video.bufferedMs, position)))
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        activity.setVideoPaused(!playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex != C.INDEX_UNSET) activity.seekVideo(if (positionMs == C.TIME_UNSET) 0L else positionMs)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        activity.setVideoRate(playbackParameters.speed.coerceIn(MIN_RATE, MAX_RATE))
        return Futures.immediateVoidFuture()
    }

    private companion object {
        const val ITEM_ID = "page-video"
        const val SEEK_STEP_MS = 10_000L
        const val MIN_RATE = 0.25f
        const val MAX_RATE = 4f
        val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA
        ).build()
    }
}
