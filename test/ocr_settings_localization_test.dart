import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_language.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/screens/ps5_stream_screen.dart';

void main() {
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

  for (final config in [
    (language: 'th', width: 390.0, scale: 1.0),
    (language: 'th', width: 320.0, scale: 1.6),
    (language: 'hu', width: 320.0, scale: 1.6),
    (language: 'vi', width: 320.0, scale: 1.6),
    (language: 'id', width: 320.0, scale: 1.6),
    (language: 'cs', width: 320.0, scale: 1.6),
    (language: 'uk', width: 320.0, scale: 1.6),
    (language: 'ar', width: 320.0, scale: 1.6),
    (language: 'fa', width: 320.0, scale: 1.6),
    (language: 'en', width: 320.0, scale: 1.6),
    (language: 'tr', width: 320.0, scale: 1.6),
    // Phones of 6.3, 6.7 (Android, iPhone) and 6.9 inches.
    (language: 'tr', width: 402.0, scale: 1.0),
    (language: 'tr', width: 412.0, scale: 1.0),
    (language: 'tr', width: 430.0, scale: 1.0),
    (language: 'tr', width: 440.0, scale: 1.0),
  ]) {
    testWidgets(
      '${config.language} OCR 1 fits ${config.width} at text scale ${config.scale}',
      (tester) async {
        tester.view.physicalSize = Size(config.width, 844);
        tester.view.devicePixelRatio = 1;
        tester.platformDispatcher.textScaleFactorTestValue = config.scale;
        addTearDown(tester.view.resetPhysicalSize);
        addTearDown(tester.view.resetDevicePixelRatio);
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        final locale = Locale(config.language);
        final text = AppLocalizations(locale);
        await tester.pumpWidget(
          MaterialApp(
            locale: locale,
            supportedLocales: AppLanguage.supportedLocales,
            localizationsDelegates: const [
              AppLocalizations.delegate,
              ...GlobalMaterialLocalizations.delegates,
            ],
            home: const Ps5StreamScreen(openSubtitleSettingsOnStart: true),
          ),
        );
        await tester.pumpAndSettle();
        // The three background styles stand in one row, equally big.
        Finder styleBox(SubtitleBackgroundStyle style) =>
            find.byKey(ValueKey('subtitle-background-${style.name}'));
        await tester.ensureVisible(styleBox(SubtitleBackgroundStyle.flat));
        await tester.pumpAndSettle();
        final first = tester.getRect(styleBox(SubtitleBackgroundStyle.flat));
        for (final style in SubtitleBackgroundStyle.values) {
          final box = tester.getRect(styleBox(style));
          expect(box.top, closeTo(first.top, 0.01));
          expect(box.width, closeTo(first.width, 0.01));
          expect(box.height, closeTo(first.height, 0.01));
          expect(box.left, greaterThanOrEqualTo(0));
          expect(box.right, lessThanOrEqualTo(config.width));
        }
        final ocrMode = find.descendant(
          of: find.byKey(const ValueKey('settings-panel-mode')),
          matching: find.text(text.text('OCR alanları')),
        );
        await tester.ensureVisible(ocrMode);
        await tester.tap(ocrMode);
        await tester.pumpAndSettle();
        expect(find.text('OCR 1'), findsOneWidget);
        expect(tester.takeException(), isNull);
        if (config.language == 'th') {
          // The fine-tuning options sit under the folded "Gelişmiş" group.
          final advanced = find.byKey(const ValueKey('ocr-advanced'));
          await tester.ensureVisible(advanced);
          await tester.tap(advanced);
          await tester.pumpAndSettle();
          Future<void> selectOption(String key, String label) async {
            final dropdown = find.byKey(ValueKey(key));
            await Scrollable.ensureVisible(
              tester.element(dropdown),
              alignment: 0.5,
            );
            await tester.pumpAndSettle();
            await tester.tap(dropdown);
            await tester.pumpAndSettle();
            final option = find.text(text.text(label)).last;
            await tester.ensureVisible(option);
            await tester.tap(option);
            await tester.pumpAndSettle();
            expect(tester.takeException(), isNull);
          }

          await selectOption(
            'ocr-preprocessing-0-0',
            'Yerel kontrast (ışık/parlama)',
          );
          expect(
            find.byKey(const ValueKey('ocr-preprocessing-0-4')),
            findsOneWidget,
          );
          await selectOption('ocr-scale-0-1.0', '2× · küçük yazı');
          expect(find.byKey(const ValueKey('ocr-scale-0-2.0')), findsOneWidget);
        }
        await tester.pumpWidget(const SizedBox.shrink());
      },
    );
  }
}
