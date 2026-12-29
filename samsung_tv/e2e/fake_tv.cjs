// A fake Samsung TV for the receiver's tests: a small DOM, tizen.tvwindow,
// webapis.appcommon, timers that run only when a test says so, and a clock.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

// Text width of the fake canvas: half the font size per character, so tests
// can work out every layout by hand.
function fakeWidth(text, font) {
  const px = Number((/([0-9.]+)px/.exec(font) || [0, 10])[1]);
  return Array.from(text).length * px * 0.5;
}

function node(tag) {
  const n = {
    tagName: tag.toUpperCase(), style: {}, children: [], disabled: false, value: '', dir: '', className: '',
    src: '', alt: '', _text: '', parentNode: null,
    appendChild(child) { this.children.push(child); child.parentNode = this; return child; },
    removeChild(child) { this.children.splice(this.children.indexOf(child), 1); child.parentNode = null; return child; },
    get firstChild() { return this.children[0]; },
    focus() {}, querySelectorAll() { return []; },
    getContext() {
      return {font: '10px sans-serif', measureText(text) { return {width: fakeWidth(text, this.font)}; }};
    },
    set textContent(value) { this._text = String(value); this.children = []; },
    // As the DOM: the text of the children (an icon reads as U+FFFC, a line break as \n).
    get textContent() {
      if (!this.children.length) return this._text;
      return this.children.map((c) => c.tagName === 'BR' ? '\n' : c.tagName === 'IMG' ? '￼' : c.textContent).join('');
    },
  };
  return n;
}
const doc = {createElement: node};

/** Every cover box drawn in `container`: its place, colours and lines. */
function coversIn(container) {
  return container.children.filter((c) => c.className === 'cover').map((box) => {
    const text = box.children[0];
    return {
      left: parseFloat(box.style.left), top: parseFloat(box.style.top),
      width: parseFloat(box.style.width), height: parseFloat(box.style.height),
      background: box.style.backgroundColor, radius: box.style.borderRadius,
      dir: text.dir, align: text.style.textAlign, color: text.style.color, fontSize: parseFloat(text.style.fontSize),
      shadow: text.style.textShadow, text: text.textContent, node: text,
    };
  });
}
function regionsIn(container) {
  return container.children.filter((c) => c.className === 'region').map((region) => ({
    left: region.style.left, top: region.style.top, text: region.children[0].textContent, dir: region.children[0].dir,
    node: region.children[0],
  }));
}

/**
 * Runs version 1.1.1 of the app, which users still have on their TVs (app-1.1.1.js), as the TV would. Options: language, WebSocket class, tizen,
 * webapis, endpoint (override for loopback tests). Returns the handles.
 */
function app(options) {
  const o = options || {};
  const receiver = require('../receiver.js');
  const elements = {}, events = {}, timers = [], sockets = [], screensaver = [], hdmi = [];
  for (const id of ['controls', 'instructions', 'address', 'code', 'addressLabel', 'codeLabel', 'connect', 'test',
    'confirm', 'disconnect', 'hdmi', 'subtitles', 'status', 'limits', 'support']) {
    elements[id] = node(id === 'hdmi' ? 'select' : 'div');
  }
  elements.address.value = '192.168.1.20:43824'; elements.code.value = '123456';
  const clock = {now: 1_000_000};
  const document = {hidden: false, documentElement: {}, getElementById: (id) => elements[id], createElement: node,
    addEventListener: (name, fn) => { events[name] = fn; }};
  class FakeSocket {
    constructor(url) { this.url = url; this.readyState = 1; this.sent = []; sockets.push(this); }
    send(data) { this.sent.push(JSON.parse(data)); }
    close() { this.readyState = 3; if (this.onclose) this.onclose({code: 1000}); }
  }
  const tizen = o.tizen || {
    systeminfo: {getPropertyValue(name, ok) { ok({connected: [{type: 'HDMI', number: 1}, {type: 'HDMI', number: 3}]}); }},
    tvwindow: {
      setSource(source, ok) { hdmi.push(['source', source.number]); ok(); },
      show(ok, fail, rect, type, z) { hdmi.push(['show', rect, z]); ok(); },
      hide(ok) { hdmi.push(['hide']); ok(); },
    },
  };
  const webapis = o.webapis === null ? undefined : (o.webapis || {appcommon: {
    AppCommonScreenSaverState: {SCREEN_SAVER_OFF: 0, SCREEN_SAVER_ON: 1},
    setScreenSaver(state, ok) { screensaver.push(state); if (ok) ok(); },
  }});
  const TvReceiver = Object.assign({}, receiver);
  if (o.endpoint) TvReceiver.endpoint = o.endpoint;
  const window = {tizen, webapis, innerHeight: 1080, innerWidth: 1920, addEventListener: (name, fn) => { events[name] = fn; }};
  const context = {navigator: {language: o.language || 'tr'}, document, window, TvReceiver, tizen, webapis, JSON,
    WebSocket: o.WebSocket || FakeSocket,
    Date: {now: () => clock.now},
    setTimeout(fn, ms) { timers.push({fn, ms, at: clock.now + (ms || 0), done: false}); return timers.length; },
    clearTimeout(id) { if (id && timers[id - 1]) timers[id - 1].done = true; },
    setInterval() { return 1; }, clearInterval() {}};
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, 'app-1.1.1.js'), 'utf8'), context);
  /** Moves the clock and runs every timer that is due, in order. */
  function advance(ms) {
    const until = clock.now + ms;
    for (;;) {
      const due = timers.filter((t) => !t.done && t.at <= until).sort((a, b) => a.at - b.at)[0];
      if (!due) break;
      clock.now = Math.max(clock.now, due.at); due.done = true; due.fn();
    }
    clock.now = until;
  }
  return {elements, events, timers, sockets, document, window, screensaver, hdmi, clock, advance,
    pending: () => timers.filter((t) => !t.done)};
}

module.exports = {node, doc, fakeWidth, coversIn, regionsIn, app};
