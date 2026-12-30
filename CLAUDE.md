# BrowserG: instrukcje dla Claude

Przeglądarka Android na GeckoView, fork ClintGecko. Rozmowy po polsku. Gałąź robocza: `codex/browserg-claude` (na `main` jest stary kod).
Zasady commitów, zgód, numerowania wersji i buildu APK są w instrukcjach projektu; ten plik opisuje tylko kod.

## Źródło prawdy

- Wersja, SDK i zależności: `app/build.gradle.kts` i `build.gradle.kts`. Workflow czyta `versionName` i `versionCode` przez `sed`, więc nie zmieniaj zapisu tych linii.
- `HANDOFF.md` to stan historyczny (0.9.1). Sekcja 7 (konwencje i pułapki) nadal jest przydatna.
- `CHANGELOG.md` (90 KB): czytaj tylko początek. Nowa wersja = wpis na górze, `# X.Y.Z (versionCode N)`.

## Mapa kodu

Kod: `app/src/main/java/com/jhaiian/clint/`, jeden moduł `:app`.

- `browser/MainActivity.kt`, `MainScreen.kt`, `MainUiState.kt`: ekran przeglądarki. Logika jest w `browser/delegates/` jako funkcje rozszerzające `MainActivity`.
- `browser/webview/ClintWebView.kt`, `ClintGecko.kt`: sesje Gecko i most do stron.
- `browser/webview/TabSwapGuard.kt`: blokada podmiany karty przez reklamę oraz powtórzonych okien (wołana z `ClintWebView`), film z takiego okna wraca do tej samej karty; pasek „Otwórz” i zamykanie nowej karty: `browser/delegates/MainTabSwapDelegate.kt`.
- `browser/QuickPlayFab.kt`: pływający guzik Play z menu po przytrzymaniu (lista multimediów, oznaczanie strony).
- `browser/markers/`: znaczniki filmów, tagi, lista oznaczonych, TestLab.
- `browser/logs/`: okno „Logi” i zapis działania przeglądarki do pliku. Wpisy: `BrowserLogs.kt` (`event`, `error`, `problem`, `Result.logged`), plik i limit: `LogStore.kt`, filtr adresów: `LogLine.kt`, pomiary aplikacji: `LogMonitors.kt` i `StallWatch.kt`, opis raportów awarii: `CrashSummary.kt`, dane silnika: `LogEngine.kt` oraz `logs.js`, `logs_probe.js` i `experiments/diagnostics/` w `assets/clint-ext/` (test: `node tests/logs/verify-logs.cjs`). „Badaj odtwarzacz strony” (skąd strona bierze film, oceny A–H): `player_probe.js` (tło, ocena), `player_probe_page.js` (świat strony), `player_probe_relay.js`, wspólne rozpoznawanie danych `player_kinds.js`, treść wpisów `LogPlayers.kt`; po zmianie: `FIREFOX=/ścieżka node tests/logs/verify-player-probe.cjs`. Nierozpoznany format to nie szyfrowanie. Nie wpisuj tam adresów ani treści komunikatów.
- `browser/adtest/`: „Test reklam i okien” z okna „Logi”. Przebieg i zdarzenia okien: `AdTest.kt` (wołany z `ClintWebView`), wnioski i treść raportu: `AdTestReport.kt`, znane sieci: `AdNetworks.kt`, pasek i wynik: `AdTestUi.kt`. Podgląd strony w `assets/clint-ext/`: `ad_test.js` (tło), `ad_test_page.js` (świat strony, kto otwiera okna), `ad_test_scan.js` (dotknięcia i widoczne reklamy). Po zmianie: `FIREFOX=/ścieżka node tests/ad-test/verify-firefox.cjs` (potrzebny zwykły Firefox w wersji GeckoView). Raport celowo podaje nazwy serwerów, ale nigdy pełnych adresów.
- `browser/videosearch/`: wyszukiwarka wideo. Logika bez Androida (scalanie, paginacja, dopasowanie) ma testy w `app/src/test/`. „Sprawdź stronę”: reguły w `SiteCheck.kt`, przebieg w `SiteCheckRunner.kt`, zapis i „Cofnij” w `SiteProfileStore.kt`. „Dokładny test strony” (log do diagnozy aktorek i tagów): wnioski w `SiteTest.kt`, przebieg w `SiteTestRunner.kt`, skracanie logu w `SiteTestLog.kt`, opis budowy strony w `video_search_probe.js` (test: `verify-probe.cjs`; log nie może zawierać treści strony). Zapamiętane i wykluczone tagi: `TagChoices.kt`. Etykiety w polu (aktorka, tytuł, tag) i ich zapis: `SearchParts.kt`, wygląd pola: `SearchFieldUi.kt`, a ocena filmów: `VideoSearchRequest.kt`. Dane ze strony filmu (tagi, osoby, kategorie, data, długość; bez wytwórni i opisów, usuniętych w 0.9.97): odczyt `FilmInfo.kt` (bez stopki i menu: `PageFrame.kt`), pamięć, kolejka i ponowna ocena `FilmStore.kt`, otwieranie stron filmów i WordPress `FilmFiller.kt`, ile początku strony czytać `PageCut.kt`, tempo czytania `SourcePace.kt`, wiele filmów jednym zapytaniem do WordPressa `WordPressFilms.kt`; zawężanie listy: `VideoSearchTags.kt`, `SearchCategories.kt` i słowa z tytułów `TitleWords.kt`. Data dodania filmu (odczyt, wybór z kilku, kolejność listy): `FilmDates.kt`; tekst daty na kafelku znajduje `dateOf` w `video_search_extract.js`, kolejność losowa: `RandomOrder.kt`; cyfry pól `FilmField` są w pliku pamięci, więc ich nie zmieniaj (2 i 3 są zajęte przez dawne dane). Co strona podaje: `SiteFields.kt`, wybór stron nad wynikami: `SourceSelection.kt`. Miniatury: `VideoSearchThumbs.kt`, kolejka z pierwszeństwem widocznych `ThumbGate.kt`, pamięć na dysku `ThumbDisk.kt`. Ekran wyników: pasek z przyciskami, etykiety filtrów i komunikat `ResultBarsUi.kt`, wiersz filmu `ResultItemUi.kt`, ramka w kolorze znacznika (tylko podgląd) `FilmMarks.kt`, wielkości miniatur `ThumbSize.kt`, włączone filtry `ActiveFilters.kt`; okna od dołu: wspólny szkielet i elementy `SearchSheet.kt`, stan (które okno) `SearchPanels.kt`, filtry `VideoSearchFilterUi.kt`, kolejność i strony `ResultViewSheets.kt`, pełna lista tagów, słów i kategorii `ResultTagsScreen.kt`. Ekran wpisywania: `SearchStartUi.kt`, menu filmu i wybór grupy `FilmSheet.kt`, brak wyników `NoResultsUi.kt`. Ustawienia: przejścia między ekranami, zapis i dodawanie stron `VideoSearchSettingsUi.kt`, lista ekranów i kroki liczb `SettingsPage.kt`, wiersze i okna `SettingsParts.kt`, ekrany ogólne `SettingsPages.kt`, strony `SiteSettingsUi.kt`, próba z własnym tekstem `OwnTestUi.kt`, czyszczenie pamięci `SearchMemory.kt`. Teksty nowego wyglądu: `video_search_look.xml`. Zaznaczanie filmów, grupy kart i miejsce na liście: `FilmTabs.kt`, `VideoSearchPickUi.kt` i `browser/delegates/MainFilmTabsDelegate.kt`; stan czeka na powrót w `VideoSearchKeep`. Praca w tle po szukaniu ustępuje ekranowi: `LightWork.kt`; skracanie kodu stron przed odczytem: `PageSlim.kt`, klatka z filmu podanego zamiast miniatury: `VideoFrame.kt`. Kategorie: osobny rodzaj (`SectionKind.CATEGORY`), nie tagi. Spis strony (nazwy, adresy, liczby) i karta możliwości, czyli które rodzaje strona obsługuje: `SiteCatalog.kt` (bez Androida), odczyt i zapis `SiteCatalogs.kt`, stan na ekranie szukania `SiteOptions.kt`, lista kategorii, licznik i dociąganie przy przewijaniu `CategoryBrowseUi.kt`, okno „Co można szukać” `SiteKindsUi.kt`. Wejście prosto do działu kategorii (`entry`) i łączenie z innymi warunkami (`conditionLists`): `VideoSearchEngine.kt`. Listy nazw działów w `VideoSearchSections.kt` muszą być takie same w `video_search_extract.js`, `video_search_site.js` i `video_search_probe.js` (pilnuje tego `ForeignSectionsTest`).
- `browser/video/`: odtwarzacz na pełnym ekranie. Gesty: `VideoGestures.kt` i `VideoGestureMath.kt`, przyciski z MpvG po lewej: `VideoQuickButtons.kt` (rozmieszczanie: `VideoQuickEditor.kt`, zapis: `VideoQuickLayout.kt`), HUD i mini pasek: `VideoHud.kt` (ustawienia: `VideoHudSettings.kt`). Ambient: `assets/JavaScript/video_ambient.js`, test: `node tests/video-player/verify-ambient.cjs`.
- `remotevideo/`: film ze strony pokazany w MpvG przez sesję Media3 („MpvG (test)”); start w `browser/delegates/MainRemoteVideoDelegate.kt`.
- `streambridge/`: „Odtwórz przez BrowserG”, lokalny serwer HTTP oddający MpvG film pobrany przez przeglądarkę; start w `browser/delegates/MainStreamBridgeDelegate.kt`. Co otwiera Play (podglądy, film na stronie, pozycja startu): `browser/video/PlayRoute.kt`.
- `mediacapture/`: wykrywanie strumieni. Listy HLS i DASH czyta z odpowiedzi strony `assets/clint-ext/manifest_reader.js` (test: `node tests/media-capture/verify-manifest-reader.cjs`), reguły: `CapturedManifest.kt`. Pliki MP4 z odpowiedzi API VK i pomijanie kawałków: `assets/clint-ext/player_files.js` (test: `node tests/media-capture/verify-player-files.cjs`). Po zmianie rozszerzenia podbij jego wersję w `manifest.json`. Przekazanie do MpvG: `browser/delegates/MainMediaCaptureDelegate.kt` i `PlayPlayerPrefs.kt`.
- Most stron do aplikacji (`addJavascriptInterface`): `assets/JavaScript/clint_runtime.js` i `handleCall` w `ClintWebView.kt`. Odpowiedź musi być tekstem, bo Gecko odrzuca `JSONObject` (test: `node tests/page-bridge/verify-bridge.cjs`).
- Karty w tle (ile zostaje wczytanych, usypianie, kontrola wolnej pamięci): `browser/delegates/MainTabMemoryDelegate.kt`, reguły bez Androida: `TabMemoryRules.kt`.
- Skrypty działające na każdej stronie: `media_scanner.js` (cała strona na starcie, potem same zmiany), `bottom_nav_detector.js`, łączenie skryptów w `clint_runtime.js`; test: `node tests/page-scripts/verify-page-scripts.cjs`. W ramkach działają tylko mosty z `FRAME_IFACES`, więc nowy most używany w ramce trzeba tam dopisać.
- `tabs/`, `bookmarks/`, `downloads/`, `backup/`, `profiles/`, `settings/`, `blocker/`: według nazw.
- `app/src/main/assets/JavaScript/`: skrypty stron (`video_markers.js`, `video_search_*.js` (odczyt listy `video_search_extract.js` leży w `assets/clint-ext/`, bo korzysta z niego też rozszerzenie), `random_order.js`, `markers_testlab.js`).
- `native/websiteblocker-cpp/`: bloker w C++ przez JNI.

