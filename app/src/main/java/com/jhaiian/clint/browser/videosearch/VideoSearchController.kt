package com.jhaiian.clint.browser.videosearch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.jhaiian.clint.BuildConfig
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.markers.sendPageUrlToMpv
import com.jhaiian.clint.tabs.TAB_GROUP_NAME_MAX_LENGTH
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** Stan ekranu „Szukaj wideo” i jego akcje. Silnik ([VideoSearchEngine]) podpina ekran po utworzeniu ukrytego kontenera kart. */
internal class VideoSearchController(
    private val context: Context,
    val prefs: SharedPreferences,
    val profile: String
) {
    /** Żyje dłużej niż ekran: zapisy i przeliczenia kończą się także po otwarciu filmu. */
    private val scope: CoroutineScope = MainScope()
    /** Ekran, który teraz pokazuje ten stan; null, gdy wyszukiwarka czeka na powrót. */
    private var screen: Screen? = null
    private var engine: VideoSearchEngine? = null

    /** Pole szukania: gotowe etykiety, a za nimi wpisywany właśnie tekst wybranego rodzaju (null: szukanie we wszystkim). */
    var chips by mutableStateOf<List<SearchChip>>(emptyList())
        private set
    var typed by mutableStateOf(TextFieldValue(""))
        private set
    val query: String get() = typed.text
    var kind by mutableStateOf(VideoSearchPrefs.kind(prefs))
        private set
    /** Czy trwa wpisywanie; po wyszukaniu pole pokazuje same etykiety. */
    var editing by mutableStateOf(false)
        private set
    /** Wystarczy film z dowolną z kilku osób. */
    var anyPerson by mutableStateOf(false)
    private var known by mutableStateOf(KnownNames())
    private val form: SearchForm get() {
        val k = kind
        return if (k == null && chips.isEmpty()) SearchForm(SearchMode.ALL, query) else SearchChips.form(SearchChips.plus(chips, SearchChips.of(query, k ?: PartKind.TITLE)), anyPerson)
    }
    var sources by mutableStateOf<List<SearchSource>>(emptyList())
    /** Spisy i karty możliwości stron: z nich wynika, które rodzaje widać i jakie kategorie można wybrać. */
    val options = SiteOptions(prefs)
    var selected by mutableStateOf<Set<String>?>(null)
    var progress by mutableStateOf<Map<String, SourceProgress>>(emptyMap())
    var results by mutableStateOf<List<SearchResult>>(emptyList())
    /** Kolory znaczników filmów z listy; uzupełnia je [KeepFilmMarks]. */
    var marks by mutableStateOf(FilmMarks())
    var searching by mutableStateOf(false)
    var searched by mutableStateOf(false)
    var sort by mutableStateOf(VideoSearchPrefs.defaultSort(prefs))
    var history by mutableStateOf<List<SearchHistoryEntry>>(emptyList())
    var expanded by mutableStateOf<Set<String>>(emptySet())
    /** Kiedy szukano pokazanych wyników, jeśli pochodzą z pamięci ([VideoSearchCache]); null dla właśnie znalezionych. */
    var cachedAt by mutableStateOf<Long?>(null)
        private set
    /** Pozycje z pamięci, których trwające odświeżanie jeszcze nie znalazło. */
    private var stale: Set<String> = emptySet()
    /** Początek bieżącego szukania: z tą datą wyniki trafiają do pamięci. */
    private var startedAt = 0L
    /** Numer szukania: spóźniony odczyt pamięci po nowym szukaniu albo zatrzymaniu nic już nie robi. */
    private var searchId = 0
    private val warmed = HashMap<String, Long>()
    /** Czy po zakończeniu któraś strona ma jeszcze kolejne strony wyników („Załaduj więcej” na końcu listy). */
    var moreAvailable by mutableStateOf(false)
        private set

    /** Ustawienia scalania (zapamiętane w preferencjach) i wiersze listy: grupy albo pojedyncze wyniki. */
    var mergeConfig by mutableStateOf(VideoSearchPrefs.mergeConfig(prefs))
        private set
    var rows by mutableStateOf<List<ResultRow>>(emptyList())
        private set
    /** Przy szukaniu osoby lub tagu: niepotwierdzone oraz wskazujące kogoś innego, poza [rows]. */
    var unsureRows by mutableStateOf<List<ResultRow>>(emptyList())
        private set
    var otherRows by mutableStateOf<List<ResultRow>>(emptyList())
        private set
    /** Rozwinięcie tych sekcji: null, dopóki użytkownik nie zdecyduje sam. */
    var unsureOpen by mutableStateOf<Boolean?>(null)
    var otherOpen by mutableStateOf(false)
    /** Filmy szukanej osoby albo tagu bez szukanych słów w tytule. */
    var noWordsRows by mutableStateOf<List<ResultRow>>(emptyList())
        private set
    var noWordsOpen by mutableStateOf(false)
    /** Filtry gotowej listy (do zamknięcia ekranu) i liczba pozycji przed filtrowaniem. */
    var filter by mutableStateOf(ViewFilter())
        private set
    var totalRows by mutableStateOf(0)
        private set
    /** Otwarte okno nad wynikami. */
    var panel by mutableStateOf(SearchPanel.NONE)
        private set
    private var filtersBefore: FilterState? = null

    /** Wielkość miniatur na liście. */
    var thumbSize by mutableStateOf(ThumbSize.load(prefs))
        private set

    fun changeThumbs(size: ThumbSize) {
        ThumbSize.save(prefs, size)
        thumbSize = size
    }

    fun openFilters() {
        filtersBefore = FilterState(tagChoice, studioFilter, categoryFilter, filter)
        panel = SearchPanel.FILTERS
    }

    /** Pełna lista z okna filtrów; powrót do okna nie zmienia tego, co przywróci „Anuluj”. */
    fun openAllTags(group: TagGroup) {
        tagGroup = group
        panel = SearchPanel.TAGS
    }

    fun backToFilters() { panel = SearchPanel.FILTERS }

    fun openSort() { panel = SearchPanel.SORT }

    fun openSites() { panel = SearchPanel.SITES }

    fun closePanel() {
        panel = SearchPanel.NONE
        filtersBefore = null
    }

    /** „Anuluj”: filtry wracają do stanu sprzed otwarcia okna. */
    fun cancelFilters() {
        val before = filtersBefore
        closePanel()
        if (before == null || before == FilterState(tagChoice, studioFilter, categoryFilter, filter)) return
        filter = before.view
        studioFilter = before.studios
        categoryFilter = before.categories
        chooseTags(before.tags)
    }

    /** Wszystko, co zawęża gotową listę, poza wyborem stron. */
    val activeFilters: List<ActiveFilter> get() = ActiveFilter.of(studioFilter, categoryFilter, tagFilter, wordFilter, tagExcluded, filter, mergeConfig.enabled)

    fun dropFilter(f: ActiveFilter) = when (f) {
        is ActiveFilter.Studio -> toggleStudio(f.name)
        is ActiveFilter.Category -> toggleCategory(f.name)
        is ActiveFilter.Tag -> toggleTag(f.name)
        is ActiveFilter.Word -> toggleWord(f.stored)
        is ActiveFilter.HiddenTag -> excludeTag(f.name)
        else -> applyFilter(ActiveFilter.without(filter, f))
    }

    fun clearFilters() {
        filter = ViewFilter()
        clearTags()
    }

    /** Decyzje „to nie ten sam film”, zapamiętane na stałe. */
    private var notSame: NotSame = NotSame.EMPTY
    /** Wyniki, które użytkownik rozdzielił ze scalonej grupy: do końca tego wyszukiwania nie przyjmują też innych filmów. */
    private var detached: Set<String> = emptySet()
    /** Odciski miniatur (adres miniatury → odcisk) do scalania; liczone w tle, tylko przy włączonym scalaniu. */
    private var hashes: Map<String, ThumbHash> = emptyMap()
    private val hashAttempted = HashSet<String>()
    private var hashJob: Job? = null
    private var hashAgain = false
    /** Wyniki i ustawienia, dla których miniatury są już porównane. */
    private var hashedFor: Pair<List<SearchResult>, MergeConfig>? = null
    private var computing = false
    private var recomputeAgain = false
    private var activeRuns = 0
    /** Całe ostatnie szukanie, razem z etykietami, których wybrana strona nie obsługuje; do pola wraca ono, a szuka [lastInput]. */
    private var shown = ""
    /** Ostatnie zapytanie: tak jak je wpisano, rozłożone na części i sam tekst wysyłany do stron. */
    private var lastInput = ""
    var request by mutableStateOf(SearchRequest.plain(""))
        private set
    private val lastQuery: String get() = request.siteText
    /** Tryb ostatniego szukania; pola na ekranie mogły się już zmienić. */
    val searchedByPerson: Boolean get() = request.mode == SearchMode.PERSON
    /** Ustawienia scalania razem ze słowami bieżącego zapytania. */
    private val activeMerge: MergeConfig get() = mergeConfig.copy(queryWords = ResultMerger.queryWords(request.everything))
    /** Log diagnostyczny ostatniego wyszukiwania (do skopiowania), osobno dla każdej strony. */
    private val log = LinkedHashMap<String, MutableList<String>>()
    private val listener = SearchListener(onProgress = ::onProgress, onBatch = ::onBatch, onFinished = ::runFinished, onLog = ::onLog, onUpdate = ::onUpdate)

    /** Zapisy do plików idą po kolei, żeby starszy nie nadpisał nowszego. */
    private val saver = Dispatchers.IO.limitedParallelism(1)

    /** Uzupełnianie brakujących długości po zakończeniu szukania; nowe szukanie je przerywa. */
    private var filler = durationFiller()
    private var fillJob: Job? = null

    /** Dane ze stron filmów: zapamiętane, właśnie sprawdzane (ile z ilu) i ile pozycji jeszcze na nie czeka. */
    private val filmStore = FilmStore(File(context.filesDir, FilmStore.FILE), File(context.filesDir, FilmStore.OLD_FILE))
    private var filmFiller = FilmFiller(filmStore)
    private var tagJob: Job? = null
    var tagProgress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var tagsLeft by mutableStateOf(0)
        private set
    /** Tagi znalezionych filmów i wybrane z nich; film na liście ma choć jeden z wybranych. */
    var tagCounts by mutableStateOf<List<TagCount>>(emptyList())
        private set
    private var tagChoice by mutableStateOf(TagChoice())
    val tagFilter: List<String> get() = tagChoice.wanted
    /** Filmów z tymi tagami nie ma na liście. */
    val tagExcluded: List<String> get() = tagChoice.excluded
    /** Wybrane słowa z opisu ([WordPick]); liczą się tak jak wybrane tagi, więc wystarczy jeden tag albo jedno słowo. */
    val wordFilter: List<String> get() = tagChoice.words
    /** Opisy filmów z listy, według [keyOf], i opisy pozycji, z których podpowiadane są słowa. */
    private var descriptions: Map<String, DescriptionText> = emptyMap()
    var described by mutableStateOf<List<List<DescriptionText>>>(emptyList())
        private set
    /** Tytuły i opisy każdej potwierdzonej pozycji listy; stąd okno tagów bierze słowa. */
    var wordTexts by mutableStateOf<List<List<DescriptionText>>>(emptyList())
        private set
    /** Tytuły przygotowane przy poprzednim liczeniu listy, żeby nie robić tego od nowa. */
    private var titleTexts: Map<String, DescriptionText> = emptyMap()
    /** Ile pozycji może mieć opis; razem z [described] pokazuje, w ilu filmach słowa są szukane. */
    var describable by mutableStateOf(0)
        private set
    /** Wybrane tagi i słowa, które ma pozycja o danym kluczu; podpis pod tytułem. */
    var matchedTags by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    /** Wszystkie pozycje w kolejności listy, także te poza wybranymi tagami: z nich wybierane są strony filmów do sprawdzenia. */
    private var filmRows: List<ResultRow> = emptyList()
    /** Czy w tym szukaniu próbowano już drugi raz wczytać to, co się nie udało ([readRest]). */
    private var moreChecked = false
    /** Daty, według których stoi teraz lista ([DateOrder]); null: przy następnym liczeniu weź najnowsze. */
    private var placed: DateOrder? = null
    /** Ile pozycji dostało datę po ułożeniu listy i od której pozycji [rows] zaczynają się filmy bez daty (-1: nie ma takich). */
    var datesWaiting by mutableStateOf(0)
        private set
    var undatedFrom by mutableStateOf(-1)
        private set
    /** Przy scalaniu po samej długości w grupie bywają różne filmy, więc liczy się data pokazanego. */
    val dateOfShown: Boolean get() = mergeConfig.enabled && mergeConfig.criterion == MergeCriterion.DURATION
    /** Strony, na których użytkownik przerwał wczytywanie filmów; samo rusza tam dopiero po wejściu na stronę albo w nowym szukaniu. */
    private var stoppedSources: Set<String> = emptySet()
    /** Czy trwające wczytywanie filmów uruchomił przycisk, więc działa też przy wyłączonym ustawieniu. */
    private var readingAsked = false
    /** Wytwórnie pokazanych pozycji i wybrane; z kilku wystarczy dowolna, bo film zwykle ma jedną. */
    var studioCounts by mutableStateOf<List<TagCount>>(emptyList())
        private set
    var studioFilter by mutableStateOf<List<String>>(emptyList())
        private set
    /** Kategorie pokazanych pozycji i wybrane; wystarczy dowolna. */
    var categoryCounts by mutableStateOf<List<TagCount>>(emptyList())
        private set
    var categoryFilter by mutableStateOf<List<String>>(emptyList())
        private set
    /** Pozycje, o których nie wiadomo, czy pasują do wybranych tagów i wytwórni, bo strona ich nie podaje. */
    var untaggedRows by mutableStateOf<List<ResultRow>>(emptyList())
        private set
    var untaggedOpen by mutableStateOf(false)
    /** Ostatnio używana grupa ekranu tagów. */
    var tagGroup by mutableStateOf(TagGroup.TAGS)
    /** Etykiety w chwili otwarcia pola: dopóki są te same, wybór tagu z wyników zawęża gotową listę. */
    private var editedFrom by mutableStateOf<List<SearchChip>?>(null)

    var menuTarget by mutableStateOf<SearchResult?>(null)
    /** Filmy zaznaczone po przytrzymaniu ([FilmPicks]); niepuste oznacza tryb zaznaczania. */
    var picked by mutableStateOf<Map<String, SearchResult>>(emptyMap())
        private set
    /** Lista innych grup kart: filmy, dla których ją otwarto. */
    var groupPicker by mutableStateOf<List<SearchResult>?>(null)
    /** Ostatnio użyta grupa jest pierwsza na liście innych grup. */
    private var lastGroupId: String? = null

    /** Przewinięcie listy; trzymane tutaj, więc zostaje po edycji pola, historii i powrocie z filmu. */
    var listState by mutableStateOf(LazyListState())
        private set
    /** Miejsce odczytane z dysku, do którego lista przewinie się, gdy wiersze będą gotowe. */
    var placeToRestore by mutableStateOf<ListPlace?>(null)
        private set
    /** Strony, których czytanie przerwało otwarcie filmu, i czy trwało wtedy sprawdzanie filmów. */
    private var interrupted: Set<String> = emptySet()
    private var filmsInterrupted = false
    /** Gdzie skończono czytać strony, na czas bez ekranu. */
    private var readPlaces: Map<String, SourceCursor> = emptyMap()

    /** Podpina ekran: przejmuje wyniki zostawione przez poprzedni i kończy to, co przerwało wyjście. */
    fun attach(next: Screen, nextEngine: VideoSearchEngine) {
        screen?.let { detach(it) }
        screen = next
        nextEngine.resumeFrom(readPlaces)
        readPlaces = emptyMap()
        engine = nextEngine
        renewList()
        // Ustawienia mogły się zmienić, gdy ekranu nie było.
        mergeConfig = VideoSearchPrefs.mergeConfig(prefs)
        load()
        // Adresy działów z filmów czytanych wcześniej mają być znane przed pierwszym szukaniem.
        scope.launch(Dispatchers.IO) { filmStore.load() }
        if (!searched) return
        recompute()
        val left = interrupted
        interrupted = emptySet()
        val films = filmsInterrupted
        filmsInterrupted = false
        left.forEach { retry(it) }
        // Po dokończonym szukaniu filmy sprawdza [runFinished].
        if (searching) return
        moreAvailable = nextEngine.hasMore()
        if (films) { fillDurations(); readFilms(auto = !readingAsked) }
    }

    /** Odpina ekran, który znika. Stan zostaje; ukryte karty i praca w tle nie. */
    fun detach(from: Screen) {
        if (screen !== from) return
        screen = null
        menuTarget = null
        groupPicker = null
        options.stop()
        filmsInterrupted = tagJob?.isActive == true || fillJob?.isActive == true
        fillJob?.cancel()
        if (filmsInterrupted) moreChecked = false
        stopTags()
        // Przerwane porównania trzeba będzie powtórzyć.
        if (hashJob?.isActive == true) hashAttempted.retainAll(hashes.keys)
        stopHashes()
        engine?.let { it.cancel(); readPlaces = it.places() }
        engine = null
        if (searching) {
            interrupted = progress.filterValues { it.status == SourceStatus.WAITING || it.status == SourceStatus.LOADING }.keys
            filmsInterrupted = true
            searchId++
            activeRuns = 0
            searching = false
            if (results.isNotEmpty()) save(lastInput, results)
        }
    }

    /** Wołane przy niszczeniu ekranu: stan listy trzyma jego widoki, więc zostaje samo miejsce. */
    fun screenGone(from: Screen) {
        detach(from)
        if (screen == null) renewList()
    }

    private fun renewList() {
        listState = LazyListState(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
    }

    /** Zapisuje miejsce na liście, żeby przetrwało też zamknięcie aplikacji przez system. */
    fun savePlace() {
        if (!searched || placeToRestore != null) return
        val top = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == listState.firstVisibleItemIndex }?.key as? String
        val place = ListPlace(top?.takeIf { it.startsWith("http") }.orEmpty(), listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        scope.launch(saver) { VideoSearchPrefs.savePlace(context, place) }
    }

    fun placeRestored() { placeToRestore = null }

    private fun listToTop() {
        placeToRestore = null
        listState = LazyListState()
    }

    fun togglePick(row: ResultRow) { picked = FilmPicks.toggle(picked, row) }

    fun togglePick(film: SearchResult) { picked = FilmPicks.toggle(picked, film) }

    fun clearPicks() { picked = emptyMap() }

    /** Pozycja listy, w której jest film; null, gdy już jej nie ma. */
    fun rowOf(film: SearchResult): ResultRow? =
        sequenceOf(rows, untaggedRows, unsureRows, noWordsRows, otherRows).flatten().firstOrNull { r -> r.members.any { it.url == film.url } }

    /** Grupy kart do wyboru; bez działającej przeglądarki tylko „nowa grupa”. */
    fun groups(): FilmGroups {
        val g = VideoSearchBridge.tabs?.groups?.invoke() ?: return FilmGroups()
        return g.copy(others = g.others.sortedByDescending { it.id == lastGroupId })
    }

    fun openInNewGroup(films: List<SearchResult>) = openFilms(films, FilmTarget.NewGroup(FilmPicks.groupName(request.form, TAB_GROUP_NAME_MAX_LENGTH)))

    /** Otwiera filmy w tle, a wyszukiwarka zostaje na ekranie. */
    fun openFilms(films: List<SearchResult>, target: FilmTarget) {
        if (films.isEmpty()) return
        val done = VideoSearchBridge.tabs?.open?.invoke(films, target)
        picked = emptyMap()
        if (done == null) {
            // System zamknął przeglądarkę pod spodem: trzeba ją otworzyć, a miejsce na liście i tak zostaje.
            screen?.openFilms(films.map { it.url })
            return
        }
        val group = done.group
        if (group != null) lastGroupId = group.id
        Toast.makeText(context, if (group == null) context.getString(R.string.video_search_opened, done.count)
            else context.getString(R.string.video_search_opened_group, done.count, group.name), Toast.LENGTH_SHORT).show()
    }
    var clearHistoryDialog by mutableStateOf(false)

    fun load() {
        sources = VideoSearchPrefs.sources(prefs)
        selected = SourceSelection.known(VideoSearchPrefs.selectedIds(prefs), enabledIds)
        history = VideoSearchPrefs.history(prefs)
        thumbSize = ThumbSize.load(prefs)
        SiteCatalogs.init(context)
        val listed = sources
        scope.launch {
            options.load(listed)
            readCatalog()
        }
        // Także po powrocie z ustawień, gdzie „Sprawdź stronę” dopisuje nazwy ze spisów.
        scope.launch { known = withContext(Dispatchers.IO) { SearchNames.load(context) } }
        scope.launch {
            // Także po powrocie z ustawień, gdzie decyzje można wyczyścić.
            val saved = withContext(Dispatchers.IO) { VideoSearchPrefs.loadNotSame(context) }
            val changed = saved.size != notSame.size
            notSame = saved
            if (changed) recompute()
        }
        if (!searched && results.isEmpty()) {
            scope.launch {
                val (last, place) = withContext(Dispatchers.IO) { VideoSearchPrefs.loadLast(context) to VideoSearchPrefs.loadPlace(context) }
                if (last != null && results.isEmpty() && !searching) {
                    if (query.isEmpty() && chips.isEmpty()) { fill(SearchForm.parse(last.first)); editing = false } else editing = true
                    rememberQuery(last.first)
                    tagChoice = TagChoices.load(prefs, request.form)
                    placeToRestore = place
                    results = last.second
                    searched = true
                    recompute()
                } else if (!searched) editing = true
            }
        }
    }

    /** Strony, na których wyszukiwanie ruszy: włączone i zaznaczone (brak zaznaczenia = wszystkie włączone). */
    fun chosenSources(): List<SearchSource> {
        val sel = chosenIds
        return sources.filter { it.enabled && (sel == null || it.id in sel) }
    }

    private val enabledIds: Set<String> get() = sources.filter { it.enabled }.mapTo(LinkedHashSet()) { it.id }

    /** Wybrane strony albo null przy „Wszystkich”. Ten sam wybór filtruje gotową listę i decyduje, gdzie ruszy następne szukanie. */
    val chosenIds: Set<String>? get() = SourceSelection.known(selected, enabledIds)

    /** Dotknięcie strony: tylko ona, a ponownie: wszystkie. */
    fun tapSource(id: String) = select(SourceSelection.tap(id, selected, enabledIds))

    /** Wybór z okna stron; komplet stron to „wszystkie”, więc obejmie też dodane później. */
    fun selectSources(ids: Set<String>) = select(SourceSelection.of(ids, enabledIds))

    /** Ile z podanych stron nie było jeszcze przeszukanych dla bieżącego zapytania. */
    fun notSearched(ids: Set<String>): Int = if (!searched) 0 else covered().let { known -> ids.count { it !in known } }

    private fun covered(): Set<String> = progress.keys + results.mapTo(HashSet()) { it.sourceId }

    private fun select(next: Set<String>?) {
        if (next == chosenIds) return
        selected = next
        VideoSearchPrefs.saveSelected(prefs, next)
        selectionChanged()
        if (kind != null && kind !in kinds) kind = PartKind.PERSON.takeIf { it in kinds } ?: PartKind.TITLE
        readCatalog()
        // Wejście na stronę wczytuje od razu wszystkie jej filmy. Gdy trwa szukanie, zrobi to [runFinished].
        val entered = chosenIds ?: return
        stoppedSources = stoppedSources - entered
        if (searched && !searching && engine != null) readFilms(auto = true, wait = ENTER_DELAY_MS)
    }

    private val singleSource: SearchSource? get() = chosenSources().singleOrNull()

    /** Strona, której kategorie i rodzaje są teraz na ekranie; null, gdy wybrano ich więcej. */
    val site: SearchSource? get() = singleSource

    /** Dociąga spis jedynej wybranej strony; [again]: także wtedy, gdy jest świeży. */
    fun readCatalog(again: Boolean = false) { singleSource?.let { options.read(it, engine, again, ::onLog) } }

    private val siteAbilities get() = options.of(chosenSources())

    /** Przyciski rodzajów, które mają sens na wybranych stronach; wybrany zostaje widoczny do końca wpisywania. */
    val kinds: List<PartKind> get() = KindRules.visible(siteAbilities, chips.isNotEmpty()).let { v -> kind.let { k -> if (k == null || k in v || query.isBlank()) v else PartKind.FILTERS.filter { it in v || it == k } } }

    /** Rodzaj, którego na jedynej wybranej stronie jeszcze nie sprawdzono. */
    fun uncheckedKind(k: PartKind): Boolean = singleSource != null && KindRules.unchecked(k, siteAbilities)

    /** Etykieta, z której to szukanie nie korzysta, bo wybrane strony jej nie znają. */
    fun unused(chip: SearchChip): Boolean = if (editing) KindRules.usable(chips, siteAbilities).none { it.key == chip.key } else searched && SearchChips.restore(request.form).none { it.key == chip.key }

    /** Pozycje spisów wybranych stron dla wybranego rodzaju. Bez wpisanego tekstu tylko przy kategorii albo jednej stronie. */
    fun siteHints(): List<TagCount> {
        val section = kind?.section ?: return emptyList()
        val typed = VideoSearchMatcher.normalize(query.trim().trimStart('#', '@', '~'))
        val one = singleSource != null
        if (typed.isEmpty() && !one && kind != PartKind.CATEGORY) return emptyList()
        val used = chips.filter { it.kind == kind }.mapTo(HashSet()) { TagIndex.key(it.name) }
        return KindRules.listed(options.catalogs(chosenSources()), section, typed, used, if (one) Int.MAX_VALUE else MAX_LISTED)
    }

    /** Kategoria jednej strony od razu pokazuje swoje filmy, jeśli nic innego jeszcze nie wybrano; w pozostałych wypadkach dochodzi do pola. */
    fun pickListed(name: String) {
        val k = kind ?: return
        val alone = k == PartKind.CATEGORY && chips.isEmpty() && singleSource != null
        pickHint(SearchChip(k, SearchChips.bare(name)))
        if (alone) search()
    }

    /** Przeglądanie samych kategorii: kolejne strony dochodzą przy przewijaniu. */
    val browsing: Boolean get() = searched && request.mode == SearchMode.CATEGORY && request.form.extra.isBlank()

    /** Ile filmów ma przeglądana kategoria według strony; 0, gdy nie wiadomo. */
    val categorySize: Int get() {
        val source = singleSource ?: return 0
        val name = request.targets.singleOrNull() ?: return 0
        return if (browsing) SiteCatalogs.get(source.id)?.find(SectionKind.CATEGORY, name)?.count ?: 0 else 0
    }

    /** Liczba wierszy przy ostatnim samoczynnym dociągnięciu: gdy nic nie doszło, dalej tylko przyciskiem. */
    private var rowsAtMore = -1

    /**
     * Dociąga następną stronę kategorii, gdy lista się kończy. Przy innej kolejności niż trafność lista ułożyłaby się od nowa
     * pod palcem, a przy filtrach mogłaby wczytywać bez końca, więc wtedy zostaje przycisk.
     */
    fun loadMoreOnScroll() {
        if (!browsing || searching || !moreAvailable || sort != ResultSort.RELEVANCE || activeFilters.isNotEmpty() || rows.size <= rowsAtMore) return
        rowsAtMore = rows.size
        loadMore()
    }

    /** Odświeża widok pod nowy wybór stron; strony wybrane, a nieprzeszukane dla bieżącego zapytania, dociąga od razu. */
    private fun selectionChanged() {
        expanded = emptySet()
        recompute()
        if (!searched || lastQuery.isEmpty() || engine == null) return
        // Inna strona może znać inne z wybranych rodzajów, a wtedy to już inne szukanie.
        if (!editing && usable(SearchForm.parse(shown)).toText() != lastInput) { search(shown, refill = false); return }
        val known = covered()
        val missing = chosenSources().filter { it.id !in known }
        // Od razu na liście postępu: szybkie przełączanie nie może uruchomić tej samej strony drugi raz.
        progress = progress + missing.associate { it.id to SourceProgress() }
        missing.forEach { retry(it.id) }
    }

    /** Wyniki ze stron wybranych chipami (brak wyboru = wszystkie). */
    private fun visible(list: List<SearchResult>): List<SearchResult> {
        val sel = chosenIds ?: return list
        return list.filter { it.sourceId in sel }
    }

    /** Liczba wyników każdej strony (do chipów). */
    fun countsBySource(): Map<String, Int> = results.filter { !it.proof.hidden }.groupingBy { it.sourceId }.eachCount()

    /** Znalezione filmy bez tych, które na pewno nie pasują. */
    val foundCount: Int get() = results.count { !it.proof.hidden }

    /** To samo dla wybranych stron. */
    val shownCount: Int get() = visible(results).count { !it.proof.hidden }

    /** „Wyczyść wyszukiwanie”: zatrzymuje szukanie i wraca do pustego ekranu, bez zapisanych ostatnich wyników. */
    fun clearSearch() {
        if (searching || engine?.running == true) engine?.cancel()
        fillJob?.cancel()
        stopTags()
        searchId++
        val cleared = lastInput
        scope.launch(saver) { VideoSearchCache.remove(context, cleared) }
        activeRuns = 0
        searching = false
        clearField()
        rememberQuery("")
        expanded = emptySet()
        clearLastResults()
        editing = true
    }

    /** To samo szukanie bez etykiet, których wybrane strony nie znają. */
    private fun usable(form: SearchForm): SearchForm {
        if (form.mode == SearchMode.ALL) return form
        val all = SearchChips.restore(form)
        val left = KindRules.usable(all, siteAbilities)
        return if (left.size == all.size) form else SearchChips.form(left, form.any)
    }

    private fun rememberQuery(input: String, whole: String = input) {
        lastInput = input
        shown = whole
        request = SearchRequest(SearchForm.parse(input))
    }

    private fun fill(form: SearchForm) {
        chips = SearchChips.restore(form)
        type(if (form.mode == SearchMode.ALL) form.main else "")
        anyPerson = form.any
        kind = if (form.mode == SearchMode.ALL) null else kind ?: VideoSearchPrefs.kind(prefs) ?: PartKind.PERSON
    }

    private fun type(text: String) { typed = TextFieldValue(text, TextRange(text.length)) }

    /** Pisanie w polu; przecinek zamienia wpisany tekst w etykietę. */
    fun edit(value: TextFieldValue) {
        typed = if (value.text.length <= MAX_TEXT) value else value.text.take(MAX_TEXT).let { TextFieldValue(it, TextRange(it.length)) }
        if (kind != null && SearchChips.closed(query)) commit()
    }

    /** Zamienia wpisany tekst w etykiety wybranego rodzaju. */
    private fun commit() {
        add(SearchChips.of(query, kind ?: return))
        type("")
    }

    private fun add(added: List<SearchChip>) {
        val next = SearchChips.plus(chips, added)
        if (added.any { a -> next.none { it.key == a.key } }) Toast.makeText(context, context.getString(R.string.video_search_chips_limit, SearchForm.MAX_NAMES), Toast.LENGTH_SHORT).show()
        chips = next
    }

    /**
     * Wybór rodzaju: tekst wpisany przy poprzednim staje się etykietą, a wpisany bez rodzaju dostaje nowy. Dotknięcie
     * wybranego, gdy nie ma jeszcze etykiet, wraca do szukania we wszystkim.
     */
    fun chooseKind(next: PartKind) {
        if (next != kind) commit() else if (chips.isNotEmpty()) return
        kind = if (next == kind) null else next
        VideoSearchPrefs.saveKind(prefs, kind)
    }

    fun clearField() {
        type("")
        chips = emptyList()
        anyPerson = false
    }

    /** Otwiera pole do pisania, np. żeby dołożyć coś do gotowego szukania. */
    fun startEditing() {
        if (chips.isNotEmpty() && kind == null) kind = PartKind.PERSON
        editedFrom = chips
        editing = true
    }

    /** „+”: tekst szukany we wszystkim staje się słowami z tytułu, żeby można było coś do niego dołożyć. */
    fun startAdding() {
        if (kind == null) {
            chips = SearchChips.of(query, PartKind.TITLE)
            type("")
            kind = PartKind.TAG.takeIf { it in kinds } ?: PartKind.PERSON
        }
        startEditing()
    }

    /** Tagi albo wytwórnie znalezionych filmów pasujące do wpisywanego tekstu. */
    fun resultHints(): List<TagCount> {
        if (!searched || !editing || chips != editedFrom) return emptyList()
        val (counts, chosen) = when (kind) {
            PartKind.TAG -> tagCounts to tagFilter
            PartKind.STUDIO -> studioCounts to studioFilter
            PartKind.CATEGORY -> categoryCounts to categoryFilter
            PartKind.PERSON, PartKind.TITLE, PartKind.EXCLUDED, null -> return emptyList()
        }
        val text = VideoSearchMatcher.normalize(query)
        val used = chosen.mapTo(HashSet()) { TagIndex.key(it) }
        return counts.asSequence().filter { it.key !in used && text in VideoSearchMatcher.normalize(it.name) }.take(MAX_RESULT_HINTS).toList()
    }

    fun pickResultTag(name: String) {
        val picked = kind
        cancelEditing()
        when (picked) { PartKind.STUDIO -> toggleStudio(name); PartKind.CATEGORY -> toggleCategory(name); else -> toggleTag(name) }
    }

    fun toggleTag(name: String) {
        chooseTags(tagChoice.toggled(name))
    }

    fun excludeTag(name: String) = chooseTags(tagChoice.excluding(name))

    fun chooseTags(names: List<String>) = chooseTags(tagChoice.adding(names))

    fun dropTags(names: List<String>) = chooseTags(tagChoice.dropping(names))

    fun toggleWord(stored: String) = chooseTags(tagChoice.toggledWord(stored))

    /** Słowa z tytułów i opisów, które mają w sobie wpisane litery. */
    suspend fun wordsLike(typed: WordPick): List<TagCount> = wordTexts.let { rows -> withContext(Dispatchers.Default) { WordIndex.find(rows, typed) } }

    private fun chooseTags(choice: TagChoice) {
        tagChoice = choice
        TagChoices.save(prefs, request.form, choice)
        recompute()
        readRest()
    }

    fun toggleStudio(name: String) {
        studioFilter = if (studioFilter.any { StudioNames.same(it, name) }) studioFilter.filterNot { StudioNames.same(it, name) } else studioFilter + name
        recompute()
    }

    fun chooseStudios(names: List<String>) {
        studioFilter = studioFilter + names.filter { n -> studioFilter.none { StudioNames.same(it, n) } }
        recompute()
    }

    fun dropStudios(names: List<String>) {
        studioFilter = studioFilter - names.toSet()
        recompute()
    }

    fun toggleCategory(name: String) {
        val key = TagIndex.key(name)
        categoryFilter = if (categoryFilter.any { TagIndex.key(it) == key }) categoryFilter.filterNot { TagIndex.key(it) == key } else categoryFilter + name
        recompute()
        readRest()
    }

    fun chooseCategories(names: List<String>) {
        categoryFilter = (categoryFilter + names).distinctBy { TagIndex.key(it) }
        recompute()
        readRest()
    }

    fun dropCategories(names: List<String>) {
        val gone = names.mapTo(HashSet()) { TagIndex.key(it) }
        categoryFilter = categoryFilter.filter { TagIndex.key(it) !in gone }
        recompute()
    }

    fun clearTags() {
        studioFilter = emptyList()
        categoryFilter = emptyList()
        chooseTags(TagChoice())
    }

    val canCancelEditing: Boolean get() = editing && searched && lastInput.isNotEmpty()

    /** Wraca do wyników bez zmian w szukaniu. */
    fun cancelEditing() {
        fill(SearchForm.parse(shown))
        editing = false
    }

    fun removeChip(chip: SearchChip) { chips = chips - chip; chipsChanged() }

    fun changeKind(chip: SearchChip, to: PartKind) {
        if (chip.kind == to) return
        chips = SearchChips.change(chips, chip, to)
        chipsChanged()
    }

    /** Etykieta wraca do pola jako tekst. */
    fun editChip(chip: SearchChip) {
        commit()
        chips = chips - chip
        kind = if (chip.kind == PartKind.EXCLUDED) PartKind.TITLE else chip.kind
        type(if (chip.kind != PartKind.EXCLUDED) chip.name else if (' ' in chip.name) "-\"${chip.name}\"" else "-${chip.name}")
        editing = true
    }

    /** Zmiana etykiet przy gotowych wynikach od razu szuka od nowa. */
    private fun chipsChanged() {
        if (editing || !searched) return
        if (SearchRequest(form).isEmpty) startEditing() else search()
    }

    private fun updateNames(change: (KnownNames) -> KnownNames) { known = SearchNames.update(context, change) }

    /** Szuka tego, co jest w polu. */
    fun search() {
        val f = form
        if (SearchRequest(f).isEmpty) return
        commit()
        updateNames { it.plus(f.people, f.tagNames, f.studioNames, f.categoryNames) }
        search(f.toText(), refill = false)
    }

    /** Podpowiedzi nazw wybranego rodzaju; w pustym polu z ostatnich szukań. */
    fun hints(): List<SearchChip> {
        val text = query.trim()
        val k = if (text.startsWith('-')) null else if (text.startsWith('#')) PartKind.TAG else if (text.startsWith('@') && kind != null) PartKind.STUDIO else if (text.startsWith('~') && kind != null) PartKind.CATEGORY else kind
        val saved: (SearchForm) -> List<String> = when (k) {
            PartKind.PERSON -> { f -> f.people }
            PartKind.TAG -> { f -> f.tagNames }
            PartKind.STUDIO -> { f -> f.studioNames }
            PartKind.CATEGORY -> { f -> f.categoryNames }
            PartKind.TITLE, PartKind.EXCLUDED, null -> return emptyList()
        }
        val norm = VideoSearchMatcher.normalize(text)
        val names = if (text.isEmpty()) history.flatMap { saved(SearchForm.parse(it.query)) }
            else if (norm.length < 2) emptyList() else known.startingWith(norm, setOf(k), MAX_HINTS + SearchForm.MAX_NAMES).map { it.second }
        val used = chips.mapTo(HashSet()) { it.key }
        return names.map { SearchChip(k, SearchChips.bare(it)) }.distinctBy { it.key }.filter { it.key !in used }.take(MAX_HINTS)
    }

    fun pickHint(chip: SearchChip) {
        add(listOf(chip))
        type("")
    }

    /** Szuka jeszcze raz tego samego, z pominięciem pamięci wyników. */
    fun refresh() { if (lastInput.isNotEmpty()) search(lastInput, fromCache = false, refill = false) }

    /** W trakcie pisania otwiera połączenia z wybranymi stronami, żeby szukanie nie zaczynało się od ich nawiązywania. */
    fun warmUp() {
        if (searching || !editing || (chips.isEmpty() && query.trim().length < MIN_WARM_LETTERS) || !VideoSearchPrefs.fastFetch(prefs)) return
        val now = System.currentTimeMillis()
        chosenSources().filter { !Cooldowns.active(VideoSearchPrefs.cooldown(prefs, it.id) ?: return@filter true, now) }.take(MAX_WARM).forEach { s ->
            if (now - (warmed[s.id] ?: 0L) < WARM_EVERY_MS) return@forEach
            warmed[s.id] = now
            val uri = android.net.Uri.parse(s.template.substringBefore("{"))
            if (uri.scheme != null && uri.host != null) GeckoFetch.warmUp("${uri.scheme}://${uri.authority}/")
        }
    }

    /** Szuka zapisanego zapytania (np. z historii) i, przy [refill], ustawia pole tak, jak wtedy. [fromCache]: wolno pokazać zapamiętane wyniki. */
    fun search(text: String, fromCache: Boolean = true, refill: Boolean = true) {
        val wantedForm = SearchForm.parse(text)
        if (SearchRequest(wantedForm).isEmpty) return
        val whole = wantedForm.toText()
        val used = usable(wantedForm)
        val q = used.toText()
        val chosen = chosenSources()
        if (chosen.isEmpty()) {
            Toast.makeText(context, R.string.video_search_no_sources, Toast.LENGTH_SHORT).show()
            return
        }
        val engine = engine ?: return
        clearPicks()
        closePanel()
        listToTop()
        interrupted = emptySet()
        if (refill) fill(wantedForm)
        if (q != lastInput) { tagChoice = TagChoices.load(prefs, used); studioFilter = emptyList(); categoryFilter = emptyList() }
        filmFiller = FilmFiller(filmStore)
        moreChecked = false
        stoppedSources = emptySet()
        descriptions = emptyMap()
        described = emptyList()
        wordTexts = emptyList()
        titleTexts = emptyMap()
        placed = null
        describable = 0
        tagCounts = emptyList()
        matchedTags = emptyMap()
        studioCounts = emptyList()
        categoryCounts = emptyList()
        rowsAtMore = -1
        untaggedOpen = false
        editing = false
        unsureOpen = null
        otherOpen = false
        noWordsOpen = false
        VideoSearchPrefs.addHistory(prefs, whole)
        history = VideoSearchPrefs.history(prefs)
        results = emptyList()
        detached = emptySet()
        hashes = emptyMap()
        hashAttempted.clear()
        stopHashes()
        expanded = emptySet()
        rememberQuery(q, whole)
        VideoSearchThumbs.reset()
        progress = chosen.associate { it.id to SourceProgress() }
        log.clear()
        fillJob?.cancel()
        stopTags()
        filler = durationFiller()
        activeRuns = 1
        searching = true
        searched = true
        moreAvailable = false
        cachedAt = null
        stale = emptySet()
        startedAt = System.currentTimeMillis()
        recompute()
        // Przerywa też odczyt spisu; wróci on po szukaniu ([runFinished]).
        engine.reset()
        options.stop()
        val id = ++searchId
        if (!fromCache || !VideoSearchPrefs.useCache(prefs)) { engine.search(request, chosen, listener); return }
        scope.launch {
            val cached = withContext(Dispatchers.IO) { VideoSearchCache.load(context, cacheName(q)) }
            if (id == searchId) searchWith(cached, chosen, engine)
        }
    }

    private fun cacheName(q: String) = VideoSearchCache.fileName(q, listOf(
        VideoSearchPrefs.pages(prefs), VideoSearchPrefs.limit(prefs), VideoSearchPrefs.sensitivity(prefs), VideoSearchPrefs.useSections(prefs)).joinToString("|"))

    /** Rozpoczyna szukanie od zapamiętanych wyników: świeżych nie sprawdza, starsze pokazuje i odświeża. */
    private fun searchWith(cached: CachedSearch?, chosen: List<SearchSource>, engine: VideoSearchEngine) {
        val now = System.currentTimeMillis()
        val age = cached?.let { VideoSearchCache.age(it.at, now) } ?: CacheAge.OLD
        val covered = chosen.filter { cached != null && cached.sources[it.id] == VideoSearchCache.signature(it) }
        val ids = covered.mapTo(HashSet()) { it.id }
        val known = cached?.results.orEmpty().filter { it.sourceId in ids }
        if (cached == null || age == CacheAge.OLD || known.isEmpty()) { engine.search(request, chosen, listener); return }
        // Strony dołożone w czasie odczytu pamięci już się dociągają.
        results = known + results
        cachedAt = cached.at
        if (age == CacheAge.STALE) {
            stale = known.mapTo(HashSet()) { keyOf(it) }
            recompute()
            engine.search(request, chosen, listener)
            return
        }
        startedAt = cached.at
        val counts = known.groupingBy { it.sourceId }.eachCount()
        progress = progress + chosen.associate { s ->
            val pause = VideoSearchPrefs.cooldown(prefs, s.id)?.takeIf { s.id !in ids && Cooldowns.active(it, now) }
            s.id to when {
                s.id in ids -> SourceProgress(SourceStatus.DONE, 1, 1, counts[s.id] ?: 0)
                pause != null -> SourceProgress(SourceStatus.DONE, 0, 1, reason = StopReason.PAUSED, resumeAt = pause.until)
                else -> SourceProgress()
            }
        }
        activeRuns = (activeRuns - 1).coerceAtLeast(0)
        searching = activeRuns > 0
        recompute()
        if (!searching) readFilms(auto = true)
        // Stron, które wtedy nie odpowiedziały albo doszły później, w pamięci nie ma.
        chosen.filter { progress[it.id]?.status == SourceStatus.WAITING }.forEach { retry(it.id) }
    }

    private fun keyOf(r: SearchResult) = r.sourceId + "\n" + PagePatterns.canonical(r.url)

    /** Zapisuje wyniki po zakończonym szukaniu: ostatnie (do pokazania po powrocie) i w pamięci zapytań. */
    private fun save(q: String, list: List<SearchResult>) {
        val done = sources.filter { s -> progress[s.id]?.let { it.status == SourceStatus.DONE && !it.needsAttention } == true }.associate { it.id to VideoSearchCache.signature(it) }
        val entry = CachedSearch(startedAt, done, list.filter { it.sourceId in done })
        val name = if (VideoSearchPrefs.useCache(prefs) && startedAt > 0L) cacheName(q) else null
        scope.launch(saver) {
            VideoSearchPrefs.saveLast(context, q, list)
            if (name != null) VideoSearchCache.save(context, name, entry, System.currentTimeMillis())
        }
    }

    /** Dociąga kolejną stronę wyników ze stron, które jeszcze je mają. */
    fun loadMore() {
        val engine = engine ?: return
        if (searching) return
        activeRuns++
        searching = true
        moreAvailable = false
        if (!engine.loadMore(listener)) {
            activeRuns--
            searching = false
            moreAvailable = engine.hasMore()
        }
    }

    /** Ponawia jedną stronę, która zgłosiła błąd albo nie odpowiedziała; reszta wyników zostaje. */
    fun retry(sourceId: String) {
        val source = sources.firstOrNull { it.id == sourceId } ?: return
        val engine = engine ?: return
        if (lastQuery.isEmpty()) return
        activeRuns++
        searching = true
        moreAvailable = false
        log[sourceId]?.clear()
        engine.retry(request, source, listener)
    }

    /** Strona otwarta przyciskiem „Otwórz stronę”: po powrocie na ten ekran szukamy na niej jeszcze raz. */
    private var openedSourceId: String? = null

    /** Otwiera stronę wyników, która nie zadziałała, żeby użytkownik sam odpowiedział na pytanie o wiek, zgodę lub wyzwanie. */
    fun openSourcePage(id: String) {
        val source = sources.firstOrNull { it.id == id } ?: return
        if (lastQuery.isEmpty()) return
        openedSourceId = id
        VideoSearchPrefs.saveCooldown(prefs, id, null)
        screen?.openPage(source.urlFor(lastQuery, 1))
    }

    /** Powrót na ekran po [openSourcePage]. */
    fun pageClosed() {
        val id = openedSourceId ?: return
        openedSourceId = null
        retry(id)
    }

    private fun onProgress(id: String, state: SourceProgress) { progress = progress + (id to state) }

    private fun onLog(id: String, line: String) {
        val list = log.getOrPut(id) { ArrayList() }
        if (list.size < MAX_LOG_LINES) list += line
    }

    /** Log diagnostyczny do schowka: zapytanie, ustawienia i przebieg każdej strony. */
    fun copyLog() {
        val redactor = VideoSearchLogRedactor(request.secrets, sources.map { it.name to it.template })
        val snapshot = visible(results)
        val cfg = activeMerge
        val det = detached
        val known = hashes
        val apart = notSame
        val built = rows + unsureRows + noWordsRows + otherRows
        // Przebieg od razu, bo w czasie porównywania tytułów może ruszyć następne szukanie z innym zapytaniem.
        val head = logHead(cfg, snapshot, known)
        scope.launch {
            val text = withContext(Dispatchers.Default) {
                val near = ResultMerger.nearMisses(mostRelevant(snapshot), cfg, det, known, apart)
                val groups = if (cfg.enabled) ResultMerger.describeGroups(built) else emptyList()
                redactor.redact(head + if (cfg.enabled) logPairs(near, groups) else "")
            }
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("BrowserG log", text))
            Toast.makeText(context, R.string.video_search_log_copied, Toast.LENGTH_SHORT).show()
        }
    }

    /** Porównanie każdego filmu z każdym jest za ciężkie dla tysięcy wyników: wtedy tylko najtrafniejsze. */
    private fun mostRelevant(list: List<SearchResult>) = if (list.size <= MAX_COMPARED) list else list.sortedByDescending { it.score }.take(MAX_COMPARED)

    private fun logPairs(near: List<String>, groups: List<String>) = buildString {
        append("  groups with different titles: ").append(groups.size).append('\n')
        groups.forEach { append("  ").append(it).append('\n') }
        append("  near misses (wynik<próg dług. miniatura strony | tytuł | tytuł): ").append(near.size).append('\n')
        near.forEach { append("  ").append(it).append('\n') }
    }

    private fun logHead(cfg: MergeConfig, snapshot: List<SearchResult>, known: Map<String, ThumbHash>): String {
        val pages = VideoSearchPrefs.pagesSetting(prefs)
        val limit = VideoSearchPrefs.limitSetting(prefs)
        return buildString {
            append("BrowserG video search log (adresy, nazwy stron i zapytanie ukryte)\n")
            append("app=").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\nquery: {q} (").append(lastQuery.length).append(" znaków) mode=").append(request.mode)
                .append(" names=").append(request.targets.size).append(" any=").append(request.anyTarget).append(" tags=").append(request.tags.size)
                .append(" words=").append(request.words.text.isNotEmpty()).append('\n')
            append("pages=").append(if (pages == VideoSearchPrefs.UNLIMITED) "unlimited" else pages.toString())
                .append(" limit=").append(if (limit == VideoSearchPrefs.UNLIMITED) "unlimited" else limit.toString())
                .append(" parallel=").append(VideoSearchPrefs.parallel(prefs))
                .append(" fast=").append(VideoSearchPrefs.fastAccept(prefs))
                .append(" fetch=").append(VideoSearchPrefs.fastFetch(prefs)).append(" twoPages=").append(VideoSearchPrefs.twoPages(prefs)).append(" cache=").append(VideoSearchPrefs.useCache(prefs))
                .append(" sensitivity=").append(VideoSearchPrefs.sensitivity(prefs)).append('\n')
            log.forEach { (id, lines) ->
                val s = sources.firstOrNull { it.id == id }
                append("\n[").append(s?.name ?: id).append("] ").append(s?.template.orEmpty())
                    .append(" mode=").append(s?.mode ?: "-").append('\n')
                progress[id]?.let { append("status=").append(it.status).append(" reason=").append(it.reason).append(" found=").append(it.found).append('\n') }
                lines.forEach { append("  ").append(it).append('\n') }
            }
            append('\n').append(VideoSearchThumbs.summary()).append('\n')
            append("\n[merge] enabled=").append(cfg.enabled).append(" criterion=").append(cfg.criterion).append(" title=").append(cfg.titleLevel)
                .append(" duration=").append(cfg.durationLevel).append(" results=").append(snapshot.size).append(" rows=").append(rows.size).append(" unsure=").append(unsureRows.size).append(" noWords=").append(noWordsRows.size).append(" other=").append(otherRows.size).append(" hidden=").append(totalRows - rows.size)
                .append(" studios=").append(studioCounts.size).append(" tags=").append(tagCounts.size).append(" thumbHashes=").append(known.size).append(" notSame=").append(notSame.size).append('\n')
            append("dates: known=").append(snapshot.count { it.added != null }).append(" exact=").append(snapshot.count { it.added?.exact == true }).append(" of ").append(snapshot.size)
                .append(" sort=").append(sort).append(" waiting=").append(datesWaiting).append('\n')
            append("descriptions: known=").append(described.size).append(" of ").append(describable).append(" left=").append(tagsLeft)
                .append(" words=").append(wordFilter.size).append(" medianLen=").append(described.map { d -> d.maxOf { it.text.length } }.sorted().let { it.getOrNull(it.size / 2) ?: 0 }).append('\n')
            if (cfg.enabled) {
                missingHashes(snapshot, known).forEach { append("  ").append(it).append('\n') }
            }
        }
    }

    /** Dla każdej strony: ile miniatur nie ma odcisku i dlaczego (np. „http 403”). */
    private fun missingHashes(snapshot: List<SearchResult>, known: Map<String, ThumbHash>): List<String> =
        snapshot.filter { it.thumbUrl !in known }.groupBy { it.sourceName }.map { (name, list) ->
            val reasons = list.groupingBy {
                if (it.thumbUrl.isEmpty()) "no thumbnail" else VideoSearchThumbs.hashError(it.thumbUrl) ?: when {
                    it.thumbUrl !in hashAttempted -> "not needed"
                    hashJob?.isActive == true -> "still comparing"
                    else -> "no hash"
                }
            }.eachCount().entries.sortedByDescending { it.value }
            "no thumb hash $name: " + reasons.take(4).joinToString(", ") { "${it.key} x${it.value}" }
        } + snapshot.filter { VideoSearchThumbs.usedGecko(it.thumbUrl) }.groupBy { it.sourceName }.map { (name, list) -> "thumbs via gecko $name: ${list.size}" }

    val hasLog: Boolean get() = log.isNotEmpty()

    private fun onBatch(batch: List<SearchResult>) {
        // Odświeżanie: film znany z pamięci dostaje nowe dane na swoim miejscu.
        val again = if (stale.isEmpty()) emptyMap() else batch.associateBy { keyOf(it) }.filterKeys { it in stale }
        if (again.isNotEmpty()) stale = stale - again.keys
        val known = results.mapTo(HashSet()) { keyOf(it) }
        val fresh = batch.filter { known.add(keyOf(it)) }
        if (fresh.isEmpty() && again.isEmpty()) return
        results = (if (again.isEmpty()) results else results.map { again[keyOf(it)] ?: it }) + fresh
        recompute()
    }

    /** Uzupełnienia pokazanych już wyników: późniejsze miniatury i długości oraz potwierdzenie osoby przez jej dział. */
    private fun onUpdate(changed: List<SearchResult>) {
        val byKey = changed.associateBy { it.sourceId + "\n" + it.url }
        results = results.map { r -> byKey[r.sourceId + "\n" + r.url]?.let { r.copy(thumbUrl = it.thumbUrl, durationSec = it.durationSec, score = it.score, proof = it.proof, sections = it.sections, hinted = it.hinted, categories = it.categories.ifEmpty { r.categories }) } ?: r }
        recompute()
    }

    private fun runFinished() {
        activeRuns = (activeRuns - 1).coerceAtLeast(0)
        if (activeRuns > 0) return
        searching = false
        moreAvailable = engine?.hasMore() == true
        if (stale.isNotEmpty() || cachedAt != startedAt) {
            // Czego strona już nie podała, znika; po błędzie strony jej zapamiętane filmy zostają.
            val answered = progress.filterValues { it.status == SourceStatus.DONE && !it.needsAttention }.keys
            val gone = stale
            if (gone.isNotEmpty()) results = results.filterNot { it.sourceId in answered && keyOf(it) in gone }
            stale = emptySet()
            cachedAt = null
        }
        recompute()
        save(lastInput, results)
        learnFromResults()
        fillDurations()
        readFilms(auto = true)
        scope.launch {
            // Szukanie kategorii samo mogło odczytać spis.
            options.load(sources)
            readCatalog()
        }
    }

    private fun stopTags() {
        tagJob?.cancel()
        tagJob = null
        tagProgress = null
    }

    /** Przycisk: wczytuje pozostałe filmy z listy, także po przerwaniu albo przy wyłączonym ustawieniu. */
    fun readMoreFilms() {
        stoppedSources = emptySet()
        readFilms(auto = false)
    }

    /** „×” przy wczytywaniu: to, co już odczytano, zostaje na liście. */
    fun stopReading() {
        val job = tagJob ?: return
        val search = searchId
        stoppedSources = stoppedSources + visible(results).map { it.sourceId }
        readingAsked = false
        stopTags()
        scope.launch {
            job.join()
            if (search == searchId) showFilms()
        }
    }

    private suspend fun showFilms() {
        applyFilms(arrange = true)
        save(lastInput, results)
        learnFromResults()
    }

    /** Raz sprawdza jeszcze to, czego nie udało się wczytać za pierwszym razem, np. po zerwanym połączeniu. */
    private fun readRest() {
        // Trwające sprawdzanie po zakończeniu samo tu wróci.
        if (moreChecked || searching || tagJob?.isActive == true || !VideoSearchPrefs.readTags(prefs)) return
        moreChecked = true
        readFilms(auto = false)
    }

    /** Kod strony otwartej dla samej długości też czytamy w całości, żeby nie pobierać jej drugi raz. */
    private fun durationFiller() = DurationFiller(context) { r, html -> FilmFiller.read(filmStore, r, html, descriptionHint(r.sourceId)) }

    /** Opis wskazany przez użytkownika na stronie filmu. */
    private fun descriptionHint(id: String): String = SiteProfileStore.hint(prefs, id)?.optString("desc").orEmpty()

    /** Czy strona filmu może dać brakujące dane: jeszcze jej nie czytaliśmy, a serwis takie dane podaje. */
    private fun useful(): (SearchResult, Set<FilmField>) -> Boolean {
        val now = System.currentTimeMillis()
        val fields = HashMap<String, SiteFields>()
        val filler = filmFiller
        return { r, needs ->
            val missing = filmStore.missing(r, needs)
            !filmStore.known(r, needs) && filler.mayGive(r.sourceId, missing) && fields.getOrPut(r.sourceId) { SiteFieldsStore.get(prefs, r.sourceId) }.let { f -> missing.any { !f.lacks(it, now) } }
        }
    }

    /**
     * Po szukaniu dopisuje filmom dane zapamiętane wcześniej (tagi, osoby, wytwórnię, opis), a potem odczytuje je ze stron wszystkich filmów, bez limitu:
     * najpierw tych, których ocena może się zmienić. [auto]: tylko przy włączonym ustawieniu i po chwili [wait], w której lista się poskłada.
     */
    private fun readFilms(auto: Boolean, wait: Long = FILL_DELAY_MS) {
        stopTags()
        readingAsked = !auto
        val filler = filmFiller
        val lengths = this.filler
        val job = scope.launch(start = CoroutineStart.LAZY) {
            if (auto) delay(wait)
            withContext(Dispatchers.IO) { filmStore.load() }
            applyFilms(arrange = true)
            // Strony otwarte dla długości są potem już znane.
            fillJob?.join()
            applyFilms(arrange = true)
            if (auto && !VideoSearchPrefs.readTags(prefs)) return@launch
            // Lista musi już odpowiadać wybranym stronom.
            while (computing) delay(COMPUTE_CHECK_MS)
            val list = filmRows
            val skip = pausedSources() + filler.refused + stoppedSources
            val asked = request
            val needs = withContext(Dispatchers.Default) { FilmQueue.needsByFilm(list, asked, descriptions = true) }
            val (films, start) = withContext(Dispatchers.Default) {
                val missing = FilmQueue.missing(list, asked, skip, Int.MAX_VALUE, Int.MAX_VALUE, descriptions = true, useful = useful())
                val total = FilmQueue.total(list, skip, descriptions = true)
                missing to ((total - missing.size) to total)
            }
            if (films.isEmpty()) return@launch
            tagProgress = start
            var read = 0
            var shown = System.currentTimeMillis()
            var waiting = false
            val durations = HashMap<String, Int>()
            try {
                coroutineScope {
                    filler.read(films, ::descriptionHint, { needs[it.url].orEmpty() }, onDone = { r, sec ->
                        if (sec != null) durations[r.url] = sec
                        read++
                        // Film, którego strona się nie otworzyła, zostaje do wczytania.
                        if (filmStore.known(r, needs[r.url].orEmpty())) tagProgress = tagProgress?.let { it.first + 1 to it.second }
                        // Lista zmienia się co kilka sekund, a nie po każdym filmie; przy długim wczytywaniu jeszcze rzadziej.
                        if (!waiting && System.currentTimeMillis() - shown > (if (read < FILMS_LONG) FILMS_SHOW_MS else FILMS_SHOW_LONG_MS)) {
                            waiting = true
                            launch { applyFilms(); shown = System.currentTimeMillis(); waiting = false }
                        }
                    }, onLog = ::onLog)
                }
            } finally {
                // Także po przerwaniu: odczytane długości mają zostać.
                if (durations.isNotEmpty()) results = results.map { r -> if (r.durationSec > 0) r else durations[r.url]?.takeIf { it > 0 }?.let { r.copy(durationSec = it) } ?: r }
                withContext(NonCancellable + Dispatchers.IO) { filmStore.save() }
                lengths.learn(durations)
            }
            tagProgress = null
            val seen = withContext(Dispatchers.Default) { films.map { it.sourceId }.distinct().associateWith { filmStore.seen(it) } }
            seen.forEach { (id, s) -> SiteFieldsStore.seen(prefs, id, s.first, s.second) }
            showFilms()
            tagJob = null
            readRest()
        }
        tagJob = job
        job.start()
    }

    /** Dopisuje wynikom zapamiętane dane ze stron filmów i ocenia na nowo te, których jeszcze nie potwierdzono. [arrange]: wolno ułożyć listę według nowych dat, jeśli widać jej początek. */
    private suspend fun applyFilms(arrange: Boolean = false) {
        val snapshot = results
        val asked = request
        val names = asked.targets + asked.tags + asked.studios + asked.categories + tagFilter + tagExcluded + studioFilter + categoryFilter
        val before = descriptions
        val (changed, about) = withContext(Dispatchers.Default) {
            val texts = HashMap<String, DescriptionText>()
            val channels = snapshot.map { it.sourceId }.distinct().associateWith { SiteFieldsStore.get(prefs, it).channels || filmStore.seen(it).second }
            snapshot.mapNotNull { r ->
                val labels = filmStore.labels(r, names, channels[r.sourceId] == true)
                if (labels.about.isNotEmpty()) keyOf(r).let { k -> texts[k] = before[k]?.takeIf { it.text == labels.about } ?: DescriptionText(labels.about) }
                FilmJudge.apply(r, labels, asked).takeIf { it != r }?.let { keyOf(r) to it }
            }.toMap() to texts
        }
        if (asked === request) descriptions = about
        if (changed.isNotEmpty() && asked === request) {
            results = results.map { r ->
                val n = changed[keyOf(r)] ?: return@map r
                val own = r.copy(tags = n.tags, people = n.people, studios = n.studios, categories = n.categories, added = n.added)
                if (r.proof.confirmed) own.copy(score = maxOf(r.score, n.score)) else own.copy(proof = n.proof, score = n.score)
            }
        }
        if (arrange && listState.firstVisibleItemIndex == 0) placed = null
        recompute()
    }

    /** Opis filmu do menu; pusty, gdy strona go nie podaje albo filmu jeszcze nie sprawdzono. */
    suspend fun description(r: SearchResult): String = withContext(Dispatchers.Default) { filmStore.labels(r, emptyList(), false).description }

    private fun pausedSources(): Set<String> {
        val now = System.currentTimeMillis()
        return sources.filter { s -> VideoSearchPrefs.cooldown(prefs, s.id)?.let { Cooldowns.active(it, now) } == true }.mapTo(HashSet()) { it.id }
    }

    /** Osoby, tagi i wytwórnie podane przez strony przy znalezionych filmach: następnym razem będą rozpoznane i podpowiadane. */
    private fun learnFromResults() {
        val list = results
        val asked = request.targets
        scope.launch {
            val (people, tags) = withContext(Dispatchers.Default) { KnownNames.worthKeeping(list.map { it.people }, list.map { it.tags }, if (searchedByPerson) asked else emptyList()) }
            val studios = list.flatMap { it.studios }.distinctBy { StudioNames.key(it) }
            val categories = list.flatMap { it.categories }.distinctBy { TagIndex.key(it) }
            if (people.isNotEmpty() || tags.isNotEmpty() || studios.isNotEmpty() || categories.isNotEmpty()) updateNames { it.plus(people, tags, studios, categories) }
        }
    }

    /** Po szukaniu sprawdza na stronach filmów długości, które mogą rozstrzygnąć o połączeniu; wynik wchodzi na listę jednym odświeżeniem. */
    private fun fillDurations() {
        fillJob?.cancel()
        if (!VideoSearchPrefs.fillDurations(prefs)) return
        val worker = filler
        fillJob = scope.launch {
            // Chwila na odciski miniatur: część par rozstrzygną one same.
            delay(FILL_DELAY_MS)
            withTimeoutOrNull(HASH_WAIT_MS) { hashJob?.join() }
            val snapshot = results
            val cfg = activeMerge
            val det = detached
            val known = hashes
            val apart = notSame
            val wanted = withContext(Dispatchers.Default) { ResultMerger.missingDurations(snapshot, cfg, det, known, apart) }
            if (wanted.isEmpty()) return@launch
            val found = worker.fill(wanted, ::onLog)
            withContext(Dispatchers.IO) { filmStore.save() }
            if (found.isEmpty()) return@launch
            results = results.map { r -> found[r.url]?.takeIf { r.durationSec <= 0 }?.let { r.copy(durationSec = it) } ?: r }
            recompute()
            save(lastInput, results)
        }
    }

    fun stop() {
        searchId++
        engine?.cancel()
        activeRuns = 0
        searching = false
        moreAvailable = engine?.hasMore() == true
        progress = progress.mapValues { (_, v) -> if (v.status == SourceStatus.WAITING || v.status == SourceStatus.LOADING) v.copy(status = SourceStatus.TIMEOUT) else v }
        recompute()
    }

    /**
     * Przelicza wiersze poza głównym wątkiem (scalanie i sortowanie kilkuset wyników). W trakcie wyszukiwania wiersze
     * zostają w kolejności napływu, a nowe wyniki dochodzą na koniec lub do istniejącej grupy; wybrane sortowanie
     * zastosuje się po zakończeniu, żeby lista nie skakała pod palcem.
     */
    private fun recompute() {
        // Jedno przeliczenie naraz: zmiany w trakcie zbierają się w jedno kolejne, więc przy tysiącach wyników praca się nie piętrzy.
        if (computing) { recomputeAgain = true; return }
        computing = true
        scope.launch {
            try {
                do {
                    recomputeAgain = false
                    val snapshot = visible(results)
                    val cfg = activeMerge
                    val det = detached
                    val known = hashes
                    val apart = notSame
                    val mode = sort
                    val live = searching
                    val dates = if (mode.byDate && !live) placed ?: DateOrder.of(snapshot) else null
                    val shownDate = dateOfShown
                    val wanted = filter
                    val asked = request.words
                    val tags = tagFilter
                    val unwanted = tagExcluded
                    val labels = (tagFilter + request.tags).distinctBy { TagIndex.key(it) }
                    val words = wordFilter
                    val studios = studioFilter
                    val categories = categoryFilter
                    val texts = descriptions
                    val knownTitles = titleTexts
                    val wantedRequest = request
                    val closed = filmFiller.refused + pausedSources()
                    val view = withContext(Dispatchers.Default) {
                        fun sorted(list: List<ResultRow>) = if (dates == null) ResultAggregator.sort(list, mode) else ResultAggregator.sort(list, mode) { dates.date(it, shownDate) }
                        val grouped = ResultAggregator.rows(snapshot, cfg, det, known, apart)
                        val titles = HashMap<String, DescriptionText>()
                        fun titleOf(r: SearchResult) = titles.getOrPut(r.title) { knownTitles[r.title] ?: DescriptionText(r.title) }
                        val all = wanted.apply(grouped, asked, cfg.enabled).map { row -> TagIndex.Prepared(row, if (texts.isEmpty()) emptyList() else row.members.mapNotNull { texts[keyOf(it)] }, row.members.map { titleOf(it) }.distinct()) }.let { list ->
                            val out = unwanted.map { TagIndex.Wanted(it) }
                            if (out.isEmpty()) list else list.filter { p -> out.none { p.fits(it) } }
                        }
                        val chosen = tags.map { TagIndex.Wanted(it) }
                        val chosenWords = words.map { WordPick(it) }
                        val any = chosen.isEmpty() && chosenWords.isEmpty()
                        fun byTags(p: TagIndex.Prepared) = any || chosen.any { p.fits(it) } || chosenWords.any { p.fits(it) }
                        val tagged = if (any) all else all.filter { byTags(it) }
                        fun inFilters(row: ResultRow) = StudioIndex.fits(row, studios) && CategoryIndex.fits(row, categories)
                        val fitting = tagged.filter { inFilters(it.row) }
                        val kept = fitting.map { it.row }
                        // Brak danych to nie to samo co inne dane: takie filmy są osobno, a nie znikają.
                        val without = if (any && studios.isEmpty() && categories.isEmpty()) emptyList() else all.filter { p ->
                            val byTags = byTags(p)
                            val byStudio = StudioIndex.fits(p.row, studios)
                            val byCategory = CategoryIndex.fits(p.row, categories)
                            p.row.proof.confirmed && !(byTags && byStudio && byCategory) && (byCategory || !CategoryIndex.known(p.row)) && (byTags || (chosen.isNotEmpty() && !p.hasTags) || (chosenWords.isNotEmpty() && p.descriptions.isEmpty())) && (byStudio || !StudioIndex.known(p.row))
                        }.map { it.row }
                        // Każda sekcja osobno: potwierdzone, niepotwierdzone, bez szukanych słów, ktoś inny. W zwykłym szukaniu jest tylko pierwsza.
                        val matched = if (live || (labels.isEmpty() && words.isEmpty())) emptyMap() else labels.map { TagIndex.Wanted(it) }.let { w ->
                            // Przy słowie z tytułu lub opisu widać, jakie dokładnie słowo pasuje, np. „hamulec” przy „…ham…”.
                            fitting.associate { p -> p.row.key to TagIndex.matched(p, w) + chosenWords.mapNotNull { x -> p.texts.firstNotNullOfOrNull { x.found(it).firstOrNull() } }.distinct() }
                        }
                        // Sortowanie według długości albo strony użytkownik wybrał sam, więc tagi go nie zmieniają.
                        fun part(test: (Proof) -> Boolean) = kept.filter { test(it.proof) }.let { if (live) it else sorted(it) }
                            .let { if (labels.size + words.size > 1 && mode == ResultSort.RELEVANCE && !live) TagIndex.mostFirst(it, matched) else it }
                        View(
                            grouped.count { it.proof.confirmed }, listOf(part { it.confirmed }, part { it == Proof.UNSURE }, part { it == Proof.NO_WORDS }, part { it == Proof.OTHER }),
                            if (live) without else sorted(without),
                            // Podczas szukania liczby i tak zaraz by się zmieniły. Tagi są liczone bez wybranych tagów, żeby można było dołożyć następny.
                            if (live) emptyList() else TagIndex.count(all.filter { it.row.proof.confirmed && inFilters(it.row) }, if (wantedRequest.mode == SearchMode.PERSON) wantedRequest.targets else emptyList()),
                            if (live) emptyList() else StudioIndex.count(tagged.map { it.row }.filter { it.proof.confirmed && CategoryIndex.fits(it, categories) }, if (wantedRequest.mode == SearchMode.STUDIO && !wantedRequest.anyTarget) wantedRequest.targets else emptyList()),
                            if (live) emptyList() else CategoryIndex.count(tagged.map { it.row }.filter { it.proof.confirmed && StudioIndex.fits(it, studios) }, if (wantedRequest.mode == SearchMode.CATEGORY && !wantedRequest.anyTarget) wantedRequest.targets else emptyList()),
                            if (live) 0 else FilmQueue.missing(all.map { it.row }, wantedRequest, closed, Int.MAX_VALUE, Int.MAX_VALUE, true, useful()).size,
                            matched,
                            all.map { it.row }.let { if (live) it else sorted(it) },
                            if (live) 0 else all.count { it.row.proof.confirmed && inFilters(it.row) },
                            if (live) emptyList() else all.filter { it.descriptions.isNotEmpty() && it.row.proof.confirmed && inFilters(it.row) }.map { it.descriptions },
                            if (live) emptyList() else all.filter { it.row.proof.confirmed && inFilters(it.row) }.map { it.texts },
                            titles
                        )
                    }
                    if (!recomputeAgain || live) {
                        placed = dates
                        datesWaiting = dates?.moved(view.parts[0], shownDate) ?: 0
                        undatedFrom = dates?.undatedFrom(view.parts[0], shownDate) ?: -1
                        rows = view.parts[0]; unsureRows = view.parts[1]; noWordsRows = view.parts[2]; otherRows = view.parts[3]; totalRows = view.total
                        untaggedRows = view.untagged; tagCounts = view.tags; studioCounts = view.studios; categoryCounts = view.categories; tagsLeft = view.left
                        matchedTags = view.matched; filmRows = view.all; describable = view.describable; described = view.described; wordTexts = view.wordTexts; titleTexts = view.titleTexts
                    }
                    // Podczas szukania partie przychodzą jedna po drugiej: wystarczy odświeżyć listę raz na chwilę.
                    if (live && recomputeAgain) delay(LIVE_PAUSE_MS)
                } while (recomputeAgain)
            } finally {
                computing = false
            }
            requestHashes()
        }
    }

    /**
     * Po szukaniu porównuje miniatury, ale tylko tych filmów, w których mogą rozstrzygnąć o połączeniu
     * ([ResultMerger.missingThumbs]). Miniatury na ekranie mają pierwszeństwo, a lista odświeża się raz, po wszystkich.
     */
    private fun requestHashes() {
        if (searching || computing || !mergeConfig.enabled || hashedFor.let { it != null && it.first === results && it.second == mergeConfig }) return
        if (hashJob?.isActive == true) { hashAgain = true; return }
        hashJob = scope.launch {
            do {
                hashAgain = false
                delay(HASH_DELAY_MS)
                val snapshot = results
                val cfg = activeMerge
                hashedFor = snapshot to mergeConfig
                val det = detached
                val apart = notSame
                val before = hashes
                val wanted = withContext(Dispatchers.Default) { ResultMerger.missingThumbs(mostRelevant(snapshot), cfg, det, before, apart).distinctBy { it.thumbUrl } }
                    .filter { it.thumbUrl !in hashAttempted }.take((MAX_HASHES - hashAttempted.size).coerceAtLeast(0))
                wanted.forEach { hashAttempted += it.thumbUrl }
                val found = coroutineScope { wanted.map { r -> async { VideoSearchThumbs.hash(r.thumbUrl, VideoSearchThumbs.refererOf(r.url))?.let { r.thumbUrl to it } } }.awaitAll() }.filterNotNull()
                if (found.isNotEmpty()) { hashes = hashes + found; recompute() }
            } while (hashAgain)
        }
    }

    private fun stopHashes() {
        hashJob?.cancel()
        hashJob = null
        hashAgain = false
        hashedFor = null
    }

    /** „Ułóż”: ustawia listę według dat, które doszły w trakcie przeglądania. */
    fun arrangeDates() {
        placed = null
        recompute()
    }

    fun applySort(mode: ResultSort) {
        sort = mode
        placed = null
        recompute()
    }

    fun applyFilter(value: ViewFilter) {
        filter = value
        recompute()
    }

    fun setMergeEnabled(on: Boolean) {
        VideoSearchPrefs.setMergeEnabled(prefs, on)
        mergeConfig = VideoSearchPrefs.mergeConfig(prefs)
        expanded = emptySet()
        recompute()
    }

    fun setMergeCriterion(criterion: MergeCriterion) {
        prefs.edit().putInt(VideoSearchPrefs.PREF_MERGE_CRITERION, criterion.ordinal).apply()
        mergeConfig = VideoSearchPrefs.mergeConfig(prefs)
        expanded = emptySet()
        recompute()
    }

    private fun remember(value: NotSame) {
        notSame = value
        scope.launch(saver) { VideoSearchPrefs.saveNotSame(context, value) }
    }

    /** Wyjmuje z grupy jeden film ([member]); pozostałe zostają razem, a ta decyzja obowiązuje też w następnych wyszukiwaniach. */
    fun separate(row: ResultRow, member: SearchResult) {
        remember(notSame.separate(member.url, row.members.filter { it !== member }.map { it.url }))
        if (row.sources <= 2) expanded = expanded - row.key
        recompute()
    }

    /** Rozdziela grupę na pojedyncze wyniki i zapamiętuje, że to różne filmy. */
    fun split(row: ResultRow) {
        remember(notSame.separateAll(row.members.map { it.url }))
        detached = detached + row.members.map { it.url }
        expanded = expanded - row.key
        recompute()
    }

    /** Otwiera film i przechodzi do niego. */
    fun open(result: SearchResult) { screen?.openFilm(result.url) }

    fun copy(result: SearchResult) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(context.getString(R.string.link_copy_address), result.url))
        Toast.makeText(context, R.string.link_address_copied, Toast.LENGTH_SHORT).show()
    }

    fun sendToMpv(result: SearchResult) = sendPageUrlToMpv(context, result.url)

    fun deleteHistory(entry: SearchHistoryEntry) {
        VideoSearchPrefs.removeHistory(prefs, entry.query)
        scope.launch(saver) { VideoSearchCache.remove(context, entry.query) }
        history = VideoSearchPrefs.history(prefs)
        // Nazwy z usuniętego wpisu nie mogą wracać w podpowiedziach, chyba że są też w innym.
        val form = SearchForm.parse(entry.query)
        val kept = history.map { SearchForm.parse(it.query) }.flatMapTo(HashSet()) { f -> (f.people + f.tagNames + f.studioNames + f.categoryNames).map { VideoSearchMatcher.normalize(it) } }
        updateNames { names -> names.minus((form.people + form.tagNames + form.studioNames + form.categoryNames).filter { VideoSearchMatcher.normalize(it) !in kept }) }
        if (TagChoices.key(form).let { k -> history.none { TagChoices.key(SearchForm.parse(it.query)) == k } }) TagChoices.save(prefs, form, TagChoice())
    }

    fun clearHistory() {
        updateNames { KnownNames() }
        VideoSearchPrefs.clearHistory(prefs)
        stopTags()
        scope.launch(saver) { VideoSearchCache.clear(context); filmStore.clear(); SectionMemory.clear(); SiteCatalogs.clear(); VideoSearchThumbs.clear() }
        options.clear()
        history = emptyList()
    }

    fun clearLastResults() {
        fillJob?.cancel()
        stopTags()
        scope.launch(saver) { VideoSearchPrefs.clearLast(context) }
        clearPicks()
        listToTop()
        results = emptyList()
        detached = emptySet()
        hashes = emptyMap()
        hashAttempted.clear()
        stopHashes()
        descriptions = emptyMap()
        searched = false
        cachedAt = null
        stale = emptySet()
        tagChoice = TagChoice()
        studioFilter = emptyList()
        categoryFilter = emptyList()
        moreAvailable = false
        progress = emptyMap()
        log.clear()
        recompute()
    }

    fun toggleExpanded(url: String) {
        expanded = if (url in expanded) expanded - url else expanded + url
    }

    /** To, co robi za wyszukiwarkę jej ekran. */
    interface Screen {
        /** Otwiera film w przeglądarce i przechodzi do niego. */
        fun openFilm(url: String)
        fun openFilms(urls: List<String>)
        /** Otwiera stronę wyszukiwania nad tym ekranem. */
        fun openPage(url: String)
    }

    /** Gotowy podział listy: potwierdzone, niepotwierdzone, bez szukanych słów, ktoś inny. */
    private class View(val total: Int, val parts: List<List<ResultRow>>, val untagged: List<ResultRow>, val tags: List<TagCount>, val studios: List<TagCount>, val categories: List<TagCount>, val left: Int,
        val matched: Map<String, List<String>>, val all: List<ResultRow>, val describable: Int, val described: List<List<DescriptionText>>, val wordTexts: List<List<DescriptionText>>, val titleTexts: Map<String, DescriptionText>)

    private companion object {
        const val MAX_RESULT_HINTS = 30
        /** Tyle pozycji ze spisów kilku stron naraz. */
        const val MAX_LISTED = 100
        const val FILMS_SHOW_MS = 6_000L
        /** Od tylu odczytanych filmów lista odświeża się rzadziej, żeby nie zmieniała się ciągle w czasie przeglądania. */
        const val FILMS_LONG = 30
        const val FILMS_SHOW_LONG_MS = 15_000L
        const val ENTER_DELAY_MS = 300L
        const val COMPUTE_CHECK_MS = 50L
        const val MAX_LOG_LINES = 200
        const val MAX_TEXT = 200
        private const val MAX_HINTS = 6
        const val MIN_WARM_LETTERS = 3
        const val MAX_WARM = 8
        const val WARM_EVERY_MS = 30_000L
        const val FILL_DELAY_MS = 2_000L
        const val LIVE_PAUSE_MS = 400L
        const val HASH_DELAY_MS = 500L
        const val HASH_WAIT_MS = 10_000L
        /** Najwyżej tyle miniatur na wyszukiwanie pobieramy do porównań; przy wynikach bez limitu chroni transfer. */
        const val MAX_HASHES = 200
        /** Porównanie każdego filmu z każdym: przy większej liczbie tylko najtrafniejsze. */
        const val MAX_COMPARED = 1500
    }
}
