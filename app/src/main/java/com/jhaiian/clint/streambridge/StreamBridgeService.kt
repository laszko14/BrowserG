package com.jhaiian.clint.streambridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jhaiian.clint.R
import com.jhaiian.clint.util.LocaleHelper

/** Utrzymuje most, gdy na ekranie jest odtwarzacz. Kończy go przycisk w powiadomieniu albo dłuższa bezczynność. */
class StreamBridgeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val idleCheck = object : Runnable {
        override fun run() {
            val idle = StreamBridge.idleMillis
            if (idle == null || idle > IDLE_LIMIT_MS) finish() else handler.postDelayed(this, IDLE_CHECK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }
        handler.removeCallbacks(idleCheck)
        handler.postDelayed(idleCheck, IDLE_CHECK_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(idleCheck)
        StreamBridge.close()
        super.onDestroy()
    }

    private fun finish() {
        StreamBridge.close()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Bez tytułu filmu, bo powiadomienie widać też na zablokowanym ekranie. */
    private fun notification(): Notification {
        val strings = LocaleHelper.wrapContext(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, strings.getString(R.string.stream_bridge_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, StreamBridgeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(strings.getString(R.string.stream_bridge_title))
            .setContentText(strings.getString(R.string.stream_bridge_text))
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notification_24), strings.getString(R.string.stream_bridge_stop), stop).build())
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    companion object {
        private const val ACTION_STOP = "com.jhaiian.clint.streambridge.STOP"
        private const val CHANNEL_ID = "browserg_stream_bridge"
        private const val NOTIFICATION_ID = 7461
        private const val IDLE_CHECK_MS = 60_000L
        private const val IDLE_LIMIT_MS = 30 * 60_000L

        internal fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, StreamBridgeService::class.java)) }
        }
    }
}
