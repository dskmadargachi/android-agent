'use strict';
/*  wa-baileys.js  –  Android copy of windows-agent-v228/wa-baileys.js (only the
 *  linked-device name below differs). Keep the two in sync when the PC one changes.
 *  WhatsApp through Baileys (no Chrome / no browser).
 *  It looks like the small part of whatsapp-web.js that local-print-server.js uses, so the rest of the bot (onMessage, sendReply,
 *  outbox, password-PDF flow …) did not have to change:
 *     client.on('qr' | 'authenticated' | 'ready' | 'disconnected' | 'auth_failure' | 'message')
 *     client.initialize() · sendMessage(chatId, text | MessageMedia, {caption}) · getNumberId() · getContactLidAndPhone() · logout() · destroy() · info.wid.user
 *  Chat ids keep the old shape: "<digits>@c.us" for phone chats ("@lid" stays "@lid"), so ids already queued in the website's outbox still work.
 */
const fs = require('fs');
try { require('dns').setDefaultResultOrder('ipv4first'); } catch {} // IPv6 ETIMEDOUT on shop network: prefer IPv4
const path = require('path');
const { EventEmitter } = require('events');

class MessageMedia {                                   // same constructor as whatsapp-web.js: (mimetype, base64 data, filename)
  constructor(mimetype, data, filename) { this.mimetype = mimetype; this.data = data; this.filename = filename; }
}

const silent = { level: 'silent', child() { return silent; }, trace() {}, debug() {}, info() {}, warn() {}, error() {}, fatal() {} };   // Baileys is very chatty

