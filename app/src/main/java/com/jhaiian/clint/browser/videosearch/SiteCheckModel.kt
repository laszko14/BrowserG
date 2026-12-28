package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Strona pokazana na ekranie sprawdzania. [isNew]: jeszcze jej nie ma na liście, dojdzie po znalezieniu wyszukiwarki. */
internal data class CheckTarget(val source: SearchSource, val origin: String, val isNew: Boolean = false)

/** Stan „Sprawdź stronę” w ustawieniach: jedna strona naraz, a przy „Sprawdź wszystkie” kolejka. */
internal class SiteCheckModel(
    private val context: android.content.Context, private val engine: VideoSearchEngine, private val prefs: SharedPreferences,
    private val sources: () -> List<SearchSource>, private val persist: (List<SearchSource>) -> Unit
) {
    private class Proposal(val template: String, val learned: String, val outcome: CheckOutcome)

    var open by mutableStateOf<CheckTarget?>(null)
        private set
    /** Właśnie sprawdzana strona i wyniki na bieżąco. */
    var running by mutableStateOf<String?>(null)
        private set
    var live by mutableStateOf<List<CheckResult>>(emptyList())
        private set
    var word by mutableStateOf("")
    /** Postęp „Sprawdź wszystkie”: która z ilu; null poza nim. */
    var batch by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    /** Zmiana po każdym zapisie, żeby ekran odczytał profile na nowo. */
    var version by mutableStateOf(0)
        private set
    private val proposals = mutableStateMapOf<String, Proposal>()
    private var queue = emptyList<SearchSource>()
    private val logs = LinkedHashMap<String, ArrayList<String>>()
    private val secrets = ArrayList<List<String>>()
    private var checker: SiteChecker? = null

    fun profile(id: String): SiteProfile? = SiteProfileStore.get(prefs, id)
    fun proposal(id: String): String? = proposals[id]?.template
    fun hasLog(id: String?): Boolean = if (id == null) logs.isNotEmpty() else logs[id]?.isNotEmpty() == true

    fun show(source: SearchSource) {
        open = CheckTarget(source, SiteTemplates.origin(source.template).orEmpty())
        word = ""
        if (running == null) live = emptyList()
    }

    /** Nowa strona z samego adresu; false, gdy to nie jest adres. */
    fun add(address: String): Boolean {
        val origin = SiteTemplates.origin(address) ?: return false
        val target = CheckTarget(SearchSource(VideoSearchPrefs.newId(), "", ""), origin, isNew = true)
        open = target
        word = ""
        start(target)
        return true
    }

    fun start(target: CheckTarget? = open) {
        if (target == null) return
        stop()
        run(target) {}
    }

    fun startAll() {
        stop()
        queue = sources().filter { it.enabled }
        logs.clear()
        if (queue.isNotEmpty()) nextInQueue(0)
    }

    private fun nextInQueue(i: Int) {
        val queued = queue.getOrNull(i) ?: run { batch = null; queue = emptyList(); return }
        // W czasie sprawdzania stronę można usunąć albo zmienić jej adres.
        val source = sources().firstOrNull { it.id == queued.id } ?: return nextInQueue(i + 1)
        batch = i + 1 to queue.size
        run(CheckTarget(source, SiteTemplates.origin(source.template).orEmpty())) { nextInQueue(i + 1) }
    }

    fun stop() {
        // Od razu, a nie dopiero gdy przebieg się zwinie: następny mógłby już zapisywać swoje ustawienia.
        checker?.abort()
        checker = null
        engine.cancel()
        running = null
        live = emptyList()
        batch = null
        queue = emptyList()
    }

    /** Zamyka ekran; pojedyncze sprawdzanie się wtedy przerywa, a kolejka działa dalej. */
    fun close() {
        if (batch == null) stop()
        open = null
        version++
    }

    private fun run(target: CheckTarget, then: () -> Unit) {
        val source = target.source
        val lines = ArrayList<String>().also { logs[source.id] = it }
        proposals.remove(source.id)
        running = source.id
        live = CheckStep.entries.map { CheckResult(it) }
        val listener = SearchListener(onProgress = { _, _ -> }, onBatch = {}, onFinished = then, onLog = { _, line -> if (lines.size < MAX_LINES) lines += line })
        val checker = SiteChecker(engine, prefs, source, target.origin, if (batch == null) word else "", listener) { if (running == source.id) live = it }
        this.checker = checker
        secrets += checker.secrets
        engine.check(listener) {
            val outcome = checker.run()
            if (checker.indexed.isNotEmpty()) SearchNames.update(context) { it.plus(checker.indexed[SectionKind.PERSON].orEmpty(), checker.indexed[SectionKind.TAG].orEmpty(), checker.indexed[SectionKind.STUDIO].orEmpty(), checker.indexed[SectionKind.CATEGORY].orEmpty()) }
            finish(target, outcome)
        }
    }

    private fun finish(target: CheckTarget, o: CheckOutcome) {
        val source = target.source
        val saved = SiteProfile(System.currentTimeMillis(), o.results, o.base, o.before)
        when {
            target.isNew && o.template.isEmpty() -> VideoSearchPrefs.forgetSource(prefs, source.id)
            target.isNew -> {
                val made = source.copy(name = o.name, template = o.template)
                persist(sources() + made)
                SiteProfileStore.save(prefs, source.id, saved.copy(before = null))
                open = open?.takeIf { it.source.id == source.id }?.copy(source = made, isNew = false) ?: open
            }
            o.template.isNotEmpty() -> {
                // Zapisany adres nie działa, a znaleziony tak. Wpisał go użytkownik, więc to on decyduje o zmianie.
                SiteProfileStore.restore(prefs, source.id, o.before)
                proposals[source.id] = Proposal(o.template, o.learned, o)
                SiteProfileStore.save(prefs, source.id, saved.copy(before = null))
            }
            else -> SiteProfileStore.save(prefs, source.id, saved.copy(before = o.before.takeIf { it != o.learned }))
        }
        running = null
        if (!target.isNew || o.template.isNotEmpty()) live = emptyList()
        version++
    }

    /** Przyjmuje znaleziony adres razem z tym, czego nauczono się przy nim. */
    fun accept(id: String) {
        val p = proposals.remove(id) ?: return
        val old = sources().firstOrNull { it.id == id } ?: return
        val made = old.copy(template = p.template)
        persist(sources().map { if (it.id == id) made else it })
        SiteProfileStore.restore(prefs, id, p.learned)
        SiteProfileStore.save(prefs, id, SiteProfile(System.currentTimeMillis(), p.outcome.results, p.outcome.base, p.outcome.before, old.template))
        open = open?.copy(source = made)
        version++
    }

    /** Przywraca ustawienia sprzed ostatniego sprawdzenia; jego wynik przestaje wtedy obowiązywać. */
    fun undo(id: String) {
        val p = profile(id) ?: return
        val before = p.before ?: return
        SiteProfileStore.restore(prefs, id, before)
        SiteProfileStore.save(prefs, id, null)
        val source = sources().firstOrNull { it.id == id }
        if (source != null && p.oldTemplate.isNotEmpty()) {
            val made = source.copy(template = p.oldTemplate)
            persist(sources().map { if (it.id == id) made else it })
            open = open?.copy(source = made)
        }
        version++
    }

    fun clearHints(id: String) {
        SiteProfileStore.clearHints(prefs, id)
        version++
    }

    /** Log jednej strony albo wszystkich, bez adresów, nazw stron, użytych słów i nazwisk. */
    fun log(id: String?): String {
        val list = sources() + listOfNotNull(open?.takeIf { it.isNew }?.let { it.source.copy(name = it.origin.substringAfter("://"), template = it.origin + "/?q={q}") })
        val raw = buildString {
            append("BrowserG site check (adresy, nazwy stron i słowa ukryte)\napp=").append(com.jhaiian.clint.BuildConfig.VERSION_NAME).append('\n')
            logs.filterKeys { id == null || it == id }.forEach { (key, lines) ->
                val s = list.firstOrNull { it.id == key }
                append("\n[").append(s?.name.orEmpty()).append("] ").append(s?.template.orEmpty()).append('\n')
                lines.forEach { append("  ").append(it).append('\n') }
            }
        }
        return VideoSearchLogRedactor(secrets.flatten().distinct().sortedByDescending { it.length }, list.map { it.name to it.template }).redact(raw)
    }

    private companion object { const val MAX_LINES = 400 }
}
