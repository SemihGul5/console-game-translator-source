import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/game_ocr_areas.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/subtitle_settings_hub.dart';

/// As the phone's storage gives them back.
SubtitleSettings _stored(SubtitleSettings settings) =>
    SubtitleSettings.fromMap(settings.toMap());

/// Reading a rect back limits its width to the frame, a rounding error away.
Map<String, double> _rounded(NormalizedRect rect) => {
  for (final side in rect.toMap().entries)
    side.key: (side.value * 10000).round() / 10000,
};

List<Map<String, double>> _areas(SubtitleSettings settings) =>
    settings.effectiveOcrRegions.map(_rounded).toList();

List<Map<String, double>> _preset(String game) => [
  _rounded(defaultOcrRegion),
  for (final rect in gameOcrAreas[game]!) _rounded(rect),
];

SubtitleSettings _moved(SubtitleSettings settings, int index) {
  final areas = List.of(settings.effectiveOcrRegions);
  areas[index] = const NormalizedRect(
    left: 0.4,
    top: 0.1,
    width: 0.2,
    height: 0.1,
  );
  return settings
      .copyWith(ocrRegion: areas.first, ocrRegions: areas)
      .withFollowingSubtitles();
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('every game has at most two areas inside the frame after OCR 1', () {
    for (final areas in gameOcrAreas.values) {
      expect(areas.length, inInclusiveRange(1, 2));
      for (final rect in areas) {
        expect(rect.left + rect.width, lessThanOrEqualTo(1.0001));
        expect(rect.top + rect.height, lessThanOrEqualTo(1.0001));
      }
    }
  });

  test('a game starts with its own areas, over the English', () {
    final settings = _stored(const SubtitleSettings().forGame('rdr2'));
    expect(_areas(settings), _preset('rdr2'));
    expect(settings.effectiveSubtitleRegions.length, 2);
    final added = settings.effectiveOcrSettings[1];
    expect(added.sampleRateHz, addedOcrRegionSampleRateHz);
    expect(added.coverEnglishSubtitle, isTrue);
    expect(added.subtitleFollowsOcr, isTrue);
    // OCR 1 keeps the user's look and speed.
    expect(settings.effectiveOcrSettings.first.sampleRateHz, 10);
    expect(identical(settings.forGame('rdr2'), settings), isTrue);
  });

  test('a game with subtitles elsewhere starts there, only that game', () {
    final area = gameSubtitleAreas['jedi-survivor']!;
    expect(area.top, lessThan(0.70));
    expect(area.top + area.height, inInclusiveRange(0.78, 1.0));
    // Also for who already plays it with the shared area.
    final untouched = _stored(const SubtitleSettings().forGame('elden-ring'));
    var settings = _stored(untouched.forGame('jedi-survivor'));
    expect(_areas(settings), [_rounded(area)]);
    expect(settings.usesGameOcrAreas, isTrue);
    expect(_rounded(settings.startingOcrRegion(0)), _rounded(area));
    // The translation's own place is the user's.
    expect(
      _rounded(settings.effectiveSubtitleRegions.first),
      _rounded(defaultOcrRegion),
    );
    expect(_areas(settings.forGame('elden-ring')), [
      _rounded(defaultOcrRegion),
    ]);
    expect(_areas(settings.forGame('rdr2')), _preset('rdr2'));

    // What the user moves stays with this game, and there is a way back.
    settings = _stored(_moved(settings, 0));
    final mine = _areas(settings);
    settings = _stored(settings.forGame('elden-ring'));
    expect(_areas(settings), [_rounded(defaultOcrRegion)]);
    settings = _stored(settings.forGame('jedi-survivor'));
    expect(_areas(settings), mine);
    expect(settings.hasGameOcrAreas, isTrue);
    expect(_areas(settings.withGameOcrAreas()), [_rounded(area)]);
  });

  test('a changed game keeps its changes, another starts with its own', () {
    var settings = _stored(const SubtitleSettings().forGame('gta6'));
    settings = _stored(_moved(settings, 1));
    final mine = _areas(settings);
    settings = _stored(settings.forGame('gta6'));
    expect(_areas(settings), mine);
    settings = _stored(settings.forGame('ac-valhalla'));
    expect(_areas(settings), _preset('ac-valhalla'));
    settings = _stored(settings.forGame('gta6'));
    expect(_areas(settings), mine);
  });

  test('a game without areas of its own is left as it was before', () {
    var settings = _stored(const SubtitleSettings().forGame('gta6'));
    settings = _stored(settings.forGame('elden-ring'));
    expect(_areas(settings), [_rounded(defaultOcrRegion)]);
    settings = _stored(_moved(settings, 0));
    final mine = _areas(settings);
    settings = _stored(settings.forGame('gta6').forGame(null));
    expect(_areas(settings), mine);
  });

  test('areas the user placed before this version stay for their game', () {
    final old = _stored(_moved(const SubtitleSettings(), 0));
    var settings = _stored(old.forGame('gta6'));
    expect(_areas(settings), _areas(old));
    settings = _stored(settings.forGame('rdr2'));
    expect(_areas(settings), _preset('rdr2'));
    settings = _stored(settings.forGame('gta6'));
    expect(_areas(settings), _areas(old));
    expect(_areas(settings.forGame('elden-ring')), _areas(old));
  });

  test('areas an earlier version placed itself give way', () {
    final old = _stored(
      const SubtitleSettings(
        ocrRegion: NormalizedRect(left: .1, top: .78, width: .8, height: .22),
        ocrRegions: [
          NormalizedRect(left: .1, top: .78, width: .8, height: .22),
          NormalizedRect(left: .79, top: .72, width: .21, height: .28),
        ],
      ),
    );
    final settings = _stored(old.forGame('gta6'));
    expect(_areas(settings), _preset('gta6'));
    // Both areas come back in a game without its own.
    expect(_areas(settings.forGame('elden-ring')), _areas(old));
  });

  test('untouched areas follow better places in a newer app', () {
    final settings = const SubtitleSettings().forGame('rdr2');
    // As an app that knew another place for the tips left it.
    final stale = _moved(settings, 1);
    final older = _stored(
      stale.copyWith(
        gameOcrState: stale
            .copyWith(gameOcrState: '')
            .forGame('elden-ring')
            .gameOcrState
            .replaceFirst('"elden-ring"', '"rdr2"')
            .replaceFirst(RegExp(r'"start":null,"sets":\{"":'), '"start":')
            .replaceFirst(RegExp(r'\}\}$'), ',"sets":{}}'),
      ),
    );
    expect(_areas(older.forGame('rdr2')), _preset('rdr2'));
  });

  test('added and reset areas go to the place of the game', () {
    final settings = const SubtitleSettings().forGame('ac-valhalla');
    final areas = gameOcrAreas['ac-valhalla']!;
    expect(settings.startingOcrRegion(0), defaultOcrRegion);
    expect(settings.startingOcrRegion(2), areas[1]);
    expect(
      settings.startingOcrRegion(3).toMap(),
      defaultAddedOcrRegion(3).toMap(),
    );
    expect(
      const SubtitleSettings().startingOcrRegion(1).toMap(),
      defaultAddedOcrRegion(1).toMap(),
    );
  });

  test('damaged saved state starts over', () {
    for (final state in [
      '',
      '{',
      '[]',
      '{"game":3}',
      '{"game":"rdr2","sets":[]}',
    ]) {
      final settings = SubtitleSettings(gameOcrState: state).forGame('gta6');
      expect(_areas(settings), _preset('gta6'), reason: state);
    }
  });

  test(
    'choosing a game saves its areas and keeps the other settings',
    () async {
      const channel = MethodChannel(
        'com.abrebostudio.consolegametranslator/ps5_registration',
      );
      Object? saved = const SubtitleSettings(speakerNames: false).toMap();
      var saves = 0;
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(channel, (call) async {
        if (call.method == 'getSubtitleSettings') return saved;
        if (call.method == 'saveSubtitleSettings') {
          saves++;
          saved = call.arguments;
        }
        return null;
      });
      addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
      final hub = SubtitleSettingsHub.instance;
      await hub.applyGame('gta6');
      await hub.applyGame('gta6');
      expect(saves, 1);
      final settings = await hub.load();
      expect(_areas(settings), _preset('gta6'));
      expect(settings.speakerNames, isFalse);
    },
  );
}
