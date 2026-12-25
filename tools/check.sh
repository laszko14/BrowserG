#!/usr/bin/env bash
# Kompiluje kod i uruchamia testy JUnit bez budowania APK.
# Doinstalowuje brakujące pakiety Android SDK. Wersje poniżej muszą zgadzać się z app/build.gradle.kts.
set -euo pipefail
cd "$(dirname "$0")/.."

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

# Odczyt stron wyszukiwarki wideo w Chromium; bez Node i Playwrighta (np. na innym komputerze) krok jest pomijany.
if command -v node > /dev/null && node -e "require('playwright')" 2> /dev/null; then
  node tests/video-search/verify-pages.cjs
  node tests/video-search/verify-loading.cjs
  node tests/video-search/verify-sections.cjs
  node tests/video-search/verify-light.cjs
  node tests/video-search/verify-site.cjs
  node tests/video-search/verify-probe.cjs
else
  echo "Pominięto tests/video-search: brak Node albo Playwrighta"
fi

if sh ./gradlew :app:testGithubDebugUnitTest -PonlyAbi=arm64-v8a --console=plain > "$LOG" 2>&1; then
  echo "OK: kompilacja i testy przeszły. Log: $LOG"
else
  grep -E '^e: |^ERROR|error:|FAILED|What went wrong' -A2 "$LOG" | head -60 || true
  echo "BŁĄD. Pełny log: $LOG"
  exit 1
fi
