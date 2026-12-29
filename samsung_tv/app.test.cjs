// The Samsung app on a fake TV (e2e/fake_samsung.cjs): finding the phone, HDMI, subtitles, Home, the remote. The same app.js
// runs on LG: lg_tv/app.test.cjs. Run: node --test samsung_tv/app.test.cjs   (acorn: npm install in this folder)
'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {start, sources, root, version} = require('./e2e/fake_samsung.cjs');
const {coversIn, regionsIn} = require('./e2e/fake_tv.cjs');

const wifi = {ipAddress: '192.168.1.50', subnetMask: '255.255.255.0'};
const PHONE = '192.168.1.20:43824', known = {app: 'console-game-translator', waiting: true, known: true};
const stranger = {app: 'console-game-translator', waiting: true, known: false};
const line = (text) => ({type: 'subtitle', text, texts: [text], presentation: {}});
const FULL = ['0', '0', '100%', '100%'];

/** Found the phone, confirmed HDMI before, playing. */
function playing(options = {}) {
  const tv = start({wifi, network: {[PHONE]: known}, storage: {'cgt.phone': PHONE, 'cgt.hdmiPort': '1'}, ...options});
  tv.advance(100);
  tv.socket.pair();
  return tv;
}

test('opened by the phone the first time: finds it on the network, connects without a code, asks about HDMI once', () => {
  const tv = start({wifi, network: {[PHONE]: known}, connected: [3], disconnected: [1, 2]});
  assert.equal(tv.sockets.length, 0);
  tv.advance(1500);
  assert.equal(tv.socket.url, 'ws://' + PHONE + '/subtitles');
  tv.socket.pair();
  assert.deepEqual(tv.socket.sent[0], {type: 'pair', known: true, receiver: 2, features: ['covers', 'rich', 'hold'], app: version});
  assert.equal(tv.storage['cgt.phone'], PHONE);
  assert.deepEqual(tv.opened, [3], 'the only connected input');
  assert.deepEqual(tv.shown[0], {rect: FULL, type: 'MAIN', z: 'BEHIND', ok: true});
  assert.equal(tv.panel, true);
  assert.match(tv.subtitle, /Örnek altyazı/);
  assert.equal(tv.socket.of('ready').length, 0, 'not before the user has seen both');
  tv.elements.confirm.onclick();
  assert.deepEqual(tv.socket.of('ready')[0], {type: 'ready', hdmiVisible: true, input: 3, receiver: 2, features: ['covers', 'rich', 'hold'], app: version});
  assert.equal(tv.panel, false);
  assert.equal(tv.storage['cgt.hdmiPort'], '3');
});

test('every later time nothing is asked: last address, saved input, subtitles', () => {
  const tv = playing();
  assert.deepEqual(tv.probes, [PHONE], 'no scan');
  assert.equal(tv.panel, false);
  assert.equal(tv.socket.of('ready')[0].input, 1);
  tv.socket.receive(line('Merhaba'));
  assert.equal(tv.subtitle, 'Merhaba');
});

test('a phone that got a new address is found by the scan', () => {
  const tv = start({wifi, network: {'192.168.1.77:43824': known}, storage: {'cgt.phone': PHONE}});
  tv.advance(20000);
  assert.equal(tv.probes[0], PHONE);
  assert.equal(tv.socket.url, 'ws://192.168.1.77:43824/subtitles');
  tv.socket.pair();
  assert.equal(tv.storage['cgt.phone'], '192.168.1.77:43824');
});

test('a phone whose usual port is taken is found on the next ones', () => {
  const tv = start({wifi, network: {'192.168.1.20:43826': known}});
  tv.advance(60000);
  assert.equal(tv.socket.url, 'ws://192.168.1.20:43826/subtitles');
});

