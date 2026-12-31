// Store screenshots (iOS stage 6e): the app's real screens, drawn in a widget test for each platform, size and
// language, with sample state (PS5 ready, TV connected, languages downloaded). Skipped unless asked for:
//
//   flutter test test/store_screenshots_test.dart \
//     --dart-define=STORE_SHOTS_DIR=/abs/out --dart-define=STORE_SHOTS=android:tr,ios-phone:en \
//     --dart-define=RELEASE_UI=true  (debug-only features hidden, as in the release build)
//     --dart-define=STORE_CATALOG_DIR=/abs/catalog  (catalog.json, voice-catalog.json + cover files)
//
// Run it through store-assets/tools/with_system_fonts.sh: flutter test always starts the engine with its box-drawing
// test font, which text without a font family (some buttons, arrows) falls back to; the wrapper starts it with the
// system's fonts instead, as on a device. Each screen is saved as <platform>-<lang>-<scene>.png. Platform views (the Remote Play picture) stay transparent;
// store-assets/tools/store_shots.py puts a sample game scene there.
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:crypto/crypto.dart' as crypto;
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/messages_ar.dart';
import 'package:gametranslate/l10n/messages_en.dart';
import 'package:gametranslate/l10n/messages_hu.dart';
import 'package:gametranslate/l10n/messages_vi.dart';
import 'package:gametranslate/l10n/messages_id.dart';
import 'package:gametranslate/l10n/messages_cs.dart';
import 'package:gametranslate/l10n/messages_uk.dart';
import 'package:gametranslate/l10n/messages_th.dart';
import 'package:gametranslate/main.dart';
import 'package:gametranslate/screens/setup_guide_screen.dart';
import 'package:gametranslate/services/access_service.dart';
import 'package:gametranslate/services/game_translation_catalog.dart';
import 'package:gametranslate/services/tv_subtitle_client.dart';
import 'package:gametranslate/services/voice_pack_service.dart';

import 'support/offline_game_catalog.dart';

const _outDirectory = String.fromEnvironment('STORE_SHOTS_DIR');
const _wanted = String.fromEnvironment('STORE_SHOTS', defaultValue: 'android:tr');
const _catalogDirectory = String.fromEnvironment('STORE_CATALOG_DIR');

const _native = MethodChannel('com.abrebostudio.consolegametranslator/ps5_registration');
const _access = MethodChannel('com.abrebostudio.consolegametranslator/access');
const _events = MethodChannel('com.abrebostudio.consolegametranslator/ps5_events');
const _pipEvents = MethodChannel('com.abrebostudio.consolegametranslator/pip_events');
final _previewKey = GlobalKey();

/// Logical size and pixel ratio of each device class.
const _devices = {
  // Shorter than a phone, so the whole phone (bottom bar included) fits the 1080x1920 Play image.
  'android': (TargetPlatform.android, Size(412, 760), 3.0),
  'ios-phone': (TargetPlatform.iOS, Size(440, 956), 3.0),
  'ios-pad': (TargetPlatform.iOS, Size(820, 1180), 2.0),
};

void main() {
  setUpAll(() async {
    final ios = _wanted.contains('ios');
    final android = _wanted.contains('android');
    if (_outDirectory.isEmpty) return;
    final config = jsonDecode(await File('.dart_tool/package_config.json').readAsString()) as Map;
    final flutterPackage = (config['packages'] as List).cast<Map>().firstWhere((p) => p['name'] == 'flutter');
    final flutterRoot = Directory.fromUri(Uri.parse(flutterPackage['rootUri'] as String)).parent.parent;
    final fonts = '${flutterRoot.path}/bin/cache/artifacts/material_fonts';
    Future<ByteData> bytes(String path) => File(path).readAsBytes().then(ByteData.sublistView);
    // The app asks for "Roboto": Android has it; iOS falls back to its system font (SF), loaded here instead.
    // Off macOS (no SF), iOS shots use Roboto too.
    const sf = '/System/Library/Fonts/SFNS.ttf';
    final roboto = FontLoader('Roboto');
    if (ios && !android && File(sf).existsSync()) {
      roboto.addFont(bytes(sf));
    } else {
      for (final weight in ['regular', 'medium', 'bold', 'black']) {
        roboto.addFont(bytes('$fonts/roboto-$weight.ttf'));
      }
    }
    await roboto.load();
    await (FontLoader('MaterialIcons')..addFont(bytes('$fonts/materialicons-regular.otf'))).load();
  });

  for (final shot in _wanted.split(',')) {
    final parts = shot.split(':');
    final device = parts[0];
    final lang = parts[1];
    testWidgets(
      'store screenshots $device $lang',
      (tester) async {
        try {
          await _shoot(tester, device, lang);
        } finally {
          debugDefaultTargetPlatformOverride = null;
        }
      },
      skip: _outDirectory.isEmpty,
    );
  }
}

