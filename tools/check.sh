#!/usr/bin/env bash
# Kompiluje kod i uruchamia testy JUnit bez budowania APK oraz testy zmienionych skryptów stron.
# Doinstalowuje brakujące pakiety Android SDK. Wersje poniżej muszą zgadzać się z app/build.gradle.kts.
set -euo pipefail
cd "$(dirname "$0")/.."

bash tools/check-docs.sh

export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
LOG="${CHECK_LOG:-${TMPDIR:-/tmp}/browserg-check.log}"

packages=("platforms;android-37.2")
missing=()
for package in "${packages[@]}"; do
  [ -d "$ANDROID_HOME/${package/;//}" ] || missing+=("$package")
done
if [ "${#missing[@]}" -gt 0 ]; then
  echo "Instaluję: ${missing[*]}"
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "${missing[@]}" > "$LOG" 2>&1 || { tail -c 2000 "$LOG"; exit 1; }
fi

# Testy skryptów stron (Node, część w Chromium) tylko dla zmienionych części. `--all` uruchamia wszystkie.
# Zmiany liczone są od wersji na GitHubie, razem z niezatwierdzonymi i nowymi plikami. Gdy nie da się ich ustalić, idą wszystkie testy.
base=$(git merge-base HEAD origin/codex/browserg-claude 2> /dev/null || true)
if [ "${1:-}" = "--all" ] || [ -z "$base" ]; then
  changed=""; every=1
else
  changed=$(git diff --name-only "$base"; git ls-files --others --exclude-standard); every=0
fi
tests=()
# Użycie: when 'wzorzec zmienionych plików' test...
when() {
  local pattern=$1; shift
  if [ "$every" = 1 ] || grep -qE "$pattern" <<< "$changed"; then tests+=("$@"); fi
}
when 'video_?search|tests/video-search/|clint-ext/manifest\.json' tests/video-search/verify-{pages,loading,sections,light,site,probe}.cjs
when 'clint_runtime|scroll_tracker|tests/page-bridge/' tests/page-bridge/verify-bridge.cjs
when 'clint_runtime|media_scanner|bottom_nav_detector|tests/page-scripts/' tests/page-scripts/verify-page-scripts.cjs
when 'manifest_reader|player_files|tests/media-capture/' tests/media-capture/verify-{manifest-reader,player-files}.cjs
when 'random_order|tests/random-order/' tests/random-order/verify-random-order.cjs
when 'video_(ambient|takeover)|tests/video-player/' tests/video-player/verify-{ambient,candidates}.cjs

if [ "${#tests[@]}" -eq 0 ]; then
  echo "Testy skryptów stron: pominięte, zmiana ich nie dotyczy"
elif command -v node > /dev/null && node -e "require('playwright')" 2> /dev/null; then
  # Trzy naraz, bo większość czasu to czekanie na przeglądarkę. Wynik każdego testu jest wypisany w całości, bez przeplatania.
  export NODE_LOGS=$(mktemp -d)
  trap 'rm -rf "$NODE_LOGS"' EXIT
  printf '%s\n' "${tests[@]}" | xargs -P3 -I{} bash -c '
    out="$NODE_LOGS/$(basename "$1").log"; code=0
    node "$1" > "$out" 2>&1 || code=1
    [ "$code" = 0 ] || echo "FAILED $1" >> "$out"
    cat "$out"; exit "$code"' _ {} || { echo "BŁĄD: testy skryptów stron"; exit 1; }
else
  echo "Pominięto testy skryptów stron: brak Node albo Playwrighta"
fi

if sh ./gradlew -I tools/mirror.gradle :app:testGithubDebugUnitTest -PonlyAbi=arm64-v8a --console=plain > "$LOG" 2>&1; then
  echo "OK: kompilacja i testy przeszły. Log: $LOG"
else
  grep -E '^e: |^ERROR|error:|FAILED|What went wrong' -A2 "$LOG" | head -60 || true
  echo "BŁĄD. Pełny log: $LOG"
  exit 1
fi
