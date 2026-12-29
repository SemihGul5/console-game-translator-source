// A fake Samsung TV for the app's tests: a small DOM, Samsung's TVWindow and system APIs, the home network, localStorage and
// timers that run only when a test moves the clock. The real platform.js, receiver.js and app.js run in it. The TVWindow
// behaves as Samsung documents it: a rectangle outside the area is refused with NotSupportedError, an empty input opens
// without an error (from CouchSubs scripts/tv-tizen.test.js, commit 556cb4d).
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.join(__dirname, '..');
const sources = Object.fromEntries(['platform.js', 'receiver.js', 'app.js'].map((file) => [file, fs.readFileSync(path.join(root, file), 'utf8')]));
const version = /version="(\d+\.\d+\.\d+)"/.exec(fs.readFileSync(path.join(root, 'config.xml'), 'utf8').replace(/<\?xml[^>]*>/, ''))[1];
const ids = ['controls', 'instructions', 'addressLabel', 'codeLabel', 'connect', 'test', 'confirm', 'disconnect', 'subtitles', 'status',
  'limits', 'support', 'diagnostics', 'notice', 'video-host', 'version'];

/**
 * network: {'192.168.1.20:43824': {app, waiting, known}} what phones answer on /hello, or a function(address).
 * connected/disconnected: HDMI numbers; signal: TVWindow's own signal (Tizen 5.5); video: the picture's size or null.
 */
