// The real LG app (platform.js + receiver.js + app.js) as a TV running it, for test/lg_app_e2e_test.dart: opened with the
// launch parameters the phone sends over SSH, it connects over a real loopback WebSocket to the phone's session, shows a
// picture on HDMI 1, confirms, and prints one JSON line per event:
//   {"event":"ready"}   {"event":"packet","packet":…,"covers":[…],"regions":[…]}   {"event":"closed","code":…}
// Usage: node tv_client.cjs <launch parameters as JSON>. "drop" on stdin breaks the connection, "quit" ends.
'use strict';
const {start} = require('./fake_lg.cjs');
const {coversIn, regionsIn} = require('../../samsung_tv/e2e/fake_tv.cjs');

const launch = process.argv[2];
const emit = (value) => process.stdout.write(JSON.stringify(value) + '\n');
let tv = null, current = null;

class LiveSocket {
  constructor(url) {
    // The app only takes home addresses; the phone's session of the test listens on this computer.
    const socket = this.socket = current = new WebSocket(url.replace(/\/\/[0-9.]+:/, '//127.0.0.1:'));
    socket.onopen = () => { if (this.onopen) this.onopen(); };
    socket.onclose = (event) => { emit({event: 'closed', code: event.code}); if (this.onclose) this.onclose({code: event.code}); };
    socket.onerror = () => { if (this.onerror) this.onerror(); };
    socket.onmessage = (event) => {
      if (this.onmessage) this.onmessage({data: event.data});
      const packet = JSON.parse(event.data);
      if (packet.type === 'paired') {
        // The app asks the TV which input the console is on before it opens one.
        const look = setInterval(() => {
          if (!tv.video) return;
          clearInterval(look);
          if (!tv.video.readyState) { tv.video.picture(); tv.elements.confirm.onclick(); }
          emit({event: 'ready'});
        }, 20);
      } else if (/^(subtitle|presentation|clear)$/.test(packet.type)) {
        const strip = (rows) => rows.map((row) => ({...row, node: undefined}));
        emit({event: 'packet', packet, covers: strip(coversIn(tv.elements.subtitles)), regions: strip(regionsIn(tv.elements.subtitles))});
      }
    };
  }
  get readyState() { return this.socket.readyState; }
  send(data) { this.socket.send(data); }
  close(code) { this.socket.close(code); }
}

tv = start({launch, live: true, WebSocket: LiveSocket, inputs: [{id: 'HDMI_1', port: 1, label: 'PS5', activate: true}]});
process.stdin.on('data', (chunk) => {
  if (String(chunk).includes('drop')) current.close(4000);
  // The PS button: the TV leaves the app; later the phone opens it again ("open <launch parameters>").
  if (String(chunk).includes('hide')) tv.hide(true);
  if (String(chunk).includes('leave')) { tv.key(461); tv.key(461); }
  const opened = /open (.*)/.exec(String(chunk));
  if (opened) { tv.hide(false); tv.relaunch(JSON.parse(opened[1])); }
  if (String(chunk).includes('quit')) process.exit(0);
});
process.stdin.on('end', () => process.exit(0));
