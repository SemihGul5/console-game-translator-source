// SPDX-License-Identifier: AGPL-3.0-only
// Our TV app, the same on Samsung Tizen and LG webOS: the console's HDMI picture runs inside or behind the page
// (platform.js of each brand, from CouchSubs) and the phone's subtitles, menu and screen translations are drawn over it
// by receiver.js. Nothing is typed on the TV: the phone opens the app with its address and code ({address, code} in the
// launch parameters), or the app finds the phone on the home network itself (Samsung, `platform.findsPhone`).
// Written in ES5 only: Tizen 2.4 and webOS 3 run old browsers (the tests parse this file with acorn).
(function () {
  'use strict';
  var platform = window.CGT_PLATFORM;
  var finds = platform.findsPhone === true;
  var language = (navigator.language || '').toLowerCase().split(/[-_]/)[0];
  var tr = language === 'tr', ar = language === 'ar';
  document.documentElement.lang = tr ? 'tr' : ar ? 'ar' : 'en';
  document.documentElement.dir = ar ? 'rtl' : 'ltr';
  function t(turkish, english, arabic) { return tr ? turkish : ar ? arabic : english; }
  function el(id) { return document.getElementById(id); }
  var VERSION = el('version').textContent;
  var PORT_KEY = 'cgt.hdmiPort';
  // A short drop keeps the last subtitle on screen while reconnecting; after this long it is cleared.
  var HOLD_MS = 10000, QUICK_RETRY_MS = 1000, RETRY_MS = 2000, NO_PICTURE_MS = 12000;
  var MAX_LOG = 200;
  var socket = null, token = null, url = null, reconnect = null, watchdog = null, grace = null;
  var paired = false, ready = false, stopped = true, lastMessage = 0;
  // hdmiConfirmed: gameplay and a sample were seen together in this session.
  var hdmiConfirmed = false, holding = false;
  // quit: the user disconnected on the TV. frontAt: when the app last came to the front.
  var quit = false, frontAt = Date.now();
  // The HDMI input open inside the app (0: none), whether its picture came, and the input the user confirmed (kept).
  var shownPort = 0, picture = false, savedPort = readPort(), chosenPort = 0, noPicture = null, opening = 0;
  // HDMI inputs the phone saw the TV jump to while another one is shown here.
  var seen = [], SEEN_MS = 120000, SEEN_TIMES = 2;
  var lastPacket = {type: 'clear'}, logs = [], logged = 0;

  function readPort() {
    try { var port = Number(window.localStorage.getItem(PORT_KEY)); return port >= 1 && port <= 4 ? port : 0; } catch (_) { return 0; }
  }
  function savePort(port) {
    savedPort = port;
    try { window.localStorage.setItem(PORT_KEY, String(port)); } catch (_) {}
  }
  function connected() { return paired && socket && socket.readyState === 1; }
  // What happens to the HDMI picture, for the phone's session log ("Sorun bildir"). No subtitles, codes or addresses.
  function log(text) {
    if (logged >= MAX_LOG) return;
    logged++;
    logs.push(String(text).slice(0, 200));
    if (logs.length > 40) logs.shift();
    flushLogs();
  }
  function flushLogs() {
    while (connected() && logs.length) socket.send(JSON.stringify({type: 'log', text: logs.shift()}));
  }
  window.CGT_TVLOG = log;

  function status(value) { el('status').textContent = value; }
  function notice(value) { el('notice').textContent = value; el('notice').style.display = value ? 'block' : 'none'; }
  function controlsShown() { return el('controls').style.display !== 'none'; }
  function controls(show) {
    el('controls').style.display = show ? 'block' : 'none';
    if (show) { notice(''); diagnostics(); el(connected() ? (el('confirm').disabled ? 'hdmi' : 'confirm') : 'connect').focus(); }
  }
  function diagnostics() { try { el('diagnostics').textContent = VERSION + ' · ' + platform.diagnostics(); } catch (_) {} }
  // Drawn over the game: on an ultra wide Samsung monitor that is a part of the page (`platform.pictureArea`).
  function render(packet) {
    var box = el('subtitles'), area = platform.pictureArea ? platform.pictureArea() : null;
    if (platform.pictureArea) {
      box.style.left = area ? area.left + 'px' : '0'; box.style.width = area ? area.width + 'px' : '100%';
    }
    TvReceiver.render(box, packet, area ? area.height : window.innerHeight, document, {width: area ? area.width : window.innerWidth});
  }
  function draw() { render(lastPacket); }
  function clear() { lastPacket = {type: 'clear'}; draw(); }
  function hello(message) {
    message.receiver = TvReceiver.protocol; message.features = TvReceiver.features; message.app = VERSION;
    return JSON.stringify(message);
  }
  function endHold() { holding = false; clearTimeout(grace); grace = null; }
  // Subtitles stop until the picture is confirmed or the phone is back; the HDMI picture itself stays.
  function pause() {
    endHold();
    ready = false; el('confirm').disabled = true; clear();
    if (connected()) socket.send(JSON.stringify({type: 'notReady'}));
  }
  function lost() {
    var text = finds ? t('Telefon bağlantısı kesildi. Uygulamamızı telefonda aç; TV telefonu kendisi bulur.', 'Phone connection lost. Open our app on the phone; the TV finds the phone by itself.', 'انقطع الاتصال بالهاتف. افتح تطبيقنا على الهاتف؛ سيعثر التلفزيون على الهاتف تلقائيًا.') : t('Telefon bağlantısı kesildi. Uygulamamızı telefonda aç; gerekirse “TV’de aç ve bağlan”a yeniden bas.', 'Phone connection lost. Open our app on the phone; if needed press “Open on TV and connect” again.', 'انقطع الاتصال بالهاتف. افتح تطبيقنا على الهاتف، وإذا لزم الأمر فاضغط «افتح على التلفزيون واتصل» مرة أخرى.');
    status(text);
    if (!controlsShown()) notice(text);
  }
  function hold() {
    if (!holding) {
      holding = true; clearTimeout(grace);
      grace = setTimeout(function () { grace = null; if (!holding) return; pause(); lost(); }, HOLD_MS);
    }
    ready = false; draw();
    status(t('Bağlantı koptu, yeniden bağlanıyor…', 'Connection dropped, reconnecting…', 'انقطع الاتصال، جارٍ إعادة الاتصال…'));
  }
  function announceReady() {
    if (!connected()) return;
    var kept = holding;
    endHold(); ready = true; hdmiConfirmed = true;
    if (!kept) lastPacket = {type: 'clear'};
    socket.send(hello({type: 'ready', hdmiVisible: true, input: shownPort})); controls(false); notice(''); draw();
  }

  // --- HDMI ---
  function noInput(port) {
    return t('HDMI ' + port + ' girişinden görüntü gelmedi. Konsol açık mı? Doğru HDMI girişini seçip yeniden dene.', 'No picture from HDMI ' + port + '. Is the console on? Select the right HDMI input and try again.', 'لا توجد صورة من HDMI ' + port + '. هل الجهاز يعمل؟ اختر مدخل HDMI الصحيح وحاول مرة أخرى.');
  }
  function openHdmi(port) {
    var turn = ++opening;
    shownPort = port; picture = false; el('hdmi').value = String(port);
    window.CGT_KEEP_AWAKE = true;
    clearTimeout(noPicture);
    noPicture = setTimeout(function () {
      noPicture = null;
      if (turn !== opening || picture || platform.hasPicture()) return;
      log('hdmi ' + port + ' no picture, asking the user');
      // The TV reports nothing on this input, but its window is open: the user may see the game all the same.
      if (platform.windowShown && platform.windowShown() && connected() && !ready) sample();
      controls(true); status(noInput(port));
    }, NO_PICTURE_MS);
    platform.showHdmi(port, el('video-host'), function (state) {
      if (turn !== opening) return;
      if (state === 'ready' || state === 'playing') { picture = true; clearTimeout(noPicture); noPicture = null; pictureUp(); return; }
      if (state === 'inputError' || state === 'sourceError') {
        picture = false;
        if (platform.finalErrors) { clearTimeout(noPicture); noPicture = null; pause(); controls(true); }
        if (!ready) status(noInput(port));
      }
    });
  }
  function sample() {
    el('confirm').disabled = false;
    render({type: 'subtitle', text: t('Örnek altyazı • Oyun görüntüsüyle birlikte görüyor musun?', 'Sample subtitle • Is gameplay visible behind this text?', 'ترجمة تجريبية • هل ترى صورة اللعبة خلف هذا النص؟'),
      presentation: {fontSize: 28, backgroundOpacity: .8, textDirection: ar ? 'rtl' : 'ltr'}});
  }
  // The picture is there: subtitles start at once on an input the user confirmed before or has just chosen with its
  // number; otherwise a sample is shown first and the user says that both are visible.
  function pictureUp() {
    if (chosenPort === shownPort) savePort(shownPort);
    if (ready && connected()) socket.send(JSON.stringify({type: 'input', input: shownPort}));
    if (!connected() || ready || document.hidden) return;
    if (savedPort === shownPort) { announceReady(); return; }
    sample();
    controls(true);
    status(t('Örnek yazıyı ve oyunu birlikte görüyorsan onayla. Bu soru bir kez sorulur.', 'Confirm if you see both gameplay and the sample. You are asked only once.', 'أكّد إذا كنت ترى اللعبة والنص التجريبي معًا. يُطرح هذا السؤال مرة واحدة.'));
  }
  function startHdmi() {
    if (shownPort && platform.hasPicture()) { picture = true; pictureUp(); return; }
    status(t('Bağlandı. Konsolun HDMI girişi açılıyor…', 'Connected. Opening the console’s HDMI input…', 'تم الاتصال. جارٍ فتح مدخل HDMI للجهاز…'));
    if (shownPort || savedPort) { openHdmi(shownPort || savedPort); return; }
    var turn = ++opening;
    platform.findConsolePort(function (port) { if (turn === opening && paired) openHdmi(port || 1); });
  }

  // --- The phone ---
  function open() {
    reconnect = null; stopSearch();
    var current = new WebSocket(url); socket = current; lastMessage = Date.now();
    current.onopen = function () {
      current.send(hello(token ? {type: 'resume', sessionToken: token} : known ? {type: 'pair', known: true} : {type: 'pair', code: el('code').value.trim()}));
    };
    current.onmessage = function (event) {
      if (current !== socket || typeof event.data !== 'string' || event.data.length > 1048576) return;
      lastMessage = Date.now();
      try {
        var packet = JSON.parse(event.data);
        if (packet.type === 'paired' && typeof packet.sessionToken === 'string') {
          var resumed = token !== null && token === packet.sessionToken;
          token = packet.sessionToken; paired = true;
          if (finds) { drops = 0; el('code').value = ''; saveAddress(); }
          flushLogs();
          if (resumed && holding && hdmiConfirmed) announceReady();
          else startHdmi();
        } else if (packet.type === 'ping') {
          current.send(JSON.stringify({type: 'pong'}));
        } else if (paired && packet.type === 'font') {
          TvReceiver.receiveFont(packet, document, function () {
            if (current === socket && ready) draw();
          }, function () { log('font could not be loaded'); });
        } else if (ready && (packet.type === 'subtitle' || packet.type === 'presentation' || packet.type === 'clear')) {
          lastPacket = packet; draw();
        }
      } catch (error) { log('packet error ' + (error && error.message)); clear(); }
    };
    current.onerror = function () { current.close(); };
    current.onclose = function (event) {
      if (current !== socket) return;
      socket = null; paired = false;
      log('phone link closed ' + event.code + (ready ? ' while playing' : ''));
      if (event.code === 1008) {
        // The phone ended the session or refused this code: no retries.
        var typed = !known && !token;
        token = null; stopped = true; pause(); controls(true);
        if (finds && !typed) { lost(); search(SEARCH_SOON_MS); return; }
        status(t('Telefon bu kodu kabul etmedi. Telefonda “TV’de aç ve bağlan”a yeniden bas.', 'The phone did not accept this code. Press “Open on TV and connect” on the phone again.', 'لم يقبل الهاتف هذا الرمز. اضغط «افتح على التلفزيون واتصل» على الهاتف مرة أخرى.'));
        search(SEARCH_PAUSE_MS);
        return;
      }
      if (!stopped && token && !document.hidden && hdmiConfirmed && (ready || holding)) {
        hold();
        reconnect = setTimeout(open, QUICK_RETRY_MS);
        return;
      }
      pause(); lost();
      if (stopped || document.hidden) return;
      // The phone's session may be a new one by now: after a few tries it is looked for again.
      if (finds && (!token || ++drops >= DROPS_BEFORE_SEARCH)) { token = null; stopped = true; search(SEARCH_SOON_MS); return; }
      if (token) reconnect = setTimeout(open, RETRY_MS);
    };
    clearInterval(watchdog);
    watchdog = setInterval(function () { if (socket && Date.now() - lastMessage > 16000) socket.close(); }, 3000);
  }
  function stop() {
    stopSearch();
    stopped = true; token = null; hdmiConfirmed = false; known = false; drops = 0;
    pause();
    paired = false;
    clearTimeout(reconnect); clearInterval(watchdog); reconnect = null; watchdog = null;
    var previous = socket; socket = null; if (previous) previous.close();
  }
  function connect() {
    // Without an address and code the button looks for the phone at once.
    if (finds && !el('code').value.trim()) { stop(); quit = false; controls(true); search(0); return; }
    stop(); quit = false; controls(true);
    try {
      url = TvReceiver.endpoint(el('address').value);
      if (!/^[0-9]{6}$/.test(el('code').value.trim())) throw new Error('PIN');
      stopped = false; status(t('Telefona bağlanıyor…', 'Connecting to the phone…', 'جارٍ الاتصال بالهاتف…')); open();
    } catch (_) { status(t('Yerel IPv4:port adresini ve 6 haneli kodu kontrol et.', 'Check the private IPv4:port address and six-digit code.', 'تحقّق من عنوان IPv4 المحلي والمنفذ والرمز المكوّن من 6 أرقام.')); }
  }
  // The user leaves: the phone must not bring the app back.
  function leave() {
    if (connected()) socket.send(JSON.stringify({type: 'left'}));
    stop(); quit = true;
  }

  // --- Finding the phone (Samsung) ---
  // Its developer connection opens the app without parameters, so the app looks for the phone: first at the last address,
  // then on the TV's own network. A phone that is waiting for this very TV takes it without a code (`known`); another
  // waiting phone only gets its address filled in. From CouchSubs tv-webos/app.js (commit 556cb4d): networks up to /22,
  // 24 addresses at a time, common home networks when the TV does not know its own address.
  var ADDRESS_KEY = 'cgt.phone';
  // The phone listens on the first free one of these (samsung_tv_session.dart).
  var PORTS = [43824, 43825, 43826];
  var SCAN_PARALLEL = 24, SCAN_TIMEOUT_MS = 1200, SEARCH_PAUSE_MS = 30000, SEARCH_SOON_MS = 2000, LAST_ADDRESS_MS = 3000;
  var DROPS_BEFORE_SEARCH = 4, WIDEST_PREFIX = 22;
  var GUESSED = ['192.168.1', '192.168.0', '10.0.0', '192.168.2', '192.168.100', '192.168.31', '192.168.50', '192.168.178',
    '10.0.1', '192.168.10', '192.168.3', '192.168.8', '192.168.88'];
  var searchTimer = null, searchRun = 0, nextScan = 0, known = false, drops = 0;

  function lastAddress() {
    try { var value = window.localStorage.getItem(ADDRESS_KEY) || ''; TvReceiver.endpoint(value); return value; } catch (_) { return ''; }
  }
  function saveAddress() {
    var match = /^ws:\/\/([0-9.]+:[0-9]+)\//.exec(url || '');
    if (match) { try { window.localStorage.setItem(ADDRESS_KEY, match[1]); } catch (_) {} }
  }
  function prefixLength(mask) {
    var text = String(mask === null || mask === undefined ? '' : mask).replace(/^\//, '');
    if (/^\d{1,2}$/.test(text)) return Number(text) <= 32 ? Number(text) : null;
    var parts = /^(\d+)\.(\d+)\.(\d+)\.(\d+)$/.exec(text), bits = 0, ended = false;
    if (!parts) return null;
    for (var i = 1; i <= 4; i++) {
      if (Number(parts[i]) > 255) return null;
      for (var b = 7; b >= 0; b--) {
        if (Number(parts[i]) & (1 << b)) { if (ended) return null; bits++; } else ended = true;
      }
    }
    return bits;
  }
  // The /24 blocks to look in, the TV's own first.
  function subnetsFor(ip, mask) {
    var match = /^(\d+\.\d+)\.(\d+)\.\d+$/.exec(ip || '');
    if (!match || !TvReceiver.privateIp(ip)) return [];
    var bits = prefixLength(mask), third = Number(match[2]), list = [match[1] + '.' + third];
    if (bits === null || bits >= 24) return list;
    var size = 1 << (24 - Math.max(bits, WIDEST_PREFIX)), first = third - third % size;
    for (var i = first; i < first + size; i++) if (i !== third) list.push(match[1] + '.' + i);
    return list;
  }
  function stopSearch() { searchRun++; clearTimeout(searchTimer); searchTimer = null; }
  function search(delay) {
    if (!finds || quit) return;
    stopSearch();
    if (!delay) nextScan = 0;
    var run = searchRun;
    searchTimer = setTimeout(function () { searchTimer = null; look(run); }, delay);
  }
  function mayLook(run) { return run === searchRun && !quit && !socket && !document.hidden; }
  // done(answer): what the phone app at this address says, null if there is none.
  function probe(address, done) {
    var request = new XMLHttpRequest(), finished = false;
    function finish(answer) { if (!finished) { finished = true; done(answer); } }
    request.onload = function () {
      try {
        var answer = JSON.parse(request.responseText);
        finish(request.status === 200 && answer && answer.app === 'console-game-translator' ? answer : null);
      } catch (_) { finish(null); }
    };
    request.onerror = request.ontimeout = function () { finish(null); };
    try {
      request.open('GET', 'http://' + address + '/hello');
      request.timeout = SCAN_TIMEOUT_MS;
      request.send();
    } catch (_) { finish(null); }
  }
  function join(address) {
    log('phone found, connecting');
    token = null; known = true; stopped = false; url = TvReceiver.endpoint(address);
    status(t('Telefon bulundu, bağlanıyor…', 'Phone found, connecting…', 'تم العثور على الهاتف، جارٍ الاتصال…'));
    open();
  }
  // Another phone (or this one, waiting for a TV it does not know yet): only the code is left to type.
  function typing() {
    return el('code').value !== '' || (document.activeElement === el('address') && el('address').value !== '');
  }
  function offer(address) {
    if (typing()) return;
    el('address').value = address;
    status(t('Telefon bulundu. Telefonda yazan 6 haneli kodu gir.', 'Phone found. Enter the six-digit code shown on the phone.', 'تم العثور على الهاتف. أدخل الرمز المكوّن من 6 أرقام الظاهر على الهاتف.'));
    if (controlsShown()) el('code').focus();
  }
  function look(run) {
    if (!mayLook(run)) return;
    var last = lastAddress();
    function next() {
      if (Date.now() >= nextScan) return scan(run);
      searchTimer = setTimeout(function () { searchTimer = null; look(run); }, LAST_ADDRESS_MS);
    }
    if (!last) return next();
    probe(last, function (answer) {
      if (!mayLook(run)) return;
      if (answer && answer.known) join(last); else next();
    });
  }
  function scan(run) {
    var answered = false;
    function once(ip, mask) {
      if (answered) return;
      answered = true;
      if (mayLook(run)) scanBlocks(run, ip, mask);
    }
    setTimeout(function () { once(null); }, 3000);
    try { platform.localAddress(once); } catch (_) { once(null); }
  }
  function scanBlocks(run, ip, mask) {
    var blocks = subnetsFor(ip, mask), guessed = !blocks.length, addresses = [], waiting = null, next = 0, active = 0, over = false, i, p;
    if (guessed) blocks = GUESSED;
    function add(block, port) { for (i = 1; i <= 254; i++) if (block + '.' + i !== ip) addresses.push(block + '.' + i + ':' + port); }
    for (p = 0; p < blocks.length; p++) add(blocks[p], PORTS[0]);
    if (!guessed) for (p = 1; p < PORTS.length; p++) add(blocks[0], PORTS[p]);
    if (!typing()) status(t('Telefon aranıyor…', 'Looking for the phone…', 'جارٍ البحث عن الهاتف…') + (ip ? ' (TV: ' + ip + ')' : ''));
    function pump() {
      while (!over && active < SCAN_PARALLEL && next < addresses.length) { active++; one(addresses[next++]); }
      if (!over && !active) end();
    }
    function one(address) {
      probe(address, function (answer) {
        active--;
        if (over) return;
        if (!mayLook(run)) { over = true; return; }
        if (answer && answer.known) { over = true; join(address); return; }
        if (answer && answer.waiting && !waiting) { waiting = address; offer(address); }
        pump();
      });
    }
    function end() {
      over = true; nextScan = Date.now() + SEARCH_PAUSE_MS;
      if (!waiting && !typing()) status(t('Telefon bulunamadı. Uygulamamız telefonda açık ve ikisi aynı Wi-Fi’da mı? Aramaya devam ediliyor.', 'Phone not found. Is our app open on the phone, on the same Wi-Fi? Still looking.', 'لم يُعثر على الهاتف. هل تطبيقنا مفتوح على الهاتف وعلى شبكة Wi-Fi نفسها؟ البحث مستمر.'));
      searchTimer = setTimeout(function () { searchTimer = null; look(run); }, LAST_ADDRESS_MS);
    }
    pump();
  }
  window.CGT_SUBNETS = subnetsFor; // For the tests.
  // The phone brought the app back after the TV had jumped to another HDMI input than the one shown here: the console is
  // probably there. Once may be the user; the second time within two minutes the app goes there too, unless the input list
  // says that nothing plays there or that the console plays here (CouchSubs #1598).
  function noteSeen(port) {
    var from = shownPort, now = Date.now(), kept = [], times = 0, i;
    if (!from || !(port >= 1 && port <= 4) || port === from) return;
    seen.push({from: from, port: port, at: now});
    for (i = 0; i < seen.length; i++) {
      if (now - seen[i].at >= SEEN_MS) continue;
      kept.push(seen[i]);
      if (seen[i].from === from && seen[i].port === port) times++;
    }
    seen = kept;
    log('hdmi seen ' + port + ' (showing ' + from + ')');
    if (times < SEEN_TIMES) return;
    platform.inputStatus(function (inputs) {
      var here = null, there = null, k;
      for (k = 0; inputs && k < inputs.length; k++) {
        if (inputs[k].port === from) here = inputs[k];
        if (inputs[k].port === port) there = inputs[k];
      }
      if (from !== shownPort || (there && !there.signal) || (here && here.signal && here.console && !(there && there.console))) return;
      seen = [];
      log('hdmi moved ' + from + '>' + port);
      chosenPort = port; openHdmi(port);
    });
  }
  // Opened from the phone with its address and code: connects by itself. The phone that is paired already sends the
  // session's key instead (the TV was off, or the app was closed by the TV). A plain launch only brings the app to front.
  function launched(raw) {
    var params = raw;
    try { if (typeof raw === 'string') params = JSON.parse(raw || '{}'); } catch (_) { return false; }
    if (!params) return false;
    if (typeof params !== 'object') return false;
    if (params.seenInput) noteSeen(Number(params.seenInput));
    if (typeof params.address !== 'string') return false;
    if (typeof params.session === 'string' && params.session) {
      if (params.session === token) return true;
      try { url = TvReceiver.endpoint(params.address.slice(0, 22)); } catch (_) { return false; }
      stop(); quit = false; token = params.session; stopped = false; open();
      return true;
    }
    if (typeof params.code !== 'string') {
      // The phone knows this TV: its address alone is enough, it is asked there first.
      if (finds) { try { url = TvReceiver.endpoint(params.address.slice(0, 22)); saveAddress(); } catch (_) {} }
      return false;
    }
    el('address').value = params.address.slice(0, 22); el('code').value = params.code.slice(0, 6);
    connect();
    return true;
  }

  // Opened again by the phone without parameters: it no longer sees the TV, whatever the connection looks like here.
  function reopened() {
    if (!finds) return;
    quit = false;
    if (socket) { if (Date.now() - lastMessage > 6000) socket.close(); return; }
    if (stopped || !token) { stopped = true; token = null; search(0); }
  }

  el('instructions').textContent = finds ? t('Telefonda TV ayarlarından Samsung’u seç ve bağlan. TV, telefonu ev ağında kendisi bulur. Bulamazsa telefonda yazan adresi ve kodu buraya gir.', 'On the phone, select Samsung in the TV settings and connect. The TV finds the phone on the home network by itself. If it does not, enter the address and code shown on the phone here.', 'على الهاتف، اختر Samsung من إعدادات التلفزيون ثم اتصل. يعثر التلفزيون على الهاتف في الشبكة المنزلية تلقائيًا. وإن لم يعثر عليه فأدخل هنا العنوان والرمز الظاهرين على الهاتف.') : t('Telefonda TV ayarlarından LG’yi seç ve “TV’de aç ve bağlan”a bas; adres ve kod kendiliğinden gelir. Gelmezse telefonda yazan adresi ve kodu buraya gir.', 'On the phone, select LG in the TV settings and press “Open on TV and connect”; the address and code arrive by themselves. If not, enter the ones shown on the phone here.', 'على الهاتف، اختر LG من إعدادات التلفزيون واضغط «افتح على التلفزيون واتصل»؛ يصل العنوان والرمز تلقائيًا. وإلا فأدخل هنا العنوان والرمز الظاهرين على الهاتف.');
  el('addressLabel').textContent = t('Telefonun adresi', 'Phone address', 'عنوان الهاتف');
  el('codeLabel').textContent = t('Kod', 'Code', 'الرمز');
  el('connect').textContent = t('Bağlan', 'Connect', 'اتصال');
  el('test').textContent = t('Bu HDMI girişini aç', 'Open this HDMI input', 'افتح مدخل HDMI هذا');
  el('confirm').textContent = t('Oyunu ve örnek yazıyı birlikte görüyorum', 'I can see gameplay and the sample together', 'أرى اللعبة والنص التجريبي معًا');
  el('disconnect').textContent = t('Bağlantıyı kes', 'Disconnect', 'قطع الاتصال');
  el('limits').textContent = t('Oyun görüntüsü bu uygulamanın içinden geçer: oyun boyunca açık kalsın. Ekran kararırsa kumandada konsolun HDMI numarasına (1–4) bas. Geri tuşu bu ekranı açar. Oyun modu, HDR ve gecikme TV’nin kendi girişinden farklı olabilir.', 'The game picture runs through this app: keep it open while you play. If the screen goes black, press the console’s HDMI number (1–4) on the remote. Back opens this screen. Game mode, HDR and latency may differ from the TV’s own input.', 'تمر صورة اللعبة عبر هذا التطبيق: أبقه مفتوحًا أثناء اللعب. إذا أصبحت الشاشة سوداء فاضغط رقم HDMI للجهاز (1–4) على جهاز التحكم. يفتح زر الرجوع هذه الشاشة. قد يختلف وضع الألعاب وHDR وزمن التأخير عن مدخل التلفزيون نفسه.');
  el('support').textContent = t('Beta: sorun olursa telefondaki “Sorun bildir” ile yaz; bağlantı günlüğü birlikte gelir.', 'Beta: if something goes wrong, use “Report a problem” on the phone; the connection log comes with it.', 'إصدار تجريبي: عند حدوث مشكلة استخدم «الإبلاغ عن مشكلة» على الهاتف؛ يُرسل سجل الاتصال معه.');
  for (var number = 1; number <= 4; number++) {
    var option = document.createElement('option');
    option.value = String(number); option.textContent = 'HDMI ' + number; el('hdmi').appendChild(option);
  }
  el('hdmi').value = String(savedPort || 1);
  if (window.CGT_ZOOM) { el('controls').style.zoom = String(window.CGT_ZOOM); el('notice').style.zoom = String(window.CGT_ZOOM); }

  el('connect').onclick = connect;
  el('disconnect').onclick = function () { leave(); el('code').value = ''; controls(true); status(t('Bağlantı kapatıldı.', 'Disconnected.', 'تم قطع الاتصال.')); };
  el('test').onclick = function () {
    if (!connected()) { status(t('Önce telefona bağlan.', 'Connect to the phone first.', 'اتصل بالهاتف أولًا.')); return; }
    pause();
    // Asked again on purpose: the sample shows whether this input is the right one.
    savedPort = 0; chosenPort = 0;
    status(t('HDMI girişi açılıyor…', 'Opening the HDMI input…', 'جارٍ فتح مدخل HDMI…'));
    openHdmi(Number(el('hdmi').value) || 1);
  };
  el('confirm').onclick = function () {
    if (!connected() || !shownPort || el('confirm').disabled) return;
    if (platform.trustPicture && !platform.hasPicture()) { log('hdmi ' + shownPort + ' confirmed without a signal'); platform.trustPicture(); }
    clearTimeout(noPicture); noPicture = null;
    savePort(shownPort); announceReady();
  };

  // Home or another app: LG pauses hidden pages, so the connection is closed; the token, the input and the last
  // subtitle are kept. platform.js watches the HDMI picture when the app is back.
  document.addEventListener('visibilitychange', function () {
    if (document.hidden) {
      stopSearch();
      // The phone brings the app back; opened and gone within seconds means that the TV itself jumps to the console.
      if (finds && connected()) socket.send(JSON.stringify({type: 'hidden', open: Math.round((Date.now() - frontAt) / 1000)}));
      clearTimeout(reconnect); reconnect = null; endHold(); ready = false;
      var previous = socket; socket = null; paired = false;
      if (previous) previous.close();
      render({type: 'clear'});
      return;
    }
    frontAt = Date.now();
    if (!socket && (stopped || !token)) search(SEARCH_SOON_MS);
    if (stopped || !token || socket) return;
    if (hdmiConfirmed) hold();
    open();
  });
  document.addEventListener('keydown', function (event) {
    var key = event.keyCode;
    if (key === platform.backKey || key === 27) {
      event.preventDefault();
      if (!controlsShown()) { controls(true); if (shownPort && connected()) el('confirm').disabled = false; }
      else { leave(); platform.exit(true); }
      return;
    }
    // The remote's 1-4 while playing: opens that HDMI input, or builds the same one again if the screen went black.
    if (!controlsShown() && key >= 49 && key <= 52) {
      event.preventDefault();
      chosenPort = key - 48;
      log('remote HDMI ' + chosenPort);
      openHdmi(chosenPort);
      return;
    }
    if (key >= 37 && key <= 40 && controlsShown()) {
      var active = document.activeElement || {tagName: ''};
      if (active.tagName === 'SELECT' && (key === 38 || key === 40)) return;
      if (active.tagName === 'INPUT' && (key === 37 || key === 39)) return;
      var elements = el('controls').querySelectorAll('input,button,select'), enabled = [], i;
      for (i = 0; i < elements.length; i++) if (!elements[i].disabled) enabled.push(elements[i]);
      var at = enabled.indexOf(active), next = (at + (key === 40 || key === 39 ? 1 : -1) + enabled.length) % enabled.length;
      if (enabled[next]) { event.preventDefault(); enabled[next].focus(); }
    }
  });
  window.addEventListener('resize', function () { if (ready || holding) draw(); });
  window.addEventListener('unload', stop);
  setInterval(function () { if (controlsShown()) diagnostics(); }, 3000);

  platform.init();
  platform.reloadIfStale(VERSION);
  platform.onRelaunch(function (raw) { platform.reloadIfStale(VERSION); if (!launched(raw)) reopened(); });
  controls(true);
  if (!launched(platform.launchParams())) { el(finds ? 'connect' : 'address').focus(); search(0); }
}());