// Baileys 7 declares engines node>=20, but the phone runs embedded Node
// 18.20.4 (nodejs-mobile). Desktop Node 18.20.4 has most globals Baileys
// touches at import time (globalThis.crypto.subtle, atob, URL.canParse),
// but an Android libnode build may differ, and a few Node 20+ helpers are
// genuinely absent on 18 (Array#toSorted, Promise.withResolvers,
// Object.groupBy). Install small polyfills BEFORE importing Baileys so a
// missing global cannot kill the import with a bare "error" status.
function installNode18Polyfills(log) {
  const added = [];
  try {
    // Baileys media upload uses os.tmpdir(); Android /tmp is unwritable.
    // main.js sets TMPDIR to an app-private dir before import - make
    // os.tmpdir() honour it even if libuv ignored the env var.
    const os = require('os');
    const want = process.env.TMPDIR || process.env.TEMP || process.env.TMP;
    if (want && want !== '/tmp' && os.tmpdir() !== want) {
      try { fs.mkdirSync(want, { recursive: true }); } catch {}
      os.tmpdir = () => want;
      added.push('os.tmpdir(app-private)');
    }
  } catch {}
  // whatsapp-rust-bridge does new TextDecoder('utf-8',{ignoreBOM:true,fatal:true})
  // at import. nodejs-mobile is compiled without ICU and throws on fatal:true,
  // killing Baileys import before QR. Wrap TextDecoder: delegate to native
  // without fatal, validate UTF-8 ourselves when fatal was requested.
  try {
    const NativeTD = globalThis.TextDecoder;
    let fatalOk = false;
    try { new NativeTD('utf-8', { ignoreBOM: true, fatal: true }); fatalOk = true; } catch {}
    if (!fatalOk) {
      const validUtf8 = (b, allowIncomplete) => {
        for (let i = 0; i < b.length;) {
          const c = b[i];
          if (c < 0x80) { i++; continue; }
          let need, min;
          if ((c & 0xe0) === 0xc0) { need = 1; min = 0x80; }
          else if ((c & 0xf0) === 0xe0) { need = 2; min = 0x800; }
          else if ((c & 0xf8) === 0xf0) { need = 3; min = 0x10000; }
          else return -1;
          if (i + need >= b.length) return allowIncomplete ? i : -1;
          let cp = c & (0x7f >> (need + 1));
          for (let j = 1; j <= need; j++) {
            if ((b[i + j] & 0xc0) !== 0x80) return -1;
            cp = (cp << 6) | (b[i + j] & 0x3f);
          }
          if (cp < min || cp > 0x10ffff || (cp >= 0xd800 && cp <= 0xdfff)) return -1;
          i += need + 1;
        }
        return b.length;
      };
      class TextDecoderNoICU {
        constructor(label = 'utf-8', opts = {}) {
          this.encoding = String(label).toLowerCase();
          this.fatal = !!(opts && opts.fatal);
          this.ignoreBOM = !!(opts && opts.ignoreBOM);
          this._pending = new Uint8Array(0);
          try { this._inner = new NativeTD(label, { ignoreBOM: this.ignoreBOM }); }
          catch { this._inner = new NativeTD('utf-8'); }
        }
        decode(input, opts = {}) {
          if (input === undefined) { this._pending = new Uint8Array(0); return ''; }
          let bytes = input instanceof Uint8Array ? input
            : ArrayBuffer.isView(input) ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
            : new Uint8Array(input);
          if (this._pending.length) { const m = new Uint8Array(this._pending.length + bytes.length); m.set(this._pending); m.set(bytes, this._pending.length); bytes = m; this._pending = new Uint8Array(0); }
          const stream = !!(opts && opts.stream);
          if (this.fatal && /utf-?8/.test(this.encoding)) {
            const ok = validUtf8(bytes, stream);
            if (ok < 0) throw new TypeError('The encoded data was not valid for encoding utf-8');
            if (stream && ok < bytes.length) { this._pending = bytes.slice(ok); bytes = bytes.slice(0, ok); }
          }
          let out = this._inner.decode(bytes);
          if (!this.ignoreBOM && out.charCodeAt(0) === 0xfeff) out = out.slice(1);
          return out;
        }
      }
      Object.defineProperty(globalThis, 'TextDecoder', { value: TextDecoderNoICU, configurable: true, writable: true });
      added.push('TextDecoder(fatal,no-ICU)');
    }
    if (typeof globalThis.TextEncoder !== 'function') {
      globalThis.TextEncoder = class { encode(s = '') { return new Uint8Array(Buffer.from(String(s), 'utf8')); }
        encodeInto(s, view) { const b = this.encode(s); const n = Math.min(b.length, view.length); view.set(b.subarray(0, n)); return { read: String(s).length, written: n }; } };
      added.push('TextEncoder');
    }
  } catch (e) { if (log) log('⚠️ TextDecoder polyfill failed: ' + e.message); }
  try {
    // ALWAYS use Node's webcrypto, not whatever partial global the Android
    // libnode build exposes: Baileys captures globalThis.crypto.subtle at
    // import and derivePairingCodeKey() (PBKDF2) depends on it. A subtle
    // that exists but mis-derives would make every pairing code invalid.
    const wc = require('crypto').webcrypto;
    if (wc && wc.subtle && globalThis.crypto !== wc) {
      Object.defineProperty(globalThis, 'crypto', { value: wc, configurable: true, writable: true });
      added.push('crypto(webcrypto)');
    }
  } catch {}
  try {
    if (typeof globalThis.atob !== 'function') { globalThis.atob = (s) => Buffer.from(String(s), 'base64').toString('binary'); added.push('atob'); }
    if (typeof globalThis.btoa !== 'function') { globalThis.btoa = (s) => Buffer.from(String(s), 'binary').toString('base64'); added.push('btoa'); }
  } catch {}
  try {
    if (typeof URL.canParse !== 'function') { URL.canParse = (u, b) => { try { new URL(u, b); return true; } catch { return false; } }; added.push('URL.canParse'); }
  } catch {}
  try {
    const A = Array.prototype;
    if (!A.toSorted) { A.toSorted = function (f) { return [...this].sort(f); }; added.push('Array#toSorted'); }
    if (!A.toReversed) { A.toReversed = function () { return [...this].reverse(); }; added.push('Array#toReversed'); }
    if (!A.toSpliced) { A.toSpliced = function (...a) { const c = [...this]; c.splice(...a); return c; }; added.push('Array#toSpliced'); }
    if (!A.findLast) { A.findLast = function (f, t) { for (let i = this.length - 1; i >= 0; i--) if (f.call(t, this[i], i, this)) return this[i]; return undefined; }; added.push('Array#findLast'); }
    if (!A.findLastIndex) { A.findLastIndex = function (f, t) { for (let i = this.length - 1; i >= 0; i--) if (f.call(t, this[i], i, this)) return i; return -1; }; added.push('Array#findLastIndex'); }
    if (!Array.fromAsync) { Array.fromAsync = async function (src, mapFn, thisArg) { const out = []; for await (const v of src) out.push(mapFn ? await mapFn.call(thisArg, v, out.length) : v); return out; }; added.push('Array.fromAsync'); }
  } catch {}
  try {
    if (!Promise.withResolvers) {
      Promise.withResolvers = function () { let resolve, reject; const promise = new Promise((res, rej) => { resolve = res; reject = rej; }); return { promise, resolve, reject }; };
      added.push('Promise.withResolvers');
    }
    if (!Object.groupBy) {
      Object.groupBy = function (items, cb) { const o = Object.create(null); let i = 0; for (const v of items) { const k = cb(v, i++); (o[k] || (o[k] = [])).push(v); } return o; };
      added.push('Object.groupBy');
    }
    if (typeof Map !== 'undefined' && !Map.groupBy) {
      Map.groupBy = function (items, cb) { const m = new Map(); let i = 0; for (const v of items) { const k = cb(v, i++); if (!m.has(k)) m.set(k, []); m.get(k).push(v); } return m; };
      added.push('Map.groupBy');
    }
  } catch {}
  try {
    if (typeof Symbol.dispose !== 'symbol') { Symbol.dispose = Symbol.for('Symbol.dispose'); added.push('Symbol.dispose'); }
    if (typeof Symbol.asyncDispose !== 'symbol') { Symbol.asyncDispose = Symbol.for('Symbol.asyncDispose'); added.push('Symbol.asyncDispose'); }
  } catch {}
  if (added.length && log) log('🧩 Node 18 polyfills installed before Baileys import:', added.join(', '));
  return added;
}

