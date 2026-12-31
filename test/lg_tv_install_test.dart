import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/l10n/messages_ar.dart';
import 'package:gametranslate/l10n/messages_en.dart';
import 'package:gametranslate/l10n/messages_fa.dart';
import 'package:gametranslate/l10n/messages_hu.dart';
import 'package:gametranslate/l10n/messages_vi.dart';
import 'package:gametranslate/l10n/messages_id.dart';
import 'package:gametranslate/l10n/messages_cs.dart';
import 'package:gametranslate/l10n/messages_uk.dart';
import 'package:gametranslate/l10n/messages_th.dart';
import 'package:gametranslate/screens/lg_tv_install_screen.dart';
import 'package:gametranslate/services/lan_tv_address.dart';
import 'package:gametranslate/services/lg_tv_install.dart';
import 'package:gametranslate/services/tv_output_service.dart';
import 'package:gametranslate/widgets/lg_mode_switch.dart';
import 'package:gametranslate/widgets/smart_tv_setup_dialog.dart';

const _channel = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _tv = '192.168.1.40';

class _Wifi implements NetworkInterface {
  @override
  String get name => 'wlan0';
  @override
  int get index => 1;
  @override
  List<InternetAddress> get addresses => [InternetAddress('192.168.1.5')];
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final starts = <Map>[];
  var status = <String, Object?>{'step': 'idle', 'running': false};
  String? savedHost;
  var found = <String>[];
  void Function(Map call)? respond;

  setUp(() {
    starts.clear();
    status = {'step': 'idle', 'running': false};
    savedHost = null;
    respond = null;
    found = [_tv];
    LgTvInstall.scan = (_) async => found;
    messenger.setMockMethodCallHandler(_channel, (call) async {
      switch (call.method) {
        case 'startLgTvInstall':
          starts.add(call.arguments as Map);
          respond?.call(starts.last);
          return true;
        case 'getLgTvInstallStatus':
          return status;
        case 'getLgTvSavedHost':
          return savedHost;
      }
      return null;
    });
  });
  tearDown(() {
    messenger.setMockMethodCallHandler(_channel, null);
    SmartTvSetupDialog.lastLgApp = null;
  });

