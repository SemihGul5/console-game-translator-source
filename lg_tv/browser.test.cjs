// SPDX-License-Identifier: AGPL-3.0-only
// The real page in a real browser (headless Chrome or Edge), on the screens LG TVs report: the panel, the sample, the
// subtitles and the menu covers must be inside the screen and in their place. The method is CouchSubs'
// scripts/tv-webos-zoom.test.js (#1098 there: on a 43LH590V everything was drawn outside the screen).
// Run: node --test lg_tv/browser.test.cjs   (browser: CGT_TEST_BROWSER, CHROME_BIN)
'use strict';
const assert = require('node:assert/strict'), fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const {test} = require('node:test'), {promisify} = require('node:util'), {pathToFileURL} = require('node:url');
const run = promisify(require('node:child_process').execFile);

const browser = [process.env.CGT_TEST_BROWSER, process.env.CHROME_BIN,
  'C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  '/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser',
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'].find((p) => p && fs.existsSync(p));

const cover = (id, text, left, top, width, height) => ({id, text, left, top, width, height, lineHeight: height, area: 0});
const covers = [cover(1, 'Sol üst', .02, .03, .12, .04), cover(2, 'Sağ üst', .86, .03, .12, .04),
  cover(3, 'Sol alt', .02, .93, .12, .04), cover(4, 'Sağ alt', .86, .93, .12, .04)];
const text = 'Kapıyı aç, içeride bekliyorum.\nعد إلى هنا فورًا.';

// In the page, before its own scripts: the TV and the phone.
function before(width, height, ratio, language) {
  Object.defineProperty(window, 'screen', {value: {width, height}});
  Object.defineProperty(window, 'devicePixelRatio', {value: ratio});
  Object.defineProperty(navigator, 'language', {value: language});
  window.PalmSystem = {deviceInfo: '{"platformVersion":"3.4.0","modelName":"TEST"}', launchParams: '{"address":"192.168.1.20:43824","code":"123456"}'};
  window.sent = [];
  window.WebSocket = function () {
    window.phone = this; this.readyState = 1;
    this.send = function (data) { window.sent.push(JSON.parse(data)); };
    this.close = function () {};
  };
}
// After them: pairs, lets the picture come, measures the panel, plays and measures what is drawn.
function after(covers, text) {
  const box = (node) => { const r = node.getBoundingClientRect(); return [r.left, r.top, r.right, r.bottom]; };
  const receive = (packet) => window.phone.onmessage({data: JSON.stringify(packet)});
  const result = {width: innerWidth, height: innerHeight, zoom: window.CGT_ZOOM || 1};
  const el = (id) => document.getElementById(id);
  // Every text of the panel at once, as after a failure: the tallest it gets.
  window.phone.onopen(); receive({type: 'paired', sessionToken: 't'});
  setTimeout(() => {
    const video = document.querySelector('#video-host video');
    ['readyState', 'videoWidth', 'videoHeight'].forEach((name, i) => Object.defineProperty(video, name, {value: [4, 1920, 1080][i]}));
    Object.defineProperty(video, 'paused', {value: false});
    ['loadedmetadata', 'loadeddata', 'canplay', 'playing'].forEach((name) => video.dispatchEvent(new Event(name)));
    result.panel = box(el('controls')); result.sample = el('subtitles').textContent; result.confirm = !el('confirm').disabled;
    result.buttons = [...document.querySelectorAll('#controls button,#controls input,#controls select')].map(box);
    el('confirm').click();
    result.panelHidden = getComputedStyle(el('controls')).display === 'none';
    receive({type: 'subtitle', text, texts: [text], covers, coverMode: true, presentation: {fontSize: 28}});
    result.covers = [...document.querySelectorAll('.cover')].map((node) => ({box: box(node), text: node.textContent}));
    receive({type: 'subtitle', text, texts: [text], covers: [], coverMode: false, presentation: {fontSize: 28}});
    result.regions = [...document.querySelectorAll('.text')].map((node) => ({box: box(node), text: node.textContent}));
    const pre = document.createElement('pre');
    pre.id = 'result'; pre.textContent = btoa(unescape(encodeURIComponent(JSON.stringify(result))));
    document.body.appendChild(pre);
  }, 500);
}

async function measure(width, height, ratio, language) {
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'cgt-lg-'));
  try {
    for (const name of ['viewport.js', 'style.css', 'platform.js']) fs.copyFileSync(path.join(__dirname, name), path.join(temp, name));
    for (const name of ['receiver.js', 'app.js']) fs.copyFileSync(path.join(__dirname, '../samsung_tv', name), path.join(temp, name));
    const html = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8')
      .replace('<script src="viewport.js">', () => `<script>(${before})(${JSON.stringify([width, height, ratio, language]).slice(1, -1)})</script><script src="viewport.js">`)
      .replace('</body>', () => `<script>(${after})(${JSON.stringify(covers)}, ${JSON.stringify(text)})</script></body>`);
    fs.writeFileSync(path.join(temp, 'index.html'), html);
    const {stdout} = await run(browser, ['--headless=new', '--disable-gpu', '--disable-background-networking', '--no-first-run',
      '--no-default-browser-check', '--hide-scrollbars', '--force-device-scale-factor=1', `--window-size=${width},${height}`,
      ...(process.platform === 'linux' ? ['--no-sandbox'] : []), '--allow-file-access-from-files', '--virtual-time-budget=3000',
      '--user-data-dir=' + path.join(temp, 'profile'), '--dump-dom', pathToFileURL(path.join(temp, 'index.html')).href],
    {encoding: 'utf8', timeout: 60000, maxBuffer: 1 << 24});
    const match = /<pre id="result">([A-Za-z0-9+/=]+)<\/pre>/.exec(stdout);
    assert.ok(match, 'the browser measured nothing: ' + stdout.slice(-300));
    return JSON.parse(Buffer.from(match[1], 'base64').toString('utf8'));
  } finally {
    fs.rmSync(temp, {recursive: true, force: true, maxRetries: 5, retryDelay: 200});
  }
}

