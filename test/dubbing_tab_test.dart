import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_language.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/screens/dubbing_tab.dart';
import 'package:gametranslate/services/voice_pack_service.dart';
import 'package:gametranslate/services/voice_sample_service.dart';

VoicePackInfo _pack(String game, String lang) => VoicePackInfo(
  game: game,
  lang: lang,
  packId: '$game.$lang.voice.0000000000000000',
  access: 'premium',
  index: const VoicePackFile(path: 'voices/x/index.bin', bytes: 1, sha256: ''),
  parts: const [],
  totalBytes: 1,
  lines: 1,
  seconds: 60,
);

ValueKey<String> _card(String game, String lang) =>
    ValueKey('dubbing-pack-$game.$lang.voice.0000000000000000');

Future<List<VoicePackInfo>> _show(
  WidgetTester tester, {
  String? targetLanguage,
  String? appLanguage,
  Locale? locale,
  bool premium = true,
  VoidCallback? onOpenPremium,
}) async {
  final downloads = <VoicePackInfo>[];
  await tester.pumpWidget(
    MaterialApp(
      locale: locale,
      supportedLocales: AppLanguage.supportedLocales,
      localizationsDelegates: const [
        AppLocalizations.delegate,
        GlobalMaterialLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
      ],
      home: Scaffold(
        body: DubbingTab(
          targetLanguage: targetLanguage,
          appLanguage: appLanguage,
          games: const [],
          premium: premium,
          loadCover: (_) async => null,
          showCovers: false,
          onOpenPremium: onOpenPremium ?? () {},
          onDownload: (pack) async => downloads.add(pack),
          onDelete: (_) async {},
        ),
      ),
    ),
  );
  await tester.pump();
  return downloads;
}

