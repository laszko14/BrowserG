package com.jhaiian.clint.browser.videosearch

/**
 * Losowa kolejność listy. Miejsce filmu wynika z jego adresu i numeru losowania, więc ta sama lista nie miesza się od nowa, gdy dochodzą
 * tagi albo filtry, a nowe losowanie to po prostu inny numer. Bez zależności od Androida.
 */
internal object RandomOrder {
    fun sort(rows: List<ResultRow>, seed: Long): List<ResultRow> = rows.map { place(it.key, seed) to it }.sortedBy { it.first }.map { it.second }

    /** Mieszanie bitów z generatora SplitMix64: podobne adresy dają zupełnie różne miejsca. */
    private fun place(key: String, seed: Long): Long {
        var z = seed
        for (ch in key) z = (z xor ch.code.toLong()) * 1099511628211L
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }
}
