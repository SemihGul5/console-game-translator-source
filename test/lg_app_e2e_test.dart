// Phone to LG TV, end to end: TvOutputService sends over a real loopback
// WebSocket to the real LG app (lg_tv/ running in Node, lg_tv/e2e/
// tv_client.cjs), opened with the launch parameters the phone sends to the TV.
// Needs Node 22+ (`node` on PATH, or NODE).
@TestOn('vm')
library;

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/game_fonts.dart';
import 'package:gametranslate/services/lan_tv_address.dart';
import 'package:gametranslate/services/lg_webos_client.dart';
import 'package:gametranslate/services/samsung_tv_session.dart';
import 'package:gametranslate/services/tv_output_service.dart';

String? _node() {
  final configured = Platform.environment['NODE'];
  if (configured != null && File(configured).existsSync()) return configured;
  final windows = Platform.isWindows;
  for (final dir in (Platform.environment['PATH'] ?? '').split(
    windows ? ';' : ':',
  )) {
    final candidate = File('$dir/node${windows ? '.exe' : ''}');
    if (candidate.existsSync()) return candidate.path;
  }
  return null;
}

class _Tv {
  _Tv(this.process) {
    process.stdout
        .transform(utf8.decoder)
        .transform(const LineSplitter())
        .listen((line) {
          seen.add(jsonDecode(line) as Map<String, dynamic>);
        });
    process.stderr.transform(utf8.decoder).listen(errors.write);
  }
  final Process process;
  final seen = <Map<String, dynamic>>[];
  final errors = StringBuffer();

  Iterable<Map<String, dynamic>> of(String event) =>
      seen.where((line) => line['event'] == event);

  bool _stopped = false;

