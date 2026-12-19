// Screenshots of the real Samsung receiver (receiver.js + style.css) drawing
// covers over a fake game frame, 1920x1080, in headless Chrome; one per app
// language, plus the English frame alone. Also writes the measured layout of
// every cover (docs/samsung-tv-gorseller/layout.json), which the Android TV
// app's SubtitleCoverLayoutParityTest feeds to its own Kotlin layout code, and
// draws the Android TV boxes it expects (dashed) on a comparison frame.
//
// Usage: node screenshots.cjs <chrome-headless-shell> [output dir] [android-tv-layout.json]
'use strict';
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {execFileSync} = require('node:child_process');

const chrome = process.argv[2];
const root = path.join(__dirname, '..', '..');
const out = path.resolve(process.argv[3] || path.join(root, 'docs', 'samsung-tv-gorseller'));
fs.mkdirSync(out, {recursive: true});
const work = fs.mkdtempSync(path.join(os.tmpdir(), 'cgt-samsung-shots-'));
const url = (file) => 'file://' + file;
const background = path.join(root, 'store-assets', 'oyuncevirmeni-v4', 'source', 'harbor-scene.png');

// The game's own English text, where the OCR read it (fractions of the frame).
const english = [
  {id: 1, text: 'Mara: Hold on. We have to leave the harbor before dawn.', left: .25, top: .835, width: .50, height: .045,
    lineHeight: .045, area: 0, speaker: 5, size: 38},
  {id: 2, text: 'Find the lighthouse keeper', left: .035, top: .06, width: .20, height: .034, lineHeight: .034, area: 9,
    size: 28, background: 0xFF1B2A3A, textColor: 0xFFF2E6C9},
  {id: 3, text: 'BACK', left: .905, top: .935, width: .035, height: .028, lineHeight: .028, area: 0, fit: true, size: 26},
];
const translations = {
  tr: ['Mara: Bekle. Şafaktan önce limandan ayrılmamız gerek.', 'Deniz feneri bekçisini bul', 'GERİ'],
  fa: ['Mara: صبر کن. باید قبل از سپیده‌دم از بندر برویم.', 'نگهبان فانوس دریایی را پیدا کن', 'بازگشت'],
  ar: ['Mara: انتظر. علينا مغادرة الميناء قبل الفجر.', 'ابحث عن حارس المنارة', 'رجوع'],
  th: ['Mara: เดี๋ยวก่อน เราต้องออกจากท่าเรือก่อนรุ่งสาง', 'ตามหาผู้ดูแลประภาคาร', 'กลับ'],
  hu: ['Mara: Várj. Hajnal előtt el kell hagynunk a kikötőt.', 'Keresd meg a világítótorony őrét', 'VISSZA'],
};
const rtl = {fa: true, ar: true};

function presentation(language) {
  const direction = rtl[language] ? 'rtl' : 'ltr';
  const area = {fontSize: 20, textColor: 0xFFFFFFFF, backgroundColor: 0xFF0E1116, backgroundOpacity: .7,
    textDirection: direction, coverEnglish: true};
  const styles = [area];
  for (let i = 1; i < 9; i++) styles.push({});
  styles.push(Object.assign({}, area, {fontSize: 16}));
  return {enabled: true, targetLanguage: language, textDirection: direction, fontSize: 20,
    subtitleRegions: [{left: .1, top: .78, width: .8, height: .2}], subtitleStyles: styles};
}
function packet(language) {
  const texts = translations[language];
  return {type: 'subtitle', text: '', texts: [''], presentation: presentation(language),
    covers: english.map((line, i) => Object.assign(
      {id: line.id, text: texts[i], left: line.left, top: line.top, width: line.width, height: line.height,
        lineHeight: line.lineHeight, area: line.area},
      line.fit ? {fit: true} : {},
      line.speaker ? {speakerColors: [{start: 0, end: line.speaker, color: 0x7FD3FF}]} : {},
      line.background ? {background: line.background, textColor: line.textColor} : {}))};
}

// The fake game frame: the scene and its English text, as a game would draw it.
function gameFrame() {
  return english.map((line) => {
    const style = [
      `left:${line.left * 1920}px`, `top:${line.top * 1080}px`, `width:${line.width * 1920}px`,
      `height:${line.height * 1080}px`, `font:${line.fit ? 'bold ' : ''}${line.size}px Arial`,
      line.background ? `background:#1b2a3a;color:#f2e6c9` : 'color:#fff;text-shadow:0 2px 4px #000',
    ].join(';');
    const text = line.speaker
      ? `<span style="color:#7fd3ff">${line.text.slice(0, line.speaker)}</span>${line.text.slice(line.speaker)}`
      : line.text;
    return `<div class="english" style="${style}"><span>${text}</span></div>`;
  }).join('\n');
}

function page(name, body, script) {
  const html = `<!doctype html><html><head><meta charset="utf-8">
<link rel="stylesheet" href="${url(path.join(root, 'samsung_tv', 'style.css'))}">
<style>
  html,body{width:1920px;height:1080px;margin:0;overflow:hidden;background:#000}
  #game{position:absolute;inset:0;background:url('${url(background)}') center/cover}
  .english{position:absolute;display:flex;align-items:center;justify-content:center;white-space:nowrap;box-sizing:border-box}
  .android{position:absolute;border:3px dashed #ff3b6b;box-sizing:border-box;z-index:5}
  .label{position:absolute;left:24px;bottom:18px;z-index:6;font:bold 22px Arial;color:#fff;background:rgba(0,0,0,.6);padding:6px 12px;border-radius:6px}
  #out{display:none}
</style></head><body>
<div id="game">${gameFrame()}</div>
<div id="subtitles"></div>
${body}
<pre id="out"></pre>
<script src="${url(path.join(root, 'samsung_tv', 'receiver.js'))}"></script>
<script>${script}</script>
</body></html>`;
  const file = path.join(work, name + '.html');
  fs.writeFileSync(file, html);
  return file;
}

