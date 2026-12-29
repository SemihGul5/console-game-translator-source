const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const receiver = require('./receiver.js');
const path = require('node:path');
const crypto = require('node:crypto');

const {node, doc, fakeWidth, coversIn, regionsIn, app} = require('./e2e/fake_tv.cjs');

test('Arabic direction comes from the subtitle language independently of UI language', () => {
  const container = node('div');
  receiver.render(container, {type:'subtitle',text:'تعال إلى هنا!',presentation:{textDirection:'rtl',centered:false}},1080,doc);
  assert.equal(container.children[0].children[0].dir,'rtl');
  assert.equal(container.children[0].children[0].style.textAlign,'right');
  assert.equal(container.children[0].style.justifyContent,'flex-end');
});

test('each subtitle region renders its own font size, colors, alignment and weight', () => {
  const container = node('div');
  receiver.render(container, {type:'subtitle',texts:['First','Second'],presentation:{
    subtitleRegions:[{left:.1,top:.2,width:.8,height:.2},{left:.1,top:.6,width:.8,height:.2}],
    subtitleStyles:[
      {fontSize:36,textColor:0xffffff00,bold:true,centered:false,backgroundOpacity:.8},
      {fontSize:18,textColor:0xffffffff,bold:false,centered:true,backgroundOpacity:.3}
    ]}},1080,doc);
  const first=container.children[0].children[0], second=container.children[1].children[0];
  assert.equal(first.style.fontSize,'72px');
  assert.equal(second.style.fontSize,'36px');
  assert.equal(first.style.color,'rgba(255,255,0,1)');
  assert.equal(second.style.color,'rgba(255,255,255,1)');
  assert.equal(first.style.fontWeight,'bold');
  assert.equal(second.style.fontWeight,'normal');
  assert.equal(first.style.textAlign,'left');
  assert.equal(second.style.textAlign,'center');
});

test('downloaded Inter bytes are registered before the renderer selects the custom family', async () => {
  const descriptor = JSON.parse(fs.readFileSync(path.join(__dirname, '../server/game-catalog/profiles/font-assets.json')))['Inter-Regular'];
  const bytes = fs.readFileSync(path.join(__dirname, '../server/game-catalog/fonts/' + descriptor.sha256 + '.ttf'));
  assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'), descriptor.sha256);
  let registered;
  const fontDoc = {createElement:node,fonts:{add(font){registered=font;}}};
  const environment = {atob:data=>Buffer.from(data,'base64').toString('binary'),FontFace:function(family,buffer){
    assert.deepEqual(Buffer.from(buffer),bytes);this.family=family;this.load=()=>Promise.resolve(this);
  }};
  await new Promise((resolve,reject)=>receiver.receiveFont({type:'font',sha256:descriptor.sha256,bytes:bytes.length,data:bytes.toString('base64')},fontDoc,resolve,reject,environment));
  assert.equal(registered.family,'GameFont_'+descriptor.sha256);
  const container=node('div');
  receiver.render(container,{type:'subtitle',text:'İğne ışığı: ÇÖŞÜ çğöşü',presentation:{fontSha256:descriptor.sha256}},1080,fontDoc);
  assert.equal(container.children[0].children[0].style.fontFamily,registered.family);
});

test('receiver accepts private IPv4 endpoints and blocks URLs, DNS, credentials and public IPs', () => {
  assert.equal(receiver.endpoint('192.168.1.20:43824'), 'ws://192.168.1.20:43824/subtitles');
  assert.equal(receiver.endpoint('172.16.0.1:1'), 'ws://172.16.0.1:1/subtitles');
  for (const bad of ['ws://192.168.1.2:1', '192.168.1.2:0', '192.168.1.2:65536', '127.0.0.1:1', '8.8.8.8:80', 'evil.local:1', '192.168.1.2:1/path', 'user@192.168.1.2:1', '192.168.01.2:1', '172.32.0.1:1']) {
    assert.throws(() => receiver.endpoint(bad), undefined, bad);
  }
});