  Future<void> stop() async {
    if (_stopped) return;
    _stopped = true;
    process.stdin.writeln('quit');
    await process.stdin.close().catchError((Object _) {});
    await process.exitCode.timeout(
      const Duration(seconds: 5),
      onTimeout: () {
        process.kill();
        return -1;
      },
    );
  }
}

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
  final node = _node();
  final skip = node == null ? 'Node 22+ is needed (PATH or NODE)' : false;
  final output = TvOutputService.instance;
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  const settings = SubtitleSettings(gtaPhone: true);
  final covers = <Map<String, Object>>[
    {
      'id': 1,
      'text': 'Kapıyı aç, içeride bekliyorum.',
      'left': 0.3,
      'top': 0.8,
      'width': 0.4,
      'height': 0.05,
      'lineHeight': 0.05,
      'area': 0,
    },
  ];
  final saved = <Object?>[];
  final screens = <Object?>[];
  final log = <String>[];
  String? stored;
  void Function(Map arguments)? launch;

  setUp(() {
    HttpOverrides.global = null;
    GameFonts.active.value = null;
    saved.clear();
    screens.clear();
    log.clear();
    stored = null;
    launch = null;
    messenger.setMockMethodCallHandler(
      const MethodChannel(
        'com.abrebostudio.consolegametranslator/ps5_registration',
      ),
      (call) async {
        if (call.method == 'saveSmartTvPairing') saved.add(call.arguments);
        if (call.method == 'getSmartTvPairing') return stored;
        if (call.method == 'startLgTvInstall') {
          launch?.call(call.arguments as Map);
          return true;
        }
        if (call.method == 'getLgTvInstallStatus') {
          return {'step': 'done', 'running': false};
        }
        if (call.method == 'rememberLgTvScreen') screens.add(call.arguments);
        return null;
      },
    );
    messenger.setMockMethodCallHandler(
      const MethodChannel(
        'com.abrebostudio.consolegametranslator/problem_report',
      ),
      (call) async {
        final arguments = call.arguments as Map;
        log.add('${arguments['source']}: ${arguments['text']}');
        return null;
      },
    );
  });
  tearDown(() async {
    await output.lgApp.stop();
    output.kind = TvOutputKind.android;
  });

  Future<void> eventually(
    bool Function() condition,
    String what,
    _Tv? tv,
  ) async {
    for (var i = 0; i < 400 && !condition(); i++) {
      await Future<void>.delayed(const Duration(milliseconds: 20));
    }
    expect(condition(), isTrue, reason: '$what ${tv?.errors} ${tv?.seen}');
  }

  Future<_Tv> open() async {
    final pairing = await output.startLgApp(
      '192.168.1.40',
      bindAddress: InternetAddress.loopbackIPv4,
      localAddresses: ['10.0.0.5', '192.168.1.3'],
    );
    expect(pairing.address, '192.168.1.3:${output.lgApp.port}');
    final tv = _Tv(
      await Process.start(node!, [
        '${Directory.current.path}/lg_tv/e2e/tv_client.cjs',
        jsonEncode({'address': pairing.address, 'code': pairing.code}),
      ]),
    );
    addTearDown(tv.stop);
    await eventually(() => output.lgApp.isConnected, 'ready', tv);
    return tv;
  }

  test(
    'the opened TV app pairs by itself and draws place and covers',
    () async {
      expect(output.kind, TvOutputKind.android);
      final tv = await open();
      expect(
        output.kind,
        TvOutputKind.android,
        reason: 'the TV in use stays until the user confirms',
      );
      await output.activateLgApp();
      expect(output.kind, TvOutputKind.lgApp);
      expect(output.isConnected, isTrue);
      expect(output.name, 'LG webOS');
      expect(output.sessionToken, isNull);
      expect(jsonDecode(saved.single! as String), {
        'kind': 'lgApp',
        'host': '192.168.1.40',
      }, reason: 'the mode and its TV, never the code or the token');
      expect(output.lgApp.receiverFeatures, {'covers', 'rich', 'hold'});

      output.updateSubtitles(
        ['Kapıyı aç, içeride bekliyorum.'],
        settings,
        covers: covers,
      );
      output.updateCovers(covers, settings);
      await eventually(
        () => tv.of('packet').any((p) => (p['covers'] as List).isNotEmpty),
        'covers',
        tv,
      );
      final box = (tv.of('packet').last['covers'] as List).single as Map;
      // Where Android TV and Samsung draw the same cover.
      expect(
        [box['left'], box['top'], box['width'], box['height']],
        [557, 845, 806, 92],
      );

      // The log tells us about the TV, without a subtitle or the code.
      await eventually(
        () => log.any((line) => line.startsWith('lg-app: TV: tv webOS 7.4.0')),
        'log',
        tv,
      );
      expect(log, contains(startsWith('lg-app: eşleşti')));
      expect(log.join(), isNot(contains('Kapıyı')));
      expect((screens.single as Map)['host'], '192.168.1.40');

      await output.disconnect();
      expect(output.isConnected, isFalse);
      expect(output.lgApp.isRunning, isFalse);
    },
    skip: skip,
  );

  test(
    'a dropped connection comes back by itself with the latest subtitle',
    () async {
      final tv = await open();
      await output.activateLgApp();
      output.updateSubtitles(['Eski'], const SubtitleSettings());
      await eventually(() => tv.of('packet').isNotEmpty, 'first', tv);
      tv.process.stdin.writeln('drop');
      await eventually(() => !output.isConnected, 'dropped', tv);
      output.updateSubtitles(['Yeni'], const SubtitleSettings());
      await eventually(() => output.isConnected, 'resumed', tv);
      await eventually(
        () => (tv.of('packet').last['packet'] as Map)['text'] == 'Yeni',
        'latest',
        tv,
      );
      expect(log, contains(startsWith('lg-app: yeniden bağlandı')));
    },
    skip: skip,
  );

  test(
    'both modes are set up: one call each way, also after a restart',
    () async {
      const notifications = {
        'kind': 'lg',
        'host': '192.168.1.40',
        'key': 'saved-key',
        'secure': false,
        'fingerprint': null,
      };
      stored = jsonEncode({
        'kind': 'lgApp',
        'host': '192.168.1.40',
        'notifications': notifications,
      });
      debugDefaultTargetPlatformOverride = TargetPlatform.android;
      final session = output.lgApp..listenOn = InternetAddress.loopbackIPv4;
      LanTvAddress.listInterfaces = () async => [_Wifi()];
      addTearDown(() async {
        debugDefaultTargetPlatformOverride = null;
        session.listenOn = InternetAddress.anyIPv4;
        LanTvAddress.listInterfaces = NetworkInterface.list;
        output.kind = TvOutputKind.lgApp;
        await output.disconnect();
      });
      expect(await output.restoreSmartPairing(), isTrue);
      expect(output.kind, TvOutputKind.lgApp);
      expect(output.isConnected, isFalse, reason: 'nothing opens by itself');
      expect(output.hasSavedPairing, isTrue);
      expect(output.hasLgNotifications, isTrue);

      _Tv? tv;
      launch = (arguments) async {
        final process = await Process.start(node!, [
          '${Directory.current.path}/lg_tv/e2e/tv_client.cjs',
          jsonEncode({
            'address': arguments['address'],
            'code': arguments['code'],
          }),
        ]);
        tv = _Tv(process);
        addTearDown(tv!.stop);
      };
      expect(await output.useLgApp('192.168.1.40'), isNull);
      await eventually(() => output.isConnected, 'app in use', tv);
      await eventually(() => saved.isNotEmpty, 'saved', tv);
      expect(jsonDecode(saved.last! as String), jsonDecode(stored!));

      await output.useLgNotifications();
      expect(output.kind, TvOutputKind.lg);
      expect(session.isRunning, isFalse);
      expect(jsonDecode(saved.last! as String), notifications);
      await output.cancelConnectionAttempt();

      // And to the app again: notifications stay in use until it is ready.
      final kinds = <TvOutputKind>[];
      final watch = output.connectionStateChanges.listen(
        (_) => kinds.add(output.kind),
      );
      expect(await output.useLgApp('192.168.1.40'), isNull);
      await eventually(() => output.kind == TvOutputKind.lgApp, 'again', tv);
      await watch.cancel();
      expect(kinds.first, TvOutputKind.lg);
      expect(output.isConnected, isTrue);
      expect(output.lgAppAwaitsTv, isFalse);
      expect(output.hasLgNotifications, isTrue);
    },
    skip: skip,
  );

  test(
    'the PS button: the phone brings the app back by itself, also a new one '
    'after the TV was off, until the user leaves it',
    () async {
      // The TV's own API: which app is in front, and opening ours.
      final api = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
      addTearDown(() => api.close(force: true));
      var foreground = 'com.abrebostudio.consolegametranslator.tv';
      final launches = <Map>[];
      late _Tv tv;
      var off = false;
      Future<void> opened(Map params) async {
        launches.add(params);
        foreground = 'com.abrebostudio.consolegametranslator.tv';
        if (!off) {
          return tv.process.stdin.writeln('open ${jsonEncode(params)}');
        }
        off = false;
        tv = _Tv(
          await Process.start(node!, [
            '${Directory.current.path}/lg_tv/e2e/tv_client.cjs',
            jsonEncode(params),
          ]),
        );
        addTearDown(tv.stop);
      }

      api.transform(WebSocketTransformer()).listen((socket) {
        socket.listen((raw) {
          final message = jsonDecode(raw as String) as Map;
          final uri = message['uri'] as String? ?? '';
          if (uri.endsWith('/launch')) {
            unawaited(opened((message['payload'] as Map)['params'] as Map));
          }
          socket.add(
            jsonEncode({
              'id': message['id'],
              'type': message['type'] == 'register' ? 'registered' : 'response',
              'payload': message['type'] == 'register'
                  ? {'client-key': 'keeper-key'}
                  : {'returnValue': true, 'appId': foreground},
            }),
          );
        });
      });
      final original = output.newKeeperClient;
      output.newKeeperClient = () => LgWebOsClient.forTesting(
        openSocket: (_, _) => WebSocket.connect('ws://127.0.0.1:${api.port}'),
        inspect: (_, _) async => 'ab' * 32,
        keeper: true,
      );
      addTearDown(() async {
        output.newKeeperClient = original;
        output.translating = false;
        output.kind = TvOutputKind.lgApp;
        await output.disconnect();
      });

      tv = await open();
      await output.activateLgApp(askControl: true);
      await eventually(() => output.hasLgControl('192.168.1.40'), 'asked', tv);
      final record = jsonDecode(saved.last! as String) as Map;
      expect((record['control'] as Map)['key'], 'keeper-key');
      expect(record.containsKey('notifications'), isFalse);

      // Not translating: the TV is the user's.
      foreground = 'com.webos.app.hdmi1';
      await Future<void>.delayed(const Duration(milliseconds: 1500));
      expect(launches, isEmpty);
      foreground = 'com.abrebostudio.consolegametranslator.tv';

      output.translating = true;
      output.updateSubtitles(['Önceki'], const SubtitleSettings());
      await Future<void>.delayed(const Duration(milliseconds: 1500));
      expect(launches, isEmpty, reason: 'an open app is left alone');

      tv.process.stdin.writeln('hide');
      foreground = 'com.webos.app.hdmi1';
      await eventually(() => !output.isConnected, 'left behind', tv);
      await eventually(() => launches.isNotEmpty, 'brought back', tv);
      expect(launches.single.keys, unorderedEquals(['address', 'session']));
      await eventually(() => output.isConnected, 'connected', tv);
      output.updateSubtitles(['PS tuşundan sonra'], const SubtitleSettings());
      await eventually(
        () =>
            (tv.of('packet').last['packet'] as Map)['text'] ==
            'PS tuşundan sonra',
        'subtitle',
        tv,
      );

      // Switched off and on: the TV starts on the console's input, without us.
      off = true;
      await tv.stop();
      foreground = 'com.webos.app.hdmi1';
      await eventually(() => launches.length == 2, 'opened anew', tv);
      await eventually(() => output.isConnected, 'same session', tv);

      // Left on purpose.
      tv.process.stdin.writeln('leave');
      await eventually(() => output.lgApp.receiverLeft, 'left', tv);
      foreground = 'com.webos.app.hdmi1';
      await Future<void>.delayed(const Duration(milliseconds: 2500));
      expect(launches, hasLength(2));
      expect(log.join(), isNot(contains('keeper-key')));
    },
    skip: skip,
  );

  test('a TV that cannot open the app leaves notifications in use', () async {
    output.kind = TvOutputKind.lg;
    final session = output.lgApp..listenOn = InternetAddress.loopbackIPv4;
    LanTvAddress.listInterfaces = () async => [];
    addTearDown(() {
      session.listenOn = InternetAddress.anyIPv4;
      LanTvAddress.listInterfaces = NetworkInterface.list;
    });
    expect(await output.useLgApp('192.168.1.40'), 'no_session');
    expect(output.kind, TvOutputKind.lg);
    expect(session.isRunning, isFalse);
    expect(saved, isEmpty);
  });

  test(
    'the code lives ten minutes and nothing but the session is served',
    () async {
      var now = DateTime(2026, 12, 29, 20);
      Future<int?> pairAfter(Duration wait) async {
        now = DateTime(2026, 12, 29, 20);
        final session = SamsungTvSession.lg(now: () => now);
        await session.start(
          bindAddress: InternetAddress.loopbackIPv4,
          localAddresses: ['192.168.1.3'],
        );
        addTearDown(session.stop);
        final client = HttpClient();
        final response = await (await client.getUrl(
          Uri.parse('http://127.0.0.1:${session.port}/receiver.zip'),
        )).close();
        expect(response.statusCode, HttpStatus.notFound);
        client.close(force: true);
        final code = session.pairingCode;
        now = now.add(wait);
        final socket = await WebSocket.connect(
          'ws://127.0.0.1:${session.port}/subtitles',
        );
        final answer = Completer<int?>();
        socket.listen(
          (_) {
            if (!answer.isCompleted) answer.complete(null);
          },
          onDone: () {
            if (!answer.isCompleted) answer.complete(socket.closeCode);
          },
        );
        socket.add(jsonEncode({'type': 'pair', 'code': code}));
        final result = await answer.future.timeout(const Duration(seconds: 5));
        await socket.close();
        return result;
      }

      expect(await pairAfter(const Duration(minutes: 9)), isNull);
      expect(
        await pairAfter(const Duration(minutes: 11)),
        WebSocketStatus.policyViolation,
      );
    },
  );

  test('accepting an LG app that is not ready changes nothing', () async {
    await expectLater(output.activateLgApp(), throwsStateError);
    expect(output.kind, TvOutputKind.android);
    expect(saved, isEmpty);
  });
}
