package com.jhaiian.clint.mediacapture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class MediaCaptureSort { QUALITY, SIZE, NEWEST, OLDEST }

object MediaCaptureSortState {
    var mode by mutableStateOf(MediaCaptureSort.QUALITY)
}

private val HEIGHT_LABEL = Regex("""(\d{3,4})p""")

/** Gdy danych pliku nie udało się odczytać, rozmiar obrazu wynika z podpisu strony, np. „720p”. */
private fun pixels(media: DetectedMedia): Int {
    if (media.width != null && media.height != null) return media.width * media.height
    val height = media.height ?: media.label?.let(HEIGHT_LABEL::matchEntire)?.groupValues?.get(1)?.toIntOrNull() ?: return 0
    return height * height * 16 / 9
}

private val qualityComparator = compareByDescending<DetectedMedia> {
    if (it.kind == MediaKind.VIDEO) pixels(it) else 0
}
    .thenByDescending { if (it.hasAudio == false) 0 else 1 }
    .thenByDescending { it.bandwidthBitsPerSec ?: -1L }
    .thenByDescending { it.sizeBytes ?: it.estimate?.estimatedBytes ?: -1L }

fun sortMediaCapture(items: List<DetectedMedia>, mode: MediaCaptureSort): List<DetectedMedia> {
    if (items.size < 2) return items
    return when (mode) {
        MediaCaptureSort.QUALITY ->
            if (items.first().kind == MediaKind.SUBTITLE) {
                items.sortedBy { it.detectedAtMillis }
            } else {
                items.sortedWith(qualityComparator)
            }
        MediaCaptureSort.SIZE -> items.sortedByDescending { it.sizeBytes ?: it.estimate?.estimatedBytes ?: -1L }
        MediaCaptureSort.NEWEST -> items.sortedByDescending { it.detectedAtMillis }
        MediaCaptureSort.OLDEST -> items.sortedBy { it.detectedAtMillis }
    }
}