test('large font packets register and oversized fonts are rejected before decoding', async () => {
  const descriptor = JSON.parse(fs.readFileSync(path.join(__dirname, '../server/game-catalog/profiles/font-assets.json')))['Inter-Regular'];
  const original = fs.readFileSync(path.join(__dirname, '../server/game-catalog/fonts/' + descriptor.sha256 + '.ttf'));
  const bytes = Buffer.alloc(2 * 1024 * 1024);
  original.copy(bytes);
  const hash = crypto.createHash('sha256').update(bytes).digest('hex');
  let registered, decoded = 0;
  const fontDoc = {fonts:{add(font){registered=font;}}};
  const environment = {atob:data=>{decoded++;return Buffer.from(data,'base64').toString('binary');},FontFace:function(family,buffer){
    assert.equal(buffer.byteLength,bytes.length);this.family=family;this.load=()=>Promise.resolve(this);
  }};
  const packet = {type:'font',sha256:hash,bytes:bytes.length,data:bytes.toString('base64')};
  await new Promise((resolve,reject)=>receiver.receiveFont(packet,fontDoc,resolve,reject,environment));
  assert.equal(registered.family,'GameFont_'+hash);
  await assert.rejects(new Promise((resolve,reject)=>receiver.receiveFont({...packet,bytes:bytes.length+1},fontDoc,resolve,reject,environment)),/Invalid font/);
  await assert.rejects(new Promise((resolve,reject)=>receiver.receiveFont({...packet,data:packet.data+'AAAA'},fontDoc,resolve,reject,environment)),/Invalid font/);
  assert.equal(decoded,1);
});

test('rendering preserves Unicode, treats markup as text, clamps bounds, and clears', () => {
  const container = node('div');
  receiver.render(container, {type:'subtitle',texts:['Çığ 日本語 🎮 <script>bad()</script>','İkinci'],presentation:{
    fontSize:30,bold:true,textColor:0xff00ff00,backgroundColor:0xff000000,backgroundOpacity:.5,
    subtitleRegions:[{left:0,top:0,width:1,height:.5},{left:.5,top:.8,width:2,height:2}]}},1080,doc);
  assert.equal(container.children.length,2);
  assert.equal(container.children[0].children[0].textContent,'Çığ 日本語 🎮 <script>bad()</script>');
  assert.equal(container.children[0].children[0].style.fontSize,'60px');
  assert.equal(container.children[0].children[0].style.color,'rgba(0,255,0,1)');
  assert.equal(container.children[1].style.width,'50%');
  receiver.render(container,{type:'clear'},1080,doc);
  assert.equal(container.children.length,0);
  receiver.render(container,{type:'subtitle',text:'hidden',presentation:{enabled:false}},1080,doc);
  assert.equal(container.children.length,0);
});

test('HDMI is selected before a full screen BEHIND window; unsupported inputs fail', () => {
  const calls=[]; let success=false,failed=false;
  const source={type:'HDMI',number:3};
  const tizen={tvwindow:{setSource(value,ok,error,type){calls.push(['source',value,type]);ok();},
    show(ok,error,rect,type,z){calls.push(['show',rect,type,z]);ok();}}};
  receiver.showHdmi(tizen,source,()=>success=true,()=>failed=true);
  assert.deepEqual(calls,[['source',source,'MAIN'],['show',['0%','0%','100%','100%'],'MAIN','BEHIND']]);
  assert.equal(success,true); assert.equal(failed,false);
  receiver.showHdmi(tizen,{type:'TV'},()=>assert.fail(),()=>failed=true); assert.equal(failed,true);
  receiver.showHdmi({tvwindow:{setSource(){throw Error('Permission');}}},source,()=>assert.fail(),()=>{});
});

test('a speaker name sent with its game colour is drawn in it, the rest as text', () => {
  const container = node('div');
  receiver.render(container, {type:'subtitle',texts:['Lucia: Evet.'],
    rich:[{text:'Lucia: Evet.',icons:[],speakerColors:[{start:0,end:6,color:0xf078b4}]}],presentation:{}},1080,doc);
  const text = container.children[0].children[0];
  assert.equal(text.children.length,2);
  assert.equal(text.children[0].textContent,'Lucia:');
  assert.equal(text.children[0].style.color,'rgba(240,120,180,1)');
  assert.equal(text.children[1].textContent,' Evet.');
  // A rich entry for another text, or a span past the end, changes nothing.
  receiver.render(container, {type:'subtitle',texts:['Jason: Tamam.'],
    rich:[{text:'Lucia: Evet.',speakerColors:[{start:0,end:6,color:0xf078b4}]}],presentation:{}},1080,doc);
  assert.equal(container.children[0].children[0].textContent,'Jason: Tamam.');
  assert.equal(container.children[0].children[0].children.length,0);
});