Future<void> _shoot(WidgetTester tester, String device, String lang) async {
  final (platform, size, ratio) = _devices[device]!;
  debugDefaultTargetPlatformOverride = platform;
  final ios = platform == TargetPlatform.iOS;
  var running = false;
  // A styled subtitle in its own box (not over the English text), colours from the app's palettes
  // (store_shots.py knows the background colour and opacity: SUBTITLE_BOX).
  Map<Object?, Object?>? subtitles = {
    'backgroundColor': 0xFF00315B,
    'backgroundOpacity': 0.8,
    'textColor': 0xFFFFEB3B,
    'fontSize': 52.0,
    'bold': true,
    'backgroundFitToText': true,
    'ocrRegionSettings': [
      {'ocrCoverEnglish': false},
    ],
    'screenText': true,
    'screenTextMission': false,
    'screenTextHelp': false,
    'screenTextOther': false,
  };
  final voiceDirectory = await _voiceFolder(tester, lang);
  // GTA VI's pack selected: first, ticked. The home screen's dubbing shot selects Mafia: The Old Country, which
  // has dubbing in Turkish and Arabic.
  // The English set shows Spanish, but the games and dubbing of Turkish: the library has no Spanish pack.
  var targetLanguage = const {'tr': 'tr', 'ar': 'ar', 'th': 'th', 'hu': 'hu', 'vi': 'vi', 'id': 'id', 'cs': 'cs', 'uk': 'uk'}[lang] ?? 'es';
  // Indonesian has no pack either, but shows its own language: no game selected.
  String? selectedGame = lang == 'id' ? null : const {'ar': 'gta6-en-ar', 'th': 'gta6-en-th', 'hu': 'gta6-en-hu', 'vi': 'gta6-en-vi', 'cs': '007-first-light-en-cs', 'uk': 'gta6-en-uk'}[lang] ?? 'gta6-en-tr';
  final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  messenger.setMockMethodCallHandler(_native, (call) async {
    switch (call.method) {
      case 'getAppLanguage':
        return lang;
      case 'getTranslationEngine':
        return ios ? 'apple' : 'mlkit';
      case 'isAppleTranslationAvailable':
        return ios;
      case 'getTranslationLanguageModels':
        return [
          {'code': 'en', 'name': 'English', 'downloaded': true},
          {'code': 'tr', 'name': 'Türkçe', 'downloaded': true},
          {'code': 'es', 'name': 'Español', 'downloaded': true},
          {'code': 'ar', 'name': 'العربية', 'downloaded': true},
          {'code': 'th', 'name': 'ไทย', 'downloaded': true},
          {'code': 'hu', 'name': 'Magyar', 'downloaded': true},
          {'code': 'vi', 'name': 'Tiếng Việt', 'downloaded': true},
          {'code': 'id', 'name': 'Bahasa Indonesia', 'downloaded': true},
          {'code': 'cs', 'name': 'Čeština', 'downloaded': true},
          {'code': 'uk', 'name': 'Українська', 'downloaded': true},
          {'code': 'de', 'name': 'Deutsch', 'downloaded': false},
        ];
      case 'getPreferredSourceLanguage':
        return 'en';
      case 'getPreferredTargetLanguage':
        return targetLanguage;
      case 'getSubtitleSettings':
        return {...?subtitles, 'sourceLanguageCode': 'en', 'targetLanguageCode': targetLanguage};
      case 'saveSubtitleSettings':
        subtitles = Map<Object?, Object?>.from(call.arguments as Map);
        return null;
      case 'getSavedConsole':
        return {'host': '192.168.1.50', 'nickname': 'PS5-717'};
      case 'getSessionState':
        return {'active': running, 'connected': running, 'videoReady': running};
      case 'isTranslationForegroundRunning':
        return running;
      case 'getSelectedGameId':
        return selectedGame;
      case 'setGameTranslationMemory':
      case 'activateCachedGameTranslationMemory':
        return {'loaded': true};
      case 'getSetupChecklist':
        return const <bool>[];
      case 'voiceStorageDirectory':
        return voiceDirectory.path;
      case 'getAppInfo':
        return {'version': '1.4.4', 'build': _appBuild, 'privacyUrl': 'https://example.com', 'termsUrl': 'https://example.com'};
      default:
        return null;
    }
  });
  messenger.setMockMethodCallHandler(_access, (call) async {
    if (call.method == 'configuration') return {'configured': false};
    if (call.method == 'status') return {'state': 'premium', 'source': 'subscription'};
    return null;
  });
  messenger.setMockMethodCallHandler(_events, (_) async => null);
  messenger.setMockMethodCallHandler(_pipEvents, (_) async => null);
  messenger.setMockMethodCallHandler(SystemChannels.platform_views, (call) async {
    if (call.method == 'create') return 1;
    if (call.method == 'resize') {
      final arguments = call.arguments as Map;
      return {'width': arguments['width'], 'height': arguments['height']};
    }
    return null;
  });
  addTearDown(() {
    for (final channel in [_native, _access, _events, _pipEvents, SystemChannels.platform_views]) {
      messenger.setMockMethodCallHandler(channel, null);
    }
  });

  final catalog = await _servedCatalog(tester);
  tester.platformDispatcher.localesTestValue = [Locale(lang)];
  addTearDown(tester.platformDispatcher.clearLocalesTestValue);
  tester.view.devicePixelRatio = 1;
  tester.view.physicalSize = size;
  addTearDown(tester.view.resetDevicePixelRatio);
  addTearDown(tester.view.resetPhysicalSize);
  await _connectTv(tester);
  await tester.runAsync(AccessService.instance.readNativeStatus);
  await tester.runAsync(VoicePackService.instance.refresh);
  Future<void> startApp() async {
    await tester.pumpWidget(
      RepaintBoundary(key: _previewKey, child: GameTranslateApp(key: UniqueKey(), gameCatalog: catalog)),
    );
    await tester.pump(const Duration(milliseconds: 1100));
    // The voice catalog (read from the voice folder) decides the Dublaj tab.
    for (var i = 0; i < 4; i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 100)));
      await tester.pumpAndSettle();
    }
    // "OCR areas ready" would cover the screen.
    ScaffoldMessenger.of(tester.element(find.byType(NavigationBar))).clearSnackBars();
    await tester.pumpAndSettle();
  }

  await startApp();

  final name = '$device-$lang';
  final tabs = find.byType(NavigationDestination);
  Future<void> tab(int index) async {
    await tester.tap(tabs.at(index));
    await tester.pumpAndSettle();
  }

  await _capture(tester, '$name-home', ratio);
  if (lang == 'en') {
    targetLanguage = 'tr';
    await startApp();
  }
  await tab(1);
  await _capture(tester, '$name-games', ratio);
  // Home, Games, Dublaj (while the voice catalog has dubbing in the user's languages), Settings, Profile.
  final dubbingShown = tabs.evaluate().length == 5;
  if (dubbingShown) {
    await tab(2);
    await _capture(tester, '$name-dubbing', ratio);
  }
  await tab(dubbingShown ? 3 : 2);
  await _capture(tester, '$name-screen-text', ratio);

  // The subtitle and OCR editors, with Remote Play "connected" so the picture area stays open.
  running = true;
  // The app's Turkish texts are its keys; other languages look them up.
  final messages = const {'en': englishMessages, 'vi': vietnameseMessages, 'id': indonesianMessages, 'cs': czechMessages, 'uk': ukrainianMessages, 'ar': arabicMessages, 'th': thaiMessages, 'hu': hungarianMessages}[lang];
  String tr(String text) => messages?[text] ?? text;
  final appearance = tr('Altyazı görünümü');
  final ocrAreas = tr('OCR alanları');
  Future<void> openEditor(String item) async {
    await tester.tap(find.text(item).first);
    await tester.pumpAndSettle();
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
    await tester.pumpAndSettle();
  }

  Future<void> closeEditor() async {
    await tester.state<NavigatorState>(find.byType(Navigator).first).maybePop();
    await tester.pumpAndSettle();
  }

  // Subtitles: the panel scrolled to the text settings (size, font, colour) under the styled preview.
  await openEditor(appearance);
  final textSection = find.text(tr('Yazı'), skipOffstage: false).first;
  await tester.runAsync(() => Scrollable.ensureVisible(tester.element(textSection)));
  await tester.pumpAndSettle();
  await _capture(tester, '$name-subtitles', ratio);
  await closeEditor();

  // OCR: three areas over the sample scene's quest text, button hint and subtitle (store_shots.py's
  // ocr-scene.png), the subtitle's selected. The app frames only the selected area; store_shots.py draws the
  // other two at these places (OTHER_OCR_AREAS).
  subtitles = {
    ...subtitles!,
    'ocrRegions': [
      {'left': 0.025, 'top': 0.024, 'width': 0.407, 'height': 0.127},
      {'left': 0.751, 'top': 0.373, 'width': 0.228, 'height': 0.127},
      {'left': 0.178, 'top': 0.819, 'width': 0.649, 'height': 0.17},
    ],
  };
  await openEditor(ocrAreas);
  await tester.tap(find.text('OCR 3').first);
  await tester.pumpAndSettle();
  await _capture(tester, '$name-ocr', ratio);
  await closeEditor();
  running = false;

  final navigator = tester.state<NavigatorState>(find.byType(Navigator).first);
  unawaited(
    navigator.push<void>(
      MaterialPageRoute<void>(
        builder: (_) => SetupGuideScreen(
          ps5Ready: true,
          tvReady: true,
          languagesReady: true,
          languages: 'English → ${const {'ar': 'العربية', 'en': 'Español', 'th': 'ไทย', 'hu': 'Magyar', 'vi': 'Tiếng Việt', 'id': 'Bahasa Indonesia', 'cs': 'Čeština', 'uk': 'Українська'}[lang] ?? 'Türkçe'}',
          actions: SetupGuideActions(
            selectConsole: (_) async => true,
            setUpXbox: () async => true,
            forgetPs5: () async => true,
            findAndroidTvs: () async => const [],
            connectAndroidTv: (_, _, _) async {},
            setUpSmartTv: (_) async => true,
            prepareLanguages: () async => true,
            needsSignIn: () => false,
            signIn: (_) async => null,
          ),
        ),
      ),
    ),
  );
  await tester.pumpAndSettle();
  await _capture(tester, '$name-setup', ratio);

  if (VoicePackService.instance.packFor('mafia-old-country', lang) != null) {
    selectedGame = 'mafia-old-country-en-$lang';
    await startApp();
    await _capture(tester, '$name-dubbing-home', ratio);
  }
}

