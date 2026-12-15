'use strict';
/* pdf-unlock.js - pure-JS PDF password unlock for Android (no qpdf on phone).
 * Mirrors what qpdf --decrypt does on the Windows Agent: verify the password
 * against the /Encrypt dictionary (R2-R6, RC4 / AESV2 / AESV3), decrypt every
 * string and stream, expand object streams, drop /Encrypt and rebuild with a
 * plain xref table. The password is used in memory only - never logged/stored.
 * Returns a Buffer, or null when the password is wrong / file unsupported.
 * Signature /Contents hex is NOT encrypted per PDF spec and is left alone;
 * signature verification itself runs on the ORIGINAL bytes in sig-verify.js.
 */
const crypto = require('crypto');
const zlib = require('zlib');
const PADDING = Buffer.from('28bf4e5e4e758a4164004e56fffa01082e2e00b6d0683e802f0ca9fe6453697a', 'hex');
const md5 = (b) => crypto.createHash('md5').update(b).digest();
function rc4(key, data) {
  const S = new Uint8Array(256); for (let i = 0; i < 256; i++) S[i] = i;
  let j = 0;
  for (let i = 0; i < 256; i++) { j = (j + S[i] + key[i % key.length]) & 255; const t = S[i]; S[i] = S[j]; S[j] = t; }
  const out = Buffer.alloc(data.length); let a = 0, b = 0;
  for (let n = 0; n < data.length; n++) {
    a = (a + 1) & 255; b = (b + S[a]) & 255; const t = S[a]; S[a] = S[b]; S[b] = t;
    out[n] = data[n] ^ S[(S[a] + S[b]) & 255];
  }
  return out;
}
function aesCbcDecrypt(key, iv, data) {
  const algo = key.length === 32 ? 'aes-256-cbc' : key.length === 16 ? 'aes-128-cbc' : null;
  if (!algo || data.length < 32 || data.length % 16) return null;
  try {
    const d = crypto.createDecipheriv(algo, key, iv);
    return Buffer.concat([d.update(data), d.final()]);   // strips PKCS7
  } catch { return null; }
}
const eq = (a, b) => a && b && a.length >= b.length && crypto.timingSafeEqual(a.subarray(0, b.length), b);