Pliki powyżej 1000 linii (m.in. `ClintThemeResolver.kt`, `MarkersTestLabController.kt`, `ClintWebView.kt`, `MainActivity.kt`, `SettingsPanes.kt`, `res/values*/strings.xml`): najpierw `grep -n`, potem odczyt potrzebnego zakresu.

Strony testowe odczytu wyników wideo: `tests/video-search/`. Po zmianie `video_search_extract.js` lub `video_search_actions.js` uruchom `node tests/video-search/verify-pages.cjs` (odczyt w trakcie wczytywania: `verify-loading.cjs`, osoby i działy: `verify-sections.cjs`, odczyt bez karty w tle rozszerzenia: `verify-light.cjs`, skrypty „Sprawdź stronę” i „Wskaż na stronie”: `verify-site.cjs`); nowe strony dopisuj w `make-pages.cjs`.

## Pułapki

Te błędy już psuły buildy:

- Nowa ikona Material lub funkcja z innego pakietu wymaga importu. Funkcje z `delegates/` też trzeba importować.
- Nie twórz funkcji `setX(...)` w klasie, która ma właściwość `x` z setterem: ta sama sygnatura JVM. Użyj innej nazwy, np. `changeSort`.
- Przed dodaniem tekstu wyszukaj jego nazwę w `res/values` i `res/values-pl`. Duplikat przerywa build.

