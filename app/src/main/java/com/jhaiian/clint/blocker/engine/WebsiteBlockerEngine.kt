package com.jhaiian.clint.blocker.engine

import android.content.Context
import com.jhaiian.clint.browser.logs.BrowserLogs
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

object WebsiteBlockerEngine {
    @Volatile
    private var handle: Long = 0L

    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    var domainCount: Long = 0L
        private set

    private val handleLock = ReentrantReadWriteLock()

    @Synchronized
    fun activate(context: Context): Boolean {
        val file = WebsiteBlockerPaths.engineFile(context)
        if (!file.exists()) {
            deactivateLocked()
            return false
        }
        val newHandle = WebsiteBlockerNative.nativeLoadDatabase(file.absolutePath)
        if (newHandle == 0L) {
            BrowserLogs.problem("blokada stron", "nie wczytała się baza")
            deactivateLocked()
            return false
        }
        handleLock.write {
            val oldHandle = handle
            handle = newHandle
            domainCount = WebsiteBlockerNative.nativeDomainCount(newHandle)
            isActive = true
            if (oldHandle != 0L) {
                WebsiteBlockerNative.nativeUnloadDatabase(oldHandle)
            }
        }
        return true
    }

    @Synchronized
    fun deactivate() {
        deactivateLocked()
    }

    private fun deactivateLocked() {
        handleLock.write {
            if (handle != 0L) {
                WebsiteBlockerNative.nativeUnloadDatabase(handle)
            }
            handle = 0L
            isActive = false
            domainCount = 0L
        }
    }

    fun isBlocked(host: String): Boolean {
        if (host.isBlank()) return false
        return handleLock.read {
            val activeHandle = handle
            activeHandle != 0L && WebsiteBlockerNative.nativeIsBlocked(activeHandle, host)
        }
    }
}