// whatsapp-rust-bridge (Baileys 7 dependency) silently swallows WASM init
// failures (tryInit catch -> wasm stays undefined) and only blows up later
// inside the noise handshake. Probe WASM here, before the import, so the
// log/status say exactly what the phone's V8 can and cannot do. If SIMD
// validates but does not compile on this CPU/V8, force the non-SIMD build
// (the bridge reads this env var once, at import time).
function wasmPreflight(log) {
  const info = { webAssembly: typeof WebAssembly !== 'undefined', compile: false, simdValidate: false, simdCompile: false, forcedNoSimd: false };
  try {
    // (module (func (result i32) i32.const 42)) - smallest useful probe
    const probe = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 96, 0, 1, 127, 3, 2, 1, 0, 7, 7, 1, 3, 102, 111, 111, 0, 0, 10, 6, 1, 4, 0, 65, 42, 11]);
    const inst = new WebAssembly.Instance(new WebAssembly.Module(probe), {});
    info.compile = !!(inst.exports.foo && inst.exports.foo() === 42);
  } catch (e) { info.compileError = e.message; }
  try {
    const simdProbe = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 96, 0, 1, 123, 3, 2, 1, 0, 10, 10, 1, 8, 0, 65, 0, 253, 15, 253, 98, 11]);
    info.simdValidate = WebAssembly.validate(simdProbe);
    if (info.simdValidate) { new WebAssembly.Module(simdProbe); info.simdCompile = true; }
  } catch (e) { info.simdError = e.message; }
  if (info.simdValidate && !info.simdCompile) {
    process.env.WHATSAPP_RUST_BRIDGE_FORCE_NOSIMD = '1';
    info.forcedNoSimd = true;
  }
  if (log) log('🧪 WASM preflight:', JSON.stringify(info));
  return info;
}

