# Android Agent → Windows Agent parity map

Sources read (no code changed):

- Worker (latest live): `~/workspace/therajesh-shop/www-v217/_worker.js`
- Windows Agent v2.28: `~/workspace/therajesh-shop/windows-agent-v228/printer_agent_gui.py`
  + `local-print-server.js` (WhatsApp/Telegram bridge, run `--wa-only` by the GUI)
- Existing Android: `app/src/main/java/com/therajesh/agent/{Api,MainActivity,PollService}.java`,
  `AndroidManifest.xml`, `README.md`

Legend for §1: **already** = in the current Android app · **add-via-api** = worker endpoint
exists today, Android only needs UI + a richer `Api.java` · **add-native** = doable on Android
with native code/libraries, no worker change · **not-feasible** = cannot reach parity from
Android alone (reason given; usually needs the shop PC or a worker change).

> Current Android `Api.java` limitation that gates almost everything below: it only does
> `GET`, or `POST` with a fixed `{}` body, header `x-agent-key`, base `https://therajesh.shop/api/`.
> There is no JSON-body POST, no multipart upload, no query-string helper, no long-poll timeout
> handling. Extending it (body bytes + content-type + timeout) is step 0 for parity.

---

## 1. Windows feature list → Android status

### 1.1 Live Queue + queue rules

Windows behaviour (`Agent`, `Mirror`, `Api._queue`, `queue_priority_key`, `p2p_eligible`):

- Tabs: **Live Queue · WhatsApp · Telegram · Printers & Rules · Counter**, plus sidebar
  Sync, Update, Tools/Dependencies, Pause Printing, connection chip.
- Queue merges server orders (`GET /api/admin/orders`, mirror poll ~2 s visible / 5 s live-wake /
  8 s hidden) **and** local P2P orders; sorted **newest active first, `printed`/`rejected` at the
  very bottom** (newest finished first there); finished orders from before today (IST) auto-clear
  from view; unfinished stay.
- KPIs: today's UPI collection, cash collection, pages printed, cash waiting (`/api/admin/stats`).
- Cash orders first in attention terms: `cash_wait` gets tray/sound alert + Telegram Approve/Reject;
  **cash never auto-prints** (fixed rule, also enforced in worker: `cash_wait` is never in
  `agent/jobs`).
- Auto-print: only `approved` jobs print, one at a time (`print_lock`), **P2P eligible first**
  (paid/cash-received/free + `pending`/`approved`), then server jobs oldest-first
  (`agent/jobs` returns oldest first); a P2P job arriving mid-batch jumps the next server job.
- Print pipeline per job: claim → download files → route by kind/paper/colour to a saved printer
  profile → print with copies/paper/colour/duplex/orientation → `printed` → wipe temp →
  `done {pc_deleted}` (server then deletes its copy, unless keep-files is on).
- Printer offline / no profile chosen → job waits with a warning, does not fail.
- Live wake: `GET /api/agent/wait?watch=jobs,cash&known=…&cash=…` long-poll (≤20 s) wakes the
  print loop + mirror in ~1 s; `agent/jobs.fast=true` (someone in `pay_wait`) → 3 s polling.
- Order card actions by status (UI JS): `cash_wait`/`wa_wait`/`pay_choose` → **Cash Received —
  Print Now**; `pending` → **Approve & Print**; `error` → **Retry Print** (approve);
  `printed`/`error` with files → **Reprint**; any non-`rejected` with files → **Preview**;
  reject/cancel. Thumbnails (≤4, disk-cached, forgotten when finished), token, amount, source,
  name/phone, pages, copies, kind, pay state, local print state.
- Native in-app viewer (v2.27/2.28): image + PDF inside the app, file/page nav, zoom/Fit, rotate,
  print button whose action depends on status; 800 px first paint → 1500 px sharp swap,
  next-page/file prefetch, queue-arrival pre-download, 10-min cache then deleted. Never external.

| Feature | Android |
|---|---|
| Queue list from `admin/orders`, 20 s refresh, tap → detail | **already** (but hides `printed`/`rejected` entirely; no sorting rule, no KPIs, no thumbnails, no source/pay badges) |
| Newest-active-first + finished-at-bottom + today-only finished | **add-native** (sort/filter client-side from `created_at`/`status`; IST day start) |
| KPI cards (UPI/cash/pages/cash-waiting) | **add-via-api** (`admin/stats` + count `cash_wait`) |
| Cash Received / Approve / Reject | **already** (`admin/cash-approve/{id}`, `admin/approve/{id}`, `admin/reject/{id}`; note Android shows Cash only for `cash_wait`/`pay_wait`/`pay_choose`, Windows also `wa_wait`) |
| Retry on `error` | **already** in effect (Approve shown for `error`) — relabel only |
| Reprint | **add-via-api** (`admin/reprint/{id}`; only works while keep-files kept the file, ≤60 min) |
| Preview: first file, image or PDF page 1 | **already** (partial) |
| Full viewer: all files/pages, zoom, rotate, prefetch, print-by-status | **add-native** (`PdfRenderer` already used; add paging/zoom/cache; files via `admin/file/{fileId}`) |
| Thumbnails in queue | **add-native** (download + render first page, cache; mind privacy wipe) |
| Instant wake (`agent/wait`) + fast poll | **add-via-api** (long-poll in `PollService`; replace 20 s/30 s timers) |
| New-order / cash notifications | **already** (partial: `PollService` 30 s poll, count-increase notification; no cash-specific, no sound option, no notification actions) |
| Notification actions (Cash Received / Reject from notification), sound alerts | **add-native** |
| Silent auto-print of `approved` jobs | **not-feasible** as true parity: Android `PrintManager` always shows the system print screen and needs a tap; there is no silent print API for a normal app. Manual print exists (below). A vendor print service / direct IPP-to-printer implementation could print without UI on some Wi-Fi printers, but that is a new native subsystem, not parity with the current app, and USB/OTG + Canon behaviour would differ per printer. |
| Claim/printed/fail lifecycle around a print | **add-via-api** (`agent/claim`, `agent/printed`, `agent/fail`, `agent/done`) — should be wired around the manual print so the customer tracker + privacy wipe match Windows. Currently Android only has Mark Printed = `admin/done/{id}`. |
| One-job-at-a-time, printer-offline hold, routing to profiles | **add-native** (queue discipline in app; offline detection limited to what Android print services report) |
| Mark Printed | **already** (`admin/done/{id}`) |

