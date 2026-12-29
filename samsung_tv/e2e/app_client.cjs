// The real Samsung app (platform.js + receiver.js + app.js) as a TV running it, for test/samsung_app_e2e_test.dart: it
// looks for the phone on the pretend home network, connects over a real loopback WebSocket to the phone's session, shows
// a picture on HDMI 1, confirms it once, and prints one JSON line per event:
//   {"event":"panel","status":…,"address":…}   what the setup screen says   {"event":"ready"}   {"event":"closed","code":…}
//   {"event":"packet","packet":…,"covers":[…],"regions":[…]}
// Usage: node app_client.cjs <the phone's real port> [launch parameters as JSON]. The phone is 192.168.1.5:43824 there.
// On stdin: "drop" breaks the connection, "hide", "leave", "open [parameters]", "code <digits>", "quit".
'use strict';
const http = require('node:http');
const {start} = require('./fake_samsung.cjs');
const {coversIn, regionsIn} = require('./fake_tv.cjs');

const PHONE = '192.168.1.5:43824';
const port = Number(process.argv[2]);
const emit = (value) => process.stdout.write(JSON.stringify(value) + '\n');
let tv = null, current = null;

class LiveSocket {
  constructor(url) {
    // The app only takes home addresses; the phone's session of the test listens on this computer.
    const socket = this.socket = current = new WebSocket(url.replace(/\/\/[0-9.]+:\d+/, '//127.0.0.1:' + port));
    emit({event: 'connecting', url});
    socket.onopen = () => { if (this.onopen) this.onopen(); };
    socket.onclose = (event) => { emit({event: 'closed', code: event.code}); if (this.onclose) this.onclose({code: event.code}); };
    socket.onerror = () => { if (this.onerror) this.onerror(); };
    socket.onmessage = (event) => {
      if (this.onmessage) this.onmessage({data: event.data});
      const packet = JSON.parse(event.data);
      if (packet.type === 'paired') {
        // The user sees the game and the sample; the app asks once per input.
        const look = setInterval(() => {
          if (current !== socket) return clearInterval(look);
          if (!tv.elements.confirm.disabled && tv.panel) tv.elements.confirm.onclick();
          if (tv.panel) return;
          clearInterval(look);
          emit({event: 'ready'});
        }, 20);
      } else if (/^(subtitle|presentation|clear)$/.test(packet.type)) {
        const strip = (rows) => rows.map((row) => ({...row, node: undefined}));
        emit({event: 'packet', packet, covers: strip(coversIn(tv.elements.subtitles)), regions: strip(regionsIn(tv.elements.subtitles))});
      }
    };
  }
  get readyState() { return this.socket.readyState; }
  send(data) { emit({event: 'sent', type: JSON.parse(data).type}); this.socket.send(data); }
  close(code) { this.socket.close(code); }
}

// The home network: the phone answers, every other address is silent.
class LiveRequest {
  open(method, url) { this.address = /^http:\/\/([0-9.]+:\d+)\/hello$/.exec(url)[1]; }
  send() {
    if (this.address !== PHONE) { setTimeout(() => this.ontimeout(), 1); return; }
    http.get({host: '127.0.0.1', port, path: '/hello'}, (response) => {
      let body = '';
      response.on('data', (chunk) => { body += chunk; });
      response.on('end', () => {
        // The page may read it only when the phone allows every origin.
        if (response.headers['access-control-allow-origin'] !== '*') return this.onerror();
        this.status = response.statusCode; this.responseText = body; this.onload();
      });
    }).on('error', () => this.onerror());
  }
}

tv = start({live: true, WebSocket: LiveSocket, XMLHttpRequest: LiveRequest, payload: process.argv[3] || undefined,
  ip: '192.168.1.40', connected: [1], disconnected: [], video: {width: 1920, height: 1080}});
let said = '';
setInterval(() => {
  const now = tv.panel ? tv.status + '|' + tv.elements.address.value : '';
  if (now && now !== said) emit({event: 'panel', status: tv.status, address: tv.elements.address.value});
  said = now;
}, 20);
process.stdin.on('data', (chunk) => {
  for (const line of String(chunk).split('\n')) {
    if (line === 'drop') current.close(4000);
    if (line === 'hide') tv.hide(true);
    if (line === 'leave') { tv.key(10009); tv.key(10009); }
    if (line.startsWith('open')) { if (tv.document.hidden) tv.hide(false); tv.relaunch(line.slice(5) || undefined); }
    if (line.startsWith('code ')) { tv.elements.code.value = line.slice(5); tv.elements.connect.onclick(); }
    if (line === 'quit') process.exit(0);
  }
});
process.stdin.on('end', () => process.exit(0));