let _B = null;
let _wasmInfo = null;
async function loadBaileys(log) {                      // dynamic import: works for both the CommonJS (6.x) and ESM-only (7.x) builds
  if (_B) return _B;
  installNode18Polyfills(log);
  _wasmInfo = wasmPreflight(log);
  if (log) log('📦 loading Baileys (Node ' + process.version + ', ' + process.platform + '/' + process.arch + ')…');
  let m;
  try { m = await import('@whiskeysockets/baileys'); }
  catch (e) {
    // Keep the original message (module name / missing global) - it is the
    // single most useful diagnostic and used to be hidden by the UI.
    const err = new Error('Baileys import failed: ' + ((e && e.message) || e));
    err.cause = e; err.stage = 'import-baileys';
    throw err;
  }
  // Crypto self-test (pairing depends on it): PBKDF2 derivePairingCodeKey
  // must match Node pbkdf2Sync, Curve shared key must agree both ways, and
  // baileys-core md5 known-answer. Any mismatch = pairing code can never link.
  try {
    const nodeCrypto = require('crypto');
    const salt = Buffer.from('0123456789abcdef0123456789abcdef');
    const derived = await m.derivePairingCodeKey('ABCD1234', salt);
    const expect = nodeCrypto.pbkdf2Sync('ABCD1234', salt, 2 << 16, 32, 'sha256');
    if (!Buffer.from(derived).equals(expect)) throw new Error('PBKDF2 derivePairingCodeKey mismatch');
    if (m.Curve && m.Curve.generateKeyPair) {
      const a = m.Curve.generateKeyPair(), b = m.Curve.generateKeyPair();
      const s1 = Buffer.from(m.Curve.sharedKey(a.private, b.public));
      const s2 = Buffer.from(m.Curve.sharedKey(b.private, a.public));
      if (!s1.equals(s2) || s1.length !== 32) throw new Error('Curve sharedKey mismatch');
    }
    try {
      const core = await import('baileys-core');
      if (core.md5) {
        const hex = Buffer.from(core.md5(Buffer.from('abc'))).toString('hex');
        if (hex !== '900150983cd24fb0d6963f7d28e17f72') throw new Error('baileys-core md5 mismatch');
      }
    } catch (e) { if (!/Cannot find|ERR_MODULE_NOT_FOUND/.test(e.message)) throw e; }
    if (log) log('🧪 crypto self-test OK (PBKDF2 + Curve + md5), Baileys ' + (() => { try { return require('@whiskeysockets/baileys/package.json').version; } catch { return '?'; } })());
  } catch (e) {
    const err = new Error('crypto self-test failed on this phone: ' + ((e && e.message) || e));
    err.cause = e; err.stage = 'crypto-selftest';
    throw err;
  }
  const d = m.default && (typeof m.default === 'object' || typeof m.default === 'function') ? m.default : {};
  const pick = (k) => (m[k] !== undefined ? m[k] : d[k]);
  const make = typeof m.makeWASocket === 'function' ? m.makeWASocket : typeof m.default === 'function' ? m.default : (d.makeWASocket || d.default);
  if (typeof make !== 'function') throw new Error('Baileys loaded, but makeWASocket was not found – check the installed version');
  _B = {
    make,
    useMultiFileAuthState: pick('useMultiFileAuthState'),
    fetchLatestBaileysVersion: pick('fetchLatestBaileysVersion'),
    fetchLatestWaWebVersion: pick('fetchLatestWaWebVersion'),
    Browsers: pick('Browsers'),
    DisconnectReason: pick('DisconnectReason') || { loggedOut: 401, restartRequired: 515 },
    downloadMediaMessage: pick('downloadMediaMessage'),
    normalizeMessageContent: pick('normalizeMessageContent') || ((x) => x),
  };
  return _B;
}

const digitsOf = (jid) => String(jid || '').split('@')[0].split(':')[0].replace(/\D/g, '');
const fromJid = (jid) => String(jid || '').replace(/@s\.whatsapp\.net$/, '@c.us');                // Baileys -> the id style the bot already knows
const toJid = (id) => { id = String(id || ''); if (/@c\.us$/.test(id)) return id.replace(/@c\.us$/, '@s.whatsapp.net'); return id.includes('@') ? id : digitsOf(id) + '@s.whatsapp.net'; };

class BaileysClient extends EventEmitter {
  constructor(opt = {}) {
    super();
    this.authDir = opt.authDir;
    this.log = opt.log || (() => {});
    this.sock = null; this.info = null; this._dead = false; this._seen = new Set(); this._starting = null; this._pendingKeys = new Map(); this._presenceTimer = null;
    this._registered = false; this._qrSeen = false; this._consec428 = 0; this._forceFreshVersion = false; this._pairingPhone = ''; this._pairingBusy = false; this.pairingCode = ''; this._stalePairing = false;
  }

  async initialize() { if (!this._starting) this._starting = this._start().finally(() => { this._starting = null; }); await this._starting; }