// ---------------------------------------------------------------------------
// Covers: drawn over the English line by the Android TV receiver's rules
// (tv_app SubtitleCoverLayout.kt). Expected numbers are worked out by hand
// from those formulas: 1920x1080 screen, 1 dp = 2 px, fake text width =
// half the font size per character (e2e/fake_tv.cjs).
// ---------------------------------------------------------------------------

const W = 1920, H = 1080;
function coverPresentation(extra) {
  return Object.assign({
    textDirection: 'ltr',
    subtitleRegions: [{left: .1, top: .78, width: .8, height: .2}],
    subtitleStyles: [{fontSize: 22, textColor: 0xFFFFFFFF, backgroundColor: 0xFF000000, backgroundOpacity: .4,
      textDirection: 'ltr', coverEnglish: true}],
  }, extra || {});
}
function draw(packet) {
  const container = node('div');
  receiver.render(container, packet, H, doc, {width: W, widthOf: fakeWidth});
  return container;
}
function cover(extra) {
  return Object.assign({id: 1, text: 'Merhaba dünya', left: .3, top: .8, width: .4, height: .05, lineHeight: .05, area: 0}, extra);
}

test('a cover sits over its English line, grown by the margin, opaque, as on Android TV', () => {
  receiver.resetCoverFont();
  const c = draw({type: 'subtitle', text: '', texts: ['Merhaba dünya'], presentation: coverPresentation(), covers: [cover()]});
  const [box] = coversIn(c);
  // margin = max(3dp, 0.35 line) = 18.9; width = max(768 + 37.8, text 302) = 806; height = max(54 + 37.8, 57) = 92.
  assert.deepEqual([box.left, box.top, box.width, box.height], [557, 845, 806, 92]);
  // The whole English line (576..1344 x 864..918) is under it.
  assert.ok(box.left <= 576 && box.top <= 864 && box.left + box.width >= 1344 && box.top + box.height >= 918);
  // Always fully opaque, whatever the area's background opacity.
  assert.equal(box.background, 'rgba(0,0,0,1)');
  assert.equal(box.radius, '12px');
  assert.equal(box.fontSize, 44);
  assert.equal(box.text, 'Merhaba dünya');
  assert.equal(box.shadow, '1px 1px 3px #000');
  // The area's fixed box is not drawn in cover mode.
  assert.equal(regionsIn(c).length, 0);
});

test('a cover stays on screen and never grows past 92% of the width', () => {
  receiver.resetCoverFont();
  const long = 'Bu çok uzun bir çeviri satırı ve ekranın kenarına kadar uzanıyor ama taşmamalı';
  const [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(),
    covers: [cover({text: long, left: .9, width: .09, top: .95, height: .04, lineHeight: .04})]}));
  assert.ok(box.left >= 0 && box.top >= 0, `${box.left},${box.top},${box.width},${box.height}`);
  assert.ok(box.left + box.width <= W && box.top + box.height <= H, `${box.left},${box.top},${box.width},${box.height}`);
  assert.ok(box.width <= Math.round(W * .92));
});

test('a line needing more than three rows takes one smaller font step for the session', () => {
  receiver.resetCoverFont();
  const long = Array(41).join('abcd ').trim(); // 199 characters: 4 rows at 44 px in 1213 px.
  let [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(), covers: [cover({text: long})]}));
  assert.equal(box.fontSize, 44 * .8);
  assert.ok(box.text.split('\n').length <= 4);
  // The step stays for the next, short line (no size jumps from line to line)...
  [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(), covers: [cover({text: 'Kısa'})]}));
  assert.equal(box.fontSize, 44 * .8);
  // ...until the user's font size changes.
  const bigger = coverPresentation({subtitleStyles: [{fontSize: 24, coverEnglish: true}]});
  [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: bigger, covers: [cover({text: 'Kısa'})]}));
  assert.equal(box.fontSize, 48);
});

