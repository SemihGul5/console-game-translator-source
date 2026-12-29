// SPDX-License-Identifier: AGPL-3.0-only
// The messages and the way they are used are CouchSubs' TvSessionLauncher.kt (couchsubs-android, commit 556cb4d).
import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';

import 'tv_secure_transport.dart';

/// [denied]: the user refused on the TV, or nobody answered its question;
/// [notInstalled]: our app is not on this TV; [notAsked]: the TV would have
/// asked, which was not wanted now.
enum SamsungRemoteResult {
  sent,
  alreadyConnected,
  denied,
  notAsked,
  notInstalled,
  unreachable,
}

/// Opens our app on a Samsung TV through its remote-control connection. It is
/// the way without developer mode or with another device's Host PC IP; the TV
/// asks once and gives a [token].
class SamsungRemote {
  SamsungRemote(
    this.host, {
    this.token,
    this.fingerprint,
    this.openSocket,
    this.inspect = TvSecureTransport.inspect,
  });

  static const appId = 'CGTransTV1.Receiver';
  static const port = 8002;

  /// TVs of 2016 may only have the unencrypted one.
  static const oldPort = 8001;
  static final _name = base64.encode(utf8.encode('Console Game Translator'));

  final String host;
  String? token;
  String? fingerprint;

  final Future<WebSocket> Function(Uri uri, String? fingerprint)? openSocket;
  final Future<String> Function(String host, int port) inspect;

  @visibleForTesting
  Duration answerTimeout = const Duration(seconds: 60);
  @visibleForTesting
  Duration quietTimeout = const Duration(seconds: 6);
  @visibleForTesting
  Duration listTimeout = const Duration(seconds: 3);

  static Uri uri(String host, {String? token, bool secure = true}) => Uri(
    scheme: secure ? 'wss' : 'ws',
    host: host,
    port: secure ? port : oldPort,
    path: '/api/v2/channels/samsung.remote.control',
    queryParameters: {'name': _name, 'token': ?token},
  );

  static const listRequest =
      '{"method":"ms.channel.emit","params":{"event":"ed.installedApp.get","to":"host"}}';

  static String launchMessage(
    Map<String, Object?> params, {
    String actionType = 'DEEP_LINK',
  }) => jsonEncode({
    'method': 'ms.channel.emit',
    'params': {
      'event': 'ed.apps.launch',
      'to': 'host',
      'data': {
        'appId': appId,
        'action_type': actionType,
        'metaTag': jsonEncode(params),
      },
    },
  });

  /// Whether our app is in the TV's list, and the type the TV gives it; null
  /// when [message] is not that list.
  static ({bool installed, int? type})? installedApp(Map message) {
    final data = message['data'];
    final apps = data is Map ? data['data'] : null;
    if (message['event'] != 'ed.installedApp.get' || apps is! List) return null;
    for (final app in apps) {
      if (app is Map && app['appId'] == appId) {
        final type = app['app_type'];
        return (installed: true, type: type is int ? type : null);
      }
    }
    return (installed: false, type: null);
  }

