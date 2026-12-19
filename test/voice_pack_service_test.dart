import 'dart:convert';
import 'dart:io';

import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/voice_pack_service.dart';
import 'package:crypto/crypto.dart' as crypto;
import 'package:flutter_test/flutter_test.dart';

class _FakeNative implements VoicePackNative {
  _FakeNative(this.root);

  final Directory root;
  final keys = <String, String>{};
  final active = <String?>[];
  final modes = <DubbingMode>[];

  @override
  Future<Directory> storageDirectory() async => root;

  @override
  Future<void> storeKey(String packId, String keyBase64) async =>
      keys[packId] = keyBase64;

  @override
  Future<bool> hasKey(String packId) async => keys.containsKey(packId);

  @override
  Future<void> deleteKey(String? packId) async =>
      packId == null ? keys.clear() : keys.remove(packId);

  @override
  Future<bool> setVoicePack(
    String? packId, {
    DubbingMode mode = DubbingMode.subtitle,
    bool save = false,
  }) async {
    active.add(packId);
    modes.add(mode);
    return packId != null && keys.containsKey(packId);
  }
}

const _packId = 'alan-wake-2.tr.voice.0123456789abcdef';

/// A server like server/game-catalog: the voice catalog, the pack files and /keys.
class _Server {
  _Server._(this.server);

  final HttpServer server;
  final files = <String, List<int>>{};
  int keyStatus = 200;
  String refusal = 'premium_required';
  int keyRequests = 0;
  int catalogRequests = 0;
  Map<dynamic, dynamic>? lastKeyBody;
  String? lastAuthorization;
  bool corruptPart = false;

  Uri get base => Uri.parse('http://127.0.0.1:${server.port}/');

  static Future<_Server> start() async {
    final server = _Server._(await HttpServer.bind('127.0.0.1', 0));
    server.server.listen(server._handle);
    return server;
  }

  Map<String, Object?> file(String name, List<int> bytes) {
    files['voices/$_packId/$name'] = bytes;
    return {
      'path': 'voices/$_packId/$name',
      'bytes': bytes.length,
      'sha256': crypto.sha256.convert(bytes).toString(),
    };
  }

  String catalog() => jsonEncode({
    'schemaVersion': 1,
    'packs': [
      {
        'game': 'alan-wake-2',
        'lang': 'tr',
        'kind': 'voice',
        'access': 'premium',
        'packId': _packId,
        'index': file('index.bin', List.filled(300, 1)),
        'parts': [
          file('part-000.bin', List.filled(5000, 2)),
          file('part-001.bin', List.filled(4000, 3)),
        ],
        'totalBytes': 9300,
        'lines': 2,
        'entries': 2,
        'seconds': 4500.0,
      },
    ],
  });

  Future<void> _handle(HttpRequest request) async {
    final path = request.uri.path.substring(1);
    final response = request.response;
    if (request.headers.value('X-Firebase-AppCheck') == null) {
      response.statusCode = 401;
    } else if (path == 'voice-catalog.json') {
      catalogRequests++;
      response.write(catalog());
    } else if (path == 'keys' && request.method == 'POST') {
      keyRequests++;
      lastAuthorization = request.headers.value('authorization');
      final body = jsonDecode(await utf8.decoder.bind(request).join()) as Map;
      lastKeyBody = body;
      response.statusCode = keyStatus;
      if (keyStatus == 200) {
        response.write(
          jsonEncode({
            'packId': body['packId'],
            'alg': 'A256GCM',
            'key': base64.encode(List.filled(32, 7)),
          }),
        );
      } else if (keyStatus == 403) {
        response.write(jsonEncode({'error': refusal}));
      }
    } else if (files.containsKey(path)) {
      final bytes = [...files[path]!];
      if (corruptPart && path.endsWith('part-001.bin')) bytes[10] ^= 0xFF;
      response.add(bytes);
    } else {
      response.statusCode = 404;
    }
    await response.close();
  }
}

