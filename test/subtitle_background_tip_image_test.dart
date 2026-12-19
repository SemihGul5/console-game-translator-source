import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_language.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/screens/help_screen.dart';
import 'package:gametranslate/screens/ps5_stream_screen.dart';
import 'package:gametranslate/screens/setup_guide_screen.dart';
import 'package:gametranslate/widgets/subtitle_background_tip_image.dart';

const _expectedAssets = {
  'tr': 'assets/tips/subtitle_background_tr.webp',
  'ar': 'assets/tips/subtitle_background_ar.webp',
  'en': 'assets/tips/subtitle_background_en.webp',
  'fa': 'assets/tips/subtitle_background_en.webp',
  'hu': 'assets/tips/subtitle_background_en.webp',
  'th': 'assets/tips/subtitle_background_en.webp',
};

Widget _app(Locale locale, Widget home) => MaterialApp(
  locale: locale,
  supportedLocales: AppLanguage.supportedLocales,
  localizationsDelegates: const [
    AppLocalizations.delegate,
    ...GlobalMaterialLocalizations.delegates,
  ],
  home: home,
);

String _shownAsset(WidgetTester tester) {
  final image = tester.widget<Image>(
    find.descendant(
      of: find.byType(SubtitleBackgroundTipImage),
      matching: find.byType(Image),
    ),
  );
  return (image.image as AssetImage).assetName;
}

void main() {
  // The screens talk to the native side; answer like a fresh install.
  const native = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );
  const events = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_events',
  );
  setUp(() {
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(events, (_) async => null);
    messenger.setMockMethodCallHandler(
      native,
      (call) async => switch (call.method) {
        'getSubtitleSettings' => const SubtitleSettings().toMap(),
        'getSessionState' => {'active': false},
        _ => null,
      },
    );
  });
  tearDown(() {
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(native, null);
    messenger.setMockMethodCallHandler(events, null);
  });

  test('every interface language has a picture, English as fallback', () {
    for (final locale in AppLanguage.supportedLocales) {
      expect(
        SubtitleBackgroundTipImage.assetFor(locale),
        _expectedAssets[locale.languageCode],
        reason: locale.languageCode,
      );
    }
  });

  for (final entry in _expectedAssets.entries) {
    testWidgets('FAQ OCR answer shows the ${entry.key} picture', (
      tester,
    ) async {
      final locale = Locale(entry.key);
      await tester.pumpWidget(_app(locale, const HelpScreen()));
      expect(find.byType(SubtitleBackgroundTipImage), findsNothing);
      final question = find.text(
        AppLocalizations(locale).text(HelpScreen.ocrQuestion),
      );
      // The FAQ list builds lazily; scroll until the question exists.
      await tester.scrollUntilVisible(question, 200);
      await tester.tap(question);
      await tester.pumpAndSettle();
      expect(find.byType(SubtitleBackgroundTipImage), findsOneWidget);
      expect(_shownAsset(tester), entry.value);
      expect(tester.takeException(), isNull);
    });
  }

  for (final entry in _expectedAssets.entries) {
    testWidgets('setup guide OCR step opens the ${entry.key} picture', (
      tester,
    ) async {
      final locale = Locale(entry.key);
      await tester.pumpWidget(
        _app(
          locale,
          SetupGuideScreen(
            ps5Ready: false,
            tvReady: false,
            onSetupPs5: () async => true,
            onPairTv: () async => true,
          ),
        ),
      );
      await tester.pumpAndSettle(); // the saved checklist loads first
      final card = find.byKey(const ValueKey('subtitle-background-tip'));
      await tester.scrollUntilVisible(card, 200);
      await tester.ensureVisible(card);
      await tester.pumpAndSettle();
      await tester.tap(card);
      await tester.pumpAndSettle();
      expect(find.byType(AlertDialog), findsOneWidget);
      expect(_shownAsset(tester), entry.value);
      expect(tester.takeException(), isNull);
    });
  }

  group('OCR panel tip card', () {
    for (final language in ['tr', 'ar', 'hu']) {
      testWidgets('$language opens ${_expectedAssets[language]}', (
        tester,
      ) async {
        tester.view.physicalSize = const Size(390, 844);
        tester.view.devicePixelRatio = 1;
        addTearDown(tester.view.resetPhysicalSize);
        addTearDown(tester.view.resetDevicePixelRatio);
        final locale = Locale(language);
        final text = AppLocalizations(locale);
        await tester.pumpWidget(
          _app(
            locale,
            const Ps5StreamScreen(openSubtitleSettingsOnStart: true),
          ),
        );
        await tester.pumpAndSettle();
        final ocrMode = find.descendant(
          of: find.byKey(const ValueKey('settings-panel-mode')),
          matching: find.text(text.text('OCR alanları')),
        );
        await tester.ensureVisible(ocrMode);
        await tester.tap(ocrMode);
        await tester.pumpAndSettle();
        final card = find.byKey(const ValueKey('subtitle-background-tip'));
        expect(card, findsOneWidget);
        expect(
          find.text(text.text(SubtitleBackgroundTipCard.hint)),
          findsOneWidget,
        );
        await tester.ensureVisible(card);
        await tester.tap(card);
        await tester.pumpAndSettle();
        expect(find.byType(AlertDialog), findsOneWidget);
        expect(_shownAsset(tester), _expectedAssets[language]);
        expect(tester.takeException(), isNull);
      });
    }
  });
}