  /// [params] reach the app (samsung_tv/platform.js). [mayAsk]: the TV may
  /// show its question now. [onAsk]: it is waiting for the user's answer.
  /// [knownInstalled]: our app was on this TV before and has connected since
  /// the last such try; otherwise nothing is sent for an app the TV does not
  /// list, which would open Samsung's store with an error.
  Future<SamsungRemoteResult> open(
    Map<String, Object?> params, {
    required bool mayAsk,
    required bool knownInstalled,
    required bool Function() connected,
    void Function()? onAsk,
  }) async {
    if (token == null && !mayAsk) return SamsungRemoteResult.notAsked;
    WebSocket? socket;
    _cancelled = false;
    var result = SamsungRemoteResult.unreachable;
    try {
      socket = await _connect(mayAsk);
      if (socket == null || _cancelled) return result;
      _socket = socket;
      final messages = StreamIterator<dynamic>(socket);
      Map? list;
      final answer = await _until(messages, mayAsk, onAsk);
      if (answer != 'ms.channel.connect') {
        return answer == null && !mayAsk
            ? SamsungRemoteResult.notAsked
            : SamsungRemoteResult.denied;
      }
      if (connected()) return SamsungRemoteResult.alreadyConnected;
      socket.add(listRequest);
      final deadline = DateTime.now().add(listTimeout);
      while (list == null) {
        final message = await _next(messages, deadline);
        if (message == null) break;
        if (installedApp(message) != null) list = message;
      }
      if (connected()) return SamsungRemoteResult.alreadyConnected;
      final app = list == null ? null : installedApp(list);
      // The list may leave out an app installed over developer mode.
      if (app?.installed != true && !knownInstalled) {
        return SamsungRemoteResult.notInstalled;
      }
      socket.add(
        launchMessage(
          params,
          actionType: app?.type == 4 ? 'NATIVE_LAUNCH' : 'DEEP_LINK',
        ),
      );
      result = SamsungRemoteResult.sent;
      // The TV has to read it before the connection closes.
      await Future<void>.delayed(const Duration(milliseconds: 300));
      return result;
    } on Exception {
      return result;
    } finally {
      unawaited(socket?.close().catchError((Object _) {}));
    }
  }

  WebSocket? _socket;
  bool _cancelled = false;

  void cancel() {
    _cancelled = true;
    unawaited(_socket?.close().catchError((Object _) {}));
  }

  /// The event that ended the TV's question; null when there was none in time.
  Future<String?> _until(
    StreamIterator<dynamic> messages,
    bool mayAsk,
    void Function()? onAsk,
  ) async {
    final asking = Timer(const Duration(seconds: 1), () => onAsk?.call());
    final deadline = DateTime.now().add(mayAsk ? answerTimeout : quietTimeout);
    try {
      while (true) {
        final message = await _next(messages, deadline);
        if (message == null) return null;
        final event = message['event'];
        if (event == 'ms.channel.connect') {
          final data = message['data'];
          final given = data is Map ? data['token'] : null;
          if (given != null && '$given'.isNotEmpty) token = '$given';
          return event as String;
        }
        if (event == 'ms.channel.unauthorized' ||
            event == 'ms.channel.timeOut') {
          token = null;
          return event as String;
        }
      }
    } finally {
      asking.cancel();
    }
  }

  Future<Map?> _next(StreamIterator<dynamic> messages, DateTime until) async {
    final left = until.difference(DateTime.now());
    if (left <= Duration.zero) return null;
    try {
      if (!await messages.moveNext().timeout(left)) return null;
    } on TimeoutException {
      return null;
    }
    final raw = messages.current;
    try {
      final value = raw is String && raw.length <= 1 << 20
          ? jsonDecode(raw)
          : null;
      return value is Map ? value : const {};
    } on FormatException {
      return const {};
    }
  }

  Future<WebSocket?> _connect(bool mayAsk) async {
    try {
      final seen = await inspect(host, port);
      if (fingerprint != null && fingerprint != seen) {
        // Another device at this address, or a TV that was reset: its answer
        // to the last question does not count for it.
        token = null;
      }
      if (token == null && !mayAsk) return null;
      fingerprint = seen;
      return await _open(uri(host, token: token), fingerprint);
    } on SocketException {
      // Not there: the old one below.
    } on Exception {
      return null;
    }
    if (!mayAsk) return null;
    try {
      return await _open(uri(host, secure: false), null);
    } on Exception {
      return null;
    }
  }

  Future<WebSocket> _open(Uri uri, String? fingerprint) async {
    if (openSocket != null) return openSocket!(uri, fingerprint);
    final http = fingerprint == null
        ? null
        : TvSecureTransport.pinnedClient(fingerprint);
    try {
      return await WebSocket.connect(
        uri.toString(),
        customClient: http,
        compression: CompressionOptions.compressionOff,
      ).timeout(const Duration(seconds: 8));
    } finally {
      http?.close();
    }
  }
}
