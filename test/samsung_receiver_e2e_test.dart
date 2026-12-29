// Phone to TV, end to end: TvOutputService sends over real loopback
// WebSockets to a fake Android TV receiver and to the real Samsung receiver
// (app 1.1.1 with today's receiver.js, still on users' TVs, running in Node,
// samsung_tv/e2e/tv_client.cjs; the current app: samsung_app_e2e_test.dart). The same calls must give the Android TV and the Samsung TV
// the same packet (covers, rich, texts, presentation), and the Samsung
// receiver must draw that packet. Needs Node 22+ (`node` on PATH, or NODE).
@TestOn('vm')
library;

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/game_fonts.dart';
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

/// The Samsung receiver in Node, its JSON lines as a stream.
class _Tv {
  _Tv(this.process) {
    process.stdout
        .transform(utf8.decoder)
        .transform(const LineSplitter())
        .listen((line) {
          final value = jsonDecode(line) as Map<String, dynamic>;
          seen.add(value);
          _lines.add(value);
        });
    process.stderr.transform(utf8.decoder).listen(errors.write);
  }
  final Process process;
  final _lines = StreamController<Map<String, dynamic>>.broadcast();
  final seen = <Map<String, dynamic>>[];
  final errors = StringBuffer();

  Future<Map<String, dynamic>> next(String event) => _lines.stream
      .firstWhere((line) => line['event'] == event)
      .timeout(
        const Duration(seconds: 10),
        onTimeout: () => throw TimeoutException('TV: no $event. $errors'),
      );

  static Future<_Tv> start(
    String node,
    int port,
    String code, {
    bool old = false,
  }) async {
    final script = '${Directory.current.path}/samsung_tv/e2e/tv_client.cjs';
    final process = await Process.start(node, [
      script,
      '$port',
      code,
      if (old) 'old',
    ]);
    return _Tv(process);
  }

  Future<void> stop() async {
    process.stdin.writeln('quit');
    await process.stdin.close().catchError((Object _) {});
    await process.exitCode.timeout(
      const Duration(seconds: 5),
      onTimeout: () {
        process.kill();
        return -1;
      },
    );
    await _lines.close();
  }
}

/// A fake Android TV receiver: answers pairing and keeps every message.
class _AndroidTv {
  late HttpServer server;
  final messages = <Map<String, dynamic>>[];
  final _received = StreamController<Map<String, dynamic>>.broadcast();
  final _sockets = <WebSocket>[];

  Future<void> start() async {
    server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    server.transform(WebSocketTransformer()).listen((socket) {
      _sockets.add(socket);
      socket.listen((data) {
        final message = Map<String, dynamic>.from(
          jsonDecode(data as String) as Map,
        );
        if (message['type'] == 'pair') {
          socket.add(
            jsonEncode({
              'type': 'paired',
              'sessionToken': List.filled(48, 'a').join(),
              // TV app 1.0.9+: it draws GTA 6 phone notes too.
              'appVersionCode': 12,
            }),
          );
        } else {
          messages.add(message);
          _received.add(message);
        }
      });
    });
  }

  Future<void> stop() async {
    for (final socket in _sockets) {
      await socket.close();
    }
    await server.close(force: true);
    await _received.close();
  }
}

