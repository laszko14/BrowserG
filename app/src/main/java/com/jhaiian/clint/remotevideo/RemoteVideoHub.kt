package com.jhaiian.clint.remotevideo

import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.delegates.setVideoPaused
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.media.MediaPlaybackController
import java.security.SecureRandom

/**
 * Jedno połączenie „film ze strony pokazany w MpvG”. Film odtwarza strona, MpvG dostaje tylko jej obraz i sterowanie.
 * Wszystko na wątku głównym.
 */
@OptIn(UnstableApi::class)
internal object RemoteVideoHub {
    private const val CONNECT_TIMEOUT_MS = 10_000L
    private const val MAX_FULLSCREEN_RETRIES = 3

    private class Link(
        val activity: MainActivity,
        val webView: ClintWebView,
        val token: String,
        val players: Collection<String>,
        val player: RemoteVideoPlayer,
        val display: RemoteDisplay
    ) {
        lateinit var session: MediaSession
        var connected = false
        var fullscreenRetries = MAX_FULLSCREEN_RETRIES
    }

    private var link: Link? = null
    private val connectTimeout = Runnable { if (link?.connected == false) end() }
    var service: RemoteVideoService? = null

    val active: Boolean get() = link != null

    fun isShowing(webView: ClintWebView): Boolean = link?.webView === webView

    /** Ile razy można przywracać pełny ekran, zanim uznamy, że strona go nie chce. */
    fun useFullscreenRetry(): Boolean {
        val current = link ?: return false
        return current.fullscreenRetries-- > 0
    }

    /** Tworzy sesję i zwraca jej jednorazowy klucz. [players] to pakiety, które mogą się połączyć. */
    fun begin(activity: MainActivity, webView: ClintWebView, title: String, players: Collection<String>): String {
        end()
        val token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val player = RemoteVideoPlayer(activity, title)
        val created = Link(activity, webView, token, players, player, RemoteDisplay(webView))
        created.session = MediaSession.Builder(activity.applicationContext, player)
            .setId("remote-$token")
            .setCallback(SessionCallback)
            .build()
        link = created
        MediaPlaybackController.shownRemotely = true
        ClintGecko.main.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
        return token
    }

    fun sessionFor(controller: MediaSession.ControllerInfo): MediaSession? = link?.takeIf { accepts(it, controller) }?.session

    /** Strona zgłosiła nowy stan filmu. */
    fun changed() {
        link?.player?.refresh()
    }

    fun end(pause: Boolean = false) {
        val old = link ?: return
        link = null
        ClintGecko.main.removeCallbacks(connectTimeout)
        MediaPlaybackController.shownRemotely = false
        if (pause) old.activity.setVideoPaused(true)
        old.display.restore()
        service?.removeSession(old.session)
        old.session.release()
    }

    private fun isOwn(controller: MediaSession.ControllerInfo) = controller.uid == Process.myUid()

    private fun accepts(link: Link, controller: MediaSession.ControllerInfo): Boolean {
        // Biblioteka łączy się też sama ze sobą, żeby pilnować powiadomienia.
        if (isOwn(controller)) return true
        val uidPackages = link.activity.packageManager.getPackagesForUid(controller.uid)?.asList().orEmpty()
        return RemoteVideoContract.accepts(
            link.token,
            controller.connectionHints.getString(RemoteVideoContract.KEY_TOKEN),
            controller.packageName,
            uidPackages,
            link.players
        )
    }

    private object SessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val current = link?.takeIf { it.session === session && accepts(it, controller) }
                ?: return MediaSession.ConnectionResult.reject()
            if (!isOwn(controller)) {
                current.connected = true
                ClintGecko.main.removeCallbacks(connectTimeout)
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(RemoteVideoContract.COMMAND_SET_SURFACE, Bundle.EMPTY))
                .add(SessionCommand(RemoteVideoContract.COMMAND_CLEAR_SURFACE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).setAvailableSessionCommands(commands).build()
        }

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (link?.session === session && !isOwn(controller)) end(pause = true)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            val current = link?.takeIf { it.session === session }
            val code = when {
                current == null -> SessionResult.RESULT_ERROR_INVALID_STATE
                customCommand.customAction == RemoteVideoContract.COMMAND_SET_SURFACE -> setSurface(current, args)
                customCommand.customAction == RemoteVideoContract.COMMAND_CLEAR_SURFACE -> {
                    current.display.hide()
                    SessionResult.RESULT_SUCCESS
                }
                else -> SessionResult.RESULT_ERROR_NOT_SUPPORTED
            }
            return Futures.immediateFuture(SessionResult(code))
        }
    }

    private fun setSurface(link: Link, args: Bundle): Int {
        val surface = surfaceFrom(args) ?: return SessionResult.RESULT_ERROR_BAD_VALUE
        val width = args.getInt(RemoteVideoContract.KEY_WIDTH)
        val height = args.getInt(RemoteVideoContract.KEY_HEIGHT)
        if (!RemoteVideoContract.isValidSize(width, height)) {
            surface.release()
            return SessionResult.RESULT_ERROR_BAD_VALUE
        }
        return if (link.display.show(surface, width, height)) SessionResult.RESULT_SUCCESS else SessionResult.RESULT_ERROR_UNKNOWN
    }

    private fun surfaceFrom(args: Bundle): Surface? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            args.getParcelable(RemoteVideoContract.KEY_SURFACE, Surface::class.java)
        } else {
            @Suppress("DEPRECATION")
            args.getParcelable(RemoteVideoContract.KEY_SURFACE)
        }
    }.getOrNull()
}
