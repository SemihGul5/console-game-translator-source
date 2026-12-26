(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.TvReceiver = factory();
}(this, function () {
  'use strict';
  // Written in ES5 only: Tizen 2.4 (2016 TVs) runs an old browser.
  // receiver.test.cjs parses this file with acorn (ecmaVersion 5).

  // Receiver protocol version, sent with "pair", "resume" and "ready". A phone
  // sends `covers` and `rich` only to a receiver that lists them here; older
  // receivers keep getting the exact packets they always got.
  var PROTOCOL = 2;
  var FEATURES = ['covers', 'rich', 'hold'];

  function privateIp(ip) {
    var parts = ip.split('.');
    if (parts.length !== 4) return false;
    for (var i = 0; i < 4; i++) {
      if (!/^(0|[1-9][0-9]{0,2})$/.test(parts[i]) || Number(parts[i]) > 255) return false;
    }
    return Number(parts[0]) === 10 || (Number(parts[0]) === 172 && Number(parts[1]) >= 16 && Number(parts[1]) <= 31) || (parts[0] === '192' && parts[1] === '168');
  }
  function endpoint(value) {
    var match = /^([0-9.]+):([0-9]{1,5})$/.exec(value.trim());
    if (!match || !privateIp(match[1]) || Number(match[2]) < 1 || Number(match[2]) > 65535) throw new Error('Invalid local address');
    return 'ws://' + match[1] + ':' + Number(match[2]) + '/subtitles';
  }
  function number(value, fallback, min, max) {
    return typeof value === 'number' && isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
  }
  function color(value, opacity) {
    var v = number(value, 0xffffffff, 0, 0xffffffff) >>> 0;
    return 'rgba(' + ((v >>> 16) & 255) + ',' + ((v >>> 8) & 255) + ',' + (v & 255) + ',' + number(opacity, 1, 0, 1) + ')';
  }
  // An ARGB colour as the Android TV receiver reads it (Kotlin `toLong().toInt()`):
  // negative (signed) and unsigned values give the same colour.
  function argb(value, fallback) {
    return typeof value === 'number' && isFinite(value) ? (value >>> 0) : (fallback >>> 0);
  }
  function rgbaOf(v, alpha) {
    return 'rgba(' + ((v >>> 16) & 255) + ',' + ((v >>> 8) & 255) + ',' + (v & 255) + ',' + alpha + ')';
  }
  function integer(value) {
    return value < 0 ? Math.ceil(value) : Math.floor(value);
  }
  function readNumber(map, key) {
    var value = map[key];
    return typeof value === 'number' && isFinite(value) ? value : null;
  }

  var loadedFonts = {};
  var maxFontBytes = 2 * 1024 * 1024;
  var maxEncodedFontBytes = Math.ceil(maxFontBytes / 3) * 4;
  function receiveFont(packet, doc, success, failure, environment) {
    var env = environment || window;
    try {
      var hash = packet.sha256, size = packet.bytes;
      if (!/^[a-f0-9]{64}$/.test(hash) || typeof size !== 'number' || size % 1 !== 0 || size < 12 || size > maxFontBytes ||
          typeof packet.data !== 'string' || packet.data.length > maxEncodedFontBytes) throw new Error('Invalid font');
      if (loadedFonts[hash]) { success(); return; }
      if (!env.FontFace || !doc.fonts) throw new Error('Downloaded fonts unsupported');
      var raw = env.atob(packet.data);
      if (raw.length !== size) throw new Error('Font size mismatch');
      var bytes = new Uint8Array(raw.length);
      for (var i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
      if (bytes[0] !== 0 || bytes[1] !== 1 || bytes[2] !== 0 || bytes[3] !== 0) throw new Error('Invalid TrueType font');
      var face = new env.FontFace('GameFont_' + hash, bytes.buffer);
      face.load().then(function (font) {
        doc.fonts.add(font); loadedFonts[hash] = true; success();
      }, failure);
    } catch (error) { failure(error); }
  }

  // --- Speaker colours and button icons (SubtitleCoverLayout.speakerColors) ---

  // The spans of `value` that fit a text of `length` characters, in order and
  // not overlapping, at most 8; colour 0xRRGGBB.
  function speakerColorSpans(value, length) {
    var spans = [];
    if (!Array.isArray(value)) return spans;
    for (var j = 0; j < value.length && spans.length < 8; j++) {
      var span = value[j];
      if (!span || typeof span !== 'object') continue;
      if (typeof span.start !== 'number' || typeof span.end !== 'number' || typeof span.color !== 'number') continue;
      var start = integer(span.start), end = integer(span.end);
      if (start < 0 || end <= start || end > length) continue;
      if (spans.length && start < spans[spans.length - 1].end) continue;
      spans.push({start: start, end: end, color: argb(span.color, 0) & 0xffffff});
    }
    return spans;
  }
  function iconList(value) {
    var icons = [];
    if (!Array.isArray(value)) return icons;
    for (var i = 0; i < value.length && icons.length < 16; i++) {
      // Base64 PNG only: anything else is never put into an image source.
      if (typeof value[i] === 'string' && value[i] && value[i].length <= 200000 && /^[A-Za-z0-9+\/]+=*$/.test(value[i])) icons.push(value[i]);
    }
    return icons;
  }
  var ICON = '￼';

  // The buttons the phone recognised, drawn sharp instead of the icon's picture (as the phone and Android TV draw
  // them: a dark disc, a light ring, the symbol in white), as an SVG of a 24 × 24 box.
  var BUTTON_GLYPHS = {
    cross: '<path d="M6.2 6.2 L17.8 17.8 M17.8 6.2 L6.2 17.8"/>',
    circle: '<circle cx="12" cy="12" r="6"/>',
    triangle: '<path d="M12 5.7 L18.6 16.9 L5.4 16.9 Z"/>',
    square: '<rect x="6.5" y="6.5" width="11" height="11"/>',
    dpad: -1, dpad_up: 0, dpad_right: 1, dpad_down: 2, dpad_left: 3
  };
  // A d-pad: four arms pointing at the middle (up, right, down, left), the lit one white, the others grey.
  function dpadSvg(lit) {
    var arms = '';
    for (var arm = 0; arm < 4; arm++) {
      var colour = lit < 0 ? '#D5D8DC' : arm === lit ? '#F5F6F7' : '#8E9298';
      arms += '<path transform="rotate(' + (arm * 90) + ' 12 12)" fill="' + colour +
        '" d="M12 9.6 L14.4 7.2 L14.4 2.4 L9.6 2.4 L9.6 7.2 Z"/>';
    }
    return arms;
  }
  function glyphSvg(glyph) {
    var symbol = BUTTON_GLYPHS[glyph];
    if (symbol === undefined) return null;
    var dpad = typeof symbol === 'number';
    var svg = '<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24">' +
      '<circle cx="12" cy="12" r="12" fill="#202226" fill-opacity="0.9"/>' +
      '<circle cx="12" cy="12" r="11.04" fill="none" stroke="#BFC3C8" stroke-width="1.44"/>' +
      (dpad ? dpadSvg(symbol) :
        '<g fill="none" stroke="#F5F6F7" stroke-width="2.04" stroke-linecap="round" stroke-linejoin="round">' +
        symbol + '</g>') + '</svg>';
    return 'data:image/svg+xml,' + encodeURIComponent(svg);
  }
  // Each icon's recognised button or null, one per icon; empty when the phone named none.
  function glyphList(value, count) {
    var glyphs = [], any = false;
    if (!Array.isArray(value)) return glyphs;
    for (var i = 0; i < count; i++) {
      var glyph = typeof value[i] === 'string' && BUTTON_GLYPHS.hasOwnProperty(value[i]) ? value[i] : null;
      if (glyph) any = true;
      glyphs.push(glyph);
    }
    return any ? glyphs : [];
  }
  // SubtitleOverlayService.ICON_HEIGHT_RATIO
  var ICON_HEIGHT_RATIO = 1.15;

  // What an area shows instead of its plain text: the phone's rich entry for
  // it, with button icons and speaker colours. As on Android TV the rich text
  // is used while the area has text; it must be this very text, or (with
  // icons) carry the icon placeholders the plain text cannot have.
  function richFor(rich, text) {
    if (!rich || typeof rich !== 'object' || typeof rich.text !== 'string' || !rich.text) return null;
    var icons = iconList(rich.icons);
    var withIcons = icons.length > 0 && rich.text.indexOf(ICON) >= 0;
    if (rich.text !== text && !withIcons) return null;
    var spans = speakerColorSpans(rich.speakerColors, rich.text.length);
    if (!withIcons && !spans.length) return null;
    return {text: rich.text.slice(0, 12000), icons: withIcons ? icons : [], spans: spans,
      glyphs: withIcons ? glyphList(rich.iconGlyphs, icons.length) : []};
  }

  // A TV browser that cannot draw the sharp button shows the icon's own picture, as receivers before 1.1.1 did.
  function pictureOnError(image, icon) {
    image.onerror = function () {
      image.onerror = null;
      image.style.width = '';
      image.src = 'data:image/png;base64,' + icon;
    };
  }

  // Appends text[from, to) to `parent`: speaker names in their colour, icon
  // placeholders as images (a placeholder without an icon is dropped).
  function appendRuns(parent, doc, content, from, to, iconHeight) {
    var text = content.text, spans = content.spans, icons = content.icons;
    var iconIndex = 0, k;
    for (k = 0; k < from; k++) if (text.charAt(k) === ICON) iconIndex++;
    var at = from;
    function plain(end) {
      if (end <= at) return;
      var start = at, s;
      // Split at speaker spans.
      var cuts = [start], c;
      for (s = 0; s < spans.length; s++) {
        if (spans[s].start > start && spans[s].start < end) cuts.push(spans[s].start);
        if (spans[s].end > start && spans[s].end < end) cuts.push(spans[s].end);
      }
      cuts.push(end);
      cuts.sort(function (a, b) { return a - b; });
      for (c = 0; c + 1 < cuts.length; c++) {
        if (cuts[c + 1] <= cuts[c]) continue;
        var node = doc.createElement('span');
        node.textContent = text.slice(cuts[c], cuts[c + 1]);
        for (s = 0; s < spans.length; s++) {
          if (spans[s].start <= cuts[c] && cuts[c + 1] <= spans[s].end) {
            node.style.color = rgbaOf(0xff000000 + spans[s].color, 1);
          }
        }
        parent.appendChild(node);
      }
      at = end;
    }
    for (k = from; k < to; k++) {
      if (text.charAt(k) !== ICON) continue;
      plain(k);
      var glyph = content.glyphs && content.glyphs[iconIndex] ? glyphSvg(content.glyphs[iconIndex]) : null;
      var icon = icons[iconIndex++];
      if (icon || glyph) {
        var image = doc.createElement('img');
        if (glyph && icon) pictureOnError(image, icon);
        image.src = glyph || 'data:image/png;base64,' + icon;
        image.alt = '';
        image.className = 'icon';
        image.style.height = Math.max(1, Math.round(iconHeight)) + 'px';
        // The sharp button is square; an old browser may not take that from the drawing itself.
        if (glyph) image.style.width = image.style.height;
        image.style.verticalAlign = 'middle';
        parent.appendChild(image);
      }
      at = k + 1;
    }
    plain(to);
  }

  // --- Text measuring (Android's StaticLayout, greedy line breaking) ---

  // Lines must have the same height when measured and when drawn.
  var LINE_HEIGHT = 1.2;
  var measureCanvas = null;
  function canvasWidth(doc) {
    return function (text, font) {
      if (!measureCanvas) measureCanvas = doc.createElement('canvas').getContext('2d');
      measureCanvas.font = font;
      return measureCanvas.measureText(text).width;
    };
  }
  // Breaks `text` into lines no wider than `maxWidth` like StaticLayout: at
  // spaces where it can, inside a word only when the word alone is too wide,
  // and always at '\n'. Icons count as square images of `iconWidth`.
  // Returns {lines: [{start, end, width}], width: widest line, height}.
  function layoutText(text, fontPx, font, maxWidth, singleLine, widthOf) {
    var iconWidth = Math.max(1, Math.round(fontPx * ICON_HEIGHT_RATIO));
    function measure(from, to) {
      var width = 0, at = from;
      for (var i = from; i < to; i++) {
        if (text.charAt(i) !== ICON) continue;
        if (i > at) width += widthOf(text.slice(at, i), font);
        width += iconWidth; at = i + 1;
      }
      if (to > at) width += widthOf(text.slice(at, to), font);
      return width;
    }
    var lines = [];
    function push(start, end) {
      while (end > start && text.charAt(end - 1) === ' ') end--;
      lines.push({start: start, end: end, width: measure(start, end)});
    }
    var paragraphStart = 0;
    while (paragraphStart <= text.length) {
      var paragraphEnd = singleLine ? text.length : text.indexOf('\n', paragraphStart);
      if (paragraphEnd < 0) paragraphEnd = text.length;
      if (singleLine) { push(paragraphStart, paragraphEnd); break; }
      var lineStart = paragraphStart, lastBreak = -1, i = paragraphStart;
      while (i < paragraphEnd) {
        if (text.charAt(i) === ' ') lastBreak = i;
        if (measure(lineStart, i + 1) > maxWidth && i > lineStart) {
          if (lastBreak > lineStart) {
            push(lineStart, lastBreak);
            lineStart = lastBreak + 1;
            while (lineStart < paragraphEnd && text.charAt(lineStart) === ' ') lineStart++;
            lastBreak = -1; i = lineStart; continue;
          }
          // One word wider than the line: broken inside it.
          push(lineStart, i);
          lineStart = i; lastBreak = -1; continue;
        }
        i++;
      }
      push(lineStart, paragraphEnd);
      paragraphStart = paragraphEnd + 1;
      if (paragraphEnd >= text.length) break;
    }
    var widest = 0;
    for (var l = 0; l < lines.length; l++) widest = Math.max(widest, lines[l].width);
    return {lines: lines, width: widest, height: lines.length * fontPx * LINE_HEIGHT};
  }

  // --- Covers (tv_app SubtitleCoverLayout.kt) ---

  var MAX_LINES = 3;
  var SMALL_FONT_SCALE = 0.8;
  var MAX_AREA = 12;
  var FIT_HEIGHT_RATIO = 0.95;
  var MULTI_LINE_RATIO = 1.6;
  var WRAPPED_HEIGHT_SLACK = 1.05;
  var SHRINK_STEP = 0.92;
  var FIT_WIDTH_RATIO = 1.05;
  var FIT_MIN_SCALE = 0.5;
  var MIN_FIT_TEXT_PX = 8;

  function parseCovers(value) {
    var covers = [], seen = {};
    if (!Array.isArray(value)) return covers;
    for (var i = 0; i < value.length && covers.length < 24; i++) {
      var map = value[i];
      if (!map || typeof map !== 'object') continue;
      var id = readNumber(map, 'id');
      if (id === null) continue;
      id = integer(id);
      if (typeof map.text !== 'string' || !/\S/.test(map.text)) continue;
      var left = readNumber(map, 'left'), top = readNumber(map, 'top');
      var width = readNumber(map, 'width'), height = readNumber(map, 'height');
      if (left === null || top === null || width === null || height === null) continue;
      left = Math.max(0, Math.min(1, left)); top = Math.max(0, Math.min(1, top));
      if (!(width > 0) || !(height > 0)) continue;
      width = Math.min(width, 1 - left); height = Math.min(height, 1 - top);
      if (width <= 0 || height <= 0) continue;
      if (seen[id]) continue;
      seen[id] = true;
      var text = map.text.slice(0, 12000);
      var lineHeight = readNumber(map, 'lineHeight');
      var area = readNumber(map, 'area');
      covers.push({
        id: id, text: text, left: left, top: top, width: width, height: height,
        lineHeight: Math.max(0.005, Math.min(0.5, lineHeight === null ? height : lineHeight)),
        icons: iconList(map.icons),
        glyphs: glyphList(map.iconGlyphs, iconList(map.icons).length),
        area: area === null ? 0 : Math.max(0, Math.min(MAX_AREA, integer(area))),
        fit: map.fit === true,
        spans: speakerColorSpans(map.speakerColors, text.length),
        background: typeof map.background === 'number' && isFinite(map.background) ? argb(map.background, 0) : null,
        textColor: typeof map.textColor === 'number' && isFinite(map.textColor) ? argb(map.textColor, 0) : null
      });
    }
    return covers;
  }
  function margin(cover, screenHeight, density) {
    return Math.max(3 * density, cover.lineHeight * screenHeight * 0.35);
  }
  function coverMaxWidth(cover, screenWidth, screenHeight, density) {
    var boxWidth = cover.width * screenWidth;
    var minWidth = Math.min(screenWidth, boxWidth + 2 * margin(cover, screenHeight, density));
    return Math.max(1, Math.round(Math.min(screenWidth * 0.92, Math.max(minWidth, Math.max(boxWidth * 1.6, screenWidth * 0.5)))));
  }
  function clampInt(value, min, max) { return Math.max(min, Math.min(max, value)); }
  function place(cover, width, height, screenWidth, screenHeight) {
    var boxLeft = cover.left * screenWidth, boxTop = cover.top * screenHeight;
    var boxWidth = cover.width * screenWidth, boxHeight = cover.height * screenHeight;
    return {
      x: clampInt(Math.round(boxLeft + boxWidth / 2 - width / 2), 0, screenWidth - width),
      y: clampInt(Math.round(boxTop + boxHeight / 2 - height / 2), 0, screenHeight - height),
      width: width, height: height
    };
  }
  // Over the English line with a margin all round, grown to fit the
  // translation, centred on the line and kept on screen.
  function coverBounds(cover, textWidth, textHeight, screenWidth, screenHeight, density) {
    var m = margin(cover, screenHeight, density);
    var maxWidth = coverMaxWidth(cover, screenWidth, screenHeight, density);
    var width = clampInt(Math.round(Math.min(Math.max(cover.width * screenWidth + 2 * m, textWidth), maxWidth)), 1, screenWidth);
    var height = clampInt(Math.round(Math.max(cover.height * screenHeight + 2 * m, textHeight)), 1, screenHeight);
    return place(cover, width, height, screenWidth, screenHeight);
  }
  // A prompt label's cover: the English label with a 1 dp margin.
  function fitBounds(cover, textWidth, textHeight, screenWidth, screenHeight, density) {
    var width = clampInt(Math.round(Math.max(cover.width * screenWidth + 2 * density, textWidth)), 1, screenWidth);
    var height = clampInt(Math.round(Math.max(cover.height * screenHeight + 2 * density, textHeight)), 1, screenHeight);
    return place(cover, width, height, screenWidth, screenHeight);
  }
  function fitTextSize(cover, maxSize, screenWidth, screenHeight, measureWidth) {
    var size = Math.max(Math.min(maxSize, cover.height * screenHeight * FIT_HEIGHT_RATIO), MIN_FIT_TEXT_PX);
    var allowed = cover.width * screenWidth * FIT_WIDTH_RATIO;
    var width = measureWidth(size);
    if (width <= allowed || width <= 0) return size;
    return Math.max(size * FIT_MIN_SCALE, size * allowed / width);
  }
  function isMultiLine(cover) { return cover.height >= cover.lineHeight * MULTI_LINE_RATIO; }
  function wrapWidth(cover, screenWidth) { return Math.max(1, Math.round(cover.width * screenWidth)); }
  function fitWrappedTextSize(cover, maxSize, screenWidth, screenHeight, measureHeight) {
    var boxHeight = cover.height * screenHeight * WRAPPED_HEIGHT_SLACK;
    var width = wrapWidth(cover, screenWidth);
    var start = Math.max(Math.min(maxSize, cover.lineHeight * screenHeight * FIT_HEIGHT_RATIO), MIN_FIT_TEXT_PX);
    var smallest = start * FIT_MIN_SCALE, size = start;
    while (size > smallest && measureHeight(size, width) > boxHeight) size = Math.max(smallest, size * SHRINK_STEP);
    return size;
  }

  function mergedStyle(p, area) {
    var style = {}, key, override = Array.isArray(p.subtitleStyles) ? p.subtitleStyles[area] : null;
    for (key in p) if (Object.prototype.hasOwnProperty.call(p, key)) style[key] = p[key];
    if (override && typeof override === 'object') {
      for (key in override) if (Object.prototype.hasOwnProperty.call(override, key)) style[key] = override[key];
    }
    return style;
  }
  function fontFamily(style) {
    if (style.useGameFont !== false && /^[a-f0-9]{64}$/.test(style.fontSha256) && loadedFonts[style.fontSha256]) {
      return 'GameFont_' + style.fontSha256 + ',Arial,sans-serif';
    }
    return 'Arial,sans-serif';
  }
  // One area's look for the covers it draws (SubtitleOverlayService.coverStyle).
  function coverStyle(p, area, screenHeight) {
    var style = mergedStyle(p, area);
    var fallbackSize = number(style.fontScale, 22 / 720, -Infinity, Infinity) * screenHeight;
    var cornerLines = number(style.coverCornerLines, 0, 0, 1);
    return {
      fontSize: number(style.fontSize, Math.max(4, Math.min(64, fallbackSize)), 4, 64),
      backgroundColor: argb(style.backgroundColor, 0xB3000000),
      textColor: argb(style.textColor, 0xFFFFFFFF),
      family: fontFamily(style),
      bold: style.bold === true,
      rtl: style.textDirection === 'rtl',
      cornerLines: cornerLines,
      plain: style.coverPlain === true
    };
  }

  // One font step for the whole session (as on Android TV): it is taken once a
  // line would need more than three rows and stays until the base size changes.
  var coverFont = {base: NaN, scale: 1};
  function resetCoverFont() { coverFont.base = NaN; coverFont.scale = 1; }

  // Lays out the covers in screen pixels. `widthOf(text, font)` measures one
  // line of text. Returns one entry per cover, in order.
  function layoutCovers(covers, p, screenWidth, screenHeight, widthOf) {
    var density = screenHeight / 540;
    var styles = {};
    function styleFor(cover) {
      if (!styles[cover.area]) styles[cover.area] = coverStyle(p, cover.area, screenHeight);
      return styles[cover.area];
    }
    function font(style, px) { return (style.bold ? 'bold ' : '') + px + 'px ' + style.family; }
    var subtitleCovers = [], i;
    for (i = 0; i < covers.length; i++) if (!covers[i].fit) subtitleCovers.push(covers[i]);
    if (subtitleCovers.length) {
      var base = styleFor(subtitleCovers[0]).fontSize;
      if (base !== coverFont.base) { coverFont.base = base; coverFont.scale = 1; }
    }
    var paddingX = Math.round(4 * density), paddingY = Math.round(density), fitPaddingX = Math.round(2 * density);
    function innerWidth(cover) {
      return Math.max(1, coverMaxWidth(cover, screenWidth, screenHeight, density) - 2 * paddingX);
    }
    if (coverFont.scale === 1) {
      for (i = 0; i < subtitleCovers.length; i++) {
        var s = styleFor(subtitleCovers[i]), px = s.fontSize * density;
        if (layoutText(subtitleCovers[i].text, px, font(s, px), innerWidth(subtitleCovers[i]), false, widthOf).lines.length > MAX_LINES) {
          coverFont.scale = SMALL_FONT_SCALE;
          break;
        }
      }
    }
    var result = [];
    for (i = 0; i < covers.length; i++) {
      var cover = covers[i], style = styleFor(cover);
      var wrapped = cover.fit && isMultiLine(cover);
      var size;
      if (wrapped) {
        size = fitWrappedTextSize(cover, style.fontSize * density, screenWidth, screenHeight, function (candidate, width) {
          return layoutText(cover.text, candidate, font(style, candidate), width, false, widthOf).height;
        });
      } else if (cover.fit) {
        size = fitTextSize(cover, style.fontSize * density, screenWidth, screenHeight, function (candidate) {
          return layoutText(cover.text, candidate, font(style, candidate), screenWidth, true, widthOf).width;
        });
      } else size = style.fontSize * coverFont.scale * density;
      var padX = cover.fit ? fitPaddingX : paddingX;
      var layoutWidth = wrapped ? wrapWidth(cover, screenWidth) : cover.fit ? screenWidth : innerWidth(cover);
      var layout = layoutText(cover.text, size, font(style, size), layoutWidth, cover.fit && !wrapped, widthOf);
      var textWidth = Math.ceil(layout.width) + 2 * padX;
      var textHeight = Math.ceil(layout.height) + 2 * paddingY;
      var bounds = cover.fit ? fitBounds(cover, textWidth, textHeight, screenWidth, screenHeight, density)
        : coverBounds(cover, textWidth, textHeight, screenWidth, screenHeight, density);
      var corner = style.cornerLines > 0
        ? Math.min(cover.lineHeight * screenHeight * style.cornerLines, Math.min(bounds.width, bounds.height) / 2)
        : (cover.fit ? 3 : 6) * density;
      result.push({cover: cover, style: style, size: size, font: font(style, size), wrapped: wrapped, layout: layout,
        bounds: bounds, padX: padX, padY: paddingY, corner: corner,
        // The game's own colours for a screen text cover, like the game wrote it.
        gameColours: cover.background !== null && cover.textColor !== null});
    }
    return result;
  }

  function drawCover(container, doc, item) {
    var cover = item.cover, style = item.style, b = item.bounds;
    var box = doc.createElement('div'), text = doc.createElement('div');
    box.className = 'cover'; text.className = 'coverText';
    box.style.left = b.x + 'px'; box.style.top = b.y + 'px';
    box.style.width = b.width + 'px'; box.style.height = b.height + 'px';
    // Always fully opaque: the English line underneath must not show through.
    box.style.backgroundColor = style.plain ? 'transparent' : rgbaOf(cover.background !== null ? cover.background : style.backgroundColor, 1);
    box.style.borderRadius = style.plain ? '0' : item.corner + 'px';
    box.style.justifyContent = item.wrapped ? 'flex-start' : 'center';
    text.dir = style.rtl ? 'rtl' : 'ltr';
    if (item.wrapped) box.dir = text.dir;
    text.style.textAlign = item.wrapped ? (style.rtl ? 'right' : 'left') : 'center';
    var textColor = cover.textColor !== null ? cover.textColor : style.textColor;
    text.style.color = rgbaOf(textColor, ((textColor >>> 24) & 255) / 255);
    text.style.fontFamily = style.family;
    text.style.fontWeight = style.bold ? 'bold' : 'normal';
    text.style.fontSize = item.size + 'px';
    text.style.lineHeight = LINE_HEIGHT;
    text.style.padding = item.padY + 'px ' + item.padX + 'px';
    text.style.textShadow = item.gameColours ? 'none' : '1px 1px 3px #000';
    // The measured lines are drawn as measured, one per row.
    var content = {text: cover.text, icons: cover.icons, spans: cover.spans, glyphs: cover.glyphs};
    var lines = item.layout.lines;
    for (var l = 0; l < lines.length; l++) {
      if (l > 0) text.appendChild(doc.createElement('br'));
      appendRuns(text, doc, content, lines[l].start, lines[l].end, item.size * ICON_HEIGHT_RATIO);
    }
    box.appendChild(text); container.appendChild(box);
  }

  // Cover mode is on only when the phone sent `covers` (even empty): then an
  // area flagged `coverEnglish` is drawn over the English it read instead of
  // in its fixed box. Without `covers` (older phones) every area keeps its box.
  function coverAreasOf(packet, p) {
    var areas = {};
    if (!Array.isArray(packet.covers) || !Array.isArray(p.subtitleStyles)) return areas;
    for (var i = 0; i < p.subtitleStyles.length; i++) {
      var style = p.subtitleStyles[i];
      if (style && typeof style === 'object' && style.coverEnglish === true) areas[i] = true;
    }
    return areas;
  }

  // options: {width: screen width px (default 16:9 of height), widthOf: text measurer}.
  function render(container, packet, height, doc, options) {
    while (container.firstChild) container.removeChild(container.firstChild);
    if (!packet || packet.type === 'clear' && !(Array.isArray(packet.covers) && packet.covers.length)) return;
    var p = packet.presentation || {};
    if (p.enabled === false) return;
    var opts = options || {};
    var screenWidth = Math.max(1, Math.round(opts.width || height * 16 / 9));
    var screenHeight = Math.max(1, Math.round(height));
    var texts = Array.isArray(packet.texts) ? packet.texts : [packet.text || ''];
    var regions = Array.isArray(p.subtitleRegions) ? p.subtitleRegions : [{left:.1,top:.78,width:.8,height:.22}];
    var coverAreas = coverAreasOf(packet, p);
    for (var i = 0; i < Math.min(regions.length, 12); i++) {
      if (coverAreas[i] || typeof texts[i] !== 'string' || !texts[i]) continue;
      var r = regions[i] || {}, region = doc.createElement('div'), text = doc.createElement('div');
      var left = number(r.left, .1, 0, .98), top = number(r.top, .78, 0, .98);
      region.className = 'region'; text.className = 'text';
      region.style.left = (left * 100) + '%'; region.style.top = (top * 100) + '%';
      region.style.width = (number(r.width, .8, .02, 1 - left) * 100) + '%';
      region.style.height = (number(r.height, .22, .02, 1 - top) * 100) + '%';
      var style = mergedStyle(p, i);
      var rtl = style.textDirection === 'rtl';
      region.style.justifyContent = style.centered === false ? (rtl ? 'flex-end' : 'flex-start') : 'center';
      text.dir = rtl ? 'rtl' : 'ltr';
      text.style.textAlign = style.centered === false ? (rtl ? 'right' : 'left') : 'center';
      text.style.color = color(style.textColor, 1);
      text.style.backgroundColor = color(style.backgroundColor || 0, style.backgroundOpacity);
      var fontPx = number(style.fontSize, 22, 4, 64) * height / 540;
      text.style.fontSize = fontPx + 'px';
      text.style.fontWeight = style.bold ? 'bold' : 'normal';
      if (style.useGameFont !== false && /^[a-f0-9]{64}$/.test(style.fontSha256) && loadedFonts[style.fontSha256]) {
        text.style.fontFamily = 'GameFont_' + style.fontSha256;
      }
      if (style.backgroundFitToText === false) text.style.width = '100%';
      var value = texts[i].slice(0, 12000); // Treat subtitles as text, never markup.
      var rich = richFor(Array.isArray(packet.rich) ? packet.rich[i] : null, value);
      if (!rich) text.textContent = value;
      else appendRuns(text, doc, rich, 0, rich.text.length, fontPx * ICON_HEIGHT_RATIO);
      region.appendChild(text); container.appendChild(region);
    }
    var covers = Array.isArray(packet.covers) ? parseCovers(packet.covers) : [];
    if (!covers.length) return;
    var widthOf = opts.widthOf || canvasWidth(doc);
    var items = layoutCovers(covers, p, screenWidth, screenHeight, widthOf);
    // Areas come first so cover boxes are always drawn above them.
    for (var c = 0; c < items.length; c++) drawCover(container, doc, items[c]);
  }

  function showHdmi(tizen, source, success, failure) {
    if (!tizen || !tizen.tvwindow || !source || source.type !== 'HDMI') { failure(new Error('HDMI unsupported')); return; }
    try {
      tizen.tvwindow.setSource(source, function () {
        try { tizen.tvwindow.show(success, failure, ['0%', '0%', '100%', '100%'], 'MAIN', 'BEHIND'); }
        catch (error) { failure(error); }
      }, failure, 'MAIN');
    } catch (error) { failure(error); }
  }

  // Keeps the TV's screensaver off while subtitles are on (gameplay needs no
  // remote, so the TV would think it is idle). Samsung AppCommon API, no
  // privilege needed; older TVs without it just keep their screensaver.
  function setScreenSaver(webapis, enabled) {
    try {
      var common = webapis.appcommon;
      var states = common.AppCommonScreenSaverState || {SCREEN_SAVER_OFF: 0, SCREEN_SAVER_ON: 1};
      common.setScreenSaver(enabled ? states.SCREEN_SAVER_ON : states.SCREEN_SAVER_OFF, function () {}, function () {});
      return true;
    } catch (_) { return false; }
  }

  return {privateIp:privateIp, endpoint:endpoint, render:render, showHdmi:showHdmi, receiveFont:receiveFont,
    setScreenSaver:setScreenSaver, parseCovers:parseCovers, layoutCovers:layoutCovers, layoutText:layoutText,
    coverBounds:coverBounds, fitBounds:fitBounds, coverMaxWidth:coverMaxWidth, fitTextSize:fitTextSize,
    fitWrappedTextSize:fitWrappedTextSize, speakerColorSpans:speakerColorSpans, resetCoverFont:resetCoverFont,
    glyphSvg:glyphSvg,
    protocol:PROTOCOL, features:FEATURES.slice(), LINE_HEIGHT:LINE_HEIGHT};
}));
