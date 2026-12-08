package com.jhaiian.clint.browser.sheets

internal enum class LinkContextAction(val id: String) {
    VIDEO_MARKER("video_marker"),
    OPEN_NEW_TAB("open_new_tab"),
    OPEN_BACKGROUND_TAB("open_background_tab"),
    OPEN_NEW_TAB_IN_GROUP("open_new_tab_in_group"),
    OPEN_NORMAL_TAB("open_normal_tab"),
    OPEN_INCOGNITO("open_incognito"),
    PREVIEW_PAGE("preview_page"),
    OPEN_CURRENT_PREVIEW_TAB("open_current_preview_tab"),
    COPY_LINK_ADDRESS("copy_link_address"),
    COPY_LINK_TEXT("copy_link_text"),
    SHARE_LINK("share_link"),
    DOWNLOAD_IMAGE("download_image"),
    PREVIEW_IMAGE("preview_image"),
    OPEN_IMAGE_NEW_TAB("open_image_new_tab"),
    COPY_IMAGE("copy_image"),
    SHARE_IMAGE("share_image");

    val isImageAction: Boolean
        get() = this in imageActions

    companion object {
        val imageActions = setOf(DOWNLOAD_IMAGE, PREVIEW_IMAGE, OPEN_IMAGE_NEW_TAB, COPY_IMAGE, SHARE_IMAGE)
    }
}

internal data class LinkContextLayout(
    val order: List<LinkContextAction>,
    val hidden: Set<LinkContextAction>
) {
    fun withVisibleOrder(visible: List<LinkContextAction>): LinkContextLayout {
        val reordered = visible.iterator()
        return copy(order = order.map { if (it in hidden) it else reordered.next() })
    }

    fun actions(
        isPreview: Boolean,
        incognito: Boolean,
        hasLinkText: Boolean,
        groupsEnabled: Boolean = false,
        hasImage: Boolean = false,
        hasMarker: Boolean = false
    ): List<LinkContextAction> = order.filter { action ->
        action !in hidden && when (action) {
            LinkContextAction.VIDEO_MARKER -> !isPreview && hasMarker
            LinkContextAction.OPEN_BACKGROUND_TAB, LinkContextAction.PREVIEW_PAGE -> !isPreview
            LinkContextAction.OPEN_NEW_TAB_IN_GROUP -> !isPreview && groupsEnabled
            LinkContextAction.OPEN_NORMAL_TAB -> incognito
            LinkContextAction.OPEN_INCOGNITO -> !incognito
            LinkContextAction.OPEN_CURRENT_PREVIEW_TAB -> isPreview
            LinkContextAction.COPY_LINK_TEXT -> hasLinkText
            in LinkContextAction.imageActions -> !isPreview && hasImage
            else -> true
        }
    }

    companion object {
        private val byId = LinkContextAction.entries.associateBy { it.id }

        fun fromPreferences(order: Any?, hidden: Any?): LinkContextLayout {
            val ordered = decode(order)
            return LinkContextLayout(
                order = ordered + LinkContextAction.entries.filterNot { it in ordered },
                hidden = decode(hidden).toSet()
            )
        }

        private fun decode(value: Any?): List<LinkContextAction> =
            (value as? String).orEmpty().split(',').mapNotNull { byId[it.trim()] }.distinct()
    }
}
