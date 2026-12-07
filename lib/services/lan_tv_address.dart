import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// TV setup accepts literal private IPv4 addresses, never URLs or DNS names.
abstract final class LanTvAddress {
  /// Keyboard for typing an IPv4 address. iPhone's number pad has no dot and its
  /// decimal pad shows the locale separator (a comma in Turkish), so iOS uses the
  /// numbers-and-punctuation keyboard that Flutter opens for `datetime`.
  static TextInputType get ipv4Keyboard => defaultTargetPlatform == TargetPlatform.iOS
      ? TextInputType.datetime
      : TextInputType.number;

  /// Canonical dotted decimal. Apple's parser also accepts leading zeros
  /// ("192.168.01.2"), which Android rejects; check the form on every platform.
  static final _dottedDecimal = RegExp(
    r'^(?:(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$',
  );

  static bool isPrivateIpv4(String value) {
    if (!_dottedDecimal.hasMatch(value)) return false;
    final address = InternetAddress.tryParse(value);
    if (address == null ||
        address.type != InternetAddressType.IPv4 ||
        address.address != value) {
      return false;
    }
    final b = address.rawAddress;
    return b[0] == 10 ||
        (b[0] == 172 && b[1] >= 16 && b[1] <= 31) ||
        (b[0] == 192 && b[1] == 168);
  }

  static Future<List<String>> localAddresses() async {
    final interfaces = await NetworkInterface.list(
      type: InternetAddressType.IPv4,
    );
    return interfaces
        .expand((i) => i.addresses)
        .map((a) => a.address)
        .where(isPrivateIpv4)
        .toSet()
        .toList();
  }
}