void main() {
  setUp(() {
    VoicePackService.instance.debugPacks = [
      _pack('alan-wake-2', 'tr'),
      _pack('mafia-old-country', 'tr'),
      _pack('mafia-old-country', 'ar'),
    ];
    VoicePackService.instance.debugSavedLanguage = null;
    VoiceSampleService.instance.debugSamples = const [];
  });

  testWidgets(
    'English with no dubbing language yet: Turkish, said on each game',
    (tester) async {
      final downloads = await _show(
        tester,
        targetLanguage: 'en',
        appLanguage: 'en',
      );
      expect(find.byKey(const ValueKey('dubbing-language-tr')), findsOneWidget);
      expect(find.byKey(_card('alan-wake-2', 'tr')), findsOneWidget);
      expect(find.byKey(_card('mafia-old-country', 'tr')), findsOneWidget);
      expect(find.byKey(_card('mafia-old-country', 'ar')), findsNothing);
      // Each game says which language its download is in.
      expect(
        find.byKey(
          const ValueKey(
            'dubbing-pack-language-mafia-old-country.tr.voice.0000000000000000',
          ),
        ),
        findsOneWidget,
      );
      expect(find.text('Türkçe (Turkish) dubbing'), findsNWidgets(2));
      await tester.tap(
        find.byKey(
          const ValueKey(
            'dubbing-download-mafia-old-country.tr.voice.0000000000000000',
          ),
        ),
      );
      expect(downloads.single.lang, 'tr');
    },
  );

  testWidgets('picking Arabic lists and downloads the Arabic dubbing', (
    tester,
  ) async {
    final downloads = await _show(tester, appLanguage: 'en');
    await tester.tap(find.byKey(const ValueKey('dubbing-language-tr')));
    await tester.pumpAndSettle();
    // Only the catalog's languages are offered.
    expect(
      find.byKey(const ValueKey('dubbing-language-item-tr')),
      findsWidgets,
    );
    expect(
      find.byKey(const ValueKey('dubbing-language-item-hu')),
      findsNothing,
    );
    await tester.tap(
      find.byKey(const ValueKey('dubbing-language-item-ar')).last,
    );
    await tester.pumpAndSettle();
    expect(VoicePackService.instance.savedLanguage, 'ar');
    expect(find.byKey(const ValueKey('dubbing-language-ar')), findsOneWidget);
    expect(find.byKey(_card('mafia-old-country', 'ar')), findsOneWidget);
    expect(find.byKey(_card('mafia-old-country', 'tr')), findsNothing);
    expect(find.byKey(_card('alan-wake-2', 'tr')), findsNothing);
    expect(find.text('العربية (Arabic) dubbing'), findsOneWidget);
    await tester.tap(
      find.byKey(
        const ValueKey(
          'dubbing-download-mafia-old-country.ar.voice.0000000000000000',
        ),
      ),
    );
    expect(downloads.single.lang, 'ar');
  });

  testWidgets('an Arabic or Turkish app: its own dubbing only, no choice', (
    tester,
  ) async {
    // Even with Turkish picked or downloaded before and Turkish as target.
    VoicePackService.instance.debugSavedLanguage = 'tr';
    await _show(tester, targetLanguage: 'tr', appLanguage: 'ar');
    expect(find.byType(DropdownButtonFormField<String>), findsNothing);
    expect(find.byKey(_card('mafia-old-country', 'ar')), findsOneWidget);
    expect(find.byKey(_card('mafia-old-country', 'tr')), findsNothing);
    expect(find.byKey(_card('alan-wake-2', 'tr')), findsNothing);
    VoicePackService.instance.debugSavedLanguage = 'ar';
    await _show(tester, targetLanguage: 'ar', appLanguage: 'tr');
    expect(find.byType(DropdownButtonFormField<String>), findsNothing);
    expect(find.byKey(_card('mafia-old-country', 'tr')), findsOneWidget);
    expect(find.byKey(_card('alan-wake-2', 'tr')), findsOneWidget);
    expect(find.byKey(_card('mafia-old-country', 'ar')), findsNothing);
  });

  testWidgets('English: last pick or download, then the translation target', (
    tester,
  ) async {
    await _show(tester, targetLanguage: 'ar', appLanguage: 'en');
    expect(find.byKey(const ValueKey('dubbing-language-ar')), findsOneWidget);
    VoicePackService.instance.debugSavedLanguage = 'tr';
    await _show(tester, targetLanguage: 'ar', appLanguage: 'en');
    expect(find.byKey(const ValueKey('dubbing-language-tr')), findsOneWidget);
    expect(find.byKey(_card('mafia-old-country', 'tr')), findsOneWidget);
  });

  group('samples', () {
    const button = ValueKey(
      'dubbing-samples-mafia-old-country.tr.voice.0000000000000000',
    );
    setUp(() {
      VoiceSampleService.instance.debugSamples = const [
        VoiceSample(
          game: 'mafia-old-country',
          lang: 'tr',
          titles: {'tr': 'Madende panik', 'en': 'Panic in the mine'},
          path: 'samples/mafia-old-country.tr.1.0000000000000000.m4a',
          bytes: 1,
          sha256: '',
          duration: Duration(seconds: 14),
          lines: [
            VoiceSampleLine(
              speaker: 'Enzo',
              text: 'Koş!',
              start: Duration.zero,
            ),
          ],
        ),
      ];
    });

    testWidgets('open to everyone, and lead to Premium', (tester) async {
      var premium = 0;
      await _show(
        tester,
        appLanguage: 'tr',
        locale: const Locale('tr'),
        premium: false,
        onOpenPremium: () => premium++,
      );
      // Only the game that has samples.
      expect(find.text('Örnek dinle'), findsOneWidget);
      await tester.tap(find.byKey(button));
      await tester.pumpAndSettle();
      expect(premium, 0);
      expect(find.text('Madende panik'), findsOneWidget);
      expect(find.text('14 sn'), findsOneWidget);
      expect(find.textContaining('Koş!', findRichText: true), findsOneWidget);
      await tester.tap(find.byKey(const ValueKey('dubbing-samples-premium')));
      await tester.pumpAndSettle();
      expect(premium, 1);
      expect(find.text('Madende panik'), findsNothing);
    });

    testWidgets('with Premium: no offer under them', (tester) async {
      await _show(tester, appLanguage: 'en', locale: const Locale('en'));
      await tester.tap(find.byKey(button));
      await tester.pumpAndSettle();
      expect(find.text('Panic in the mine'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('dubbing-samples-premium')),
        findsNothing,
      );
    });

    testWidgets('not in the languages without dubbing', (tester) async {
      await _show(tester, appLanguage: 'th', locale: const Locale('th'));
      expect(find.byKey(_card('mafia-old-country', 'tr')), findsOneWidget);
      expect(find.byKey(button), findsNothing);
    });
  });
}