Future<void> _capture(WidgetTester tester, String name, double ratio) async {
  // Covers and other files load with real I/O, which the test's fake clock does not wait for.
  for (var i = 0; i < 3; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 150)));
    await tester.pumpAndSettle();
  }
  await tester.runAsync(() async {
    for (final image in tester.widgetList<Image>(find.byType(Image))) {
      await precacheImage(image.image, tester.element(find.byWidget(image)));
    }
  });
  await tester.pumpAndSettle();
  final boundary = _previewKey.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  await tester.runAsync(() async {
    final image = await boundary.toImage(pixelRatio: ratio);
    final data = await image.toByteData(format: ui.ImageByteFormat.png);
    await Directory(_outDirectory).create(recursive: true);
    await File('$_outDirectory/$name.png').writeAsBytes(data!.buffer.asUint8List());
    image.dispose();
  });
}

/// The voice folder the app reads (voiceStorageDirectory): the server's voice catalog
/// (voice-catalog.json in STORE_CATALOG_DIR), kept as current for this
/// build, and every pack in the catalog downloaded (a folder with its .complete marker), so the Dublaj tab
/// shows them ready.
Future<Directory> _voiceFolder(WidgetTester tester, String lang) async {
  late Directory folder;
  await tester.runAsync(() async {
    folder = await Directory.systemTemp.createTemp('store-shots-voice');
    final catalog = await File('$_catalogDirectory/voice-catalog.json').readAsString();
    await File('${folder.path}/voice-catalog.json').writeAsString(catalog);
    await File('${folder.path}/voice-catalog-build.txt').writeAsString('$_appBuild');
    // Every pack, not only those in [lang]: an English screen picks a dubbing language (Turkish first).
    for (final pack in ((jsonDecode(catalog) as Map)['packs'] as List).cast<Map>()) {
      final dir = await Directory('${folder.path}/${pack['packId']}').create();
      await File('${dir.path}/.complete').writeAsString('');
    }
  });
  addTearDown(() => tester.runAsync(() => folder.delete(recursive: true)));
  return folder;
}