### 1.2 Counter tab (native cards) + web counter

Windows Counter tab is native cards over the same APIs (`Api.counter_state` etc.), not just an
embedded page: Announcement, Manual print, Today's statement, Prices, Shop rules & bots
(auto-print / bot mode / restart WhatsApp), Visitors, Suggestions, Danger zone (Remove ALL
orders), plus “Open web counter” for passport/ID/scanner studio. A localhost counter bridge also
serves `counter.html` with the agent key injected and hosts the P2P receiver page.

| Feature | Android |
|---|---|
| Announcement send/clear + subscriber count | **add-via-api** (`admin/notify` GET/POST, `admin/notify/clear`) |
| Manual order (files + name/colour/paper/copies/pay) | **add-via-api** (`admin/manual-upload`, multipart — needs `Api.java` multipart + file picker/camera) |
| Today's statement (orders/pages/total/per-order rows) | **add-via-api** (`admin/statement`, optional `?from=&to=`) |
| Prices view/edit | **add-via-api** (`admin/prices` GET/POST) |
| Shop rules: auto-print, bot mode, keep-files | **add-via-api** (`admin/settings`) |
| Restart WhatsApp bot button + bot/agent/TG status | **add-via-api** (`admin/wa-restart` POST/GET, `admin/orders` `wa`/`agent`/`tg`, `admin/tg-status`) |
| Visitors | **add-via-api** (`admin/visitors`) |
| Suggestions list, mark read, delete | **add-via-api** (`admin/suggestions`, `admin/suggestions/{id}/read|delete`) |
| Remove ALL orders (danger zone) | **add-via-api** (`admin/clear`) — keep behind strong confirm |
| Open web counter (passport/ID/scanner studio) | **add-native** (Custom Tab / WebView to `https://therajesh.shop/counter`; login is Google/PIN or `#key=` fragment — do not put the agent key in a shareable URL) |
| Localhost counter bridge / key injection | **not-feasible / not needed**: that exists so the PC web page can call admin APIs without exposing the key; Android calls the APIs directly with `x-agent-key`. |

### 1.3 Settings (Printers & Rules + connection)

Windows local settings (`DEFAULTS`, `PREFS`, `settings.json` in `%APPDATA%\RajeshPrintAgent`,
secrets in `config.env`): site URL, agent key, Gemini key; printer profiles per role
(`bw`, `color`, `photo`, `passport`, `id`, `a3` — note A3 role remains in the Agent even though
the website removed A3; worker `PAPERS = ['A4','4x6']` coerces A3 orders to A4) with fallback
chains (passport→photo→color, id→color→photo, photo→passport→color, color→bw, bw→color, a3→none),
auto-detect from Windows capabilities, refresh list, printer preferences, create photo queue,
QR poster; per-role paper (`paper_bw/color/passport/id`), tray/bin (`bin_*`), duplex defaults
(`duplex_bw/color/a3/passport/id`; customer choice on the order wins), photo fit
contain/cover, copies mode loop/driver; sound, theme light/dark, P2P receiver on/off (forced ON
at start), start with Windows, show Counter on start, WhatsApp auto-start, poll seconds.
Server-side flags (shared with counter): `autoprint`, `wabot` (`ask`/`instant`), `keepfiles`.
Tools/Dependencies checker + installers (WebView2, SumatraPDF, Node, Baileys packages, qpdf,
Python, rembg, LibreOffice, PyMuPDF, OpenCV).

| Feature | Android |
|---|---|
| Agent key entry, encrypted storage (Android Keystore), optional app PIN, change key | **already** |
| Site URL setting | **add-native** (currently hard-coded `https://therajesh.shop/api/`) |
| Gemini key setting | **add-native** storage, but only useful if the WA/TG bridge moves (see 1.5/1.6); no worker endpoint accepts it |
| Server flags `autoprint`/`wabot`/`keepfiles` | **add-via-api** (`admin/settings`) |
| Printer profiles per role + fallback routing | **add-native** partially: Android cannot silently select a printer/driver profile per job; the system print screen chooses. App can remember a preferred printer name only where the print service exposes it. True profile parity = **not-feasible** without direct IPP/USB printing. |
| Paper/colour/copies/duplex applied to print | **add-native** partially: `PrintAttributes` supports media size, colour mode, duplex, copies on supporting printers — current Android print ignores all of these (always A4, no margins, 1 copy). Wire `printOptions` through; exact driver behaviour still printer-dependent. |
| Photo fit contain/cover, 4×6 handling | **add-native** (render page bitmap/PDF at 4×6; current image path always builds A4 595×842, top-left) |
| Bin/tray selection, printer preferences, create photo queue, auto-detect capabilities | **not-feasible** (Windows spooler/driver concepts; no Android equivalent) |
| USB/OTG printer check | **already** (device list toast only) |
| Sound alerts, theme, poll interval | **add-native** |
| Start on boot | **add-native** (`BOOT_COMPLETED` receiver + foreground service; OEM battery killers may still stop it) |
| Tools/Dependencies checker | **not-feasible / not needed** (Windows toolchain); Android equivalent is just printer/app checks |

### 1.4 Tray menu → Android equivalent

Windows native tray (always present, watchdog re-add, orange dot = paused, red dot = WhatsApp
offline): Open Windows Agent · ● Agent Online/Offline · ● WhatsApp Connected/Disconnected ·
Today: N orders · ₹X · Pause/Resume Printing · Shop Closed toggle · Restart WhatsApp Bot ·
Open Counter · Open Website · Auto-Print Paid Orders toggle · WhatsApp Bot Mode submenu
(Ask B&W/Color, Instant B&W) · Sound Alerts · Start with Windows · Check for Update ·
Open Agent Folder · Quit Agent Completely. Balloon notifications for cash/P2P while hidden;
window X minimises to tray.

