import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_cover.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/subtitle_presentation.dart';

void main() {
  test(
    'the GTA 6 phone note style is the 13th: faded, centred text without a box',
    () {
      const settings = SubtitleSettings(gtaPhone: true);
      final styles = subtitlePresentation(settings)['subtitleStyles'] as List;
      expect(styles, hasLength(gtaPhoneNoteArea + 1));
      final note = styles[gtaPhoneNoteArea] as Map;
      expect(note['coverPlain'], isTrue);
      expect(note['coverEnglish'], isTrue);
      expect(note['backgroundAlpha'], 0);
      expect(note['centered'], isTrue);
      expect(note['textColor'], gtaPhoneNoteText);
      // The bubbles keep their boxes.
      expect((styles[gtaPhoneIncomingArea] as Map)['coverPlain'], isNull);
      expect(isGtaPhoneArea(gtaPhoneNoteArea), isTrue);
      expect(gtaPhoneNotesMinTvVersion.code, 12);
    },
  );

  test('a screen text cover keeps the game\'s own colours on the way to the TV', () {
    final cover = SubtitleCover.tryParse({
      'id': 9000001,
      'text': 'Harita',
      'left': 0.1,
      'top': 0.1,
      'width': 0.1,
      'height': 0.03,
      'area': screenTextArea,
      'fit': true,
      'background': 0xFF102040,
      'textColor': 0xFFF0D020,
    })!;
    expect(cover.background, 0xFF102040);
    expect(cover.textColor, 0xFFF0D020);
    final sent = cover.toMap();
    expect(sent['background'], 0xFF102040);
    expect(sent['textColor'], 0xFFF0D020);
    // Without measured colours nothing extra is sent.
    final plain = SubtitleCover.tryParse({...sent}..remove('background')..remove('textColor'))!;
    expect(plain.toMap().containsKey('background'), isFalse);
  });
}
