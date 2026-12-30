# BrowserG: instrukcje dla Claude

Przeglądarka Android na GeckoView, fork ClintGecko. Rozmowy po polsku. Gałąź robocza: `codex/browserg-claude` (na `main` jest stary kod). Wątek startuje na własnej gałęzi `claude/...` z tego samego miejsca; po zgodzie wypchnij przez `git push origin HEAD:codex/browserg-claude`.
Zasady zgód, commitów, wersji i buildu APK są w ustawieniach projektu; ten plik opisuje kod.

## Gdzie szukać

- Kod: `app/src/main/java/com/jhaiian/clint/` (skrót J), jeden moduł `:app`.
- Który plik za co odpowiada: `docs/mapa-kodu.md`. Znajdź funkcję przez `grep -n` i czytaj tylko jej punkt, nie cały plik. Nowe pliki dopisuj tam, nie tutaj.
- Wersja, SDK i zależności: `app/build.gradle.kts` i `build.gradle.kts`.
- `CHANGELOG.md`: czytaj tylko początek. Nowa wersja = wpis na górze, `# X.Y.Z (versionCode N)`.
- `HANDOFF.md`: stan historyczny (0.9.1), przydatna jest sekcja 7.
- Pliki powyżej 1000 linii (m.in. `ClintWebView.kt`, `MainActivity.kt`, `SettingsPanes.kt`, `strings.xml`): najpierw `grep -n`, potem potrzebny zakres.

## Mapa w skrócie

- `J/browser/MainActivity.kt`, `MainScreen.kt`: ekran przeglądarki; logika w `J/browser/delegates/`.
- `J/browser/webview/`: sesje Gecko i most do stron.
- `J/browser/videosearch/`: wyszukiwarka wideo. `J/browser/markers/`: znaczniki filmów.
- `J/browser/video/`: odtwarzacz. `J/mediacapture/`, `J/streambridge/`, `J/remotevideo/`: wykrywanie filmów i przekazanie do MpvG.
- `J/browser/logs/`, `J/browser/adtest/`: okno „Logi” i test reklam.
- `app/src/main/assets/JavaScript/`: skrypty stron. `app/src/main/assets/clint-ext/`: wbudowane rozszerzenie.
- `native/websiteblocker-cpp/`: bloker w C++ przez JNI.

## Pułapki

Te błędy już psuły buildy:

- Nowa ikona Material lub funkcja z innego pakietu, także z `delegates/`, wymaga importu.
- Nie twórz funkcji `setX(...)` w klasie z właściwością `x` z setterem: ta sama sygnatura JVM. Nazwij ją inaczej, np. `changeSort`.
- Przed dodaniem tekstu wyszukaj jego nazwę w `res/values` i `res/values-pl`. Duplikat przerywa build.
- Workflow czyta `versionName` i `versionCode` przez `sed`: nie zmieniaj zapisu tych linii.

Pozostałe:

- Nie zmieniaj nazwy ani pakietu `blocker/engine/WebsiteBlockerNative`: zerwie to JNI.
- Nowe teksty: po angielsku (`values`) i po polsku (`values-pl`), w osobnym pliku funkcji, a nie w `strings.xml`.
- Nowe funkcje w nowych plikach. W plikach z upstreamu małe zmiany, bez formatowania i porządków przy okazji.
- Po zmianie w `clint-ext/` podbij wersję w jego `manifest.json`.
- Most stron musi odpowiadać tekstem, bo Gecko odrzuca `JSONObject`. W ramkach działają tylko mosty z `FRAME_IFACES` w `clint_runtime.js`.
- Zapisane dane muszą się dalej czytać: nie zmieniaj kluczy znaczników ani cyfr pól `FilmField`. Incognito nie korzysta z magazynu znaczników.
- `tests/markers/verify-menu.ps1` wycina kod po nazwach funkcji z `MainLinkDelegate`, `ClintWebView` i `VideoMarkerController`, więc zmiana nazw go psuje.
- Nie zapisuj do logów ciasteczek, nagłówków ani adresów z tokenami. Log wyszukiwarki przechodzi przez `VideoSearchLogRedactor`.

## MpvG

Przed zmianą intentu, extras, typu MIME lub listy odtwarzaczy przeczytaj `docs/kontrakt-mpvg.md`. Zmiana kontraktu wymaga zgody Łukasza i zwykle zmiany w MpvG; zaktualizuj ten plik w tym samym commicie.

## Zasady pracy z kodem

- Oddzielaj to, co sprawdzone, od przypuszczeń. Udana kompilacja nie oznacza, że funkcja działa na telefonie.
- Po dwóch takich samych niepowodzeniach bez nowych informacji zmień hipotezę lub metodę.
- Nie wyłączaj ani nie osłabiaj testów. Jeśli po teście zmienił się kod, którego dotyczył, uruchom test ponownie.
- Przed użyciem API biblioteki sprawdź jej wersję w projekcie i dokumentację tej wersji. Nie zgaduj sygnatur.
- Nie nadpisuj ani nie cofaj cudzych niezatwierdzonych zmian.

## Sprawdzanie

- Kompilacja, zawsze po zmianie kodu: `sh ./gradlew -I tools/mirror.gradle :app:compileGithubDebugKotlin -PonlyAbi=arm64-v8a --console=plain`. `mirror.gradle` omija odmowy pobierania z Maven Central.
- Test zmienionej części: `sh ./gradlew -I tools/mirror.gradle :app:testGithubDebugUnitTest -PonlyAbi=arm64-v8a --tests '*NazwaTestu'`. Testy skryptów stron (`node tests/...`) są podane w mapie przy swoich plikach.
- Całość, przy większych zmianach: `bash tools/check.sh`. Testy skryptów stron uruchamia tylko dla zmienionych części (`--all`: wszystkie). Nowy test dopisz w nim przez `when`.
- Test i `tools/check.sh` same kompilują kod, więc nie uruchamiaj przed nimi osobnej kompilacji.
- Żadne z nich nie sprawdza R8, C++ ani działania na telefonie. Napisz wprost, czego nie sprawdzono.
