import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';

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

  /// The start of the addresses on this phone's network, e.g. `192.168.1.`:
  /// Wi-Fi first, then a home network, so mobile data or a VPN does not win.
  static String? prefixOf(Iterable<({String interface, String address})> own) {
    int rank(({String interface, String address}) one) =>
        one.interface == 'en0' || one.interface.startsWith('wlan')
        ? 0
        : one.address.startsWith('192.168.')
        ? 1
        : 2;
    final candidates = [
      for (final one in own)
        if (isPrivateIpv4(one.address)) one,
    ];
    if (candidates.isEmpty) return null;
    final best = candidates.reduce((a, b) => rank(b) < rank(a) ? b : a).address;
    return best.substring(0, best.lastIndexOf('.') + 1);
  }

  /// Fills an empty address field with the start every device at home shares,
  /// so only the last number is left to type. It stays editable.
  static Future<void> prefill(TextEditingController field) async {
    if (field.text.isNotEmpty) return;
    var left = false;
    void onEdit() => left = true;
    field.addListener(onEdit);
    String? prefix;
    try {
      prefix = prefixOf([
        for (final interface in await listInterfaces())
          for (final address in interface.addresses)
            (interface: interface.name, address: address.address),
      ]);
    } catch (_) {
      // The address is typed in whole, as before.
    }
    // The screen may be gone, or the user may have started typing.
    try {
      field.removeListener(onEdit);
      if (prefix == null || left || field.text.isNotEmpty) return;
      field.value = TextEditingValue(
        text: prefix,
        selection: TextSelection.collapsed(offset: prefix.length),
      );
    } on FlutterError {
      // Disposed meanwhile.
    }
  }

  @visibleForTesting
  static Future<List<NetworkInterface>> Function() listInterfaces = () =>
      NetworkInterface.list(type: InternetAddressType.IPv4);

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
