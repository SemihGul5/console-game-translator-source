// SPDX-License-Identifier: AGPL-3.0-only
// The keeper's cases are CouchSubs' LgKeeperTest.kt and SSAPClientTests.swift.
import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/services/lg_app_keeper.dart';
import 'package:gametranslate/services/lg_webos_client.dart';

const _app = LgKeeperRule.appId;

class _Control implements LgControl {
  _Control(this.foreground);
  final List<String> foreground;
  final launches = <int?>[];
  int reconnects = 0;
  int asked = 0;
  Object? error;
  @override
  bool isConnected = true;
  @override
  void reconnect() => reconnects++;
  @override
  Future<String> foregroundAppId() async {
    asked++;
    if (error != null) throw error!;
    return foreground.isEmpty ? _app : foreground.removeAt(0);
  }

  @override
  Future<void> launch({int? seenInput}) async => launches.add(seenInput);
}

/// A TV's second-screen API, as strict about permissions as a real one.
class _Tv {
  late HttpServer server;
  final messages = <Map>[];
  final sockets = <WebSocket>[];
  String foreground = 'com.webos.app.hdmi2';
  bool grants = true;

  Future<void> start() async {
    server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    server.transform(WebSocketTransformer()).listen((socket) {
      sockets.add(socket);
      var permissions = const [];
      socket.listen((raw) {
        final message = jsonDecode(raw as String) as Map;
        messages.add(message);
        void answer(Map reply) =>
            socket.add(jsonEncode({'id': message['id'], ...reply}));
        final payload = message['payload'] as Map?;
        if (message['type'] == 'register') {
          permissions = (payload!['manifest'] as Map)['permissions'] as List;
          if (payload['client-key'] != 'key' || !grants) {
            answer({
              'type': 'response',
              'payload': {'pairingType': 'PROMPT', 'returnValue': true},
            });
          }
          answer(
            grants
                ? {
                    'type': 'registered',
                    'payload': {'client-key': 'key'},
                  }
                : {'type': 'error', 'error': '403 denied'},
          );
          return;
        }
        final uri = message['uri'] as String;
        final needed = uri.endsWith('getForegroundAppInfo')
            ? 'READ_RUNNING_APPS'
            : uri.endsWith('launch')
            ? 'LAUNCH'
            : 'WRITE_NOTIFICATION_TOAST';
        if (!permissions.contains(needed)) {
          return answer({
            'type': 'error',
            'error': '401 insufficient permissions',
          });
        }
        answer({
          'type': 'response',
          'payload': uri.endsWith('getForegroundAppInfo')
              ? {'appId': foreground, 'windowId': ''}
              : {'returnValue': true},
        });
      });
    });
  }

  LgWebOsClient client({bool keeper = true}) => LgWebOsClient.forTesting(
    openSocket: (_, _) => WebSocket.connect('ws://127.0.0.1:${server.port}'),
    keeper: keeper,
  );
}