Pozostałe:

- Nie zmieniaj nazwy ani pakietu `blocker/engine/WebsiteBlockerNative`: zerwie to JNI.
- Nowe teksty dodawaj po angielsku (`values`) i po polsku (`values-pl`), do osobnego pliku funkcji, np. `video_search.xml`, a nie do `strings.xml`.
- `tests/markers/verify-menu.ps1` wycina fragmenty kodu po nazwach funkcji, więc zmiana nazw w `MainLinkDelegate`, `ClintWebView` lub `VideoMarkerController` go psuje.
- Incognito nie korzysta z magazynu znaczników. Klucze znaczników muszą zostać zgodne z już zapisanymi.
- Nie zapisuj do logów ciasteczek, nagłówków ani adresów z tokenami. Log wyszukiwarki przechodzi przez `VideoSearchLogRedactor`.
- Nowe funkcje umieszczaj w nowych plikach, a w plikach z upstreamu rób małe zmiany, bez formatowania i porządków przy okazji.

## MpvG

Przed zmianą intentu, extras, typu MIME lub listy odtwarzaczy przeczytaj `docs/kontrakt-mpvg.md`. Zmiana kontraktu wymaga zgody Łukasza i zwykle zmiany w MpvG; zaktualizuj ten plik w tym samym commicie.

## Zasady pracy z kodem

- Oddzielaj to, co sprawdzone, od przypuszczeń. Udana kompilacja nie oznacza, że funkcja działa na telefonie.
- Po dwóch takich samych niepowodzeniach bez nowych informacji zmień hipotezę lub metodę, zamiast ponawiać to samo.
- Nie wyłączaj ani nie osłabiaj testów po to, żeby przeszły. Jeśli po teście zmienił się kod, którego dotyczył, uruchom test ponownie.
- Przed użyciem API biblioteki sprawdź jej wersję w projekcie i dokumentację tej wersji. Nie zgaduj sygnatur.
- Nie nadpisuj ani nie cofaj cudzych niezatwierdzonych zmian.

## Sprawdzenie przed commitem

`bash tools/check.sh` kompiluje kod i uruchamia testy JUnit, bez budowania APK. W razie potrzeby doinstalowuje pakiety Android SDK. Pełny log trafia do pliku, a na ekran tylko błędy.

Skrypt nie sprawdza R8, C++ ani działania na telefonie. Napisz wprost, czego nie sprawdzono.
