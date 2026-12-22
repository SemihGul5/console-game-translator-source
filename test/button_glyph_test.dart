import 'package:gametranslate/models/subtitle_cover.dart';
import 'package:gametranslate/widgets/button_glyph_icon.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('a cover carries the recognised button of each icon', () {
    final cover = SubtitleCover.tryParse({
      'id': 1,
      'text': 'Telefonunuzu kullanmak için $buttonIconPlaceholder basın',
      'left': 0.4,
      'top': 0.9,
      'width': 0.2,
      'height': 0.03,
      'icons': ['iVBORw0KGgo=', 'iVBORw0KGgo='],
      'iconGlyphs': ['dpad_up', 'bogus'],
    })!;
    expect(cover.iconGlyphs, ['dpad_up', null]);
    expect(cover.toMap()['iconGlyphs'], ['dpad_up', null]);
    // An older phone app sends no glyphs: the pictures are drawn.
    final old = SubtitleCover.tryParse({
      'id': 2,
      'text': 'Tut $buttonIconPlaceholder',
      'left': 0.1,
      'top': 0.1,
      'width': 0.2,
      'height': 0.03,
      'icons': ['iVBORw0KGgo='],
    })!;
    expect(old.iconGlyphs, isEmpty);
    expect(old.toMap().containsKey('iconGlyphs'), isFalse);
  });

  test('rich text carries the recognised buttons too', () {
    final rich = SubtitleRichText.fromEvent({
      'text': 'Bas',
      'richText': 'Bas $buttonIconPlaceholder',
      'icons': ['iVBORw0KGgo='],
      'iconGlyphs': ['cross'],
    })!;
    expect(rich.iconGlyphs, ['cross']);
  });

  testWidgets('each face button is drawn at the given size', (tester) async {
    for (final glyph in buttonGlyphs) {
      await tester.pumpWidget(
        Center(child: ButtonGlyphIcon(glyph: glyph, size: 40)),
      );
      expect(tester.getSize(find.byType(ButtonGlyphIcon)), const Size(40, 40));
      expect(tester.takeException(), isNull);
    }
  });
}
