# BrowserG

Przeglądarka na Androida oparta na silniku Firefoksa (GeckoView). BrowserG jest niezależnym forkiem [ClintGecko](https://github.com/jhaiian/ClintGecko) (baza 1.0.6-r2) i jest rozwijany przez [@laszko14](https://github.com/laszko14). Nie jest oficjalną wersją ClintGecko ani Clint Browser.

Numer wersji jest w [app/build.gradle.kts](app/build.gradle.kts), a historia zmian w [CHANGELOG.md](CHANGELOG.md). Minimalny system: Android 8.0 (API 26). Rozwój i testy odbywają się głównie na urządzeniu ARM64.

## Co potrafi BrowserG

Własne funkcje BrowserG:

- **Karty i foldery.** Szuflada kart po lewej, szuflada zakładek po prawej, ekran folderów kart w siatce, przypinanie kart, historia Wstecz/Dalej zachowywana po zabiciu procesu.
- **Dolny pasek i menu linków.** Dolny pasek mieści od 3 do 14 wybranych akcji. Edytor 16 akcji menu kontekstowego linków ze strony i podglądu (widoczność i kolejność).
- **Play i MPV.** Wykryte strumienie wideo (w tym HLS i DASH) można otworzyć w MpvG, MPV Alpha lub innym wybranym odtwarzaczu. Play ma dwie strefy: uruchomienie MPV oraz listę wykrytych multimediów. Ciasteczka strumienia są domyślnie przekazywane do odtwarzacza, można to wyłączyć w ustawieniach. Szczegóły: [docs/kontrakt-mpvg.md](docs/kontrakt-mpvg.md).
- **Ręczne znaczniki wideo.** Po długim przytrzymaniu miniatury lub tytułu karty filmu można ją oznaczyć. Znacznik jest zapisywany osobno dla każdego profilu i rysowany jako obrys miniatury. Nie działa w trybie incognito. Funkcja jest w trakcie dopracowywania i na części witryn nadal bywa zawodna. TestLab w aplikacji nagrywa przebieg do diagnostyki.
- **Lista oznaczonych filmów.** Nazwy, tagi, od 2 do 12 kolorów, sortowanie i filtry. Znaczniki i tagi wchodzą do kopii zapasowej.
- **Szukaj wideo.** Jedno zapytanie na kilku wybranych stronach, z doładowaniem kolejnych stron wyników i łączeniem tych samych filmów.
- **Losowa kolejność** filmów na listach stron.
- **Polski interfejs** i przełączanie języka aplikacji niezależnie od języka stron.

Odziedziczone po ClintGecko: silnik GeckoView, rozszerzenia WebExtensions, profile, tryb incognito, Media Capture, zaawansowany menedżer pobierania, bloker witryn (C++/JNI), skróty, tłumaczenie stron, kopie zapasowe i przywracanie ustawień.

Prywatność: BrowserG nie ma własnego backendu, analityki ani serwerów zbierających dane. Telemetria GeckoView i Mozilli jest wyłączona w konfiguracji dziedziczonej z ClintGecko.

## Budowanie

- Zalecany sposób: workflow GitHub Actions **Build signed APK** (uruchamiany ręcznie, parametr `abi`, np. `arm64-v8a`). Podpis pochodzi z sekretów repozytorium, klucz nie jest w repo.
- Lokalnie: JDK 17, Android SDK (platforma 37.2), NDK 27.2, CMake 3.22.1, następnie `./gradlew :app:assembleGithubDebug -PonlyAbi=arm64-v8a`. Starszy opis projektu (stan 0.9.1) jest w [HANDOFF.md](HANDOFF.md).
- Testy znaczników działające offline: `tests/markers/` (Node.js i Chromium, patrz HANDOFF.md).
- Testy jednostkowe wyszukiwarki wideo: `app/src/test/`. `bash tools/check.sh` kompiluje kod i je uruchamia, bez budowania APK (Linux, Android SDK z `cmdline-tools`). Testów instrumentalnych nie ma.

Identyfikatory: `applicationId io.github.laszko14.browserg`, namespace kodu `com.jhaiian.clint` (zachowany celowo z upstreamu).

## Licencja i podziękowania

BrowserG jest udostępniany na licencji [GNU GPL v3](LICENSE), tak jak ClintGecko. GeckoView i pozostałe biblioteki mają własne licencje, wymienione w [Attribution.md](Attribution.md). Podziękowania dla [jhaiian](https://github.com/jhaiian) za ClintGecko i Clint Browser oraz dla Mozilli za GeckoView.

Nazwa, logo i branding Clint należą do ich autora. Pliki [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [TERMS_OF_SERVICE.md](TERMS_OF_SERVICE.md), [Contributing.md](Contributing.md), [Contributors.md](Contributors.md) i [Supporters.md](Supporters.md) pochodzą z upstreamu i opisują ClintGecko, nie BrowserG. Przed publicznym udostępnianiem APK trzeba je przejrzeć i rozliczyć licencje.
