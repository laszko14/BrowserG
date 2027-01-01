# Kontrakt BrowserG → MpvG

Wersja kontraktu: 3. Stronę nadawcy sprawdzono w kodzie BrowserG 0.9.109 (1.01.2027). Kolumna „MpvG” pochodzi z analizy MpvG 0.46 i nie była ponownie sprawdzana.

## Wykryty strumień (Play, lista multimediów)

Kod: `launchMpvAlpha` i `buildStreamInfo` w `browser/delegates/MainMediaCaptureDelegate.kt`.

Intent `ACTION_VIEW` z jawnym komponentem. Gdy użytkownik wybrał odtwarzacz w ustawieniach, próbowany jest tylko on. W przeciwnym razie po kolei (`MPV_CANDIDATES` w `PlayPlayerPrefs.kt`):

1. `io.github.laszko14.mpvg`, potem `.preview` i `.debug`, klasa `app.marlboroadvance.mpvex.ui.player.PlayerActivity`
2. `xyz.mpv.rex.debug`, potem `xyz.mpv.rex`, klasa `xyz.mpv.rex.ui.player.PlayerActivity`
3. systemowe okno wyboru aplikacji

| Element | Typ | Co wysyła BrowserG | MpvG |
| --- | --- | --- | --- |
| data | Uri | Adres http(s) po przekierowaniach, bez danych logowania. Dla HLS bez dźwięku adres listy głównej | Adres do odtworzenia |
| MIME | String | HLS `application/vnd.apple.mpegurl`, DASH `application/dash+xml`, inaczej wykryty typ `video/...` lub `video/*` | Wybór obsługi HLS i DASH |
| `headers` | String[] | Naprzemiennie nazwa i wartość: Cookie, User-Agent, Referer, Accept, Accept-Language, Origin, Sec-Fetch-Dest, Sec-Fetch-Mode, Sec-Fetch-Site. Brakujące są pomijane | Nagłówki żądań |
| `title` | String | Tytuł karty, do 200 znaków. Gdy go brak: host i ostatni segment adresu | Nazwa filmu |
| `browserg_stream_info` | String (JSON) | Opis strumienia, niżej | Czyta wybrane pola, resztę pomija |
| `position` | Int, milisekundy | Miejsce filmu na stronie. Tylko gdy długość strumienia i filmu na stronie różni się o mniej niż 3 s, od 5. sekundy i nie w ostatnich 10 s | Pozycja startu, ważniejsza niż zapamiętana. Od MpvG 0.54; starsze wersje wracały na początek. Typ inny niż Int nie zadziała |

- Cookie dotyczy tylko adresu strumienia i zależy od ustawienia `play_send_cookies` (domyślnie włączone).
- `headers` w tej postaci to rozszerzenie forków; oryginalny mpv-android go nie czyta.
- Range i Host nie są przekazywane, ustawia je odtwarzacz.

### Pola `browserg_stream_info`

`type`, `originalUrl`, `durationSeconds`, `isLive`, `resolution` (np. `1920x1080`), `bandwidth` (bity/s), `representationId`, `hasAudio`, `isMaster`, `contentLength`, `status`, `acceptRanges`, `contentType`, `expiresAtMillis`, `ipBoundHint`.

Pole pojawia się tylko wtedy, gdy wartość jest znana. JSON nie zawiera ciasteczek ani nagłówków. `expiresAtMillis` i `ipBoundHint` to przypuszczenia na podstawie parametrów adresu.

## Adres strony (wyszukiwarka wideo, oznaczone filmy)

Kod: `sendPageUrlToMpv` w `browser/markers/MarkedVideosController.kt`.

Ta sama kolejność odtwarzaczy, ale intent zawiera tylko adres strony i `FLAG_ACTIVITY_NEW_TASK`: bez MIME, `headers`, `title` i opisu strumienia. Zadziała tylko wtedy, gdy odtwarzacz sam potrafi znaleźć film na stronie.

## Zdalny obraz (przycisk „MpvG (test)”)

Od wersji 2 kontraktu: BrowserG 0.9.59, MpvG 0.53. Prototyp: działa na telefonie, nie jest rozwijany. Film odtwarza strona w BrowserG, a MpvG dostaje jej obraz i sterowanie. MpvG nie dostaje adresu, ciasteczek ani danych filmu.

Kod: BrowserG `remotevideo/` i `browser/delegates/MainRemoteVideoDelegate.kt`, MpvG `ui/player/engine/RemoteVideoActivity.kt`.

1. BrowserG otwiera jawnie `app.marlboroadvance.mpvex.ui.player.engine.RemoteVideoActivity` (pakiety `io.github.laszko14.mpvg`, `.preview`, `.debug`) z extras: `browserg_remote_package` (String, pakiet BrowserG) i `browserg_remote_token` (String, 32 znaki szesnastkowe, jednorazowy).
2. MpvG łączy się przez Media3 `MediaController` z `com.jhaiian.clint.remotevideo.RemoteVideoService` w podanym pakiecie i podaje `browserg_remote_token` w `connectionHints`. BrowserG odrzuca inny klucz, pakiet lub UID. Limit czasu po obu stronach: 10 s.
3. Pauza, przewijanie i prędkość to zwykłe polecenia odtwarzacza Media3.
4. Obraz idzie przez polecenia własne sesji:

| Polecenie | Argumenty | Działanie |
| --- | --- | --- |
| `browserg.remote.SET_SURFACE` | `surface` (Surface), `width`, `height` (Int, 1–8192) | Strona rysuje na tej powierzchni; ponownie po zmianie rozmiaru |
| `browserg.remote.CLEAR_SURFACE` | brak | Po odpowiedzi MpvG może zwolnić powierzchnię |

Koniec: MpvG się rozłącza, a BrowserG zatrzymuje film, albo BrowserG wraca na ekran i zamyka sesję, a film gra dalej na stronie.

## Most: film przez BrowserG

Od wersji 3 kontraktu: BrowserG 0.9.64. Dla HLS i zwykłych plików, których serwer nie wydaje odtwarzaczowi. Włącza go „Odtwórz przez BrowserG” w menu filmu na liście multimediów, a sam tylko wtedy, gdy serwer odmówił BrowserG listy HLS poza stroną.

Ten sam intent co przy wykrytym strumieniu, z różnicami:

- data: `http://127.0.0.1:<port>/<losowy klucz>/film.m3u8` albo `.../film.mp4`. Adres działa tylko na tym telefonie i do końca sesji.
- Bez `headers`; BrowserG dodaje je sam.
- `browserg_stream_info` bez `originalUrl`, `expiresAtMillis`, `ipBoundHint` i `status`.

Dane są przekazywane bez zmian i bez zapisywania; zmieniane są tylko adresy w listach HLS. Od 0.9.65 most użyje listy, którą dostała strona, gdy serwer nie wyda jej drugi raz, i dopisze do kawałków parametry dodawane przez stronę. Kluczem AES-128 z listy zajmuje się odtwarzacz. Serwer przyjmuje GET i HEAD, obsługuje Range, a jedno połączenie to jedno żądanie. Sesję kończy nowy film, przycisk w powiadomieniu albo 30 minut bez żądań; potem adres przestaje działać.

## Przy zmianie kontraktu

1. Uzyskaj zgodę Łukasza i podnieś wersję kontraktu w tym pliku.
2. Zmień MpvG, jeśli zmienia się istniejący element. Nowe extra odbiorca może zignorować.
3. Sprawdź na telefonie: HLS z ciasteczkami, DASH, zwykły plik MP4, widoczny tytuł oraz zachowanie bez zainstalowanego MpvG.