Future<void> _settle() =>
    Future<void>.delayed(const Duration(milliseconds: 150));

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final node = _node();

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
    {
      'id': 2,
      'text': 'Lucia: در را باز کن ￼',
      'left': 0.2,
      'top': 0.7,
      'width': 0.5,
      'height': 0.05,
      'lineHeight': 0.05,
      'icons': ['iVBORw0KGgo='],
      'area': 0,
      'speakerColors': [
        {'start': 0, 'end': 6, 'color': 0xF078B4},
      ],
    },
    {
      'id': 3,
      'text': 'GERİ',
      'left': 0.8,
      'top': 0.9,
      'width': 0.03,
      'height': 0.03,
      'lineHeight': 0.03,
      'area': 0,
      'fit': true,
    },
    {
      'id': 4,
      'text': 'Yeni mesajlar',
      'left': 0.4,
      'top': 0.3,
      'width': 0.1,
      'height': 0.03,
      'lineHeight': 0.03,
      'area': 12,
      'fit': true,
    },
    {
      'id': 5,
      'text': 'Benzin istasyonu',
      'left': 0.05,
      'top': 0.05,
      'width': 0.15,
      'height': 0.04,
      'lineHeight': 0.04,
      'area': 9,
      'background': 0xFF203040,
      'textColor': 0xFFFFFFFF,
    },
  ];
  final rich = <Map<String, Object>>[
    {
      'text': 'Zıplamak için ￼ bas',
      'icons': ['iVBORw0KGgo='],
    },
  ];
  const texts = ['Zıplamak için bas'];

  setUp(() {
    HttpOverrides.global = null;
    const channel = MethodChannel(
      'com.abrebostudio.consolegametranslator/ps5_registration',
    );
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (_) async => null);
    GameFonts.active.value = null;
  });

  Future<(_AndroidTv, _Tv)> both({bool oldSamsung = false}) async {
    final output = TvOutputService.instance;
    final android = _AndroidTv();
    await android.start();
    addTearDown(android.stop);
    // Android TV first (connecting stops any Samsung session).
    final first = android._received.stream.first;
    await output.connect('127.0.0.1:${android.server.port}', '123456');
    await first.timeout(const Duration(seconds: 5));
    await output.samsung.start(
      bindAddress: InternetAddress.loopbackIPv4,
      localAddresses: ['192.168.1.3'],
      archive: Uint8List.fromList([80, 75, 3, 4]),
    );
    addTearDown(output.samsung.stop);
    final tv = await _Tv.start(
      node!,
      output.samsung.port,
      output.samsung.pairingCode!,
      old: oldSamsung,
    );
    addTearDown(tv.stop);
    await tv.next('ready');
    for (var i = 0; i < 50 && !output.samsung.isConnected; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 20));
    }
    expect(output.samsung.isConnected, isTrue);
    addTearDown(() async {
      output.kind = TvOutputKind.android;
      await output.disconnect();
    });
    return (android, tv);
  }

  /// The same calls the stream screen makes, sent to [kind].
  void send(TvOutputKind kind) {
    final output = TvOutputService.instance;
    output.kind = kind;
    output.updateSubtitles(texts, settings, covers: covers, rich: rich);
    output.updateCovers(covers, settings);
  }

  test(
    'the Android TV and the Samsung receiver get the same covers and rich text, and Samsung draws them',
    () async {
      final (android, tv) = await both();
      send(TvOutputKind.android);
      await _settle();
      send(TvOutputKind.samsung);
      final drawn = await tv.next('packet');
      await _settle();
      final samsungPacket = tv.seen.lastWhere((l) => l['event'] == 'packet');

      final androidLast = android.messages.last;
      final samsungLast = samsungPacket['packet'] as Map<String, dynamic>;
      // The whole packet is the same, field for field.
      expect(samsungLast, androidLast);
      expect(samsungLast['covers'], hasLength(covers.length));
      expect(samsungLast['covers'], jsonDecode(jsonEncode(covers)));
      expect(samsungLast['rich'], jsonDecode(jsonEncode(rich)));
      expect(drawn['packet']['covers'], isNotNull);

      // And the Samsung receiver drew every cover with its text.
      final boxes = (samsungPacket['covers'] as List).cast<Map>();
      expect(boxes.map((b) => b['text']), [
        'Kapıyı aç, içeride bekliyorum.',
        'Lucia: در را باز کن ￼',
        'GERİ',
        'Yeni mesajlar',
        'Benzin istasyonu',
      ]);
      for (final box in boxes) {
        expect(box['left'] as num, greaterThanOrEqualTo(0));
        expect(box['top'] as num, greaterThanOrEqualTo(0));
        expect(
          (box['left'] as num) + (box['width'] as num),
          lessThanOrEqualTo(1920),
        );
        expect(
          (box['top'] as num) + (box['height'] as num),
          lessThanOrEqualTo(1080),
        );
      }
      // The first cover over its English line: the hand-worked Android TV numbers.
      expect(
        [
          boxes[0]['left'],
          boxes[0]['top'],
          boxes[0]['width'],
          boxes[0]['height'],
        ],
        [557, 845, 806, 92],
      );
      expect(boxes[3]['background'], 'transparent'); // A GTA 6 phone note.
      expect(
        boxes[4]['background'],
        'rgba(32,48,64,1)',
      ); // Screen text, game colours.
      // The cover-mode area draws no fixed box; the rich area text is under it.
      expect(samsungPacket['regions'], isEmpty);
    },
    skip: node == null ? 'Node 22+ is needed (PATH or NODE)' : false,
  );

  test(
    'a Samsung receiver from before covers gets exactly today\'s packet',
    () async {
      final (_, tv) = await both(oldSamsung: true);
      expect(TvOutputService.instance.samsung.receiverFeatures, isEmpty);
      expect(TvOutputService.instance.samsungAppOutdated, isTrue);
      send(TvOutputKind.samsung);
      await tv.next('packet');
      await _settle();
      final packets = tv.seen
          .where((l) => l['event'] == 'packet')
          .map((l) => l['packet'] as Map<String, dynamic>)
          .toList();
      // Only today's fields (the first clear has no presentation, as before).
      for (final packet in packets) {
        expect(
          packet.keys.toSet().difference({
            'type',
            'text',
            'texts',
            'presentation',
          }),
          isEmpty,
        );
      }
      expect(packets.last.keys.toSet(), {
        'type',
        'text',
        'texts',
        'presentation',
      });
      expect(packets.last['texts'], texts);
      // It draws the fixed area as it always did.
      final last = tv.seen.lastWhere((l) => l['event'] == 'packet');
      expect((last['regions'] as List).single['text'], 'Zıplamak için bas');
      expect(last['covers'], isEmpty);
    },
    skip: node == null ? 'Node 22+ is needed (PATH or NODE)' : false,
  );

  test(
    'clearing reaches the Samsung receiver and removes every cover',
    () async {
      final (_, tv) = await both();
      send(TvOutputKind.samsung);
      await tv.next('packet');
      await _settle();
      TvOutputService.instance.updateSubtitles(
        const [],
        settings,
        covers: const [],
        rich: const [],
      );
      final cleared = await tv.next('packet');
      expect(cleared['packet']['type'], 'clear');
      expect(cleared['covers'], isEmpty);
      expect(cleared['regions'], isEmpty);
    },
    skip: node == null ? 'Node 22+ is needed (PATH or NODE)' : false,
  );
}
