import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/services/lan_tv_address.dart';
import 'package:gametranslate/services/lg_tv_install.dart';
import 'package:gametranslate/services/samsung_tv_install.dart';
import 'package:gametranslate/services/tv_output_service.dart';
import 'package:gametranslate/widgets/smart_tv_setup_dialog.dart';

class _Wifi implements NetworkInterface {
  @override
  String get name => 'wlan0';
  @override
  int get index => 1;
  @override
  List<InternetAddress> get addresses => [InternetAddress('192.168.1.5')];
}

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
  // No search on the computer's own network.
  setUp(() {
    LgTvInstall.scan = (_) async => const [];
    SamsungTvInstall.scan = (_) async => const ['192.168.1.40'];
    SamsungTvInstall.readInfo = (_) async =>
        '{"device":{"type":"Samsung SmartTV","name":"Salon","modelName":"QE55"}}';
  });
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
      expect(find.text('Open on TV and connect'), findsNothing);
      expect(find.text('Use connection'), findsNothing);

      await tester.tap(find.text('Not installed yet'));
      await tester.pumpAndSettle();
      expect(find.text('Install from this phone • Beta'), findsOneWidget);
      expect(find.text('Open on TV and connect'), findsNothing);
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
      // The TV was found by itself; the code is only the other way.
      expect(find.text('Salon • QE55'), findsOneWidget);
      expect(find.byIcon(Icons.check_circle_rounded), findsOneWidget);
      expect(find.text('Open on TV and connect'), findsOneWidget);
      expect(find.byType(TextField), findsNothing);
      expect(
        find.text('If that fails: connect with address and code'),
        findsOneWidget,
      );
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
      expect(find.text('Open on TV and connect'), findsOneWidget);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
    },
  );

  testWidgets(
    'a Samsung app that opens but does not connect leaves the address and code',
    (tester) async {
      final output = TvOutputService.instance;
      const channel = MethodChannel(
        'com.abrebostudio.consolegametranslator/ps5_registration',
      );
      final opened = <Object?>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
        call,
      ) async {
        if (call.method != 'openSamsungTvApp') return null;
        opened.add(call.arguments);
        return 'launched';
      });
      LanTvAddress.listInterfaces = () async => [_Wifi()];
      output.samsung.listenOn = InternetAddress.loopbackIPv4;
      output.samsungTick = const Duration(milliseconds: 5);
      addTearDown(() async {
        tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          channel,
          null,
        );
        LanTvAddress.listInterfaces = NetworkInterface.list;
        output.samsung.listenOn = InternetAddress.anyIPv4;
        output.samsungTick = const Duration(milliseconds: 400);
      });
      SmartTvSetupDialog.lastSamsungInstalled = true;
      await open(tester, TvOutputKind.samsung, english: true);
      await tester.ensureVisible(find.text('Open on TV and connect'));
      await tester.runAsync(() async {
        await tester.tap(find.text('Open on TV and connect'));
        for (var i = 0; i < 100; i++) {
          await Future<void>.delayed(const Duration(milliseconds: 20));
          await tester.pump();
          if (opened.isNotEmpty && !output.samsungOpening) break;
        }
      });
      await tester.pump();
      expect(opened, [
        {'host': '192.168.1.40', 'restart': false},
      ]);
      expect(
        find.textContaining('did not connect to the phone'),
        findsOneWidget,
      );
      expect(find.text(output.samsung.pairingCode!), findsOneWidget);
      expect(find.text('192.168.1.5:${output.samsung.port}'), findsOneWidget);
      expect(find.text('The code is valid for 10 minutes.'), findsOneWidget);
      expect(
        tester
            .widget<FilledButton>(
              find.widgetWithText(FilledButton, 'Use connection'),
            )
            .onPressed,
        isNull,
      );
      expect(tester.takeException(), isNull);
      // Given up: nothing stays open on the phone.
      await tester.runAsync(() async {
        await tester.tap(find.text('Cancel'));
        for (var i = 0; i < 100 && output.samsung.isRunning; i++) {
          await tester.pump(const Duration(milliseconds: 100));
          await Future<void>.delayed(const Duration(milliseconds: 10));
        }
      });
      expect(output.samsung.isRunning, isFalse);
      expect(output.kind, TvOutputKind.android);
      expect(output.hasSavedPairing, isFalse);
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
    for (final language in ['tr', 'en', 'ar', 'fa', 'hu', 'th', 'vi', 'id', 'cs', 'uk']) {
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
