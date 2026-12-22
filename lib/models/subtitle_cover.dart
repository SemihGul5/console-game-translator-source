import 'dart:collection';
import 'dart:convert';

import 'package:flutter/foundation.dart';

import 'subtitle_settings.dart';

/// Stands in a translation where a controller button icon is drawn.
const String buttonIconPlaceholder = '￼';

final LinkedHashMap<String, Uint8List> _iconBytes =
    LinkedHashMap<String, Uint8List>();

/// The PNG bytes of a button icon sent as base64. The same icon always gets
/// the same bytes object, so its image is decoded once and never flickers.
Uint8List? buttonIconBytes(String base64Png) {
  final cached = _iconBytes.remove(base64Png);
  if (cached != null) {
    _iconBytes[base64Png] = cached;
    return cached;
  }
  try {
    final bytes = base64Decode(base64Png);
    _iconBytes[base64Png] = bytes;
    while (_iconBytes.length > 32) {
      _iconBytes.remove(_iconBytes.keys.first);
    }
    return bytes;
  } on FormatException {
    return null;
  }
}

List<String> _iconList(Object? value) => value is List
    ? value.whereType<String>().where((icon) => icon.isNotEmpty).toList()
    : const <String>[];

/// The controller buttons the shared code recognised, drawn sharp instead of
/// the icon's picture.
const buttonGlyphs = {
  'cross',
  'circle',
  'triangle',
  'square',
  'dpad',
  'dpad_up',
  'dpad_down',
  'dpad_left',
  'dpad_right',
};

/// Each icon's recognised button ([buttonGlyphs]) or null (its picture is
/// drawn), one per icon; empty when the event names none.
List<String?> _glyphList(Object? value, int icons) {
  if (value is! List || icons == 0) return const <String?>[];
  final glyphs = [
    for (var i = 0; i < icons; i++)
      i < value.length && value[i] is String && buttonGlyphs.contains(value[i])
          ? value[i] as String
          : null,
  ];
  return glyphs.any((glyph) => glyph != null)
      ? List<String?>.unmodifiable(glyphs)
      : const <String?>[];
}

/// A speaker's name in a translation ("Lucia:"), painted in the colour the
/// game shows it in. [start] and [end] are UTF-16 offsets into the text,
/// [color] is 0xRRGGBB.
@immutable
class SpeakerColorSpan {
  const SpeakerColorSpan({
    required this.start,
    required this.end,
    required this.color,
  });

  final int start;
  final int end;
  final int color;

  Map<String, Object> toMap() => {'start': start, 'end': end, 'color': color};

  @override
  bool operator ==(Object other) =>
      other is SpeakerColorSpan &&
      other.start == start &&
      other.end == end &&
      other.color == color;

  @override
  int get hashCode => Object.hash(start, end, color);
}

/// The spans of [value] that fit inside a text of [length] characters, in
/// order and not overlapping; anything else is dropped.
List<SpeakerColorSpan> speakerColorSpans(Object? value, int length) {
  if (value is! List) return const <SpeakerColorSpan>[];
  final spans = <SpeakerColorSpan>[];
  for (final raw in value) {
    if (raw is! Map) continue;
    final start = raw['start'];
    final end = raw['end'];
    final color = raw['color'];
    if (start is! num || end is! num || color is! num) continue;
    final from = start.toInt();
    final to = end.toInt();
    if (from < 0 || to <= from || to > length) continue;
    if (spans.isNotEmpty && from < spans.last.end) continue;
    spans.add(
      SpeakerColorSpan(start: from, end: to, color: color.toInt() & 0xFFFFFF),
    );
    if (spans.length >= 8) break;
  }
  return List<SpeakerColorSpan>.unmodifiable(spans);
}

/// A translation drawn with more than plain text: controller button icons cut
/// from the game picture ([text] holds [buttonIconPlaceholder] where each icon
/// of [icons] goes) and speaker names in their game colour.
@immutable
class SubtitleRichText {
  const SubtitleRichText({
    required this.text,
    required this.icons,
    this.iconGlyphs = const <String?>[],
    this.speakerColors = const <SpeakerColorSpan>[],
  });

  final String text;
  final List<String> icons;

  /// The button each of [icons] is, when recognised (drawn sharp).
  final List<String?> iconGlyphs;
  final List<SpeakerColorSpan> speakerColors;

