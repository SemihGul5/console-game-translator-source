import 'package:flutter/material.dart';

import '../models/subtitle_cover.dart';
import '../models/subtitle_settings.dart';
import '../services/game_fonts.dart';
import 'button_glyph_icon.dart';

/// Shared by the live Remote Play overlay and its font rendering tests.
class GameSubtitleText extends StatelessWidget {
  const GameSubtitleText({
    super.key,
    required this.text,
    required this.settings,
    required this.fontSize,
    this.icons = const <String>[],
    this.iconGlyphs = const <String?>[],
    this.speakerColors = const <SpeakerColorSpan>[],
  });
  final String text;
  final SubtitleSettings settings;
  final double fontSize;

  /// Controller button icons (base64 PNG) drawn where [text] holds
  /// [buttonIconPlaceholder]. Without them the text is drawn as before.
  final List<String> icons;

  /// The button each of [icons] is, when recognised: drawn sharp
  /// ([ButtonGlyphIcon]) instead of the small picture cut from the game.
  final List<String?> iconGlyphs;

  /// Speaker names ("Lucia:") drawn in the colour the game shows them in.
  final List<SpeakerColorSpan> speakerColors;

  /// [text] as spans: the speaker names in their colour, the icons drawn in.
  List<InlineSpan> _spans(double fittedSize, bool withIcons) {
    final spans = <InlineSpan>[];
    var iconIndex = 0;
    void add(String part, Color? color) {
      final style = color == null ? null : TextStyle(color: color);
      if (!withIcons) {
        if (part.isNotEmpty) spans.add(TextSpan(text: part, style: style));
        return;
      }
      final pieces = part.split(buttonIconPlaceholder);
      for (var index = 0; index < pieces.length; index++) {
        if (pieces[index].isNotEmpty) {
          spans.add(TextSpan(text: pieces[index], style: style));
        }
        if (index == pieces.length - 1) break;
        final glyph = iconIndex < iconGlyphs.length
            ? iconGlyphs[iconIndex]
            : null;
        final bytes = glyph != null || iconIndex >= icons.length
            ? null
            : buttonIconBytes(icons[iconIndex]);
        iconIndex++;
        if (glyph != null) {
          spans.add(
            WidgetSpan(
              alignment: PlaceholderAlignment.middle,
              child: ButtonGlyphIcon(glyph: glyph, size: fittedSize * 1.15),
            ),
          );
          continue;
        }
        if (bytes == null) continue;
        spans.add(
          WidgetSpan(
            alignment: PlaceholderAlignment.middle,
            child: Image.memory(
              bytes,
              height: fittedSize * 1.15,
              gaplessPlayback: true,
              filterQuality: FilterQuality.medium,
            ),
          ),
        );
      }
    }

    var at = 0;
    for (final span in speakerColors) {
      if (span.start < at || span.end > text.length) continue;
      add(text.substring(at, span.start), null);
      add(text.substring(span.start, span.end), Color(0xFF000000 | span.color));
      at = span.end;
    }
    add(text.substring(at), null);
    return spans;
  }

  @override
  Widget build(BuildContext context) => ValueListenableBuilder<LoadedGameFont?>(
    valueListenable: GameFonts.active,
    builder: (context, font, _) => LayoutBuilder(
      builder: (context, constraints) {
        final style = TextStyle(
          fontFamily: settings.useGameFont ? font?.family : null,
          color: Color(settings.textColor),
          fontSize: fontSize,
          height: 1,
          fontWeight: settings.bold ? FontWeight.bold : FontWeight.normal,
          shadows: const [Shadow(color: Colors.black, blurRadius: 3)],
        );
        final direction = settings.subtitleTextDirection;
        final alignment = settings.centered
            ? TextAlign.center
            : (direction == TextDirection.rtl
                  ? TextAlign.right
                  : TextAlign.left);
        final scaler = MediaQuery.textScalerOf(context);
        var fittedSize = fontSize;
        if (text.isNotEmpty &&
            constraints.hasBoundedWidth &&
            constraints.hasBoundedHeight &&
            constraints.maxWidth > 0 &&
            constraints.maxHeight > 0) {
          final painter = TextPainter(
            textDirection: direction,
            textAlign: alignment,
            textScaler: scaler,
            textWidthBasis: TextWidthBasis.longestLine,
            textHeightBehavior: const TextHeightBehavior(
              applyHeightToFirstAscent: false,
              applyHeightToLastDescent: false,
            ),
          );
          bool fits(double size) {
            painter.text = TextSpan(
              // An icon takes about the room of two wide letters.
              text: text.replaceAll(buttonIconPlaceholder, 'MM'),
              style: DefaultTextStyle.of(
                context,
              ).style.merge(style.copyWith(fontSize: size)),
            );
            painter.layout(maxWidth: constraints.maxWidth);
            return painter.height <= constraints.maxHeight &&
                painter.width <= constraints.maxWidth;
          }

          if (!fits(fontSize)) {
            var low = 0.0;
            var high = fontSize;
            for (var step = 0; step < 10; step++) {
              final mid = (low + high) / 2;
              if (fits(mid)) {
                low = mid;
              } else {
                high = mid;
              }
            }
            fittedSize = low;
          }
          painter.dispose();
        }
        final fittedStyle = style.copyWith(fontSize: fittedSize);
        final withIcons =
            icons.isNotEmpty && text.contains(buttonIconPlaceholder);
        if (withIcons || speakerColors.isNotEmpty) {
          final spans = _spans(fittedSize, withIcons);
          return Text.rich(
            TextSpan(children: spans),
            textDirection: direction,
            textAlign: alignment,
            textScaler: scaler,
            textWidthBasis: TextWidthBasis.longestLine,
            textHeightBehavior: const TextHeightBehavior(
              applyHeightToFirstAscent: false,
              applyHeightToLastDescent: false,
            ),
            style: fittedStyle,
          );
        }
        return Text(
          text,
          textDirection: direction,
          textAlign: alignment,
          textScaler: scaler,
          textWidthBasis: TextWidthBasis.longestLine,
          textHeightBehavior: const TextHeightBehavior(
            applyHeightToFirstAscent: false,
            applyHeightToLastDescent: false,
          ),
          style: fittedStyle,
        );
      },
    ),
  );
}
