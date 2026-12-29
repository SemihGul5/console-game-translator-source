// The LG app (Beta) end to end on a fake TV: node --test lg_tv/*.test.cjs
'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {start, sources, root} = require('./e2e/fake_lg.cjs');

const launch = JSON.stringify({address: '192.168.1.20:43824', code: '123456'});
const consoleOn2 = [
  {id: 'HDMI_1', port: 1, label: 'Kablo TV', activate: true},
  {id: 'HDMI_2', port: 2, label: 'PlayStation 5', activate: true},
  {id: 'HDMI_3', port: 3, activate: false},
];
const line = (text) => ({type: 'subtitle', text, texts: [text], presentation: {fontSize: 28}});
/** Opened from the phone, paired, picture up on an input confirmed before. */
function playing(options) {
  const tv = start({launch, storage: {'cgt.hdmiPort': '2'}, ...options});
  tv.socket.pair(); tv.video.picture();
  return tv;
}

test('opened from the phone it pairs by itself, finds the console and asks once that gameplay and text are visible', () => {
  const tv = start({launch, inputs: consoleOn2});
  assert.equal(tv.socket.url, 'ws://192.168.1.20:43824/subtitles');
  tv.socket.pair();
  const hello = tv.socket.of('pair')[0];
  assert.equal(hello.code, '123456');
  assert.deepEqual(Array.from(hello.features), ['covers', 'rich', 'hold']);
  assert.equal(hello.app, '0.1.1');
  assert.equal(tv.video.input, 'ext://hdmi:2');
  assert.equal(tv.elements.confirm.disabled, true);
  tv.video.picture();
  assert.match(tv.subtitle, /Örnek altyazı/);
  assert.equal(tv.elements.confirm.disabled, false);
  assert.equal(tv.socket.of('ready').length, 0, 'not before the user says so');
  tv.elements.confirm.onclick();
  assert.equal(tv.socket.of('ready')[0].hdmiVisible, true);
  assert.equal(tv.storage['cgt.hdmiPort'], '2');
  assert.equal(tv.panel, false);
  tv.socket.receive(line('Merhaba dünya'));
  assert.equal(tv.subtitle, 'Merhaba dünya');
});

test('next time nothing is asked: subtitles start as soon as the picture is there', () => {
  const tv = playing();
  assert.equal(tv.video.input, 'ext://hdmi:2');
  assert.equal(tv.socket.of('ready').length, 1);
  assert.equal(tv.panel, false);
});

test('draws the place, menu covers and button icons of the phone like the Samsung app', () => {
  const tv = playing();
  tv.socket.receive({type: 'subtitle', texts: ['Üstte'], covers: [{id: 1, text: 'HARİTA', left: .4, top: .1, width: .2, height: .04, fit: true}],
    presentation: {subtitleRegions: [{left: .3, top: .05, width: .4, height: .1}]}});
  const [region, cover] = tv.elements.subtitles.children;
  assert.equal(region.style.left, '30%');
  assert.equal(region.style.top, '5%');
  assert.equal(cover.className, 'cover');
  assert.equal(cover.textContent, 'HARİTA');
});

test('a wrong or old code stops with an explanation; a new launch from the phone connects again', () => {
  const tv = start({launch});
  tv.socket.onopen(); tv.socket.close(1008);
  assert.match(tv.elements.status.textContent, /kabul etmedi/);
  tv.advance(60000);
  assert.equal(tv.sockets.length, 1, 'no retries');
  tv.relaunch({address: '192.168.1.20:50000', code: '654321'});
  assert.equal(tv.sockets.length, 2);
  assert.equal(tv.socket.url, 'ws://192.168.1.20:50000/subtitles');
  tv.socket.onopen();
  assert.equal(tv.socket.of('pair')[0].code, '654321');
});

test('launch parameters only reach private addresses; a plain launch disturbs nothing', () => {
  assert.equal(start({launch: JSON.stringify({address: '8.8.8.8:80', code: '123456'})}).sockets.length, 0);
  assert.equal(start({launch: 'bozuk'}).sockets.length, 0);
  assert.equal(start({}).sockets.length, 0);
  const tv = playing();
  tv.relaunch({});
  assert.equal(tv.sockets.length, 1);
  assert.equal(tv.panel, false);
});

