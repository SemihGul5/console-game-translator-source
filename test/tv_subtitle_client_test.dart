import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/services/tv_subtitle_client.dart';
import 'package:gametranslate/services/game_fonts.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test(
    'TV subtitles stay enabled across appearance updates and clear on stop',
    () async {
      // Use a loopback TV receiver so the test checks the actual wire messages.
      final previousHttpOverrides = HttpOverrides.current;
      HttpOverrides.global = null;
      addTearDown(() => HttpOverrides.global = previousHttpOverrides);
      const channel = MethodChannel(
        'com.abrebostudio.consolegametranslator/ps5_registration',
      );
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(channel, (_) async => null);
      addTearDown(() => messenger.setMockMethodCallHandler(channel, null));

      final received = StreamController<Map<String, dynamic>>.broadcast();
      final allMessages = <Map<String, dynamic>>[];
      final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
      final sockets = <WebSocket>[];
      final connections = server.transform(WebSocketTransformer()).listen((
        socket,
      ) {
        sockets.add(socket);
        socket.listen((data) {
          final message = Map<String, dynamic>.from(
            jsonDecode(data as String) as Map,
          );
          if (message['type'] == 'pair') {
            socket.add(
              jsonEncode({
                'type': 'paired',
                'sessionToken': List.filled(48, 'a').join(),
              }),
            );
          } else {
            allMessages.add(message);
            received.add(message);
          }
        });
      });
      final client = TvSubtitleClient.instance;
      addTearDown(() async {
        GameFonts.active.value = null;
        await client.disconnect();
        for (final socket in sockets) {
          await socket.close();
        }
        await connections.cancel();
        await server.close(force: true);
        await received.close();
      });

      final settings = SubtitleSettings.fromMap(<String, Object>{
        'enabled': false,
        'fontSize': 28,
      });
      client.updateSubtitles(['Çevrilmiş altyazı', 'İkinci satır'], settings);
      final initialSubtitle = received.stream.first.timeout(
        const Duration(seconds: 5),
      );
      await client.connect('127.0.0.1:${server.port}', '123456');
      final subtitle = await initialSubtitle;
      expect(subtitle['type'], 'subtitle');
      expect(subtitle['texts'], ['Çevrilmiş altyazı', 'İkinci satır']);
      expect((subtitle['presentation'] as Map)['enabled'], isTrue);

      final nextPresentation = received.stream.first.timeout(
        const Duration(seconds: 5),
      );
      client.updateSettings(settings.copyWith(fontSize: 32));
      final presentation = await nextPresentation;
      expect(presentation['type'], 'presentation');
      expect(presentation['texts'], subtitle['texts']);
      expect((presentation['presentation'] as Map)['fontSize'], 32);
      expect((presentation['presentation'] as Map)['enabled'], isTrue);

      final fontMap =
          jsonDecode(
                await File(
                  'server/game-catalog/profiles/font-assets.json',
                ).readAsString(),
              )
              as Map;
      final descriptor = fontMap['Inter-Regular'] as Map;
      final bytes = await File(
        'server/game-catalog/fonts/${descriptor['sha256']}.ttf',
      ).readAsBytes();
      final font = LoadedGameFont(
        sha256: descriptor['sha256'] as String,
        bytes: bytes,
      );
      GameFonts.active.value = font;
      final downloadedFontPackets = received.stream
          .take(2)
          .toList()
          .timeout(const Duration(seconds: 5));
      client.updateSettings(settings);
      final packets = await downloadedFontPackets;
      expect(packets.map((packet) => packet['type']), ['font', 'presentation']);
      expect(base64Decode(packets.first['data'] as String), bytes);
      expect((packets.last['presentation'] as Map)['fontSha256'], font.sha256);
      final fontUpdate = received.stream.first.timeout(
        const Duration(seconds: 5),
      );
      client.updateSettings(settings.copyWith(fontSize: 33));
      expect((await fontUpdate)['type'], 'presentation');
      expect(
        allMessages.where((message) => message['type'] == 'font'),
        hasLength(1),
      );
      final systemFontUpdate = received.stream.first.timeout(
        const Duration(seconds: 5),
      );
      client.updateSettings(settings.copyWith(useGameFont: false));
      final systemPresentation =
          (await systemFontUpdate)['presentation'] as Map;
      expect(systemPresentation.containsKey('fontSha256'), isFalse);
      expect(systemPresentation['fontSize'], settings.fontSize);
      expect(GameFonts.active.value, same(font));
      final restoreGameFont = received.stream.first.timeout(
        const Duration(seconds: 5),
      );
      client.updateSettings(settings.copyWith(useGameFont: true));
      expect(
        ((await restoreGameFont)['presentation'] as Map)['fontSha256'],
        font.sha256,
      );
      expect(
        allMessages.where((message) => message['type'] == 'font'),
        hasLength(1),
      );
      GameFonts.active.value = null;

      final nextClear = received.stream.first.timeout(
        const Duration(seconds: 5),
      );
      client.updateSubtitle('', settings);
      final cleared = await nextClear;
      expect(cleared['type'], 'clear');
      expect(cleared['text'], isEmpty);
      expect(
        (cleared['presentation'] as Map).containsKey('fontSha256'),
        isFalse,
      );
    },
  );

  for (final tvVersion in [11, 12]) {
    test('GTA 6 phone notes reach only TV apps that draw them (TV build $tvVersion)', () async {
      final previousHttpOverrides = HttpOverrides.current;
      HttpOverrides.global = null;
      addTearDown(() => HttpOverrides.global = previousHttpOverrides);
      const channel = MethodChannel(
        'com.abrebostudio.consolegametranslator/ps5_registration',
      );
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(channel, (_) async => null);
      addTearDown(() => messenger.setMockMethodCallHandler(channel, null));

      final received = StreamController<Map<String, dynamic>>.broadcast();
      final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
      final sockets = <WebSocket>[];
      final connections = server.transform(WebSocketTransformer()).listen((
        socket,
      ) {
        sockets.add(socket);
        socket.listen((data) {
          final message = Map<String, dynamic>.from(
            jsonDecode(data as String) as Map,
          );
          if (message['type'] == 'pair') {
            socket.add(
              jsonEncode({
                'type': 'paired',
                'sessionToken': List.filled(48, 'a').join(),
                'appVersionCode': tvVersion,
              }),
            );
          } else {
            received.add(message);
          }
        });
      });
      final client = TvSubtitleClient.instance;
      addTearDown(() async {
        await client.disconnect();
        for (final socket in sockets) {
          await socket.close();
        }
        await connections.cancel();
        await server.close(force: true);
        await received.close();
      });

      const settings = SubtitleSettings(gtaPhone: true);
      Map<String, Object> cover(int id, int area) => {
        'id': id,
        'text': 'Yeni mesajlar',
        'left': 0.4,
        'top': 0.3,
        'width': 0.1,
        'height': 0.03,
        'lineHeight': 0.03,
        'area': area,
        'fit': true,
      };
      final first = received.stream.first.timeout(const Duration(seconds: 5));
      await client.connect('127.0.0.1:${server.port}', '123456');
      await first;
      final next = received.stream.first.timeout(const Duration(seconds: 5));
      client.updateCovers([cover(1, 10), cover(2, 12)], settings);
      final covers = ((await next)['covers'] as List).cast<Map>();
      expect(
        covers.map((cover) => cover['id']),
        tvVersion >= 12 ? [1, 2] : [1],
      );
    });
  }

  test(
    'after an iPhone suspension the client resumes its session on a new socket at once',
    () async {
      final previousHttpOverrides = HttpOverrides.current;
      HttpOverrides.global = null;
      addTearDown(() => HttpOverrides.global = previousHttpOverrides);
      const channel = MethodChannel(
        'com.abrebostudio.consolegametranslator/ps5_registration',
      );
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(channel, (_) async => null);
      addTearDown(() => messenger.setMockMethodCallHandler(channel, null));

      final token = List.filled(48, 't').join();
      final handshakes = <Map<String, dynamic>>[];
      final subtitles = StreamController<List<dynamic>>.broadcast();
      final sockets = <WebSocket>[];
      final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
      final connections = server.transform(WebSocketTransformer()).listen((
        socket,
      ) {
        sockets.add(socket);
        socket.listen((data) {
          final message = Map<String, dynamic>.from(
            jsonDecode(data as String) as Map,
          );
          if (message['type'] == 'pair' || message['type'] == 'resume') {
            handshakes.add(message);
            socket.add(jsonEncode({'type': 'paired', 'sessionToken': token}));
          } else if (message['type'] == 'subtitle') {
            subtitles.add(message['texts'] as List<dynamic>);
          }
        });
      });
      final client = TvSubtitleClient.forTesting();
      addTearDown(() async {
        await client.disconnect();
        for (final socket in sockets) {
          await socket.close();
        }
        await connections.cancel();
        await server.close(force: true);
        await subtitles.close();
      });

      client.updateSubtitles(['Askıdan önce'], const SubtitleSettings());
      final first = subtitles.stream.first.timeout(const Duration(seconds: 5));
      await client.connect('127.0.0.1:${server.port}', '123456');
      expect(await first, ['Askıdan önce']);
      expect(client.isConnected, isTrue);

      final resent = subtitles.stream.first.timeout(
        const Duration(seconds: 5),
      );
      await client.reconnectAfterSuspension();
      expect(client.isConnected, isTrue);
      expect(sockets, hasLength(2));
      expect(handshakes.map((h) => h['type']), ['pair', 'resume']);
      expect(handshakes.last['sessionToken'], token);
      // The TV gets the current subtitle again on the new socket.
      expect(await resent, ['Askıdan önce']);
    },
  );

  test('on iPhone a TV with a new address is found by its port and saved', () async {
    final previousHttpOverrides = HttpOverrides.current;
    HttpOverrides.global = null;
    addTearDown(() => HttpOverrides.global = previousHttpOverrides);
    debugDefaultTargetPlatformOverride = TargetPlatform.iOS;
    addTearDown(() => debugDefaultTargetPlatformOverride = null);
    const channel = MethodChannel(
      'com.abrebostudio.consolegametranslator/ps5_registration',
    );
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    final saved = <Map>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'saveTvPairing') saved.add(call.arguments as Map);
      return null;
    });
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));

    final token = List.filled(48, 't').join();
    final sockets = <WebSocket>[];
    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    final connections = server.transform(WebSocketTransformer()).listen((
      socket,
    ) {
      sockets.add(socket);
      socket.listen((data) {
        final message = jsonDecode(data as String) as Map;
        if (message['type'] == 'resume' && message['sessionToken'] == token) {
          socket.add(jsonEncode({'type': 'paired', 'sessionToken': token}));
        }
      });
    });
    final client = TvSubtitleClient.forTesting();
    addTearDown(() async {
      await client.disconnect();
      for (final socket in sockets) {
        await socket.close();
      }
      await connections.cancel();
      await server.close(force: true);
    });

    final scans = <int>[];
    var network = <String>[];
    client.scanPort = (port) async {
      scans.add(port);
      return network;
    };
    // Nothing listens at the saved address (IPv6 loopback). A TV that is off
    // is looked for once, not at every retry.
    await client.restorePairing('[::1]:${server.port}', token);
    expect(client.isConnected, isFalse);
    expect(scans, [server.port]);
    await Future<void>.delayed(const Duration(milliseconds: 2300));
    expect(scans, hasLength(1));

    network = ['127.0.0.1'];
    // Does nothing while the client's own attempt is still under way.
    for (var i = 0; i < 20 && !client.isConnected; i++) {
      await client.retrySavedPairing();
      if (client.isConnected) break;
      await Future<void>.delayed(const Duration(milliseconds: 250));
    }
    expect(client.isConnected, isTrue);
    expect(client.address, '127.0.0.1:${server.port}');
    expect(saved.single['address'], '127.0.0.1:${server.port}');
    expect(saved.single['sessionToken'], token);
  });

  test('the IP address alone is enough for a TV', () {
    const full = 'wss://192.168.1.9:43823';
    for (final typed in [
      '192.168.1.9',
      ' 192.168.1.9:43823 ',
      'wss://192.168.1.9',
      full,
    ]) {
      expect(TvSubtitleClient.completeAddress(typed), full);
    }
    // An older TV app's own address, and anything that is not a home address.
    for (final typed in ['192.168.1.9:43822', '192.168.1.', '8.8.8.8', 'tv:1']) {
      expect(TvSubtitleClient.completeAddress(typed), typed);
    }
  });

  test('on iPhone the first pairing finds TVs by the TV app ports', () async {
    debugDefaultTargetPlatformOverride = TargetPlatform.iOS;
    addTearDown(() => debugDefaultTargetPlatformOverride = null);
    final client = TvSubtitleClient.forTesting();
    var round = 0;
    client.scanPort = (port) async {
      // Nothing gets through before the local network permission is given.
      if (port == TvSubtitleClient.receiverPort) round++;
      if (round < 2) return const [];
      return port == TvSubtitleClient.secureReceiverPort
          ? ['192.168.1.9']
          : ['192.168.1.9', '192.168.1.12'];
    };
    // A TV app without the encrypted port is offered with the plain one; the
    // other keeps its encrypted one although the permission came in between.
    expect(await client.discoverReceivers(), [
      '192.168.1.12:43822',
      'wss://192.168.1.9:43823',
    ]);
    expect(round, 2);

    client
      ..scanPort = ((_) async => const [])
      ..portSearchTime = Duration.zero;
    expect(await client.discoverReceivers(), isEmpty);
  });

  test('a client that was not connected does nothing after a suspension', () async {
    final client = TvSubtitleClient.forTesting();
    await client.reconnectAfterSuspension();
    expect(client.isConnected, isFalse);
    expect(client.isConnecting, isFalse);
  });
}