| Feature | Android |
|---|---|
| Persistent foreground-service notification (“Watching for new orders”) | **already** (basic) |
| Rich notification: status, today orders/₹, Pause/Resume, Shop closed, WA restart, Counter/Website, update, quit/stop actions | **add-native** (notification actions + `admin/stats`/`admin/settings`/`admin/wa-restart`); shop-closed toggle itself is **not-feasible via API** (see 1.7) |
| Quick Settings tile (pause / open queue / cash count) | **add-native** |
| Exact tray icon/menu, minimise-to-tray semantics | **not-feasible** (no Android tray); foreground notification is the equivalent |

### 1.5 WhatsApp bot

Windows: `local-print-server.js` Baileys linked-device session (`.wa-session`, QR pairing in the
WhatsApp tab, start/stop/reconnect/logout/install, bot log with filters/copy/clear). Intake:
instant ack, presence + read ticks, media/text/voice handling, shop-closed reply, price reply,
Gemini help (text + voice notes), password-PDF ask/unlock via qpdf, signature verify/stamp,
then `POST /api/agent/wa/incoming` — the worker brain (`waIncoming2`) runs the
1 B&W / 2 Colour / 3 Passport → size → preview → UPI QR card or cash flow and returns `replies`.
Outbox: worker-queued messages (`agent/wa/outbox` + `agent/wa/ack`, live-wake `watch=outbox`)
are sent by the bridge, incl. “print ready”, cash-approved, reject, and counter `wa-reply`.
Status heartbeat `agent/wa/status` (state/qr/number/printer) + restart command pickup/ack.
Custom messages (closed/price/welcome/ready, `{shop} {bw} {color} {passport} {photo} {token}
{amount}`), today's WA order counts, end-of-day report to owner's WhatsApp (+Telegram).

| Feature | Android |
|---|---|
| See WA orders in queue, approve/cash/reject/reprint, preview | **already** (same order APIs; source not labelled yet) |
| WA online/state/number, QR to pair, restart request | **add-via-api** (`admin/orders.wa`, `admin/wa-restart` GET returns `wa.qr` when `state='qr'`; POST requests restart — the PC bridge performs it) |
| Reply to a WA/TG customer from an order | **add-via-api** (`admin/wa-reply {id,text}` → queued to outbox; delivered by PC bridge or Cloud API) |
| Bot mode ask/instant | **add-via-api** (`admin/settings` `wabot`) |
| Run the Baileys linked-device bot itself (QR session, ticks, media download, pay-card image, voice notes, Gemini, qpdf unlock, sig stamp on intake) | **not-feasible** on Android as parity: no Node/Baileys runtime, unofficial linked-device protocol session would fight the PC session (one linked device; duplicate consumers double-reply), background execution/battery limits, and the shop number session must stay on the always-on PC. Keep on PC; Android is a remote control. |
| Custom customer messages, WA tab log, start/stop/logout/install | **not-feasible via API**: stored in PC `settings.json`, pushed to the bridge over stdin (`cfg {json}`); no worker endpoint. Needs a worker settings extension or PC-only. |
| End-of-day report send | **not-feasible via API** (sent by PC bridge; Android can show the same numbers via `admin/stats` and notify locally — **add-native** for a local summary notification) |
| Today's WA counts | **add-via-api** (derive from `admin/orders` by `source='whatsapp'` + IST day; note list is capped at 80 and finished orders age out, so counts are approximate vs Windows mirror) |

### 1.6 Telegram

Two distinct paths exist — do not confuse them:

1. **Worker webhook bot**: `TG_BOT_TOKEN` + `TG_WEBHOOK_SECRET` in Cloudflare,
   `POST /api/tg/webhook`, same `waIncoming2` brain, inline keyboards, cash Approve/Reject
   buttons to owner only if `TG_OWNER_CHAT_ID` is set. Setup via `POST /api/admin/tg-setup`.
2. **Windows Agent local bot**: token/owner/PIN/alerts in PC settings, long-poll `getUpdates`
   in `local-print-server.js`, customer flow via `agent/wa/incoming` with `channel='telegram'`,
   owner pairing `/owner PIN`, commands `/status /cash /cashok TOKEN /open /close /report /help`,
   alerts (new web order, cash with `ca:`/`cr:` buttons, UPI paid, print error), test message,
   copy customer link, unlink/new PIN. Gemini voice/text help and shop-closed/price replies
   shared with WhatsApp (`WS` config).

| Feature | Android |
|---|---|
| TG orders in queue + actions | **already** (same order APIs) |
| TG configured/username status | **add-via-api** (`admin/tg-status`, `admin/orders.tg`) |
| Owner alerts as Android notifications (cash/paid/error/new) with Approve/Reject actions | **add-native** (poll/long-poll `admin/orders`, diff statuses — same logic as `_tg_alert_loop`) |
| Owner commands equivalent in-app (`/status /cash /cashok /report`) | **add-via-api** (stats + orders + cash-approve) |
| `/open` `/close` shop switch | **not-feasible via API** (PC-local `wa_closed`, see 1.7) |
| Run the customer Telegram bot (long-poll) from Android | **not-feasible alongside PC/worker**: Telegram allows one `getUpdates` consumer and webhook-vs-polling is exclusive; a second consumer steals updates. Only feasible if Android becomes the sole bot host and the PC bot + webhook are off — not parity, a migration. Token/PIN/owner settings likewise have no worker endpoint. |
| `admin/tg-setup` (register worker webhook) | **add-via-api** (callable with `x-agent-key`; owner-only action, confirm first) |

### 1.7 Shop open/closed, pause

- **Shop closed** is **PC-local only**: `wa_closed` in Windows `settings.json`, pushed to the
  bridge (`WS.closed`); closed = one closed-message per customer per hour, nothing forwarded
  (WhatsApp + Telegram). The worker has **no** shop-open flag: `admin/settings` only carries
  `autoprint`, `wabot`, `keepfiles`; `config` has no open/closed field. Website orders are
  unaffected by the switch.
- **Pause** is also PC-local (`Agent.paused`): stops job polling/printing and P2P printing;
  mirror/counter still update. No worker endpoint.