// Saved as JPEG in the repository (sips on a Mac); PNG elsewhere.
function shoot(file, target) {
  const png = path.join(work, path.basename(target).replace(/\.\w+$/, '.png'));
  execFileSync(chrome, ['--headless', '--disable-gpu', '--hide-scrollbars', '--force-device-scale-factor=1',
    '--allow-file-access-from-files', '--window-size=1920,1080', '--virtual-time-budget=3000',
    '--screenshot=' + png, url(file)], {stdio: 'ignore'});
  try {
    execFileSync('sips', ['-s', 'format', 'jpeg', '-s', 'formatOptions', '82', png, '--out', target.replace(/\.png$/, '.jpg')], {stdio: 'ignore'});
  } catch (_) {
    fs.copyFileSync(png, target);
  }
}
function dump(file) {
  const dom = execFileSync(chrome, ['--headless', '--disable-gpu', '--allow-file-access-from-files',
    '--window-size=1920,1080', '--virtual-time-budget=3000', '--dump-dom', url(file)]).toString();
  const match = /<pre id="out">([\s\S]*?)<\/pre>/.exec(dom);
  return JSON.parse(match[1].replace(/&quot;/g, '"').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&'));
}

// Draws the packet with the receiver and records each cover's measured layout.
const drawScript = (language) => `
  var p = ${JSON.stringify(packet(language))};
  TvReceiver.resetCoverFont();
  TvReceiver.render(document.getElementById('subtitles'), p, 1080, document, {width: 1920});
  var canvas = document.createElement('canvas').getContext('2d');
  TvReceiver.resetCoverFont();
  var items = TvReceiver.layoutCovers(TvReceiver.parseCovers(p.covers), p.presentation, 1920, 1080,
    function (text, font) { canvas.font = font; return canvas.measureText(text).width; });
  document.getElementById('out').textContent = JSON.stringify(items.map(function (item) {
    canvas.font = item.font;
    var single = TvReceiver.layoutText(item.cover.text, item.size, item.font, 1920, true, function (t, f) { canvas.font = f; return canvas.measureText(t).width; });
    return {id: item.cover.id, text: item.cover.text, left: item.cover.left, top: item.cover.top, width: item.cover.width,
      height: item.cover.height, lineHeight: item.cover.lineHeight, fit: item.cover.fit, wrapped: item.wrapped,
      styleFontSize: item.style.fontSize, textSize: item.size, padX: item.padX, padY: item.padY,
      textWidth: Math.ceil(item.layout.width) + 2 * item.padX, textHeight: Math.ceil(item.layout.height) + 2 * item.padY,
      lines: item.layout.lines.length, singleLineWidth: single.width,
      maxWidth: TvReceiver.coverMaxWidth(item.cover, 1920, 1080, 2), bounds: item.bounds};
  }));
`;

const layout = {};
shoot(page('english', '<div class="label">Oyun karesi: yalnız İngilizce</div>', ''), path.join(out, '00-ingilizce-oyun-karesi.png'));
for (const language of Object.keys(translations)) {
  const file = page(language, `<div class="label">Samsung alıcısı · ${language}</div>`, drawScript(language));
  shoot(file, path.join(out, `samsung-${language}.png`));
  layout[language] = dump(file);
}
fs.writeFileSync(path.join(out, 'layout.json'), JSON.stringify(layout, null, 1) + '\n');
// The same, one cover per line, for the Android TV app's JVM test (no JSON library there).
const rows = ['# language id left top width height lineHeight fit wrapped styleFontSize textSize textWidth textHeight singleLineWidth maxWidth x y boxWidth boxHeight'];
for (const [language, items] of Object.entries(layout)) {
  for (const c of items) {
    rows.push([language, c.id, c.left, c.top, c.width, c.height, c.lineHeight, c.fit, c.wrapped, c.styleFontSize, c.textSize,
      c.textWidth, c.textHeight, c.singleLineWidth, c.maxWidth, c.bounds.x, c.bounds.y, c.bounds.width, c.bounds.height].join(' '));
  }
}
fs.writeFileSync(path.join(out, 'layout.tsv'), rows.join('\n') + '\n');

// Comparison frames: the Samsung drawing with the Android TV boxes (from the
// Kotlin layout, written by SubtitleCoverLayoutParityTest) dashed on top.
const androidFile = process.argv[4] || path.join(out, 'android-tv-layout.json');
if (fs.existsSync(androidFile)) {
  const android = JSON.parse(fs.readFileSync(androidFile, 'utf8'));
  for (const language of ['fa', 'tr']) {
    const boxes = (android[language] || []).map((b) =>
      `<div class="android" style="left:${b.x}px;top:${b.y}px;width:${b.width}px;height:${b.height}px"></div>`).join('');
    const file = page('compare-' + language,
      `${boxes}<div class="label">Samsung çizimi + Android TV kutuları (kesik çizgi, Kotlin SubtitleCoverLayout) · ${language}</div>`,
      drawScript(language));
    shoot(file, path.join(out, `karsilastirma-${language}.png`));
  }
}
console.log(out);
