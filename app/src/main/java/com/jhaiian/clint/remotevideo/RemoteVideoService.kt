package com.jhaiian.clint.remotevideo

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Punkt, z którym łączy się MpvG. Połączenie z widocznej aplikacji utrzymuje też proces BrowserG przy życiu.
 * Bez klucza z [RemoteVideoHub.begin] nikt nie dostanie sesji.
 */
@OptIn(UnstableApi::class)
class RemoteVideoService : MediaSessionService() {
    override fun onCreate() {
        super.onCreate()
        RemoteVideoHub.service = this
    }

    override fun onDestroy() {
        if (RemoteVideoHub.service === this) RemoteVideoHub.service = null
        super.onDestroy()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = RemoteVideoHub.sessionFor(controllerInfo)

    // Powiadomienie odtwarzania pokazuje już MediaPlaybackService.
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) = Unit
}
