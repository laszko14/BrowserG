package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPageTest {
    @Test fun backLeadsThroughTheScreens() {
        assertEquals(listOf(SettingsPage.ADVANCED, SettingsPage.SITE, SettingsPage.SITES, SettingsPage.MAIN), generateSequence(SettingsPage.ADVANCED) { it.up }.toList())
        listOf(SettingsPage.RESULTS, SettingsPage.MERGE, SettingsPage.SPEED).forEach { assertEquals(SettingsPage.MAIN, it.up) }
    }

    @Test fun stepsNeverReachUnlimited() {
        assertEquals(20, NumberSteps.less(30, 10, 30))
        assertEquals(30, NumberSteps.less(35, 10, 30))
        assertEquals(1, NumberSteps.less(10, 10, 30))
        assertEquals(1, NumberSteps.less(1, 1, 1))
        assertEquals(30, NumberSteps.less(VideoSearchPrefs.UNLIMITED, 10, 30))
    }

    @Test fun stepsStopAtTheLimit() {
        assertEquals(10, NumberSteps.more(1, 10, 100))
        assertEquals(40, NumberSteps.more(35, 10, 100))
        assertEquals(100, NumberSteps.more(95, 10, 100))
        assertEquals(3, NumberSteps.more(2, 1, 999))
        assertEquals(VideoSearchPrefs.UNLIMITED, NumberSteps.more(VideoSearchPrefs.UNLIMITED, 10, 100))
    }

    @Test fun summaryGroupsStepsByResult() {
        val s = SiteSummary.of(listOf(CheckResult(CheckStep.ENTRY, CheckStatus.OK), CheckResult(CheckStep.DATE, CheckStatus.NONE), CheckResult(CheckStep.CATEGORY, CheckStatus.PART), CheckResult(CheckStep.TAG, CheckStatus.FAIL), CheckResult(CheckStep.SPEED, CheckStatus.UNCHECKED)))
        assertEquals(SiteSummary(listOf(CheckStep.DATE), listOf(CheckStep.CATEGORY), listOf(CheckStep.TAG), listOf(CheckStep.SPEED)), s)
        assertFalse(s.allGood)
        assertTrue(SiteSummary.of(listOf(CheckResult(CheckStep.ENTRY, CheckStatus.OK))).allGood)
    }
}
