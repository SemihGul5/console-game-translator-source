import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_cover.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/game_fonts.dart';
import 'package:gametranslate/services/subtitle_presentation.dart';
import 'package:gametranslate/services/subtitle_settings_store.dart';
import 'package:gametranslate/widgets/aurora_subtitle_box.dart';

void main() {
  test(
    'TV presentation uses the subtitle direction of new catalog targets',
    () {
      for (final (language, direction) in [
        ('ps', 'rtl'),
        ('dv', 'rtl'),
        ('mk', 'ltr'),
      ]) {
        final settings = SubtitleSettings(targetLanguageCode: language);
        expect(subtitlePresentation(settings)['textDirection'], direction);
      }
    },
  );

  test('legacy areas keep their saved appearance and OCR overrides', () {
    const bounds = SubtitleSettings();
    final settings = SubtitleSettings.fromMap({
      'subtitleRegions': [
        bounds.subtitleBounds.toMap(),
        bounds.subtitleBounds.toMap(),
      ],
      'ocrRegions': [bounds.ocrRegion.toMap(), bounds.ocrRegion.toMap()],
      'fontSize': 35,
      'bold': true,
      'ocrPreprocessingModes': [2, 9],
      'ocrDialogueFilters': [true, false],
      'sampleRateHz': 5,
      'ocrCaptureScale': 2,
    });
    final restored = SubtitleSettings.fromMap(settings.toMap());
    expect(restored.effectiveSubtitleStyles.map((s) => s.fontSize), [35, 35]);
    expect(restored.effectiveSubtitleStyles.every((s) => s.bold), isTrue);
    expect(restored.effectiveOcrPreprocessingModes, [2, 9]);
    expect(restored.effectiveOcrDialogueFilters, [true, false]);
    expect(restored.effectiveOcrSettings.map((s) => s.sampleRateHz), [5, 5]);
    expect(restored.effectiveOcrSettings.map((s) => s.ocrCaptureScale), [2, 2]);
  });

  test(
    'named profiles and TV payloads preserve each area including mixed fonts',
    () {
      final font = LoadedGameFont(sha256: 'f' * 64, bytes: Uint8List(12));
      GameFonts.active.value = font;
      addTearDown(() => GameFonts.active.value = null);
      const defaults = SubtitleSettings();
      final settings = SubtitleSettings(
        subtitleRegions: [defaults.subtitleBounds, defaults.subtitleBounds],
        subtitleStyles: const [
          SubtitleAppearance(
            fontSize: 36,
            useGameFont: false,
            bold: true,
            centered: false,
          ),
          SubtitleAppearance(
            fontSize: 18,
            textColor: 0xFFFFFF00,
            backgroundOpacity: 0.3,
          ),
        ],
        ocrRegions: [defaults.ocrRegion, defaults.ocrRegion],
        ocrRegionSettings: const [
          OcrRegionSettings(
            sampleRateHz: 2,
            holdSeconds: 5,
            ocrDialogueFilter: true,
          ),
          OcrRegionSettings(
            sampleRateHz: 15,
            ocrCaptureScale: 2,
            ocrPreprocessingMode: 9,
          ),
        ],
      );
      final restored = SubtitleProfile.fromMap(
        SubtitleProfile(name: 'Game', settings: settings).toMap(),
      ).settings;
      expect(
        restored.effectiveOcrSettings.map((s) => s.toMap()),
        settings.effectiveOcrSettings.map((s) => s.toMap()),
      );
      expect(
        restored.effectiveSubtitleStyles.map((s) => s.toMap()),
        settings.effectiveSubtitleStyles.map((s) => s.toMap()),
      );
      final presentation = subtitlePresentation(restored);
      // The user's two areas; the GTA 6 phone's bubble styles follow them.
      final styles = (presentation['subtitleStyles'] as List)
          .cast<Map>()
          .take(2)
          .toList();
      expect(styles.map((s) => s['fontSize']), [36, 18]);
      expect(styles.first.containsKey('fontSha256'), isFalse);
      expect(styles.last['fontSha256'], font.sha256);
      expect(subtitlePresentationUsesFont(presentation, font.sha256), isTrue);
    },
  );

  test('cover mode is on by default and can be turned off per OCR area', () {
    const bounds = SubtitleSettings();
    final base = SubtitleSettings.fromMap({
      'subtitleRegions': [
        bounds.subtitleBounds.toMap(),
        bounds.subtitleBounds.toMap(),
      ],
      'ocrRegions': [bounds.ocrRegion.toMap(), bounds.ocrRegion.toMap()],
    });
    // New installs and saved settings without the key start in cover mode.
    expect(const SubtitleSettings().coversEnglishSubtitle, isTrue);
    expect(base.coversEnglishSubtitle, isTrue);
    expect(base.coversEnglishFor(1), isTrue);
    // The user's two areas (the GTA 6 phone's styles follow them).
    final onStyles = (subtitlePresentation(base)['subtitleStyles'] as List)
        .take(2)
        .toList();
    expect((onStyles.first as Map)['coverEnglish'], isTrue);
    expect((onStyles.last as Map)['coverEnglish'], isTrue);

    // Turning OCR 1 off leaves OCR 2 drawing over its English.
    final firstOff = base.withOcrSettings(
      0,
      base.effectiveOcrSettings.first.copyWith(coverEnglishSubtitle: false),
    );
    final restored = SubtitleSettings.fromMap(firstOff.toMap());
    expect(restored.coversEnglishSubtitle, isFalse);
    expect(restored.coversEnglishFor(1), isTrue);
    expect(restored.coversAnyEnglish, isTrue);
    final mixed = (subtitlePresentation(restored)['subtitleStyles'] as List)
        .take(2)
        .toList();
    expect((mixed.first as Map).containsKey('coverEnglish'), isFalse);
    expect((mixed.last as Map)['coverEnglish'], isTrue);

    final allOff = restored.withOcrSettings(
      1,
      restored.effectiveOcrSettings[1].copyWith(coverEnglishSubtitle: false),
    );
    expect(allOff.coversAnyEnglish, isFalse);
    expect(allOff.coversEnglishFor(5), isFalse);
    final offStyles = (subtitlePresentation(allOff)['subtitleStyles'] as List)
        .take(2)
        .toList();
    expect(
      offStyles.every((style) => !(style as Map).containsKey('coverEnglish')),
      isTrue,
    );
  });

  test('an added area takes the game colours until switched off', () {
    const area = OcrRegionSettings();
    expect(OcrRegionSettings.fromMap(const {}).coverGameColours, isTrue);
    final off = area.copyWith(coverGameColours: false);
    expect(OcrRegionSettings.fromMap(off.toMap()).coverGameColours, isFalse);
    expect(off.copyWith(holdSeconds: 1).coverGameColours, isFalse);
    SubtitleSettings both(OcrRegionSettings settings) => SubtitleSettings(
      ocrRegions: const [defaultOcrRegion, defaultOcrRegion],
      ocrRegionSettings: [settings, settings],
    );
    // The subtitles (area 1) keep the player's own colours.
    expect(both(area).takesGameColours(0), isFalse);
    expect(both(area).takesGameColours(1), isTrue);
    expect(both(off).takesGameColours(1), isFalse);
    final beside = area.copyWith(coverEnglishSubtitle: false);
    expect(both(beside).takesGameColours(1), isFalse);
  });

  test('the default areas hold the texts GTA 6 shows there', () {
    // Measured on the iPad: a notification's first letters and the top line of
    // three speakers at once were cut (23 Dec 2026).
    final notices = defaultAddedOcrRegion(1);
    expect(notices.left, lessThan(0.78));
    // Right of the widest subtitle line, up to the screen's edge.
    expect(notices.left, greaterThan(0.77));
    expect(notices.left + notices.width, closeTo(1, 1e-9));
    expect(notices.top + notices.height, closeTo(1, 1e-9));
    expect(defaultOcrRegion.top, lessThan(0.775));
    expect(defaultOcrRegion.top + defaultOcrRegion.height, closeTo(1, 1e-9));
    expect(const SubtitleSettings().effectiveOcrRegions, [defaultOcrRegion]);
  });

  test('an area away from the subtitles is written at the English size', () {
    const box = NormalizedRect(left: 0.7, top: 0.7, width: 0.28, height: 0.2);
    const strip = NormalizedRect(left: 0.2, top: 0.8, width: 0.6, height: 0.15);
    SubtitleSettings withSecond(NormalizedRect second, {bool cover = true}) =>
        SubtitleSettings(
          ocrRegions: [defaultOcrRegion, second],
          ocrRegionSettings: [
            const OcrRegionSettings(),
            OcrRegionSettings(coverEnglishSubtitle: cover),
          ],
          subtitleRegions: const [strip, box],
          fontSize: 14,
        );
    double sent(SubtitleSettings settings, int index) =>
        ((subtitlePresentation(settings)['subtitleStyles'] as List)[index]
                as Map)['fontSize']
            as double;
    final hud = withSecond(box);
    expect(hud.takesEnglishSize(0), isFalse);
    expect(hud.takesEnglishSize(1), isTrue);
    // The size chosen earlier no longer caps it, and stays saved.
    expect(sent(hud, 0), 14);
    expect(sent(hud, 1), SubtitleSettings.englishSizeCap);
    expect(hud.settingsForSubtitle(1).fontSize, 14);
    // A second subtitle strip, or a box of its own, keeps the chosen size.
    expect(withSecond(strip).takesEnglishSize(1), isFalse);
    expect(sent(withSecond(strip), 1), 14);
    expect(withSecond(box, cover: false).takesEnglishSize(1), isFalse);
    expect(sent(withSecond(box, cover: false), 1), 14);
  });

  test('prompt label covers keep their area and size flag', () {
    final cover = SubtitleCover.tryParse({
      'id': 1000001,
      'text': 'GERİ',
      'left': 0.7,
      'top': 0.9,
      'width': 0.04,
      'height': 0.03,
      'area': 1,
      'fit': true,
    })!;
    expect(cover.area, 1);
    expect(cover.fit, isTrue);
    expect(cover.toMap()['area'], 1);
    expect(cover.toMap()['fit'], isTrue);
    final plain = SubtitleCover.tryParse({
      'id': 2,
      'text': 'Selam',
      'left': 0.2,
      'top': 0.7,
      'width': 0.3,
      'height': 0.04,
    })!;
    expect(plain.area, 0);
    expect(plain.fit, isFalse);
    expect(plain.toMap().containsKey('fit'), isFalse);
  });

  test('new installs start with a fully opaque subtitle background', () {
    const settings = SubtitleSettings();
    expect(settings.backgroundOpacity, 1);
    expect(settings.effectiveBackgroundColor >>> 24, 0xFF);
    expect(SubtitleSettings.fromMap(<String, Object>{}).backgroundOpacity, 1);
  });

  test('cover items parse native events and reject broken ones', () {
    final cover = SubtitleCover.tryParse({
      'id': 3,
      'text': 'Merhaba',
      'left': 0.3,
      'top': 0.8,
      'width': 0.4,
      'height': 0.05,
      'lineHeight': 0.025,
    });
    expect(cover, isNotNull);
    expect(cover!.toMap(), {
      'id': 3,
      'text': 'Merhaba',
      'left': 0.3,
      'top': 0.8,
      'width': 0.4,
      'height': 0.05,
      'lineHeight': 0.025,
      'area': 0,
    });
    expect(SubtitleCover.tryParse({'id': 1, 'text': ' '}), isNull);
    expect(
      SubtitleCover.tryParse({
        'id': 1,
        'text': 'a',
        'left': 0.1,
        'top': 0.1,
        'width': 0,
        'height': 0.1,
      }),
      isNull,
    );
  });

  test('button icons travel with the translation and its covers', () {
    final rich = SubtitleRichText.fromEvent({
      'richText': 'Ayarlamak için $buttonIconPlaceholder tutun.',
      'icons': ['cG5n'],
    });
    expect(rich, isNotNull);
    expect(rich!.toMap(), {
      'text': 'Ayarlamak için $buttonIconPlaceholder tutun.',
      'icons': ['cG5n'],
    });
    expect(SubtitleRichText.fromEvent({'richText': 'Düz metin', 'icons': ['cG5n']}), isNull);
    expect(SubtitleRichText.fromEvent({'text': 'Düz metin'}), isNull);
    expect(buttonIconBytes('cG5n'), same(buttonIconBytes('cG5n')));

    final cover = SubtitleCover.tryParse({
      'id': 1,
      'text': 'Aç $buttonIconPlaceholder',
      'left': 0.2,
      'top': 0.7,
      'width': 0.3,
      'height': 0.04,
      'icons': ['cG5n'],
    })!;
    expect(cover.icons, ['cG5n']);
    expect(cover.toMap()['icons'], ['cG5n']);
  });

  test('a following subtitle area stays on its OCR area until detached', () {
    const second = NormalizedRect(left: 0.6, top: 0.1, width: 0.3, height: 0.1);
    const moved = NormalizedRect(left: 0.5, top: 0.4, width: 0.3, height: 0.1);
    const base = SubtitleSettings();
    final settings = base.copyWith(
      ocrRegions: [base.ocrRegion, second],
      ocrRegionSettings: [
        const OcrRegionSettings(),
        const OcrRegionSettings(subtitleFollowsOcr: true),
      ],
      subtitleRegions: [base.subtitleBounds, base.subtitleBounds],
    );
    // Lined up with its OCR area.
    final followed = settings.withFollowingSubtitles();
    expect(followed.effectiveSubtitleRegions[1].toMap(), second.toMap());
    expect(followed.effectiveSubtitleRegions[0].toMap(), base.subtitleBounds.toMap());
    // Moving the OCR area moves the subtitle area too.
    final movedOcr = followed.copyWith(ocrRegions: [base.ocrRegion, moved]).withFollowingSubtitles();
    expect(movedOcr.effectiveSubtitleRegions[1].toMap(), moved.toMap());
    // Once detached, the subtitle area keeps its own place.
    final detached = movedOcr.withSubtitleFollowing({1: false});
    final ownPlace = detached.copyWith(ocrRegions: [base.ocrRegion, second]).withFollowingSubtitles();
    expect(ownPlace.effectiveSubtitleRegions[1].toMap(), moved.toMap());
    // The setting is saved.
    final restored = SubtitleSettings.fromMap(followed.toMap());
    expect(restored.effectiveOcrSettings.map((s) => s.subtitleFollowsOcr), [false, true]);
  });

  test('speaker names keep their game colour on text and covers', () {
    final rich = SubtitleRichText.fromEvent({
      'text': 'Lucia: Evet.',
      'speakerColors': [
        {'start': 0, 'end': 6, 'color': 0xF078B4},
        // Overlapping or past the end: dropped.
        {'start': 3, 'end': 8, 'color': 0x38D0C8},
        {'start': 7, 'end': 40, 'color': 0x38D0C8},
      ],
    });
    expect(rich, isNotNull);
    expect(rich!.text, 'Lucia: Evet.');
    expect(rich.icons, isEmpty);
    expect(rich.toMap()['speakerColors'], [
      {'start': 0, 'end': 6, 'color': 0xF078B4},
    ]);
    final cover = SubtitleCover.tryParse({
      'id': 1,
      'text': 'Jason: Tamam.',
      'left': 0.2,
      'top': 0.8,
      'width': 0.5,
      'height': 0.05,
      'speakerColors': [
        {'start': 0, 'end': 6, 'color': 0x38D0C8},
      ],
    });
    expect(cover!.speakerColors.single.color, 0x38D0C8);
    expect(cover.toMap()['speakerColors'], [
      {'start': 0, 'end': 6, 'color': 0x38D0C8},
    ]);
  });

  test('speaker colours are off until the user turns them on, and are saved', () {
    const defaults = SubtitleSettings();
    expect(defaults.speakerColors, isFalse);
    expect(defaults.speakerFixedColor, 0);
    expect(SubtitleSettings.fromMap(const {}).speakerColors, isFalse);
    final chosen = defaults.copyWith(
      speakerColors: true,
      speakerFixedColor: 0xFFFFEB3B,
    );
    final restored = SubtitleSettings.fromMap(chosen.toMap());
    expect(restored.speakerColors, isTrue);
    expect(restored.speakerFixedColor, 0xFFFFEB3B);
    // A subtitle area's own look leaves the choice as it is.
    final styled = restored.withSubtitleStyle(0, restored.copyWith(fontSize: 30));
    expect(styled.speakerColors, isTrue);
    expect(styled.speakerFixedColor, 0xFFFFEB3B);
  });
  test('speaker names are shown until the user hides them, and are saved', () {
    expect(const SubtitleSettings().speakerNames, isTrue);
    // Settings saved before the switch existed keep the names.
    expect(SubtitleSettings.fromMap(const {}).speakerNames, isTrue);
    final hidden = const SubtitleSettings().copyWith(speakerNames: false);
    final restored = SubtitleSettings.fromMap(hidden.toMap());
    expect(restored.speakerNames, isFalse);
    final styled = restored.withSubtitleStyle(0, restored.copyWith(fontSize: 30));
    expect(styled.speakerNames, isFalse);
  });
  test('Dublaj mode is subtitles by default, is saved, and the old voice switch moves', () {
    const defaults = SubtitleSettings();
    // Not chosen yet: subtitles, or subtitles + dubbing once the pack is on the phone.
    expect(defaults.dubbingMode, isNull);
    expect(SubtitleSettings.fromMap(const {}).dubbingMode, isNull);
    expect(defaults.effectiveDubbingMode(packReady: false), DubbingMode.subtitle);
    expect(
      defaults.effectiveDubbingMode(packReady: true),
      DubbingMode.subtitleAndDub,
    );
    // A choice is kept, pack or not.
    expect(
      defaults
          .copyWith(dubbingMode: DubbingMode.subtitle)
          .effectiveDubbingMode(packReady: true),
      DubbingMode.subtitle,
    );
    // Tests run as debug builds, where Dublaj is offered.
    expect(turkishVoiceAvailable, isTrue);
    for (final mode in DubbingMode.values) {
      // The native side gives back the mode it saved (setVoicePack).
      final restored = SubtitleSettings.fromMap({'dubbingMode': mode.id});
      expect(restored.dubbingMode, mode);
      expect(restored.copyWith(fontSize: 30).dubbingMode, mode);
      // Saving other settings never carries a mode: an older copy cannot put
      // back a mode chosen since.
      expect(
        defaults.copyWith(dubbingMode: mode).toMap().containsKey('dubbingMode'),
        isFalse,
      );
    }
    // The old "Türkçe seslendirme" switch, when it was on, becomes subtitles + dubbing.
    expect(
      SubtitleSettings.fromMap(const {'turkishVoice': true}).dubbingMode,
      DubbingMode.subtitleAndDub,
    );
    expect(
      SubtitleSettings.fromMap(const {'turkishVoice': false}).dubbingMode,
      isNull,
    );
    // A saved choice wins over the old switch; an unknown id is subtitles.
    expect(
      SubtitleSettings.fromMap(const {
        'turkishVoice': true,
        'dubbingMode': 'dub',
      }).dubbingMode,
      DubbingMode.dub,
    );
    expect(
      SubtitleSettings.fromMap(const {'dubbingMode': 'tts'}).dubbingMode,
      isNull,
    );
    expect(defaults.toMap().containsKey('turkishVoice'), isFalse);
  });
  test('the box style is saved and sent to the TV', () {
    const settings = SubtitleSettings();
    for (final style in SubtitleBackgroundStyle.values) {
      final chosen = settings.copyWith(backgroundStyle: style);
      expect(SubtitleSettings.fromMap(chosen.toMap()).backgroundStyle, style);
      final sent = subtitlePresentation(chosen);
      expect(
        sent['backgroundStyle'],
        style == SubtitleBackgroundStyle.flat ? isNull : style.name,
      );
      // TV app 1.0.10 only knows the glossy one.
      expect(
        sent['backgroundGlass'],
        style == SubtitleBackgroundStyle.glass ? isTrue : isNull,
      );
    }
    // Saved by app 1.3, before there was a third style.
    expect(
      SubtitleSettings.fromMap(const {'backgroundGlass': true}).backgroundStyle,
      SubtitleBackgroundStyle.glass,
    );
  });
  test('no transparency is an opaque box and every step shows', () {
    for (final tint in [coverBoxTint, subtitleBoxTint]) {
      expect(tint(1), closeTo(1, 1e-9));
      for (var step = 1; step <= 20; step++) {
        expect(tint(step / 20), greaterThan(tint((step - 1) / 20)));
      }
    }
    // The translation can still be read over the English.
    expect(coverBoxTint(0), closeTo(0.6, 1e-9));
  });
  test('frosted glass is off by default and saved; the voiced-line box is gone', () {
    const defaults = SubtitleSettings();
    expect(defaults.backgroundStyle, SubtitleBackgroundStyle.flat);
    expect(defaults.coverVoicedLines, isFalse);
    final chosen = defaults.copyWith(
      backgroundStyle: SubtitleBackgroundStyle.glass,
      coverVoicedLines: true,
    );
    final restored = SubtitleSettings.fromMap(chosen.toMap());
    expect(restored.backgroundStyle, SubtitleBackgroundStyle.glass);
    // "Seslendirilen satırları boş kutuyla kapat" was removed: a saved choice is ignored.
    expect(restored.coverVoicedLines, isFalse);
    expect(
      restored.copyWith(fontSize: 30).backgroundStyle,
      SubtitleBackgroundStyle.glass,
    );
    expect(SubtitleSettings.fromMap(const {}).coverVoicedLines, isFalse);
  });
  test('dubbing voice on the TV is on by default and its volume is kept in range', () {
    const defaults = SubtitleSettings();
    expect(defaults.dubbingAudioOnTv, isTrue);
    expect(defaults.dubbingVolume, SubtitleSettings.defaultDubbingVolume);
    final chosen = defaults.copyWith(dubbingAudioOnTv: false, dubbingVolume: 0.35);
    final restored = SubtitleSettings.fromMap(chosen.toMap());
    expect(restored.dubbingAudioOnTv, isFalse);
    expect(restored.dubbingVolume, 0.35);
    // Up to twice the recording's loudness; more is cut back.
    expect(SubtitleSettings.fromMap(const {'dubbingVolume': 1.6}).dubbingVolume, 1.6);
    expect(SubtitleSettings.fromMap(const {'dubbingVolume': 4}).dubbingVolume, 2);
    expect(SubtitleSettings.fromMap(const {}).dubbingVolume, 1);
  });
  test('the GTA 6 phone follows the download until the user chooses', () {
    const fresh = SubtitleSettings();
    expect(fresh.gtaPhoneShown(gta6Downloaded: false), isFalse);
    expect(fresh.gtaPhoneShown(gta6Downloaded: true), isTrue);
    // The phone app reads it only with GTA 6 selected: on unless chosen off.
    expect(SubtitleSettings.fromMap(const {'gtaPhone': false}).gtaPhone, isTrue);
    final off = SubtitleSettings.fromMap(
      fresh.copyWith(gtaPhone: false, gtaPhoneChosen: true).toMap(),
    );
    expect(off.gtaPhone, isFalse);
    expect(off.gtaPhoneShown(gta6Downloaded: true), isFalse);
    final on = SubtitleSettings.fromMap(
      fresh.copyWith(gtaPhone: true, gtaPhoneChosen: true).toMap(),
    );
    expect(on.gtaPhoneShown(gta6Downloaded: false), isTrue);
  });
}