| Feature | Android |
|---|---|
| Pause Android's own polling/notifications/printing | **add-native** |
| Pause the shop PC's printing from Android | **not-feasible via API** (no endpoint; would need worker flag + Windows Agent honouring it) |
| Toggle shop open/closed from Android | **not-feasible via API** (same: needs worker flag + bridge honouring it, or PC-local control channel) |
| Show closed state | **not-feasible via API** today (not exposed anywhere) |

### 1.8 Passport photos

Windows: raw WA/TG photo → background removal (rembg/onnxruntime, `passport_bg`, optional
remove.bg key) → face-centred crop → sheet(s) at chosen size
(`35x45` 8/sheet, `2x2` 2, `25x35` 12, `30x35` 12, `4x6` 1; bot `copies` = photo count) →
print on passport profile. Website/manual ready sheets (`passport_sheet…`) print as-is.
WhatsApp preview flow: order in `pp_preview` → Agent builds sheet → sends preview image to the
customer's WhatsApp → `POST /api/agent/pp-preview-sent/{id}` unlocks customer reply
1 confirm / 2 change size / 0 cancel; no reply = nothing prints. Telegram has no preview step.

| Feature | Android |
|---|---|
| Print a ready passport sheet order (manual print) | **already** (generic image/PDF print; no 4×6 sizing) |
| Build sheet from raw photo (crop, tile, sizes, counts) | **add-native** (bitmap composition; counts from `opts.size`/`photos`/`sheets`) |
| Background removal on-device | **add-native** (heavy: ML Kit subject segmentation or a bundled matting model; quality/size differ from rembg — validate on shop photos) |
| Send WA preview image + mark sent | **not-feasible via API**: `admin/wa-reply` is text-only and `agent/pp-preview-sent` only flips `preview_sent`; the image must go through the PC WhatsApp bridge. Android could build the sheet but cannot deliver the preview without a worker/bridge change. |
| Passport counts/sheets display | **add-via-api** (order `photos`/`sheets`/`printOptions`) |

### 1.9 P2P (direct customer → counter, WebRTC)

Windows: hidden receiver page (PeerJS + `p2p-counter.js` from the website) hosted by the
localhost counter bridge; always on at start, first print priority; files land on the PC disk
(≤20 files, ≤200 MB/order), orders persist across restart, payment record via worker
`p2p-order`/`orders/{id}` status, counter identity proof via `GET /api/admin/p2p-proof?n=`
(HMAC) checked by the customer page via `POST /api/p2p-verify`; cash P2P waits for Cash
Received, paid P2P auto-prints (if autoprint on, not paused); keep-files 60 min for reprint,
else wipe after print; sweep of expired/half-received orders.

| Feature | Android |
|---|---|
| See/act on P2P orders that the PC received | **not-feasible via API**: P2P orders live only in the PC's `P2PInbox` (not in `admin/orders`; worker only holds the lightweight `p2p_pay` payment record, which `admin/orders` does not list). Android cannot see or approve them today. |
| Be the P2P receiver (WebView + PeerJS, file receive, proof fetch) | **add-native** but **not simultaneous parity**: the customer page connects to one counter PeerJS identity; Android and PC both receiving = split/conflicting identity. Feasible only as sole/standby receiver, with foreground-service + battery caveats and manual print. |
| `admin/p2p-proof` fetch | **add-via-api** (usable by an Android receiver) |

### 1.10 Signature stamp, password PDFs, office files

Windows: signed PDF (e-Aadhaar etc.) verified on original bytes and badge-stamped
(`sig-verify.js`, marker `therajesh-sig-badge`, fail-open) both at WA/TG intake and at print
time for web/P2P/manual docs; password PDFs: bot asks customer, qpdf unlocks (password in
memory only, hints by document type); office files via LibreOffice → PDF (fallback: own app
printto); images → clean PDF (EXIF orientation, fit, no crop); WebP rejected in node path.

| Feature | Android |
|---|---|
| Print PDF/image as received | **already** (PDF + bitmap image; WebP/BMP etc. depend on `BitmapFactory`) |
| Signature verify + badge stamp before print | **add-native** (hard: PDF signature/ByteRange verification + overlay stamping library; must stay fail-open and never alter the stored original) |
| Password-PDF ask/unlock in bot flow | **not-feasible** from Android (bot intake is on PC; see 1.5). Unlocking a downloaded file for manual print is **add-native** (PDF library with password) but the customer conversation cannot happen from Android. |
| Office (doc/xls/ppt) printing | **not-feasible** natively at parity (no LibreOffice; would need conversion library/service or hand off to another app) |
| EXIF orientation, fit-to-page image PDF | **add-native** |

### 1.11 Prices, statement, visitors, notify, suggestions, manual order

Covered in 1.2: all **add-via-api**. Windows specifics to mirror: prices card edits all six keys
(`bw color a3 photo4x6 passport4x6 passportA4`) and saves to the website at once; statement card
shows today only (API supports ranges); visitors card shows today/7-days/total/online (API has
more: 14-day series, places, pages, recent); notify shows current announcement + subscribers;
suggestions mark-read/delete; manual print is document/photo only (passport/ID/scanner stay in
web counter) with pay cash/upi/free.

### 1.12 Update, misc

Windows: GitHub releases check (`dskmadargachi/windows-agent`, asset `WindowsAgent.zip`),
download + staged swap on restart, never touches `config`/`.wa-session`/`node_modules`;
manual-zip watch fallback; single-instance; start-with-Windows; QR poster open/print;
activity + bot logs; Sync now.

| Feature | Android |
|---|---|
| Check for update + download APK + install prompt | **add-native** (GitHub release or own hosting; silent self-update **not-feasible** for a normally-installed app — user confirms install; keep same signing keystore) |
| Sync now (force refresh) | **already** (Refresh button; extend to stats/prices) |
| Activity log | **add-native** (in-app log buffer) |
| QR poster open/share/print | **add-native** (open website poster page / share image) |
| Single-instance, start-with-Windows | **add-native** equivalents (single activity; boot receiver, see 1.3) |

---

## 2. Exact API usable with `x-agent-key`

