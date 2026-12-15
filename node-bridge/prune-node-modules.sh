#!/usr/bin/env bash
# Prune js/node_modules to runtime-only files for the APK assets zip.
# Run after:  cd js && npm install --legacy-peer-deps --ignore-scripts --omit=dev
# (--legacy-peer-deps is important: otherwise npm auto-installs the optional
#  native peer "sharp", which cannot run on Android. Baileys treats sharp/jimp
#  as optional and catches their absence.)
# Safe removals only: type definitions, docs, source maps, tests/examples,
# .proto sources (generated WAProto/index.js is what runs), the qrcode CLI
# chain (yargs; the library entry does not use it). LICENSE files are kept.
set -euo pipefail
cd "$(dirname "$0")/js"
[ -d node_modules ] || { echo "js/node_modules missing - run npm install first" >&2; exit 1; }
echo "Before: $(du -sh node_modules | cut -f1), $(find node_modules -type f | wc -l) files"
rm -rf node_modules/@types node_modules/sharp node_modules/@img node_modules/jimp
rm -rf node_modules/yargs node_modules/yargs-parser
find node_modules -type d \( -name test -o -name tests -o -name __tests__ -o -name example -o -name examples -o -name benchmark -o -name benchmarks -o -name .github \) -prune -exec rm -rf {} + 2>/dev/null || true
find node_modules -type f \( -name '*.d.ts' -o -name '*.d.mts' -o -name '*.d.cts' -o -name '*.map' -o -name '*.proto' -o -name 'tsconfig*.json' -o -name '.eslintrc*' -o -name '*.md' ! -iname 'LICENSE*' \) -delete
find node_modules -type d -empty -delete 2>/dev/null || true
echo "After:  $(du -sh node_modules | cut -f1), $(find node_modules -type f | wc -l) files"
echo "Native .node binaries (must be none):"; find node_modules -name '*.node' || true
