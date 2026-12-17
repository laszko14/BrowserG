package com.jhaiian.clint.browser.delegates

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.preference.PreferenceManager

/** Preference holding the player chosen for the floating Play button as "package/activity". Empty = MPV Alpha. */
const val PREF_PLAY_PLAYER = "play_player_component"

/** Send the stream origin's cookies to the player (default on). */
const val PREF_PLAY_SEND_COOKIES = "play_send_cookies"

const val MPV_ALPHA_PACKAGE = "xyz.mpv.rex.debug"
const val MPV_RELEASE_PACKAGE = "xyz.mpv.rex"
const val MPV_ALPHA_ACTIVITY = "xyz.mpv.rex.ui.player.PlayerActivity"

const val MPVG_PACKAGE = "io.github.laszko14.mpvg"
const val MPVG_ACTIVITY = "app.marlboroadvance.mpvex.ui.player.PlayerActivity"

/** Default MPV players in the order they are tried: MpvG (release, preview, debug), then older MPV Alpha builds. */
val MPV_CANDIDATES: List<ComponentName> = listOf(
    ComponentName(MPVG_PACKAGE, MPVG_ACTIVITY),
    ComponentName("$MPVG_PACKAGE.preview", MPVG_ACTIVITY),
    ComponentName("$MPVG_PACKAGE.debug", MPVG_ACTIVITY),
    ComponentName(MPV_ALPHA_PACKAGE, MPV_ALPHA_ACTIVITY),
    ComponentName(MPV_RELEASE_PACKAGE, MPV_ALPHA_ACTIVITY)
)

data class PlayPlayerApp(val component: ComponentName, val label: String)

/** The player chosen by the user, or null when the default (MPV Alpha) is in use. */
fun readPlayPlayerComponent(context: Context): ComponentName? =
    PreferenceManager.getDefaultSharedPreferences(context)
        .getString(PREF_PLAY_PLAYER, null)
        ?.takeIf { it.isNotBlank() }
        ?.let { ComponentName.unflattenFromString(it) }

fun savePlayPlayerComponent(context: Context, component: ComponentName?) {
    PreferenceManager.getDefaultSharedPreferences(context).edit().apply {
        if (component == null) remove(PREF_PLAY_PLAYER) else putString(PREF_PLAY_PLAYER, component.flattenToString())
    }.apply()
}

/** Installed apps able to open a remote video/stream via ACTION_VIEW (excluding BrowserG itself). */
fun queryPlayPlayerApps(context: Context): List<PlayPlayerApp> {
    val pm = context.packageManager
    val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.com/video.mp4"), "video/*")
    val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(probe, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(probe, PackageManager.MATCH_ALL)
    }
    return list.asSequence()
        .filter { it.activityInfo?.exported == true && it.activityInfo.packageName != context.packageName }
        .map { PlayPlayerApp(ComponentName(it.activityInfo.packageName, it.activityInfo.name), it.loadLabel(pm).toString()) }
        .distinctBy { it.component }
        .sortedBy { it.label.lowercase() }
        .toList()
}

/** Label of the chosen player, falling back to the raw package name if the app was uninstalled. */
fun playPlayerLabel(context: Context, component: ComponentName?, defaultLabel: String): String {
    if (component == null) return defaultLabel
    return runCatching {
        val pm = context.packageManager
        pm.getActivityInfo(component, 0).loadLabel(pm).toString()
    }.getOrDefault(component.packageName)
}
