package com.jhaiian.clint.remotevideo

import java.security.MessageDigest

/** Nazwy wspólne z MpvG (`RemoteVideoActivity`). Zmiana wymaga zmiany w obu aplikacjach i w docs/kontrakt-mpvg.md. */
internal object RemoteVideoContract {
    const val PLAYER_ACTIVITY = "app.marlboroadvance.mpvex.ui.player.engine.RemoteVideoActivity"
    const val EXTRA_BROWSER_PACKAGE = "browserg_remote_package"

    /** Jednorazowy klucz: extra intentu i podpowiedź przy łączeniu z sesją. */
    const val KEY_TOKEN = "browserg_remote_token"

    const val COMMAND_SET_SURFACE = "browserg.remote.SET_SURFACE"
    const val COMMAND_CLEAR_SURFACE = "browserg.remote.CLEAR_SURFACE"
    const val KEY_SURFACE = "surface"
    const val KEY_WIDTH = "width"
    const val KEY_HEIGHT = "height"

    private const val MAX_SURFACE_SIDE = 8192

    /** Czy łącząca się aplikacja to odtwarzacz, dla którego powstał [expected]. [uidPackages] podaje system, nie nadawca. */
    fun accepts(expected: String, token: String?, packageName: String, uidPackages: Collection<String>, players: Collection<String>): Boolean =
        token != null && expected.isNotEmpty() && packageName in players && packageName in uidPackages &&
            MessageDigest.isEqual(expected.toByteArray(), token.toByteArray())

    fun isValidSize(width: Int, height: Int): Boolean =
        width in 1..MAX_SURFACE_SIDE && height in 1..MAX_SURFACE_SIDE
}
