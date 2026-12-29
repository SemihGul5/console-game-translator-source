// SPDX-License-Identifier: AGPL-3.0-only
// Samsung's TVWindow and the ultra wide monitors (platform.js) on the fake TV. From CouchSubs scripts/tv-tizen.test.js
// (commit 556cb4d; #304, #886, #1934), without the picture methods and Tizen 2.3 that our app does not have.
// Run: node --test samsung_tv/platform.test.cjs
'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {start, sources, root} = require('./e2e/fake_samsung.cjs');

const FULL = ['0', '0', '100%', '100%'];
const load = (width, height, options = {}) => start({page: [width, height], ...options});
const platformOf = (tv) => tv.window.CGT_PLATFORM;
function play(tv, port = 1) {
  const statuses = [];
  platformOf(tv).showHdmi(port, null, (s) => statuses.push(s));
  assert.deepEqual(statuses, ['loading', 'playing']);
  return tv.shown.filter((s) => s.ok).map((s) => s.rect);
}
const inside = (rects, bounds) => rects.filter((r) => !r[2].endsWith('%')).forEach((r) => {
  const [x, y, w, h] = r.map(parseFloat);
  assert.ok(x >= 0 && y >= 0 && x + w <= bounds[0] && y + h <= bounds[1], JSON.stringify(r));
});

test('a 16:9 TV: one window over the whole page, behind it, and the page stays as packaged', () => {
  for (const [w, h] of [[1920, 1080], [1920, 1079], [1920, 1200]]) {
    const tv = load(w, h);
    assert.equal(tv.viewport.content, 'width=1920,initial-scale=1');
    assert.deepEqual(play(tv), [FULL]);
    assert.equal(tv.shown[0].type, 'MAIN');
    assert.equal(tv.shown[0].z, 'BEHIND');
    assert.equal(platformOf(tv).pictureArea(), null);
  }
});

test('an ultra wide page is laid out 1080 high at the screen’s own ratio', () => {
  assert.equal(load(3440, 1440).viewport.content, 'width=2580');
  assert.equal(load(1920, 804).viewport.content, 'width=2579');
  assert.equal(load(1920, 540).viewport.content, 'width=3840');
  const {viewportFor} = platformOf(load(1920, 1080));
  assert.equal(viewportFor(0, 0), null);
  assert.equal(viewportFor(undefined, 1080), null);
  assert.equal(viewportFor(5120, 1440), 'width=3840');
  assert.equal(viewportFor(3840, 2160), null);
});

test('ultra wide: the 16:9 box is asked for inside the area Samsung reports, or the page if it reports none', () => {
  const g8 = load(2580, 1080), rects = play(g8);
  assert.deepEqual(rects, [FULL, ['330px', '0px', '1920px', '1080px']]);
  inside(rects, [2580, 1080]);
  assert.deepEqual({...platformOf(g8).pictureArea()}, {left: 330, top: 0, width: 1920, height: 1080});
  const physical = play(load(2580, 1080, {area: [3440, 1440]}));
  assert.deepEqual(physical.at(-1), ['440px', '0px', '2560px', '1440px']);
  assert.deepEqual(play(load(2580, 1080, {noRect: true})).at(-1), ['330px', '0px', '1920px', '1080px']);
  assert.deepEqual(play(load(3840, 1080)).at(-1), ['960px', '0px', '1920px', '1080px']);
});

test('a monitor that refuses the box keeps the whole picture', () => {
  const tv = load(2580, 1080, {reject: (rect) => !String(rect[2]).endsWith('%')});
  assert.deepEqual(play(tv), [FULL, FULL]);
  assert.equal(platformOf(tv).pictureArea(), null, 'subtitles over the whole screen');
  assert.match(platformOf(tv).diagnostics(), /box 330,0,1920,1080 fail NotSupportedError/);
});

test('pictureRect never leaves its area', () => {
  const {pictureRect} = platformOf(load(1920, 1080));
  for (const area of [[0, 0, 1920, 1080], [0, 0, 3840, 2160], null, [0, 0, 0, 1080]]) assert.equal(pictureRect(area), null);
  for (const area of [[0, 0, 2580, 1080], [0, 0, 3440, 1440], [0, 0, 1921, 804], [0, 0, 5120, 1440]]) inside([[...pictureRect(area)]], area.slice(2));
});

test('Samsung puts the box back to 100% when the game changes the signal: it is asked for again, three times a minute at most', () => {
  const tv = load(2580, 1080);
  play(tv);
  const box = () => tv.shown.filter((s) => s.rect[0] === '330px').length;
  assert.equal(box(), 1);
  tv.signal({width: 3840, height: 2160, frequency: 120, type: 'HDMI'});
  tv.advance(2500);
  assert.equal(box(), 3);
  tv.signal({width: 3840, height: 2160, frequency: 120, type: 'HDMI'});
  tv.advance(2400);
  assert.equal(box(), 3, 'the same signal again changes nothing');
  for (let i = 0; i < 10; i++) { tv.state.rect = ['0px', '0px', '2580px', '1080px']; tv.advance(5000); }
  assert.equal(box(), 6);
});

test('a 16:9 TV is never drawn again on a new signal', () => {
  const tv = load(1920, 1080);
  play(tv);
  tv.signal({width: 3840, height: 2160, frequency: 120, type: 'HDMI'});
  tv.advance(60000);
  assert.equal(tv.shown.length, 1);
});

