(function () {
  'use strict';
  var language = (navigator.language || '').toLowerCase().split(/[-_]/)[0];
  var tr = language === 'tr', ar = language === 'ar';
  document.documentElement.lang = tr ? 'tr' : ar ? 'ar' : 'en';
  document.documentElement.dir = ar ? 'rtl' : 'ltr';
  function t(turkish, english, arabic) { return tr ? turkish : ar ? arabic : english; }
  function el(id) { return document.getElementById(id); }
  var socket = null, token = null, url = null, reconnect = null, watchdog = null, grace = null;
  var paired = false, tested = false, ready = false, stopped = true, lastMessage = 0;
  // hdmiConfirmed: the user saw gameplay and the sample together in this
  // session. It survives a short connection drop and a trip to the background,
  // so the receiver can resume without a new HDMI test.
  var hdmiConfirmed = false, holding = false, shownSource = null;
  var sources = [], lastPacket = {type:'clear'}, testGeneration = 0;
  // A short drop (Wi-Fi blip, phone briefly away) keeps the last subtitle on
  // screen while the receiver reconnects; after this long it is cleared.
  var HOLD_MS = 10000, QUICK_RETRY_MS = 1000, RETRY_MS = 2000;
  function status(value) { el('status').textContent = value; }
  function draw() {
    TvReceiver.render(el('subtitles'), lastPacket, window.innerHeight, document, {width: window.innerWidth});
  }
  function clear() { lastPacket = {type:'clear'}; draw(); }
  function controls(show) { el('controls').style.display = show ? 'block' : 'none'; if (show) el('connect').focus(); }
  function screensaver(enabled) { TvReceiver.setScreenSaver(window.webapis, enabled); }
  function hello(message) {
    message.receiver = TvReceiver.protocol; message.features = TvReceiver.features;
    return JSON.stringify(message);
  }
  function endHold() { holding = false; clearTimeout(grace); grace = null; }
  function invalidate() {
    testGeneration++; endHold();
    ready = false; tested = false; hdmiConfirmed = false; el('confirm').disabled = true; clear(); screensaver(true);
    if (paired && socket && socket.readyState === 1) socket.send(JSON.stringify({type:'notReady'}));
  }
  function lost() {
    status(t('Bağlantı kesildi. Telefonda oturumu ve kodu kontrol et.', 'Connection lost. Check the phone session and code.', 'انقطع الاتصال. تحقّق من الجلسة والرمز على الهاتف.'));
  }
  // Keeps the subtitle drawn while reconnecting, for at most HOLD_MS.
  function hold() {
    if (!holding) {
      holding = true; clearTimeout(grace);
      grace = setTimeout(function () {
        grace = null; if (!holding) return;
        invalidate(); controls(true); lost();
      }, HOLD_MS);
    }
    ready = false; draw();
    status(t('Bağlantı koptu, yeniden bağlanıyor…', 'Connection dropped, reconnecting…', 'انقطع الاتصال، جارٍ إعادة الاتصال…'));
  }
  function announceReady() {
    endHold(); ready = true; hdmiConfirmed = true;
    socket.send(hello({type:'ready',hdmiVisible:true})); screensaver(false); controls(false); draw();
  }
  function stop() {
    stopped = true; token = null; paired = false;
    clearTimeout(reconnect); clearInterval(watchdog); reconnect = null; watchdog = null;
    var previous = socket; socket = null; if (previous) previous.close();
    invalidate(); controls(true); status(t('Bağlantı kapatıldı.', 'Disconnected.', 'تم قطع الاتصال.'));
  }
  function open() {
    reconnect = null;
    var current = new WebSocket(url); socket = current; lastMessage = Date.now();
    current.onopen = function () {
      current.send(hello(token ? {type:'resume',sessionToken:token} : {type:'pair',code:el('code').value.trim()}));
    };
    current.onmessage = function (event) {
      if (current !== socket || typeof event.data !== 'string' || event.data.length > 1048576) return;
      lastMessage = Date.now();
      try {
        var packet = JSON.parse(event.data);
        if (packet.type === 'paired' && typeof packet.sessionToken === 'string') {
          var resumed = token !== null && token === packet.sessionToken;
          token = packet.sessionToken; paired = true;
          // Back within the hold time (or from the background) with the HDMI
          // picture still confirmed: carry on without a new test.
          if (resumed && holding && hdmiConfirmed) announceReady();
          else status(t('HDMI girişini seç ve örnek altyazıyı test et.', 'Select HDMI and test the sample subtitle.', 'اختر مدخل HDMI واختبر الترجمة التجريبية.'));
        } else if (packet.type === 'ping') {
          current.send(JSON.stringify({type:'pong'}));
        } else if (paired && packet.type === 'font') {
          TvReceiver.receiveFont(packet, document, function () {
            if (current === socket && ready) draw();
          }, function () { status(t('Altyazı fontu yüklenemedi.', 'Subtitle font could not be loaded.', 'تعذّر تحميل خط الترجمة.')); });
        } else if (ready && (packet.type === 'subtitle' || packet.type === 'presentation' || packet.type === 'clear')) {
          lastPacket = packet; draw();
        }
      } catch (_) { clear(); }
    };
    current.onerror = function () { current.close(); };
    current.onclose = function (event) {
      if (current !== socket) return;
      socket = null; paired = false;
      if (event.code === 1008) {
        // The phone ended the session or refused this receiver: no retries.
        token = null; stopped = true; invalidate(); controls(true); lost(); return;
      }
      if (!stopped && token && !document.hidden && hdmiConfirmed && (ready || holding)) {
        hold();
        reconnect = setTimeout(open, QUICK_RETRY_MS);
        return;
      }
      invalidate(); controls(true); lost();
      if (!stopped && token && !document.hidden) reconnect = setTimeout(open, RETRY_MS);
    };
    clearInterval(watchdog);
    watchdog = setInterval(function () { if (socket && Date.now() - lastMessage > 16000) socket.close(); }, 3000);
  }
  el('instructions').textContent = t('Telefonda Samsung Tizen seçeneğinden yerel oturum aç. Telefonun adresini ve kodunu gir. Aynı ev ağını kullan.', 'Open a local session under Samsung Tizen on your phone. Enter the phone address and code. Use the same home network.', 'ابدأ جلسة محلية من خيار Samsung Tizen على هاتفك. أدخل عنوان الهاتف والرمز. استخدم الشبكة المنزلية نفسها.');
  el('addressLabel').textContent = t('Telefonun IPv4:port adresi', 'Phone IPv4:port', 'عنوان IPv4 والمنفذ للهاتف');
  el('codeLabel').textContent = t('Kod', 'Code', 'الرمز');
  el('connect').textContent = t('Bağlan', 'Connect', 'اتصال');
  el('test').textContent = t('HDMI + örnek altyazı testi', 'Test HDMI + sample subtitle', 'اختبار HDMI والترجمة التجريبية');
  el('confirm').textContent = t('Oyunu ve örnek yazıyı birlikte görüyorum', 'I can see gameplay and the sample together', 'أرى اللعبة والنص التجريبي معًا');
  el('disconnect').textContent = t('Bağlantıyı kes', 'Disconnect', 'قطع الاتصال');
  el('limits').textContent = t('Bu alıcı TV’de açık kalmalı. Home’a ya da başka uygulamaya geçince altyazı durur; geri dönünce kendiliğinden sürer. Yerel bağlantı şifresizdir. HDR/VRR/oyun modu ve gecikmeyi cihazında kontrol et. Geri tuşu ayarları açar.', 'Keep this receiver open. Home or another app pauses subtitles; they resume when you come back. The LAN connection is unencrypted. Check HDR/VRR/game mode and latency on your TV. Back opens settings.', 'أبقِ تطبيق الاستقبال مفتوحًا على التلفزيون. تتوقف الترجمة عند الضغط على Home أو فتح تطبيق آخر، وتُستأنف عند عودتك. الاتصال المحلي غير مشفّر. تحقّق من HDR وVRR ووضع الألعاب وزمن التأخير على تلفزيونك. يفتح زر الرجوع الإعدادات.');
  el('support').textContent = t('Sorun mu yaşıyorsun? TV modelini, sorunun açıklamasını ve ekran görüntüsünü abrebostudio@gmail.com adresine gönder; birlikte çözelim.', 'Having trouble? Send your TV model, a description and a screenshot to abrebostudio@gmail.com so we can help.', 'هل تواجه مشكلة؟ أرسل طراز التلفزيون ووصف المشكلة ولقطة شاشة إلى abrebostudio@gmail.com لنساعدك في حلها.');
  el('connect').onclick = function () {
    stop();
    try {
      url = TvReceiver.endpoint(el('address').value);
      if (!/^[0-9]{6}$/.test(el('code').value.trim())) throw new Error('PIN');
      stopped = false; status(t('Bağlanıyor…', 'Connecting…', 'جارٍ الاتصال…')); open();
    } catch (_) { status(t('Yerel IPv4:port adresini ve 6 haneli kodu kontrol et.', 'Check the private IPv4:port address and six-digit code.', 'تحقّق من عنوان IPv4 المحلي والمنفذ والرمز المكوّن من 6 أرقام.')); }
  };
  el('test').onclick = function () {
    invalidate();
    if (!paired) { status(t('Önce telefona bağlan.', 'Connect to the phone first.', 'اتصل بالهاتف أولًا.')); return; }
    var source = sources[Number(el('hdmi').value)];
    var generation = testGeneration;
    TvReceiver.showHdmi(window.tizen, source, function () {
      if (!paired || document.hidden || generation !== testGeneration) return;
      tested = true; el('confirm').disabled = false;
      TvReceiver.render(el('subtitles'), {type:'subtitle',text:t('Örnek altyazı • Oyun görüntüsüyle birlikte görüyor musun?', 'Sample subtitle • Is gameplay visible behind this text?', 'ترجمة تجريبية • هل ترى صورة اللعبة خلف هذا النص؟'),
        presentation:{fontSize:28,backgroundOpacity:.8,textDirection:ar ? 'rtl' : 'ltr'}}, window.innerHeight, document, {width: window.innerWidth});
      status(t('Örnek yazıyı ve oyunu birlikte görüyorsan onayla.', 'Confirm only if both gameplay and the sample are visible.', 'أكّد فقط إذا كنت ترى اللعبة والنص التجريبي معًا.'));
    }, function () { if (generation !== testGeneration) return; invalidate(); status(t('HDMI üzerinde gösterim desteklenmiyor veya izin verilmedi.', 'HDMI display is unsupported or permission was denied.', 'العرض فوق HDMI غير مدعوم أو لم يُمنح الإذن.')); });
  };
  el('confirm').onclick = function () {
    if (!paired || !tested || !socket || socket.readyState !== 1) return;
    clear(); shownSource = sources[Number(el('hdmi').value)] || null; announceReady();
  };
  el('hdmi').onchange = invalidate;
  el('disconnect').onclick = stop;
  try {
    if (!window.tizen || !tizen.tvwindow) throw new Error('Not a Tizen TV');
    tizen.systeminfo.getPropertyValue('VIDEOSOURCE', function (info) {
      sources = info.connected.filter(function (source) { return source.type === 'HDMI'; });
      sources.forEach(function (source, index) {
        var option = document.createElement('option'); option.value = String(index); option.textContent = 'HDMI ' + source.number; el('hdmi').appendChild(option);
      });
      if (!sources.length) status(t('Bağlı HDMI kaynağı bulunamadı.', 'No connected HDMI source found.', 'لم يُعثر على مصدر HDMI متصل.'));
    }, function () { status(t('HDMI kaynakları okunamadı.', 'Cannot read HDMI sources.', 'تعذّرت قراءة مصادر HDMI.')); });
  } catch (_) { status(t('HDMI gösterimi için Samsung Tizen TV gerekir. Tarayıcı önizlemesi cihaz doğrulaması değildir.', 'Samsung Tizen TV is required for HDMI display. A browser preview does not verify hardware.', 'يلزم تلفزيون Samsung Tizen للعرض فوق HDMI. معاينة المتصفح لا تتحقّق من دعم الجهاز.')); }
  // Home or another app: the connection is closed and the screen emptied
  // (Samsung pauses hidden apps), but the session token, the confirmed HDMI
  // input and the last subtitle are kept. Back in front, the subtitle is drawn at once while the
  // HDMI picture and the connection come back.
  document.addEventListener('visibilitychange', function () {
    if (document.hidden) {
      clearTimeout(reconnect); reconnect = null; endHold(); ready = false;
      var previous = socket; socket = null; paired = false;
      if (previous) previous.close();
      TvReceiver.render(el('subtitles'), {type:'clear'}, window.innerHeight, document);
      screensaver(true);
      return;
    }
    if (!stopped && token && hdmiConfirmed && shownSource) {
      hold();
      var generation = testGeneration;
      TvReceiver.showHdmi(window.tizen, shownSource, function () {}, function () {
        if (generation !== testGeneration) return;
        invalidate(); controls(true);
        status(t('HDMI üzerinde gösterim desteklenmiyor veya izin verilmedi.', 'HDMI display is unsupported or permission was denied.', 'العرض فوق HDMI غير مدعوم أو لم يُمنح الإذن.'));
      });
      if (!socket) open();
      return;
    }
    invalidate(); controls(true);
    if (!stopped && token && !socket) open();
  });
  document.addEventListener('keydown', function (event) {
    if (event.keyCode === 10009 || event.keyCode === 27) {
      event.preventDefault();
      if (el('controls').style.display === 'none') controls(true);
      else { stop(); try { tizen.application.getCurrentApplication().exit(); } catch (_) {} }
      return;
    }
    if (event.keyCode >= 37 && event.keyCode <= 40) {
      // Leave native SELECT navigation to the TV's input system.
      if (document.activeElement.tagName === 'SELECT' && (event.keyCode === 38 || event.keyCode === 40)) return;
      if (document.activeElement.tagName === 'INPUT' && (event.keyCode === 37 || event.keyCode === 39)) return;
      var elements = el('controls').querySelectorAll('input,button,select'), enabled = [], i;
      for (i = 0; i < elements.length; i++) if (!elements[i].disabled) enabled.push(elements[i]);
      var at = enabled.indexOf(document.activeElement), next = (at + (event.keyCode === 40 || event.keyCode === 39 ? 1 : -1) + enabled.length) % enabled.length;
      if (enabled[next]) { event.preventDefault(); enabled[next].focus(); }
    }
  });
  window.addEventListener('unload', function () { stop(); try { tizen.tvwindow.hide(function () {}, function () {}); } catch (_) {} });
  window.addEventListener('resize', function () { if (ready || holding) draw(); });
  el('address').focus();
}());