test('no TV address: the common home networks are tried; Samsung’s own network API is the second source', () => {
  const guessed = start({network: {'192.168.0.9:43824': known}});
  guessed.advance(60000);
  assert.equal(guessed.socket.url, 'ws://192.168.0.9:43824/subtitles');
  const own = start({ip: '10.20.30.40', network: {'10.20.30.7:43824': known}});
  own.advance(5000);
  assert.equal(own.socket.url, 'ws://10.20.30.7:43824/subtitles');
  assert.ok(own.probes.every((address) => address.startsWith('10.20.30.')));
});

// CouchSubs scripts/tv-discovery.test.js: networks up to /22, the TV's own block first, never another network.
test('the blocks to look in follow the TV’s network mask, at most a /22', () => {
  const {CGT_SUBNETS: blocks} = start({}).window;
  const list = (ip, mask) => [...blocks(ip, mask)];
  assert.deepEqual(list('192.168.1.50', '255.255.255.0'), ['192.168.1']);
  assert.deepEqual(list('192.168.1.50', null), ['192.168.1']);
  assert.deepEqual(list('192.168.5.50', '255.255.254.0'), ['192.168.5', '192.168.4']);
  assert.deepEqual(list('192.168.70.9', '/22'), ['192.168.70', '192.168.68', '192.168.69', '192.168.71']);
  assert.deepEqual(list('10.0.9.9', '255.0.0.0'), ['10.0.9', '10.0.8', '10.0.10', '10.0.11']);
  assert.deepEqual(list('192.168.1.50', '255.0.255.0'), ['192.168.1'], 'not a mask');
  assert.deepEqual(list('8.8.8.8', '255.255.255.0'), [], 'not a home network');
});

test('never more than 24 questions at a time; another device or a broken answer is not a phone', () => {
  const tv = start({wifi, network: (address) => address === '192.168.1.3:43824' ? '<html>router</html>' : address === '192.168.1.4:43824' ? {app: 'other', known: true} : null});
  let most = 0;
  for (let i = 0; i < 100; i++) { tv.advance(100); most = Math.max(most, tv.timers.filter((t) => t.ms === 1200).length); }
  assert.equal(most, 24);
  tv.advance(32000);
  assert.equal(tv.sockets.length, 0);
  assert.match(tv.status, /Telefon bulunamadı/);
});

test('it goes on looking: a phone that opens later is found by itself', () => {
  const tv = start({wifi});
  tv.advance(60000);
  assert.equal(tv.sockets.length, 0);
  tv.state.network = {[PHONE]: known};
  tv.advance(60000);
  assert.equal(tv.socket.url, 'ws://' + PHONE + '/subtitles');
});

test('a phone that does not know this TV yet: only its code is left to type', () => {
  const tv = start({wifi, network: {[PHONE]: stranger}});
  tv.advance(2000);
  assert.equal(tv.sockets.length, 0);
  assert.equal(tv.elements.address.value, PHONE);
  assert.equal(tv.document.activeElement, tv.elements.code);
  assert.match(tv.status, /6 haneli kodu/);
  tv.elements.code.value = '123456';
  tv.advance(90000);
  assert.match(tv.status, /6 haneli kodu/, 'the search says nothing while the user types');
  tv.elements.connect.onclick();
  tv.socket.pair();
  assert.deepEqual(tv.socket.sent[0], {type: 'pair', code: '123456', receiver: 2, features: ['covers', 'rich', 'hold'], app: version});
});

test('an older phone app answers no question: address and code are typed as before', () => {
  const tv = start({wifi});
  tv.advance(500);
  tv.elements.address.value = '192.168.1.20:51234'; tv.elements.code.value = '654321';
  tv.elements.connect.onclick();
  assert.equal(tv.socket.url, 'ws://192.168.1.20:51234/subtitles');
  tv.socket.pair();
  assert.equal(tv.socket.sent[0].code, '654321');
  const probes = tv.probes.length;
  tv.alive(120000);
  assert.equal(tv.probes.length, probes, 'connected: nothing is searched');
  // Its session ended for good: the TV goes back to looking.
  for (let i = 0; i < 10; i++) { if (tv.socket.readyState === 1) tv.socket.close(1006); tv.advance(2000); }
  assert.ok(tv.probes.length > probes);
});

