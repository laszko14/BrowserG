package com.jhaiian.clint.browser.videosearch

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Odcisk miniatury do scalania wyników: dHash ([d], układ jasności sąsiednich pól) i pHash ([p], niskie częstotliwości
 * obrazu). Każdy z osobna myli się częściej, dlatego porównujemy sumę odległości ([distance]). Bez zależności od Androida.
 */
internal data class ThumbHash(val d: Long, val p: Long) {
    /** Suma odległości obu odcisków: 0 = ten sam obraz, ok. 64 = zupełnie inne. */
    fun distance(other: ThumbHash): Int = java.lang.Long.bitCount(d xor other.d) + java.lang.Long.bitCount(p xor other.p)

    companion object {
        /** Do tylu bitów łącznie miniatury uznajemy za ten sam kadr. */
        const val SAME = 20
        /** Do tylu bitów łącznie miniatury są wyraźnie podobne (przycięty kadr, znak wodny). */
        const val SIMILAR = 28

        /** Piksel nie jaśniejszy niż tyle (0..255) może należeć do czarnego pasa. */
        private const val BAR_LEVEL = 28
        /** Taka część pikseli wiersza lub kolumny pasa może być jaśniejsza (szum kompresji przy krawędzi). */
        private const val BAR_NOISE = 0.02f
        /** Obraz o mniejszym odchyleniu jasności jest jednolity (zaślepka, czarna klatka) i nie ma odcisku. */
        private const val MIN_CONTRAST = 4.0
        private const val P_SIZE = 32

        private val cosines = Array(8) { k -> DoubleArray(P_SIZE) { n -> cos(PI * (2 * n + 1) * k / (2 * P_SIZE)) } }

        /** Jasność piksela ARGB, 0..255. */
        fun gray(argb: Int): Int = (((argb shr 16) and 0xFF) * 299 + ((argb shr 8) and 0xFF) * 587 + (argb and 0xFF) * 114) / 1000

        /** Odcisk obrazu [gray] (jasności wiersz po wierszu, [w]×[h]); null, gdy obraz jest za mały albo jednolity. */
        fun of(gray: IntArray, w: Int, h: Int): ThumbHash? {
            require(gray.size >= w * h)
            if (w < 16 || h < 16) return null
            val box = trim(gray, w, h)
            val square = shrink(gray, w, box, P_SIZE, P_SIZE)
            val mean = square.average()
            if (sqrt(square.sumOf { (it - mean) * (it - mean) } / square.size) < MIN_CONTRAST) return null
            val small = shrink(gray, w, box, 9, 8)
            return ThumbHash(ResultMerger.dHash(IntArray(72) { (small[it] * 256).toInt() }), pHash(square))
        }

        /**
         * Obszar bez ciemnych pasów (lewo, góra, prawo, dół; prawo i dół poza obszarem). Gdy zostałaby mniej niż połowa
         * wysokości albo szerokości, to raczej ciemna scena niż pasy i nic nie przycinamy.
         */
        internal fun trim(gray: IntArray, w: Int, h: Int): IntArray {
            val rows = IntArray(h)
            val cols = IntArray(w)
            for (y in 0 until h) for (x in 0 until w) if (gray[y * w + x] > BAR_LEVEL) { rows[y]++; cols[x]++ }
            val top = rows.indexOfFirst { it > w * BAR_NOISE }
            val bottom = rows.indexOfLast { it > w * BAR_NOISE } + 1
            val left = cols.indexOfFirst { it > h * BAR_NOISE }
            val right = cols.indexOfLast { it > h * BAR_NOISE } + 1
            if (top < 0 || left < 0 || (bottom - top) * 2 < h || (right - left) * 2 < w) return intArrayOf(0, 0, w, h)
            return intArrayOf(left, top, right, bottom)
        }

        /** Zmniejszenie obszaru [box] do [ow]×[oh] średnią z pól, więc wynik prawie nie zależy od rozmiaru źródła. */
        private fun shrink(gray: IntArray, w: Int, box: IntArray, ow: Int, oh: Int): DoubleArray {
            val bh = box[3] - box[1]
            val rows = DoubleArray(ow * bh)
            for (y in 0 until bh) average(ow, box[2] - box[0], { gray[(box[1] + y) * w + box[0] + it].toDouble() }) { x, v -> rows[y * ow + x] = v }
            val out = DoubleArray(ow * oh)
            for (x in 0 until ow) average(oh, bh, { rows[it * ow + x] }) { y, v -> out[y * ow + x] = v }
            return out
        }

        private inline fun average(cells: Int, size: Int, value: (Int) -> Double, put: (Int, Double) -> Unit) {
            val step = size.toDouble() / cells
            for (c in 0 until cells) {
                val from = c * step
                val to = from + step
                var sum = 0.0
                var i = from.toInt()
                while (i < size && i < to) {
                    sum += value(i) * (minOf(to, i + 1.0) - maxOf(from, i.toDouble()))
                    i++
                }
                put(c, sum / step)
            }
        }

        /** 8×8 najniższych częstotliwości DCT; bit = powyżej mediany. */
        private fun pHash(square: DoubleArray): Long {
            val half = DoubleArray(8 * P_SIZE)
            for (k in 0 until 8) for (x in 0 until P_SIZE) {
                var s = 0.0
                for (y in 0 until P_SIZE) s += cosines[k][y] * square[y * P_SIZE + x]
                half[k * P_SIZE + x] = s
            }
            val freq = DoubleArray(64)
            for (k in 0 until 8) for (j in 0 until 8) {
                var s = 0.0
                for (x in 0 until P_SIZE) s += cosines[j][x] * half[k * P_SIZE + x]
                freq[k * 8 + j] = s
            }
            val sorted = freq.sortedArray()
            val median = (sorted[31] + sorted[32]) / 2
            var bits = 0L
            for (f in freq) bits = (bits shl 1) or (if (f > median) 1L else 0L)
            return bits
        }
    }
}
