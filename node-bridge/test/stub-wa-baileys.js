'use strict';
/* Test stub for wa-baileys.js: emits qr -> ready -> fake customer messages,
 * records every sendMessage to sent.json in the bridge dir. No network. */
const fs = require('fs');
const path = require('path');
const { EventEmitter } = require('events');
class MessageMedia { constructor(mimetype, data, filename) { this.mimetype = mimetype; this.data = data; this.filename = filename; } }
const sent = [];
function record(x) {
  sent.push(x);
  try { fs.writeFileSync(path.join(process.env.NODE_BRIDGE_DIR, 'sent.json'), JSON.stringify(sent, null, 1)); } catch {}
}
const PNG = Buffer.from('89504e470d0a1a0a0000000d49484452', 'hex');
const ENC_PDF = Buffer.from('JVBERi0xLjYKJb/3ov4KMSAwIG9iago8PCAvUGFnZXMgMyAwIFIgL1R5cGUgL0NhdGFsb2cgPj4KZW5kb2JqCjIgMCBvYmoKPDwgL1R5cGUgL09ialN0bSAvTGVuZ3RoIDIwOCAvRmlsdGVyIC9GbGF0ZURlY29kZSAvTiA0IC9GaXJzdCAyMSA+PgpzdHJlYW0K5US6VvbgB8NWdODCtkkn+AbpXlum8dPjBhGA0nAeWGMBTWDatKcDagp05m1oPipGaxTBch3sF/fnl30ElM0KYQex0O3J4vd44fMzf2Ra8xgSudLd1VHCggRizsUUKHvjCyKb9Waw1EoXnSHOMP9jsfL0VzRVpMAfLq35x+lk+Ch+yxqJpcu/9G5ltn5Urffy9XBf6s3/NjTX578uIXjH5NJUX5dL19Dkil+qbJFFCvFEL5Wtk0T9OFo44c5YjwSgMeyusJlOukvMiNgriVlMDgplbmRzdHJlYW0KZW5kb2JqCjcgMCBvYmoKPDwgL0xlbmd0aCA4MCAvRmlsdGVyIC9GbGF0ZURlY29kZSA+PgpzdHJlYW0K+GYBGCbJKW5YLcCE47meJexKCyLzJpaBDxyBQRggBiUfj90XiCinMOMRlMmN4AhyUz4q0n/EulrX26Qlb5qWmMcGZPM/Ny7u60NYTsMPoKgKZW5kc3RyZWFtCmVuZG9iago4IDAgb2JqCjw8IC9DRiA8PCAvU3RkQ0YgPDwgL0F1dGhFdmVudCAvRG9jT3BlbiAvQ0ZNIC9BRVNWMiAvTGVuZ3RoIDE2ID4+ID4+IC9FbmNyeXB0TWV0YWRhdGEgZmFsc2UgL0ZpbHRlciAvU3RhbmRhcmQgL0xlbmd0aCAxMjggL08gPDFlMTFmMmFjMTEwYTIyYzY5MGY0YWJlZDA4OWU0NWNlNTM0MTc3MzBlMDQ4MzA4ODkzMmE5MTdhYzAyOGYwZWU+IC9PRSA8PiAvUCAtMTAyOCAvUiA0IC9TdG1GIC9TdGRDRiAvU3RyRiAvU3RkQ0YgL1UgPGRjOWQxZWUxOGU1MWQ2Yzk0NGUxNTc3MmVhZDRmMTA2MDAyMTQ0Njk5MGI5ZTQxMTQwNzFhNGQ5MTA0OTg0YzE+IC9VRSA8PiAvViA0ID4+CmVuZG9iago5IDAgb2JqCjw8IC9UeXBlIC9YUmVmIC9MZW5ndGggNDIgL0ZpbHRlciAvRmxhdGVEZWNvZGUgL0RlY29kZVBhcm1zIDw8IC9Db2x1bW5zIDQgL1ByZWRpY3RvciAxMiA+PiAvVyBbIDEgMiAxIF0gL0luZm8gNiAwIFIgL1Jvb3QgMSAwIFIgL1NpemUgMTAgL0lEIFs8Njg0NmE4NzQxODk1MzJhODcxMjZjMjY3ZTJmYjdmMWU+PDY4NDZhODc0MTg5NTMyYTg3MTI2YzI2N2UyZmI3ZjFlPl0gL0VuY3J5cHQgOCAwIFIgPj4Kc3RyZWFtCnicY2IAAiZGBn4GJgYGQxDrEIjFwIhE/Gcs/svEwDgdKMEYzAAAR8QEeAplbmRzdHJlYW0KZW5kb2JqCnN0YXJ0eHJlZgo4NjMKJSVFT0YK', 'base64'); // AES-128, user pw SURE1990 (test fixture)
function msg(over) {
  return Object.assign({
    from: '919999999999@c.us', fromMe: false, isStatus: false, type: 'chat', body: '', hasMedia: false,
    ptt: false, seconds: 0, mimetype: '',
    async getContact() { return { number: '919999999999', pushname: 'Test Customer', name: 'Test Customer' }; },
    async downloadMedia() { return null; },
  }, over);
}
class BaileysClient extends EventEmitter {
  constructor(opt) { super(); this.authDir = opt.authDir; this.info = null; }
  async initialize() {
    setTimeout(() => this.emit('qr', 'FAKE-QR-STRING'), 100);
    setTimeout(() => { this.info = { wid: { user: '918888888888' } }; this.emit('authenticated'); this.emit('ready'); }, 300);
    setTimeout(() => this.emit('message', msg({ body: 'hi' })), 600);
    setTimeout(() => this.emit('message', msg({
      type: 'image', hasMedia: true, body: 'print this',
      async downloadMedia() { return { buf: PNG, mimetype: 'image/png', filename: 'photo.png' }; },
    })), 1000);
    setTimeout(() => this.emit('message', msg({
      type: 'audio', hasMedia: true, ptt: true, seconds: 5, mimetype: 'audio/ogg; codecs=opus',
      async downloadMedia() { return { buf: Buffer.from('OggSfake'), mimetype: 'audio/ogg; codecs=opus', filename: '' }; },
    })), 1400);
    setTimeout(() => this.emit('message', msg({
      type: 'document', hasMedia: true,
      async downloadMedia() { return { buf: ENC_PDF, mimetype: 'application/pdf', filename: 'eaadhaar.pdf' }; },
    })), 1800);
    setTimeout(() => this.emit('message', msg({ body: 'WRONGPW1' })), 2300);
    setTimeout(() => this.emit('message', msg({ body: 'SURE1990' })), 2800);
  }
  async sendPresenceAvailable() {}
  async sendSeen() {}
  async sendMessage(chatId, content, opts = {}) {
    if (content instanceof MessageMedia) record({ to: chatId, media: content.mimetype, filename: content.filename, caption: opts.caption || '', bytes: Buffer.from(content.data, 'base64').length });
    else record({ to: chatId, text: String(content) });
    return {};
  }
  async getNumberId(digits) { return { _serialized: digits + '@c.us' }; }
  async getContactLidAndPhone() { return []; }
  async logout() { record({ logout: true }); }
  async destroy() {}
}
module.exports = { BaileysClient, MessageMedia };