test('the remote-control connection opens the app with address and code: no search', () => {
  const tv = start({wifi, payload: JSON.stringify({address: PHONE, code: '123456'})});
  assert.equal(tv.socket.url, 'ws://' + PHONE + '/subtitles');
  tv.socket.pair();
  assert.equal(tv.socket.sent[0].code, '123456');
  assert.equal(tv.probes.length, 0);
  // As Samsung wraps it, also as text within.
  assert.equal(start({payload: JSON.stringify({values: {address: PHONE, code: '123456'}})}).sockets.length, 1);
  assert.equal(start({payload: JSON.stringify({values: JSON.stringify({address: PHONE, code: '123456'})})}).sockets.length, 1);
  // Nothing outside the home network, nothing broken.
  for (const payload of ['{', 'null', '5', '"x"', JSON.stringify({address: '8.8.8.8:43824', code: '123456'})]) assert.equal(start({payload}).sockets.length, 0, payload);
});

test('brought to the front by the developer connection ("resumed", no parameters): looks for the phone at once', () => {
  const tv = start({wifi});
  tv.advance(25000);
  tv.state.network = {[PHONE]: known}; tv.storage['cgt.phone'] = PHONE;
  tv.relaunch();
  tv.advance(20);
  assert.equal(tv.socket.url, 'ws://' + PHONE + '/subtitles');
  tv.socket.pair();
  // While the phone answers, opening it once more changes nothing.
  tv.relaunch();
  assert.equal(tv.sockets.length, 1);
  // The phone no longer sees this TV though the line looks open here: a new one is made.
  tv.advance(7000);
  tv.relaunch();
  tv.advance(2000);
  assert.equal(tv.sockets.length, 2);
});

test('the first connected input is only a guess with several: the user picks another one', () => {
  const tv = start({wifi, network: {[PHONE]: known}, connected: [1, 3]});
  tv.advance(1500); tv.socket.pair();
  assert.deepEqual(tv.opened, [1]);
  tv.elements.hdmi.value = '3';
  tv.elements.test.onclick();
  assert.deepEqual(tv.opened, [1, 3]);
  tv.elements.confirm.onclick();
  assert.equal(tv.storage['cgt.hdmiPort'], '3');
});

// CouchSubs #1934: Samsung opens an input nothing plays on without an error.
test('nothing on the saved input: the panel asks after a while, and the console waking up starts the subtitles', () => {
  const tv = playing({connected: [3], disconnected: [1, 2], signal: false});
  assert.equal(tv.socket.of('ready').length, 0);
  tv.advance(12000);
  assert.equal(tv.panel, true);
  assert.match(tv.status, /HDMI 1 girişinden görüntü gelmedi/);
  tv.connect(1); tv.state.signal = true;
  tv.advance(1000);
  assert.equal(tv.socket.of('ready').length, 1);
  assert.equal(tv.panel, false);
  assert.deepEqual(tv.opened, [1, 1], 'an input opened while empty is opened once more');
});

test('a TV that reports nothing although the game is there: the user confirms, and is not asked again', () => {
  const tv = playing({connected: [], disconnected: [1, 2, 3], signal: false});
  tv.advance(12000);
  assert.match(tv.subtitle, /Örnek altyazı/);
  assert.equal(tv.elements.confirm.disabled, false);
  tv.elements.confirm.onclick();
  assert.equal(tv.socket.of('ready').length, 1);
  tv.alive(60000);
  assert.equal(tv.panel, false);
  const next = start({wifi, network: {[PHONE]: known}, storage: tv.storage, connected: [], disconnected: [1, 2, 3], signal: false});
  next.advance(100); next.socket.pair();
  assert.equal(next.socket.of('ready').length, 1);
});

