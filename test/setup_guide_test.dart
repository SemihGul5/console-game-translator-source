import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/screens/psn_login_screen.dart';
import 'package:gametranslate/screens/setup_guide_screen.dart';
import 'package:gametranslate/services/lan_tv_address.dart';
import 'package:gametranslate/services/ps5_account_hint.dart';
import 'package:gametranslate/services/setup_progress.dart';
import 'package:gametranslate/services/tv_output_service.dart';

const _channel = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _events = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_events',
);
const _launcher = MethodChannel('plugins.flutter.io/url_launcher');
const _redirect = 'https://remoteplay.dl.playstation.net/remoteplay/redirect';

/// The phone, Sony and the PS5 as the guide sees them.
class _World {
  List<bool>? ticks;
  bool accountLinked = false;
  bool appHasSignInPage = true;
  String signInEnd = 'redirect';
  bool registrationFails = false;
  bool languagesFail = false;
  String? clipboard;
  Uri? browser;
  TvOutputKind? smartTv;
  final calls = <String>[];
  final exchanged = <String>[];
  Map<Object?, Object?>? registered;
  List<String> tvs = const [];
  (String, String)? tv;
  int forgotten = 0;
  bool signedIn = true;
  String? signInProblem;
  SetupGuideExit? exit;
  bool closed = false;
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late _World world;
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  setUp(() {
    world = _World();
    TvOutputService.instance.kind = TvOutputKind.android;
    Ps5AccountHint.instance.clear();
    messenger.setMockMethodCallHandler(_channel, (call) async {
      world.calls.add(call.method);
      switch (call.method) {
        case 'getSetupChecklist':
          return world.ticks;
        case 'saveSetupChecklist':
          world.ticks = (call.arguments as List).cast<bool>();
          return true;
        case 'getPsnAccountIdState':
          return world.accountLinked;
        case 'openPsnSignIn':
          if (!world.appHasSignInPage) throw MissingPluginException();
          final state = Uri.parse(
            (call.arguments as Map)['url'] as String,
          ).queryParameters['state'];
          return {
            'end': world.signInEnd,
            if (world.signInEnd == 'redirect')
              'url': '$_redirect?code=the-code&state=$state',
          };
        case 'exchangePsnCode':
          world.exchanged.add((call.arguments as Map)['code'] as String);
          world.accountLinked = true;
          return true;
        case 'registerPs5':
          world.registered = call.arguments as Map;
          if (world.registrationFails) {
            throw PlatformException(
              code: 'INVALID_PIN',
              message: 'PIN kodu geçersiz.',
            );
          }
          return {'status': 'success', 'host': '1', 'nickname': 'Salon PS5'};
      }
      return null;
    });
    messenger.setMockMethodCallHandler(_events, (_) async => null);
    messenger.setMockMethodCallHandler(_launcher, (call) async {
      if (call.method == 'launch') {
        world.browser = Uri.parse((call.arguments as Map)['url'] as String);
      }
      return true;
    });
    messenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method != 'Clipboard.getData') return null;
      return world.clipboard == null ? null : {'text': world.clipboard};
    });
  });

  tearDown(() {
    for (final channel in [
      _channel,
      _events,
      _launcher,
      SystemChannels.platform,
    ]) {
      messenger.setMockMethodCallHandler(channel, null);
    }
  });

  /// Searching pages spin for ever, so nothing here waits for them to settle.
  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 6; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  Future<void> open(
    WidgetTester tester, {
    bool ps5Ready = false,
    bool tvReady = false,
    bool languagesReady = true,
    bool openAccount = false,
    String? gameTitle,
    String language = 'tr',
  }) async {
    final guide = SetupGuideScreen(
      ps5Ready: ps5Ready,
      tvReady: tvReady,
      languagesReady: languagesReady,
      openAccount: openAccount,
      languages: 'English → Türkçe',
      gameTitle: gameTitle,
      actions: SetupGuideActions(
        selectConsole: (_) async => true,
        setUpXbox: () async => true,
        forgetPs5: () async {
          world.forgotten++;
          world.accountLinked = false;
          return true;
        },
        findAndroidTvs: () async => world.tvs,
        connectAndroidTv: (_, address, code) async => world.tv = (address, code),
        setUpSmartTv: (kind) async {
          world.smartTv = kind;
          return true;
        },
        prepareLanguages: () async => !world.languagesFail,
        needsSignIn: () => !world.signedIn,
        signIn: (_) async {
          if (world.signInProblem == null) world.signedIn = true;
          return world.signInProblem;
        },
      ),
    );
    await tester.pumpWidget(
      MaterialApp(
        key: UniqueKey(),
        debugShowCheckedModeBanner: false,
        locale: Locale(language),
        supportedLocales: [Locale(language)],
        localizationsDelegates: const [
          AppLocalizations.delegate,
          ...GlobalMaterialLocalizations.delegates,
        ],
        theme: ThemeData(brightness: Brightness.dark),
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () async {
              world.exit = await Navigator.of(context).push<SetupGuideExit>(
                MaterialPageRoute(builder: (_) => guide),
              );
              world.closed = true;
            },
            child: const Text('home'),
          ),
        ),
      ),
    );
    await tester.tap(find.text('home'));
    await settle(tester);
  }

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.pump();
    await tester.tap(finder);
    await settle(tester);
  }

  Future<void> discover(WidgetTester tester, List<Map<String, String>> hosts) =>
      tester.binding.defaultBinaryMessenger.handlePlatformMessage(
        _events.name,
        const StandardMethodCodec().encodeSuccessEnvelope({
          'type': 'discovery',
          'hosts': hosts,
        }),
        (_) {},
      );

  const consoleFound = [
    {'host': '192.168.1.8', 'nickname': 'Salon PS5', 'state': 'READY'},
  ];

  test('steps follow what is ready; saved ticks add only the rest', () {
    const nothing = SetupState();
    expect(nothing.steps, hasLength(5));
    expect(nothing.next, SetupStep.account);
    expect(const SetupState(accountLinked: true).next, SetupStep.addToPs5);
    expect(const SetupState(consoleReady: true).doneCount, 3);
    expect(const SetupState(tvReady: true).doneCount, 1);
    expect(
      const SetupState(
        consoleReady: true,
        tvReady: true,
        languagesReady: true,
      ).complete,
      isTrue,
    );
    // Begun with this guide: it stays until a translation has started.
    SetupState begun({required bool finished}) => SetupState(
      consoleReady: true,
      tvReady: true,
      languagesReady: true,
      progress: SetupProgress(tv: TvOutputKind.android, finished: finished),
    );
    expect(begun(finished: false).doneCount, 4);
    expect(begun(finished: false).next, SetupStep.finish);
    expect(begun(finished: true).complete, isTrue);
    const xbox = SetupState(xbox: true, consoleReady: true);
    expect(xbox.steps, hasLength(3));
    expect(xbox.next, SetupStep.tv);
    // An account that is gone takes "added to the PS5" with it.
    expect(
      const SetupState(progress: SetupProgress(addedToPs5: true)).doneCount,
      0,
    );
  });

  test('progress is kept, and the old guide\'s ticks are understood', () {
    for (final tv in TvOutputKind.values) {
      final read = SetupProgress.fromTicks(
        SetupProgress(addedToPs5: true, tv: tv).toTicks(),
      );
      // Our LG app is a choice within LG, not a TV of its own.
      expect(
        (read.addedToPs5, read.finished, read.tv),
        (true, false, tv.brand),
      );
    }
    final old = SetupProgress.fromTicks(List.filled(8, true));
    expect((old.addedToPs5, old.finished, old.tv), (false, true, null));
    expect(SetupProgress.fromTicks(const []).finished, isFalse);
  });

  test('the account hint needs two closes by the PS5 close together', () {
    final hint = Ps5AccountHint();
    final start = DateTime(2026);
    const reason = 'Remote has disconnected from Stream Connection';
    hint.closed('Unknown Session Request Error', now: start);
    hint.closed(reason, now: start);
    expect(hint.value, isFalse);
    hint.closed(reason, now: start.add(const Duration(hours: 1)));
    expect(hint.value, isFalse);
    hint.closed(reason, now: start.add(const Duration(minutes: 62)));
    expect(hint.value, isTrue);
    hint.clear();
    expect(hint.value, isFalse);
  });

  testWidgets('a new user goes from the questions to starting the translation', (
    tester,
  ) async {
    await open(tester);
    expect(find.text('Cihazlarını seç'), findsOneWidget);
    await tap(tester, find.text('Başla'));

    expect(find.text('Adım 1 / 5'), findsOneWidget);
    expect(find.textContaining('Ana hesabını bağlama.'), findsOneWidget);
    await tap(tester, find.text('Sony ile giriş yap'));
    expect(world.exchanged, ['the-code']);

    expect(find.text('Bu hesabı PS5’e ekle'), findsOneWidget);
    await tap(tester, find.text('Ekledim'));

    expect(find.text('PS5 aranıyor…'), findsOneWidget);
    expect(world.calls, contains('startDiscovery'));
    await discover(tester, consoleFound);
    await tester.pump();
    expect(find.text('Salon PS5'), findsOneWidget);
    await tester.enterText(
      find.byKey(const ValueKey('setup-ps5-code')),
      '12345678',
    );
    await tester.pump();
    await tap(tester, find.text('Eşleştir'));
    expect(world.registered, {'host': '192.168.1.8', 'pin': '12345678'});
    expect(world.calls, contains('stopDiscovery'));

    expect(find.text('Adım 4 / 5'), findsOneWidget);
    expect(find.text('TV aranıyor…'), findsOneWidget);
    world.tvs = ['wss://192.168.1.9:43823'];
    await tester.pump(const Duration(seconds: 6));
    await tester.pump();
    expect(find.text('192.168.1.9'), findsOneWidget);
    await tester.enterText(
      find.byKey(const ValueKey('setup-tv-code')),
      '123456',
    );
    await tester.pump();
    await tap(tester, find.text('TV’yi bağla'));
    expect(world.tv, ('wss://192.168.1.9:43823', '123456'));

    expect(find.text('Oyununu seç ve başla'), findsOneWidget);
    expect(find.textContaining('ana hesabına geç'), findsOneWidget);
    expect(find.text('Dil paketi hazır'), findsOneWidget);
    await tap(tester, find.text('Çeviriyi başlat'));
    expect(world.exit, SetupGuideExit.startTranslation);
    // Only a translation that really starts ends the setup.
    expect(SetupProgress.fromTicks(world.ticks).finished, isFalse);
  });

  testWidgets('it resumes at the first open step, and Back goes one back', (
    tester,
  ) async {
    world
      ..accountLinked = true
      ..ticks = const SetupProgress(tv: TvOutputKind.lg).toTicks();
    await open(tester);
    expect(find.text('Adım 2 / 5'), findsOneWidget);
    await tap(tester, find.text('Geri'));
    expect(find.text('Hesap bağlandı'), findsOneWidget);
    await tap(tester, find.text('Geri'));
    expect(find.text('Cihazlarını seç'), findsOneWidget);
  });

  testWidgets('LG: the guide offers both modes and opens the chosen one', (
    tester,
  ) async {
    world
      ..accountLinked = true
      ..ticks = const SetupProgress(
        addedToPs5: true,
        tv: TvOutputKind.lg,
      ).toTicks();
    for (final (choice, kind) in [
      (null, TvOutputKind.lg),
      ('setup-lg-app', TvOutputKind.lgApp),
    ]) {
      await open(tester, ps5Ready: true);
      expect(find.text('Bildirim modu'), findsOneWidget);
      expect(find.text('TV uygulaması (Beta)'), findsOneWidget);
      if (choice != null) await tap(tester, find.byKey(ValueKey(choice)));
      await tap(tester, find.byType(FilledButton));
      expect(world.smartTv, kind);
    }
  });

  testWidgets('a closed Sony page changes nothing', (tester) async {
    world.signInEnd = 'cancelled';
    await open(tester);
    await tap(tester, find.text('Başla'));
    await tap(tester, find.text('Sony ile giriş yap'));
    expect(find.text('Adım 1 / 5'), findsOneWidget);
    expect(world.exchanged, isEmpty);
  });

  for (final (name, prepare) in <(String, void Function(_World))>[
    ('no page in the app', (w) => w.appHasSignInPage = false),
    ('Google', (w) => w.signInEnd = 'google'),
  ]) {
    testWidgets('$name: the browser is used and its address is taken', (
      tester,
    ) async {
      prepare(world);
      await open(tester);
      await tap(tester, find.text('Başla'));
      await tap(tester, find.text('Sony ile giriş yap'));
      expect(find.byType(PsnLoginScreen), findsOneWidget);
      expect(
        find.text('Google ile giriş yalnız tarayıcıda çalışır.'),
        name == 'Google' ? findsOneWidget : findsNothing,
      );

      await tap(tester, find.text('Yapıştır ve devam et'));
      expect(find.textContaining('Panoda yapıştırılacak'), findsOneWidget);
      await tap(tester, find.text('Sony sayfasını aç'));
      final state = world.browser!.queryParameters['state'];
      expect(world.browser!.host, 'auth.api.sonyentertainmentnetwork.com');
      expect(world.browser!.queryParameters['request_locale'], 'tr_TR');

      // Another sign-in's address is refused.
      world.clipboard = '$_redirect?code=old&state=other';
      await tap(tester, find.text('Yapıştır ve devam et'));
      expect(find.textContaining('adresi değil'), findsOneWidget);
      expect(world.exchanged, isEmpty);

      // Coming back with the right one goes on without a tap.
      world.clipboard = '$_redirect?code=from-browser&state=$state';
      for (final one in [
        AppLifecycleState.inactive,
        AppLifecycleState.hidden,
        AppLifecycleState.paused,
        AppLifecycleState.hidden,
        AppLifecycleState.inactive,
        AppLifecycleState.resumed,
      ]) {
        tester.binding.handleAppLifecycleStateChanged(one);
      }
      await settle(tester);
      expect(world.exchanged, ['from-browser']);
      expect(find.text('Bu hesabı PS5’e ekle'), findsOneWidget);
    });
  }

  testWidgets('a refused PS5 code stays on the page and says why', (
    tester,
  ) async {
    world
      ..accountLinked = true
      ..registrationFails = true
      ..ticks = const SetupProgress(
        addedToPs5: true,
        tv: TvOutputKind.android,
      ).toTicks();
    await open(tester);
    await tester.enterText(
      find.byKey(const ValueKey('setup-ps5-code')),
      '12345678',
    );
    await tester.pump();
    // No console yet: the button waits.
    expect(
      tester.widget<FilledButton>(find.byType(FilledButton).last).onPressed,
      isNull,
    );
    await discover(tester, [
      ...consoleFound,
      {'host': '192.168.1.7', 'nickname': 'Oda', 'state': 'STANDBY'},
    ]);
    await tester.pump();
    expect(find.text('Uyku modunda, PS5’i aç'), findsOneWidget);
    await tap(tester, find.text('Oda'));
    await tap(tester, find.text('Eşleştir'));
    expect(world.registered!['host'], '192.168.1.7');
    expect(find.text('PIN kodu geçersiz. (INVALID_PIN)'), findsOneWidget);
    expect(find.text('Adım 3 / 5'), findsOneWidget);
  });

  testWidgets('the PS5 address by hand starts with the home network', (
    tester,
  ) async {
    final original = LanTvAddress.listInterfaces;
    addTearDown(() => LanTvAddress.listInterfaces = original);
    LanTvAddress.listInterfaces = () async => [_Wifi()];
    world
      ..accountLinked = true
      ..ticks = const SetupProgress(
        addedToPs5: true,
        tv: TvOutputKind.android,
      ).toTicks();
    await open(tester);
    await tap(tester, find.text('PS5 adresini elle yaz'));
    expect(find.widgetWithText(TextField, '192.168.1.'), findsOneWidget);
    await tester.enterText(
      find.widgetWithText(TextField, '192.168.1.'),
      '192.168.1.50',
    );
    await tester.enterText(
      find.byKey(const ValueKey('setup-ps5-code')),
      '12345678',
    );
    await tester.pump();
    await tap(tester, find.text('Eşleştir'));
    expect(world.registered!['host'], '192.168.1.50');
  });

  testWidgets('another account removes the PS5 first', (tester) async {
    world.accountLinked = true;
    await open(tester, ps5Ready: true, tvReady: true, openAccount: true);
    await tap(tester, find.text('Başka hesap bağla'));
    expect(world.forgotten, 1);
    expect(world.exchanged, ['the-code']);
    expect(find.text('Adım 2 / 5'), findsOneWidget);
  });

  testWidgets('a failed language pack can be tried again', (tester) async {
    world.languagesFail = true;
    await open(tester, ps5Ready: true, tvReady: true, languagesReady: false);
    expect(find.textContaining('indirilemedi'), findsOneWidget);
    world.languagesFail = false;
    await tap(tester, find.textContaining('indirilemedi'));
    expect(find.text('Dil paketi hazır'), findsOneWidget);
    await tap(tester, find.byKey(const ValueKey('setup-choose-game')));
    expect(world.exit, SetupGuideExit.chooseGame);
  });

  testWidgets('signing in comes before choosing a game', (tester) async {
    world
      ..ticks = const SetupProgress(tv: TvOutputKind.android).toTicks()
      ..signedIn = false
      ..signInProblem = 'Google hesabına giriş yapılamadı. Tekrar dene.';
    await open(tester, ps5Ready: true, tvReady: true);
    expect(find.text('Adım 5 / 5'), findsOneWidget);
    await tap(tester, find.byKey(const ValueKey('setup-choose-game')));
    expect(world.exit, isNull);
    expect(find.text(world.signInProblem!), findsOneWidget);

    world.signInProblem = null;
    await tap(tester, find.byKey(const ValueKey('setup-sign-in')));
    expect(find.text('Giriş yapıldı'), findsOneWidget);
    await tap(tester, find.byKey(const ValueKey('setup-choose-game')));
    expect(world.exit, SetupGuideExit.chooseGame);

    // Back with the game: signed in, chosen, and ready to start.
    await open(tester, ps5Ready: true, tvReady: true, gameTitle: 'GTA VI');
    expect(find.text('GTA VI'), findsOneWidget);
    expect(find.byKey(const ValueKey('setup-sign-in')), findsNothing);
    expect(find.text('Çeviriyi başlat'), findsOneWidget);
  });

  testWidgets('a working setup looked at again stays finished', (tester) async {
    await open(tester, ps5Ready: true, tvReady: true);
    await tap(tester, find.byKey(const ValueKey('setup-guide-help')));
    await tap(tester, find.text('Konsolu veya TV’yi değiştir'));
    await tap(tester, find.text('Başla'));
    expect(SetupProgress.fromTicks(world.ticks).finished, isTrue);
  });

  for (final language in ['tr', 'en', 'ar', 'fa', 'hu', 'th', 'vi', 'id', 'cs', 'uk']) {
    for (final (size, scale) in [
      (const Size(320, 568), 1.6),
      (const Size(390, 844), 1.0),
    ]) {
      testWidgets('every page fits: $language $size x$scale', (tester) async {
        tester.view
          ..physicalSize = size
          ..devicePixelRatio = 1;
        tester.platformDispatcher.textScaleFactorTestValue = scale;
        addTearDown(tester.view.reset);
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        await _loadFonts();

        Future<void> page(String name) async {
          expect(tester.takeException(), isNull, reason: name);
          await _capture(tester, '$language-${size.width.toInt()}-$name');
        }

        await open(tester, language: language);
        await page('0-sorular');
        final primary = find.byType(FilledButton);
        await tap(tester, primary);
        await page('1-hesap');
        await tap(tester, find.byKey(const ValueKey('setup-guide-help')));
        await page('1-yardim');
        tester.state<NavigatorState>(find.byType(Navigator)).pop();
        await settle(tester);
        await tap(tester, primary);
        await page('2-ekle');
        await tap(tester, primary);
        await discover(tester, consoleFound);
        await settle(tester);
        await page('3-kod');
        await tester.enterText(
          find.byKey(const ValueKey('setup-ps5-code')),
          '12345678',
        );
        await tester.pump();
        await tap(tester, primary);
        await page('4-tv');
        world.ticks = const SetupProgress(
          addedToPs5: true,
          tv: TvOutputKind.lg,
        ).toTicks();
        await open(tester, language: language, ps5Ready: true);
        expect(find.byKey(const ValueKey('setup-lg-app')), findsOneWidget);
        await page('4-tv-lg');
        if (language != 'tr') {
          expect(find.textContaining(RegExp('[ğışİ]')), findsNothing);
        }
        world.signedIn = false;
        await open(tester, language: language, ps5Ready: true, tvReady: true);
        await page('5-bitti');
      });
    }
  }
}

class _Wifi implements NetworkInterface {
  @override
  String get name => 'en0';
  @override
  int get index => 1;
  @override
  List<InternetAddress> get addresses => [InternetAddress('192.168.1.5')];
}

final _shots = Platform.environment['SETUP_GUIDE_SHOTS'];

Future<void> _loadFonts() async {
  if (_shots == null) return;
  for (final (family, file) in [
    ('Roboto', 'C:/Windows/Fonts/segoeui.ttf'),
    ('MaterialIcons', '${Platform.environment['MATERIAL_ICONS']}'),
  ]) {
    final loader = FontLoader(family)
      ..addFont(
        Future.value(ByteData.sublistView(File(file).readAsBytesSync())),
      );
    await loader.load();
  }
}

/// Pictures of every page when SETUP_GUIDE_SHOTS names a folder.
Future<void> _capture(WidgetTester tester, String name) async {
  if (_shots == null) return;
  await expectLater(
    find.byType(MaterialApp),
    matchesGoldenFile(Uri.file('$_shots/$name.png', windows: true)),
  );
}
