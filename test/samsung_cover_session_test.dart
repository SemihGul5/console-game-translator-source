import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/game_fonts.dart';
import 'package:gametranslate/services/samsung_tv_session.dart';

/// The Samsung session's covers, rich text and short-drop hold, over a real
/// loopback WebSocket. Old receivers (no `features`) get today's packets.
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUp(() {
    HttpOverrides.global = null;
    GameFonts.active.value = null;
  });

  var now = DateTime(2026, 12, 8, 20);
  Future<SamsungTvSession> session() async {
    now = DateTime(2026, 12, 8, 20);
    final value = SamsungTvSession(now: () => now);
    await value.start(
      bindAddress: InternetAddress.loopbackIPv4,
      localAddresses: ['192.168.1.3'],
      archive: Uint8List.fromList([80, 75, 3, 4]),
    );
    addTearDown(value.stop);
    return value;
  }

  Future<(WebSocket, StreamIterator<dynamic>)> receiver(
    SamsungTvSession session,
  ) async {
    final socket = await WebSocket.connect(
      'ws://127.0.0.1:${session.port}/subtitles',
    );
    final messages = StreamIterator<dynamic>(socket);
    addTearDown(() async {
      await socket.close();
      await messages.cancel();
    });
    return (socket, messages);
  }

  Future<Map> next(StreamIterator<dynamic> messages) async {
    expect(
      await messages.moveNext().timeout(const Duration(seconds: 3)),
      isTrue,
    );
    return jsonDecode(messages.current as String) as Map;
  }

  Future<void> eventually(bool Function() condition) async {
    for (var i = 0; i < 100 && !condition(); i++) {
      await Future<void>.delayed(const Duration(milliseconds: 10));
    }
    expect(condition(), isTrue);
  }

  const features = ['covers', 'rich', 'hold'];
  const settings = SubtitleSettings();
  final covers = <Map<String, Object>>[
    {
      'id': 1,
      'text': 'Merhaba',
      'left': 0.3,
      'top': 0.8,
      'width': 0.4,
      'height': 0.05,
      'lineHeight': 0.05,
      'area': 0,
    },
  ];
  final rich = <Map<String, Object>>[
    {
      'text': 'Bas ￼',
      'icons': ['iVBORw0KGgo='],
    },
  ];

  Future<(WebSocket, StreamIterator<dynamic>, String)> paired(
    SamsungTvSession s, {
    List<String>? withFeatures,
  }) async {
    final (socket, messages) = await receiver(s);
    socket.add(
      jsonEncode({
        'type': 'pair',
        'code': s.pairingCode,
        'receiver': ?(withFeatures == null ? null : 2),
        'features': ?withFeatures,
      }),
    );
    final token = (await next(messages))['sessionToken'] as String;
    socket.add('{"type":"ready","hdmiVisible":true}');
    await next(messages);
    return (socket, messages, token);
  }

  test(
    'a receiver that draws covers gets them, with rich text; covers alone are a subtitle',
    () async {
      final s = await session();
      final (_, messages, _) = await paired(s, withFeatures: features);
      expect(s.receiverFeatures, features.toSet());
      s.updateSubtitles(['Merhaba'], settings, covers: covers, rich: rich);
      final packet = await next(messages);
      expect(packet['covers'], jsonDecode(jsonEncode(covers)));
      expect(packet['rich'], jsonDecode(jsonEncode(rich)));
      expect(packet['type'], 'subtitle');
      // Covers with no fixed-area text: still a subtitle, as on Android TV.
      s.updateSubtitles(const [], settings, covers: covers, rich: const []);
      final coversOnly = await next(messages);
      expect(coversOnly['type'], 'subtitle');
      expect(coversOnly.containsKey('rich'), isFalse);
      s.updateCovers(const [], settings);
      expect((await next(messages))['type'], 'clear');
      // Cover mode off: no covers field at all, so the receiver keeps its fixed areas.
      // (The GTA 6 phone is on by default and covers too, as on Android TV.)
      final off = SubtitleSettings(
        gtaPhone: false,
        ocrRegionSettings: const [
          OcrRegionSettings(coverEnglishSubtitle: false),
        ],
      );
      s.updateSubtitles(['Sabit'], off, covers: covers);
      final fixed = await next(messages);
      expect(fixed.containsKey('covers'), isFalse);
      // Appearance changes carry the covers too.
      s.updateSubtitles(['Merhaba'], settings, covers: covers);
      await next(messages);
      s.updateSettings(const SubtitleSettings(fontSize: 30));
      final presentation = await next(messages);
      expect(presentation['type'], 'presentation');
      expect(presentation['covers'], hasLength(1));
    },
  );

  test('a receiver from before covers gets today\'s fields only', () async {
    final s = await session();
    final (_, messages, _) = await paired(s);
    expect(s.receiverFeatures, isEmpty);
    s.updateSubtitles(['Merhaba'], settings, covers: covers, rich: rich);
    final packet = await next(messages);
    expect(packet.keys.toSet(), {'type', 'text', 'texts', 'presentation'});
    s.updateCovers(covers, settings);
    expect((await next(messages)).keys.toSet(), {
      'type',
      'text',
      'texts',
      'presentation',
    });
    s.updateSettings(settings);
    expect((await next(messages)).keys.toSet(), {
      'type',
      'text',
      'texts',
      'presentation',
    });
  });

  test(
    'back within the hold time, a holding receiver gets the latest subtitle again',
    () async {
      final s = await session();
      final (socket, messages, token) = await paired(s, withFeatures: features);
      s.updateSubtitles(['Merhaba'], settings, covers: covers, rich: rich);
      await next(messages);
      await socket.close();
      await eventually(() => !s.hasReceiver);
      // The phone goes on while the TV is away: the newest line is kept.
      now = now.add(const Duration(seconds: 3));
      s.updateSubtitles(['Yeni satır'], settings, covers: covers, rich: rich);
      final (again, againMessages) = await receiver(s);
      again.add(
        jsonEncode({
          'type': 'resume',
          'sessionToken': token,
          'features': features,
        }),
      );
      expect((await next(againMessages))['type'], 'paired');
      now = now.add(const Duration(seconds: 2));
      again.add(
        jsonEncode({
          'type': 'ready',
          'hdmiVisible': true,
          'features': features,
        }),
      );
      final resent = await next(againMessages);
      expect(resent['texts'], ['Yeni satır']);
      expect(resent['covers'], hasLength(1));
      expect(resent['rich'], hasLength(1));
    },
  );

  test(
    'back after the hold time, or from a receiver that does not hold, the TV starts clear',
    () async {
      final s = await session();
      var (socket, messages, token) = await paired(s, withFeatures: features);
      s.updateSubtitles(['Eski'], settings, covers: covers);
      await next(messages);
      await socket.close();
      await eventually(() => !s.hasReceiver);
      now = now.add(const Duration(seconds: 13));
      s.updateSubtitles(['Geç'], settings, covers: covers);
      final (late, lateMessages) = await receiver(s);
      late.add(
        jsonEncode({
          'type': 'resume',
          'sessionToken': token,
          'features': features,
        }),
      );
      await next(lateMessages);
      late.add('{"type":"ready","hdmiVisible":true}');
      final cleared = await next(lateMessages);
      expect(cleared['type'], 'clear');
      expect(cleared['texts'], isEmpty);
      expect(cleared['covers'], isEmpty);

      // A receiver without "hold": as before, nothing is kept over a drop.
      final old = await session();
      (socket, messages, token) = await paired(old);
      old.updateSubtitles(['Eski'], settings);
      await next(messages);
      await socket.close();
      await eventually(() => !old.hasReceiver);
      old.updateSubtitles(['Arada'], settings);
      final (back, backMessages) = await receiver(old);
      back.add(jsonEncode({'type': 'resume', 'sessionToken': token}));
      await next(backMessages);
      back.add('{"type":"ready","hdmiVisible":true}');
      final first = await next(backMessages);
      expect(first['type'], 'clear');
      expect(first['texts'], isEmpty);
    },
  );

  test(
    'a new HDMI test (notReady) or stopping drops the kept subtitle',
    () async {
      final s = await session();
      final (socket, messages, token) = await paired(s, withFeatures: features);
      s.updateSubtitles(['Merhaba'], settings, covers: covers);
      await next(messages);
      socket.add('{"type":"notReady"}');
      await eventually(() => !s.isConnected);
      socket.add('{"type":"ready","hdmiVisible":true}');
      final again = await next(messages);
      expect(again['type'], 'clear');
      expect(again['covers'], isEmpty);
      expect(token, isNotEmpty);
      await s.stop();
      expect(s.receiverFeatures, isEmpty);
    },
  );

  test('features are read safely: only short strings, at most 16', () async {
    final s = await session();
    final (socket, messages) = await receiver(s);
    socket.add(
      jsonEncode({
        'type': 'pair',
        'code': s.pairingCode,
        'features': [
          'covers',
          7,
          null,
          'x' * 40,
          ...List.generate(30, (i) => 'f$i'),
        ],
      }),
    );
    await next(messages);
    expect(s.receiverFeatures, contains('covers'));
    expect(s.receiverFeatures.length, 16);
    expect(s.receiverFeatures.any((f) => f.length > 32), isFalse);
  });
}
