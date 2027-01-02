@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.view.TextureView
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.webview.ClintGecko
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/** Pliki podglądów: klient HTTP z pamięcią na dysku, żeby zapętlony albo powtórzony podgląd nie pobierał się od nowa. */
internal object PreviewFiles {
    private const val DIR = "video_search_previews"
    private const val BYTES = 40L * 1024 * 1024
    @Volatile private var cache: Cache? = null

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).cache(cache)
            // Strony często zabraniają zapisu, a tu chodzi tylko o kilka następnych sekund.
            .addNetworkInterceptor { chain ->
                chain.proceed(chain.request()).newBuilder().removeHeader("Pragma").removeHeader("Vary").header("Cache-Control", "private, max-age=3600").build()
            }.build()
    }

    fun init(context: Context) { if (cache == null) cache = Cache(File(context.cacheDir, DIR), BYTES) }

    /** Wołać poza głównym wątkiem. */
    fun clear() { runCatching { cache?.evictAll() } }
}

private enum class Motion { LOADING, PLAYING, NONE }

/** Ruchomy podgląd [preview] filmu [pageUrl] na jego miniaturze. Gdy go nie ma, mówi o tym i po chwili woła [onEnd]. */
@Composable
internal fun MovingThumb(preview: String, pageUrl: String, onEnd: () -> Unit) {
    val source = remember(preview) { ThumbPreview.of(preview) }
    val referer = remember(pageUrl) { VideoSearchThumbs.refererOf(pageUrl) }
    var state by remember(preview) { mutableStateOf(if (source == null) Motion.NONE else Motion.LOADING) }
    val end by rememberUpdatedState(onEnd)
    LaunchedEffect(state) { if (state == Motion.NONE) { delay(NONE_MS); end() } }
    val playing = { state = Motion.PLAYING }
    val none = { state = Motion.NONE }
    Box(Modifier.fillMaxSize()) {
        if (state != Motion.NONE) when (source) {
            is ThumbPreview.Video -> VideoPreview(source.url, referer, playing, none)
            is ThumbPreview.Animation -> AnimationPreview(source.url, referer, playing, none)
            is ThumbPreview.Frames -> FramesPreview(source.urls, referer, playing, none)
            null -> Unit
        }
        if (state == Motion.LOADING) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(7.dp).size(16.dp), color = Color.White, trackColor = Color(0x66000000), strokeWidth = 2.dp)
        if (state == Motion.NONE) Text(
            stringResource(R.string.video_search_motion_none), color = Color.White, fontSize = 12.sp, lineHeight = 15.sp,
            modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/** Film z sieci; po odmowie jeszcze raz cały plik drogą miniatur (także przez Gecko), bo pod tym adresem bywa też animacja. */
@Composable
private fun VideoPreview(url: String, referer: String, onPlaying: () -> Unit, onNone: () -> Unit) {
    var refused by remember(url) { mutableStateOf(false) }
    var bytes by remember(url) { mutableStateOf<ByteArray?>(null) }
    val file = bytes
    if (!refused) {
        VideoSurface(url, referer, null, onPlaying) { refused = true }
        return
    }
    LaunchedEffect(url) { VideoSearchThumbs.file(url, referer)?.let { bytes = it } ?: onNone() }
    if (file != null) if (ThumbRoute.isVideo(file)) VideoSurface(url, referer, file, onPlaying, onNone) else DecodedAnimation(file, onPlaying, onNone)
}

@Composable
private fun VideoSurface(url: String, referer: String, file: ByteArray?, onPlaying: () -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val playing by rememberUpdatedState(onPlaying)
    val error by rememberUpdatedState(onError)
    // Przezroczysta do pierwszej klatki, żeby do tego czasu było widać miniaturę.
    val view = remember { TextureView(context).apply { isOpaque = false } }
    DisposableEffect(url, file) {
        val data: DataSource.Factory = if (file != null) DataSource.Factory { ByteArrayDataSource(file) }
            else OkHttpDataSource.Factory(PreviewFiles.client).setUserAgent(ClintGecko.defaultUserAgent().ifEmpty { null })
                .setDefaultRequestProperties(if (referer.isEmpty()) emptyMap() else mapOf("Referer" to referer))
        val player = ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(data))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 15_000, 250, 500).build())
            .build()
        var size = VideoSize.UNKNOWN
        val layout = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> view.crop(size) }
        view.addOnLayoutChangeListener(layout)
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) { size = videoSize; view.crop(size) }
            override fun onRenderedFirstFrame() = playing()
            override fun onPlayerError(e: PlaybackException) = error()
        })
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.setVideoTextureView(view)
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
        onDispose {
            view.removeOnLayoutChangeListener(layout)
            player.release()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

/** Film wypełnia całą miniaturę, a nadmiar jest ucięty, tak jak przy zwykłym obrazku. */
private fun TextureView.crop(size: VideoSize) {
    if (size.width == 0 || size.height == 0 || width == 0 || height == 0) return
    val film = size.width * size.pixelWidthHeightRatio / size.height
    val box = width.toFloat() / height
    setTransform(Matrix().apply { setScale(maxOf(1f, film / box), maxOf(1f, box / film), width / 2f, height / 2f) })
}

@Composable
private fun AnimationPreview(url: String, referer: String, onPlaying: () -> Unit, onNone: () -> Unit) {
    var bytes by remember(url) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(url) { VideoSearchThumbs.file(url, referer)?.let { bytes = it } ?: onNone() }
    bytes?.let { DecodedAnimation(it, onPlaying, onNone) }
}

/** GIF albo ruchomy WebP. Nieruchomy obrazek to nie podgląd. */
@Composable
private fun DecodedAnimation(bytes: ByteArray, onPlaying: () -> Unit, onNone: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) { LaunchedEffect(bytes) { onNone() }; return }
    AnimatedPicture(bytes, onPlaying, onNone)
}

@RequiresApi(Build.VERSION_CODES.P)
@Composable
private fun AnimatedPicture(bytes: ByteArray, onPlaying: () -> Unit, onNone: () -> Unit) {
    var picture by remember(bytes) { mutableStateOf<AnimatedImageDrawable?>(null) }
    LaunchedEffect(bytes) {
        picture = withContext(Dispatchers.Default) { runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) as? AnimatedImageDrawable }.getOrNull() }
        if (picture == null) onNone() else onPlaying()
    }
    val shown = picture ?: return
    DisposableEffect(shown) {
        shown.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        shown.start()
        onDispose { shown.stop() }
    }
    AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } }, Modifier.fillMaxSize()) { it.setImageDrawable(shown) }
}

/** Kilka klatek filmu na zmianę; ruszają, gdy są dwie, a reszta dochodzi w trakcie. */
@Composable
private fun FramesPreview(urls: List<String>, referer: String, onPlaying: () -> Unit, onNone: () -> Unit) {
    var frame by remember(urls) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(urls) {
        val ready = ArrayList<ImageBitmap>()
        val loading = launch { for (url in urls) VideoSearchThumbs.load(url, referer)?.let { ready += it.asImageBitmap() } }
        var turn = 0
        while (true) {
            if (ready.size >= 2) {
                frame = ready[turn++ % ready.size]
                if (turn == 1) onPlaying()
                delay(FRAME_MS)
            } else if (loading.isCompleted) {
                onNone()
                break
            } else delay(50)
        }
    }
    frame?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

private const val NONE_MS = 1_500L
private const val FRAME_MS = 600L