  async _start() {
    if (this._dead) return;
    const B = await loadBaileys(this.log);
    this.log('🔐 loading WhatsApp auth state from ' + this.authDir);
    fs.mkdirSync(this.authDir, { recursive: true });
    let state, saveCreds;
    try { ({ state, saveCreds } = await B.useMultiFileAuthState(this.authDir)); }
    catch (e) { const err = new Error('auth state failed: ' + ((e && e.message) || e)); err.cause = e; err.stage = 'auth-state'; throw err; }
    this._registered = !!(state && state.creds && state.creds.registered);
    this._stalePairing = !this._registered && !!(state && state.creds && (state.creds.me || state.creds.pairingCode));
    this.log('🔐 auth state ready (registered=' + this._registered + (this._stalePairing ? ', stale pairing attempt found' : '') + ')');
    // fetchLatestBaileysVersion has NO timeout of its own: on a phone where
    // raw.githubusercontent.com DNS/TLS stalls, initialize() would hang
    // forever in "starting" and no QR would ever appear. Cap it and fall
    // back to the library's built-in version.
    let version;
    const versionCachePath = require('path').join(require('path').dirname(this.authDir), 'wa-version-cache.json');
    let cachedVersion = null, cachedAt = 0;
    try { const c = JSON.parse(fs.readFileSync(versionCachePath, 'utf8')); if (Array.isArray(c.version)) { cachedVersion = c.version; cachedAt = c.at || 0; } } catch {}
    const forceFresh = this._forceFreshVersion && (Date.now() - cachedAt > 6 * 3600 * 1000);
    // fetchLatestBaileysVersion can lag the real WA Web revision, and a stale
    // revision makes WhatsApp reject new-device linking ("Couldn't link
    // device") even with the correct pairing code. Prefer the live WA Web
    // revision; fall back to the Baileys one only if that fetch fails.
    for (const [label, fn] of [['WA Web', B.fetchLatestWaWebVersion], ['Baileys', B.fetchLatestBaileysVersion]]) {
      if (typeof fn !== 'function') continue;
      try {
        const r = await Promise.race([
          fn(),
          new Promise((_, rej) => setTimeout(() => rej(new Error('version fetch timed out after 8s')), 8000)),
        ]);
        if (r && r.version && r.isLatest) { version = r.version; this._forceFreshVersion = false; try { fs.writeFileSync(versionCachePath, JSON.stringify({ version, at: Date.now() })); } catch {} this.log('🌐 WA version ' + version.join('.') + ' (' + label + ', latest)'); break; }
        if (r && r.version && !version && label === 'Baileys' && !cachedVersion) version = r.version;
        this.log('⚠️  ' + label + ' version not latest' + (r && r.error ? ' (' + (r.error.message || r.error) + ')' : ''));
      } catch (e) { this.log('⚠️  ' + label + ' version fetch failed (' + e.message + ')'); }
    }
    if (!version && cachedVersion && !forceFresh) { version = cachedVersion; this.log('🌐 WA version ' + version.join('.') + ' (cached live version, fetch failed - not dropping to old built-in)'); }
    if (!version) this.log('⚠️  using built-in WA version');
    this.log('🔌 creating WhatsApp socket (wss://web.whatsapp.com)…');
    let sock;
    try { sock = B.make({
      auth: state, ...(version ? { version } : {}), logger: silent, browser: (B.Browsers && B.Browsers.ubuntu) ? B.Browsers.ubuntu('Chrome') : ['Ubuntu', 'Chrome', '22.04.4'],   // standard tuple: custom OS name can make WhatsApp reject pairing-code linking
      printQRInTerminal: false, markOnlineOnConnect: true, syncFullHistory: false, generateHighQualityLinkPreview: false,
      connectTimeoutMs: 30000, keepAliveIntervalMs: 20000, retryRequestDelayMs: 2000, maxMsgRetryCount: 5,
    }); }
    catch (e) { const err = new Error('makeWASocket failed: ' + ((e && e.message) || e)); err.cause = e; err.stage = 'make-socket'; throw err; }
    this.sock = sock; this._qrSeen = false;
    this.log('🔌 socket created - waiting for connection / QR');
    sock.ev.on('creds.update', saveCreds);
    sock.ev.on('connection.update', (u) => {
      if (sock !== this.sock || this._dead) return;
      const { connection, lastDisconnect, qr } = u || {};
      if (qr) { this._qrSeen = true; this.emit('qr', qr); this._maybePairing(); }   // QR = socket is up, pairing-code request can go out
      if (connection === 'open') {
        const id = (sock.user && sock.user.id) || '';
        this.info = { wid: { user: digitsOf(id) } };
        this.sendPresenceAvailable();   // v2.22: online presence -> customer gets double tick (delivered)
        if (this._presenceTimer) clearInterval(this._presenceTimer);
        this._presenceTimer = setInterval(() => this.sendPresenceAvailable(), 45000);
        if (this._presenceTimer.unref) this._presenceTimer.unref();
        this._registered = true; this._consec428 = 0; this._pairingPhone = ''; this.pairingCode = '';
        this.emit('authenticated'); this.emit('ready');
      }
      if (connection === 'close') {
        this.info = null;
        if (this._presenceTimer) { clearInterval(this._presenceTimer); this._presenceTimer = null; }
        const derr = lastDisconnect && lastDisconnect.error;
        const code = derr && derr.output && derr.output.statusCode;
        // Keep the real reason (DNS/TLS/handshake message), not just the
        // numeric code - "code undefined" told the owner nothing.
        const detail = 'code ' + code + (derr && derr.message ? ': ' + derr.message : '')
          + (derr && derr.cause && derr.cause.message ? ' (cause: ' + derr.cause.message + ')' : '');
        this.log('🔌 connection closed - ' + detail);
        if (code === 428) { this._consec428++; if (this._consec428 >= 2) this._forceFreshVersion = true; } else if (code !== 408) this._consec428 = 0;
        if (code === B.DisconnectReason.loggedOut) { this._registered = false; this._wipeAuth(); this.emit('disconnected', 'LOGOUT (' + detail + ')', { code, registered: false, qrSeen: this._qrSeen }); return; }
        if (code === B.DisconnectReason.restartRequired) { this.initialize().catch((e) => this.emit('disconnected', e.message, { code, registered: this._registered })); return; }
        this.emit('disconnected', detail, { code, registered: this._registered, qrSeen: this._qrSeen });
      }
    });
    sock.ev.on('messages.upsert', ({ messages, type }) => {
      if (sock !== this.sock || this._dead || type !== 'notify') return;
      for (const m of messages || []) {
        let msg = null;
        try { msg = this._wrap(B, sock, m); } catch (e) { this.log('⚠️  could not read a message: ' + e.message); }
        if (msg) { this.sendSeen(msg).catch(() => {}); this.emit('message', msg); }   // v2.22: blue tick, async - never delays the reply
      }
    });
  }


