'use strict';
/* Mock end-to-end test for ../js/main.js - no real WhatsApp, no real website.
 * A stub Baileys emits qr/ready/customer messages; a local HTTP server plays
 * rajeshshop.in (/api/agent/wa/status|incoming|outbox|ack|wait).
 * Run:  node test/run-mock-test.js     (use Node 18.20.4 to match Android)
 * Asserts: status heartbeat with QR, incoming multipart + replies (incl. plain
 * UPI QR image for a payment card), voice-note fallback, password-PDF ask/unlock,
 * outbox send + ack (tg: left queued), control.json send + stop (clean exit).
 */
const fs = require('fs');
const http = require('http');
const path = require('path');
const { spawn } = require('child_process');

const ROOT = path.join(__dirname, '..');
const WORK = path.join(__dirname, '.tmp-test');
fs.rmSync(WORK, { recursive: true, force: true });
fs.mkdirSync(path.join(WORK, 'bridge'), { recursive: true });
fs.copyFileSync(path.join(ROOT, 'js', 'main.js'), path.join(WORK, 'main.js'));
for (const f of ['pdf-unlock.js','sig-verify.js','pdf-verify-core.js','pdf-trust-store.js']) fs.copyFileSync(path.join(ROOT, 'js', f), path.join(WORK, f));
fs.copyFileSync(path.join(__dirname, 'stub-wa-baileys.js'), path.join(WORK, 'wa-baileys.js'));
try { fs.symlinkSync(path.join(ROOT, 'js', 'node_modules'), path.join(WORK, 'node_modules'), 'dir'); } catch {}