// ---- low-level scanning helpers (latin1 text + byte offsets stay aligned) ----
function parseStringAt(text, i) {           // literal (...) or hex <...> at i
  if (text[i] === '<') {
    if (text[i + 1] === '<') return null;
    const end = text.indexOf('>', i); if (end < 0) return null;
    let hex = text.slice(i + 1, end).replace(/\s+/g, '');
    if (hex.length % 2) hex += '0';
    if (/[^0-9a-fA-F]/.test(hex)) return null;
    return { bytes: Buffer.from(hex, 'hex'), end: end + 1, hex: true };
  }
  if (text[i] !== '(') return null;
  const out = []; let depth = 1; i++;
  while (i < text.length && depth > 0) {
    const c = text[i++];
    if (c === '\\') {
      const n = text[i++];
      const map = { n: 10, r: 13, t: 9, b: 8, f: 12, '(': 40, ')': 41, '\\': 92 };
      if (n in map) out.push(map[n]);
      else if (n >= '0' && n <= '7') { let o = n; for (let k = 0; k < 2 && text[i] >= '0' && text[i] <= '7'; k++) o += text[i++]; out.push(parseInt(o, 8) & 255); }
      else if (n === '\r') { if (text[i] === '\n') i++; }
      else if (n === '\n') { /* line continuation */ }
      else if (n !== undefined) out.push(n.charCodeAt(0) & 255);
    } else if (c === '(') { depth++; out.push(40); }
    else if (c === ')') { if (--depth > 0) out.push(41); }
    else out.push(c.charCodeAt(0) & 255);
  }
  return depth === 0 ? { bytes: Buffer.from(out), end: i, hex: false } : null;
}
function dictFieldString(dict, key) {
  const m = new RegExp('/' + key + '(?![A-Za-z0-9])\\s*').exec(dict);
  if (!m) return null;
  const p = parseStringAt(dict, m.index + m[0].length);
  return p ? p.bytes : null;
}
function findEncrypt(buf, text) {
  // Locate /Encrypt ref (trailer or xref-stream dict), then its object body;
  // fall back to a direct dict or an object with /Filter /Standard.
  let dict = null, objNum = -1;
  const refs = [...text.matchAll(/\/Encrypt\s+(\d+)\s+(\d+)\s+R/g)];
  const objects = scanObjects(text);
  if (refs.length) {
    objNum = +refs[refs.length - 1][1];
    const o = objects.get(objNum);
    if (o) dict = o.body;
  }
  if (!dict) {
    const m = /\/Encrypt\s*<</.exec(text);
    if (m) dict = text.slice(m.index, m.index + 4000);
  }
  if (!dict) {
    for (const [num, o] of objects) if (/\/Filter\s*\/Standard/.test(o.body) && /\/O\s*[<(]/.test(o.body)) { dict = o.body; objNum = num; break; }
  }
  if (!dict) return null;
  const intF = (k) => { const m = dict.match(new RegExp('/' + k + '(?![A-Za-z0-9])\\s+(-?\\d+)')); return m ? +m[1] : null; };
  let id = null;
  for (const m of text.matchAll(/\/ID\s*\[\s*<([0-9A-Fa-f\s]+)>/g)) id = Buffer.from(m[1].replace(/\s+/g, ''), 'hex');
  const cfm = (dict.match(/\/CFM\s*\/([A-Za-z0-9]+)/) || [])[1] || null;
  const lengthVal = intF('Length');
  return {
    objNum, objects,
    V: intF('V') || 0, R: intF('R') || 0,
    lengthBits: lengthVal ? (lengthVal <= 32 ? lengthVal * 8 : lengthVal) : 40,
    P: intF('P') || 0,
    encryptMetadata: !/\/EncryptMetadata\s+false/.test(dict),
    cfm, O: dictFieldString(dict, 'O'), U: dictFieldString(dict, 'U'),
    OE: dictFieldString(dict, 'OE'), UE: dictFieldString(dict, 'UE'), id,
  };
}
function scanObjects(text) {
  const map = new Map();                     // num -> {gen, body, streamStart, streamEnd} (latest wins)
  const re = /(?:^|[\r\n])(\d+)\s+(\d+)\s+obj(?![A-Za-z0-9])/g; let m;
  while ((m = re.exec(text))) {
    const num = +m[1], gen = +m[2];
    const start = m.index + m[0].length;
    const endObj = text.indexOf('endobj', start);
    if (endObj < 0) continue;
    let body = text.slice(start, endObj);
    let stream = null;
    const sm = /\bstream(\r\n|\r|\n)/.exec(body);
    if (sm && body.indexOf('endstream') > sm.index) {
      const sStart = sm.index + sm[0].length;
      let sEnd = body.lastIndexOf('endstream');
      // Prefer declared /Length when it lands right before endstream.
      const lm = body.slice(0, sm.index).match(/\/Length\s+(\d+)(?!\s+\d+\s+R)/);
      if (lm && sStart + +lm[1] <= sEnd && /^\r?\n?$/.test(body.slice(sStart + +lm[1], sEnd))) sEnd = sStart + +lm[1];
      else { while (sEnd > sStart && (body[sEnd - 1] === '\n' || body[sEnd - 1] === '\r')) sEnd--; }
      stream = { dict: body.slice(0, sm.index), dataStart: start + sStart, dataEnd: start + sEnd };
      body = stream.dict;
    }
    map.set(num, { gen, body, stream });
    re.lastIndex = endObj + 6;
  }
  return map;
}

// ---- password -> file key (algorithms 2.A/2.B, R5/R6 hash) ----
const padPw = (pw) => Buffer.concat([pw.subarray(0, 32), PADDING]).subarray(0, 32);
function fileKeyFromUser(enc, pwBytes) {
  const keyLen = Math.max(5, Math.min(16, Math.floor(enc.lengthBits / 8)));
  const p = Buffer.alloc(4); p.writeInt32LE(enc.P | 0);
  const parts = [padPw(pwBytes), enc.O, p, enc.id || Buffer.alloc(0)];
  if (enc.R >= 4 && !enc.encryptMetadata) parts.push(Buffer.from([255, 255, 255, 255]));
  let digest = md5(Buffer.concat(parts));
  if (enc.R >= 3) for (let n = 0; n < 50; n++) digest = md5(digest.subarray(0, keyLen));
  return digest.subarray(0, keyLen);
}
function checkUser(enc, key) {
  if (!enc.U) return false;
  if (enc.R === 2) return eq(rc4(key, PADDING), enc.U.subarray(0, 32));
  let data = rc4(key, md5(Buffer.concat([PADDING, enc.id || Buffer.alloc(0)])));
  for (let i = 1; i <= 19; i++) data = rc4(Buffer.from(key.map((x) => x ^ i)), data);
  return eq(data, enc.U.subarray(0, 16));
}
function userPwFromOwner(enc, pwBytes) {
  const keyLen = Math.max(5, Math.min(16, Math.floor(enc.lengthBits / 8)));
  let digest = md5(padPw(pwBytes));
  if (enc.R >= 3) for (let n = 0; n < 50; n++) digest = md5(digest);
  const ownerKey = digest.subarray(0, enc.R === 2 ? 5 : keyLen);
  let data = enc.O.subarray(0, 32);
  if (enc.R === 2) return rc4(ownerKey, data);
  for (let i = 19; i >= 0; i--) data = rc4(Buffer.from(ownerKey.map((x) => x ^ i)), data);
  return data;
}
async function hashR5R6(enc, pw, salt, udata) {
  let k = crypto.createHash('sha256').update(Buffer.concat([pw, salt, udata])).digest();
  if (enc.R < 6) return k;
  let count = 0;
  for (;;) {
    count++;
    const base = Buffer.concat([pw, k, udata]);
    const k1 = Buffer.concat(Array(64).fill(base));
    const c = crypto.createCipheriv('aes-128-cbc', k.subarray(0, 16), k.subarray(16, 32));
    c.setAutoPadding(false);
    const e = Buffer.concat([c.update(k1), c.final()]);
    let sum = 0; for (let j = 0; j < 16; j++) sum += e[j];
    k = crypto.createHash(['sha256', 'sha384', 'sha512'][sum % 3]).update(e).digest();
    if (count >= 64 && e[e.length - 1] <= count - 32) break;
  }
  return k.subarray(0, 32);
}
async function deriveFileKey(enc, password) {
  if (!enc || !enc.O || !enc.U) return null;
  if (enc.R >= 5) {
    const pw = Buffer.from(String(password).normalize('NFKC'), 'utf8').subarray(0, 127);
    const zeroIv = Buffer.alloc(16);
    if (enc.UE && enc.U.length >= 48) {
      const uh = await hashR5R6(enc, pw, enc.U.subarray(32, 40), Buffer.alloc(0));
      if (eq(uh, enc.U.subarray(0, 32))) {
        const uk = await hashR5R6(enc, pw, enc.U.subarray(40, 48), Buffer.alloc(0));
        const d = crypto.createDecipheriv('aes-256-cbc', uk, zeroIv); d.setAutoPadding(false);
        return Buffer.concat([d.update(enc.UE.subarray(0, 32)), d.final()]);
      }
    }
    if (enc.OE && enc.O.length >= 48) {
      const oh = await hashR5R6(enc, pw, enc.O.subarray(32, 40), enc.U.subarray(0, 48));
      if (eq(oh, enc.O.subarray(0, 32))) {
        const ok = await hashR5R6(enc, pw, enc.O.subarray(40, 48), enc.U.subarray(0, 48));
        const d = crypto.createDecipheriv('aes-256-cbc', ok, zeroIv); d.setAutoPadding(false);
        return Buffer.concat([d.update(enc.OE.subarray(0, 32)), d.final()]);
      }
    }
    return null;
  }
  const pwLatin = Buffer.from([...String(password)].map((c) => c.charCodeAt(0) & 255));
  let key = fileKeyFromUser(enc, pwLatin);
  if (checkUser(enc, key)) return key;
  key = fileKeyFromUser(enc, userPwFromOwner(enc, pwLatin));
  return checkUser(enc, key) ? key : null;
}
function objectKey(enc, fileKey, num, gen) {
  const salt = enc.cfm === 'AESV2' ? Buffer.from([0x73, 0x41, 0x6c, 0x54]) : Buffer.alloc(0);
  const head = Buffer.from([num & 255, (num >> 8) & 255, (num >> 16) & 255, gen & 255, (gen >> 8) & 255]);
  return md5(Buffer.concat([fileKey, head, salt])).subarray(0, Math.min(fileKey.length + 5, 16));
}
function decryptBytes(enc, fileKey, num, gen, data) {
  if (!data.length) return data;
  if (enc.R >= 5 || enc.cfm === 'AESV3') return aesCbcDecrypt(fileKey, data.subarray(0, 16), data.subarray(16));
  const k = objectKey(enc, fileKey, num, gen);
  if (enc.cfm === 'AESV2') return aesCbcDecrypt(k, data.subarray(0, 16), data.subarray(16));
  return rc4(k, data);
}
// Decrypt literal/hex strings in a dict/body (not streams). Signature
// /Contents hex stays untouched (never encrypted); Encrypt dict never passed.
function decryptStrings(enc, fileKey, num, gen, body) {
  let out = '', i = 0;
  const isSig = /\/ByteRange/.test(body);
  while (i < body.length) {
    const c = body[i];
    if (c === '(' || (c === '<' && body[i + 1] !== '<')) {
      const p = parseStringAt(body, i);
      if (p) {
        const before = body.slice(Math.max(0, i - 24), i);
        if (isSig && p.hex && /\/Contents\s*$/.test(before)) { out += body.slice(i, p.end); i = p.end; continue; }
        const dec = decryptBytes(enc, fileKey, num, gen, p.bytes);
        if (dec) { out += '<' + dec.toString('hex') + '>'; i = p.end; continue; }
      }
    }
    out += c; i++;
  }
  return out;
}

async function pdfUnlock(buf, password) {
  const text = buf.toString('latin1');
  const enc = findEncrypt(buf, text);
  if (!enc) return null;
  const fileKey = await deriveFileKey(enc, password);
  if (!fileKey) return null;                       // wrong password
  const objects = enc.objects;
  // Expand object streams (their contents are encrypted as one stream).
  for (const [num, o] of [...objects]) {
    if (!o.stream || !/\/Type\s*\/ObjStm/.test(o.body)) continue;
    let data = decryptBytes(enc, fileKey, num, o.gen, buf.subarray(o.stream.dataStart, o.stream.dataEnd));
    if (!data) return null;
    if (/FlateDecode/.test(o.body)) { try { data = zlib.inflateSync(data); } catch { return null; } }
    const first = +(o.body.match(/\/First\s+(\d+)/) || [])[1];
    const count = +(o.body.match(/\/N\s+(\d+)/) || [])[1];
    if (!first || !count) continue;
    const head = data.subarray(0, first).toString('latin1').trim().split(/\s+/).map(Number);
    for (let k = 0; k < count; k++) {
      const onum = head[k * 2], off = head[k * 2 + 1];
      const end = k + 1 < count ? first + head[k * 2 + 3] : data.length;
      if (!objects.has(onum))   // plain objects (newer) win over ObjStm copies
        objects.set(onum, { gen: 0, body: data.subarray(first + off, end).toString('latin1'), stream: null, fromObjStm: true });
    }
    objects.delete(num);
  }
  // Root / Info refs from trailer or xref-stream dict (last mention wins).
  const rootRef = [...text.matchAll(/\/Root\s+(\d+)\s+(\d+)\s+R/g)].pop();
  const infoRef = [...text.matchAll(/\/Info\s+(\d+)\s+(\d+)\s+R/g)].pop();
  if (!rootRef) return null;
  const chunks = [Buffer.from('%PDF-1.7\n%\xe2\xe3\xcf\xd3\n', 'latin1')];
  let pos = chunks[0].length;
  const offsets = new Map();
  const nums = [...objects.keys()].filter((n) => n !== enc.objNum).sort((a, b) => a - b);
  for (const num of nums) {
    const o = objects.get(num);
    if (o.stream && /\/Type\s*\/XRef/.test(o.body)) continue;      // old xref stream: dropped
    offsets.set(num, pos);
    const head = Buffer.from(`${num} ${o.gen} obj\n`, 'latin1');
    let bodyText = o.fromObjStm ? o.body : decryptStrings(enc, fileKey, num, o.gen, o.body);
    const parts = [head, Buffer.from(bodyText.trim(), 'latin1')];
    if (o.stream) {
      let data = buf.subarray(o.stream.dataStart, o.stream.dataEnd);
      const isMetadata = /\/Type\s*\/Metadata/.test(o.body);
      if (!(isMetadata && !enc.encryptMetadata)) {
        data = decryptBytes(enc, fileKey, num, o.gen, data);
        if (!data) return null;
      }
      // fix /Length in dict
      parts[1] = Buffer.from(bodyText.replace(/\/Length\s+\d+(\s+\d+\s+R)?/, '/Length ' + data.length).trim(), 'latin1');
      parts.push(Buffer.from('\nstream\n', 'latin1'), data, Buffer.from('\nendstream', 'latin1'));
    }
    parts.push(Buffer.from('\nendobj\n', 'latin1'));
    const chunk = Buffer.concat(parts);
    chunks.push(chunk); pos += chunk.length;
  }
  const maxNum = Math.max(...nums, +rootRef[1]);
  let xref = `xref\n0 ${maxNum + 1}\n0000000000 65535 f \n`;
  for (let n = 1; n <= maxNum; n++)
    xref += offsets.has(n) ? String(offsets.get(n)).padStart(10, '0') + ' 00000 n \n' : '0000000000 65535 f \n';
  xref += `trailer\n<< /Size ${maxNum + 1} /Root ${rootRef[1]} ${rootRef[2]} R` +
    (infoRef ? ` /Info ${infoRef[1]} ${infoRef[2]} R` : '') +
    (enc.id ? ` /ID [<${enc.id.toString('hex')}><${enc.id.toString('hex')}>]` : '') +
    ` >>\nstartxref\n${pos}\n%%EOF\n`;
  chunks.push(Buffer.from(xref, 'latin1'));
  return Buffer.concat(chunks);
}
// 'none' | 'owner' (opens with empty password) | 'user' (password needed)
async function pdfLockState(buf) {
  const text = buf.toString('latin1');
  if (!/\/Encrypt\s+(\d+\s+\d+\s+R|<<)/.test(text)) return 'none';
  const enc = findEncrypt(buf, text);
  if (!enc || !enc.O || !enc.U) return 'user';
  return (await deriveFileKey(enc, '')) ? 'owner' : 'user';
}
module.exports = { pdfUnlock, pdfLockState };