  // Pairing-code login (no QR scan): owner enters the shop WhatsApp number,
  // Baileys returns an 8-char code, owner types it in WhatsApp > Linked
  // devices > Link with phone number instead. Only for an unregistered
  // (not yet paired) session; the request needs a live socket, so before
  // the first QR it is queued and sent as soon as the QR arrives.
  static normalizePairingPhone(raw) {
    let d = String(raw || '').replace(/\D/g, '');
    if (d.startsWith('00')) d = d.slice(2);
    if (d.length === 11 && d.startsWith('0')) d = '91' + d.slice(1);   // Indian number with trunk 0
    if (d.length === 10) d = '91' + d;                                  // bare Indian mobile
    return d;
  }
  async requestPairingCode(rawPhone) {
    const phone = BaileysClient.normalizePairingPhone(rawPhone);
    if (!/^\d{11,15}$/.test(phone)) throw new Error('Enter the WhatsApp number with country code, e.g. 91XXXXXXXXXX');
    if (this.info || this._registered) throw new Error('WhatsApp is already paired on this phone. Logout first if you want to pair again.');
    this._pairingPhone = phone;
    this.log('🔢 pairing code requested for +' + phone.slice(0, 4) + '…' + phone.slice(-2));
    if (this.sock && this._qrSeen) return this._doPairing();
    return { pending: true, phone };   // sent on first QR (see _maybePairing)
  }
  _maybePairing() {
    // QR rotates every ~20-60s. NEVER re-request on a later QR: a second
    // requestPairingCode() generates a new code and invalidates the one
    // already shown/being typed -> "Couldn't link device".
    if (!this._pairingPhone || this.pairingCode || this._registered || this.info) return;
    this._doPairing().catch(() => {});   // error already emitted/logged
  }
  async _doPairing() {
    if (this.pairingCode) return { code: this.pairingCode, phone: this._pairingPhone || phone };
    if (this._pairingBusy) return { pending: true, phone: this._pairingPhone };
    const sock = this.sock, phone = this._pairingPhone;
    if (!sock || typeof sock.requestPairingCode !== 'function') {
      const e = new Error('Pairing code is not supported by this Baileys build');
      this.emit('pairing-error', e.message); throw e;
    }
    this._pairingBusy = true;
    try {
      let timer;
      const code = await Promise.race([
        sock.requestPairingCode(phone),
        new Promise((_, rej) => { timer = setTimeout(() => rej(new Error('pairing code request timed out after 20s')), 20000); if (timer.unref) timer.unref(); }),
      ]).finally(() => clearTimeout(timer));
      const clean = String(code || '').replace(/[^A-Za-z0-9]/g, '').toUpperCase();
      if (clean.length !== 8) throw new Error('WhatsApp returned an unexpected pairing code');
      this.pairingCode = clean;
      this._pairingPhone = '';   // one code per socket; QR rotation must not re-request
      this.log('🔢 pairing code ready (enter it in WhatsApp > Linked devices > Link with phone number)');
      this.emit('pairing-code', clean, phone);
      return { code: clean, phone };
    } catch (e) {
      const msg = 'Pairing code failed: ' + ((e && e.message) || e);
      this.log('❌ ' + msg);
      this.emit('pairing-error', msg);
      throw new Error(msg);
    } finally { this._pairingBusy = false; }
  }

