import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/voice_pack_service.dart';
import 'package:gametranslate/widgets/dubbing_mode_card.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

const _pack = VoicePackInfo(
  game: 'mafia-old-country',
  lang: 'tr',
  packId: 'mafia-old-country.tr.voice.0000000000000000',
  access: 'premium',
  index: VoicePackFile(path: 'voices/x/index.bin', bytes: 1, sha256: ''),
  parts: [],
  totalBytes: 1,
  lines: 1,
  seconds: 60,
);

Future<List<DubbingMode>> _show(WidgetTester tester, DubbingMode mode) async {
  final chosen = <DubbingMode>[];
  await tester.pumpWidget(
    MaterialApp(
      home: Scaffold(
        body: DubbingModeCard(
          mode: mode,
          pack: _pack,
          status: const VoicePackStatus(VoicePackState.ready),
          onModeChanged: chosen.add,
          onDownload: () {},
        ),
      ),
    ),
  );
  return chosen;
}

void main() {
  // The test app has no Turkish locale: the labels read in English.
  testWidgets('two choices; "Çeviriyi gösterme" only with dubbing', (
    tester,
  ) async {
    var chosen = await _show(tester, DubbingMode.subtitle);
    expect(find.text('Translation'), findsOneWidget);
    expect(find.text('Dubbing + Translation'), findsOneWidget);
    expect(find.text('Subtitles + dubbing'), findsNothing);
    expect(
      find.byKey(const ValueKey('dubbing-hide-translation')),
      findsNothing,
    );
    await tester.tap(find.text('Dubbing + Translation'));
    expect(chosen, [DubbingMode.subtitleAndDub]);

    chosen = await _show(tester, DubbingMode.subtitleAndDub);
    final hide = find.byKey(const ValueKey('dubbing-hide-translation'));
    expect(hide, findsOneWidget);
    await tester.tap(hide);
    expect(chosen, [DubbingMode.dub]);

    // "Dublaj" is "Dublaj + Çeviri" with the translation hidden.
    chosen = await _show(tester, DubbingMode.dub);
    expect(tester.widget<SwitchListTile>(hide).value, isTrue);
    await tester.tap(hide);
    expect(chosen, [DubbingMode.subtitleAndDub]);
    await tester.tap(find.text('Translation'));
    expect(chosen.last, DubbingMode.subtitle);
  });

  testWidgets('the volume goes back to 100 % and may go up to 200 %', (tester) async {
    final values = <double>[];
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: DubbingVolumeEntry(value: 0.7, onChanged: values.add),
        ),
      ),
    );
    await tester.tap(find.byKey(const ValueKey('dubbing-volume-default')));
    expect(values, [SubtitleSettings.defaultDubbingVolume]);
    expect(SubtitleSettings.defaultDubbingVolume, 1);
    final slider = tester.widget<Slider>(
      find.byKey(const ValueKey('dubbing-volume')),
    );
    expect(slider.max, 2);
  });
}
