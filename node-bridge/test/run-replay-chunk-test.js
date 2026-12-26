'use strict';
/* V2.41 replay/chunk/cutoff/phash/export test.
 * Phase 1: text "5" + "done" + 2 PNG photos; 25-photo burst (>20 chunking);
 *          photo -> text "2" -> photo (seq cutoff).
 * Phase 2: SAME bridge dir (restart): replay "5"/"done"/photo with same ids
 *          must be dropped; new text + same photo under a NEW id accepted.
 * Run: node test/run-replay-chunk-test.js */
const fs = require('fs');
const http = require('http');
const path = require('path');
const { spawn } = require('child_process');
const ROOT = path.join(__dirname, '..');
const WORK = path.join(__dirname, '.tmp-replay');
fs.rmSync(WORK, { recursive: true, force: true });
fs.mkdirSync(path.join(WORK, 'bridge'), { recursive: true });
for (const f of ['main.js', 'pdf-unlock.js', 'sig-verify.js', 'pdf-verify-core.js', 'pdf-trust-store.js'])
  fs.copyFileSync(path.join(ROOT, 'js', f), path.join(WORK, f));
try { fs.symlinkSync(path.join(ROOT, 'js', 'node_modules'), path.join(WORK, 'node_modules'), 'dir'); } catch {}
fs.writeFileSync(path.join(WORK, 'wa-baileys.js'), `
'use strict';
const fs = require('fs'); const path = require('path'); const { EventEmitter } = require('events');
const { PNG } = require('pngjs');
class MessageMedia { constructor(mimetype, data, filename) { this.mimetype=mimetype; this.data=data; this.filename=filename; } }
const sent = [];
const sleep = (ms) => new Promise(r => setTimeout(r, ms));
function gradPng(invert) { const png = new PNG({ width: 64, height: 64 });
  for (let y = 0; y < 64; y++) for (let x = 0; x < 64; x++) { const i = (y * 64 + x) * 4;
    const v = invert ? 255 - x * 4 : x * 4; png.data[i] = png.data[i+1] = png.data[i+2] = v; png.data[i+3] = 255; }
  return PNG.sync.write(png); }
const PNG_A = gradPng(false), PNG_B = gradPng(true);
const JPG = Buffer.from([0xff,0xd8,0xff,0xe0,1,2,3,4]);
function msg(over) { return Object.assign({ from:'913333333333@c.us', fromMe:false, isStatus:false, type:'chat', body:'', hasMedia:false, ptt:false, seconds:0, mimetype:'',
  async getContact(){ return { number:this.from.split('@')[0], pushname:'Cust', name:'Cust' }; },
  async downloadMedia(){ return null; } }, over); }
const photo = (from, id, name, buf, mime, delay) => msg({ from, type:'image', hasMedia:true, _key:{ id },
  async downloadMedia(){ if (delay) await sleep(delay); return { buf, mimetype: mime || 'image/jpeg', filename: name }; } });
class BaileysClient extends EventEmitter {
  constructor(opt){ super(); this.authDir=opt.authDir; this.info=null; }
  async initialize(){
    setTimeout(()=>{ this.info={wid:{user:'918888888888'}}; this.emit('authenticated'); this.emit('ready'); },300);
    if (process.env.PHASE === '1') {
      const C='913333333333@c.us', D='914444444444@c.us', E='915555555555@c.us';
      setTimeout(()=>this.emit('message', msg({ from:C, body:'5', _key:{id:'C5'} })), 600);
      setTimeout(()=>this.emit('message', msg({ from:C, body:'done', _key:{id:'CDONE'} })), 800);
      setTimeout(()=>this.emit('message', photo(C,'CP1','a.png',PNG_A,'image/png')), 1000);
      setTimeout(()=>this.emit('message', photo(C,'CP2','b.png',PNG_B,'image/png')), 1200);
      for (let i=1;i<=25;i++) setTimeout(()=>this.emit('message',
        photo(D,'D'+i,'d'+i+'.jpg',Buffer.concat([JPG,Buffer.from('p'+i)]))), 600+(i-1)*50);
      // seq cutoff: slow photo, then text, then another photo
      setTimeout(()=>this.emit('message', photo(E,'E1','e1.jpg',JPG,'image/jpeg',2500)), 600);
      setTimeout(()=>this.emit('message', msg({ from:E, body:'2', _key:{id:'E2'} })), 900);
      setTimeout(()=>this.emit('message', photo(E,'E3','e3.jpg',JPG)), 1200);
    } else {
      const C='913333333333@c.us';
      // restart replay: same ids must all be dropped
      setTimeout(()=>this.emit('message', msg({ from:C, body:'5', _key:{id:'C5'} })), 600);
      setTimeout(()=>this.emit('message', msg({ from:C, body:'done', _key:{id:'CDONE'} })), 800);
      setTimeout(()=>this.emit('message', photo(C,'CP1','a.png',PNG_A,'image/png')), 1000);
      // genuinely new messages still work; same photo, new id = new print
      setTimeout(()=>this.emit('message', msg({ from:C, body:'hi', _key:{id:'CNEW'} })), 1400);
      setTimeout(()=>this.emit('message', photo(C,'CP99','a.png',PNG_A,'image/png')), 1800);
    }
  }
  async sendPresenceAvailable(){} async sendSeen(){}
  async sendMessage(chatId, content, opts={}){ sent.push({to:chatId, text: content instanceof MessageMedia ? '[media]' : String(content)});
    try{ fs.writeFileSync(path.join(process.env.NODE_BRIDGE_DIR,'sent-'+process.env.PHASE+'.json'), JSON.stringify(sent,null,1)); }catch{} return {}; }
  async getNumberId(d){ return {_serialized:d+'@c.us'}; }
  async getContactLidAndPhone(){ return []; }
  async logout(){} async destroy(){}
}
module.exports = { BaileysClient, MessageMedia };
`);
const seen = { incoming: [] };
const server = http.createServer((req, res) => {
  const chunks = []; req.on('data', (c) => chunks.push(c));
  req.on('end', () => {
    const body = Buffer.concat(chunks);
    const json = (o) => { res.writeHead(200, { 'content-type': 'application/json' }); res.end(JSON.stringify(o)); };
    if (req.url === '/api/agent/wa/incoming') {
      const meta = JSON.parse(/name="meta"\r\n\r\n([^\r]+)/.exec(body.toString('latin1'))[1]);
      seen.incoming.push(meta);
      // Worker flags only customer D's order as a print order (export test)
      const extra = meta.from === '914444444444' ? { export_files: true, session: 'print' } : {};
      return json({ replies: [`count ${meta.files.length}`], logs: [], ...extra });
    }
    if (req.url.startsWith('/api/agent/wa/outbox')) return json({ messages: [] });
    if (req.url.startsWith('/api/agent/wait')) return json({ ob: 0, ready: false });
    return json({ ok: true });
  });
});
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function runPhase(phase, bridgeDir, port, waitMs) {
  const configPath = path.join(bridgeDir, 'config.json');
  fs.writeFileSync(configPath, JSON.stringify({ siteUrl: `http://127.0.0.1:${port}`, agentKey: 'test-key', geminiApiKey: '' }));
  try { fs.unlinkSync(path.join(bridgeDir, 'control.json')); } catch {}
  const child = spawn(process.execPath, [path.join(WORK, 'main.js'), configPath],
    { env: { ...process.env, PHASE: phase, NODE_BRIDGE_DIR: bridgeDir, TMPDIR: '/tmp', TEMP: '/tmp', TMP: '/tmp' }, stdio: ['ignore', 'pipe', 'pipe'] });
  let out = ''; child.stdout.on('data', (d) => { out += d; }); child.stderr.on('data', (d) => { out += d; });
  const exited = new Promise((r) => child.on('exit', (c) => r(c)));
  await sleep(waitMs);
  fs.writeFileSync(path.join(bridgeDir, 'control.json'), JSON.stringify({ id: Date.now(), action: 'stop' }));
  const code = await Promise.race([exited, sleep(6000).then(() => 'timeout')]);
  return { code, out };
}
(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const bridgeDir = path.join(WORK, 'bridge');
  const p1 = await runPhase('1', bridgeDir, server.address().port, 9500);
  const afterP1 = seen.incoming.length;
  const p2 = await runPhase('2', bridgeDir, server.address().port, 7500);
  server.close();
  const inc1 = seen.incoming.slice(0, afterP1), inc2 = seen.incoming.slice(afterP1);
  const C1 = inc1.filter((m) => m.from === '913333333333');
  const D = inc1.filter((m) => m.from === '914444444444');
  const E = inc1.filter((m) => m.from === '915555555555');
  const cFiles = C1.find((m) => m.files.length === 2);
  const dIds = D.flatMap((m) => m.msg_ids || []);
  const priv = fs.existsSync(path.join(bridgeDir, 'incoming-private')) ? fs.readdirSync(path.join(bridgeDir, 'incoming-private')) : [];
  const expo = fs.existsSync(path.join(bridgeDir, 'incoming-export')) ? fs.readdirSync(path.join(bridgeDir, 'incoming-export')) : [];
  const checks = [
    ['phase1 texts 5 + done forwarded once', C1.filter((m) => m.text === '5').length === 1 && C1.filter((m) => m.text === 'done').length === 1],
    ['PNG phash: 64 bits, gradient vs inverse differ', !!cFiles && cFiles.files.every((f) => /^[01]{64}$/.test(f.phash)) && cFiles.files[0].phash !== cFiles.files[1].phash],
    ['25 photos chunked 20+5, own batch_count each', D.length === 2 && D[0].files.length === 20 && D[1].files.length === 5 && D[0].batch_count === 20 && D[1].batch_count === 5],
    ['chunk msg_ids disjoint, own ids only, union = D1..D25', D[0].msg_ids.length === 20 && D[1].msg_ids.length === 5
      && new Set(dIds).size === 25 && D[0].msg_id === 'D1' && D[1].msg_id === 'D21'],
    ['seq cutoff: [e1] then text 2 then [e3], e3 not swept in', E.length === 3
      && E[0].files.map((f) => f.name).join() === 'e1.jpg' && E[1].text === '2' && E[1].files.length === 0
      && E[2].files.map((f) => f.name).join() === 'e3.jpg'],
    ['print-flagged files exported (25), cert/other files stay private', expo.length === 25
      && priv.some((f) => f.endsWith('_a.png')) && priv.some((f) => f.endsWith('_e1.jpg')) && !priv.some((f) => /_d\d+\.jpg$/.test(f))],
    ['restart replay dropped: no 5/done/CP1 in phase2', !inc2.some((m) => m.text === '5' || m.text === 'done')
      && !inc2.some((m) => (m.msg_ids || []).includes('CP1') || m.msg_id === 'CP1')],
    ['new text + same photo new id accepted after restart', inc2.some((m) => m.text === 'hi')
      && inc2.some((m) => m.files.length === 1 && m.msg_id === 'CP99' && /^[01]{64}$/.test(m.files[0].phash))],
    ['clean stops both phases', p1.code === 0 && p2.code === 0],
  ];
  let fail = 0;
  for (const [name, ok] of checks) { console.log((ok ? 'PASS' : 'FAIL') + '  ' + name); if (!ok) fail++; }
  if (fail) console.log('\n--- incoming ---\n' + JSON.stringify(seen.incoming, null, 1)
    + '\n--- priv/expo ---\n' + priv.join(',') + ' || ' + expo.join(',')
    + '\n--- log p1 ---\n' + p1.out.slice(-2500) + '\n--- log p2 ---\n' + p2.out.slice(-2500));
  console.log(fail ? `\n${fail} check(s) FAILED` : `\nALL ${checks.length} REPLAY/CHUNK CHECKS PASSED (node ${process.version})`);
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
