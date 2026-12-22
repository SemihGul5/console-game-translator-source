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
    'Samsung option requires a separate receiver and does not claim connected on open',
    (tester) async {
      await open(tester, TvOutputKind.samsung, english: true);
      expect(
        find.widgetWithText(ChoiceChip, 'Samsung Tizen • Beta'),
        findsOneWidget,
      );
      expect(find.text('Subtitles anywhere'), findsOneWidget);
      expect(find.text('Menus and map'), findsOneWidget);
      expect(find.textContaining('Dubbing'), findsNothing);
      expect(
        find.text('Setup guide • Windows computer needed'),
        findsOneWidget,
      );
      expect(find.textContaining('Download the TV app'), findsNothing);
      expect(find.text('Get TV connection support'), findsOneWidget);
      expect(find.textContaining('Experimental'), findsNothing);
      expect(
        find.textContaining('Open our “Console Game Translator TV” app'),
        findsOneWidget,
      );
      expect(find.textContaining('README'), findsNothing);
      expect(find.textContaining('receiver.zip'), findsNothing);
      await tester.ensureVisible(find.text('TV app not installed yet?'));
      await tester.tap(find.text('TV app not installed yet?'));
      await tester.pumpAndSettle();
      expect(
        find.textContaining('installed on the TV once from a Windows computer'),
        findsOneWidget,
      );
      for (final step in [
        '1. Install Samsung’s free Tizen Studio',
        '2. On the TV Apps screen, enter 12345',
        '3. In Tizen Studio, sign in to Samsung',
        '4. Install the app on the TV with the Samsung-TV-Kurulum',
      ]) {
        expect(find.textContaining(step), findsOneWidget, reason: step);
      }
      expect(find.text('Copy link'), findsOneWidget);
      expect(find.textContaining('Updating: if the TV app'), findsOneWidget);
      expect(find.textContaining('unencrypted LAN'), findsOneWidget);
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
    },
  );
}
