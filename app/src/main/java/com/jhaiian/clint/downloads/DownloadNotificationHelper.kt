package com.jhaiian.clint.downloads

import com.jhaiian.clint.util.LocaleHelper
import com.jhaiian.clint.util.formatUiFileSize

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.settings.downloads.DownloadSettingsKeys
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object DownloadNotificationHelper {

    const val DOWNLOAD_GROUP_KEY = "com.jhaiian.clint.downloads.GROUP"
    private const val COMPLETE_TAG = "com.jhaiian.clint.downloads.COMPLETE"
    private const val PROGRESS_NOTIFY_INTERVAL_MS = 1000L
    private const val GLOBAL_WINDOW_MS = 1000L
    private const val GLOBAL_PROGRESS_POSTS_PER_WINDOW = 4
    private const val REPOST_DELAY_MS = 1500L

    private val lastProgressPostAt = ConcurrentHashMap<Int, Long>()
    private val recentPosts = ArrayDeque<Long>()

    private fun recordPost(enforceLimit: Boolean): Boolean = synchronized(recentPosts) {
        val now = SystemClock.elapsedRealtime()
        while (recentPosts.isNotEmpty() && now - recentPosts.first() >= GLOBAL_WINDOW_MS) recentPosts.removeFirst()
        val withinBudget = recentPosts.size < GLOBAL_PROGRESS_POSTS_PER_WINDOW
        if (withinBudget || !enforceLimit) recentPosts.addLast(now)
        withinBudget
    }

    private fun takeGlobalSlot(force: Boolean): Boolean = recordPost(enforceLimit = !force)

    private fun stateKey(item: DownloadItem): String =
        "${item.status}|${item.waitingForNetwork}|${item.waitingForUnmetered}|${item.waitingForSchedule}|${item.waitingForCustomSchedule}"

    private fun isStillWorking(id: Int): Boolean {
        val status = ClintDownloadManager.downloadsFlow.value.firstOrNull { it.id == id }?.status ?: return false
        return status in DownloadStatus.ACTIVELY_WORKING
    }

    private fun shouldPostProgress(id: Int): Boolean {
        val now = SystemClock.elapsedRealtime()
        val last = lastProgressPostAt[id]
        if (last != null && now - last < PROGRESS_NOTIFY_INTERVAL_MS) return false
        if (!isStillWorking(id)) return false
        if (!takeGlobalSlot(force = false)) return false
        lastProgressPostAt[id] = now
        return true
    }

    fun showProgressNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postProgressNotification(context, item)
    }

    fun showCopyingTempNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postCopyingTempNotification(context, item)
    }

    private fun notifyReplacing(nm: NotificationManager, item: DownloadItem, notification: Notification, strings: Context) {
        val calm = takeGlobalSlot(force = true)
        nm.cancel(item.id)
        nm.notify(item.id, notification)
        if (calm) return
        val expected = stateKey(item)
        val locale = strings.resources.configuration.locales[0]
        ClintDownloadManager.applicationScope.launch {
            delay(REPOST_DELAY_MS)
            val latest = ClintDownloadManager.downloadsFlow.value.firstOrNull { it.id == item.id } ?: return@launch
            val context = ClintDownloadManager.appContext ?: return@launch
            if (!ClintDownloadManager.isRemoved(item.id) && stateKey(latest) == expected &&
                LocaleHelper.resolveEffectiveLocale(context) == locale
            ) {
                takeGlobalSlot(force = true)
                nm.notify(item.id, notification)
            }
        }
    }

    fun cancelCompleteNotification(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(COMPLETE_TAG, id)
    }

    fun createNotificationChannel(context: Context) {
        val strings = LocaleHelper.wrapContext(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val progressChannel = NotificationChannel(
            ClintDownloadManager.CHANNEL_ID,
            strings.getString(R.string.download_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = strings.getString(R.string.download_notification_channel_desc)
            setSound(null, null)
        }
        nm.createNotificationChannel(progressChannel)
        val eventChannel = NotificationChannel(
            ClintDownloadManager.EVENT_CHANNEL_ID,
            strings.getString(R.string.download_event_notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = strings.getString(R.string.download_event_notification_channel_desc)
        }
        nm.createNotificationChannel(eventChannel)
    }

    fun refreshUiLanguage(context: Context) {
        createNotificationChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val posted = manager.activeNotifications
            .filter { it.tag == null && it.notification.channelId == ClintDownloadManager.CHANNEL_ID }
            .mapTo(mutableSetOf()) { it.id }
        if (DownloadForegroundService.FOREGROUND_ID in posted) {
            manager.notify(DownloadForegroundService.FOREGROUND_ID, buildSummaryNotification(context, ClintDownloadManager.activeCount()))
        }
        for (item in ClintDownloadManager.downloadsFlow.value) {
            if (item.id !in posted) continue
            when (item.status) {
                DownloadStatus.QUEUED -> showQueuedNotification(context, item)
                DownloadStatus.PAUSED -> when {
                    item.waitingForUnmetered -> showWaitingUnmeteredNotification(context, item)
                    item.waitingForNetwork -> showWaitingNetworkNotification(context, item)
                    item.waitingForSchedule -> showWaitingScheduleNotification(context, item)
                    item.waitingForCustomSchedule -> showWaitingCustomScheduleNotification(context, item)
                    else -> showPausedNotification(context, item)
                }
                DownloadStatus.ALLOCATING -> showAllocationNotification(context, item)
                DownloadStatus.COPYING_TEMP -> showCopyingTempNotification(context, item)
                DownloadStatus.DELETING_TEMP -> showDeletingTempNotification(context, item)
                in DownloadStatus.ACTIVELY_WORKING -> showProgressNotification(context, item)
                else -> Unit
            }
        }
    }

    fun buildSummaryNotification(context: Context, activeCount: Int): Notification {
        val strings = LocaleHelper.wrapContext(context)
        val downloadsIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val downloadsPi = PendingIntent.getActivity(
            context, 0, downloadsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (activeCount > 0)
            strings.resources.getQuantityString(R.plurals.download_notification_group_summary, activeCount, activeCount)
        else
            strings.getString(R.string.download_foreground_notification_text)
        return NotificationCompat.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setContentTitle(strings.getString(R.string.download_foreground_notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(downloadsPi)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setGroupSummary(true)
            .build()
    }

    fun showQueuedNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        if (ClintDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        val builder = NotificationCompat.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(strings.getString(R.string.download_status_queued))
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, false)
        if (appearance(context).notifActions) {
            builder.addAction(0, strings.getString(R.string.action_pause), pausePendingIntent(context, item.id))
        }
        nm.notify(item.id, builder.build())
    }

    fun showProgressNotification(context: Context, item: DownloadItem) {
        if (ClintDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        postProgressNotification(context, item)
    }

    private fun postProgressNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        if (ClintDownloadManager.isRemoved(item.id)) return
        val appearance = appearance(context)
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        val nm = context.getSystemService(NotificationManager::class.java)

        val statusText: String
        val metaText: String?
        val indeterminate: Boolean
        val progress: Int
        val showPause: Boolean

        when (item.status) {
            DownloadStatus.CONNECTING -> {
                val sizeStr = if (item.totalBytes > 0) formatUiFileSize(strings, item.totalBytes) else null
                statusText = sizeStr ?: strings.getString(R.string.download_status_connecting)
                metaText = if (sizeStr != null) strings.getString(R.string.download_status_connecting) else null
                indeterminate = true
                progress = 0
                showPause = true
            }
            DownloadStatus.RETRYING -> {
                val pct = item.progressPercent
                val sizeStr = when {
                    item.bytesDownloaded > 0 && pct >= 0 && item.totalBytes > 0 ->
                        strings.getString(R.string.download_status_progress, pct, formatUiFileSize(strings, item.bytesDownloaded), formatUiFileSize(strings, item.totalBytes))
                    item.bytesDownloaded > 0 && pct >= 0 ->
                        strings.getString(R.string.download_status_progress_unknown_total, pct, formatUiFileSize(strings, item.bytesDownloaded))
                    item.bytesDownloaded > 0 ->
                        strings.getString(R.string.download_status_progress_indeterminate, formatUiFileSize(strings, item.bytesDownloaded))
                    item.totalBytes > 0 -> formatUiFileSize(strings, item.totalBytes)
                    else -> null
                }
                val retryStr = if (item.retryDelaySec > 0)
                    strings.getString(R.string.download_status_retrying_in, item.retryDelaySec)
                else
                    strings.getString(R.string.download_status_retrying)
                statusText = sizeStr ?: retryStr
                metaText = if (sizeStr != null) retryStr else null
                indeterminate = true
                progress = 0
                showPause = true
            }
            DownloadStatus.DECRYPTING -> {
                val total = item.segmentsTotal.coerceAtLeast(1)
                statusText = strings.getString(R.string.download_status_decrypting)
                metaText = strings.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal)
                indeterminate = false
                progress = item.segmentsCompleted * 100 / total
                showPause = false
            }
            DownloadStatus.MUXING -> {
                statusText = muxStatusLabel(strings, item)
                metaText = null
                val muxFraction = muxProgressFraction(item)
                indeterminate = muxFraction == null
                progress = ((muxFraction ?: 0f) * 100).toInt()
                showPause = false
            }
            DownloadStatus.CONVERTING -> {
                val pct = item.muxProgress
                statusText = strings.getString(R.string.download_status_converting, pct)
                metaText = null
                indeterminate = pct <= 0
                progress = pct
                showPause = false
            }
            else -> {
                val pct = item.progressPercent
                val downloaded = formatUiFileSize(strings, item.bytesDownloaded)
                statusText = if (pct >= 0) {
                    if (item.totalBytes > 0)
                        strings.getString(R.string.download_status_progress, pct, downloaded, formatUiFileSize(strings, item.totalBytes))
                    else
                        strings.getString(R.string.download_status_progress_unknown_total, pct, downloaded)
                } else {
                    strings.getString(R.string.download_status_progress_indeterminate, downloaded)
                }
                val speedEtaText = if (appearance.notifSpeed) buildSpeedEtaText(strings, item) else null
                val segmentText = if (item.segmentsTotal > 0) strings.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal) else null
                val combinedMeta = listOfNotNull(streamStageLabel(strings, item), segmentText, speedEtaText)
                metaText = if (combinedMeta.isEmpty()) null else combinedMeta.joinToString("  \u2022  ")
                indeterminate = pct < 0
                progress = pct.coerceAtLeast(0)
                showPause = item.resumable
            }
        }

        val downloadsIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val downloadsPi = PendingIntent.getActivity(
            context, item.id + 50000, downloadsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (metaText != null) "$statusText  \u2022  $metaText" else statusText

        if (appearance.notifLiveUpdate && canPostLiveUpdates(context)) {
            val posted = runCatching {
                postLiveProgressNotification(
                    context, strings, nm, item, appearance,
                    statusText, metaText, contentText,
                    progress, indeterminate, showPause, downloadsPi
                )
            }.isSuccess
            if (posted) return
        }

        val builder = NotificationCompat.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setContentIntent(downloadsPi)

        if (appearance.notifProgress) {
            builder.setProgress(100, progress, indeterminate)
        }

        if (showPause && appearance.notifActions) {
            builder.addAction(0, strings.getString(R.string.action_pause), pausePendingIntent(context, item.id))
        }

        nm.notify(item.id, builder.build())
    }

    fun showAllocationNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        if (ClintDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        val pct = item.allocationProgress
        val allocStr = strings.getString(R.string.download_status_allocating, pct)
        val contentText = if (item.totalBytes > 0)
            "${formatUiFileSize(strings, item.totalBytes)}  \u2022  $allocStr"
        else
            allocStr
        NotificationCompat.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, pct, pct == 0)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .build()
            .let { nm.notify(item.id, it) }
    }

    fun showCopyingTempNotification(context: Context, item: DownloadItem) {
        if (ClintDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        postCopyingTempNotification(context, item)
    }

    private fun postCopyingTempNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        if (ClintDownloadManager.isRemoved(item.id)) return
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        val nm = context.getSystemService(NotificationManager::class.java)
        val progress = item.copyProgress
        NotificationCompat.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(strings.getString(R.string.download_copying_temp_notification, progress))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progress, progress == 0)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .build()
            .let { nm.notify(item.id, it) }
    }

    fun showDeletingTempNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        if (ClintDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        NotificationCompat.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(strings.getString(R.string.download_deleting_temp_notification))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .build()
            .let { nm.notify(item.id, it) }
    }

    fun showPausedNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        showWaitingStateNotification(
            context, strings, item,
            label = strings.getString(R.string.download_notification_paused),
            includeElapsed = true,
            actionLabel = strings.getString(R.string.action_resume),
            actionPendingIntent = resumePendingIntent(context, item.id)
        )
    }

    fun showWaitingUnmeteredNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        showWaitingStateNotification(
            context, strings, item,
            label = strings.getString(R.string.download_notification_waiting_unmetered),
            includeElapsed = true,
            actionLabel = strings.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    fun showWaitingNetworkNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        showWaitingStateNotification(
            context, strings, item,
            label = strings.getString(R.string.download_notification_waiting_network),
            includeElapsed = true,
            actionLabel = strings.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    fun showWaitingScheduleNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        showWaitingStateNotification(
            context, strings, item,
            label = strings.getString(R.string.download_notification_waiting_schedule),
            includeElapsed = true,
            actionLabel = strings.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    fun showWaitingCustomScheduleNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        showWaitingStateNotification(
            context, strings, item,
            label = strings.getString(
                R.string.download_notification_waiting_custom_schedule,
                formatScheduledDateTime(strings, item.scheduledStartAtMillis)
            ),
            includeElapsed = false,
            actionLabel = strings.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    private fun showWaitingStateNotification(
        context: Context,
        strings: Context,
        item: DownloadItem,
        label: String,
        includeElapsed: Boolean,
        actionLabel: String,
        actionPendingIntent: PendingIntent
    ) {
        if (ClintDownloadManager.isRemoved(item.id)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val pct = item.progressPercent
        val progressText = buildPausedProgressText(strings, item)
        val metaLabel = if (includeElapsed) {
            val elapsedSec = item.activeElapsedMs / 1000L
            if (elapsedSec >= 1L) "$label  \u2022  ${formatUiElapsed(strings, elapsedSec)}" else label
        } else label
        val contentText = if (progressText != null) "$progressText  \u2022  $metaLabel" else metaLabel

        val appearance = appearance(context)
        val builder = NotificationCompat.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (appearance.notifProgress) {
            builder.setProgress(100, pct.coerceAtLeast(0), false)
        }
        if (appearance.notifActions) {
            builder.addAction(0, actionLabel, actionPendingIntent)
        }
        notifyReplacing(nm, item, builder.build(), strings)
    }

    fun showCompleteNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (item.file == null && item.contentUri == null) {
            nm.cancel(item.id)
            return
        }

        nm.cancel(item.id)

        if (!isPushEnabled(context)) return

        val openIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(DownloadsActivity.EXTRA_OPEN_ID, item.id)
        }
        val openPi = PendingIntent.getActivity(
            context, item.id + 10000, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val downloadsIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val downloadsPi = PendingIntent.getActivity(
            context, item.id + 20000, downloadsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val appearance = appearance(context)
        val builder = NotificationCompat.Builder(
            context,
            if (appearance.notifQuietComplete) ClintDownloadManager.CHANNEL_ID else ClintDownloadManager.EVENT_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(strings.getString(R.string.download_notification_complete))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(downloadsPi)
        if (appearance.notifActions) {
            builder.addAction(0, strings.getString(R.string.action_open), openPi)
        }
        takeGlobalSlot(force = true)
        nm.notify(COMPLETE_TAG, item.id, builder.build())
    }

    fun showFailedNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!isPushEnabled(context)) {
            nm.cancel(item.id)
            return
        }
        val downloadsIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val downloadsPi = PendingIntent.getActivity(
            context, item.id + 30000, downloadsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        NotificationCompat.Builder(context, ClintDownloadManager.EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(strings.getString(R.string.download_notification_failed))
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(downloadsPi)
            .build()
            .let { notifyReplacing(nm, item, it, strings) }
    }

    fun showRetryingNotification(context: Context, item: DownloadItem) {
        val strings = LocaleHelper.wrapContext(context)
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(item.id)
        if (!isPushEnabled(context)) return
        val downloadsIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val downloadsPi = PendingIntent.getActivity(
            context, item.id + 60000, downloadsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val retryText = if (item.retryDelaySec > 0)
            strings.getString(R.string.download_notification_retrying_in, item.retryDelaySec)
        else
            strings.getString(R.string.download_notification_retrying)
        NotificationCompat.Builder(context, ClintDownloadManager.EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(retryText)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(downloadsPi)
            .build()
            .let {
                takeGlobalSlot(force = true)
                nm.notify(item.id, it)
            }
    }

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun supportsLiveUpdates(): Boolean = when {
        Build.VERSION.SDK_INT > Build.VERSION_CODES.BAKLAVA -> true
        Build.VERSION.SDK_INT == Build.VERSION_CODES.BAKLAVA -> sdkIntFull() >= Build.VERSION_CODES_FULL.BAKLAVA_1
        else -> false
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun sdkIntFull(): Int = runCatching { Build.VERSION.SDK_INT_FULL }.getOrDefault(0)

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun canPostLiveUpdates(context: Context): Boolean =
        supportsLiveUpdates() &&
            runCatching { context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrDefault(false)

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun postLiveProgressNotification(
        context: Context,
        strings: Context,
        nm: NotificationManager,
        item: DownloadItem,
        appearance: DownloadAppearance,
        statusText: String,
        metaText: String?,
        contentText: String,
        progress: Int,
        indeterminate: Boolean,
        showPause: Boolean,
        contentIntent: PendingIntent
    ) {
        val builder = Notification.Builder(context, ClintDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(if (indeterminate) statusText else strings.getString(R.string.notification_progress_percent, progress))
            .setContentText(item.filename)
            .setSubText(if (indeterminate) metaText else contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)
            .setRequestPromotedOngoing(true)

        if (!indeterminate) {
            builder.setShortCriticalText(strings.getString(R.string.notification_progress_percent, progress))
        }

        if (appearance.notifProgress) {
            builder.setStyle(
                Notification.ProgressStyle()
                    .setProgress(progress)
                    .setProgressIndeterminate(indeterminate)
            )
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(contentText))
        }

        if (appearance.notifActions) {
            if (showPause) {
                builder.addAction(
                    liveAction(context, strings, android.R.drawable.ic_media_pause, R.string.action_pause, pausePendingIntent(context, item.id))
                )
            }
            builder.addAction(
                liveAction(context, strings, android.R.drawable.ic_menu_close_clear_cancel, R.string.action_cancel, cancelPendingIntent(context, item.id))
            )
        }

        nm.notify(item.id, builder.build())
    }

    private fun liveAction(context: Context, strings: Context, iconRes: Int, labelRes: Int, intent: PendingIntent): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, iconRes), strings.getString(labelRes), intent).build()

    private fun appearance(context: Context): DownloadAppearance =
        DownloadAppearance.read(PreferenceManager.getDefaultSharedPreferences(context))

    private fun isPushEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(DownloadSettingsKeys.PREF_PUSH_NOTIFICATIONS, DownloadSettingsKeys.DEFAULT_PUSH_NOTIFICATIONS)

    private fun pausePendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id + 40000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_PAUSE
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun resumePendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id + 50000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_RESUME
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun cancelPendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id + 70000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_CANCEL
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildPausedProgressText(context: Context, item: DownloadItem): String? {
        val pct = item.progressPercent
        return when {
            pct >= 0 && item.totalBytes > 0 ->
                context.getString(R.string.download_status_progress, pct, formatUiFileSize(context, item.bytesDownloaded), formatUiFileSize(context, item.totalBytes))
            pct >= 0 ->
                context.getString(R.string.download_status_progress_unknown_total, pct, formatUiFileSize(context, item.bytesDownloaded))
            item.bytesDownloaded > 0 ->
                context.getString(R.string.download_status_progress_indeterminate, formatUiFileSize(context, item.bytesDownloaded))
            else -> null
        }
    }

    private fun buildSpeedEtaText(context: Context, item: DownloadItem): String? {
        val speed = item.speedBytesPerSec
        val elapsedMs = item.activeElapsedMs +
                if (item.activeStartedAt > 0L) System.currentTimeMillis() - item.activeStartedAt else 0L
        val elapsedStr = if (elapsedMs >= 1000L) formatUiElapsed(context, elapsedMs / 1000L) else null
        if (speed <= 0L) return elapsedStr
        val remaining = item.totalBytes - item.bytesDownloaded
        val speedEta = if (item.totalBytes <= 0L || remaining <= 0L)
            context.getString(R.string.download_speed_only, formatUiFileSize(context, speed))
        else {

            val etaSpeed = item.averageSpeedBytesPerSec().takeIf { it > 0L } ?: speed
            context.getString(R.string.download_speed_eta, formatUiFileSize(context, speed), formatUiElapsed(context, remaining / etaSpeed))
        }
        return if (elapsedStr != null) "$speedEta  \u2022  $elapsedStr" else speedEta
    }

}