test('the window cannot be opened at all, or the input does not exist: an error and no picture', () => {
  for (const [options, port, status] of [[{reject: () => true}, 1, 'inputError'], [{}, 4, 'sourceError'], [{noSources: true}, 1, 'sourceError']]) {
    const tv = load(1920, 1080, options), statuses = [];
    platformOf(tv).showHdmi(port, null, (s) => statuses.push(s));
    assert.deepEqual(statuses, ['loading', status]);
    assert.equal(platformOf(tv).hasPicture(), false);
    assert.equal(platformOf(tv).windowShown(), false);
  }
});

// CouchSubs #1934: one yes is enough, so that a working picture is never taken for an empty input.
test('an input counts as playing by the list, by its signal or by its picture', () => {
  const lone = {connected: [3], disconnected: [1, 2]};
  for (const [options, playing] of [[{connected: [1], disconnected: []}, true], [{...lone, signal: true}, true], [{...lone, video: {width: 1920}}, true],
    [{...lone, signal: false, video: {width: 1920}}, false], [lone, false]]) {
    const tv = load(1920, 1080, options), statuses = [];
    platformOf(tv).showHdmi(1, null, (s) => statuses.push(s));
    assert.equal(statuses.includes('playing'), playing, JSON.stringify(options));
    assert.equal(platformOf(tv).hasPicture(), playing);
    assert.equal(platformOf(tv).windowShown(), true);
  }
});

test('an empty input is asked about every second, after three minutes every four, and not behind another app', () => {
  const tv = load(1920, 1080, {connected: [], disconnected: [1]}), statuses = [];
  platformOf(tv).showHdmi(1, null, (s) => statuses.push(s));
  tv.advance(200000);
  assert.deepEqual(statuses, ['loading']);
  assert.equal(tv.opened.length, 1);
  tv.connect(1);
  tv.advance(4000);
  assert.deepEqual(statuses, ['loading', 'playing']);
  assert.equal(tv.opened.length, 2, 'opened once more');
  tv.advance(60000);
  assert.equal(tv.opened.length, 2);
});

test('a second input chosen while the first is still waited for wins', () => {
  const tv = load(1920, 1080, {connected: [2], disconnected: [1]}), first = [], second = [];
  platformOf(tv).showHdmi(1, null, (s) => first.push(s));
  platformOf(tv).showHdmi(2, null, (s) => second.push(s));
  tv.connect(1);
  tv.advance(10000);
  assert.deepEqual(first, ['loading']);
  assert.deepEqual(second, ['loading', 'playing']);
});

test('which input the console is on: the only connected one, else the TV’s own, else the first', () => {
  const find = (options, source) => { const tv = load(1920, 1080, options); if (source) tv.state.source = source; let port; platformOf(tv).findConsolePort((p) => { port = p; }); return port; };
  assert.equal(find({connected: [4]}), 4);
  assert.equal(find({connected: [2, 4]}, {type: 'HDMI', number: 4}), 4);
  assert.equal(find({connected: [2, 4]}, {type: 'TV', number: 1}), 2);
  assert.equal(find({connected: []}), null);
});

test('the TV’s address: cable, Wi-Fi, Samsung’s network API, else none', () => {
  const address = (options) => { let got; platformOf(start(options)).localAddress((ip, mask) => { got = [ip, mask]; }); return got; };
  const wifi = {ipAddress: '192.168.1.50', subnetMask: '255.255.255.0'};
  assert.deepEqual(address({wifi}), ['192.168.1.50', '255.255.255.0']);
  assert.deepEqual(address({wifi, ethernet: {ipAddress: '192.168.1.60', subnetMask: '255.255.252.0'}}), ['192.168.1.60', '255.255.252.0']);
  assert.deepEqual(address({wifi, ethernet: {ipAddress: '0.0.0.0'}}), ['192.168.1.50', '255.255.255.0']);
  assert.deepEqual(address({ip: '10.0.0.5'}).slice(0, 1), ['10.0.0.5']);
  assert.equal(address({ip: '0.0.0.0'})[0], null);
  assert.equal(address({})[0], null);
});

test('a TV without any of Samsung’s APIs still opens the page', () => {
  const vm = require('node:vm');
  const window = {innerWidth: 1920, innerHeight: 1080, addEventListener() {}};
  vm.runInNewContext(sources['platform.js'], {window, document: {addEventListener() {}, querySelector: () => null}, navigator: {}, setTimeout, clearTimeout, setInterval});
  const platform = window.CGT_PLATFORM, statuses = [];
  platform.init(); platform.onRelaunch(() => {});
  platform.showHdmi(1, null, (s) => statuses.push(s));
  assert.deepEqual(statuses, ['loading', 'sourceError']);
  assert.equal(platform.launchParams(), null);
  platform.localAddress((ip) => assert.equal(ip, null));
  platform.findConsolePort((port) => assert.equal(port, null));
  assert.match(platform.diagnostics(), /Tizen \?/);
});

// The setting drew the console's picture small in the corner of 4K and 8K TVs; only the phone's installer adds it, and
// only for ultra wide monitors (WideScreenPackage.kt).
test('config.xml does not ask for the panel’s own resolution', () => {
  const config = fs.readFileSync(path.join(root, 'config.xml'), 'utf8').replace(/<!--[\s\S]*?-->/g, '');
  assert.doesNotMatch(config, /base_screen_resolution|<tizen:metadata/);
});