function start(options = {}) {
  let clock = 1_000_000, timers = [], nextTimer = 1, active = null;
  const sockets = [], events = {}, windowEvents = {}, probes = [], shown = [], opened = [], screensaver = [], keys = [];
  const storage = options.storage || {};
  const tvState = {connected: options.connected || [1, 3], disconnected: options.disconnected || [2], signal: options.signal, video: options.video === undefined ? null : options.video,
    source: {type: 'HDMI', number: 1}, rect: null, network: options.network || {}, hidden: 0, exits: 0};

  class Element {
    constructor(tag) {
      Object.assign(this, {tagName: tag.toUpperCase(), children: [], style: {}, attributes: {}, parentNode: null, disabled: false,
        value: '', dir: '', className: '', _text: ''});
    }
    get firstChild() { return this.children[0] || null; }
    appendChild(child) { child.parentNode = this; this.children.push(child); return child; }
    removeChild(child) { this.children = this.children.filter((c) => c !== child); child.parentNode = null; return child; }
    set textContent(value) { this._text = String(value); this.children = []; }
    get textContent() { return this.children.length ? this.children.map((c) => c.tagName === 'BR' ? '\n' : c.tagName === 'IMG' ? '￼' : c.textContent).join('') : this._text; }
    querySelectorAll() { return ['address', 'code', 'connect', 'hdmi', 'test', 'confirm', 'disconnect'].map((id) => elements[id]); }
    getContext() { return {font: '', measureText(text) { return {width: Array.from(text).length * parseFloat(/([0-9.]+)px/.exec(this.font)[1]) / 2}; }}; }
    focus() { active = this; }
  }
  const elements = {};
  for (const id of ids) elements[id] = new Element('div');
  elements.address = new Element('input'); elements.code = new Element('input'); elements.hdmi = new Element('select');
  elements.confirm.disabled = true; elements.version.textContent = version;
  const page = options.page || [1920, 1080], area = options.area || page;
  const viewport = {content: 'width=1920,initial-scale=1', getAttribute() { return this.content; }, setAttribute(_, value) { this.content = value; }};

  const document = {
    hidden: false, documentElement: new Element('html'),
    get activeElement() { return active; },
    getElementById: (id) => elements[id], createElement: (tag) => new Element(tag),
    querySelector: (query) => query === 'meta[name="viewport"]' ? viewport : null,
    addEventListener: (name, fn) => { (events[name] = events[name] || []).push(fn); },
  };
  class FakeSocket {
    constructor(url) { Object.assign(this, {url, readyState: 1, sent: []}); sockets.push(this); }
    send(data) { this.sent.push(JSON.parse(data)); }
    close(code) { if (this.readyState === 3) return; this.readyState = 3; if (this.onclose) this.onclose({code: code || 1000}); }
    /** The phone's side. */
    receive(packet) { this.onmessage({data: JSON.stringify(packet)}); }
    pair(token) { this.onopen(); this.receive({type: 'paired', sessionToken: token || 'token'}); }
    of(type) { return this.sent.filter((m) => m.type === type); }
  }
  // GET /hello: a phone answers at once, any other address is silent until the timeout.
  class FakeRequest {
    open(method, url) { this.address = /^http:\/\/([0-9.]+:\d+)\/hello$/.exec(url)[1]; }
    send() {
      probes.push(this.address);
      const network = tvState.network, answer = typeof network === 'function' ? network(this.address) : network[this.address];
      if (answer) later(() => { this.status = 200; this.responseText = typeof answer === 'string' ? answer : JSON.stringify(answer); this.onload(); }, 5);
      else later(() => this.ontimeout(), this.timeout);
    }
  }
  const px = (rect) => rect.map((v) => String(v).endsWith('%') ? null : parseFloat(v));
  const tizen = {
    systeminfo: {
      getCapability(key) { if (/platform\.version$/.test(key) && options.tizen) return options.tizen; throw new Error('NotSupportedError'); },
      getPropertyValue(name, ok, fail) {
        if (name === 'VIDEOSOURCE') {
          if (options.noSources) return fail(new Error('NotSupportedError'));
          const list = (numbers) => numbers.map((number) => ({type: 'HDMI', number}));
          return ok({connected: [{type: 'TV', number: 1}, ...list(tvState.connected)], disconnected: list(tvState.disconnected)});
        }
        const address = options[name === 'ETHERNET_NETWORK' ? 'ethernet' : 'wifi'];
        if (address) ok(address); else fail(new Error('NotSupportedError'));
      },
    },
    tvwindow: {
      setSource(source, ok, fail) {
        if (options.setSource && !options.setSource(source.number)) return fail(new Error('InvalidStateError'));
        opened.push(source.number); tvState.source = source; ok(source, 'MAIN');
      },
      getSource: () => Object.assign({}, tvState.source, tvState.signal === undefined ? {} : {signal: tvState.signal}),
      getVideoResolution(type) { if (type !== 'MAIN') throw new Error('TypeMismatchError'); return tvState.video; },
      show(ok, fail, rect, type, z) {
        const entry = {rect: [...rect], type, z, ok: false}, [x, y, w, h] = px(rect);
        shown.push(entry);
        if ((options.reject && options.reject(rect)) || (w !== null && (x < 0 || y < 0 || x + w > area[0] || y + h > area[1]))) {
          return fail(Object.assign(new Error('outside'), {name: 'NotSupportedError'}));
        }
        entry.ok = true;
        tvState.rect = w === null ? [0, 0, ...area].map((v) => v + 'px') : [...rect];
        ok([...rect], type);
      },
      hide(ok) { tvState.hidden++; if (ok) ok(); },
      getRect: options.noRect ? undefined : (ok) => ok(tvState.rect && [...tvState.rect]),
      addVideoResolutionChangeListener(fn) { tvState.resolution = fn; return 1; },
    },
    tvinputdevice: {registerKey(key) { if (options.noKeys) throw new Error('SecurityError'); keys.push(key); }},
    application: {getCurrentApplication: () => ({
      getRequestedAppControl: () => ({appControl: {data: tvState.payload === undefined ? [] : [{key: 'PAYLOAD', value: [tvState.payload]}]}}),
      exit() { tvState.exits++; },
    })},
  };
  if (options.payload !== undefined) tvState.payload = options.payload;
  const webapis = options.webapis === null ? undefined : {
    appcommon: {AppCommonScreenSaverState: {SCREEN_SAVER_OFF: 0, SCREEN_SAVER_ON: 1}, setScreenSaver(state, ok) { screensaver.push(state); ok(); }},
    network: {getIp() { if (options.ip) return options.ip; throw new Error('SecurityError'); }},
  };
  const window = {
    innerWidth: page[0], innerHeight: page[1], tizen, webapis,
    localStorage: {getItem: (k) => k in storage ? storage[k] : null, setItem: (k, v) => { storage[k] = String(v); }, removeItem: (k) => { delete storage[k]; }},
    addEventListener: (name, fn) => { (windowEvents[name] = windowEvents[name] || []).push(fn); },
  };
  class FakeDate { getTime() { return clock; } static now() { return clock; } }
  const later = (fn, ms, every) => { const id = nextTimer++; timers.push({id, at: clock + (ms || 0), fn, ms, every}); return id; };
  const cancel = (id) => { timers = timers.filter((x) => x.id !== id); };
  const context = {
    window, document, tizen, webapis, navigator: {language: options.language || 'tr', userAgent: 'Mozilla/5.0 (Linux; Tizen 2.4.0) AppleWebkit/538.1'},
    JSON, Math, Number, String, Array, Object, isFinite, isNaN, parseFloat, Date: options.live ? Date : FakeDate,
    WebSocket: options.WebSocket || FakeSocket, XMLHttpRequest: options.XMLHttpRequest || FakeRequest,
    setTimeout: (fn, ms) => later(fn, ms), clearTimeout: cancel, setInterval: (fn, ms) => later(fn, ms, ms), clearInterval: cancel,
  };
  // For tv_client.cjs: the phone is real, so the clock is too.
  if (options.live) Object.assign(context, {setTimeout, clearTimeout, setInterval, clearInterval});
  vm.createContext(context);
  for (const [filename, code] of Object.entries(sources)) vm.runInContext(code, context, {filename});

  const tv = {
    elements, sockets, storage, window, document, probes, shown, opened, screensaver, keys, viewport, state: tvState,
    get socket() { return sockets[sockets.length - 1]; },
    get subtitle() { return elements.subtitles.textContent; },
    get panel() { return elements.controls.style.display !== 'none'; },
    get status() { return elements.status.textContent; },
    get notice() { return elements.notice.style.display === 'block' ? elements.notice.textContent : ''; },
    get timers() { return timers; },
    advance(ms) {
      const until = clock + ms;
      for (;;) {
        const due = timers.filter((x) => x.at <= until).sort((a, b) => a.at - b.at)[0];
        if (!due) break;
        clock = Math.max(clock, due.at);
        if (due.every) due.at += due.every; else cancel(due.id);
        due.fn();
      }
      clock = until;
    },
    /** Time passes while the phone answers. */
    alive(ms) { for (let passed = 0; passed < ms; passed += 5000) { this.advance(Math.min(5000, ms - passed)); this.socket.receive({type: 'ping'}); } },
    key(keyCode) { (events.keydown || []).forEach((fn) => fn({keyCode, preventDefault() {}})); },
    hide(hidden) { document.hidden = hidden; (events.visibilitychange || []).forEach((fn) => fn({})); },
    /** Opened again: by the developer connection without, by the remote-control connection with parameters. */
    relaunch(payload) { tvState.payload = payload; (windowEvents.appcontrol || []).forEach((fn) => fn({})); },
    /** The HDMI input wakes up. */
    connect(number) {
      tvState.disconnected = tvState.disconnected.filter((n) => n !== number);
      if (!tvState.connected.includes(number)) tvState.connected.push(number);
    },
    signal(info) { if (tvState.resolution) tvState.resolution(info); },
  };
  return tv;
}

module.exports = {start, sources, root, version};
