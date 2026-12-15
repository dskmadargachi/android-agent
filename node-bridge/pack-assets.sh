#!/usr/bin/env bash
# Pack js/ into ../app/src/main/assets/nodejs-project.zip for the APK.
# Java (NodeBridge) extracts it to filesDir/nodejs-project on first run and
# whenever js/bridge-version.txt changes - bump that number after any JS or
# node_modules change, then re-run this script and rebuild the APK.
# bridge-version.txt is stored as the FIRST zip entry so Java can check the
# version without extracting everything.
set -euo pipefail
cd "$(dirname "$0")"
[ -d js/node_modules ] || { echo "js/node_modules missing: cd js && npm install --legacy-peer-deps --ignore-scripts --omit=dev && cd .. && ./prune-node-modules.sh" >&2; exit 1; }
# Refuse to pack a pruned tree that Baileys cannot load (keep in sync with
# NodeBridge.KEY_FILES). Pruning must never remove these runtime files.
for f in js/main.js js/wa-baileys.js js/package.json \
  js/node_modules/@whiskeysockets/baileys/lib/index.js \
  js/node_modules/@whiskeysockets/baileys/WAProto/index.js \
  js/node_modules/baileys-core/package.json \
  js/node_modules/qrcode/lib/index.js js/node_modules/ws/index.js; do
  [ -s "$f" ] || { echo "missing/empty key file: $f - re-run npm install + prune" >&2; exit 1; }
done
if find js/node_modules -name '*.node' | grep -q .; then
  echo "native .node binaries present - they cannot run on Android, prune first" >&2; exit 1
fi
out="../app/src/main/assets/nodejs-project.zip"
mkdir -p "$(dirname "$out")"
rm -f "$out"
(cd js && zip -q -9 "../$out" bridge-version.txt)
(cd js && zip -q -9 -r "../$out" main.js wa-baileys.js pdf-unlock.js sig-verify.js pdf-verify-core.js pdf-trust-store.js package.json node_modules)
ls -lh "$out"
echo "entries: $(unzip -l "$out" | tail -1)"
unzip -l "$out" | sed -n '1,8p'
