package com.jhaiian.clint.browser.sheets

import android.content.SharedPreferences
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material.icons.filled.ZoomIn
import com.jhaiian.clint.R

internal object LinkContextStore {
    private const val ORDER = "link_context_action_order"
    private const val HIDDEN = "link_context_hidden_actions"

    fun read(prefs: SharedPreferences): LinkContextLayout = LinkContextLayout.fromPreferences(
        runCatching { prefs.getString(ORDER, null) }.getOrNull(),
        runCatching { prefs.getString(HIDDEN, null) }.getOrNull()
    )

    fun write(prefs: SharedPreferences, layout: LinkContextLayout) {
        prefs.edit()
            .putString(ORDER, layout.order.joinToString(",") { it.id })
            .putString(HIDDEN, layout.hidden.joinToString(",") { it.id })
            .apply()
    }

    fun reset(prefs: SharedPreferences) {
        prefs.edit().remove(ORDER).remove(HIDDEN).apply()
    }
}

internal fun LinkContextAction.titleRes(): Int = when (this) {
    LinkContextAction.VIDEO_MARKER -> R.string.link_context_marker
    LinkContextAction.OPEN_NEW_TAB -> R.string.link_open_in_new_tab
    LinkContextAction.OPEN_BACKGROUND_TAB -> R.string.link_open_new_tab_background
    LinkContextAction.OPEN_NEW_TAB_IN_GROUP -> R.string.link_open_in_new_tab_in_group
    LinkContextAction.OPEN_NORMAL_TAB -> R.string.link_open_in_normal_tab
    LinkContextAction.OPEN_INCOGNITO -> R.string.link_open_incognito
    LinkContextAction.PREVIEW_PAGE -> R.string.link_preview_page
    LinkContextAction.OPEN_CURRENT_PREVIEW_TAB -> R.string.preview_link_open_in_current_tab
    LinkContextAction.COPY_LINK_ADDRESS -> R.string.link_copy_address
    LinkContextAction.COPY_LINK_TEXT -> R.string.link_copy_text
    LinkContextAction.SHARE_LINK -> R.string.link_share
    LinkContextAction.DOWNLOAD_IMAGE -> R.string.image_download
    LinkContextAction.PREVIEW_IMAGE -> R.string.image_preview
    LinkContextAction.OPEN_IMAGE_NEW_TAB -> R.string.image_open_in_new_tab
    LinkContextAction.COPY_IMAGE -> R.string.image_copy
    LinkContextAction.SHARE_IMAGE -> R.string.image_share
}

internal fun LinkContextAction.icon() = when (this) {
    LinkContextAction.VIDEO_MARKER -> Icons.Filled.Bookmark
    LinkContextAction.OPEN_NEW_TAB, LinkContextAction.OPEN_IMAGE_NEW_TAB -> Icons.AutoMirrored.Filled.OpenInNew
    LinkContextAction.OPEN_BACKGROUND_TAB, LinkContextAction.OPEN_CURRENT_PREVIEW_TAB -> Icons.Filled.Tab
    LinkContextAction.OPEN_NEW_TAB_IN_GROUP -> Icons.Filled.Workspaces
    LinkContextAction.OPEN_NORMAL_TAB -> Icons.Filled.Visibility
    LinkContextAction.OPEN_INCOGNITO -> Icons.Filled.VisibilityOff
    LinkContextAction.PREVIEW_PAGE -> Icons.Filled.ZoomIn
    LinkContextAction.COPY_LINK_ADDRESS, LinkContextAction.COPY_LINK_TEXT, LinkContextAction.COPY_IMAGE -> Icons.Filled.ContentCopy
    LinkContextAction.SHARE_LINK, LinkContextAction.SHARE_IMAGE -> Icons.Filled.Share
    LinkContextAction.DOWNLOAD_IMAGE -> Icons.Filled.Download
    LinkContextAction.PREVIEW_IMAGE -> Icons.Filled.Image
}