  Future<void> show(
    WidgetTester tester,
    Widget child, {
    String language = 'tr',
    double scale = 1,
    double height = 3000,
  }) async {
    tester.view.physicalSize = Size(320, height);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(
      MaterialApp(
        locale: Locale(language),
        supportedLocales: [Locale(language)],
        localizationsDelegates: const [
          AppLocalizations.delegate,
          ...GlobalMaterialLocalizations.delegates,
        ],
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(
            context,
          ).copyWith(textScaler: TextScaler.linear(scale)),
          child: child!,
        ),
        home: Scaffold(body: child),
      ),
    );
    await tester.pumpAndSettle();
  }

  String address(WidgetTester tester) => tester
      .widget<TextField>(find.byKey(const ValueKey('lg-tv-address')))
      .controller!
      .text;

  testWidgets('finds the TV and installs with the passphrase', (tester) async {
    await show(tester, const LgTvInstallScreen());
    expect(address(tester), _tv);
    await tester.enterText(
      find.byKey(const ValueKey('lg-tv-passphrase')),
      ' A1B2C3 ',
    );
    await tester.tap(find.text('Kur'));
    status = {'step': 'installing', 'running': true};
    await tester.pump(const Duration(milliseconds: 450));
    await tester.pump();
    expect(starts, [
      {'host': _tv, 'passphrase': 'A1B2C3', 'replace': false},
    ]);
    expect(find.textContaining('TV’ye kuruluyor'), findsOneWidget);
    status = {'step': 'done', 'running': false, 'version': '0.1.1'};
    await tester.pump(const Duration(milliseconds: 450));
    await tester.pumpAndSettle();
    expect(find.textContaining('(0.1.1) TV’de hazır'), findsOneWidget);
    expect(find.text('TV’yi bağla'), findsOneWidget);
  });

  testWidgets('more than one device: the user chooses', (tester) async {
    found = ['192.168.1.7', _tv];
    await show(tester, const LgTvInstallScreen());
    expect(address(tester), isNot(_tv));
    await tester.tap(find.text('Kur'));
    await tester.pump();
    expect(starts, isEmpty, reason: 'no address yet');
    await tester.tap(find.widgetWithText(ListTile, _tv));
    await tester.pumpAndSettle();
    expect(address(tester), _tv);
  });

  testWidgets(
    'a failure says what to do, another app goes only by its button',
    (tester) async {
      await show(tester, const LgTvInstallScreen(host: _tv));
      status = {'step': 'failed', 'running': false, 'error': 'key_server_off'};
      await tester.tap(find.text('Kur'));
      await tester.pump(const Duration(milliseconds: 450));
      await tester.pumpAndSettle();
      expect(find.textContaining('Key Server açık olsun'), findsOneWidget);
      expect(find.text('Sorun bildir'), findsOneWidget);
      expect(find.text('Eskisini kaldır ve kur'), findsNothing);
      status = {'step': 'failed', 'running': false, 'error': 'foreign_app'};
      await tester.tap(find.text('Tekrar dene'));
      await tester.pump(const Duration(milliseconds: 450));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Eskisini kaldır ve kur'));
      await tester.pump(const Duration(milliseconds: 450));
      await tester.pumpAndSettle();
      expect(starts.last['replace'], isTrue);
    },
  );

  testWidgets('notifications stay the default; the search fills the address', (
    tester,
  ) async {
    await show(tester, const SmartTvSetupDialog(kind: TvOutputKind.lg));
    expect(find.text('Bildirim modu'), findsOneWidget);
    expect(find.text('Bağlan ve örnek yazı gönder'), findsOneWidget);
    expect(find.text('Bu telefondan kur • Beta'), findsNothing);
    expect(
      tester.widget<TextField>(find.byType(TextField)).controller!.text,
      _tv,
    );
  });

  testWidgets('the TV app choice offers the install, then opens the app', (
    tester,
  ) async {
    await show(tester, const SmartTvSetupDialog(kind: TvOutputKind.lg));
    await tester.tap(find.text('TV uygulaması • Beta'));
    await tester.pumpAndSettle();
    expect(find.text('Altyazı istediğin yerde'), findsOneWidget);
    expect(find.text('Bağlan ve örnek yazı gönder'), findsNothing);
    expect(find.text('Bağlantıyı kullan'), findsNothing);
    await tester.tap(find.text('Bu telefondan kur • Beta'));
    await tester.pumpAndSettle();
    expect(find.byType(LgTvInstallScreen), findsOneWidget);
    await tester.tap(find.byType(BackButton));
    await tester.pumpAndSettle();

    // Installed before: the dialog opens on it.
    savedHost = _tv;
    SmartTvSetupDialog.lastLgApp = null;
    await show(tester, const SmartTvSetupDialog(kind: TvOutputKind.lg));
    expect(find.text('TV’de aç ve bağlan'), findsOneWidget);
    expect(
      tester
          .widget<FilledButton>(
            find.widgetWithText(FilledButton, 'Bağlantıyı kullan'),
          )
          .onPressed,
      isNull,
      reason: 'not before the TV has confirmed',
    );
    // Going back to notifications is one tap.
    await tester.tap(find.text('Bildirim modu'));
    await tester.pumpAndSettle();
    expect(find.text('Bağlan ve örnek yazı gönder'), findsOneWidget);
  });

  testWidgets('opening sends the phone\'s address and code to the TV, also '
      'when the TV has a new address', (tester) async {
    final session = TvOutputService.instance.lgApp
      ..listenOn = InternetAddress.loopbackIPv4;
    LanTvAddress.listInterfaces = () async => [_Wifi()];
    addTearDown(() {
      session.listenOn = InternetAddress.anyIPv4;
      LanTvAddress.listInterfaces = NetworkInterface.list;
    });
    Future<void> real(bool Function() done) async {
      for (var i = 0; i < 200 && !done(); i++) {
        await tester.runAsync(
          () => Future<void>.delayed(const Duration(milliseconds: 10)),
        );
        await tester.pump(const Duration(milliseconds: 400));
      }
      expect(done(), isTrue);
    }

    savedHost = '192.168.1.33';
    found = [_tv];
    respond = (call) {
      status = call['host'] == _tv
          ? {'step': 'done', 'running': false, 'version': '0.1.1'}
          : {'step': 'failed', 'running': false, 'error': 'tv_not_found'};
      if (call['host'] == _tv) savedHost = _tv;
    };
    await show(tester, const SmartTvSetupDialog(kind: TvOutputKind.lg));
    await tester.tap(find.text('TV’de aç ve bağlan'));
    await real(() => starts.length == 2);
    await real(
      () => find.textContaining('Kendisi bağlanmazsa').evaluate().isNotEmpty,
    );
    expect(starts.map((s) => s['host']), ['192.168.1.33', _tv]);
    expect(starts.last['address'], '192.168.1.5:${session.port}');
    expect(starts.last['code'], session.pairingCode);
    expect(starts.last['passphrase'], '');
    expect(
      find.text('TV uygulamasının bağlanması bekleniyor…'),
      findsOneWidget,
    );
    expect(TvOutputService.instance.kind, TvOutputKind.android);

    // A key the TV no longer takes: says so and offers the install again.
    respond = (_) {
      savedHost = null;
      status = {'step': 'failed', 'running': false, 'error': 'key_refused'};
    };
    await tester.tap(find.text('TV’de aç ve bağlan'));
    await real(
      () => find.textContaining('kayıtlı anahtarı artık').evaluate().isNotEmpty,
    );
    expect(find.text('Bu telefondan kur • Beta'), findsOneWidget);

    // Leaving the dialog closes the session it opened.
    await tester.pumpWidget(const SizedBox());
    await real(() => !session.isRunning);
  });

  testWidgets('the switch: a mode that is missing opens its setup', (
    tester,
  ) async {
    final output = TvOutputService.instance..kind = TvOutputKind.lg;
    addTearDown(() => output.kind = TvOutputKind.android);
    final setUp = <TvOutputKind>[];
    await show(tester, LgModeSwitch(onSetUp: setUp.add));
    await tester.tap(find.byKey(const ValueKey('lg-mode-lg')));
    await tester.pumpAndSettle();
    expect(setUp, isEmpty, reason: 'already in use');
    await tester.tap(find.byKey(const ValueKey('lg-mode-lgApp')));
    await tester.pumpAndSettle();
    expect(setUp, [TvOutputKind.lgApp]);
    expect(starts, isEmpty);

    // Without the TV's permission notifications have to be set up, too.
    output.kind = TvOutputKind.lgApp;
    await show(tester, LgModeSwitch(onSetUp: setUp.add));
    await tester.tap(find.byKey(const ValueKey('lg-mode-lg')));
    await tester.pumpAndSettle();
    expect(setUp.last, TvOutputKind.lg);
    expect(output.kind, TvOutputKind.lgApp);
  });

  testWidgets(
    'iPhone has only the notification mode',
    (tester) async {
      savedHost = _tv;
      await show(tester, const SmartTvSetupDialog(kind: TvOutputKind.lg));
      expect(find.text('TV uygulaması • Beta'), findsNothing);
      expect(find.text('Bağlan ve örnek yazı gönder'), findsOneWidget);
    },
    variant: TargetPlatformVariant.only(TargetPlatform.iOS),
  );

  testWidgets('every part fits a small phone in every language', (
    tester,
  ) async {
    for (final language in ['tr', 'en', 'ar', 'fa', 'hu', 'th', 'vi', 'id', 'cs', 'uk']) {
      for (final host in [null, _tv]) {
        savedHost = host;
        for (final app in [false, true]) {
          SmartTvSetupDialog.lastLgApp = app;
          await show(
            tester,
            const SmartTvSetupDialog(kind: TvOutputKind.lg),
            language: language,
            scale: 1.5,
            height: 640,
          );
          expect(tester.takeException(), isNull, reason: '$language $app');
        }
      }
      await show(
        tester,
        LgModeSwitch(onSetUp: (_) {}),
        language: language,
        scale: 1.5,
      );
      expect(tester.takeException(), isNull, reason: '$language switch');
      await show(
        tester,
        const LgTvInstallScreen(),
        language: language,
        scale: 1.5,
      );
      expect(tester.takeException(), isNull, reason: language);
      if (language != 'tr') {
        expect(
          find.byWidgetPredicate(
            (widget) =>
                widget is Text && RegExp('[ğışİ]').hasMatch(widget.data ?? ''),
          ),
          findsNothing,
          reason: language,
        );
      }
    }
  });

  test('every error has its own translated text', () {
    final texts = {
      for (final error in const [
        'passphrase_needed',
        'wrong_passphrase',
        'key_refused',
        'key_server_off',
        'dev_mode_off',
        'restart_needed',
        'tv_not_found',
        'not_enough_space',
        'tv_clock_wrong',
        'foreign_app',
        'busy',
        'install_failed',
        'no_session',
        'no_answer',
      ])
        LgTvInstall.errorText(error),
    };
    expect(texts, hasLength(14));
    for (final messages in [
      englishMessages,
      arabicMessages,
      persianMessages,
      hungarianMessages,
      vietnameseMessages,
      indonesianMessages,
      czechMessages,
      ukrainianMessages,
      thaiMessages,
    ]) {
      for (final text in texts) {
        expect(messages, contains(text));
      }
    }
  });
}
