// SPDX-License-Identifier: AGPL-3.0-only
// The TV's remote-control connection against a pretend TV on this computer.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/services/samsung_remote.dart';

class _FakeTv {
  late HttpServer server;
  final requests = <Uri>[];
  final messages = <Map>[];

  /// What the TV sends on connecting.
  Object? greeting = {
    'event': 'ms.channel.connect',
    'data': {'token': 12345678},
  };

  /// The apps it lists; null: no answer.
  List<Map>? apps = [
    {'appId': 'other', 'app_type': 2},
    {'appId': SamsungRemote.appId, 'app_type': 2},
  ];

  Future<void> start() async {
    server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    server.listen((request) async {
      requests.add(request.uri);
      final socket = await WebSocketTransformer.upgrade(request);
      socket.add('not json');
      if (greeting != null) socket.add(jsonEncode(greeting));
      socket.listen((raw) {
        final message = jsonDecode(raw as String) as Map;
        messages.add(message);
        if ((message['params'] as Map)['event'] == 'ed.installedApp.get' &&
            apps != null) {
          socket.add(
            jsonEncode({
              'event': 'ed.installedApp.get',
              'data': {'data': apps},
            }),
          );
        }
      });
    });
  }

  List<Map> get launches => [
    for (final message in messages)
      if ((message['params'] as Map)['event'] == 'ed.apps.launch')
        (message['params'] as Map)['data'] as Map,
  ];
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late _FakeTv tv;
  final opened = <(Uri, String?)>[];

  setUp(() async {
    HttpOverrides.global = null;
    opened.clear();
    tv = _FakeTv();
    await tv.start();
    addTearDown(() => tv.server.close(force: true));
  });

  SamsungRemote remote({
    String? token,
    String? fingerprint,
    bool secure = true,
  }) =>
      SamsungRemote(
          '192.168.1.40',
          token: token,
          fingerprint: fingerprint,
          inspect: (host, port) async {
            expect((host, port), ('192.168.1.40', 8002));
            if (!secure) throw const SocketException('closed');
            return 'cert-1';
          },
          openSocket: (uri, fingerprint) {
            opened.add((uri, fingerprint));
            return WebSocket.connect(
              uri
                  .replace(
                    scheme: 'ws',
                    host: '127.0.0.1',
                    port: tv.server.port,
                  )
                  .toString(),
            );
          },
        )
        ..answerTimeout = const Duration(milliseconds: 400)
        ..quietTimeout = const Duration(milliseconds: 200)
        ..listTimeout = const Duration(milliseconds: 200);

  const params = {'address': '192.168.1.5:43824', 'code': '123456'};
  Future<SamsungRemoteResult> open(
    SamsungRemote remote, {
    bool mayAsk = true,
    bool known = false,
    bool Function()? connected,
    void Function()? onAsk,
  }) => remote.open(
    params,
    mayAsk: mayAsk,
    knownInstalled: known,
    connected: connected ?? () => false,
    onAsk: onAsk,
  );

  test('asks once, keeps the permission and hands over the address', () async {
    final client = remote();
    expect(await open(client), SamsungRemoteResult.sent);
    expect(client.token, '12345678');
    expect(client.fingerprint, 'cert-1');
    final (uri, pin) = opened.single;
    expect(uri.scheme, 'wss');
    expect(uri.path, '/api/v2/channels/samsung.remote.control');
    expect(
      utf8.decode(base64.decode(uri.queryParameters['name']!)),
      'Console Game Translator',
    );
    expect(uri.queryParameters, isNot(contains('token')));
    expect(pin, 'cert-1');
    final launch = tv.launches.single;
    expect(launch['appId'], 'CGTransTV1.Receiver');
    expect(launch['action_type'], 'DEEP_LINK');
    expect(jsonDecode(launch['metaTag'] as String), params);

    expect(await open(client), SamsungRemoteResult.sent);
    expect(tv.requests.last.queryParameters['token'], '12345678');
  });

  test('an app the TV lists as its own kind is launched that way', () async {
    tv.apps = [
      {'appId': SamsungRemote.appId, 'app_type': 4},
    ];
    await open(remote());
    expect(tv.launches.single['action_type'], 'NATIVE_LAUNCH');
  });

  test('a missing app is not opened: the TV would show its store', () async {
    tv.apps = [];
    expect(await open(remote()), SamsungRemoteResult.notInstalled);
    tv.apps = null;
    expect(await open(remote()), SamsungRemoteResult.notInstalled);
    expect(tv.launches, isEmpty);
    // Known to be there: some TVs do not list a developer's app.
    expect(await open(remote(), known: true), SamsungRemoteResult.sent);
  });

  test('the refusal and the silence of the TV are not an opened app', () async {
    tv.greeting = {'event': 'ms.channel.unauthorized'};
    final client = remote(token: 'old', fingerprint: 'cert-1');
    expect(await open(client), SamsungRemoteResult.denied);
    expect(client.token, isNull);
    tv.greeting = {'event': 'ms.channel.timeOut'};
    expect(await open(remote()), SamsungRemoteResult.denied);
    tv.greeting = null;
    expect(await open(remote()), SamsungRemoteResult.denied);
    expect(tv.messages, isEmpty);
  });

  test('without a permission nothing is shown on the TV in the background', () async {
    expect(await open(remote(), mayAsk: false), SamsungRemoteResult.notAsked);
    // Another certificate: the permission belonged to another TV.
    expect(
      await open(remote(token: 'old', fingerprint: 'cert-0'), mayAsk: false),
      isNot(SamsungRemoteResult.sent),
    );
    expect(tv.requests, isEmpty);
    expect(
      await open(remote(token: 't', fingerprint: 'cert-1'), mayAsk: false),
      SamsungRemoteResult.sent,
    );
  });

  test('an app that connected meanwhile is not started again', () async {
    var connected = false;
    final client = remote();
    final result = open(client, connected: () => connected);
    connected = true;
    expect(await result, SamsungRemoteResult.alreadyConnected);
    expect(tv.launches, isEmpty);
  });

  test('a TV of 2016 without the encrypted connection', () async {
    expect(await open(remote(secure: false)), SamsungRemoteResult.sent);
    final (uri, pin) = opened.single;
    expect((uri.scheme, uri.port, pin), ('ws', 8001, null));
  });

  test('the waiting question is reported, and cancelling ends it', () async {
    tv.greeting = null;
    final client = remote()..answerTimeout = const Duration(seconds: 20);
    var asks = 0;
    final result = open(
      client,
      onAsk: () {
        asks++;
        client.cancel();
      },
    );
    expect(await result, isNot(SamsungRemoteResult.sent));
    expect(asks, 1);
  });
}