test('a button prompt label is written at the label size and shrinks to stay near its width', () => {
  receiver.resetCoverFont();
  const label = {id: 2, left: .8, top: .9, width: .03, height: .03, lineHeight: .03, fit: true, area: 0};
  let [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(),
    covers: [Object.assign({text: 'Kaydet ve çık'}, label)]}));
  // 30.78 px (0.95 of the label) is too wide: half of it is the smallest step.
  assert.ok(Math.abs(box.fontSize - 15.39) < 1e-9, String(box.fontSize));
  assert.deepEqual([box.left, box.top, box.width, box.height], [1510, 970, 109, 36]);
  assert.equal(box.radius, '6px');
  [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(),
    covers: [Object.assign({text: 'GERİ'}, label)]}));
  assert.ok(Math.abs(box.fontSize - 30.78 * 60.48 / 61.56) < 1e-9, String(box.fontSize));
});

test('a phone message over several English lines wraps inside them, right to left in Persian', () => {
  receiver.resetCoverFont();
  const p = coverPresentation({textDirection: 'rtl', subtitleStyles: [{fontSize: 22, coverEnglish: true},
    {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
    {backgroundColor: 0xFFD3DCF4, textColor: 0xFF2A2A2A, fontSize: 40, coverEnglish: true, coverCornerLines: .45, textDirection: 'rtl'}]});
  const text = 'سلام! کجایی؟ منتظرت هستم، زود بیا که دیر شده و همه رفته‌اند.';
  const [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: p,
    covers: [{id: 7, text, left: .6, top: .3, width: .3, height: .12, lineHeight: .04, fit: true, area: 11}]}));
  assert.equal(box.dir, 'rtl');
  assert.equal(box.align, 'right');
  assert.equal(box.text.replace(/\n/g, ' '), text);
  // Shrunk until the wrapped text fits the English block (with 5% slack), never below half.
  const rows = box.text.split('\n').length;
  assert.ok(rows * box.fontSize * receiver.LINE_HEIGHT <= .12 * H * 1.05 + 1e-9, `${rows} rows at ${box.fontSize}`);
  assert.ok(box.fontSize < .04 * H * .95 && box.fontSize >= .04 * H * .95 * .5);
  assert.equal(box.background, 'rgba(211,220,244,1)');
  assert.equal(box.color, 'rgba(42,42,42,1)');
  assert.equal(parseFloat(box.radius), Math.min(.04 * H * .45, Math.min(box.width, box.height) / 2));
});

test('covers in every app language keep their text, with right-to-left only for Persian and Arabic', () => {
  const lines = {
    tr: 'Kapıyı aç, içeride bekliyorum.', en: 'Open the door, I am waiting inside.',
    fa: 'در را باز کن، داخل منتظرم.', ar: 'افتح الباب، أنا أنتظر في الداخل.',
    th: 'เปิดประตูสิ ฉันรออยู่ข้างใน', hu: 'Nyisd ki az ajtót, bent várok.', ja: 'ドアを開けて、中で待ってる。',
  };
  for (const [language, text] of Object.entries(lines)) {
    receiver.resetCoverFont();
    const rtl = language === 'fa' || language === 'ar';
    const p = coverPresentation({textDirection: rtl ? 'rtl' : 'ltr',
      subtitleStyles: [{fontSize: 22, coverEnglish: true, textDirection: rtl ? 'rtl' : 'ltr'}]});
    const [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: p, covers: [cover({text})]}));
    assert.equal(box.text, text, language);
    assert.equal(box.dir, rtl ? 'rtl' : 'ltr', language);
    assert.equal(box.align, 'center', language);
  }
});

test('speaker names keep their game colour and button icons are drawn in covers', () => {
  receiver.resetCoverFont();
  const [named] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(),
    covers: [cover({text: 'Lucia: Evet, gidelim.', speakerColors: [{start: 0, end: 6, color: 0xF078B4}]})]}));
  assert.equal(named.node.children[0].textContent, 'Lucia:');
  assert.equal(named.node.children[0].style.color, 'rgba(240,120,180,1)');
  assert.equal(named.node.children[1].textContent, ' Evet, gidelim.');
  assert.equal(named.node.children[1].style.color, undefined);
  const [prompt] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(),
    covers: [cover({id: 3, text: 'Atlamak için ￼ bas', icons: ['iVBORw0KGgo=']})]}));
  const image = prompt.node.children.find((child) => child.tagName === 'IMG');
  assert.equal(image.src, 'data:image/png;base64,iVBORw0KGgo=');
  assert.equal(image.style.height, Math.round(44 * 1.15) + 'px');
  assert.equal(prompt.text, 'Atlamak için ￼ bas');
  // An icon that is not base64 PNG data never becomes an image source; its placeholder is dropped.
  const [bad] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(),
    covers: [cover({id: 4, text: 'Bas ￼ şimdi', icons: ['javascript:alert(1)']})]}));
  assert.equal(bad.node.children.some((child) => child.tagName === 'IMG'), false);
  assert.equal(bad.text, 'Bas  şimdi');
});

