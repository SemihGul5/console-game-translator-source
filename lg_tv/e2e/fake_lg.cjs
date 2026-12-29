// A fake LG TV for the app's tests: a small DOM with <video>, webOS' Luna bridge, localStorage, and timers that run only
// when a test moves the clock. The real platform.js, receiver.js (the Samsung app's) and app.js run in it.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.join(__dirname, '..');
const read = (file) => fs.readFileSync(path.join(root, file), 'utf8');
const sources = {
  'platform.js': read('platform.js'),
  'receiver.js': read('../samsung_tv/receiver.js'),
  'app.js': read('../samsung_tv/app.js'),
};

function start(options = {}) {
  let clock = 1_000_000, timers = [], nextTimer = 1;
  const videos = [], sockets = [], events = {}, windowEvents = {}, luna = [];
  const storage = options.storage || {};
  let active = null;

  class Element {
    constructor(tag) {
      Object.assign(this, {tagName: tag.toUpperCase(), children: [], style: {}, listeners: {}, attributes: {}, parentNode: null,
        disabled: false, value: '', dir: '', className: '', _text: ''});
      if (tag === 'video') {
        Object.assign(this, {readyState: 0, videoWidth: 0, videoHeight: 0, currentTime: 0, paused: false, ended: false, error: null});
        videos.push(this);
      }
    }
    get firstChild() { return this.children[0] || null; }
    setAttribute(name, value) { this.attributes[name] = value; }
    removeAttribute(name) { delete this.attributes[name]; }
    addEventListener(name, fn) { (this.listeners[name] = this.listeners[name] || []).push(fn); }
    appendChild(child) { child.parentNode = this; this.children.push(child); return child; }
    removeChild(child) { this.children = this.children.filter((c) => c !== child); child.parentNode = null; return child; }
    set innerHTML(_) { this.children.forEach((c) => { c.parentNode = null; }); this.children = []; }
    set textContent(value) { this._text = String(value); this.children = []; }
    get textContent() { return this.children.length ? this.children.map((c) => c.tagName === 'BR' ? '\n' : c.textContent).join('') : this._text; }
    querySelectorAll() { return ['address', 'code', 'connect', 'hdmi', 'test', 'confirm', 'disconnect'].map((id) => elements[id]); }
    getContext() { return {font: '', measureText(text) { return {width: text.length * parseFloat(/([0-9.]+)px/.exec(this.font)[1]) / 2}; }}; }
    focus() { active = this; }
    fire(name) { (this.listeners[name] || []).slice().forEach((fn) => fn({type: name})); }
    play() { this.paused = false; }
    pause() { this.paused = true; }
    load() {}
    /** The HDMI picture arrived. */
    picture() {
      Object.assign(this, {readyState: 4, videoWidth: 1920, videoHeight: 1080});
      this.fire('loadeddata'); this.fire('playing');
    }
    /** Which HDMI input this <video> shows. */
    get input() { return this.children[0] && this.children[0].attributes.src; }
  }
  const elements = {};
  for (const id of ['controls', 'instructions', 'addressLabel', 'codeLabel', 'connect', 'test', 'confirm', 'disconnect', 'subtitles',
    'status', 'limits', 'support', 'diagnostics', 'notice', 'video-host', 'version']) elements[id] = new Element('div');
  elements.address = new Element('input'); elements.code = new Element('input'); elements.hdmi = new Element('select');
  elements.confirm.disabled = true;
  elements.version.textContent = '0.1.1';

  const document = {
    hidden: false, documentElement: new Element('html'),
    get activeElement() { return active; },
    getElementById: (id) => elements[id], createElement: (tag) => new Element(tag), querySelector: (query) =>
      query === '#video-host video' ? elements['video-host'].children[0] || null : null,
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
  class PalmServiceBridge {
    call(uri, payload) {
      luna.push({uri, payload: JSON.parse(payload)});
      if (uri.endsWith('/getAllInputStatus') && options.inputs) this.onservicecallback(JSON.stringify({devices: options.inputs}));
    }
  }
  const screen = options.screen || {width: 1920, height: 1080};
  const window = {
    innerWidth: screen.width, innerHeight: screen.height, screen, devicePixelRatio: 1,
    navigator: {userAgent: 'Chrome/79'},
    PalmSystem: {deviceInfo: JSON.stringify({platformVersion: '7.4.0', modelName: '55NANO756PA'}), launchParams: options.launch || '{}',
      platformBack() { window.left = true; }},
    localStorage: {getItem: (k) => k in storage ? storage[k] : null, setItem: (k, v) => { storage[k] = String(v); }, removeItem: (k) => { delete storage[k]; }},
    addEventListener: (name, fn) => { (windowEvents[name] = windowEvents[name] || []).push(fn); },
    location: {reload() { window.reloaded = true; }}, close() { window.closed = true; },
  };
  class FakeDate { getTime() { return clock; } static now() { return clock; } }
  const later = (fn, ms, every) => { const id = nextTimer++; timers.push({id, at: clock + (ms || 0), fn, every}); return id; };
  const context = {
    window, document, navigator: {language: options.language || 'tr'}, JSON, Math, Number, String, Array, Object, isFinite, encodeURIComponent,
    Date: options.live ? Date : FakeDate, WebSocket: options.WebSocket || FakeSocket, PalmServiceBridge,
    XMLHttpRequest: class { open() {} send() { Object.assign(this, {readyState: 4, responseText: '{"version":"0.1.1"}'}); this.onreadystatechange(); } },
    setTimeout: (fn, ms) => later(fn, ms), clearTimeout: (id) => { timers = timers.filter((x) => x.id !== id); },
    setInterval: (fn, ms) => later(fn, ms, ms), clearInterval: (id) => { timers = timers.filter((x) => x.id !== id); },
  };
  // For tv_client.cjs: the phone is real, so the clock is too.
  if (options.live) Object.assign(context, {setTimeout, clearTimeout, setInterval, clearInterval});
  vm.createContext(context);
  for (const [filename, code] of Object.entries(sources)) {
    vm.runInContext(code, context, {filename});
    // As in the browser, where `this` is the window.
    if (filename === 'receiver.js') { context.TvReceiver = context.TvReceiver || window.TvReceiver; }
  }
  const tv = {
    elements, sockets, videos, storage, window, luna, document,
    get socket() { return sockets[sockets.length - 1]; },
    get video() { return elements['video-host'].children[0]; },
    get subtitle() { return elements.subtitles.textContent; },
    get panel() { return elements.controls.style.display !== 'none'; },
    get notice() { return elements.notice.style.display === 'block' ? elements.notice.textContent : ''; },
    advance(ms) {
      const until = clock + ms;
      for (;;) {
        const due = timers.filter((x) => x.at <= until).sort((a, b) => a.at - b.at)[0];
        if (!due) break;
        clock = Math.max(clock, due.at);
        if (due.every) due.at += due.every; else timers = timers.filter((x) => x !== due);
        due.fn();
      }
      clock = until;
    },
    key(keyCode) { (events.keydown || []).forEach((fn) => fn({keyCode, preventDefault() {}})); },
    hide(hidden) { document.hidden = hidden; (events.visibilitychange || []).forEach((fn) => fn({})); },
    relaunch(detail) { (events.webOSRelaunch || []).forEach((fn) => fn({detail})); },
  };
  return tv;
}

module.exports = {start, sources, root};
