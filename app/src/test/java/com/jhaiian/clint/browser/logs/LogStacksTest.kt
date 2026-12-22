package com.jhaiian.clint.browser.logs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LogStacksTest {
    private fun frame(type: String, method: String, line: Int = 1) = StackTraceElement(type, method, "F.kt", line)

    @Test
    fun bladNieMaTresciKomunikatu() {
        val error = IllegalStateException("https://tajne.pl", IOException("token=1"))
        error.stackTrace = arrayOf(frame("java.util.ArrayList", "get"))
        error.cause!!.stackTrace = arrayOf(frame("okio.Buffer", "read"), frame("com.jhaiian.clint.tabs.TabSessionManager", "save", 83))
        val text = LogStacks.describe(error)
        assertEquals("IllegalStateException < IOException w Buffer.read < TabSessionManager.save:83", text)
        assertFalse("tajne" in text)
    }

    @Test
    fun najczestszeMiejsceZacieciaZProbek() {
        val write = arrayOf(frame("android.database.sqlite.SQLiteConnection", "nativeExecute"), frame("com.jhaiian.clint.tabs.TabSessionManager", "save", 83))
        val other = arrayOf(frame("android.view.Choreographer", "doFrame"))
        assertEquals("SQLiteConnection.nativeExecute < TabSessionManager.save:83" to 2, LogStacks.commonPlace(listOf(write, other, write)))
        assertNull(LogStacks.commonPlace(emptyList()))
    }

    @Test
    fun powtorzenieBleduLiczySieRazem() {
        val counter = ErrorCounter(limit = 2)
        assertTrue(counter.first("a"))
        assertFalse(counter.first("a"))
        assertFalse(counter.first("a"))
        assertEquals(listOf("a" to 2), counter.drain())
        assertTrue(counter.drain().isEmpty())
    }
}