Base: `https://therajesh.shop/api/` (Android `Api.BASE`). Auth: header `x-agent-key: <AGENT_KEY>`
on every call below. Worker routing: `admin/*` accepts the agent key via `roleOf`
(`{role:'agent', email:'print-agent'}`) **or** an admin session; `agent/*` accepts **only**
`x-agent-key`. Bad/missing key → `401 {error}` (`'Please sign in with Google'` for `admin/*`,
`'Bad agent key'` for `agent/*`). Unknown route → `404 {error:'Not found'}`; handler throw →
`500 {error:'Server error', detail}`. JSON bodies below are exact field names from the worker.
Trailing slashes on the path are stripped by the router. Order ids in action routes must match
`[A-Z0-9]+` (so `P2P-XXXXXX` ids do **not** work there); file ids are numeric (`\d+`).

### 2.1 Config / status (public or agent)

#### `GET config` (public, edge-cached ~30 s; key ignored)
Response:
```json
{ "shop": "Digital Seva Kendra", "waNumber": "91…"|null,
  "rate": { "bw": 5, "color": 10 }, "a3": 2, "photo4x6": 20,
  "passport": { "4x6": 30, "A4": 50 }, "p2pVerify": true,
  "razorpay": { "keyId": "…" }|null, "razorpayMissing": ["RAZORPAY_KEY_ID", …],
  "upi": "…@…"|null, "upiName": "…"|null }
```
No shop open/closed, no autoprint here.

#### `GET whatsapp-status` (public) → `{ "online": bool, "state": "ready|qr|starting|offline|cloud|unreachable", "ts": ms }`
#### `GET announce` (public) → `{ "announcement": {id,title,body,link,ts}|null, "vapidPublicKey": "…"|null }`
#### `GET admin/ping` → `{ "ok": true, "role": "agent", "email": "print-agent" }` (key check; Windows `check_admin`)
#### `GET admin/tg-status` → `{ "tg": { "configured": bool, "username": "…"|null } }`
  (`configured` = worker `TG_BOT_TOKEN`/`TELEGRAM_BOT_TOKEN` **and** `TG_WEBHOOK_SECRET` set;
  says nothing about the Windows local Telegram bot.)
#### `POST admin/tg-setup` (no body needed) → `{ok, bot:"@…", webhook, pending, last_error}` or `500 {error}` if worker TG vars missing. Registers worker webhook — owner action only.
#### `GET admin/p2p-proof?n=<16–64 chars [A-Za-z0-9_-]>` → `{ "proof": "<hmac hex>" }`; bad nonce → `400 {error:'Bad nonce'}`.

### 2.2 Orders (counter)

#### `GET admin/orders`
No params. Side effects: expires stale unpaid/bot/cash orders, polls Razorpay for `pay_wait`.
Response:
```json
{ "orders": [ <order>, … ],            // max 80, newest first (created_at DESC)
  "flags":  { "autoprint": bool, "wabot": "ask"|"instant", "keepfiles": bool },
  "wa":     <waStatus>, "agent": <agentStatus>, "tg": { "configured": bool, "username": … } }
```
Statuses included: `wa_wait, pp_preview, pay_choose, pay_wait, cash_wait, pending, approved,
printing, error, printed, rejected` (not `expired`, not `p2p_pay`).
`waStatus` (bridge): `{provider:"bridge", online, state, qr, number, printer, age}` —
`qr` non-empty only while `state="qr"` and heartbeat <150 s; (cloud):
`{provider:"cloud", online, state:"cloud"}`.
`agentStatus`: `{live: bool, age: ms|null, ts: ms|null}` (live = heartbeat <90 s; heartbeat is
the PC bridge status post and/or `agent/jobs` poll — **an Android app polling `agent/jobs`
would itself make the “agent” look live**, so Android should prefer `admin/orders` for viewing
and only call `agent/jobs` when it truly intends to print).

#### `POST admin/approve/{id}` — no body
`pending`/`error` → `approved` (+ledger, WA/TG “printing” message). If status is
`wa_wait`/`pay_choose`/`pay_wait`/`cash_wait` it behaves as cash-approve instead.
→ `{ok:true}`; unknown id → `404 {error:'Order not found'}`. Note: succeeds silently (`ok`)
even if the status did not change.

#### `POST admin/cash-approve/{id}` — no body
Cash received → `approved`, `pay_status='cash_received'` (unless already `paid`),
`pay_method='cash'`, `payment_mode='counter'`, `paid_at=now`, ledger add, WA/TG cash-ok message.
Allowed from `cash_wait, pay_wait, pay_choose, wa_wait, pending, error` (`wa_wait` is priced as
B&W × copies first; `pay_wait` cancels the Razorpay link/QR).
→ `{ok:true}`; wrong status → `409 {error:'This order is already <status>'}`; unknown → 404.

#### `POST admin/reject/{id}` — no body
From `wa_wait, pp_preview, pay_choose, pay_wait, cash_wait, pending, approved, printing, error`
→ `rejected`, customer informed (WA/TG), Razorpay cancelled if `pay_wait`, files purged,
`name/phone/wa_number/wa_chat` erased. → `{ok:true}` (also `ok` if nothing changed).

#### `POST admin/start/{id}` — no body
`pending`/`approved`/`error` → `printing` (+ledger). → `{ok:true}`.

#### `POST admin/done/{id}` — no body (admin variant)
Marks `printing`/`approved`/`printed` → `printed`; if `keepfiles` on, files kept 60 min
(`{ok:true, kept:true}`), else files purged + identity erased, `pc_deleted=2`, `srv_deleted=1`.
Other statuses → `{ok:true, ignored:true}`. This is Android's current Mark Printed.

#### `POST admin/reprint/{id}` — no body
Only while the file still exists (keep-files window): → status back to `approved`,
`printed_at`/`note` cleared, `{ok:true}`. File gone → `410 {error:'The file was already deleted
for privacy. Turn on "Keep files for reprint" before printing next time.'}`; unknown → 404.

#### `GET admin/file/{fileId}` → binary file
`content-type` from extension, `content-disposition: inline; filename="…"`, `cache-control:
no-store`. Missing → `404 {error:'File not found'|'File missing (expired?)'}`.
Same handler as `agent/file/{fileId}`.