test('a short drop keeps the subtitle and the picture; the TV resumes with its token', () => {
  const tv = playing();
  tv.socket.receive(line('Kalan satır'));
  const video = tv.video;
  tv.socket.close(1006);
  assert.equal(tv.subtitle, 'Kalan satır');
  tv.advance(1000);
  assert.equal(tv.sockets.length, 2);
  tv.socket.pair('token');
  assert.equal(tv.socket.of('resume')[0].sessionToken, 'token');
  assert.equal(tv.socket.of('ready').length, 1);
  assert.equal(tv.subtitle, 'Kalan satır');
  assert.equal(tv.video, video, 'the HDMI picture is not touched');
});

test('a long drop clears the text, says so over the game and goes on by itself when the phone is back', () => {
  const tv = playing();
  tv.socket.receive(line('Eski satır'));
  tv.socket.close(1006);
  for (let i = 0; i < 12; i++) { tv.advance(1000); if (tv.socket.readyState === 1) tv.socket.close(1006); }
  assert.equal(tv.subtitle, '');
  assert.equal(tv.panel, false, 'the game stays visible');
  assert.match(tv.notice, /bağlantısı kesildi/);
  tv.advance(2000);
  tv.socket.pair('token');
  assert.equal(tv.socket.of('ready').length, 1);
  assert.equal(tv.notice, '');
});

test('Home and back: closes the link, then resumes with the last subtitle', () => {
  const tv = playing();
  tv.socket.receive(line('Son satır'));
  tv.hide(true);
  assert.equal(tv.socket.readyState, 3);
  assert.equal(tv.subtitle, '');
  tv.advance(30000);
  assert.equal(tv.sockets.length, 1, 'nothing runs behind other apps');
  tv.hide(false);
  assert.equal(tv.subtitle, 'Son satır');
  tv.socket.pair('token');
  assert.equal(tv.socket.of('ready').length, 1);
});

test('the remote’s HDMI number rebuilds a black picture or switches the input, and the input is kept', () => {
  const tv = playing();
  tv.socket.receive(line('Yazı'));
  const before = tv.video;
  tv.key(50);
  tv.advance(1000);
  assert.notEqual(tv.video, before);
  assert.equal(tv.video.input, 'ext://hdmi:2');
  assert.equal(tv.subtitle, 'Yazı', 'subtitles go on');
  tv.key(51);
  assert.equal(tv.video.input, 'ext://hdmi:3');
  assert.equal(tv.storage['cgt.hdmiPort'], '2', 'not before its picture is there');
  tv.video.picture();
  assert.equal(tv.storage['cgt.hdmiPort'], '3');
});

test('digits typed into the code field do not switch the input', () => {
  const tv = start({});
  tv.key(50);
  assert.equal(tv.videos.length, 0);
});

test('no picture: asks for the right input, and starts by itself if the console is switched on later', () => {
  const tv = start({launch, storage: {'cgt.hdmiPort': '1'}});
  tv.socket.pair();
  tv.advance(12000);
  assert.equal(tv.panel, true);
  assert.match(tv.elements.status.textContent, /HDMI 1 girişinden görüntü gelmedi/);
  while (!tv.video) tv.advance(500); // The watchdog is building it again.
  tv.video.picture();
  assert.equal(tv.panel, false);
  assert.equal(tv.socket.of('ready').length, 1);
});

test('choosing an input in the panel shows the sample again before it is used', () => {
  const tv = playing();
  tv.key(461);
  assert.equal(tv.panel, true);
  tv.elements.hdmi.value = '4';
  tv.elements.test.onclick();
  assert.equal(tv.socket.of('notReady').length, 1);
  tv.video.picture();
  assert.equal(tv.socket.of('ready').length, 1, 'still the first one');
  tv.elements.confirm.onclick();
  assert.equal(tv.socket.of('ready').length, 2);
  assert.equal(tv.storage['cgt.hdmiPort'], '4');
});

test('Back opens the panel, confirm returns to the game, Back twice leaves and lets HDMI go', () => {
  const tv = playing();
  tv.key(461);
  assert.equal(tv.panel, true);
  tv.elements.confirm.onclick();
  assert.equal(tv.panel, false);
  tv.key(461); tv.key(461);
  assert.equal(tv.socket.readyState, 3);
  assert.equal(tv.video, undefined);
  tv.advance(500);
  assert.equal(tv.window.closed, true);
});

