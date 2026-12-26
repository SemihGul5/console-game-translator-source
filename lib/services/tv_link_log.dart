import 'dart:async';
import 'dart:io';

import 'package:flutter/services.dart';

/// Lines about the connection to the TV for the phone's session log: they reach
/// us only in an e-mail the user sends ("Sorun bildir"). No subtitles, codes or
/// tokens; the native side hides addresses.
abstract final class TvLinkLog {
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/problem_report',
  );

  static void add(String tv, String text) => unawaited(
    // iPhone keeps no such log.
    _channel
        .invokeMethod<void>('note', {'source': tv, 'text': text})
        .catchError((Object _) {}),
  );

  /// Says goodbye without waiting for a TV that no longer reads: Dart's close
  /// ends only when everything sent before has left the phone, which over a
  /// dead connection takes many minutes and kept the app on "Bağlanıyor".
  static Future<void> close(WebSocket? socket, [int? code, String? reason]) async {
    try {
      await socket?.close(code, reason).timeout(const Duration(seconds: 1));
    } on Exception {
      // The connection is dropped either way.
    }
  }

  /// Why a connection attempt failed, without the address.
  static String reason(Object error) => switch (error) {
    SocketException(:final osError?) => 'ağ hatası ${osError.errorCode}',
    TimeoutException() => 'süre doldu',
    _ => error.runtimeType.toString(),
  };

  /// How a connection ended: who closed it and with what.
  static String ending(WebSocket socket) {
    final code = socket.closeCode;
    if (code == null) return 'bağlantı kesildi';
    final reason = socket.closeReason ?? '';
    return 'kod $code${reason.isEmpty ? '' : ' $reason'}';
  }

  /// The TV answers but nothing listens there: its app is not running.
  static bool isRefused(Object error) =>
      error is SocketException &&
      const {61, 111, 1225, 10061}.contains(error.osError?.errorCode);
}
