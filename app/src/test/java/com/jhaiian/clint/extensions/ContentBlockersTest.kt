package com.jhaiian.clint.extensions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentBlockersTest {
    private val blocking = listOf("tabs", "webNavigation", "webRequest", "webRequestBlocking")

    @Test fun adBlockerHandlesPopups() {
        assertTrue(ContentBlockers.handlesPopups("uBlock0@raymondhill.net", blocking))
        assertTrue(ContentBlockers.handlesPopups("adguardadblocker@adguard.com", blocking))
    }

    /** Te dodatki mają te same uprawnienia co bloker, ale nie zamykają okien z reklamami. */
    @Test fun otherExtensionsDoNotHandlePopups() {
        val others = listOf(
            "{aecec67f-0d10-4fa7-b7c7-609a2db280cf}", // Violentmonkey
            "firefox@tampermonkey.net",
            "{446900e4-71c2-419f-a6a7-df9c091e268b}", // Bitwarden
            "{73a6fe31-595d-460b-a920-fcc0f8843232}" // NoScript
        )
        for (id in others) assertFalse(id, ContentBlockers.handlesPopups(id, blocking))
    }

    @Test fun blockerWithoutPermissionDoesNotHandlePopups() {
        assertFalse(ContentBlockers.handlesPopups("uBlock0@raymondhill.net", listOf("tabs", "webRequest")))
    }
}
