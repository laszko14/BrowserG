package com.jhaiian.clint.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerEdgeTest {
    private fun portrait(x: Float) = drawerOpeningSide(x, 0f, 400f, 400f, 20f)
    // Poziomo: aparat po lewej (50), przyciski systemowe po prawej (48).
    private fun landscape(x: Float) = drawerOpeningSide(x, 50f, 852f, 900f, 40f)

    @Test
    fun portraitKeepsNarrowEdges() = assertEquals(
        listOf(DrawerSide.LEFT, DrawerSide.NONE, DrawerSide.NONE, DrawerSide.RIGHT),
        listOf(19f, 20f, 379f, 380f).map(::portrait)
    )

    @Test
    fun landscapeStartsInTheStripAndBesideIt() = assertEquals(
        listOf(DrawerSide.LEFT, DrawerSide.LEFT, DrawerSide.NONE, DrawerSide.NONE, DrawerSide.RIGHT, DrawerSide.RIGHT),
        listOf(0f, 89f, 90f, 811f, 812f, 899f).map(::landscape)
    )

    @Test
    fun outsideTheWindowNothingOpens() = assertEquals(
        listOf(DrawerSide.NONE, DrawerSide.NONE), listOf(-1f, 900f).map(::landscape)
    )
}