#### `POST admin/replace-file/{fileId}` — raw body, `content-type: image/jpeg|image/png`
Overwrites the stored image (counter crop/rotate). → `{ok:true}`; else 400/404 as coded.

#### `POST admin/wa-reply` — JSON `{ "id": "<orderId>", "text": "…" }` (text ≤1000 chars)
Queues a message to that order's `wa_number`/`wa_chat` (WA or `tg:` chat) via outbox/Cloud API.
→ `{ok:true}`; empty/bad id → `400 {error:'Message is empty'}`; number erased/finished →
`404 {error:"This customer's number is no longer stored (the order was already finished)."}`.

#### `POST admin/clear` — no body → `{ok:true, removed:<file count>}`
Deletes **all** orders + files. Danger zone only.

### 2.3 Stats / statement / prices / settings

#### `GET admin/stats` (today, IST, from ledger)
```json
{ "upi":  { "amount": 0, "orders": 0 },
  "cash": { "amount": 0, "orders": 0 },
  "pages": 0, "orders": 0 }
```
(`pages` = printed pages, passport counted as sheets.)

#### `GET admin/statement?from=YYYY-MM-DD&to=YYYY-MM-DD` (IST, both days included; defaults: today)
```json
{ "rows": [ { "order_id", "ts", "amount", "copies", "pages", "paper", "color",
              "kind", "pay_method", "printed_pages" }, … ],   // newest first, max 3000
  "totals": { "orders": 0, "pages": 0, "amount": 0 },
  "from": <epoch ms>, "to": <epoch ms, exclusive = day after `to`> }
```

#### `GET admin/prices`
```json
{ "prices": { "bw", "color", "a3", "photo4x6", "passport4x6", "passportA4" },
  "labels": { "bw":"B&W per page", "color":"Color per page", "a3":"A3 multiplier",
              "photo4x6":"4x6 photo print", "passport4x6":"Passport sheet 4x6",
              "passportA4":"Passport sheet A4" } }
```
Defaults if never saved: `bw 5, color 10, a3 2, photo4x6 20, passport4x6 30, passportA4 50`.

#### `POST admin/prices` — JSON, top-level keys (any subset; missing keep current)
```json
{ "bw": 5, "color": 10, "a3": 2, "photo4x6": 20, "passport4x6": 30, "passportA4": 50 }
```
Each 0–10000, rounded to 2 dp; `a3` must be ≥1. → `{ok:true, prices:{…}}`;
invalid → `400 {error:'Invalid price for <label>'|'A3 multiplier must be 1 or more'}`.

#### `GET admin/settings` and `POST admin/settings`
POST JSON (any subset; unknown keys ignored):
```json
{ "autoprint": true, "wabot": "ask"|"instant", "keepfiles": false }
```
`autoprint`/`keepfiles` are truthiness-coerced; `wabot` is `'instant'` only if exactly
`"instant"`, else `'ask'`. **There is no shop open/closed key, no pause key, no WA message keys.**
Both GET and POST (route has no method check; non-POST just reads) return:
```json
{ "flags": { "autoprint": bool, "wabot": "ask"|"instant", "keepfiles": bool },
  "wa": <waStatus>, "agent": <agentStatus>,
  "restart": { "id", "ts", "ackTs", "pending": bool } | null }
```
`autoprint` default when never set: `true` (via `getFlags` fallback).

### 2.4 Notify / visitors / suggestions / manual upload

#### `GET admin/notify`
```json
{ "subscribers": 0,
  "last": { "id", "title", "body", "link", "ts" } | null,
  "vapidConfigured": bool }
```
#### `POST admin/notify` — JSON `{ "title": "≤90 chars", "body": "≤240 chars", "link": "/…" }`
`link` optional; kept only if `https://therajesh.shop…` or site-relative `/…`, else blanked.
→ `{ok:true, id, subscribers, vapidConfigured, push:"sending"|"not-configured"}`;
missing title/body → `400 {error:'Title and message are required'}`.
#### `POST admin/notify/clear` — no body → `{ok:true}` (deletes all announcements)

#### `GET admin/visitors`
```json
{ "total":  { "v": visits, "u": uniqueIps },
  "today":  { "v", "u" }, "week": { "v", "u" },          // IST days; week = today + previous 6
  "online": { "u" },                                      // distinct IPs, last 15 min
  "days":   [ { "date": "YYYY-MM-DD", "v", "u" }, … ],    // last 14 IST days
  "places": [ { "country", "region", "city", "v", "u" }, … ],  // top 10, 30 days
  "pages":  [ { "path", "v" }, … ],                       // top 8, 30 days
  "recent": [ { "ts", "ip", "country", "region", "city", "path" }, … ] }  // latest 60
```

#### `GET admin/suggestions`
```json
{ "suggestions": [ { "id", "message", "name", "phone", "read": 0|1, "ts" }, … ],  // latest 100
  "unread": 0 }
```
#### `POST admin/suggestions/{id}/read` · `POST admin/suggestions/{id}/delete` — no body → `{ok:true}`

#### `POST admin/manual-upload` — `multipart/form-data`
Parts: `meta` (JSON string) + one or more `files` (max 20, each ≤25 MB, extensions
`pdf jpg jpeg png webp doc docx xls xlsx ppt pptx`).
`meta` fields read by the worker:
```json
{ "name": "Counter customer", "phone": "", "color": 0|1, "copies": 1,
  "paper": "A4"|"4x6",                    // anything else → "A4" (incl. "A3")
  "kind": "doc"|"passport"|"card"|"scan", // anything else → "doc"
  "info": "…≤160 chars",
  "pay": "cash"|"upi"|"free",             // anything else → "cash"
  "hold": false,                          // true → status "pending" (held), else "approved"
  "amount": 123,                          // optional override ≥0; "free" forces 0
  "pages": [1, 3],                        // optional per-file page counts
  "duplex": true, "sides": "duplex"|"single",
  "isP2P": false, "transferMethod": "upload"|"p2p",
  "paymentMode": "counter"|"online" }     // parsed, but stored mode derives from "pay"
```
Amount defaults: passport `copies × (passport4x6|passportA4)`, 4x6 `pages×copies×photo4x6`,
else `pages×copies×(color?color:bw)`. Stored `source='counter'`,
`pay_status` = `cash_received|paid|free` by `pay`.
→ `{ok:true, id, amount, status:"approved"|"pending", totalPages, duplex, sides, paymentMode}`.
Errors: `400 {error:'Choose at least one file'|'Max 20 files'|'File type not allowed: …'|'… larger than 25 MB'|'Bad request'}`.