test('screen text in the game\'s own colours, and GTA 6 phone notes without a box', () => {
  receiver.resetCoverFont();
  const p = coverPresentation({subtitleStyles: [{fontSize: 22, coverEnglish: true}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
    {fontSize: 40, textColor: 0xFFC3CAD6, backgroundOpacity: 0, coverEnglish: true, coverPlain: true, centered: true}]});
  const [screen, note] = coversIn(draw({type: 'subtitle', texts: [''], presentation: p, covers: [
    cover({id: 1, background: 0xFF203040, textColor: -1}),
    {id: 2, text: 'Yeni mesajlar', left: .4, top: .3, width: .1, height: .03, lineHeight: .03, area: 12, fit: true},
  ]}));
  // Signed or unsigned ARGB give the same colour (Dart and Kotlin send either).
  assert.equal(screen.background, 'rgba(32,48,64,1)');
  assert.equal(screen.color, 'rgba(255,255,255,1)');
  assert.equal(screen.shadow, 'none');
  assert.equal(note.background, 'transparent');
  assert.equal(note.color, 'rgba(195,202,214,1)');
});

test('malformed covers are dropped, ids are unique, at most 24 are drawn and markup stays text', () => {
  receiver.resetCoverFont();
  const many = [];
  for (let i = 0; i < 30; i++) many.push(cover({id: i, top: .02 * i, height: .02, lineHeight: .02}));
  const bad = [{id: 100}, {id: 101, text: ' ', left: 0, top: 0, width: .1, height: .1},
    {id: 102, text: 'x', left: 0, top: 0, width: 0, height: .1}, {id: 103, text: 'x', left: NaN, top: 0, width: .1, height: .1},
    {text: 'no id', left: 0, top: 0, width: .1, height: .1}, null, 'string', cover({id: 0, text: 'duplicate'})];
  assert.equal(receiver.parseCovers(bad.concat(many)).length, 24);
  assert.equal(receiver.parseCovers(bad).length, 1);
  const [box] = coversIn(draw({type: 'subtitle', texts: [''], presentation: coverPresentation(),
    covers: [cover({text: '<img src=x onerror=alert(1)>'})]}));
  assert.equal(box.text, '<img src=x onerror=alert(1)>');
  assert.equal(box.node.children.some((child) => child.tagName === 'IMG'), false);
  // Off-screen numbers are clamped like Kotlin's coerceIn.
  const [clamped] = receiver.parseCovers([cover({left: .95, top: -1, width: 3, height: 3})]);
  assert.deepEqual([clamped.left, clamped.top, Math.round(clamped.width * 100) / 100, clamped.height], [.95, 0, .05, 1]);
  // Nothing left of the width once clamped: dropped, as in Kotlin.
  assert.deepEqual(receiver.parseCovers([cover({left: 1.5, width: 3})]), []);
});

test('an older phone (no covers field) keeps today\'s fixed areas even with the cover flag', () => {
  const p = coverPresentation();
  let c = draw({type: 'subtitle', text: 'Eski telefon', texts: ['Eski telefon'], presentation: p});
  assert.equal(regionsIn(c).length, 1);
  assert.equal(regionsIn(c)[0].text, 'Eski telefon');
  assert.equal(coversIn(c).length, 0);
  // The same packet from a new phone in cover mode: the area is drawn over the English instead.
  c = draw({type: 'subtitle', text: 'Eski telefon', texts: ['Eski telefon'], presentation: p, covers: []});
  assert.equal(regionsIn(c).length, 0);
  // An area without the flag keeps its box next to covers.
  const two = coverPresentation({subtitleRegions: [{left: .1, top: .1, width: .8, height: .1}, {left: .1, top: .78, width: .8, height: .2}],
    subtitleStyles: [{fontSize: 22}, {fontSize: 22, coverEnglish: true}]});
  c = draw({type: 'subtitle', texts: ['Üst alan', 'Alt alan'], presentation: two, covers: [cover({area: 1})]});
  assert.deepEqual(regionsIn(c).map((r) => r.text), ['Üst alan']);
  assert.equal(coversIn(c).length, 1);
});