  // Baileys message -> the small whatsapp-web.js style object that onMessage() reads
  _wrap(B, sock, m) {
    if (!m || !m.key || !m.message) return null;
    const id = m.key.id;
    if (id) { if (this._seen.has(id)) return null; this._seen.add(id); if (this._seen.size > 2000) this._seen.delete(this._seen.values().next().value); }   // V2.40 cap 2000: big bursts/reconnect replay must not evict recent ids
    const jid = m.key.remoteJid || '';
    const alt = m.key.remoteJidAlt || m.key.senderPn || '';                                         // the phone jid when the chat id is a privacy "@lid"
    const c = B.normalizeMessageContent(m.message) || {};
    let type = 'unknown', body = '', media = null;
    if (c.conversation != null) { type = 'chat'; body = c.conversation; }
    else if (c.extendedTextMessage) { type = 'chat'; body = c.extendedTextMessage.text || ''; }
    else if (c.imageMessage) { type = 'image'; body = c.imageMessage.caption || ''; media = c.imageMessage; }
    else if (c.documentMessage) { type = 'document'; body = c.documentMessage.caption || ''; media = c.documentMessage; }
    else if (c.audioMessage) { type = 'audio'; media = c.audioMessage; }   // v2.26 voice note (ptt) / audio -> Gemini help
    const self = this;
    return {
      from: fromJid(jid), _key: m.key, fromMe: !!m.key.fromMe, isStatus: jid === 'status@broadcast', type, body, hasMedia: !!media, ptt: !!(media && media.ptt), seconds: (media && media.seconds) || 0, mimetype: (media && media.mimetype) || '',
      async getContact() {
        let number = '';
        if (/@s\.whatsapp\.net$/.test(jid)) number = digitsOf(jid);
        else if (/@s\.whatsapp\.net$/.test(alt)) number = digitsOf(alt);
        else { const r = await self.getContactLidAndPhone([jid]).catch(() => null); number = (r && r[0] && r[0].pn) || ''; }
        return { number, pushname: m.pushName || '', name: m.pushName || '', id: { _serialized: fromJid(jid) } };
      },
      async downloadMedia() {
        if (!media) return null;
        const buf = await B.downloadMediaMessage(m, 'buffer', {}, { logger: silent, reuploadRequest: sock.updateMediaMessage });
        return { buf: Buffer.isBuffer(buf) ? buf : Buffer.from(buf), mimetype: media.mimetype || '', filename: media.fileName || '' };   // v2.8: no base64 round-trip
      },
    };
  }

