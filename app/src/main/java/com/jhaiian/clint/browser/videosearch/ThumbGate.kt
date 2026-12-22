package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.CompletableDeferred

/**
 * Kolejka pobrań miniatur. Miniatury widoczne na ekranie ([Ticket.urgent]) idą zawsze przed pobieranymi na zapas, a te
 * drugie zajmują najwyżej [spare] miejsc, więc nigdy nie wstrzymują widocznych. Jeden serwer dostaje najwyżej [perHost]
 * pobrań naraz. Bez zależności od Androida.
 */
internal class ThumbGate(private val limit: Int, private val perHost: Int, private val spare: Int) {
    class Ticket(val host: String, urgent: Boolean) {
        var urgent = urgent
            internal set
        internal val go = CompletableDeferred<Unit>()
        /** Miejsce zajęte jako pobranie na zapas; późniejsze przyspieszenie tego nie zmienia. */
        internal var asSpare = false
    }

    private val waiting = ArrayList<Ticket>()
    private val running = ArrayList<Ticket>()

    /** Czy pobierają się miniatury potrzebne na ekranie. */
    val busy: Boolean get() = synchronized(this) { waiting.any { it.urgent } || running.any { it.urgent } }

    /** Miniatura pobierana na zapas pojawiła się na ekranie. */
    fun promote(ticket: Ticket) {
        synchronized(this) { ticket.urgent = true }
        pump()
    }

    suspend fun <T> pass(ticket: Ticket, block: suspend () -> T): T {
        synchronized(this) { waiting += ticket }
        try {
            pump()
            ticket.go.await()
            return block()
        } finally {
            synchronized(this) { if (!waiting.remove(ticket)) running.remove(ticket) }
            pump()
        }
    }

    private fun pump() {
        val started = synchronized(this) {
            // Kolejność w obu grupach zostaje taka, w jakiej miniatury się zgłosiły.
            waiting.sortedBy { !it.urgent }.filter { t ->
                val free = running.size < limit && running.count { it.host == t.host } < perHost && (t.urgent || running.count { it.asSpare } < spare)
                if (free) { t.asSpare = !t.urgent; waiting.remove(t); running += t }
                free
            }
        }
        started.forEach { it.go.complete(Unit) }
    }
}