const _appBuild = 35;

/// A paired Android TV on a loopback secure WebSocket (the public test certificate), so the TV card says
/// connected and encrypted, with a current TV app version.
Future<void> _connectTv(WidgetTester tester) async {
  late HttpServer server;
  final sockets = <WebSocket>[];
  final client = TvSubtitleClient.instance;
  await tester.runAsync(() async {
    final previous = HttpOverrides.current;
    HttpOverrides.global = null;
    try {
      final context = SecurityContext()
        ..useCertificateChain('test/fixtures/tv_tls/a-cert.pem')
        ..usePrivateKey('test/fixtures/tv_tls/a-key.pem');
      server = await HttpServer.bindSecure(InternetAddress.loopbackIPv4, 0, context);
      server.listen((request) async {
        final socket = await WebSocketTransformer.upgrade(request);
        sockets.add(socket);
        socket.listen((data) {
          final message = jsonDecode(data as String) as Map;
          if (message['type'] == 'pair' || message['type'] == 'resume') {
            socket.add(jsonEncode({
              'type': 'paired',
              'sessionToken': List.filled(43, 'a').join(),
              'displayHeightDp': 540, // a 1080p Android TV (density 2), as most report
              'appVersionCode': 99,
              'appVersionName': '1.0.9',
            }));
          }
        });
      });
      await client.connect('wss://127.0.0.1:${server.port}', '123456', verifyCertificate: (_) async => true);
    } finally {
      HttpOverrides.global = previous;
    }
  });
  addTearDown(() async {
    await tester.pumpWidget(const SizedBox.shrink());
    await tester.runAsync(() async {
      await client.disconnect();
      for (final socket in sockets) {
        await socket.close();
      }
      await server.close(force: true);
    });
  });
}