### 2.5 WhatsApp restart (counter → PC bridge)

#### `POST admin/wa-restart` — no body
Queues a restart command the PC bridge picks up on its next status/outbox poll.
→ `{ok:true, restart:{id, ts, ackTs:0, pending:true}, wa:<waStatus>}`;
already pending <5 min → `{ok:true, already:true, restart, wa}`;
just requested <60 s → `429 {error:'Restart was just requested. Wait a minute before trying again.', restart}`.
#### `GET admin/wa-restart` → `{ "wa": <waStatus>, "agent": <agentStatus>, "restart": {id,ts,ackTs,pending}|null }`

### 2.6 Agent print jobs

#### `GET agent/jobs`
Side effects: stamps `agent_seen` heartbeat (throttled 30 s), polls Razorpay.
→ `{ "orders": [ <order>, … ], "fast": bool }` — only `approved`, max 20, **oldest first**;
`fast=true` when any order is `pay_wait` with a payment ref (poll ~3 s).

#### `GET agent/wait?watch=jobs,cash,outbox&known=id1,id2&cash=id3&ob=123`
Long-poll, holds ≤20 s, rechecks every 800 ms. Query params: `watch` (comma list containing
`jobs`/`cash`/`outbox`), `known` (order ids already seen), `cash` (cash ids already seen),
`ob` (last outbox max id seen). → `{ "ready": bool, "ids": […], "cash": […], "ob": number }`
where `ids`/`cash` are the current active set (`wa_wait, pp_preview, pay_choose, pay_wait,
cash_wait, pending, approved, printing, error`, max 80) when watching jobs/cash, else `[]`;
`ready` = a new id/cash id appeared, or outbox grew. Client timeout must exceed 20 s
(Windows uses 35 s).

#### `POST agent/claim/{id}` — no body → `{ "claimed": bool }`
Atomic `approved → printing`; `claimed:false` means someone else took it / not approved — do not print.

#### `POST agent/printed/{id}` — no body → `{ok:true}`
From `printing`/`approved` → `printed` + `printed_at`; WA/TG “print ready” sent once;
identity erased unless `keepfiles`.

#### `POST agent/done/{id}` — JSON `{ "pc_deleted": true }`
Temp copy wiped on the printing device; server then purges files + identity
(`srv_deleted=1`), or keeps 60 min if `keepfiles` (`{ok:true, kept:true}`).
Non-printing statuses → `{ok:true, ignored:true}`.

#### `POST agent/fail/{id}` — JSON `{ "reason": "…≤200 chars stored" }` → `{ok:true}`
Only from `printing`/`approved` → `error` with `note=reason`.

#### `POST agent/pp-preview-sent/{id}` — no body
Marks WhatsApp passport preview delivered (`opts.preview_sent=true, preview_pending=false`),
unlocking customer confirm. → `{ok:true}`; not in `pp_preview` →
`409 {ok:false, error:'not waiting for preview'}`.

#### `GET agent/file/{fileId}` → binary (same as `admin/file/{fileId}`)

### 2.7 Agent WhatsApp bridge (PC bridge endpoints; listed for completeness)

Android should not normally call these — calling them impersonates the bridge (status
heartbeat, outbox consumption) and can steal messages from the PC. They are the contract a
future sole-host bridge would need.

#### `POST agent/wa/incoming`
Text-only: JSON `{from, chat, name, text, channel:"whatsapp"|"telegram"}`.
With files: `multipart/form-data`, part `meta` = JSON
`{from, chat, name, text, channel, files:[{name, mime, pages}, …]}` + `files` parts in order.
`channel` is `telegram` if `channel==="telegram"` or `chat` starts with `tg:`.
→ `{ "replies": [ "text" | { "text", "card": {shop, token, amount, url, payUrl, qrImage}, "kb": [[{text, callback_data}]] } ],
     "logs": [ "…" ] }`

#### `GET agent/wa/outbox` → `{ "messages": [ {id, to_id, text}, …≤20 ], "restart": {id, ts}|null }`
(`to_id` is a WA chat id or `tg:<chatId>`; messages >24 h are deleted.)
#### `POST agent/wa/ack` — JSON `{ "ids": [1,2,3] }` (max 50) → `{ok:true}` (deletes those outbox rows)
#### `POST agent/wa/status` — JSON `{ "state": "starting|qr|authenticated|ready|disconnected|error", "qr": "…", "number": "…", "printer": "…" }`
→ `{ok:true, restart:{id,ts}|null}`. This is the heartbeat behind `wa`/`agent` status.
#### `POST agent/wa/restart-ack` — JSON `{ "id": "<restart id>" }` → `{ok:true}`

---

## 3. Order object + statuses

Returned by `admin/orders` and `agent/jobs` (`shapeOrder` = raw DB row + derived fields +
`files` + `printOptions`). Field names exact; types as stored (SQLite integers for flags).

### 3.1 Raw columns

