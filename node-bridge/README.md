# Embedded Node + Baileys WhatsApp bridge (Android Agent)

Runs the shop WhatsApp bot **inside the Android APK** — no Termux, no PC.
Embedded Node is [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile)
**v18.20.4** (latest release, Oct 2024; Node 18, not 20+), Baileys is
**7.0.2** (same as Windows Agent v2.28). Bot/order logic stays server-side in
the therajesh.shop worker, exactly like the PC agent: this bridge only moves
messages/files between WhatsApp and `https://therajesh.shop/api/agent/wa/*`,
plus Gemini text/voice help (same prompt/rules as PC).

```
WhatsApp ⇄ Baileys (js/wa-baileys.js) ⇄ js/main.js ⇄ therajesh.shop worker
                    embedded Node 18.20.4 (libnode.so, JNI bridge)
Java: NodeService (":node" process, foreground) → NodeBridge.start()
      filesDir/node-bridge/{config.json,status.json,qr.txt,qr.png,control.json,bridge.log,baileys-auth/}
      filesDir/nodejs-project/  (JS extracted from assets/nodejs-project.zip)
```

## What's here

| Path | What |
|---|---|
| `native/node_bridge.cpp` | JNI bridge: `startNodeWithArguments`, `setEnv`, `redirectStdio` |
| `build-native.sh` | Downloads nodejs-mobile + NDK r26d if missing (to `~/workspace/android-tools/`), compiles bridge, puts `.so` files into `../app/src/main/jniLibs/<abi>/` |
| `js/main.js` | Bridge entry: incoming/outbox/status/restart, Gemini text+voice, shop closed/price/welcome/ready templates, control commands |
| `js/wa-baileys.js` | Copy of Windows `wa-baileys.js` (only linked-device name differs) |
| `js/node_modules/` | Baileys 7.0.2 + qrcode 1.5.4, pruned (16 MB, 866 files, **zero native `.node` binaries** — Baileys deps are JS/WASM; `whatsapp-rust-bridge` is WASM, `sharp`/`jimp` are optional and excluded) |
| `prune-node-modules.sh` | Re-prune after `npm install` |
| `pack-assets.sh` | `js/` → `../app/src/main/assets/nodejs-project.zip` (3.2 MB) |
| `java/NodeBridge.java`, `java/NodeService.java` | Ready-to-copy Java integration |
| `test/run-mock-test.js` | Mock end-to-end test (stub Baileys + mock website), 15 checks |

Already built: `app/src/main/jniLibs/arm64-v8a/{libnode.so 48 MB stripped,
libc++_shared.so 1.8 MB, libnodebridge.so 39 KB}` and
`app/src/main/assets/nodejs-project.zip` (3.2 MB).
arm32/x86_64 are **not** included: each adds another ~48–55 MB raw libnode.
`ABIS="arm64-v8a x86_64" ./build-native.sh` if ever needed (emulator).

## Integration (parent: MainActivity / build.sh / manifest were NOT touched)

1. Copy `java/NodeBridge.java` + `java/NodeService.java` into
   `app/src/main/java/com/therajesh/agent/`.
2. Manifest: add to `<application>`: `android:extractNativeLibs="true"`
   (lets the APK store libnode compressed; without it the APK grows ~50 MB
   instead of ~19 MB), and add the service:
   ```xml
   <service android:name=".NodeService" android:exported="false"
       android:process=":node" android:foregroundServiceType="dataSync" />
   ```
   (`INTERNET`, `FOREGROUND_SERVICE(_DATA_SYNC)`, `POST_NOTIFICATIONS`,
   `WAKE_LOCK` permissions are already in the manifest.)
3. `build.sh`: add `-A app/src/main/assets` to the `aapt2 link` line, and
   after the `classes.dex` zip step add the native libs:
   ```bash
   mkdir -p "$OUT/lib/arm64-v8a"
   cp app/src/main/jniLibs/arm64-v8a/*.so "$OUT/lib/arm64-v8a/"
   cd "$OUT" && zip -q -r unsigned.apk lib && cd ..
   ```
4. Start/stop from UI:
   ```java
   Intent s = new Intent(this, NodeService.class);
   if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
   // stop: stopService(s)  (JS exits the :node process; UI process unaffected)
   ```
5. Setup UI must save secrets via existing `Api.saveSecret`: `agentkey`
   (already) and `geminikey` (new, optional — empty = no AI help, old flow).
   NodeService reads both and writes `config.json`; config changes (key,
   Gemini key, shop switch/templates via `NodeBridge.writeConfig`) apply
   live without restarting Node.
6. WhatsApp tab UI: poll `NodeBridge.readStatus(ctx)` every ~2 s.
   `state`: `extracting|starting|no-key|qr|authenticated|ready|disconnected|
   error|loggedout|stopped`; `number` when ready; `updatedAt` older than
   ~45 s means Node is dead/stale. **Diagnostics (bridge v2):** status.json
   also carries `error` (full detail + stage + stack head, kept through
   error/disconnected), `stage` (`import-baileys|wasm-rust-bridge|auth-state|
   make-socket|qr|ready|…`), `logTail` (last ~25 bridge.log lines, plus
   node-stdio.log when Java wrote the status) and `diag` (Node version,
   platform/arch, key present, WASM preflight). The UI must show `error`
   (and offer `logTail`) whenever state is `error`/`disconnected`/`no-key`
   — bare "Status: error" is what made the first phone failure undebuggable.
   When `state=="qr"`, show the PNG at
   `status.optString("qrPng")` in an ImageView for scanning
   (WhatsApp → Linked devices → Link a device). The same QR is also posted
   to the website status, so the counter can show it too.
