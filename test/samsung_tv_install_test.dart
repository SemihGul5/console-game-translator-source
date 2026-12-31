import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/screens/samsung_tv_install_screen.dart';
import 'package:gametranslate/services/samsung_tv_install.dart';

const _channel = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _tv = '192.168.1.40';
const _phone = '192.168.1.13';

String _info({String mode = '1', String ip = _phone}) =>
    '{"device":{"type":"Samsung SmartTV","OS":"Tizen","name":"Salon","modelName":"UE55","resolution":"3840x2160","developerMode":"$mode","developerIP":"$ip"}}';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final starts = <Object?>[];
  var cancels = 0;
  var status = <String, Object?>{'step': 'idle', 'running': false};
  String? body;

  setUp(() {
    starts.clear();
    cancels = 0;
    status = {'step': 'idle', 'running': false};
    body = _info();
    SamsungTvInstall.scan = (_) async => [_tv];
    SamsungTvInstall.readInfo = (_) async => body;
    SamsungTvInstall.phoneAddresses = () async => ['10.0.0.5', _phone];
    messenger.setMockMethodCallHandler(_channel, (call) async {
      switch (call.method) {
        case 'startSamsungTvInstall':
          starts.add(call.arguments);
          return true;
        case 'getSamsungTvInstallStatus':
          return status;
        case 'cancelSamsungTvInstall':
          cancels++;
          status = {'step': 'failed', 'running': false, 'error': 'cancelled'};
      }
      return null;
    });
  });
  tearDown(() => messenger.setMockMethodCallHandler(_channel, null));

  Future<void> open(
    WidgetTester tester, {
    String language = 'tr',
    double scale = 1,
  }) async {
    tester.view.physicalSize = const Size(320, 5200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        locale: Locale(language),
        supportedLocales: [
          for (final code in ['en', 'tr', 'ar', 'fa', 'hu', 'th', 'vi', 'id', 'cs', 'uk'])
            Locale(code),
        ],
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
        home: const SamsungTvInstallScreen(),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tick(WidgetTester tester) async {
    await tester.pump(const Duration(milliseconds: 450));
    await tester.pump();
  }

  test('only Samsung TVs are listed', () {
    expect(SamsungTvInfo.parse(_tv, _info())!.developerMode, isTrue);
    expect(SamsungTvInfo.parse(_tv, _info(mode: ''))!.developerMode, isNull);
    expect(SamsungTvInfo.parse(_tv, '<html>'), isNull);
    expect(SamsungTvInfo.parse(_tv, '{"device":{"type":"Router"}}'), isNull);
    expect(SamsungTvInfo.parse(_tv, '[]'), isNull);
  });

  test('the reason of a refusal is read from the TV', () {
    SamsungTvRefusal why(String? json, [List<String> phone = const [_phone]]) =>
        SamsungTvInstall.refusal(
          _tv,
          json == null ? null : SamsungTvInfo.parse(_tv, json),
          phone,
        );
    expect(why(_info(mode: '0')), SamsungTvRefusal.developerModeOff);
    expect(why(_info(ip: '192.168.1.99')), SamsungTvRefusal.otherHostIp);
    expect(why(_info()), SamsungTvRefusal.notRestarted);
    expect(why(_info(), ['10.0.0.5']), SamsungTvRefusal.otherNetwork);
    expect(why(null), SamsungTvRefusal.unknown);
    expect(why(_info(), const []), SamsungTvRefusal.unknown);
  });

  testWidgets('finds the TV, shows the address to enter and installs', (
    tester,
  ) async {
    await open(tester);
    expect(find.text(_phone), findsOneWidget);
    expect(find.text('Salon • UE55'), findsOneWidget);
    expect(find.textContaining('Geliştirici modu açık'), findsOneWidget);
    await tester.tap(find.text('Kur'));
    status = {'step': 'sign_in', 'running': true};
    await tick(tester);
    expect(starts, [
      {
        'host': _tv,
        'replace': false,
        'model': 'UE55',
        'resolution': '3840x2160',
      },
    ]);
    expect(find.text('Samsung girişi bekleniyor…'), findsOneWidget);
    status = {
      'step': 'done',
      'running': false,
      'version': '1.1.1',
      'installed': true,
    };
    await tick(tester);
    expect(
      find.textContaining('Kuruldu: TV uygulamamız (1.1.1)'),
      findsOneWidget,
    );
    expect(find.text('Tamam'), findsOneWidget);
  });

  testWidgets('a refusal names what to change on the TV', (tester) async {
    body = _info(ip: '192.168.1.99');
    await open(tester);
    expect(
      find.textContaining('Host PC IP başka bir cihazın: 192.168.1.99'),
      findsOneWidget,
    );
    await tester.tap(find.text('Kur'));
    status = {'step': 'failed', 'running': false, 'error': 'unreachable'};
    await tick(tester);
    await tester.pump();
    expect(
      find.textContaining(
        'TV’deki Host PC IP 192.168.1.99, bu telefonun adresi ise $_phone.',
      ),
      findsOneWidget,
    );
    expect(find.text('Sorun bildir'), findsOneWidget);
    expect(find.text('Eskisini kaldır ve kur'), findsNothing);
  });

  testWidgets('the old copy is removed only with its own button', (
    tester,
  ) async {
    await open(tester);
    await tester.tap(find.text('Kur'));
    status = {
      'step': 'failed',
      'running': false,
      'error': 'old_copy',
      'detail': 'install failed[118, -12]',
    };
    await tick(tester);
    await tester.tap(find.text('Tekrar dene'));
    await tick(tester);
    await tester.tap(find.text('Eskisini kaldır ve kur'));
    await tick(tester);
    expect(starts.map((call) => (call as Map)['replace']), [
      false,
      false,
      true,
    ]);
  });

  testWidgets('cancelling returns to the start', (tester) async {
    await open(tester);
    await tester.tap(find.text('Kur'));
    status = {'step': 'installing', 'running': true};
    await tick(tester);
    await tester.tap(find.text('İptal'));
    await tick(tester);
    expect(cancels, 1);
    expect(find.text('Kur'), findsOneWidget);
    expect(find.byIcon(Icons.error_outline_rounded), findsNothing);
  });

  testWidgets('the phone’s own address and half an address are refused', (
    tester,
  ) async {
    SamsungTvInstall.scan = (_) async => [];
    await open(tester);
    expect(find.textContaining('Samsung TV bulunamadı'), findsOneWidget);
    for (final text in ['192.168.1.', _phone]) {
      await tester.enterText(find.byType(TextField), text);
      await tester.tap(find.text('Kur'));
      await tester.pump();
    }
    expect(starts, isEmpty);
  });

  testWidgets('the address is asked only when the TV is not listed', (
    tester,
  ) async {
    await open(tester);
    expect(find.byType(TextField), findsNothing);
    await tester.tap(find.text('TV’m listede yok'));
    await tester.pump();
    expect(find.byType(TextField), findsOneWidget);
  });

  testWidgets('an install that is still running is shown again', (
    tester,
  ) async {
    status = {'step': 'installing', 'running': true};
    // The progress bar never settles.
    tester.view.physicalSize = const Size(320, 5200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(const MaterialApp(home: SamsungTvInstallScreen()));
    await tick(tester);
    expect(find.byIcon(Icons.close_rounded), findsOneWidget);
    status = {'step': 'done', 'running': false, 'version': '1.1.1'};
    await tick(tester);
  });

  testWidgets('every language fits a small phone with large text', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 640);
    for (final language in ['tr', 'en', 'ar', 'fa', 'hu', 'th', 'vi', 'id', 'cs', 'uk']) {
      status = {'step': 'idle', 'running': false};
      await tester.pumpWidget(const SizedBox());
      await open(tester, language: language, scale: 1.5);
      expect(tester.takeException(), isNull, reason: language);
      for (final error in [
        'unreachable',
        'too_old',
        'login_failed',
        'certificate_failed',
        'not_enough_space',
        'certificate_mismatch',
        'certificate_rejected',
        'tv_clock_wrong',
        'package_blocked',
        'connection_lost',
        'old_copy',
        'foreign_app',
        'install_failed',
      ]) {
        await tester.tap(find.byIcon(Icons.system_update_tv_rounded));
        status = {'step': 'failed', 'running': false, 'error': error};
        await tick(tester);
        await tester.pump();
        expect(tester.takeException(), isNull, reason: '$language $error');
        if (language != 'tr') {
          final turkish = find.byWidgetPredicate(
            (widget) =>
                widget is Text && RegExp('[ğışİ]').hasMatch(widget.data ?? ''),
          );
          expect(turkish, findsNothing, reason: '$language $error');
        }
      }
    }
  });
}