test('clear removes covers and areas; covers alone still draw; a disabled presentation draws nothing', () => {
  let c = draw({type: 'subtitle', texts: ['A'], presentation: coverPresentation(), covers: [cover()]});
  assert.equal(c.children.length, 1);
  receiver.render(c, {type: 'clear', texts: [], presentation: coverPresentation(), covers: []}, H, doc, {width: W, widthOf: fakeWidth});
  assert.equal(c.children.length, 0);
  c = draw({type: 'subtitle', texts: [], presentation: coverPresentation(), covers: [cover()]});
  assert.equal(coversIn(c).length, 1);
  c = draw({type: 'subtitle', texts: ['A'], presentation: coverPresentation({enabled: false}), covers: [cover()]});
  assert.equal(c.children.length, 0);
});

test('rich text with button icons is drawn in a fixed area, as on Android TV', () => {
  const c = draw({type: 'subtitle', texts: ['Zıplamak için bas'], presentation: {},
    rich: [{text: 'Zıplamak için ￼ bas', icons: ['iVBORw0KGgo=']}]});
  const [region] = regionsIn(c);
  assert.equal(region.text, 'Zıplamak için ￼ bas');
  assert.equal(region.node.children.filter((child) => child.tagName === 'IMG').length, 1);
});

// ---------------------------------------------------------------------------
// The receiver app: screensaver, short drops, background and foreground.
// ---------------------------------------------------------------------------

const TOKEN = 'a'.repeat(44);
// ---------------------------------------------------------------------------
// Package: privileges, content security policy and the old browser.
// ---------------------------------------------------------------------------

// Privileges Samsung TVs know, with the Tizen version since when (Samsung's
// "Configuring TV applications" privilege tables and CouchSubs'
// scripts/tv-tizen.test.js). Tizen 2.4 (2016 TVs) refuses a package with any
// other privilege ("install failed[118]"). AppCommon (setScreenSaver) and
// SystemInfo VIDEOSOURCE need none.
const TV_PRIVILEGES = {
  'http://tizen.org/privilege/tv.window': '2.3',
  'http://tizen.org/privilege/tv.inputdevice': '2.3',
  'http://tizen.org/privilege/tv.audio': '2.3',
  'http://tizen.org/privilege/tv.display': '2.3',
  'http://tizen.org/privilege/application.launch': '2.3',
  'http://tizen.org/privilege/internet': '2.3',
  'http://tizen.org/privilege/network.get': '2.3',
  'http://developer.samsung.com/privilege/network.public': '2.3',
  'http://developer.samsung.com/privilege/productinfo': '2.3',
};

