'use strict';
/* V2.41 burst parity test (quiet 4s/max 120s): 11 photos -> ONE incoming with 11 files + ONE
 * count/options reply, no mid-burst ack; 6 PDFs -> ONE incoming with 6;
 * same message-id twin dropped; same photo resent later (new id) accepted.
 * Run: node test/run-burst-test.js */
const fs = require('fs');
const http = require('http');
const path = require('path');
const { spawn } = require('child_process');
const ROOT = path.join(__dirname, '..');
const WORK = path.join(__dirname, '.tmp-burst');
fs.rmSync(WORK, { recursive: true, force: true });
fs.mkdirSync(path.join(WORK, 'bridge'), { recursive: true });
for (const f of ['main.js', 'pdf-unlock.js', 'sig-verify.js', 'pdf-verify-core.js', 'pdf-trust-store.js'])
  fs.copyFileSync(path.join(ROOT, 'js', f), path.join(WORK, f));
try { fs.symlinkSync(path.join(ROOT, 'js', 'node_modules'), path.join(WORK, 'node_modules'), 'dir'); } catch {}
fs.writeFileSync(path.join(WORK, 'wa-baileys.js'), `
'use strict';
const fs = require('fs'); const path = require('path'); const { EventEmitter } = require('events');
class MessageMedia { constructor(mimetype, data, filename) { this.mimetype=mimetype; this.data=data; this.filename=filename; } }
const sent = [];
const sleep = (ms) => new Promise(r => setTimeout(r, ms));
function msg(over) { return Object.assign({ from:'911111111111@c.us', fromMe:false, isStatus:false, type:'chat', body:'', hasMedia:false, ptt:false, seconds:0, mimetype:'',
  async getContact(){ return { number:this.from.split('@')[0], pushname:'Cust', name:'Cust' }; },
  async downloadMedia(){ return null; } }, over); }
const JPG = Buffer.from([0xff,0xd8,0xff,0xe0,1,2,3,4]);
const PDF = Buffer.from('%PDF-1.4\\n1 0 obj<</Type/Page>>endobj\\ntrailer<</Root 1 0 R>>\\n%%EOF');
class BaileysClient extends EventEmitter {
  constructor(opt){ super(); this.authDir=opt.authDir; this.info=null; }
  async initialize(){
    setTimeout(()=>{ this.info={wid:{user:'918888888888'}}; this.emit('authenticated'); this.emit('ready'); },300);
    // Customer A: 11 photos, 400ms apart (album), varied download delay, #5 fails once
    for (let i=1;i<=11;i++) setTimeout(()=>{
      let tries=0;
      this.emit('message', msg({ type:'image', hasMedia:true, _key:{id:'A'+i},
        async downloadMedia(){ tries++; await sleep((i%3)*300); if(i===5&&tries===1) throw new Error('re-upload race');
          return { buf: Buffer.concat([JPG, Buffer.from('photo'+i)]), mimetype:'image/jpeg', filename:'p'+i+'.jpg' }; } }));
      if (i===3) setTimeout(()=>this.emit('message', msg({ type:'image', hasMedia:true, _key:{id:'A3'},
        async downloadMedia(){ return { buf: Buffer.concat([JPG, Buffer.from('photo3')]), mimetype:'image/jpeg', filename:'p3.jpg' }; } })),150); // same-send twin
    }, 600+(i-1)*400);
    // Customer B: 6 PDFs, 300ms apart
    for (let i=1;i<=6;i++) setTimeout(()=>{
      this.emit('message', msg({ from:'912222222222@c.us', type:'document', hasMedia:true, _key:{id:'B'+i},
        async downloadMedia(){ await sleep((i%2)*400); return { buf: Buffer.concat([PDF, Buffer.from('doc'+i)]), mimetype:'application/pdf', filename:'d'+i+'.pdf' }; } }));
    }, 800+(i-1)*300);
    // Customer A resends photo1 later on purpose (new message id) = new print
    setTimeout(()=>this.emit('message', msg({ type:'image', hasMedia:true, _key:{id:'A99'},
      async downloadMedia(){ return { buf: Buffer.concat([JPG, Buffer.from('photo1')]), mimetype:'image/jpeg', filename:'p1.jpg' }; } })), 9500);
  }
  async sendPresenceAvailable(){} async sendSeen(){}
  async sendMessage(chatId, content, opts={}){ sent.push({to:chatId, text: content instanceof MessageMedia ? '[media]' : String(content)});
    try{ fs.writeFileSync(path.join(process.env.NODE_BRIDGE_DIR,'sent.json'), JSON.stringify(sent,null,1)); }catch{} return {}; }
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
      const text = body.toString('latin1');
      const meta = JSON.parse(/name="meta"\r\n\r\n([^\r]+)/.exec(text)[1]);
      seen.incoming.push(meta);
      return json({ replies: [`✅ *মোট ${meta.files.length}টি ফাইল পাওয়া গেছে।*\n*1.* সাদাকালো *2.* রঙিন *3.* পাসপোর্ট`], logs: [] });
    }
    if (req.url.startsWith('/api/agent/wa/outbox')) return json({ messages: [] });
    if (req.url.startsWith('/api/agent/wait')) return json({ ob: 0, ready: false });
    return json({ ok: true });
  });
});
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const bridgeDir = path.join(WORK, 'bridge');
  const configPath = path.join(bridgeDir, 'config.json');
  fs.writeFileSync(configPath, JSON.stringify({ siteUrl: `http://127.0.0.1:${server.address().port}`, agentKey: 'test-key', geminiApiKey: '' }));
  const child = spawn(process.execPath, [path.join(WORK, 'main.js'), configPath],
    { env: { ...process.env, NODE_BRIDGE_DIR: bridgeDir, TMPDIR: '/tmp', TEMP: '/tmp', TMP: '/tmp' }, stdio: ['ignore', 'pipe', 'pipe'] });
  let out = ''; child.stdout.on('data', (d) => { out += d; }); child.stderr.on('data', (d) => { out += d; });
  const exited = new Promise((r) => child.on('exit', (c) => r(c)));
  await sleep(17500);
  fs.writeFileSync(path.join(bridgeDir, 'control.json'), JSON.stringify({ id: Date.now(), action: 'stop' }));
  const code = await Promise.race([exited, sleep(6000).then(() => 'timeout')]);
  server.close();
  const sent = JSON.parse(fs.readFileSync(path.join(bridgeDir, 'sent.json'), 'utf8'));
  const A = seen.incoming.filter((m) => m.from === '911111111111');
  const B = seen.incoming.filter((m) => m.from === '912222222222');
  const sentA = sent.filter((s) => s.to === '911111111111@c.us');
  const checks = [
    ['11 photos = ONE incoming, 11 files, batch_count 11, 11 msg_ids', A.length >= 1 && A[0].files.length === 11 && A[0].batch_count === 11 && A[0].msg_ids.length === 11],
    ['all 11 photo names present in order', A[0] && A[0].files.map((f) => f.name).join(',') === 'p1.jpg,p2.jpg,p3.jpg,p4.jpg,p5.jpg,p6.jpg,p7.jpg,p8.jpg,p9.jpg,p10.jpg,p11.jpg'],
    ['exactly ONE count+options message for the 11-photo burst', sentA.filter((s) => s.text.includes('মোট 11টি')).length === 1],
    ['no mid-burst ack / no repeated another-file message', !sent.some((s) => s.text.includes('অনুগ্রহ করে একটু অপেক্ষা করুন')) && sentA.length === 2],
    ['6 PDFs = ONE incoming with 6 files', B.length === 1 && B[0].files.length === 6 && B[0].files.every((f) => f.name.endsWith('.pdf'))],
    ['same photo resent later accepted as new print', A.length === 2 && A[1].files.length === 1 && A[1].msg_id === 'A99'],
    ['jpeg phash empty (no pure-JS JPEG decoder, documented)', A[0].files.every((f) => f.phash === '' && f.size > 0)],
    ['files kept app-private, none exported to Documents', fs.existsSync(path.join(bridgeDir, 'incoming-private')) && fs.readdirSync(path.join(bridgeDir, 'incoming-private')).length >= 11 && !fs.existsSync(path.join(bridgeDir, 'incoming-export'))],
    ['seen ids persisted on disk', fs.existsSync(path.join(bridgeDir, 'seen-msg-ids.json'))],
    ['clean stop', code === 0],
  ];
  let fail = 0;
  for (const [name, ok] of checks) { console.log((ok ? 'PASS' : 'FAIL') + '  ' + name); if (!ok) fail++; }
  if (fail) console.log('\n--- incoming ---\n' + JSON.stringify(seen.incoming, null, 1) + '\n--- sent ---\n' + JSON.stringify(sent, null, 1) + '\n--- log ---\n' + out.slice(-3000));
  console.log(fail ? `\n${fail} check(s) FAILED` : `\nALL ${checks.length} BURST CHECKS PASSED (node ${process.version})`);
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
