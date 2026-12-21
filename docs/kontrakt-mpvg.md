# Kontrakt BrowserG → MpvG

Wersja kontraktu: 1. Stronę nadawcy sprawdzono w kodzie BrowserG 0.9.51 (21.12.2026). Kolumna „MpvG” pochodzi z analizy MpvG 0.46 i nie była ponownie sprawdzana.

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
| `position` | Int, milisekundy | **Nie jest wysyłane** | Obsługiwane; typ inny niż Int nie zadziała |

- Cookie dotyczy tylko adresu strumienia i zależy od ustawienia `play_send_cookies` (domyślnie włączone).
- `headers` w tej postaci to rozszerzenie forków; oryginalny mpv-android go nie czyta.
- Range i Host nie są przekazywane, ustawia je odtwarzacz.

### Pola `browserg_stream_info`

`type`, `originalUrl`, `durationSeconds`, `isLive`, `resolution` (np. `1920x1080`), `bandwidth` (bity/s), `representationId`, `hasAudio`, `isMaster`, `contentLength`, `status`, `acceptRanges`, `contentType`, `expiresAtMillis`, `ipBoundHint`.

Pole pojawia się tylko wtedy, gdy wartość jest znana. JSON nie zawiera ciasteczek ani nagłówków. `expiresAtMillis` i `ipBoundHint` to przypuszczenia na podstawie parametrów adresu.

## Adres strony (wyszukiwarka wideo, oznaczone filmy)

Kod: `sendPageUrlToMpv` w `browser/markers/MarkedVideosController.kt`.

Ta sama kolejność odtwarzaczy, ale intent zawiera tylko adres strony i `FLAG_ACTIVITY_NEW_TASK`: bez MIME, `headers`, `title` i opisu strumienia. Zadziała tylko wtedy, gdy odtwarzacz sam potrafi znaleźć film na stronie.

**Do sprawdzenia na telefonie:** według analizy MpvG 0.46 ma tę obsługę wyłączoną (`FeatureFlags.YTDL = false`).

## Przy zmianie kontraktu

1. Uzyskaj zgodę Łukasza i podnieś wersję kontraktu w tym pliku.
2. Zmień MpvG, jeśli zmienia się istniejący element. Nowe extra odbiorca może zignorować.
3. Sprawdź na telefonie: HLS z ciasteczkami, DASH, zwykły plik MP4, widoczny tytuł oraz zachowanie bez zainstalowanego MpvG.