test('the phone’s log gets the TV model and what happened to the picture, never a subtitle, code or address', () => {
  const tv = playing();
  tv.socket.receive(line('gizli replik'));
  tv.advance(2000);
  tv.socket.close(1006);
  tv.advance(1000);
  tv.socket.pair('token');
  const text = tv.sockets.flatMap((s) => s.of('log')).map((m) => m.text).join('\n');
  assert.match(text, /hdmi open 2 \(start\)/);
  assert.match(text, /hdmi picture 2 1920x1080/);
  assert.match(text, /tv webOS 7\.4\.0 55NANO756PA/);
  assert.match(text, /phone link closed 1006 while playing/);
  assert.doesNotMatch(text, /gizli|123456|192\.168/);
});

test('the log cannot flood the phone', () => {
  const tv = playing();
  for (let i = 0; i < 1000; i++) tv.window.CGT_TVLOG('x'.repeat(500));
  const logs = tv.socket.of('log');
  assert.ok(logs.length <= 200);
  assert.ok(logs.every((m) => m.text.length <= 200));
});

test('a 1280x720 page (Full HD LG of 2016-2017) draws subtitles for its own size and shrinks only the panel', () => {
  const tv = playing({screen: {width: 1280, height: 720}});
  assert.equal(tv.document.documentElement.style.zoom, undefined);
  assert.equal(tv.elements.controls.style.zoom, '0.6667');
  tv.socket.receive(line('Yazı'));
  const size = parseFloat(tv.elements.subtitles.children[0].children[0].style.fontSize);
  assert.ok(Math.abs(size - 28 * 720 / 540) < 0.01, `${size}`);
});

test('the TV may start its screen saver only while no HDMI picture is open', () => {
  assert.equal(start({}).window.CGT_KEEP_AWAKE, undefined);
  assert.equal(playing().window.CGT_KEEP_AWAKE, true);
});

test('English and Arabic TVs', () => {
  assert.match(start({language: 'en-US'}).elements.connect.textContent, /Connect/);
  const arabic = start({language: 'ar'});
  assert.equal(arabic.document.documentElement.dir, 'rtl');
});

test('all scripts are ES5: webOS 3 and 4 have old browsers', () => {
  const acorn = require('acorn');
  for (const [name, code] of Object.entries({...sources, 'viewport.js': fs.readFileSync(path.join(root, 'viewport.js'), 'utf8')})) {
    assert.doesNotThrow(() => acorn.parse(code, {ecmaVersion: 5}), name);
  }
});

test('the page has every element the script uses, and one version everywhere', () => {
  const html = fs.readFileSync(path.join(root, 'index.html'), 'utf8');
  for (const [, id] of sources['app.js'].matchAll(/el\('([a-zA-Z-]+)'\)/g)) assert.ok(html.includes(`id="${id}"`), id);
  const info = JSON.parse(fs.readFileSync(path.join(root, 'appinfo.json'), 'utf8'));
  assert.equal(/id="version">([^<]+)</.exec(html)[1], info.version);
  assert.match(info.id, /^[a-z0-9.-]+$/);
  assert.equal(info.resolution, '1920x1080', 'the phone rewrites it to 1280x720 for old Full HD TVs');
  for (const icon of [info.icon, info.largeIcon]) assert.ok(fs.existsSync(path.join(root, icon)));
});

