import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_cover.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/widgets/button_glyph_icon.dart';
import 'package:gametranslate/widgets/game_subtitle_text.dart';

const _icon = buttonIconPlaceholder;

Future<List<String>> _readingOrder(
  WidgetTester tester, {
  required String language,
  required String text,
  required double width,
}) async {
  await tester.pumpWidget(
    MaterialApp(
      home: Center(
        child: SizedBox(
          width: width,
          height: 300,
          child: GameSubtitleText(
            text: text,
            settings: SubtitleSettings(targetLanguageCode: language),
            fontSize: 28,
            icons: const ['', '', ''],
            iconGlyphs: const ['cross', 'square', 'triangle'],
          ),
        ),
      ),
    ),
  );
  final rightToLeft = language == 'ar';
  final placed = [
    for (final element in find.byType(ButtonGlyphIcon).evaluate())
      (
        (element.widget as ButtonGlyphIcon).glyph,
        tester.getCenter(find.byWidget(element.widget)),
      ),
  ];
  placed.sort((a, b) {
    if ((a.$2.dy - b.$2.dy).abs() > 10) return a.$2.dy.compareTo(b.$2.dy);
    return rightToLeft
        ? b.$2.dx.compareTo(a.$2.dx)
        : a.$2.dx.compareTo(b.$2.dx);
  });
  return [for (final (glyph, _) in placed) glyph.toString()];
}

void main() {
  const arabic = 'ابجد $_icon ثم اضغط $_icon للصعود $_icon دهو';
  const turkish = 'Basılı tut $_icon sonra bas $_icon ve tırman $_icon hemen';

  // One line, two icons on a line, and one icon on each line.
  for (final width in [900.0, 560.0, 330.0]) {
    testWidgets('Arabic buttons keep their order at $width', (tester) async {
      expect(
        await _readingOrder(tester, language: 'ar', text: arabic, width: width),
        ['cross', 'square', 'triangle'],
      );
    });

    testWidgets('Turkish buttons keep their order at $width', (tester) async {
      expect(
        await _readingOrder(
          tester,
          language: 'tr',
          text: turkish,
          width: width,
        ),
        ['cross', 'square', 'triangle'],
      );
    });
  }
}
