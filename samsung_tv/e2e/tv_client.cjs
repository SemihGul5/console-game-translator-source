// The app 1.1.1 (app-1.1.1.js + receiver.js) as a Samsung TV running it, for
// test/samsung_receiver_e2e_test.dart: it connects over a real loopback
// WebSocket to the phone's SamsungTvSession, pairs with the code, passes the
// HDMI test, and prints one JSON line per event:
//   {"event":"ready"}                         HDMI confirmed, ready sent
//   {"event":"packet","packet":…,"covers":[…],"regions":[…]}  after drawing
//   {"event":"closed","code":…}
// Usage: node tv_client.cjs <port> <code> [old]
//   old: behave like the receiver before covers (no features sent).
'use strict';
const {app, coversIn, regionsIn} = require('./fake_tv.cjs');

const port = Number(process.argv[2]);
const code = process.argv[3];
const old = process.argv[4] === 'old';
function emit(value) { process.stdout.write(JSON.stringify(value) + '\n'); }

let tv = null;
// The browser WebSocket API, from Node's own client; every message the app
// handles is reported with what it drew.
class LoggedSocket {
  constructor(url) {
    const socket = new WebSocket(url);
    this.socket = socket;
    socket.onopen = () => { if (this.onopen) this.onopen(); };
    socket.onclose = (event) => {
      emit({event: 'closed', code: event.code});
      if (this.onclose) this.onclose({code: event.code});
    };
    socket.onerror = () => { if (this.onerror) this.onerror(); };
    socket.onmessage = (event) => {
      if (this.onmessage) this.onmessage({data: event.data});
      let packet = null;
      try { packet = JSON.parse(event.data); } catch (_) { return; }
      if (packet.type === 'paired' && tv.elements.confirm.disabled) {
        tv.elements.test.onclick();
        tv.elements.confirm.onclick();
        emit({event: 'ready'});
      } else if (packet.type === 'subtitle' || packet.type === 'presentation' || packet.type === 'clear') {
        const strip = (rows) => rows.map((row) => { const copy = Object.assign({}, row); delete copy.node; return copy; });
        emit({event: 'packet', packet, covers: strip(coversIn(tv.elements.subtitles)), regions: strip(regionsIn(tv.elements.subtitles))});
      }
    };
  }
  get readyState() { return this.socket.readyState; }
  send(data) {
    if (old) {
      // A receiver from before covers: the same messages without the new fields.
      const message = JSON.parse(data);
      delete message.receiver; delete message.features;
      data = JSON.stringify(message);
    }
    this.socket.send(data);
  }
  close() { this.socket.close(); }
}

tv = app({WebSocket: LoggedSocket, endpoint: () => 'ws://127.0.0.1:' + port + '/subtitles'});
tv.elements.code.value = code;
tv.elements.connect.onclick();
process.stdin.on('data', (chunk) => { if (String(chunk).indexOf('quit') >= 0) process.exit(0); });
process.stdin.on('end', () => process.exit(0));
