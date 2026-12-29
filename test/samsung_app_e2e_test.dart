// Phone to Samsung TV, end to end: TvOutputService opens the real Samsung app
// (samsung_tv/ running in Node, samsung_tv/e2e/app_client.cjs), which finds
// this phone by itself, connects without a code and draws. The TV's developer
// connection, its remote control and its own answers are pretended here; they
// have their own tests. Needs Node 22+ (`node` on PATH, or NODE).
@TestOn('vm')
library;

import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/game_fonts.dart';
import 'package:gametranslate/services/lan_tv_address.dart';
import 'package:gametranslate/services/samsung_remote.dart';
import 'package:gametranslate/services/samsung_tv_install.dart';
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
        .listen((line) => seen.add(jsonDecode(line) as Map<String, dynamic>));
    process.stderr.transform(utf8.decoder).listen(errors.write);
  }
  final Process process;
  final seen = <Map<String, dynamic>>[];
  final errors = StringBuffer();
  bool _stopped = false;

  Iterable<Map<String, dynamic>> of(String event) =>
      seen.where((line) => line['event'] == event);
  void say(String command) => process.stdin.writeln(command);

  Future<void> stop() async {
    if (_stopped) return;
    _stopped = true;
    say('quit');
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

class _Remote extends SamsungRemote {
  _Remote(super.host, this.answer, {super.token});
  final Future<SamsungRemoteResult> Function(
    _Remote remote,
    Map<String, Object?> params,
    bool mayAsk,
    bool knownInstalled,
    void Function()? onAsk,
  )
  answer;

  @override
  Future<SamsungRemoteResult> open(
    Map<String, Object?> params, {
    required bool mayAsk,
    required bool knownInstalled,
    required bool Function() connected,
    void Function()? onAsk,
  }) => answer(this, params, mayAsk, knownInstalled, onAsk);
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final node = _node();
  final skip = node == null ? 'Node 22+ is needed (PATH or NODE)' : false;
  final output = TvOutputService.instance;
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  // Every address of the pretend network ends on this computer.
  const host = '127.0.0.1';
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
  final log = <String>[];
  final opens = <bool>[];
  String? stored;
  _Tv? tv;

  /// What the developer connection does and answers.
  late Future<String> Function(bool restart) sdb;
  final info = <String, String?>{};
  final scan = SamsungTvInstall.scan, read = SamsungTvInstall.readInfo;
  final newRemote = output.newSamsungRemote;

  String device(String id) =>
      '{"device":{"type":"Samsung SmartTV","OS":"Tizen","name":"Salon","id":"uuid:$id","wifiMac":"AA:BB:CC:00:11:22"}}';

  Future<_Tv> run([Map<String, Object?>? launch]) async {
    final next = tv = _Tv(
      await Process.start(node!, [
        '${Directory.current.path}/samsung_tv/e2e/app_client.cjs',
        '${output.samsung.port}',
        if (launch != null) jsonEncode(launch),
      ]),
    );
    addTearDown(next.stop);
    return next;
  }

  setUp(() {
    HttpOverrides.global = null;
    GameFonts.active.value = null;
    saved.clear();
    log.clear();
    opens.clear();
    stored = null;
    tv = null;
    info
      ..clear()
      ..[host] = device('salon');
    SamsungTvInstall.readInfo = (host) async => info[host];
    SamsungTvInstall.scan = (_) async => info.keys.toList();
    sdb = (_) async {
      await run();
      return 'launched';
    };
    output.samsung.listenOn = InternetAddress.loopbackIPv4;
    output.samsungTick = const Duration(milliseconds: 60);
    output.newSamsungRemote = (tv) => throw StateError('8002 is not needed');
    LanTvAddress.listInterfaces = () async => [_Wifi()];
    messenger.setMockMethodCallHandler(
      const MethodChannel(
        'com.abrebostudio.consolegametranslator/ps5_registration',
      ),
      (call) async {
        if (call.method == 'saveSmartTvPairing') saved.add(call.arguments);
        if (call.method == 'getSmartTvPairing') return stored;
        if (call.method == 'openSamsungTvApp') {
          final arguments = call.arguments as Map;
          expect(arguments['host'], isNotNull);
          opens.add(arguments['restart'] as bool);
          return sdb(arguments['restart'] as bool);
        }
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
    output.translating = false;
    output.kind = TvOutputKind.samsung;
    await output.disconnect();
    output.kind = TvOutputKind.android;
    output.newSamsungRemote = newRemote;
    output.samsung.listenOn = InternetAddress.anyIPv4;
    LanTvAddress.listInterfaces = NetworkInterface.list;
    SamsungTvInstall.scan = scan;
    SamsungTvInstall.readInfo = read;
  });

  Future<void> eventually(bool Function() condition, String what) async {
    for (var i = 0; i < 500 && !condition(); i++) {
      await Future<void>.delayed(const Duration(milliseconds: 20));
    }
    expect(condition(), isTrue, reason: '$what\n${tv?.errors}\n${tv?.seen}\n$log');
  }

  Future<void> setUpTv() async {
    await output.startSamsung();
    expect(await output.openSamsungApp(host), isNull);
    await eventually(() => output.samsung.isConnected, 'ready');
    await output.activateSamsung();
    await eventually(
      () => saved.last != null && '${saved.last}'.contains('salon'),
      'identity',
    );
  }

  Map<String, dynamic> record() =>
      jsonDecode(saved.last! as String) as Map<String, dynamic>;

  test(
    'the first setup: opened from the phone, the TV app finds it, needs no code and draws',
    () async {
      await output.startSamsung();
      expect(output.kind, TvOutputKind.android);
      expect(saved, isEmpty, reason: 'the TV in use stays until the user says');
      expect(await output.openSamsungApp(host), isNull);
      expect(opens, [false]);
      await eventually(() => output.samsung.isConnected, 'ready');
      expect(output.kind, TvOutputKind.android);

      await output.activateSamsung();
      expect(output.kind, TvOutputKind.samsung);
      expect(output.isConnected, isTrue);
      expect(output.address, host);
      expect(output.hasSavedPairing, isTrue);
      expect(output.samsung.receiverFeatures, {'covers', 'rich', 'hold'});
      expect(output.samsungAppOutdated, isFalse);
      expect(output.samsung.pairingCode, isNull);
      await eventually(() => record()['id'] == 'salon', 'identity');
      expect(record(), containsPair('host', host));
      expect(record(), containsPair('sdb', true));
      expect(record(), containsPair('mac', 'aa:bb:cc:00:11:22'));

      output.updateSubtitles(
        ['Kapıyı aç, içeride bekliyorum.'],
        settings,
        covers: covers,
      );
      await eventually(
        () => tv!.of('packet').any((p) => (p['covers'] as List).isNotEmpty),
        'covers',
      );
      final box = (tv!.of('packet').last['covers'] as List).single as Map;
      expect(
        [box['left'], box['top'], box['width'], box['height']],
        [557, 845, 806, 92],
      );
      await eventually(
        () => log.any((line) => line.startsWith('samsung-tv: TV: ')),
        'the TV’s own log lines',
      );
      expect(log.join(), isNot(contains('Kapıyı')));

      await output.disconnect();
      expect(record, throwsA(anything), reason: 'forgotten');
      expect(output.hasSavedPairing, isFalse);
      expect(output.samsung.isRunning, isFalse);
    },
    skip: skip,
  );

  test('a TV app opened by hand asks a new phone for its code', () async {
    await output.startSamsung();
    final app = await run();
    await eventually(
      () => app.of('panel').any((p) => p['address'] == '192.168.1.5:43824'),
      'address filled in',
    );
    expect(output.samsung.hasReceiver, isFalse);
    app.say('code ${output.samsung.pairingCode}');
    await eventually(() => output.samsung.isConnected, 'paired');
    await output.activateSamsung();
    expect(output.samsungHost, host);
    expect(output.isConnected, isTrue);
  }, skip: skip);

  test(
    'after a restart of the phone app the same TV connects by itself',
    () async {
      stored = jsonEncode({'kind': 'samsung', 'host': host, 'installed': true});
      expect(await output.restoreSmartPairing(), isTrue);
      expect(output.kind, TvOutputKind.samsung);
      expect(output.hasSavedPairing, isTrue);
      expect(output.isConnected, isFalse, reason: 'nothing opens by itself');
      expect(opens, isEmpty);
      await run();
      await eventually(() => output.isConnected, 'connected');
      expect(output.samsung.pairingCode, isNull);
    },
    skip: skip,
  );

  test(
    'a phone app that starts anew is found by the TV app that stayed open',
    () async {
      await setUpTv();
      final record = saved.last! as String;
      final port = output.samsung.port;
      await output.samsung.stop();
      expect(output.isConnected, isFalse);
      stored = record;
      output.kind = TvOutputKind.android;
      expect(await output.restoreSmartPairing(), isTrue);
      if (output.samsung.port != port) return; // Another test took the port.
      await eventually(() => output.isConnected, 'back without the user');
      expect(opens, [false]);
    },
    skip: skip,
  );

  test('a drop comes back with the latest subtitle', () async {
    await setUpTv();
    output.updateSubtitles(['Eski'], const SubtitleSettings());
    await eventually(() => tv!.of('packet').isNotEmpty, 'first');
    tv!.say('drop');
    await eventually(() => !output.isConnected, 'dropped');
    output.updateSubtitles(['Yeni'], const SubtitleSettings());
    await eventually(() => output.isConnected, 'resumed');
    await eventually(
      () => (tv!.of('packet').last['packet'] as Map)['text'] == 'Yeni',
      'latest',
    );
    expect(log, contains(startsWith('samsung-tv: yeniden bağlandı')));
  }, skip: skip);

  test(
    'while translating the phone brings the app back; after Back it does not',
    () async {
      await setUpTv();
      output.translating = true;
      sdb = (_) async {
        tv!.say('open');
        return 'resumed';
      };
      tv!.say('hide');
      await eventually(() => !output.isConnected, 'in the background');
      await eventually(() => output.isConnected, 'brought back');
      expect(opens, [false, false]);
      tv!.say('leave');
      await eventually(() => output.samsung.receiverLeft, 'left');
      await Future<void>.delayed(const Duration(milliseconds: 2500));
      expect(opens, hasLength(2));
      expect(output.isConnected, isFalse);
    },
    skip: skip,
  );

  test(
    'an app that runs but does not connect is closed and opened again',
    () async {
      await output.startSamsung();
      sdb = (restart) async {
        if (!restart) return 'resumed';
        await run();
        return 'launched';
      };
      expect(await output.openSamsungApp(host), isNull);
      expect(opens, [false, true]);
      expect(output.samsung.hasReceiver, isTrue);
    },
    skip: skip,
  );

  test(
    'without the developer connection the TV asks once and gets the address',
    () async {
      sdb = (_) async => 'unreachable';
      final asked = <(Map<String, Object?>, bool, bool)>[];
      var questions = 0;
      output.newSamsungRemote = (saved) =>
          _Remote(saved.host, token: saved.token, (
            remote,
            params,
            mayAsk,
            known,
            onAsk,
          ) async {
            asked.add((params, mayAsk, known));
            onAsk?.call();
            if (output.samsungAsksOnTv) questions++;
            remote.token = 'given';
            await run(params);
            return SamsungRemoteResult.sent;
          });
      await output.startSamsung();
      final code = output.samsung.pairingCode;
      expect(await output.openSamsungApp(host), isNull);
      final (params, mayAsk, known) = asked.single;
      expect(params, {
        'address': '192.168.1.5:${output.samsung.port}',
        'code': code,
      });
      expect((mayAsk, known), (true, false));
      expect(questions, 1);
      expect(output.samsungAsksOnTv, isFalse);
      await eventually(() => output.samsung.isConnected, 'ready');
      await output.activateSamsung();
      expect(record(), containsPair('token', 'given'));
      expect(record(), containsPair('sdb', false));
      expect(record(), containsPair('installed', true));
      expect(log.join(), isNot(contains('given')));
      expect(log.join(), isNot(contains(code!)));
    },
    skip: skip,
  );

  test('every other outcome has its own reason', () async {
    sdb = (_) async => 'unreachable';
    var result = SamsungRemoteResult.denied;
    output.newSamsungRemote = (saved) =>
        _Remote(saved.host, (_, _, _, _, _) async => result);
    await output.startSamsung();
    expect(await output.openSamsungApp(host), 'denied');
    result = SamsungRemoteResult.notInstalled;
    expect(await output.openSamsungApp(host), 'not_installed');
    result = SamsungRemoteResult.unreachable;
    expect(await output.openSamsungApp(host), 'unreachable');
    result = SamsungRemoteResult.sent;
    expect(await output.openSamsungApp(host), 'no_answer');
    info.clear();
    expect(await output.openSamsungApp('192.168.1.77'), 'tv_not_found');
    expect(await output.openSamsungApp('192.168.9.77'), 'other_network');
    sdb = (_) async => 'launched';
    expect(await output.openSamsungApp(host), 'no_answer');
    for (final error in [
      'denied',
      'not_installed',
      'unreachable',
      'no_answer',
      'tv_not_found',
      'other_network',
      'no_session',
      'busy',
    ]) {
      expect(SamsungTvInstall.openErrorText(error).$1, isNotEmpty);
    }
  });

  test(
    'in the background a TV known for its developer connection is waited for twice',
    () async {
      stored = jsonEncode({
        'kind': 'samsung',
        'host': host,
        'installed': true,
        'sdb': true,
        'token': 'given',
      });
      await output.restoreSmartPairing();
      sdb = (_) async => 'unreachable';
      var remotes = 0;
      output.newSamsungRemote = (saved) => _Remote(saved.host, (
        _,
        _,
        mayAsk,
        known,
        _,
      ) async {
        remotes++;
        expect(mayAsk, isFalse);
        expect(known, isTrue);
        return SamsungRemoteResult.unreachable;
      });
      for (final expected in [0, 0, 1]) {
        await output.openSamsungApp(host, asked: false);
        expect(remotes, expected);
      }
    },
  );

  test('the TV is followed to its new address', () async {
    stored = jsonEncode({
      'kind': 'samsung',
      'host': '192.168.1.99',
      'id': 'salon',
      'installed': true,
      'sdb': true,
    });
    await output.restoreSmartPairing();
    // Its app looks for this phone, where it was last, from the new address.
    await run({'address': '192.168.1.5:43824'});
    await eventually(() => output.isConnected, 'followed');
    expect(output.samsungHost, host);
    expect(record(), containsPair('host', host));
    expect(opens, isEmpty);
  }, skip: skip);

  test('another Samsung TV does not get in without a code', () async {
    stored = jsonEncode({
      'kind': 'samsung',
      'host': '192.168.1.99',
      'id': 'mutfak',
      'installed': true,
    });
    await output.restoreSmartPairing();
    final app = await run();
    await eventually(
      () => app.of('panel').any((p) => '${p['status']}'.contains('bulunamadı')),
      'searched the network',
    );
    expect(output.samsung.hasReceiver, isFalse);
    expect(output.samsungHost, '192.168.1.99');
    expect(app.of('connecting'), isEmpty);
  }, skip: skip);

  test('a setup that is given up keeps the TV that was set up', () async {
    await setUpTv();
    final before = saved.length;
    await output.startSamsung();
    expect(output.isConnected, isTrue, reason: 'still in use meanwhile');
    await output.cancelSamsungSetup();
    expect(output.isConnected, isTrue);
    expect(output.samsung.pairingCode, isNull);
    expect(output.samsungHost, host);
    expect(saved, hasLength(before));
  }, skip: skip);

  test('the records of older builds, without a TV, are dropped', () async {
    stored = '{"kind":"samsung"}';
    expect(await output.restoreSmartPairing(), isFalse);
    expect(output.kind, TvOutputKind.android);
    expect(saved, [null]);
  });

  test('the version in the package is the one that counts as current', () {
    final config = File('samsung_tv/config.xml').readAsStringSync();
    expect(
      config,
      contains('version="${TvOutputService.samsungAppVersion}" viewmodes'),
    );
  });
}
