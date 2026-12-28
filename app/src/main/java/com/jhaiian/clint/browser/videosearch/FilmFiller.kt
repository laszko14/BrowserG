package com.jhaiian.clint.browser.videosearch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Otwiera strony filmów (sam HTML, bez obrazków) i zapisuje ich dane. Różne serwisy naraz, a jeden serwis w tempie [SourcePace].
 * To, czego dowiedział się o serwisie ([Source]), zostaje na kolejne partie tego samego szukania.
 * [page] pobiera stronę filmu, [data] odpowiedź interfejsu WordPressa; oba są podmieniane w testach.
 */
internal class FilmFiller(
    private val store: FilmStore,
    private val page: suspend (SearchResult, (Long) -> Unit) -> FetchedBytes = { r, onTime -> LightWork.filmPage(r, onTime) },
    private val data: suspend (String) -> FetchedBytes = { LightWork.data(it, WordPressFilms.MAX_BYTES) },
    private val restMs: Long = REST_MS
) {
    /** Strony, które odmówiły; do końca tego wyszukiwania ich nie pytamy. */
    val refused = HashSet<String>()
    private val sources = ConcurrentHashMap<String, Source>()

    private class Source {
        val pace = SourcePace()
        val cut = PageCut()
        /** Ile stron filmów odczytano i ile z nich podało dane pole. */
        @Volatile var pages = 0
        val fields = ConcurrentHashMap<FilmField, Int>()
        /** Pierwszy film odczytany ze swojej strony: pokazuje, czego brakuje w odpowiedzi WordPressa. */
        var sample: Pair<SearchResult, FilmInfo>? = null
        /** Adres interfejsu WordPressa; null, gdy strona go nie ma albo jego odpowiedź nic nie dała. */
        var wordPress: String? = null
        /** Przerwy z rzędu bez żadnej odpowiedzi pomiędzy: każda jest dłuższa, a po [MAX_RESTS] kończymy. Dopóki filmy dochodzą, przerw może być dowolnie wiele. */
        var rests = 0
        var restedAt = 0L
        var resumeAt = 0L
        /** Czy strona oddała już jakikolwiek film. */
        var answered = false
    }

    private class Task(val film: SearchResult) { var tries = 0 }

    /** Czy otwarcie kolejnego filmu tej strony ma sens dla [needs]: po [SAMPLE] filmach bez żadnego z tych pól już nie. */
    fun mayGive(sourceId: String, needs: Set<FilmField>): Boolean = sources[sourceId].let { s -> s == null || s.pages < SAMPLE || needs.any { (s.fields[it] ?: 0) > 0 } }

    /** [needs]: czego brakuje filmowi. [onDone] dostaje film i jego długość (0: strona jej nie podaje, null: nie odczytano). */
    suspend fun read(films: List<SearchResult>, needs: (SearchResult) -> Set<FilmField>, onDone: (SearchResult, Int?) -> Unit, onLog: (String, String) -> Unit) {
        coroutineScope { films.groupBy { it.sourceId }.values.map { list -> async { readSource(list, needs, onDone, onLog) } }.awaitAll() }
    }

    private suspend fun readSource(list: List<SearchResult>, needs: (SearchResult) -> Set<FilmField>, onDone: (SearchResult, Int?) -> Unit, onLog: (String, String) -> Unit) {
        val id = list[0].sourceId
        val source = sources.getOrPut(id) { Source() }
        val pace = source.pace
        val from = System.nanoTime()
        val notes = LinkedHashMap<String, Int>()
        val times = ArrayList<Long>()
        val queue = ArrayDeque(list.map { Task(it) })
        var bytes = 0L
        var most = 1
        var skipped = 0
        var brokenInRow = 0
        // Serwis, który mimo przerw przestał odpowiadać, zostawiamy; jego filmy dalej czekają na wczytanie.
        var gaveUp = false

        /** Przerwa w czytaniu serwisu; false, gdy było ich już za dużo z rzędu. */
        fun rest(ms: Long): Boolean {
            if (source.rests >= if (source.answered) MAX_RESTS else FIRST_RESTS) return false
            source.restedAt = now()
            source.resumeAt = now() + minOf(ms shl source.rests++, restMs * MAX_REST_TIMES)
            brokenInRow = 0
            notes.merge("rest", 1, Int::plus)
            return true
        }

        suspend fun open(task: Task) {
            val r = task.film
            var duration: Int? = null
            var retry = false
            var lost = false
            var refusal = false
            val began = now()
            val note = try {
                var took = 0L
                val answer = page(r) { times += it; took = it }
                // Odmowa też przychodzi szybko, ale nie znaczy, że serwer nadąża.
                if (answer.code < 500 && answer.code !in REFUSALS) pace.ok(took)
                if (answer.code in BUSY && (began < source.resumeAt || rest(restMs))) {
                    pace.failed()
                    queue.addFirst(task)
                    return
                }
                refusal = answer.code in REFUSALS
                // Strona, która przed chwilą oddawała filmy, odmawia zwykle tylko na chwilę.
                if (refusal && (answer.code in BUSY || !source.answered)) refused += id
                if (answer.code < 500 && !refusal) {
                    brokenInRow = 0
                    if (began >= source.restedAt) source.rests = 0
                }
                if (answer.code !in 200..299) { retry = answer.code >= 500 || refusal; "http ${answer.code}" } else {
                    source.answered = true
                    bytes += answer.bytes.size
                    val (info, root) = LightWork.read {
                        val html = LightWork.text(answer)
                        val info = source.cut.read(html) { FilmReader.read(it, r.title) }
                        save(store, r, info)
                        info to if (source.sample == null) WordPressFilms.root(html, r.url) else null
                    }
                    if (info == null) "other page" else {
                        duration = info.duration
                        source.pages++
                        PageCut.fields(info).forEach { source.fields.merge(it, 1, Int::plus) }
                        if (source.sample == null) { source.sample = r to info; source.wordPress = root }
                        "ok"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                retry = true
                lost = true
                e.message?.take(20) ?: "error"
            }
            if (retry && id !in refused) {
                pace.failed(lost)
                // Pobrania zaczęte przed przerwą zawodzą razem z tym, który ją wywołał.
                if (began < source.restedAt) { queue.addLast(task); return }
                val burst = ++brokenInRow >= MAX_BROKEN || source.rests > 0
                if (burst && !rest(restMs / 2) && !gaveUp) {
                    gaveUp = true
                    notes["gave up"] = 1
                    if (refusal) refused += id
                }
                if (++task.tries < if (source.restedAt > 0) MAX_TRIES else 2) { notes.merge("retry", 1, Int::plus); queue.addLast(task); return }
            }
            notes.merge(note, 1, Int::plus)
            onDone(r, duration)
        }

        if (source.sample == null && queue.size >= MIN_BATCH) open(queue.removeFirst())
        if (source.wordPress != null && queue.size >= MIN_ASKED && id !in refused) {
            val got = askWordPress(source, queue.map { it.film }, needs) { onDone(it, null) }
            queue.removeAll { it.film.url in got }
            notes["wp"] = got.size
        }
        coroutineScope {
            val finished = Channel<Unit>(Channel.UNLIMITED)
            var running = 0
            while (true) {
                while (finished.tryReceive().isSuccess) running--
                // Czekamy na zegar, a nie na pobrania w toku: one i tak dopiszą się do kolejki.
                if (queue.isNotEmpty() && !gaveUp && id !in refused && now() < source.resumeAt) { delay(source.resumeAt - now()); continue }
                val task = if (id !in refused && !gaveUp && running < pace.parallel) queue.removeFirstOrNull() else null
                if (task != null) {
                    if (!mayGive(id, store.missing(task.film, needs(task.film)))) { skipped++; continue }
                    running++
                    most = maxOf(most, running)
                    launch { try { open(task) } finally { finished.trySend(Unit) } }
                    delay(Random.nextLong(pace.gapMs, pace.gapMs * 3 / 2))
                } else if (running == 0) break
                else { finished.receive(); running-- }
            }
        }
        fun count(f: FilmField) = source.fields[f] ?: 0
        onLog(id, "video pages: " + notes.entries.joinToString(", ") { "${it.key} x${it.value}" } + " tags=${count(FilmField.TAGS)} categories=${count(FilmField.CATEGORIES)} people=${count(FilmField.PEOPLE)} dates=${count(FilmField.DATE)}" +
            " skipped=$skipped parallel=$most ceiling=${pace.ceiling} kB=${bytes / 1024} cut=${source.cut.limit ?: 0} medianMs=${times.sorted().getOrNull(times.size / 2) ?: 0} totalMs=${(System.nanoTime() - from) / 1_000_000}")
    }

    /**
     * Pyta WordPressa o wszystkie [films] po kilkadziesiąt naraz i zapamiętuje te, którym jego odpowiedź daje wszystko, czego brakuje.
     * Pierwsze zapytanie idzie samo, a gdy się uda, następne po [WordPressFilms.PARALLEL] naraz. Zwraca adresy filmów, których nie trzeba już otwierać.
     */
    private suspend fun askWordPress(source: Source, films: List<SearchResult>, needs: (SearchResult) -> Set<FilmField>, onDone: (SearchResult) -> Unit): Set<String> {
        val done = HashSet<String>()
        val batches = WordPressFilms.batches(films)
        suspend fun ask(part: List<SearchResult>) {
            val got = askBatch(source, part, needs)
            if (got == null) source.wordPress = null else { got.forEach { done += it.url; onDone(it) } }
        }
        batches.firstOrNull()?.let { ask(it) }
        val gate = Semaphore(WordPressFilms.PARALLEL)
        coroutineScope { batches.drop(1).forEach { part -> launch { gate.withPermit { if (source.wordPress != null) ask(part) } } } }
        return done
    }

    /** Filmy z [part], o których już wszystko wiadomo; null, gdy dalsze pytanie nie ma sensu. */
    private suspend fun askBatch(source: Source, part: List<SearchResult>, needs: (SearchResult) -> Set<FilmField>): List<SearchResult>? {
        val root = source.wordPress ?: return null
        val (sample, known) = source.sample ?: return null
        val asked = part + sample
        val infos = try {
            val address = WordPressFilms.address(root, asked.map { WordPressFilms.slug(it.url) }.filter { it.isNotEmpty() })
            // Jedno chwilowe potknięcie nie może skazać tysięcy filmów na otwieranie po kolei.
            val first = try { data(address).takeUnless { it.code in BUSY || it.code >= 500 } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            val answer = first ?: run { delay(restMs / 4); data(address) }
            if (answer.code !in 200..299) return null
            LightWork.read {
                val byUrl = WordPressFilms.parse(String(answer.bytes, Charsets.UTF_8)).associateBy { PagePatterns.canonical(it.link) }
                asked.mapNotNull { r -> byUrl[PagePatterns.canonical(r.url)]?.let { r to WordPressFilms.info(it, r.title) } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return null
        }
        val there = infos.flatMapTo(HashSet()) { PageCut.fields(it.second) }
        // Pole jest pełne, gdy odpowiedź je podaje albo nie ma go też na stronie filmu.
        val onPage = PageCut.fields(known)
        val sure = FilmField.entries.filterTo(HashSet()) { it in there || it !in onPage }
        return infos.mapNotNull { (r, info) ->
            if (r.url == sample.url) return@mapNotNull null
            val missing = store.missing(r, needs(r))
            val added = info.added
            when {
                // Resztę danych ze strony filmu już mamy, więc dochodzi sama data.
                missing == setOf(FilmField.DATE) && added != null -> store.putDate(r.sourceId, r.url, added)
                missing.all { it in sure } -> store.put(r.sourceId, r.url, info, lacks = FilmField.entries.toSet() - sure)
                else -> return@mapNotNull null
            }
            r
        }.takeIf { it.isNotEmpty() }
    }

    companion object {
        /** Zapamiętuje dane [info] ze strony filmu [r], także ich brak (null: strona była o czymś innym). */
        fun save(store: FilmStore, r: SearchResult, info: FilmInfo?) {
            val host = host(r.url)
            store.put(r.sourceId, r.url, info ?: FilmInfo())
            store.putSections(r.sourceId, info?.sections.orEmpty().mapNotNull { a ->
                val url = runCatching { java.net.URI(r.url).resolve(a.url.replace(" ", "%20")).toString() }.getOrNull()
                // Dział innej domeny należy do innej strony.
                url?.takeIf { it.startsWith("http") && host(it) == host }?.let { a.copy(url = it) }
            })
        }

        private fun host(url: String) = url.substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("www.")

        private const val SAMPLE = 6
        /** Od tylu filmów opłaca się otworzyć pierwszy osobno, żeby sprawdzić, czy to WordPress. */
        private const val MIN_BATCH = 4
        private const val MIN_ASKED = 2
        /** Po tylu błędach z rzędu robimy przerwę, bo serwer pewnie ogranicza liczbę pobrań. */
        const val MAX_BROKEN = 4
        /** Tyle przerw z rzędu bez żadnej odpowiedzi oznacza, że serwis nie działa; każda następna trwa dwa razy dłużej. */
        const val MAX_RESTS = 5
        /** To samo dla serwisu, który nie oddał jeszcze żadnego filmu. */
        const val FIRST_RESTS = 2
        /** Najdłuższa przerwa, w wielokrotnościach pierwszej. */
        private const val MAX_REST_TIMES = 6L
        /** Tyle razy otwieramy film serwisu, który robi przerwy, bo błąd może nie być winą filmu; bez przerw dwa razy. */
        private const val MAX_TRIES = MAX_RESTS + 1
        private const val REST_MS = 10_000L
        private val BUSY = setOf(429, 503)
        private fun now() = System.nanoTime() / 1_000_000
        private val REFUSALS = setOf(401, 403, 429, 503)
    }
}