for (const [width, height, ratio, language, name] of [
  [1920, 1080, 1, 'tr', 'UHD'], [1920, 1080, 1, 'ar', 'UHD'], [1280, 720, 1, 'tr', 'Full HD of 2016-2017'],
  [1280, 720, 1, 'ar', 'Full HD of 2016-2017'], [960, 540, 2, 'en', 'narrow with a pixel ratio'],
]) {
  test(`${name} ${width}x${height} (${language}): panel, subtitle and covers are inside the screen and in place`, {skip: !browser && 'no Chrome or Edge'}, async () => {
    const got = await measure(width, height, ratio, language);
    const inside = (box, what) => assert.ok(box[0] >= -1 && box[1] >= -1 && box[2] <= got.width + 1 && box[3] <= got.height + 1 && box[2] > box[0] && box[3] > box[1],
      `${what} ${JSON.stringify(box)} on ${got.width}x${got.height}`);
    inside(got.panel, 'panel');
    got.buttons.forEach((box, i) => inside(box, 'control ' + i));
    assert.equal(got.confirm, true);
    assert.ok(got.sample.length > 10);
    assert.equal(got.panelHidden, true);
    assert.equal(got.covers.length, 4);
    got.covers.forEach(({box}, i) => {
      inside(box, covers[i].text);
      // The cover lies over the game's own words.
      const c = covers[i], x = (c.left + c.width / 2) * got.width, y = (c.top + c.height / 2) * got.height;
      assert.ok(box[0] <= x && box[2] >= x && box[1] <= y && box[3] >= y, `${c.text} ${JSON.stringify(box)} misses ${x},${y}`);
    });
    assert.ok(got.regions.length >= 1);
    got.regions.forEach(({box}) => inside(box, 'subtitle'));
  });
}
