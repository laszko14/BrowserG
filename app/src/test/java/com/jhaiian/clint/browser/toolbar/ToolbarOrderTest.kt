package com.jhaiian.clint.browser.toolbar

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolbarOrderTest {
    private fun complete(ids: String) = completeToolbarOrder(ids.split(",").mapNotNull { ToolbarButton.fromId(it) }).joinToString(",") { it.id }

    @Test
    fun emptyOrderIsTheDefault() = assertEquals(ToolbarButton.entries.toList(), completeToolbarOrder(emptyList()))

    @Test
    fun oldOrderKeepsWhatThePanelShowed() = assertEquals(
        "new_tab,media_capture,menu,close_tab,back,reload,tab_count,extensions,profile",
        complete("menu,close_tab,back,media_capture,reload,tab_count,extensions,profile")
    )

    @Test
    fun orderFromBeforeBackAndReloadGetsThemAfterMedia() = assertEquals(
        "new_tab,media_capture,back,reload,extensions,profile,tab_count,close_tab,menu",
        complete("extensions,media_capture,tab_count,menu")
    )

    @Test
    fun newOrderIsNotChanged() {
        val saved = "menu,media_capture,close_tab,back,reload,new_tab,tab_count,extensions,profile"
        assertEquals(saved, complete(saved))
    }
}
