package com.jhaiian.clint.remotevideo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteVideoContractTest {
    private val player = "io.github.laszko14.mpvg"

    private fun accepts(token: String?, name: String = player, uid: List<String> = listOf(player), expected: String = "abc123") =
        RemoteVideoContract.accepts(expected, token, name, uid, listOf(player))

    @Test
    fun acceptsPlayerWithItsToken() = assertTrue(accepts("abc123"))

    @Test
    fun rejectsMissingOrWrongToken() {
        assertFalse(accepts(null))
        assertFalse(accepts(""))
        assertFalse(accepts("abc124"))
        assertFalse(accepts("", expected = ""))
    }

    @Test
    fun rejectsOtherAppsEvenWithToken() {
        assertFalse(accepts("abc123", name = "com.example.other", uid = listOf("com.example.other")))
        // Aplikacja podaje się za MpvG, ale system zna jej prawdziwy pakiet.
        assertFalse(accepts("abc123", uid = listOf("com.example.other")))
    }

    @Test
    fun checksSurfaceSize() {
        assertTrue(RemoteVideoContract.isValidSize(2400, 1080))
        assertFalse(RemoteVideoContract.isValidSize(0, 1080))
        assertFalse(RemoteVideoContract.isValidSize(1080, 9000))
    }
}
