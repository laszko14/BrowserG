package com.jhaiian.clint.browser.videosearch

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever

/** Klatka z krótkiego filmu, który strona podaje zamiast miniatury. */
internal object VideoFrame {
    fun of(bytes: ByteArray, width: Int): Bitmap? = runCatching {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(Memory(bytes))
            val frame = reader.getFrameAtTime(-1) ?: return@runCatching null
            if (frame.width <= width) frame
            else Bitmap.createScaledBitmap(frame, width, (frame.height * width / frame.width).coerceAtLeast(1), true)
        } finally {
            reader.release()
        }
    }.getOrNull()?.also { it.density = Bitmap.DENSITY_NONE }

    private class Memory(private val bytes: ByteArray) : MediaDataSource() {
        override fun getSize(): Long = bytes.size.toLong()
        override fun close() = Unit
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position < 0 || position >= bytes.size) return -1
            val count = minOf(size, bytes.size - position.toInt())
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }
    }
}