test('a TV that does not tell its inputs says so; one refused by the TV asks for another', () => {
  const none = playing({noSources: true});
  assert.equal(none.panel, true);
  assert.equal(none.socket.of('ready').length, 0);
  const refused = playing({setSource: (port) => port !== 1});
  assert.equal(refused.panel, true);
  assert.match(refused.status, /HDMI 1/);
  refused.elements.hdmi.value = '3'; refused.elements.test.onclick(); refused.elements.confirm.onclick();
  assert.equal(refused.socket.of('ready').length, 1);
});

test('the remote’s 1-4 open that input or build a black picture again', () => {
  const tv = playing();
  assert.deepEqual(tv.keys, ['1', '2', '3', '4']);
  tv.key(51);
  assert.deepEqual(tv.opened, [1, 3]);
  assert.equal(tv.socket.of('input').at(-1).input, 3);
  assert.equal(tv.storage['cgt.hdmiPort'], '3');
  tv.key(51);
  assert.deepEqual(tv.opened, [1, 3, 3]);
  assert.equal(playing({noKeys: true}).panel, false, 'a TV without that API still works');
});

test('a short drop keeps the subtitle and resumes the session', () => {
  const tv = playing();
  tv.socket.receive(line('Merhaba'));
  tv.socket.close(1006);
  assert.equal(tv.subtitle, 'Merhaba');
  assert.equal(tv.panel, false);
  tv.advance(1000);
  assert.equal(tv.sockets.length, 2);
  tv.socket.pair();
  assert.deepEqual(tv.socket.sent[0], {type: 'resume', sessionToken: 'token', receiver: 2, features: ['covers', 'rich', 'hold'], app: version});
  assert.equal(tv.socket.of('ready').length, 1);
  tv.alive(60000);
  assert.equal(tv.subtitle, 'Merhaba');
});

test('a longer drop clears the subtitle but not the game; then the phone is looked for and all goes on by itself', () => {
  const back = playing();
  back.socket.receive(line('Merhaba'));
  back.state.network = {};
  back.socket.close(1006);
  for (let i = 0; i < 30; i++) { back.advance(1000); if (back.socket.readyState === 1) back.socket.close(1006); }
  assert.equal(back.subtitle, '');
  assert.equal(back.panel, false, 'nothing covers the game');
  assert.match(back.notice, /Telefon bağlantısı kesildi/);
  back.state.network = {'192.168.1.99:43824': known};
  for (let i = 0; i < 90 && !back.socket.url.includes('.99:'); i++) back.advance(1000);
  assert.equal(back.socket.url, 'ws://192.168.1.99:43824/subtitles');
  back.socket.pair('another');
  assert.deepEqual(back.socket.sent[0].type, 'pair');
  assert.equal(back.socket.of('ready').length, 1);
  assert.equal(back.notice, '');
});

test('a new session of the phone refuses the old key: the TV joins the new one without a code', () => {
  const tv = playing();
  tv.socket.close(1001);
  tv.advance(1000);
  tv.socket.onopen(); tv.socket.close(1008);
  assert.equal(tv.subtitle, '');
  tv.advance(2100);
  tv.socket.pair('new');
  assert.equal(tv.socket.sent[0].known, true);
  assert.equal(tv.socket.of('ready').length, 1);
});

test('a wrong typed code says so and does not retry it', () => {
  const tv = start({wifi});
  tv.elements.address.value = PHONE; tv.elements.code.value = '000000';
  tv.elements.connect.onclick();
  tv.socket.onopen(); tv.socket.close(1008);
  assert.match(tv.status, /kodu kabul etmedi/);
  tv.advance(20000);
  assert.equal(tv.sockets.length, 1);
});