test('config.xml asks only for privileges on Samsung\'s TV list, all known to Tizen 2.4', () => {
  const config = fs.readFileSync(path.join(__dirname, 'config.xml'), 'utf8').replace(/<!--[\s\S]*?-->/g, '');
  assert.match(config, /required_version="2.4"/);
  const privileges = [...config.matchAll(/<tizen:privilege name="([^"]+)"\/>/g)].map((m) => m[1]);
  assert.deepEqual(privileges.sort(), ['http://developer.samsung.com/privilege/network.public', 'http://tizen.org/privilege/internet',
    'http://tizen.org/privilege/network.get', 'http://tizen.org/privilege/tv.inputdevice', 'http://tizen.org/privilege/tv.window']);
  for (const name of privileges) {
    assert.ok(name in TV_PRIVILEGES, `${name} is not on Samsung's TV privilege list`);
    assert.ok(Number(TV_PRIVILEGES[name]) <= 2.4, name);
  }
  // Never: the ones that broke installs elsewhere, or partner/platform levels.
  assert.doesNotMatch(config, /privilege\/(power|system|appcommon)"|partner|platform|screencapture|certificate/);
  assert.match(config, /background-support="disable"/);
});

test('a recognised button is drawn sharp and square, and falls back to its picture', () => {
  const container = node('div');
  receiver.render(container, {type: 'subtitle', texts: ['Zıplamak için  bas'], presentation: {},
    rich: [{text: 'Zıplamak için \uFFFC bas', icons: ['iVBORw0KGgo='], iconGlyphs: ['cross']}]}, 1080, doc);
  const image = container.children[0].children[0].children.filter((child) => child.className === 'icon')[0];
  assert.match(image.src, /^data:image\/svg\+xml,/);
  // Old browsers get the drawing's size from its own attributes and from the style.
  assert.match(decodeURIComponent(image.src), /<svg [^>]*width="24" height="24"/);
  assert.equal(image.style.width, image.style.height);
  image.onerror();
  assert.equal(image.src, 'data:image/png;base64,iVBORw0KGgo=');
  assert.equal(image.style.width, '');
  assert.equal(image.onerror, null);
});

test('an icon the phone did not name keeps its own picture', () => {
  const container = node('div');
  receiver.render(container, {type: 'subtitle', texts: ['Zıplamak için  bas'], presentation: {},
    rich: [{text: 'Zıplamak için \uFFFC bas', icons: ['iVBORw0KGgo=']}]}, 1080, doc);
  const image = container.children[0].children[0].children.filter((child) => child.className === 'icon')[0];
  assert.equal(image.src, 'data:image/png;base64,iVBORw0KGgo=');
  assert.equal(image.onerror, undefined);
});

test('the TV screen shows the same version as config.xml, so users can tell an old install', () => {
  const config = fs.readFileSync(path.join(__dirname, 'config.xml'), 'utf8');
  const html = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8');
  const version = /<widget\b[^>]*\bversion="([^"]+)"/.exec(config)[1];
  assert.match(version, /^\d+\.\d+\.\d+$/);
  assert.equal(/<span id="version">([^<]+)<\/span>/.exec(html)[1], version);
});

test('the page allows images only from the package and inline data (button icons)', () => {
  const html = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8');
  const csp = /Content-Security-Policy" content="([^"]+)"/.exec(html)[1];
  assert.match(csp, /img-src 'self' data:;/);
  assert.match(csp, /default-src 'self';/);
  assert.match(csp, /object-src 'none'/);
  assert.doesNotMatch(csp, /unsafe-inline|unsafe-eval/);
});

test('platform.js, receiver.js and app.js are ES5 for Tizen 2.4\'s browser (acorn, ecmaVersion 5)', () => {
  const acorn = require('acorn');
  for (const file of ['platform.js', 'receiver.js', 'app.js']) {
    const source = fs.readFileSync(path.join(__dirname, file), 'utf8');
    assert.doesNotThrow(() => acorn.parse(source, {ecmaVersion: 5, sourceType: 'script'}), file);
    // Library calls newer than ES5 parse fine but fail on the TV.
    assert.doesNotMatch(source, /\.(includes|startsWith|endsWith|find|findIndex|fill|repeat|padStart|padEnd|codePointAt)\(|Object\.(assign|entries|values)\(|Array\.(from|of)\(|Number\.(isFinite|isNaN|isInteger)\(|Math\.(trunc|sign|hypot)\(|\bnew (Map|Set|WeakMap|Symbol|Proxy)\b/, file);
    assert.doesNotMatch(source, /\.innerHTML\s*=|insertAdjacentHTML|document\.write/, file);
  }
  // And acorn really rejects ES2015 (the check works).
  assert.throws(() => acorn.parse('let a = () => 1;', {ecmaVersion: 5}));
});

test('every way of installing the app takes the same files, and all the page asks for', () => {
  const html = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8');
  const wanted = ['config.xml', 'index.html', 'icon.png', ...[...html.matchAll(/(?:src|href)="([a-z.]+)"/g)].map((m) => m[1])].sort();
  assert.equal(wanted.length, 7);
  for (const file of ['tool/package_samsung_receiver.ps1', 'tool/package_samsung_installer.ps1', 'tool/samsung-installer/InstallerCore.cs',
    'android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/samsungtv/SamsungReceiverPackage.kt']) {
    const lists = [...fs.readFileSync(path.join(__dirname, '..', file), 'utf8').matchAll(/["']config\.xml["'] ?,[^)}\]]*/g)];
    assert.ok(lists.length, file);
    for (const [list] of lists) {
      const files = [...list.matchAll(/["']([^"']+)["']/g)].map((m) => m[1]);
      for (const name of wanted) assert.ok(files.includes(name), `${name} is missing in ${file}`);
    }
  }
});