void main() {
  var now = DateTime(2026, 12, 29, 20);
  late LgKeeperRule rule;
  setUp(() => rule = LgKeeperRule(() => now));
  void wait(int seconds) => now = now.add(Duration(seconds: seconds));

  test('the PS button is never counted as insisting', () {
    for (var i = 0; i < 20; i++) {
      wait(6);
      expect(rule.decide('com.webos.app.hdmi2', 2), isTrue);
      wait(3);
      expect(rule.decide(_app, 2), isFalse);
    }
    expect(rule.stoodDown, isFalse);
  });

  test('another HDMI number is respected after three returns', () {
    for (var i = 0; i < LgKeeperRule.standDownAfter; i++) {
      wait(10);
      expect(rule.decide('com.webos.app.hdmi1', 2), isTrue);
    }
    wait(10);
    expect(rule.decide('com.webos.app.hdmi1', 2), isFalse);
    expect(rule.stoodDown, isTrue);
    expect(rule.decide('com.webos.app.hdmi2', 2), isFalse);
    rule.decide(_app, 2); // The user opened our app again.
    expect(rule.stoodDown, isFalse);
    expect(rule.decide('com.webos.app.hdmi2', 2), isTrue);
  });

  test('occasional input switches never stand it down', () {
    for (var i = 0; i < 10; i++) {
      wait(60);
      expect(rule.decide('com.webos.app.livetv', 2), isTrue);
    }
  });

  test('other apps, Home and a TV that does not say are left alone', () {
    for (final id in ['netflix', 'com.webos.app.home', 'youtube.leanback.v4', '']) {
      expect(rule.decide(id, 2), isFalse, reason: id);
    }
    expect(rule.decide('com.webos.app.livetv', 2), isTrue);
  });

  test('an endless CEC loop ends', () {
    var launches = 0;
    for (var i = 0; i < 20; i++) {
      wait(3);
      if (rule.decide('com.webos.app.hdmi3', 3)) launches++;
    }
    expect(launches, LgKeeperRule.consoleLoopLimit);
    expect(rule.stoodDown, isTrue);
  });

  test('which other input the TV went to', () {
    expect(LgKeeperRule.seenInput('com.webos.app.hdmi1', 2), 1);
    expect(LgKeeperRule.seenInput('com.webos.app.hdmi2', 2), isNull);
    expect(LgKeeperRule.seenInput('com.webos.app.hdmi7', 2), isNull);
    expect(LgKeeperRule.seenInput('com.webos.app.externalinput.av1', 2), isNull);
    expect(LgKeeperRule.seenInput('com.webos.app.hdmi3', null), 3);
    expect(LgKeeperRule.isConsoleInput('com.webos.app.hdmi2', null), isFalse);
  });

  group('keeper', () {
    var left = false;
    final log = <String>[];
    setUp(() {
      left = false;
      log.clear();
    });
    LgAppKeeper keep(_Control control) => LgAppKeeper(
      control,
      shownPort: () => 2,
      left: () => left,
      log: log.add,
      rule: rule,
    );

    test('brings the app back at the next look, once, and says which input '
        'was wrong', () async {
      final control = _Control([
        _app,
        'com.webos.app.hdmi2',
        'com.webos.app.hdmi2', // Still named while the app comes to front.
        'com.webos.app.hdmi1',
        'com.webos.app.livetv',
      ]);
      final keeper = keep(control);
      await keeper.tick();
      expect(control.launches, isEmpty);
      wait(1);
      await keeper.tick();
      expect(control.launches, [null]);
      wait(1);
      await keeper.tick();
      expect(control.asked, 2, reason: 'waits until the app is in front');
      control.foreground.removeAt(0);
      for (var i = 0; i < 2; i++) {
        wait(3);
        await keeper.tick();
      }
      expect(control.launches, [null, 1, null]);
      expect(log.first, contains('com.webos.app.hdmi2'));
    });

    test('half an hour with an open app: no launch, whatever the connection '
        'does', () async {
      final control = _Control([]);
      final keeper = keep(control);
      for (var second = 0; second < 1800; second++) {
        wait(1);
        control.isConnected = second % 20 != 0;
        await keeper.tick();
      }
      expect(control.launches, isEmpty);
      expect(control.reconnects, 90);
    });

    test('not after the user left the app on the TV', () async {
      final control = _Control(['com.webos.app.hdmi2']);
      left = true;
      await keep(control).tick();
      expect(control.launches, isEmpty);
    });

    test('a TV that refuses the question is not asked for ever', () async {
      final control = _Control([])..error = StateError('401');
      final keeper = keep(control);
      for (var i = 0; i < 30; i++) {
        wait(1);
        await keeper.tick();
      }
      expect(control.asked, 5);
      expect(log, hasLength(1));
    });
  });

  group('the TV\'s API', () {
    late _Tv tv;
    setUp(() async {
      HttpOverrides.global = null;
      tv = _Tv();
      await tv.start();
    });
    tearDown(() => tv.server.close(force: true));

    test('asks for its own permission, sees the input and opens the app with '
        'the session', () async {
      final client = tv.client()
        ..launchParams = () => {'address': '192.168.1.5:1', 'session': 's'};
      addTearDown(client.disconnect);
      await client.connect('192.168.1.25', encrypted: false);
      expect(client.clientKey, 'key');
      expect(await client.foregroundAppId(), 'com.webos.app.hdmi2');
      await client.launch(seenInput: 1);
      final manifest = (tv.messages.first['payload'] as Map)['manifest'] as Map;
      expect(manifest['permissions'], ['LAUNCH', 'READ_RUNNING_APPS']);
      expect(tv.messages.last['uri'], 'ssap://system.launcher/launch');
      expect(tv.messages.last['payload'], {
        'id': _app,
        'params': {'address': '192.168.1.5:1', 'session': 's', 'seenInput': 1},
      });
    });

    test('notifications still ask for nothing but notifications', () async {
      final client = tv.client(keeper: false);
      addTearDown(client.disconnect);
      await client.connect('192.168.1.25', encrypted: false);
      final manifest = (tv.messages.first['payload'] as Map)['manifest'] as Map;
      expect(manifest['permissions'], ['WRITE_NOTIFICATION_TOAST']);
      await client.testNotification('Merhaba');
      await expectLater(client.foregroundAppId(), throwsStateError);
      expect(client.isConnected, isTrue);
    });

    test('a permission taken back is not asked for in the game again and again',
        () async {
      tv.grants = false;
      final client = tv.client()
        ..host = '192.168.1.25'
        ..secure = false
        ..clientKey = 'key';
      addTearDown(client.disconnect);
      client.reconnect();
      for (var i = 0; i < 100 && client.clientKey != null; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 10));
      }
      expect(client.clientKey, isNull);
      await Future<void>.delayed(const Duration(milliseconds: 2500));
      expect(tv.messages, hasLength(1));
      expect(client.isConnecting, isFalse);
    });
  });
}