test('Home: the phone hears it with how long the app was open; back in front the input, subtitle and session return', () => {
  const tv = playing();
  tv.socket.receive(line('Merhaba'));
  tv.advance(1900);
  const first = tv.socket;
  tv.hide(true);
  assert.equal(first.of('hidden')[0].open, 2);
  assert.equal(first.readyState, 3);
  assert.equal(tv.subtitle, '');
  assert.equal(tv.screensaver.at(-1), 1);
  tv.advance(300000);
  assert.equal(tv.sockets.length, 1);
  const probes = tv.probes.length;
  tv.hide(false);
  assert.equal(tv.subtitle, 'Merhaba');
  assert.equal(tv.panel, false);
  assert.deepEqual(tv.opened, [1, 1]);
  assert.equal(tv.screensaver.at(-1), 0);
  tv.socket.pair();
  assert.equal(tv.socket.of('resume').length, 1);
  assert.equal(tv.socket.of('ready').length, 1);
  assert.equal(tv.probes.length, probes);
  // Opened again by the phone in the same moment: still one connection.
  tv.relaunch();
  assert.equal(tv.sockets.length, 2);
});

test('back in front an input that cannot be shown any more clears the subtitle and asks', () => {
  let fine = true;
  const tv = playing({setSource: () => fine});
  tv.socket.receive(line('Merhaba'));
  tv.hide(true); fine = false; tv.hide(false);
  assert.equal(tv.subtitle, '');
  assert.equal(tv.panel, true);
  assert.match(tv.status, /HDMI/);
});

test('Home before the HDMI confirmation brings the question back', () => {
  const tv = start({wifi, network: {[PHONE]: known}});
  tv.advance(1500); tv.socket.pair();
  tv.hide(true); tv.hide(false);
  tv.socket.pair();
  assert.equal(tv.panel, true);
  assert.equal(tv.socket.of('ready').length, 0);
  assert.match(tv.subtitle, /Örnek altyazı/);
});

test('Back opens the panel, twice leaves: the phone hears it and nothing is searched any more', () => {
  const tv = playing();
  tv.key(10009);
  assert.equal(tv.panel, true);
  tv.elements.confirm.onclick();
  assert.equal(tv.panel, false);
  tv.key(10009); tv.key(10009);
  assert.equal(tv.sockets[0].of('left').length, 1);
  const probes = tv.probes.length;
  tv.advance(60000);
  assert.equal(tv.state.exits, 1);
  assert.equal(tv.probes.length, probes);
});

test('“Disconnect” stays disconnected until the user presses “Connect” or the phone opens the app', () => {
  const tv = playing();
  tv.elements.disconnect.onclick();
  tv.advance(120000);
  assert.equal(tv.sockets.length, 1);
  tv.elements.connect.onclick();
  tv.advance(100);
  assert.equal(tv.sockets.length, 2);
  tv.socket.pair();
  tv.elements.disconnect.onclick();
  tv.relaunch();
  tv.advance(100);
  assert.equal(tv.sockets.length, 3);
});

test('the screensaver is off from the moment the game is shown', () => {
  assert.equal(start({}).screensaver.length, 0);
  assert.equal(playing().screensaver.at(-1), 0);
  assert.equal(playing({webapis: null}).panel, false, 'a TV without that API still works');
});

test('covers from the phone are drawn at the TV’s real size; packets over 1 MiB are ignored', () => {
  const tv = playing();
  const cover = {id: 1, text: 'Kapıyı aç, içeride bekliyorum.', left: .3, top: .8, width: .4, height: .05, lineHeight: .05, area: 0};
  tv.socket.receive({type: 'subtitle', text: '', texts: [''], covers: [cover], presentation: {subtitleRegions: [{left: .1, top: .78, width: .8, height: .2}], subtitleStyles: [{coverEnglish: true}]}});
  const [box] = coversIn(tv.elements.subtitles);
  assert.equal(box.text, cover.text);
  assert.ok(box.left <= .3 * 1920 && box.left + box.width >= .7 * 1920 && box.top <= .8 * 1080 && box.top + box.height >= .85 * 1080);
  tv.socket.receive({...line('Büyük'), pad: 'x'.repeat(600000)});
  assert.equal(regionsIn(tv.elements.subtitles)[0].text, 'Büyük');
  tv.socket.receive({...line('Çok büyük'), pad: 'x'.repeat(1100000)});
  assert.equal(regionsIn(tv.elements.subtitles)[0].text, 'Büyük');
});