  static SubtitleRichText? fromEvent(Map event) {
    final richText = event['richText'];
    final icons = _iconList(event['icons']);
    if (richText is String &&
        icons.isNotEmpty &&
        richText.contains(buttonIconPlaceholder)) {
      return SubtitleRichText(
        text: richText,
        icons: icons,
        iconGlyphs: _glyphList(event['iconGlyphs'], icons.length),
        speakerColors: speakerColorSpans(
          event['richSpeakerColors'],
          richText.length,
        ),
      );
    }
    final text = event['text'];
    if (text is! String) return null;
    final colors = speakerColorSpans(event['speakerColors'], text.length);
    if (colors.isEmpty) return null;
    return SubtitleRichText(
      text: text,
      icons: const <String>[],
      speakerColors: colors,
    );
  }

  Map<String, Object> toMap() => {
    'text': text,
    'icons': icons,
    if (iconGlyphs.isNotEmpty) 'iconGlyphs': iconGlyphs,
    if (speakerColors.isNotEmpty)
      'speakerColors': [for (final span in speakerColors) span.toMap()],
  };
}

/// One translation drawn directly over the English subtitle line it came from.
///
/// Coordinates are fractions of the video frame, like the OCR areas. The native
/// side keeps [id] stable while the same line stays on screen, so widgets and
/// TV windows can be reused instead of being rebuilt on every frame.
@immutable
class SubtitleCover {
  const SubtitleCover({
    required this.id,
    required this.text,
    required this.rect,
    required this.lineHeight,
    this.icons = const <String>[],
    this.iconGlyphs = const <String?>[],
    this.area = 0,
    this.fit = false,
    this.speakerColors = const <SpeakerColorSpan>[],
    this.background,
    this.textColor,
  });

  final int id;
  final String text;
  final NormalizedRect rect;
  final double lineHeight;

  /// Button icons (base64 PNG) drawn where [text] holds the placeholder.
  final List<String> icons;

  /// The button each of [icons] is, when recognised (drawn sharp).
  final List<String?> iconGlyphs;

  /// The OCR area it came from; that area's subtitle look is used.
  final int area;

  /// One label of a button-prompt row ("SELECT", "BACK"): drawn at the English
  /// label's size so the game's buttons beside it stay visible.
  final bool fit;

  /// Speaker names in [text] painted in their game colour.
  final List<SpeakerColorSpan> speakerColors;

  /// The game's own colours (ARGB) of a screen text cover: the panel behind
  /// the English and its letters. Null: the area's look is used.
  final int? background;
  final int? textColor;

  static SubtitleCover? tryParse(Object? value) {
    if (value is! Map) return null;
    final id = value['id'];
    final text = value['text'];
    if (id is! num || text is! String || text.trim().isEmpty) return null;
    double? read(String key) {
      final raw = value[key];
      return raw is num && raw.isFinite ? raw.toDouble() : null;
    }

    final left = read('left');
    final top = read('top');
    final width = read('width');
    final height = read('height');
    if (left == null || top == null || width == null || height == null) {
      return null;
    }
    if (width <= 0 || height <= 0) return null;
    final clampedLeft = left.clamp(0.0, 1.0).toDouble();
    final clampedTop = top.clamp(0.0, 1.0).toDouble();
    return SubtitleCover(
      id: id.toInt(),
      text: text,
      rect: NormalizedRect(
        left: clampedLeft,
        top: clampedTop,
        width: width.clamp(0.0, 1.0 - clampedLeft).toDouble(),
        height: height.clamp(0.0, 1.0 - clampedTop).toDouble(),
      ),
      lineHeight: (read('lineHeight') ?? height).clamp(0.005, 0.5).toDouble(),
      icons: _iconList(value['icons']),
      iconGlyphs: _glyphList(
        value['iconGlyphs'],
        _iconList(value['icons']).length,
      ),
      area: value['area'] is num
          ? (value['area'] as num).toInt().clamp(0, 12).toInt()
          : 0,
      fit: value['fit'] == true,
      speakerColors: speakerColorSpans(value['speakerColors'], text.length),
      background: value['background'] is int ? value['background'] as int : null,
      textColor: value['textColor'] is int ? value['textColor'] as int : null,
    );
  }

  Map<String, Object> toMap() => {
    'id': id,
    'text': text,
    ...rect.toMap(),
    'lineHeight': lineHeight,
    if (icons.isNotEmpty) 'icons': icons,
    if (iconGlyphs.isNotEmpty) 'iconGlyphs': iconGlyphs,
    'area': area,
    if (fit) 'fit': true,
    if (speakerColors.isNotEmpty)
      'speakerColors': [for (final span in speakerColors) span.toMap()],
    'background': ?background,
    'textColor': ?textColor,
  };
}
