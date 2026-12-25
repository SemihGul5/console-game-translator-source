import 'dart:io';

import 'lan_tv_address.dart';

/// Looks for devices on the local network by trying a TCP port on every
/// address. Unlike a broadcast it needs no multicast entitlement on iPhone.
abstract final class LanScan {
  /// How often a TV that does not answer may be looked for: the reconnect
  /// timers run every 30 s at most, also while the TV is simply switched off.
  static const retryInterval = Duration(minutes: 1);

  /// The addresses on the phone's networks (/24) with [port] open, in order.
  /// [progress] gets 0..1.
  static Future<List<String>> openHosts(
    int port, {
    void Function(double progress)? progress,
  }) async {
    final Set<String> own;
    try {
      own = (await LanTvAddress.localAddresses()).toSet();
    } on Exception {
      return const [];
    }
    final prefixes = {
      for (final address in own) address.substring(0, address.lastIndexOf('.')),
    };
    final hosts = [
      for (final prefix in prefixes)
        for (var last = 1; last < 255; last++)
          if (!own.contains('$prefix.$last')) '$prefix.$last',
    ];
    final found = <String>[];
    var done = 0;
    var next = 0;
    Future<void> worker() async {
      while (next < hosts.length) {
        final host = hosts[next++];
        try {
          final socket = await Socket.connect(
            host,
            port,
            timeout: const Duration(milliseconds: 600),
          );
          socket.destroy();
          found.add(host);
        } on Exception {
          // Nothing listening there.
        }
        done++;
        progress?.call(done / hosts.length);
      }
    }

    await Future.wait([for (var i = 0; i < 48; i++) worker()]);
    found.sort((a, b) {
      final left = a.split('.').map(int.parse).toList();
      final right = b.split('.').map(int.parse).toList();
      for (var i = 0; i < 4; i++) {
        if (left[i] != right[i]) return left[i].compareTo(right[i]);
      }
      return 0;
    });
    return found;
  }
}