// CouchSubs #304, #886.
test('an ultra wide monitor: the game in the middle, the subtitles over the game and not over the whole screen', () => {
  const tv = playing({page: [2580, 1080]});
  assert.equal(tv.viewport.content, 'width=2580');
  assert.deepEqual(tv.shown.map((s) => s.rect), [FULL, ['330px', '0px', '1920px', '1080px']]);
  tv.socket.receive(line('Merhaba'));
  assert.equal(tv.elements.subtitles.style.left, '330px');
  assert.equal(tv.elements.subtitles.style.width, '1920px');
  const normal = playing();
  assert.equal(normal.viewport.content, 'width=1920,initial-scale=1', 'a TV’s page is not touched');
  assert.equal(normal.elements.subtitles.style.width, '100%');
});

test('the phone’s log gets the Tizen version and what happened to the picture, never a subtitle, code or address', () => {
  const tv = playing({tizen: '6.0'});
  tv.socket.receive(line('gizli replik'));
  tv.signal({width: 3840, height: 2160, frequency: 60, type: 'HDMI'});
  tv.socket.close(1006); tv.advance(1000); tv.socket.pair();
  const text = tv.sockets.flatMap((s) => s.of('log')).map((m) => m.text).join('\n');
  assert.match(text, /tv Tizen 6\.0 page 1920x1080/);
  assert.match(text, /hdmi open 1 \(start\)/);
  assert.match(text, /hdmi links 1,3 signal \? video 0 \(showing 1\)/);
  assert.match(text, /hdmi signal 3840\/2160\/60\/HDMI/);
  assert.match(text, /phone link closed 1006 while playing/);
  assert.doesNotMatch(text, /gizli|123456|192\.168/);
});

test('English and Arabic TVs, also in the search and the sample', () => {
  assert.match(start({language: 'en-US'}).elements.connect.textContent, /Connect/);
  assert.equal(start({language: 'de-DE'}).document.documentElement.lang, 'en');
  for (const language of ['ar', 'ar-SA', 'ar-EG']) {
    const tv = start({language, wifi, network: {[PHONE]: known}});
    assert.equal(tv.document.documentElement.dir, 'rtl');
    assert.equal(tv.elements.connect.textContent, 'اتصال');
    tv.advance(1500); tv.socket.pair();
    assert.match(tv.subtitle, /ترجمة تجريبية/);
    assert.equal(tv.elements.subtitles.children[0].children[0].dir, 'rtl');
    tv.elements.confirm.onclick();
    tv.socket.receive({...line('English game text'), presentation: {textDirection: 'ltr'}});
    assert.equal(tv.elements.subtitles.children[0].children[0].dir, 'ltr');
  }
});

test('the page has every element the script uses, in the fake TV too', () => {
  const html = fs.readFileSync(path.join(root, 'index.html'), 'utf8'), tv = start({});
  for (const [, id] of sources['app.js'].matchAll(/el\('([a-zA-Z-]+)'\)/g)) { assert.ok(html.includes(`id="${id}"`), id); assert.ok(tv.elements[id], id); }
  assert.ok(html.indexOf('platform.js') < html.indexOf('receiver.js') && html.indexOf('receiver.js') < html.indexOf('"app.js"'));
  assert.match(html, /connect-src ws:\/\/\*:\* http:\/\/\*:\*;/, 'the phone is asked over http and spoken to over a WebSocket');
  assert.match(html, /id="address" dir="ltr"/);
});
