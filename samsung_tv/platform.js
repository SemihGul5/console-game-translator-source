// SPDX-License-Identifier: AGPL-3.0-only
// Samsung Tizen's side of our TV app; LG's is lg_tv/platform.js and app.js runs on both. From CouchSubs
// tv-tizen/platform.js (commit 556cb4d): the HDMI picture is Samsung's TVWindow BEHIND the page. Left out: Tizen 2.3 (our
// app needs 2.4), the Yellow key's picture methods and the 4K surface workarounds. Added: `picture` is only reported once
// something really plays on the input. Written in ES5 only: Tizen 2.4 (2016 TVs) runs an old browser.
(function () {
  'use strict';
  // Colour and number keys belong to the TV unless an app asks for them.
  var KEYS = ['1', '2', '3', '4'];
  var FULL_SCREEN = ['0', '0', '100%', '100%'];
  // Clearly wider than 16:9 (1.78): 21:9 monitors are 2.33 to 2.39, 32:9 ones 3.56.
  var WIDE_RATIO = 1.9;
  var PAGE_HEIGHT = 1080;
  var REWINDOW_DELAYS = [700, 2500], WATCH_INTERVAL = 5000, RESET_LIMIT = 3;
  // How often an input that shows nothing yet is asked again, and for how long that often.
  var LIVE_MS = 1000, LIVE_SLOW_MS = 4000, LIVE_FAST_FOR_MS = 180000;
  var TRUST_KEY = 'cgt.trustPicture';

  var generation = 0, wantedPort = 0, wantedStatus = null;
  var shownPort = 0, live = false, linkText = '', pictureLog = '';
  var liveTimer = null, rewindowTimers = [], watchTimer = null;
  var acceptedRect = null, rectTrusted = true, resetTimes = [], watchOff = false;
  var resolutionListening = false, lastResolution = null;

  function tvLog(text) { try { if (typeof window.CGT_TVLOG === 'function') window.CGT_TVLOG(text); } catch (e) {} }
  function now() { return new Date().getTime(); }
  function errorText(e) { return e ? String(e.name || e.code || e.message || e).slice(0, 40) : 'error'; }

  function tizenVersion() {
    try {
      var version = String(tizen.systeminfo.getCapability('http://tizen.org/feature/platform.version') || '');
      if (version) return version;
    } catch (e) {}
    try {
      var match = /Tizen\s+(\d+\.\d+)/.exec(navigator.userAgent || '');
      return match ? match[1] : '';
    } catch (e) { return ''; }
  }

  // --- Ultra wide Samsung monitors (CouchSubs #304, #886) ---
  // On a page wider than 16:9 the console's picture gets a 16:9 window in the middle and the subtitles are drawn over that
  // window. TVs never get here: their page is 1920x1080 and the TV scales it to its panel by itself.
  function viewportFor(width, height) {
    if (!(width > 0) || !(height > 0)) return null;
    var ratio = width / height;
    return ratio >= WIDE_RATIO ? 'width=' + Math.round(PAGE_HEIGHT * ratio) : null;
  }
  function isWide() { return viewportFor(window.innerWidth, window.innerHeight) !== null; }
  function fitWideScreen() {
    try {
      var content = viewportFor(window.innerWidth, window.innerHeight), meta = document.querySelector('meta[name="viewport"]');
      if (content && meta) meta.setAttribute('content', content);
    } catch (e) {}
  }
  function parseRect(rect) {
    if (!rect || rect.length !== 4) return null;
    var out = [];
    for (var i = 0; i < 4; i++) {
      var text = String(rect[i]);
      if (text.indexOf('%') >= 0) return null;
      var value = parseFloat(text);
      if (isNaN(value)) return null;
      out.push(value);
    }
    return out[0] >= 0 && out[1] >= 0 && out[2] > 0 && out[3] > 0 ? out : null;
  }
  // The 16:9 window inside `area` ([x, y, w, h], what "100%" covers); null when "100%" is right.
  function pictureRect(area) {
    if (!area || !(area[2] > 0) || !(area[3] > 0) || area[2] / area[3] < WIDE_RATIO) return null;
    var height = Math.floor(area[3]);
    var width = Math.min(Math.floor(area[2]), Math.round(height * 16 / 9));
    if (area[2] - width < 2) return null;
    return [Math.max(0, Math.round(area[0] + (area[2] - width) / 2)) + 'px', Math.max(0, Math.round(area[1])) + 'px', width + 'px', height + 'px'];
  }
  function rectText(rect) { return rect ? rect.join(',').replace(/px/g, '') : '-'; }
  function sameRect(a, b) {
    if (!a || !b) return false;
    for (var i = 0; i < 4; i++) if (Math.abs(a[i] - b[i]) > 2) return false;
    return true;
  }
  function readRect(callback) {
    var called = false;
    function once(value) { if (!called) { called = true; callback(value); } }
    try {
      if (!tizen.tvwindow.getRect) return once(null);
      var result = tizen.tvwindow.getRect(function (rect) { once(rect); }, function () { once(null); }, 'px', 'MAIN');
      if (result && result.length === 4) once(result); // Older versions return it.
    } catch (e) { once(null); }
  }

  // Opens the window over the whole page; on a wide page then as a 16:9 box. A refused box leaves "100%".
  function showWindow(done, failed) {
    tizen.tvwindow.show(function () {
      var line = 'page ' + window.innerWidth + 'x' + window.innerHeight + ' 100% ok';
      if (!isWide()) { acceptedRect = null; pictureLog = line; return done(); }
      readRect(function (full) {
        var target = pictureRect(parseRect(full) || [0, 0, window.innerWidth, window.innerHeight]);
        if (!target) { acceptedRect = null; pictureLog = line; return done(); }
        function rejected(e) {
          acceptedRect = null;
          pictureLog = line + ' box ' + rectText(target) + ' fail ' + errorText(e);
          tizen.tvwindow.show(done, done, FULL_SCREEN, 'MAIN', 'BEHIND');
        }
        try {
          tizen.tvwindow.show(function () {
            acceptedRect = parseRect(target);
            readRect(function (rect) {
              var reported = parseRect(rect);
              if (reported) rectTrusted = sameRect(reported, acceptedRect);
              pictureLog = line + ' box ' + rectText(target) + ' ok';
              done();
            });
          }, rejected, target, 'MAIN', 'BEHIND');
        } catch (e) { rejected(e); }
      });
    }, function (e) { pictureLog = '100% fail ' + errorText(e); failed(e); }, FULL_SCREEN, 'MAIN', 'BEHIND');
  }

  // The console changes its signal when a game starts and Samsung then puts a box window back to "100%".
  function rewindow(why) {
    if (!shownPort || !isWide()) return;
    tvLog('hdmi rewindow (' + why + ')');
    try { showWindow(function () {}, function () {}); } catch (e) {}
  }
  function onResolution(info) {
    var key = info ? [info.width, info.height, info.frequency, info.type].join('/') : '-';
    if (key === lastResolution) return;
    lastResolution = key;
    tvLog('hdmi signal ' + key);
    if (!shownPort || !isWide()) return;
    resetTimes = []; watchOff = false;
    for (var i = 0; i < rewindowTimers.length; i++) clearTimeout(rewindowTimers[i]);
    rewindowTimers = [];
    for (var j = 0; j < REWINDOW_DELAYS.length; j++) rewindowTimers.push(setTimeout(function () { rewindow('signal ' + key); }, REWINDOW_DELAYS[j]));
  }
  function listenResolution() {
    if (resolutionListening) return;
    resolutionListening = true;
    try { tizen.tvwindow.addVideoResolutionChangeListener(onResolution, 'MAIN'); } catch (e) {}
  }
  function checkWindow() {
    if (!shownPort || !acceptedRect || !rectTrusted || watchOff) return;
    readRect(function (rect) {
      var is = parseRect(rect), time = now();
      if (!is || !acceptedRect || sameRect(is, acceptedRect)) return;
      while (resetTimes.length && time - resetTimes[0] >= 60000) resetTimes.shift();
      if (resetTimes.length >= RESET_LIMIT) { watchOff = true; return; }
      resetTimes.push(time);
      rewindow('reset ' + rectText(rect));
    });
  }

  // --- HDMI inputs ---
  function hdmiSources(callback) {
    function isHdmi(source) { return source.type === 'HDMI'; }
    try {
      tizen.systeminfo.getPropertyValue('VIDEOSOURCE', function (info) {
        callback((info.connected || []).filter(isHdmi), (info.disconnected || []).filter(isHdmi));
      }, function () { callback([], []); });
    } catch (e) { callback([], []); }
  }
  function videoWidth(callback) {
    function report(info) { callback((info && Number(info.width)) || 0); }
    var info = null;
    try { info = tizen.tvwindow.getVideoResolution('MAIN'); } catch (e) {
      try { tizen.tvwindow.getVideoResolution(report, function () { report(null); }, 'MAIN'); return; } catch (again) {}
    }
    report(info);
  }
  // Samsung opens an input nothing plays on without an error (CouchSubs #1934). Its list of connected inputs, the
  // source's own signal (Tizen 5.5) and the size of the picture are asked; one yes is enough, so that a working picture is
  // never taken for an empty one. callback(null): the TV does not say.
  function inputLinks(port, callback) {
    hdmiSources(function (connected, disconnected) {
      if (!connected.length && !disconnected.length) return callback(null);
      var ports = connected.map(function (s) { return s.number; });
      var signal = null, other = false;
      try {
        var source = tizen.tvwindow.getSource();
        other = !!source && (source.type !== 'HDMI' || source.number !== port);
        if (source && !other && typeof source.signal === 'boolean') signal = source.signal;
      } catch (e) {}
      videoWidth(function (width) {
        callback({
          live: ports.indexOf(port) >= 0 || signal === true || (signal === null && !other && width > 0),
          text: (ports.join(',') || '-') + ' signal ' + (signal === null ? '?' : signal ? 'yes' : 'no') + ' video ' + width
        });
      });
    });
  }
  function trusted() { try { return window.localStorage.getItem(TRUST_KEY) === '1'; } catch (e) { return false; } }

  function keepAwake(on) {
    try {
      var common = webapis.appcommon, states = common.AppCommonScreenSaverState || {SCREEN_SAVER_OFF: 0, SCREEN_SAVER_ON: 1};
      common.setScreenSaver(on ? states.SCREEN_SAVER_OFF : states.SCREEN_SAVER_ON, function () {}, function () {});
    } catch (e) {}
  }

  // Asks until something plays on the input, then once more opens it: an input opened while empty may stay black.
  function watchLive(turn, port, onStatus, reopened) {
    var since = now(), wasDead = false;
    clearTimeout(liveTimer);
    function up() {
      live = true;
      onStatus('playing');
    }
    function look() {
      liveTimer = null;
      if (turn !== generation || document.hidden) return;
      inputLinks(port, function (links) {
        if (turn !== generation || liveTimer !== null) return;
        var text = links ? links.text : 'unknown';
        if (text !== linkText) { linkText = text; tvLog('hdmi links ' + text + ' (showing ' + port + ')'); }
        if (!links || links.live || trusted()) {
          if (wasDead && !reopened && links && links.live) { tvLog('hdmi reopen ' + port + ' (connected)'); return openPort(port, onStatus, true); }
          return up();
        }
        wasDead = true;
        liveTimer = setTimeout(look, now() - since < LIVE_FAST_FOR_MS ? LIVE_MS : LIVE_SLOW_MS);
      });
    }
    look();
  }

  function openPort(port, onStatus, reopened) {
    var turn = ++generation;
    clearTimeout(liveTimer); liveTimer = null;
    live = false;
    function failed(e) {
      if (turn !== generation) return;
      shownPort = 0;
      tvLog('hdmi ' + port + ' failed ' + errorText(e));
      onStatus('inputError');
    }
    hdmiSources(function (connected, disconnected) {
      if (turn !== generation) return;
      var source = connected.concat(disconnected).filter(function (s) { return s.number === port; })[0];
      if (!source) { shownPort = 0; tvLog('hdmi ' + port + ' is not on this TV'); return onStatus('sourceError'); }
      try {
        tvLog('hdmi open ' + port + (!shownPort ? ' (start)' : shownPort === port ? ' (same input again)' : ' (input changed)'));
        tizen.tvwindow.setSource(source, function () {
          if (turn !== generation) return;
          shownPort = port; resetTimes = []; watchOff = false;
          try {
            showWindow(function () { if (turn === generation) watchLive(turn, port, onStatus, reopened); }, failed);
          } catch (e) { return failed(e); }
          keepAwake(true);
          listenResolution();
          if (watchTimer === null && isWide()) watchTimer = setInterval(checkWindow, WATCH_INTERVAL);
        }, failed, 'MAIN');
      } catch (e) { failed(e); }
    });
  }

  // --- Opened by the phone ---
  function paramsOf(appControl) {
    var data = (appControl && appControl.data) || [];
    for (var i = 0; i < data.length; i++) {
      if (data[i].key !== 'PAYLOAD' || !data[i].value || !data[i].value.length) continue;
      try {
        var payload = JSON.parse(data[i].value[0]);
        var values = payload && payload.values !== undefined ? payload.values : payload;
        return typeof values === 'string' ? JSON.parse(values) : values;
      } catch (e) { return null; }
    }
    return null;
  }
  function requestedParams() {
    try { return paramsOf(tizen.application.getCurrentApplication().getRequestedAppControl().appControl); } catch (e) { return null; }
  }
  function samsungIp() {
    try {
      var ip = webapis.network.getIp();
      return /^\d+\.\d+\.\d+\.\d+$/.test(ip || '') && ip !== '0.0.0.0' ? ip : null;
    } catch (e) { return null; }
  }

  fitWideScreen();

  window.CGT_PLATFORM = {
    backKey: 10009,
    // The developer connection opens the app without parameters: the app looks for the phone itself.
    findsPhone: true,
    // A failed input is Samsung's last word (LG builds its <video> again by itself).
    finalErrors: true,

    init: function () {
      for (var i = 0; i < KEYS.length; i++) { try { tizen.tvinputdevice.registerKey(KEYS[i]); } catch (e) {} }
      tvLog('tv Tizen ' + tizenVersion() + ' page ' + window.innerWidth + 'x' + window.innerHeight);
      // Home or another app hides our window: back in front the same input is opened again.
      document.addEventListener('visibilitychange', function () {
        if (document.hidden) { keepAwake(false); return; }
        if (wantedPort) openPort(wantedPort, wantedStatus, true);
      });
      window.addEventListener('unload', function () { try { tizen.tvwindow.hide(function () {}, function () {}, 'MAIN'); } catch (e) {} });
    },
    // An update replaces the whole package on Samsung and the phone restarts the app after it.
    reloadIfStale: function () {},
    launchParams: requestedParams,
    // Every opening counts, also those without parameters (CouchSubs #1248).
    onRelaunch: function (callback) {
      window.addEventListener('appcontrol', function () { tvLog('relaunch (appcontrol)'); callback(requestedParams()); });
    },

    showHdmi: function (port, host, onStatus) {
      wantedPort = port; wantedStatus = onStatus;
      onStatus('loading');
      openPort(port, onStatus, false);
    },
    // Something plays on the input; `windowShown`: the window is open, whatever the TV says about its input.
    hasPicture: function () { return live; },
    windowShown: function () { return shownPort > 0; },
    // The user sees the game although the TV reports nothing there: not asked again.
    trustPicture: function () {
      live = true;
      try { window.localStorage.setItem(TRUST_KEY, '1'); } catch (e) {}
    },
    // Where the game is on the page, in its own pixels; null: all of it.
    pictureArea: function () {
      if (!acceptedRect || !isWide()) return null;
      var width = Math.round(window.innerHeight * 16 / 9);
      return {left: Math.round((window.innerWidth - width) / 2), top: 0, width: width, height: window.innerHeight};
    },
    // The only connected input, else the one the TV is on. With several it is a guess: the user confirms it once.
    findConsolePort: function (callback) {
      hdmiSources(function (connected) {
        var pick = connected.length === 1 ? connected[0] : null;
        if (!pick && connected.length > 1) {
          try {
            var current = tizen.tvwindow.getSource();
            pick = connected.filter(function (s) { return current.type === 'HDMI' && s.number === current.number; })[0] || null;
          } catch (e) {}
          pick = pick || connected[0];
        }
        callback(pick ? pick.number : null);
      });
    },
    inputStatus: function (callback) { callback(null); },

    // The TV's address and network mask, to look for the phone.
    localAddress: function (callback) {
      function read(property, otherwise) {
        try {
          tizen.systeminfo.getPropertyValue(property, function (info) {
            if (info && info.ipAddress && info.ipAddress !== '0.0.0.0') callback(info.ipAddress, info.subnetMask || null); else otherwise();
          }, otherwise);
        } catch (e) { otherwise(); }
      }
      read('ETHERNET_NETWORK', function () { read('WIFI_NETWORK', function () { callback(samsungIp()); }); });
    },
    diagnostics: function () {
      return 'Tizen ' + (tizenVersion() || '?') + ' · HDMI ' + (shownPort || '-') + ' (' + (linkText || '-') + ') · ' + (pictureLog || 'page ' + window.innerWidth + 'x' + window.innerHeight);
    },
    // A moment later, so that "left" still reaches the phone.
    exit: function () {
      setTimeout(function () { try { tizen.application.getCurrentApplication().exit(); } catch (e) {} }, 300);
    },

    // For the tests.
    viewportFor: viewportFor, pictureRect: pictureRect
  };
})();
