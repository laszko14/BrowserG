#!/usr/bin/env bash
# Pilnuje, żeby dokumenty się nie zestarzały: wskazane pliki istnieją, a CLAUDE.md jest krótki i bez numeru wersji aplikacji.
set -euo pipefail
cd "$(dirname "$0")/.."

LIMIT=6000
bad=0
files=$(git ls-files --cached --others --exclude-standard | while IFS= read -r f; do [ ! -e "$f" ] || printf '%s\n%s\n' "$f" "${f##*/}"; done)
for doc in CLAUDE.md README.md docs/mapa-kodu.md; do
  while IFS= read -r name; do
    # Szukana jest nazwa pliku, bo dokumenty podają też skrócone ścieżki.
    grep -qxF -- "${name##*/}" <<< "$files" || { echo "$doc: nie ma pliku $name"; bad=1; }
  done < <(grep -oE '[A-Za-z0-9_./-]+\.(kts|kt|json|js|cjs|ps1|sh|gradle|md|xml|yml)\b' "$doc" | sort -u)
done
size=$(wc -c < CLAUDE.md)
[ "$size" -le "$LIMIT" ] || { echo "CLAUDE.md ma $size bajtów, limit to $LIMIT: przenieś szczegóły do docs/"; bad=1; }
if grep -nE '\b0\.[0-9]+\.[0-9]+\b' CLAUDE.md; then echo "CLAUDE.md: usuń numer wersji, jest w app/build.gradle.kts"; bad=1; fi
[ "$bad" = 0 ] && echo "OK: dokumenty" || { echo "BŁĄD: dokumenty"; exit 1; }