/// The game catalog served from a loopback server, as the app downloads it: a device's cached catalog.json and
/// covers (STORE_CATALOG_DIR), or the test cover under sample names.
Future<GameTranslationCatalog> _servedCatalog(WidgetTester tester) async {
  late GameTranslationCatalog catalog;
  await tester.runAsync(() async {
    final previous = HttpOverrides.current;
    HttpOverrides.global = null;
    final files = <String, List<int>>{};
    String hash(List<int> bytes) => crypto.sha256.convert(bytes).toString();
    if (_catalogDirectory.isNotEmpty) {
      final raw = await File('$_catalogDirectory/catalog.json').readAsBytes();
      files['/catalog.json'] = raw;
      final games = (jsonDecode(utf8.decode(raw)) as Map)['games'] as List;
      for (final game in games.cast<Map>()) {
        final cover = game['cover'] as String?;
        final sha = game['coverSha256'] as String?;
        final file = File('$_catalogDirectory/cover-$sha.image');
        if (cover != null && file.existsSync()) files['/$cover'] = await file.readAsBytes();
      }
    } else {
      final cover = await File(testGameCoverPath).readAsBytes();
      final art = 'covers/${hash(cover)}.jpg';
      files['/$art'] = cover;
      final pack = utf8.encode('{"game":"sample","source":"en","target":"tr","entries":[]}');
      files['/translations/sample.json'] = pack;
      files['/catalog.json'] = utf8.encode(jsonEncode({
        'schemaVersion': 1,
        'games': [
          for (final name in ['Sample Game', 'Second Game', 'Third Game', 'Fourth Game', 'Fifth Game', 'Sixth Game'])
            {
              'id': name.toLowerCase().replaceAll(' ', '-'),
              'name': name,
              'sourceLanguage': 'en',
              'targetLanguage': 'tr',
              'file': 'translations/sample.json',
              'bytes': pack.length,
              'sha256': hash(pack),
              'cover': art,
              'coverSha256': hash(cover),
              'coverAspectRatio': 285 / 350,
            },
        ],
      }));
    }
    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    server.listen((request) async {
      final body = files[request.uri.path];
      if (body == null) {
        request.response.statusCode = 404;
      } else {
        request.response.headers.contentType =
            request.uri.path.endsWith('.json') ? ContentType.json : ContentType('image', 'jpeg');
        request.response.add(body);
      }
      await request.response.close();
    });
    final cache = await Directory.systemTemp.createTemp('store-shots-catalog');
    try {
      catalog = GameTranslationCatalog.testing(
        catalogUri: Uri.parse('http://127.0.0.1:${server.port}/catalog.json'),
        cacheDirectory: () async => cache,
        token: () async => 'store-shots',
      );
      for (final game in await catalog.refresh()) {
        await catalog.loadCover(game);
      }
    } finally {
      HttpOverrides.global = previous;
    }
    // The app refreshes the catalog itself too; keep serving until the test ends.
    addTearDown(() => server.close(force: true));
  });
  return catalog;
}