  // v2.22 ticks: presence available = double tick (delivered); readMessages = blue tick (seen)
  async sendPresenceAvailable() {
    try { if (this.sock && this.info && this.sock.sendPresenceUpdate) await this.sock.sendPresenceUpdate('available'); } catch {}
  }
  async sendSeen(msgOrChat) {
    if (!this.sock || !this.sock.readMessages) return;
    let keys = [];
    if (msgOrChat && msgOrChat._key) {
      const k = msgOrChat._key;
      if (k.fromMe || k.remoteJid === 'status@broadcast') return;
      keys = [k];
      const arr = this._pendingKeys.get(k.remoteJid) || [];
      arr.push(k); if (arr.length > 20) arr.splice(0, arr.length - 20);
      this._pendingKeys.set(k.remoteJid, arr);
    } else if (typeof msgOrChat === 'string') {
      keys = this._pendingKeys.get(toJid(msgOrChat)) || [];
    }
    if (!keys.length) return;
    this.sendPresenceAvailable().catch(() => {});
    await this.sock.readMessages(keys);
  }

  async sendMessage(chatId, content, opts = {}) {
    if (!this.sock || !this.info) throw new Error('WhatsApp is not connected');
    const jid = toJid(chatId);
    if (content instanceof MessageMedia) {
      const buf = Buffer.from(content.data, 'base64');
      const r = /^image\//.test(content.mimetype)
        ? await this.sock.sendMessage(jid, { image: buf, mimetype: content.mimetype, caption: opts.caption || '' })
        : await this.sock.sendMessage(jid, { document: buf, mimetype: content.mimetype, fileName: content.filename || 'file', caption: opts.caption || '' });
      this.sendSeen(chatId).catch(() => {});   // v2.22: blue tick again after reply
      return r;
    }
    const r = await this.sock.sendMessage(jid, { text: String(content == null ? '' : content) });
    this.sendSeen(chatId).catch(() => {});
    return r;
  }

  async getNumberId(digits) {                                                                       // { _serialized } for a registered number, else null
    if (!this.sock || !this.info) throw new Error('WhatsApp is not connected');
    const r = await this.sock.onWhatsApp(String(digits).replace(/\D/g, '') + '@s.whatsapp.net');
    const x = Array.isArray(r) ? r[0] : null;
    return x && x.exists ? { _serialized: fromJid(x.jid) } : null;
  }

  async getContactLidAndPhone(lids) {                                                               // [{ lid, pn }] – only works when this Baileys version keeps a LID map
    const map = this.sock && this.sock.signalRepository && this.sock.signalRepository.lidMapping;
    if (!map || typeof map.getPNForLID !== 'function') return [];
    const out = [];
    for (const lid of lids || []) { try { const pn = await map.getPNForLID(lid); out.push({ lid, pn: digitsOf(pn) }); } catch { out.push({ lid, pn: '' }); } }
    return out;
  }

  _wipeAuth() {                                                                                     // only ever our own "baileys-auth" folder
    try { if (path.basename(this.authDir) === 'baileys-auth') fs.rmSync(this.authDir, { recursive: true, force: true }); } catch {}
  }
  async resetAuth() {   // fresh-login wipe for an UNREGISTERED session; never sock.logout() here
    const s = this.sock; this.sock = null; this._dead = true;
    try { if (s && s.ev && s.ev.removeAllListeners) s.ev.removeAllListeners(); } catch {}
    try { if (s) s.end(undefined); } catch {}
    this._registered = false; this._pairingPhone = ''; this.pairingCode = ''; this._stalePairing = false;
    this._wipeAuth();
  }
  async logout() { try { if (this.sock) await this.sock.logout(); } catch {} this._registered = false; this._pairingPhone = ''; this.pairingCode = ''; this._wipeAuth(); }
  async destroy() {
    this._dead = true;
    if (this._presenceTimer) { clearInterval(this._presenceTimer); this._presenceTimer = null; }
    const s = this.sock; this.sock = null;
    try { if (s && s.ev && s.ev.removeAllListeners) s.ev.removeAllListeners(); } catch {}
    try { if (s) s.end(undefined); } catch {}
  }
}

module.exports = { BaileysClient, MessageMedia, installNode18Polyfills, wasmPreflight };
