import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/messages_en.dart';
import 'package:gametranslate/main.dart';
import 'package:gametranslate/screens/xbox_setup_screen.dart';
import 'package:gametranslate/services/access_service.dart';
import 'package:gametranslate/services/xbox_service.dart';
import 'package:gametranslate/widgets/console_tabs.dart';
import 'package:gametranslate/widgets/problem_report.dart';
import 'package:gametranslate/widgets/subscription_offer_card.dart';

import 'support/offline_game_catalog.dart';
import 'support/turkish_test_app.dart';

const _xbox = MethodChannel('com.abrebostudio.consolegametranslator/xbox');
const _report = MethodChannel(
  'com.abrebostudio.consolegametranslator/problem_report',
);
const _ps5 = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _launcher = MethodChannel('plugins.flutter.io/url_launcher');
const _console = {
  'id': 'A',
  'name': 'Salon',
  'model': 'XboxSeriesX',
  'ready': true,
};

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late Map<String, Object?> state;
  late List<MethodCall> calls;
  late List<Object?> found;
  final mails = <Uri>[];
  var mailApp = true;

  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  Future<void> native(String method, Object? arguments) =>
      messenger.handlePlatformMessage(
        _xbox.name,
        const StandardMethodCodec().encodeMethodCall(
          MethodCall(method, arguments),
        ),
        (_) {},
      );

  setUp(() {
    state = {
      'enabled': true,
      'selected': false,
      'signedIn': false,
      'playAudio': true,
      'console': null,
    };
    calls = [];
    found = [_console];
    mails.clear();
    mailApp = true;
    messenger.setMockMethodCallHandler(_xbox, (call) async {
      calls.add(call);
      switch (call.method) {
        case 'state':
          return state;
        case 'select':
          state['selected'] = (call.arguments as Map)['xbox'];
        case 'signIn':
          return {'code': 'ABCD1234', 'url': 'https://www.microsoft.com/link'};
        case 'consoles':
          return found;
        case 'chooseConsole':
          state['console'] = call.arguments;
        case 'signOut':
          state['signedIn'] = false;
          state['console'] = null;
      }
      return null;
    });
    messenger.setMockMethodCallHandler(_ps5, (_) async => null);
    messenger.setMockMethodCallHandler(_launcher, (call) async {
      if (call.method == 'launch') {
        mails.add(Uri.parse((call.arguments as Map)['url'] as String));
      }
      return mailApp;
    });
    messenger.setMockMethodCallHandler(
      _report,
      (_) async => {
        'app': '1.5.0+39',
        'device': 'Test, Android 16',
        'console': 'xbox',
        'log': 'satır 1\nsatır 2 & son',
      },
    );
    messenger.setMockMethodCallHandler(
      SystemChannels.platform,
      (_) async => null,
    );
  });
  tearDown(() async {
    // The service lives as long as the app: back to "PS5 only".
    state = {'enabled': false};
    await XboxService.instance.load();
    XboxService.instance.clearProblem();
    for (final channel in [
      _xbox,
      _report,
      _ps5,
      _launcher,
      SystemChannels.platform,
    ]) {
      messenger.setMockMethodCallHandler(channel, null);
    }
  });

  Future<void> openHome(WidgetTester tester) async {
    tester.platformDispatcher.localesTestValue = const [Locale('tr')];
    addTearDown(tester.platformDispatcher.clearLocalesTestValue);
    await tester.runAsync(() => offlineGameCatalog.loadCatalog());
    await tester.pumpWidget(GameTranslateApp(gameCatalog: offlineGameCatalog));
    await tester.pump(const Duration(milliseconds: 1100));
    await tester.pumpAndSettle();
  }

  testWidgets('switched off remotely the home page is the PS5 one', (
    tester,
  ) async {
    state['enabled'] = false;
    state['selected'] = true;
    await openHome(tester);
    expect(find.byType(ConsoleTabs), findsNothing);
    expect(find.text('PlayStation 5'), findsOneWidget);
    expect(find.text('PS5’i kur'), findsOneWidget);
    expect(find.textContaining('Xbox'), findsNothing);
  });

  testWidgets('the tabs change the card in its place, PS5 comes first', (
    tester,
  ) async {
    await openHome(tester);
    expect(find.byType(ConsoleTabs), findsOneWidget);
    expect(find.text('PlayStation 5'), findsOneWidget);
    await tester.ensureVisible(find.byType(ConsoleTabs));
    await tester.pumpAndSettle();
    await tester.tap(find.text('BETA'));
    await tester.pumpAndSettle();
    expect(calls.last.method, 'select');
    expect(find.text('PlayStation 5'), findsNothing);
    expect(find.text('Xbox’ı kur'), findsOneWidget);
    expect(
      find.text('Xbox desteği yeni. Sorun yaşarsan bize bildir.'),
      findsOneWidget,
    );
    await tester.tap(find.text('PS5'));
    await tester.pumpAndSettle();
    expect(find.text('PlayStation 5'), findsOneWidget);
    expect(find.text('Xbox’ı kur'), findsNothing);
  });

  testWidgets('a final problem tells what to do and is reported by e-mail', (
    tester,
  ) async {
    state.addAll({'selected': true, 'signedIn': true, 'console': _console});
    await openHome(tester);
    expect(find.text('Xbox hazır • Salon'), findsOneWidget);
    // Still trying by itself: nothing to report yet.
    await native('problem', {'problem': 'NO_PICTURE', 'final': false});
    await tester.pumpAndSettle();
    expect(find.textContaining('Yeniden bağlanılıyor'), findsOneWidget);
    expect(find.text('Sorun bildir'), findsNothing);
    await native('problem', {
      'problem': 'STOPPED_SERVICE_NOT_READY',
      'code': '0x8007139F',
      'final': true,
    });
    await tester.pumpAndSettle();
    expect(
      find.textContaining('Xbox uzaktan oynatmayı başlatamadı.'),
      findsOneWidget,
    );
    await tester.ensureVisible(find.text('Sorun bildir'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Sorun bildir'));
    await tester.pumpAndSettle();
    expect(mails, isEmpty, reason: 'the user agrees first');
    await tester.tap(find.text('E-postayı aç'));
    await tester.pumpAndSettle();
    expect(mails.single.path, 'abrebostudio@gmail.com');
    final mail = mails.single.queryParameters;
    expect(mail['subject'], 'Sorun bildirimi');
    expect(
      mail['body'],
      endsWith(
        'STOPPED_SERVICE_NOT_READY 0x8007139F\n'
        '1.5.0+39 • Test, Android 16 • xbox\nsatır 1\nsatır 2 & son',
      ),
    );
  });

  testWidgets('the profile entry puts what the user wrote in the e-mail', (
    tester,
  ) async {
    await tester.pumpWidget(
      const TurkishTestApp(home: Scaffold(body: ProblemReportEntry())),
    );
    await tester.tap(find.text('Sorun bildir'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('E-postayı aç'));
    await tester.pumpAndSettle();
    expect(mails, isEmpty, reason: 'an empty report helps nobody');
    await tester.enterText(find.byType(TextField), ' Ses gelmiyor ');
    await tester.pump();
    await tester.tap(find.text('E-postayı aç'));
    await tester.pumpAndSettle();
    expect(
      mails.single.queryParameters['body'],
      startsWith('Ne oldu?\nSes gelmiyor\n\n---\n1.5.0+39'),
    );
  });

  testWidgets('without an e-mail app the report can be copied', (tester) async {
    mailApp = false;
    await tester.pumpWidget(
      const TurkishTestApp(
        home: Scaffold(body: ProblemReportButton(problem: 'BUSY')),
      ),
    );
    await tester.tap(find.text('Sorun bildir'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('E-postayı aç'));
    await tester.pumpAndSettle();
    expect(find.text('abrebostudio@gmail.com'), findsOneWidget);
    expect(find.textContaining('satır 2 & son'), findsOneWidget);
  });

  testWidgets('sign-in shows the code, then the only console is chosen', (
    tester,
  ) async {
    await XboxService.instance.load();
    await tester.pumpWidget(const TurkishTestApp(home: XboxSetupScreen()));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Microsoft ile giriş yap'));
    // The waiting circle never settles.
    for (var i = 0; i < 10; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
    expect(find.text('ABCD1234'), findsOneWidget);
    expect(find.textContaining('www.microsoft.com/link'), findsOneWidget);
    state['signedIn'] = true;
    await native('signInFinished', <String, Object?>{'error': null});
    await tester.pumpAndSettle();
    expect(XboxService.instance.ready, isTrue);
    expect(XboxService.instance.console!.name, 'Salon');
    expect(find.text('Oyun sesini telefonda çal'), findsOneWidget);
  });

  testWidgets('an account without an Xbox and an expired code are explained', (
    tester,
  ) async {
    found = [];
    state['signedIn'] = true;
    await XboxService.instance.load();
    await tester.pumpWidget(const TurkishTestApp(home: XboxSetupScreen()));
    await tester.pumpAndSettle();
    expect(find.textContaining('Bu hesapta Xbox bulunamadı.'), findsOneWidget);
    state['signedIn'] = false;
    await native('signInFinished', {'error': 'CODE_EXPIRED'});
    await tester.pumpAndSettle();
    expect(find.text('Kodun süresi doldu. Yeni kod al.'), findsOneWidget);
  });

  testWidgets('signing in again takes the old sign-in problem away', (
    tester,
  ) async {
    state.addAll({'selected': true, 'signedIn': true, 'console': _console});
    await openHome(tester);
    // Microsoft ended the sign-in while the Xbox was being used.
    state['signedIn'] = false;
    await native('problem', {'problem': 'SIGN_IN_REQUIRED', 'final': true});
    await native('changed', null);
    await tester.pumpAndSettle();
    expect(
      find.textContaining('Microsoft girişinin süresi doldu.'),
      findsOneWidget,
    );
    expect(find.text('Xbox’ı kur'), findsOneWidget);
    state['signedIn'] = true;
    await native('signInFinished', <String, Object?>{'error': null});
    await tester.pumpAndSettle();
    expect(find.text('Xbox hazır • Salon'), findsOneWidget);
    expect(find.textContaining('Microsoft girişinin'), findsNothing);
  });

  testWidgets('another account’s Xbox takes the place of the old one', (
    tester,
  ) async {
    state.addAll({'signedIn': true, 'console': _console});
    await XboxService.instance.load();
    // The phone forgets the console of the account that was left.
    found = [
      {..._console, 'id': 'B', 'name': 'Yeni'},
    ];
    state['console'] = null;
    await tester.pumpWidget(const TurkishTestApp(home: XboxSetupScreen()));
    await tester.pumpAndSettle();
    expect(XboxService.instance.console!.id, 'B');
    expect(calls.map((call) => call.method), contains('chooseConsole'));
  });

  testWidgets('of two Xboxes the user chooses, and signs out', (tester) async {
    found = [
      _console,
      {'id': 'B', 'name': 'Oda', 'model': 'XboxOneS', 'ready': false},
    ];
    state['signedIn'] = true;
    await XboxService.instance.load();
    await tester.pumpWidget(const TurkishTestApp(home: XboxSetupScreen()));
    await tester.pumpAndSettle();
    expect(calls.map((call) => call.method), isNot(contains('chooseConsole')));
    expect(find.text('Tamam'), findsNothing);
    expect(find.text('Xbox Series X • Uzaktan oynatma açık'), findsOneWidget);
    expect(find.text('Xbox One S • Uzaktan oynatma kapalı'), findsOneWidget);
    await tester.tap(find.text('Oda'));
    await tester.pumpAndSettle();
    expect(XboxService.instance.console!.id, 'B');
    await tester.scrollUntilVisible(
      find.text('Microsoft hesabından çık'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('Microsoft hesabından çık'));
    await tester.pumpAndSettle();
    expect(XboxService.instance.ready, isFalse);
    expect(find.text('Microsoft ile giriş yap'), findsOneWidget);
  });

  testWidgets('leaving the page ends the waiting sign-in', (tester) async {
    await XboxService.instance.load();
    await tester.pumpWidget(const TurkishTestApp(home: XboxSetupScreen()));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Microsoft ile giriş yap'));
    for (var i = 0; i < 10; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
    await tester.pumpWidget(const SizedBox());
    expect(calls.last.method, 'cancelSignIn');
  });

  testWidgets('a refused change of the console keeps the running one', (
    tester,
  ) async {
    state.addAll({'selected': true, 'signedIn': true, 'console': _console});
    await XboxService.instance.load();
    messenger.setMockMethodCallHandler(_xbox, (call) async {
      if (call.method == 'select') {
        throw PlatformException(code: 'SESSION_BUSY');
      }
      return state;
    });
    await XboxService.instance.select(false);
    expect(XboxService.instance.selected, isTrue);
  });

  testWidgets('a used free trial names the console that is chosen', (
    tester,
  ) async {
    Future<void> show() => tester.pumpWidget(
      TurkishTestApp(
        home: Scaffold(
          body: SubscriptionOfferCard(
            key: UniqueKey(),
            status: const AccessStatus('expired', trialUsedElsewhere: true),
            onViewPlans: () {},
          ),
        ),
      ),
    );
    await XboxService.instance.load();
    await show();
    expect(find.textContaining('Bu PSN hesabı, telefon'), findsOneWidget);
    state['selected'] = true;
    await XboxService.instance.load();
    await show();
    expect(find.textContaining('Bu Xbox hesabı, telefon'), findsOneWidget);
    expect(find.textContaining('PSN'), findsNothing);
  });

  test('without a picture the game is closed before the Xbox', () {
    for (final name in ['STOPPED_NO_PICTURE', 'STOPPED_STUCK_PICTURE']) {
      final text = XboxProblem(name).text;
      final game = text.indexOf('Oyunu tamamen kapatıp yeniden aç');
      expect(game, greaterThan(0));
      expect(text.indexOf('10 saniye'), greaterThan(game));
    }
  });

  test('the phone’s own Wi-Fi is not blamed on the Xbox', () {
    for (final name in ['DEVICE_NETWORK', 'STOPPED_DEVICE_NETWORK']) {
      final text = XboxProblem(name).text;
      expect(text, contains('Telefonun Wi-Fi bağlantısı'));
      expect(text, isNot(contains('Xbox')));
    }
  });

  testWidgets('the screens fit a small phone with large text', (tester) async {
    tester.view.physicalSize = const Size(320, 640);
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 1.6;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    state.addAll({'signedIn': true, 'console': _console});
    await XboxService.instance.load();
    await tester.pumpWidget(const TurkishTestApp(home: XboxSetupScreen()));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });

  test('only Microsoft pages are opened for the sign-in', () {
    for (final bad in [
      null,
      '',
      'http://www.microsoft.com/link',
      'https://microsoft.com.evil.example/link',
      'https://notmicrosoft.com/link',
    ]) {
      expect(
        XboxService.signInPage(bad).toString(),
        'https://www.microsoft.com/link',
      );
    }
    expect(
      XboxService.signInPage('https://login.live.com/x').host,
      'login.live.com',
    );
  });

  test('every problem the phone can send has its own text in all languages', () {
    // The names come from the phone's own code, so a new one cannot be missed.
    const folder =
        'android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/xbox';
    Iterable<String> read(String file, String type) =>
        RegExp(
              r'^\s*([A-Z][A-Z_]+)\s*[,;(]?|[,{]\s*([A-Z][A-Z_]+)',
              multiLine: true,
            )
            .allMatches(
              RegExp('enum class $type[^{]*\\{([\\s\\S]*?)\\n?\\s*\\}')
                  .firstMatch(File('$folder/$file').readAsStringSync())!
                  .group(0)!
                  .replaceAll(RegExp(r'/\*[\s\S]*?\*/'), ''),
            )
            .map((match) => match.group(1) ?? match.group(2)!);
    final names = [
      ...read('XboxTokens.kt', 'XboxError'),
      for (final stop in read('XboxSessionMachine.kt', 'StopKind'))
        'STOPPED_$stop',
    ];
    expect(names, containsAll(['BUSY', 'NETWORK', 'STOPPED_OTHER']));
    expect(names.length, greaterThan(18));
    for (final name in names) {
      expect(englishMessages.keys, contains(XboxProblem(name).text));
    }
  });
}
