import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/services/tv_output_service.dart';
import 'package:gametranslate/widgets/smart_tv_setup_dialog.dart';

Future<void> open(
  WidgetTester tester,
  TvOutputKind kind, {
  bool english = false,
}) async {
  tester.view.physicalSize = const Size(320, 640);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  await tester.pumpWidget(
    MaterialApp(
      locale: Locale(english ? 'en' : 'tr'),
      supportedLocales: const [Locale('en'), Locale('tr')],
      localizationsDelegates: const [
        AppLocalizations.delegate,
        ...GlobalMaterialLocalizations.delegates,
      ],
      home: Builder(
        builder: (context) => Scaffold(
          body: TextButton(
            onPressed: () => showDialog<void>(
              context: context,
              builder: (_) => SmartTvSetupDialog(kind: kind),
            ),
            child: const Text('Open'),
          ),
        ),
      ),
    ),
  );
  await tester.tap(find.text('Open'));
  await tester.pumpAndSettle();
}

void main() {
  tearDown(() => SmartTvSetupDialog.lastSamsungInstalled = null);

  testWidgets(
    'LG option explains limitations and cannot accept before the physical sample test',
    (tester) async {
      await open(tester, TvOutputKind.lg);
      expect(
        find.widgetWithText(ChoiceChip, 'LG webOS • Beta'),
        findsOneWidget,
      );
      expect(find.text('Beta TV desteği'), findsNothing);
      expect(find.text('Altyazı: TV bildirimi'), findsOneWidget);
      expect(
        find.bySemanticsLabel(RegExp('^Desteklenmiyor')),
        findsNWidgets(2),
      );
      expect(find.byType(TextField), findsOneWidget);
      expect(
        tester
            .widget<FilledButton>(
              find.widgetWithText(FilledButton, 'TV’de örnek yazıyı gördüm'),
            )
            .onPressed,
        isNull,
      );
      await tester.enterText(find.byType(TextField), '8.8.8.8');
      await tester.ensureVisible(find.text('Bağlan ve örnek yazı gönder'));
      await tester.tap(find.text('Bağlan ve örnek yazı gönder'));
      await tester.pumpAndSettle();
      expect(
        find.textContaining('Geçerli bir yerel IP adresi gir'),
        findsOneWidget,
      );
      expect(tester.takeException(), isNull);
      await tester.tap(find.text('İptal'));
      await tester.pumpAndSettle();
    },
  );

  testWidgets(
    'Samsung first asks whether the TV app is installed, then shows only that part',
    (tester) async {
      await open(tester, TvOutputKind.samsung, english: true);
      expect(find.text('Is our app on your TV?'), findsOneWidget);
      expect(find.text('Subtitles anywhere'), findsOneWidget);
      expect(find.textContaining('Dubbing'), findsNothing);
      expect(find.text('Get TV connection support'), findsOneWidget);
      // Neither part is shown before the answer.
      expect(find.text('Install from this phone • Beta'), findsNothing);
      expect(find.text('Create pairing code'), findsNothing);
      expect(find.text('Use connection'), findsNothing);

      await tester.tap(find.text('Not installed yet'));
      await tester.pumpAndSettle();
      expect(find.text('Install from this phone • Beta'), findsOneWidget);
      expect(find.text('Create pairing code'), findsNothing);
      expect(find.text('Use connection'), findsNothing);
      expect(find.text('Copy link'), findsNothing, reason: 'the way around');
      await tester.ensureVisible(find.byType(ExpansionTile));
      await tester.tap(find.byType(ExpansionTile));
      await tester.pumpAndSettle();
      expect(find.text('Copy link'), findsOneWidget);
      expect(find.text('Open the guide'), findsOneWidget);

      await tester.ensureVisible(find.text('Installed'));
      await tester.tap(find.text('Installed'));
      await tester.pumpAndSettle();
      expect(find.text('Install from this phone • Beta'), findsNothing);
      expect(
        find.textContaining('Open the “Console Game Translator TV” app'),
        findsOneWidget,
      );
      expect(find.text('Create pairing code'), findsOneWidget);
      expect(find.textContaining('unencrypted'), findsOneWidget);
      expect(
        tester
            .widget<FilledButton>(
              find.widgetWithText(FilledButton, 'Use connection'),
            )
            .onPressed,
        isNull,
      );
      expect(TvOutputService.instance.isConnected, isFalse);
      expect(tester.takeException(), isNull);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();

      // The answer is remembered while the app runs.
      await open(tester, TvOutputKind.samsung, english: true);
      expect(find.text('Create pairing code'), findsOneWidget);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
    },
  );

  testWidgets(
    'on iPhone the Samsung app is still installed from a computer only',
    (tester) async {
      await open(tester, TvOutputKind.samsung, english: true);
      await tester.tap(find.text('Not installed yet'));
      await tester.pumpAndSettle();
      expect(find.textContaining('from this phone'), findsNothing);
      expect(find.textContaining('Needs a Windows computer'), findsOneWidget);
      expect(find.text('Copy link'), findsOneWidget);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
    },
    variant: TargetPlatformVariant.only(TargetPlatform.iOS),
  );

  testWidgets('both Samsung parts fit a small phone in every language', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 640);
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 1.5;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    for (final language in ['tr', 'en', 'ar', 'fa', 'hu', 'th']) {
      for (final installed in [false, true]) {
        SmartTvSetupDialog.lastSamsungInstalled = installed;
        await tester.pumpWidget(const SizedBox());
        await tester.pumpWidget(
          MaterialApp(
            locale: Locale(language),
            supportedLocales: [Locale(language)],
            localizationsDelegates: const [
              AppLocalizations.delegate,
              ...GlobalMaterialLocalizations.delegates,
            ],
            home: const Scaffold(
              body: SmartTvSetupDialog(kind: TvOutputKind.samsung),
            ),
          ),
        );
        await tester.pumpAndSettle();
        expect(
          tester.takeException(),
          isNull,
          reason: '$language installed: $installed',
        );
        if (language != 'tr') {
          expect(
            find.byWidgetPredicate(
              (widget) =>
                  widget is Text &&
                  RegExp('[ğışİ]').hasMatch(widget.data ?? ''),
            ),
            findsNothing,
            reason: '$language installed: $installed',
          );
        }
      }
    }
  });
}
