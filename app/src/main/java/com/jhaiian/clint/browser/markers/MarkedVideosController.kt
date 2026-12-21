package com.jhaiian.clint.browser.markers

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.delegates.MPV_CANDIDATES
import com.jhaiian.clint.browser.delegates.readPlayPlayerComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Stan i akcje listy oznaczonych filmów. Używany przez ekran w ustawieniach ([MarkedVideosActivity])
 * i przez zakładkę „Znaczniki” w prawym panelu bocznym, więc obie listy są jednym kodem.
 * [onOpen] i [onOpenGroup] różnią się między miejscami (ekran ustawień otwiera przeglądarkę, panel zamyka szufladę).
 */
internal class MarkedVideosController(
    private val context: Context,
    private val scope: CoroutineScope,
    val profile: String,
    val prefs: SharedPreferences,
    private val onOpen: (String) -> Unit,
    private val onOpenGroup: (List<String>) -> Unit
) {
    var videos by mutableStateOf<List<MarkedVideo>>(emptyList())
    var tags by mutableStateOf<List<MarkerTag>>(emptyList())
    var tagUsage by mutableStateOf<Map<Long, Int>>(emptyMap())
    var loaded by mutableStateOf(false)
    var sort by mutableStateOf(MarkedVideosPrefs.sort(prefs))
    var colorOrder by mutableStateOf(MarkedVideosPrefs.colorOrder(prefs))
    var hostScope by mutableStateOf<String?>(null)
    var selection by mutableStateOf<Set<String>>(emptySet())
    var viewGrid by mutableStateOf(prefs.getBoolean(MarkedVideosPrefs.PREF_VIEW_GRID, false))
    var colorFilter by mutableStateOf<Set<Int>>(emptySet())
    var tagFilter by mutableStateOf<Set<Long>>(emptySet())
    var tagModeAny by mutableStateOf(prefs.getBoolean(MarkedVideosPrefs.PREF_TAG_MODE_ANY, false))
    var query by mutableStateOf("")
    var searchOpen by mutableStateOf(false)

    // okna dialogowe
    var menuTarget by mutableStateOf<MarkedVideo?>(null)
    var colorTargets by mutableStateOf<List<String>?>(null)
    var tagTargets by mutableStateOf<List<String>?>(null)
    var deleteTargets by mutableStateOf<List<String>?>(null)
    var deleteTagTarget by mutableStateOf<MarkerTag?>(null)
    var renameTagTarget by mutableStateOf<MarkerTag?>(null)
    var colorTagTarget by mutableStateOf<MarkerTag?>(null)
    var renameVideoTarget by mutableStateOf<MarkedVideo?>(null)
    var sortDialog by mutableStateOf(false)
    var orderDialog by mutableStateOf(false)
    var hostDialog by mutableStateOf(false)
    var tagFilterDialog by mutableStateOf(false)
    var tagManageDialog by mutableStateOf(false)

    val anyDialogOpen: Boolean
        get() = menuTarget != null || colorTargets != null || tagTargets != null || deleteTargets != null ||
            deleteTagTarget != null || renameTagTarget != null || colorTagTarget != null || renameVideoTarget != null || sortDialog || orderDialog || hostDialog ||
            tagFilterDialog || tagManageDialog

    fun reload() {
        scope.launch {
            val data = withContext(Dispatchers.IO) {
                Triple(MarkedVideos.list(context, profile), MarkedVideos.allTags(context), MarkedVideos.tagUsage(context))
            }
            videos = data.first
            tags = data.second
            tagUsage = data.third
            val keys = data.first.mapTo(mutableSetOf()) { it.key }
            selection = selection.filterTo(mutableSetOf()) { it in keys }
            val tagIds = data.second.mapTo(mutableSetOf()) { it.id }
            tagFilter = tagFilter.filterTo(mutableSetOf()) { it in tagIds }
            if (hostScope != null && data.first.none { it.host == hostScope }) hostScope = null
            loaded = true
        }
    }

    /** Czy przycisk „wstecz” ma coś do cofnięcia (zaznaczenie, wyszukiwanie); true oznacza, że zdarzenie obsłużono. */
    fun hasBackState(): Boolean = selection.isNotEmpty() || searchOpen

    fun handleBack(): Boolean = when {
        selection.isNotEmpty() -> { selection = emptySet(); true }
        searchOpen -> { searchOpen = false; query = ""; true }
        else -> false
    }

    fun visible(): List<MarkedVideo> {
        val filtered = videos.filter { v ->
            (hostScope == null || v.host == hostScope) &&
                (colorFilter.isEmpty() || MarkerPalette.slot(v.color) in colorFilter) &&
                matchesTags(v) && matchesQuery(v)
        }
        return sortMarkedVideos(filtered, sort, colorOrder)
    }

    private fun matchesTags(v: MarkedVideo): Boolean {
        if (tagFilter.isEmpty()) return true
        val ids = v.tags.mapTo(mutableSetOf()) { it.id }
        return if (tagModeAny) tagFilter.any { it in ids } else ids.containsAll(tagFilter)
    }

    private fun matchesQuery(v: MarkedVideo): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return q.split(' ').filter { it.isNotEmpty() }.all { term ->
            v.url.contains(term, ignoreCase = true) || v.title.contains(term, ignoreCase = true) || v.tags.any { it.name.contains(term, ignoreCase = true) }
        }
    }

    fun byKeys(keys: Collection<String>) = videos.filter { it.key in keys }

    fun toggle(video: MarkedVideo) {
        selection = if (video.key in selection) selection - video.key else selection + video.key
    }

    fun chooseSort(mode: MarkedSort) {
        sort = mode
        prefs.edit().putString(MarkedVideosPrefs.PREF_SORT, mode.name).apply()
    }

    fun chooseViewGrid(grid: Boolean) {
        viewGrid = grid
        prefs.edit().putBoolean(MarkedVideosPrefs.PREF_VIEW_GRID, grid).apply()
    }

    fun setTagMode(any: Boolean) {
        tagModeAny = any
        prefs.edit().putBoolean(MarkedVideosPrefs.PREF_TAG_MODE_ANY, any).apply()
    }

    fun moveColor(index: Int, delta: Int) {
        val list = colorOrder.toMutableList()
        val target = index + delta
        if (target !in list.indices) return
        list[index] = list[target].also { list[target] = list[index] }
        colorOrder = list
        MarkedVideosPrefs.saveColorOrder(prefs, list)
    }

    private fun toast(res: Int) = Toast.makeText(context, res, Toast.LENGTH_SHORT).show()

    fun openOne(video: MarkedVideo) {
        if (video.url.isEmpty()) toast(R.string.marked_videos_no_address) else onOpen(video.url)
    }

    fun openGroup(keys: Collection<String>) {
        val urls = byKeys(keys).sortedByDescending { it.markedAt }.map { it.url }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) toast(R.string.marked_videos_no_address) else onOpenGroup(urls)
    }

    fun copy(video: MarkedVideo) {
        if (video.url.isEmpty()) { toast(R.string.marked_videos_no_address); return }
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(context.getString(R.string.link_copy_address), video.url))
        toast(R.string.link_address_copied)
    }

    /** Wysyła do MPV adres zwykłej strony z filmem (nie wykryty strumień). */
    fun sendToMpv(video: MarkedVideo) {
        if (video.url.isEmpty()) { toast(R.string.marked_videos_no_address); return }
        sendPageUrlToMpv(context, video.url)
    }

    /** Zmiana koloru albo usunięcie idzie przez [VideoMarkerStorage], żeby karty w przeglądarce odświeżyły znaczniki. */
    fun mutate(keys: List<String>, desired: Boolean, color: Int) {
        val store = SqliteVideoMarkerStore(context.applicationContext)
        val access = VideoMarkerStorage.access(profile, store)
        if (access == null || keys.isEmpty()) { toast(R.string.video_markers_action_failed); return }
        var pending = keys.size
        var failed = false
        for (key in keys) {
            VideoMarkerStorage.mutate(access, store, key, desired, color) { result, _ ->
                if (result == MarkerMutationResult.UNCONFIRMED) failed = true
                if (--pending == 0) {
                    if (failed) toast(R.string.video_markers_action_failed)
                    reload()
                }
            }
        }
    }

    fun applyTag(keys: List<String>, tagId: Long, on: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { MarkedVideos.setTag(context, profile, keys, tagId, on) }
            reload()
        }
    }

    fun createTag(name: String, keys: List<String>) {
        scope.launch {
            val tag = withContext(Dispatchers.IO) {
                MarkedVideos.createTag(context, name)?.also { if (keys.isNotEmpty()) MarkedVideos.setTag(context, profile, keys, it.id, true) }
            }
            if (tag == null) toast(R.string.video_markers_action_failed)
            reload()
        }
    }

    fun setTagColor(tag: MarkerTag, color: Int) {
        scope.launch {
            withContext(Dispatchers.IO) { MarkedVideos.setTagColor(context, tag.id, color) }
            reload()
        }
    }

    /** Otwiera w jednej grupie wszystkie filmy z danym tagiem (z całego profilu, niezależnie od filtrów). */
    fun openTagGroup(tag: MarkerTag) {
        openGroup(videos.filter { v -> v.tags.any { it.id == tag.id } }.map { it.key })
    }

    fun renameVideo(video: MarkedVideo, title: String) {
        scope.launch {
            withContext(Dispatchers.IO) { MarkedVideos.setTitle(context, profile, video.key, title) }
            TitleRules.learn(prefs, video.host, video.title, title)
            reload()
        }
    }

    fun renameTag(tag: MarkerTag, name: String) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { MarkedVideos.renameTag(context, tag.id, name) }
            if (!ok) toast(R.string.marked_videos_tag_rename_failed)
            reload()
        }
    }

    fun deleteTag(tag: MarkerTag) {
        scope.launch {
            withContext(Dispatchers.IO) { MarkedVideos.deleteTag(context, tag.id) }
            reload()
        }
    }
}

/** Wysyła do MPV (albo wybranego odtwarzacza) adres zwykłej strony z filmem; wspólne dla oznaczonych filmów i wyszukiwarki wideo. */
internal fun sendPageUrlToMpv(context: Context, url: String) {
    fun toast(res: Int) = Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
    fun view(component: ComponentName?) = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        if (component != null) setComponent(component)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chosen = readPlayPlayerComponent(context)
    try {
        var started = false
        for (candidate in if (chosen != null) listOf(chosen) else MPV_CANDIDATES) {
            try {
                context.startActivity(view(candidate))
                started = true
                break
            } catch (_: ActivityNotFoundException) {
            }
        }
        if (!started) {
            if (chosen != null) throw ActivityNotFoundException()
            context.startActivity(Intent.createChooser(view(null), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    } catch (_: ActivityNotFoundException) {
        toast(if (chosen != null) R.string.media_capture_player_missing else R.string.media_capture_mpv_missing)
    } catch (_: SecurityException) {
        toast(if (chosen != null) R.string.media_capture_player_blocked else R.string.media_capture_mpv_blocked)
    } catch (_: RuntimeException) {
        toast(R.string.media_capture_play_unavailable)
    }
}