test('the bundled package is this very source (else: python tool/package_lg_receiver.py)', () => {
  const ipk = fs.readFileSync(path.join(root, '../assets/tv/lg-receiver.ipk'));
  let tar = null;
  for (let at = 8; at < ipk.length;) {
    const size = parseInt(ipk.toString('latin1', at + 48, at + 58), 10);
    // A TV whose clock is behind refuses files "from the future" (CouchSubs scripts/test_normalize_ipk.py).
    assert.ok(parseInt(ipk.toString('latin1', at + 16, at + 28), 10) < 1577836800, 'time stamp of the archive');
    if (ipk.toString('latin1', at, at + 16).startsWith('data.tar.gz')) tar = require('node:zlib').gunzipSync(ipk.subarray(at + 60, at + 60 + size));
    at += 60 + size + size % 2;
  }
  const text = (data) => data.toString('latin1').replace(/\r\n/g, '\n');
  const found = [];
  for (let at = 0; tar[at]; ) {
    assert.ok(parseInt(tar.toString('latin1', at + 136, at + 148), 8) < 1577836800, 'time stamp in the package');
    const name = tar.toString('utf8', at, at + 100).replace(/\0.*$/s, ''), size = parseInt(tar.toString('latin1', at + 124, at + 136), 8);
    if (size && name.includes('/applications/')) {
      const file = name.split('/').pop();
      found.push(file);
      const source = fs.readFileSync(path.join(root, /^(receiver|app)\.js$/.test(file) ? '../samsung_tv/' + file : file));
      assert.ok(text(tar.subarray(at + 512, at + 512 + size)) === text(source), `${file} is not the source`);
    }
    at += 512 + Math.ceil(size / 512) * 512;
  }
  assert.deepEqual(found.sort(), ['app.js', 'appinfo.json', 'icon.png', 'index.html', 'largeIcon.png', 'platform.js', 'receiver.js', 'style.css', 'viewport.js']);
});

test('the phone learns which HDMI input is shown, also after the remote switched it', () => {
  const tv = playing();
  assert.equal(tv.socket.of('ready')[0].input, 2);
  tv.key(51); tv.video.picture();
  assert.equal(tv.socket.of('input').at(-1).input, 3);
});

test('leaving on purpose is told to the phone, so that it does not bring the app back; Home is not', () => {
  const home = playing();
  home.hide(true);
  assert.equal(home.sockets[0].of('left').length, 0);
  const back = playing();
  back.key(461); back.key(461);
  assert.equal(back.sockets[0].of('left').length, 1);
  const button = playing();
  button.elements.disconnect.onclick();
  assert.equal(button.sockets[0].of('left').length, 1);
});

test('brought back by the phone after the PS button: same session, input and subtitle, one connection', () => {
  const tv = playing();
  tv.socket.receive(line('Son satır'));
  tv.hide(true);
  tv.hide(false);
  tv.relaunch({address: '192.168.1.20:43824', session: 'token'});
  assert.equal(tv.sockets.length, 2);
  assert.equal(tv.subtitle, 'Son satır');
  tv.socket.pair('token');
  assert.equal(tv.socket.of('ready')[0].input, 2);
  assert.equal(tv.panel, false);
});

test('started anew by the phone (the TV was off): goes on with the session, nothing is asked', () => {
  const tv = start({launch: JSON.stringify({address: '192.168.1.20:43824', session: 'kept'}), storage: {'cgt.hdmiPort': '2'}});
  tv.socket.pair('kept');
  assert.equal(tv.socket.of('resume')[0].sessionToken, 'kept');
  tv.video.picture();
  assert.equal(tv.panel, false);
  assert.equal(tv.socket.of('ready').length, 1);
  assert.equal(start({launch: JSON.stringify({address: '8.8.8.8:43824', session: 'kept'})}).sockets.length, 0);
});

// CouchSubs #1598 (scripts/tv-discovery.test.js): the console is on another input than the kept one.
test('the TV jumped to another input twice: the app goes there; once, or to a dead input, it stays', () => {
  const input = (port, signal, console) => ({id: 'HDMI_' + port, port, label: console ? 'PS5' : 'HDMI ' + port, activate: signal});
  const go = (inputs, ports, wait) => {
    const tv = playing({inputs});
    for (const port of ports) { tv.advance(wait || 5000); tv.relaunch({address: '192.168.1.20:43824', session: 'token', seenInput: port}); }
    return tv.video.input;
  };
  const both = [input(1, true), input(2, true)];
  assert.equal(go(both, [1]), 'ext://hdmi:2');
  assert.equal(go(both, [1, 1]), 'ext://hdmi:1');
  assert.equal(go(both, [1, 1], 130000), 'ext://hdmi:2', 'forgotten after two minutes');
  assert.equal(go(both, [2, 2, 9, 9]), 'ext://hdmi:2');
  assert.equal(go([input(1, false), input(2, true)], [1, 1]), 'ext://hdmi:2', 'nothing plays there');
  assert.equal(go([input(1, true), input(2, true, true)], [1, 1]), 'ext://hdmi:2', 'the console plays here');
});