| Field | Meaning |
|---|---|
| `id` | 6-char order id (`[A-Z0-9]`; P2P payment records are `P2P-XXXXXX` but never appear here) |
| `token` | Display token: `WA-101…` / `TG-101…` daily counters for bot orders, else `null`/empty — show `#<token or id>` |
| `name`, `phone` | Customer name/phone (erased after print/reject/expire unless keep-files) |
| `color` | `1` colour, `0` B&W (forced 1 for 4x6/passport) |
| `copies` | Documents: copies. Passport web/manual: sheets. Passport bot: photo count |
| `amount` | Rupees (float, 2 dp) |
| `status` | See §3.4 |
| `created_at` | Epoch ms |
| `note` | Error reason / P2P note, else `null` |
| `paper` | `A4` or `4x6` (worker coerces everything else to `A4`) |
| `opts` | JSON **string**, see §3.3 |
| `source` | `web` \| `whatsapp` \| `telegram` \| `counter` \| `p2p` (payment record only) |
| `wa_number`, `wa_name`, `wa_chat` | Bot identity; `wa_chat` is WA chat id or `tg:<chatId>`; erased with identity |
| `printed_at` | Epoch ms or `null` |
| `wa_notified` | `0/1` print-ready message already sent |
| `pay_method` | `cash` \| `upi` \| `free` \| `null` (P2P local orders also use `pay_now`/`pay_at_counter`, PC-only) |
| `pay_status` | `paid` \| `cash_received` \| `free` \| `null`/empty |
| `pay_url`, `pay_ref`, `pay_intent`, `rzp_order_id`, `pay_utr`, `paid_at` | Razorpay link/QR ref, UTR/payment id, paid time |
| `pc_deleted` | `0` no, `1` agent wiped temp, `2` counter print (nothing saved) |
| `srv_deleted` | `0/1` server files purged |
| `total_pages`, `is_p2p`, `is_duplex`, `payment_mode` | Stored metadata; `payment_mode` = `counter`\|`online`\|empty |

### 3.2 Derived fields added by `shapeOrder`

```json
{ "totalPages": 0,          // passport: sheets; else stored total_pages or sum of file pages
  "sheets": 0, "photos": 0, // passport only, else 0 (photos 0 for web/manual)
  "isP2P": false, "transferMethod": "upload"|"p2p",
  "duplex": false, "sides": "single"|"duplex",
  "paymentMode": "counter"|"online"|"",
  "paymentLabel": "Pay at Counter (Cash)" | "Pay at Counter (Cash received)"
                | "Paid Online (Razorpay)" | "Online payment (not confirmed yet)" | "",
  "paymentConfirmed": false,   // pay_status in paid|cash_received|free
  "files": [ { "id": 123, "order_id": "ABC123", "name": "…", "pages": 1 }, … ],
  "printOptions": { "duplex": false, "sides": "single", "color": false, "copies": 1,
                    "paper": "A4", "kind": "doc", "orient": ["portrait", …],
                    "totalPages": 0, "sheets": 0, "photos": 0,
                    "isP2P": false, "paymentMode": "" } }
```
`files` only includes rows whose stored file still exists (`r2_key IS NOT NULL`) — an empty
`files` array on a finished order is normal (privacy purge), and blocks preview/reprint.
`printOptions.kind`: `doc` \| `passport` \| `card` \| `scan` (manual) — Windows also maps
`id`/`photo` kinds for P2P/local routing.

### 3.3 `opts` JSON-string keys (by origin; all optional)

Common: `kind`, `source`, `info` (≤160 chars display text), `totalPages`, `sheets`,
`duplex`, `sides`, `isP2P`, `paymentMode`, `orient` (per-file `portrait|landscape`).
Passport bot: `size` (`35x45|2x2|25x35|30x35|4x6`), `photos`, `sheets`, `perSheet`,
`size_pending`, `copies` (while choosing size), `preview_pending`, `preview_sent`,
`preview_confirmed`. Payment: `pay_qr_ref`. Cash Telegram alert: `cash_tg_notified`.
P2P: `p2p:true`. Parse defensively — Windows and worker both `try/catch` it.

### 3.4 Statuses

| Status | Meaning / who moves it on |
|---|---|
| `wa_wait` | Bot: file received, waiting for 1 B&W / 2 Colour / 3 Passport (or passport size if `opts.size_pending`). More files join the same order. Expires 60 min. |
| `pp_preview` | WhatsApp passport: sheet preview must be sent by PC Agent (`agent/pp-preview-sent`), then customer replies 1 confirm → `pay_choose`, 2 → back to `wa_wait` size choice, 0 → `rejected`. Expires 60 min. |
| `pay_choose` | Bot: mode chosen + priced + token issued, waiting for 1 UPI / 2 Cash. Expires 60 min. |
| `pay_wait` | UPI link/QR sent, waiting for Razorpay payment (webhook/poll → `approved` if autoprint, else `pending`; customer can switch to cash → `cash_wait`). Expires 60 min (bot). |
| `cash_wait` | Pay at counter: **never auto-prints**; owner Cash Received (`admin/cash-approve`) → `approved`, or Reject. Expires ~100 min (file lifetime). |
| `pending` | Web/manual-held order waiting for counter Approve (or paid with autoprint off). Unpaid web `pending` expires 60 min. |
| `approved` | Released to printer — the only status in `agent/jobs`; agent claims it. |
| `printing` | Claimed by an agent (`agent/claim` or `admin/start`). |
| `printed` | Print sent/done; files purged or kept 60 min for reprint (`keepfiles`). |
| `error` | Print failed (`agent/fail`, reason in `note`); Retry = approve again. |
| `rejected` | Cancelled by shop/customer; files + identity erased. |
| `expired` | Timed out unpaid/unanswered; files + identity erased. Not returned by `admin/orders`. |
| `p2p_pay` | Worker payment record for a P2P order only; files/order live on the PC. Not returned by `admin/orders`/`agent/jobs`. |

Typical flows: web UPI `pending → (paid) approved → printing → printed`;
web cash `cash_wait → approved → printing → printed`;
bot `wa_wait → (pp_preview) → pay_choose → pay_wait|cash_wait → approved → printing → printed`.

---

## 4. Bottom line for planning

1. **Pure-API parity is large**: queue rules/KPIs, counter cards (announce, manual, statement,
   prices, rules, visitors, suggestions, clear), WA/TG status + restart + reply, reprint,
   settings flags, stats — all **add-via-api** once `Api.java` supports JSON/multipart/long-poll.
2. **Native Android work**: full viewer + thumbnails, notification actions/tile, print-attribute
   wiring + claim lifecycle, passport sheet builder (+ background removal), signature stamp,
   boot receiver, APK update flow.
3. **Hard blockers needing PC or worker changes**: silent auto-print, running the WhatsApp
   linked-device bot, Telegram bot hosting, shop open/closed + pause of the PC, custom bot
   messages/report sending, P2P order visibility/receiving alongside the PC, WhatsApp passport
   preview delivery, office-file conversion. Do not promise these from Android alone.