void main() {
  late Directory root;
  late _Server server;
  late _FakeNative native;
  var premium = true;

  VoicePackService service() => VoicePackService.testing(
    baseUri: server.base,
    native: native,
    premium: () => premium,
  );

  setUp(() async {
    root = await Directory.systemTemp.createTemp('voices');
    server = await _Server.start();
    native = _FakeNative(root);
    premium = true;
  });

  tearDown(() async {
    await server.server.close(force: true);
    if (root.existsSync()) await root.delete(recursive: true);
  });

  test('the catalog lists usable voice packs only', () {
    final packs = VoicePackService.parseCatalog(server.catalog());
    expect(packs.single.packId, _packId);
    expect(packs.single.totalBytes, 9300);
    expect(packs.single.parts.map((part) => part.name), [
      'part-000.bin',
      'part-001.bin',
    ]);
    // A file outside the pack's folder, parts out of order, another kind: skipped.
    final bad = jsonDecode(server.catalog()) as Map<String, dynamic>;
    final pack = (bad['packs'] as List).single as Map<String, dynamic>;
    final outside = {...pack, 'index': {...pack['index'] as Map, 'path': 'voices/other/index.bin'}};
    final swapped = {...pack, 'parts': (pack['parts'] as List).reversed.toList()};
    final game = {...pack, 'kind': 'game'};
    final traversal = {...pack, 'packId': '../$_packId'};
    for (final entry in [outside, swapped, game, traversal]) {
      expect(
        VoicePackService.parseCatalog(
          jsonEncode({'schemaVersion': 1, 'packs': [entry]}),
        ),
        isEmpty,
      );
    }
    expect(
      () => VoicePackService.parseCatalog('{"schemaVersion": 2, "packs": []}'),
      throwsFormatException,
    );
  });

  test('a download gets the key first, checks every file and is then ready', () async {
    final voices = service();
    await voices.refresh();
    final pack = voices.packFor('alan-wake-2', 'tr')!;
    expect(voices.statusFor('alan-wake-2', 'tr').state, VoicePackState.none);
    expect(await voices.download(pack), VoicePackResult.ok);
    expect(server.lastAuthorization, 'Bearer test-id-token');
    expect(native.keys.keys, [_packId]);
    expect(voices.statusFor('alan-wake-2', 'tr').state, VoicePackState.ready);
    for (final name in ['index.bin', 'part-000.bin', 'part-001.bin', '.complete']) {
      expect(File('${root.path}/$_packId/$name').existsSync(), isTrue, reason: name);
    }
    // The player gets the pack only while a speaking mode is chosen.
    expect(await voices.activate('alan-wake-2', 'tr', DubbingMode.dub), isTrue);
    expect(await voices.activate('alan-wake-2', 'tr', DubbingMode.subtitle), isFalse);
    expect(native.active, [_packId, null]);
    // The native side gets the mode with the pack: it follows Dart's choice.
    expect(native.modes, [DubbingMode.dub, DubbingMode.subtitle]);
    // A game without a pack: none.
    expect(await voices.activate('gta6', 'tr', DubbingMode.dub), isFalse);
    // A second service finds the pack on the device.
    final again = service();
    await again.refresh();
    expect(again.statusFor('alan-wake-2', 'tr').state, VoicePackState.ready);
  });

  test('signed out, a plan bought without an account downloads with its anonymous customer', () async {
    const anonymous = r'$RCAnonymousID:0123456789abcdef0123456789abcdef';
    String? customer = anonymous;
    final voices = VoicePackService.testing(
      baseUri: server.base,
      native: native,
      idToken: ({bool force = false}) async => null,
      anonymousCustomer: () async => customer,
    );
    await voices.refresh();
    final pack = voices.packFor('alan-wake-2', 'tr')!;
    expect(await voices.download(pack), VoicePackResult.ok);
    // No account token: the anonymous customer names the plan's owner.
    expect(server.lastAuthorization, isNull);
    expect(server.lastKeyBody, {'packId': _packId, 'customer': anonymous});
    // Neither an account nor an anonymous customer: signing in is asked for.
    await voices.delete('alan-wake-2', 'tr');
    customer = null;
    expect(await voices.download(pack), VoicePackResult.signInRequired);
  });

  test('a new app build checks the voice catalog at once', () async {
    var build = '33';
    VoicePackService withBuild() => VoicePackService.testing(
      baseUri: server.base,
      native: native,
      appBuild: () async => build,
    );
    await withBuild().refresh();
    expect(server.catalogRequests, 1);
    // The same build: the catalog on the device is fresh.
    await withBuild().refresh();
    expect(server.catalogRequests, 1);
    // The app was updated: checked at once, packs updated with it are seen.
    build = '34';
    await withBuild().refresh();
    expect(server.catalogRequests, 2);
  });

  test('a file that does not match the catalog is not kept', () async {
    server.corruptPart = true;
    final voices = service();
    await voices.refresh();
    final result = await voices.download(voices.packFor('alan-wake-2', 'tr')!);
    expect(result, VoicePackResult.failed);
    expect(File('${root.path}/$_packId/part-001.bin').existsSync(), isFalse);
    expect(File('${root.path}/$_packId/part-001.bin.download').existsSync(), isFalse);
    expect(File('${root.path}/$_packId/.complete').existsSync(), isFalse);
    expect(voices.statusFor('alan-wake-2', 'tr').state, VoicePackState.none);
    // Fixed on the server: the next try keeps the good files and fetches the rest.
    server.corruptPart = false;
    expect(await voices.download(voices.packFor('alan-wake-2', 'tr')!), VoicePackResult.ok);
  }, timeout: const Timeout(Duration(seconds: 60)));

  test('a refused key (403) downloads nothing and forgets every pack', () async {
    final voices = service();
    await voices.refresh();
    final pack = voices.packFor('alan-wake-2', 'tr')!;
    expect(await voices.download(pack), VoicePackResult.ok);
    // The account is no longer Premium: the server refuses a new key.
    native.keys.clear();
    server.keyStatus = 403;
    expect(await voices.activate('alan-wake-2', 'tr', DubbingMode.dub), isFalse);
    expect(voices.statusFor('alan-wake-2', 'tr').state, VoicePackState.none);
    expect(Directory('${root.path}/$_packId').existsSync(), isFalse);
    expect(native.active.last, isNull);
    // A fresh download stops at the key.
    final before = server.files.length;
    expect(await voices.download(pack), VoicePackResult.premiumRequired);
    expect(Directory('${root.path}/$_packId').existsSync(), isFalse);
    expect(server.files.length, before);
  });

  test('dubbing is offered only in a language the catalog has a pack for', () async {
    final voices = service();
    expect(voices.offersLanguage('tr'), isFalse, reason: 'catalog not read yet');
    await voices.refresh();
    expect(voices.offersLanguage('tr'), isTrue);
    expect(voices.offersLanguage('fa'), isFalse);
    expect(voices.offersLanguage('hu'), isFalse);
  });

  test('the dubbing language: last pick or download, app, target, then Turkish', () {
    const languages = ['tr', 'ar'];
    // Picked or downloaded before: that one, whatever the other languages.
    expect(
      chooseDubbingLanguage(languages, saved: 'ar', targetLanguage: 'tr', appLanguage: 'tr'),
      'ar',
    );
    // The app's language when the catalog has it, whatever the target.
    expect(chooseDubbingLanguage(languages, targetLanguage: 'ar', appLanguage: 'tr'), 'tr');
    expect(chooseDubbingLanguage(languages, targetLanguage: 'tr', appLanguage: 'ar'), 'ar');
    // Then the translation's target language (an English app).
    expect(chooseDubbingLanguage(languages, targetLanguage: 'ar', appLanguage: 'en'), 'ar');
    expect(chooseDubbingLanguage(languages, targetLanguage: 'ar-SA'), 'ar');
    // An English app with no dubbing language: Turkish.
    expect(chooseDubbingLanguage(languages, targetLanguage: 'fr', appLanguage: 'en'), 'tr');
    expect(chooseDubbingLanguage(languages), 'tr');
    // A saved language the catalog no longer has is skipped.
    expect(chooseDubbingLanguage(languages, saved: 'hu', targetLanguage: 'ar'), 'ar');
    // No Turkish in the catalog: its first language; no packs: none.
    expect(chooseDubbingLanguage(['ar'], appLanguage: 'en'), 'ar');
    expect(chooseDubbingLanguage(const []), isNull);
  });

  test('a download keeps its language as the dubbing language, a pick too', () async {
    final voices = service();
    await voices.refresh();
    expect(voices.languages, ['tr']);
    expect(voices.savedLanguage, isNull);
    expect(voices.dubbingLanguage(targetLanguage: 'en', appLanguage: 'en'), 'tr');
    await voices.selectLanguage('ar');
    expect(voices.savedLanguage, 'ar');
    expect(File('${root.path}/dubbing-language.txt').readAsStringSync(), 'ar');
    // Downloading Turkish makes Turkish the dubbing language.
    expect(await voices.download(voices.packFor('alan-wake-2', 'tr')!), VoicePackResult.ok);
    expect(voices.savedLanguage, 'tr');
    // Read back after a restart.
    final again = service();
    await again.refresh();
    expect(again.savedLanguage, 'tr');
  });

  test('a pack downloaded before the choice was kept counts as the last download', () async {
    final voices = service();
    await voices.refresh();
    expect(await voices.download(voices.packFor('alan-wake-2', 'tr')!), VoicePackResult.ok);
    File('${root.path}/dubbing-language.txt').deleteSync();
    final again = service();
    await again.refresh();
    expect(again.savedLanguage, 'tr');
    expect(again.dubbingLanguage(targetLanguage: 'ar', appLanguage: 'ar'), 'tr');
  });

  test('Premium on the weekly plan: the key is refused as a plan to upgrade', () async {
    final voices = service();
    await voices.refresh();
    final pack = voices.packFor('alan-wake-2', 'tr')!;
    // Dublaj needs a monthly or longer plan (server 403 "dubbing_plan_required").
    server.keyStatus = 403;
    server.refusal = 'dubbing_plan_required';
    expect(await voices.download(pack), VoicePackResult.dubbingPlanRequired);
    expect(Directory('${root.path}/$_packId').existsSync(), isFalse);
  });

  test('without Premium the pack is not used, and forgetAll deletes keys and files', () async {
    final voices = service();
    await voices.refresh();
    expect(await voices.download(voices.packFor('alan-wake-2', 'tr')!), VoicePackResult.ok);
    premium = false;
    expect(await voices.activate('alan-wake-2', 'tr', DubbingMode.dub), isFalse);
    await voices.forgetAll();
    expect(native.keys, isEmpty);
    expect(Directory('${root.path}/$_packId').existsSync(), isFalse);
    expect(voices.statusFor('alan-wake-2', 'tr').state, VoicePackState.none);
  });

  test('a rate limit or a sign-in refusal is told apart', () async {
    final voices = service();
    await voices.refresh();
    final pack = voices.packFor('alan-wake-2', 'tr')!;
    server.keyStatus = 429;
    expect(await voices.download(pack), VoicePackResult.rateLimited);
    server.keyStatus = 401;
    expect(await voices.download(pack), VoicePackResult.signInRequired);
    // An expired sign-in is refreshed once before giving up.
    expect(server.keyRequests, 3);
  });
}