7. Buttons via `NodeBridge.sendControl(ctx, action, extra)`:
   `restart-wa` (fresh Baileys session, same login), `logout` (unlink +
   fresh QR), `stop`, `send` `{to,text}`, `send-image` `{to,path,caption}`
   (e.g. passport preview). Result lands in `status.json` `lastControl`.

## Stop / restart semantics (important)

Node can start **only once per process** and cannot restart in-process.
That is why NodeService runs in a separate `:node` process: stopping kills
only that process, starting again creates a fresh one. Baileys-level
restart (`restart-wa`, counter restart command, auto-reconnect on
disconnect) does not need a process restart. Never call
`NodeBridge.start()` from the main UI process.

## Updating the JS

Edit `js/main.js` / `js/wa-baileys.js`, bump `js/bridge-version.txt`,
run `./pack-assets.sh`, rebuild APK. On next start Java re-extracts the JS;
`baileys-auth/` (pairing) and `config.json` are preserved.
New Baileys version: `cd js && npm install --legacy-peer-deps
--ignore-scripts --omit=dev @whiskeysockets/baileys@X.Y.Z`, then
`./prune-node-modules.sh`, test, bump version, repack.
(`--legacy-peer-deps` prevents npm auto-installing native `sharp`.)

## Sizes

| | Raw | In APK |
|---|---|---|
| libnode.so arm64 (stripped) | 48 MB | ~15 MB compressed |
| libc++_shared.so + bridge | 1.9 MB | ~0.8 MB |
| nodejs-project.zip (JS+node_modules) | 13.8 MB extracted | 3.2 MB |
| **Trial APK total** | | **19 MB** (was 25 KB) |

Installed footprint adds ~64 MB (extracted libs + JS) plus auth/logs.

## Verified (2026-12-15, this VM — no real phone/WhatsApp/site touched)

- `node --check` on `main.js`/`wa-baileys.js` with **Node 18.20.4** (exact
  Android runtime version) and desktop Node 24.
- Baileys 7.0.2 loads under Node 18.20.4 despite its `engines: >=20`
  declaration; `makeWASocket`/`useMultiFileAuthState` present; qrcode PNG OK.
- Mock end-to-end test, 15/15 checks on Node 18.20.4: QR status heartbeat,
  incoming text+image multipart, replies incl. plain UPI QR image, instant
  ack, voice fallback, encrypted-PDF refusal, outbox send+ack (`tg:` left
  queued), control send/stop, `qr.png` written.
  Re-run: `~/workspace/android-tools/node-v18.20.4-linux-x64/bin/node test/run-mock-test.js`
- `libnodebridge.so`: ELF aarch64, correct JNI symbols, `DT_NEEDED`
  libnode/libc++_shared/liblog. Java helper compiles against android-34.
- Trial APK built in scratch with the exact integration steps above:
  19 MB, apksigner OK, `native-code: arm64-v8a`, assets + libs present.
- **Not verified:** anything on a real phone — libnode load, QR pairing,
  real WhatsApp send/receive, screen-off survival. That needs the owner
  phone test with the PC bot OFF (see below).

## Honest limits

- **One session only:** the phone bot and PC bot must **not** run on the
  same WhatsApp number at the same time. They are separate linked devices,
  but both would answer every customer and race on outbox/incoming.
  PC bot OFF before phone bot ON (and vice versa). Pairing is a separate
  QR scan on the phone; auth lives in `filesDir/node-bridge/baileys-auth/`
  — never delete it in updates, never back it up (`allowBackup=false` ok).
- **Ban risk is the same as the PC bot:** Baileys is an unofficial client.
  Nothing about Android makes it safer or riskier per se.
- **Background survival is not guaranteed:** foreground service + partial
  WakeLock help, but OEM battery killers (Xiaomi/Vivo/Oppo etc.) and
  Android Doze can still stop/delay it. Owner should exempt the app from
  battery optimization and allow autostart. Expect higher battery use
  (WakeLock + always-on socket). `START_STICKY` restarts after a kill,
  but messages during downtime arrive late (WhatsApp queues them).
- **Node 18 is old:** nodejs-mobile has had no release since Oct 2024
  (v18.20.4). Baileys 7.0.2 works on it today (verified load + mock), but
  a future Baileys using Node 20+ APIs would break. Pin Baileys versions
  and re-test on Node 18.20.4 before updating. Security fixes for Node 18
  have also ended upstream.
- **16 KB page size:** prebuilt libnode.so is 4 KB-aligned
  (`p_align=0x1000`). On 16 KB-page devices (some Android 15/16 phones)
  it may run in compat mode or fail to load. Untested; no fix available
  until nodejs-mobile ships a new build.
- **PC-only features not in this bridge:** printing (Android app does its
  own), Telegram bot (`tg:` outbox messages stay queued for the PC),
  qpdf password unlock — password PDFs (e-Aadhaar etc.) are **refused**
  with a polite message + Unlock-PDF hint instead of asking the password,
  signed-PDF badge stamping (file forwarded as-is), branded payment card
  (plain UPI QR image + same caption text instead), passport preview
  confirmation flow (only the `send-image` control primitive is provided).
- PDF page count uses the PC regex fast path only (no pdf-lib); exotic
  PDFs may report 1 page to the website.
- arm64 only: 32-bit-only phones and x86 emulators cannot run this build.
- First start extracts ~1100 JS files (a few seconds); status shows
  `extracting`. Subsequent starts are fast.