const seen = { status: [], incoming: [], ack: [], outboxHits: 0, urls: [] };
const server = http.createServer((req, res) => {
  const chunks = [];
  req.on('data', (c) => chunks.push(c));
  req.on('end', () => {
    const body = Buffer.concat(chunks);
    const json = (o) => { res.writeHead(200, { 'content-type': 'application/json' }); res.end(JSON.stringify(o)); };
    seen.urls.push(req.url);
    if (req.headers['x-agent-key'] !== 'test-key') { res.writeHead(401); return res.end('{}'); }
    if (req.url === '/api/agent/wa/status') { seen.status.push(JSON.parse(body.toString())); return json({ ok: true }); }
    if (req.url === '/api/agent/wa/incoming') {
      const text = body.toString('latin1');
      const meta = JSON.parse(/name="meta"\r\n\r\n([^\r]+)/.exec(text)[1]);
      seen.incoming.push({ meta, hasFilePart: text.includes('name="files"') });
      if (meta.files.length) return json({ replies: [{ text: 'Pay here', card: { url: 'upi://pay?pa=test@upi&am=10' } }], logs: [] });
      return json({ replies: ['*নমস্কার!* menu reply'], logs: [] });
    }
    if (req.url.startsWith('/api/agent/wa/outbox')) {
      seen.outboxHits++;
      return json({ messages: seen.outboxHits === 1
        ? [{ id: 11, to_id: '919999999999@c.us', text: '✅ *আপনার প্রিন্ট তৈরি* token' }, { id: 12, to_id: 'tg:123', text: 'telegram only' }]
        : [] });
    }
    if (req.url === '/api/agent/wa/ack') { seen.ack.push(JSON.parse(body.toString())); return json({ ok: true }); }
    if (req.url.startsWith('/api/agent/wait')) return json({ ob: 0, ready: false });
    res.writeHead(404); res.end('{}');
  });
});

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  const bridgeDir = path.join(WORK, 'bridge');
  const configPath = path.join(bridgeDir, 'config.json');
  fs.writeFileSync(configPath, JSON.stringify({ siteUrl: `http://127.0.0.1:${port}`, agentKey: 'test-key', geminiApiKey: '' }));
  const child = spawn(process.execPath, [path.join(WORK, 'main.js'), configPath], {
    env: { ...process.env, NODE_BRIDGE_DIR: bridgeDir, TMPDIR: '/tmp', TEMP: '/tmp', TMP: '/tmp' } // simulate Android: /tmp unwritable, main.js must pick app-private tmp, stdio: ['ignore', 'pipe', 'pipe'],
  });
  let out = '';
  child.stdout.on('data', (d) => { out += d; });
  child.stderr.on('data', (d) => { out += d; });
  const exited = new Promise((r) => child.on('exit', (code) => r(code)));

  await sleep(9500);   // V2.41 burst quiet window (4s) + password flow + outbox pump
  fs.writeFileSync(path.join(bridgeDir, 'control.json'), JSON.stringify({ id: Date.now(), action: 'send', to: '917777777777', text: 'daily report' }));
  await sleep(2000);
  const previewPath = path.join(bridgeDir, 'preview.jpg');
  fs.writeFileSync(previewPath, Buffer.from([0xff,0xd8,0xff,0xe0,1,2,3,4,5,6,7,8]));
  fs.writeFileSync(path.join(bridgeDir, 'control.json'), JSON.stringify({ id: Date.now()+2, action: 'send-image', to: '919999999999@c.us', path: previewPath, caption: 'passport preview' }));
  await sleep(2000);
  fs.writeFileSync(path.join(bridgeDir, 'control.json'), JSON.stringify({ id: Date.now()+1, action: 'stop' }));
  const code = await Promise.race([exited, sleep(6000).then(() => 'timeout')]);
  server.close();

  const sent = JSON.parse(fs.readFileSync(path.join(bridgeDir, 'sent.json'), 'utf8'));
  const statusFile = JSON.parse(fs.readFileSync(path.join(bridgeDir, 'status.json'), 'utf8'));
  const checks = [
    ['status heartbeat carried QR', seen.status.some((s) => s.state === 'qr' && s.qr === 'FAKE-QR-STRING')],
    ['status heartbeat ready + number + printer=android', seen.status.some((s) => s.state === 'ready' && s.number === '918888888888' && s.printer === 'android')],
    ['text incoming forwarded with meta', seen.incoming.some((i) => i.meta.channel === 'whatsapp' && i.meta.from === '919999999999' && i.meta.text === 'hi' && i.meta.files.length === 0)],
    ['image incoming multipart with file + pages', seen.incoming.some((i) => i.hasFilePart && i.meta.files[0] && i.meta.files[0].name === 'photo.png' && i.meta.files[0].pages === 1)],
    ['menu reply sent to customer', sent.some((s) => (s.text || '').includes('menu reply'))],
    ['payment card sent as plain QR image', sent.some((s) => s.media === 'image/png' && s.filename === 'pay-qr.png' && s.bytes > 500)],
    ['NO mid-burst instant ack (one count+options only)', !sent.some((s) => (s.text || '').includes('ফাইল পাওয়া গেছে। অনুগ্রহ করে একটু অপেক্ষা করুন'))],
    ['image+unlocked PDF posted together in ONE incoming', seen.incoming.some((i) => i.meta.files.length === 2 && i.meta.files[0].name === 'photo.png' && i.meta.files[1].name === 'eaadhaar.pdf' && i.meta.batch_count === 2)],
    ['voice note got fallback reply (no Gemini key)', sent.some((s) => (s.text || '').includes('ভয়েস মেসেজ পেয়েছি'))],
    ['password PDF: bot asks reply password here + e-Aadhaar hint', sent.some((s) => (s.text || '').includes('পাসওয়ার্ডটি এখানেই লিখে পাঠান') && (s.text || '').includes('SURE1990'))],
    ['wrong password rejected, retry offered', sent.some((s) => (s.text || '').includes('পাসওয়ার্ড মেলেনি'))],
    ['correct password unlocks + forwarded + menu', sent.some((s) => (s.text || '').includes('পাসওয়ার্ড সঠিক')) && seen.incoming.some((i) => i.meta.files.some((f) => f.name === 'eaadhaar.pdf'))],
    ['password never in incoming meta or child log', !JSON.stringify(seen.incoming).includes('SURE1990') && !out.includes('SURE1990') && !out.includes('WRONGPW1')],
    ['incoming meta.agent=android on every POST', seen.incoming.length > 0 && seen.incoming.every((i) => i.meta.agent === 'android')],
    ['outbox polls carry ?agent=android', seen.urls.some((u) => u === '/api/agent/wa/outbox?agent=android') && seen.urls.some((u) => u.startsWith('/api/agent/wait?') && u.includes('agent=android'))],
    ['outbox WA message sent', sent.some((s) => (s.text || '').includes('প্রিন্ট তৈরি'))],
    ['outbox ack only WA id (tg: left queued)', seen.ack.length === 1 && JSON.stringify(seen.ack[0].ids) === '[11]'],
    ['control send delivered', sent.some((s) => s.to === '917777777777@c.us' && s.text === 'daily report')],
    ['control send-image delivered (passport preview)', sent.some((s) => s.to === '919999999999@c.us' && s.media === 'image/jpeg' && s.filename === 'preview.jpg' && s.caption === 'passport preview')],
    ['tmp dir is app-private, not /tmp (EACCES fix)', out.includes('tmp dir: ' + path.join(bridgeDir, 'tmp'))],
    ['control stop -> clean exit 0', code === 0],
    ['status.json final state stopped', statusFile.state === 'stopped'],
    ['qr.png written for phone UI', fs.existsSync(path.join(bridgeDir, 'qr.png')) && fs.statSync(path.join(bridgeDir, 'qr.png')).size > 500],
  ];
  let fail = 0;
  for (const [name, ok] of checks) { console.log((ok ? 'PASS' : 'FAIL') + '  ' + name); if (!ok) fail++; }
  if (fail) { console.log('\n--- child output ---\n' + out); console.log('--- sent ---\n' + JSON.stringify(sent, null, 1)); }
  console.log(fail ? `\n${fail} check(s) FAILED` : `\nALL ${checks.length} CHECKS PASSED (node ${process.version})`);
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
