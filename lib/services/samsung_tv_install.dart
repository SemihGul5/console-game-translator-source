import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'lan_scan.dart';
import 'lan_tv_address.dart';

/// What a Samsung TV says about itself on the local network (port 8001).
class SamsungTvInfo {
  const SamsungTvInfo({
    required this.host,
    this.name = '',
    this.model = '',
    this.developerMode,
    this.developerIp = '',
  });

  final String host;
  final String name;
  final String model;

  /// Null when the TV does not say.
  final bool? developerMode;

  /// "Host PC IP" in the TV's developer mode window.
  final String developerIp;

  /// Null when the answer is not from a Samsung TV.
  static SamsungTvInfo? parse(String host, String body) {
    try {
      final json = jsonDecode(body);
      final device = json is Map ? json['device'] : null;
      if (device is! Map) return null;
      String field(String key) => device[key]?.toString().trim() ?? '';
      if (!field('type').toLowerCase().contains('samsung') &&
          field('OS').toLowerCase() != 'tizen') {
        return null;
      }
      final mode = field('developerMode');
      return SamsungTvInfo(
        host: host,
        name: field('name'),
        model: field('modelName'),
        developerMode: mode.isEmpty ? null : mode == '1',
        developerIp: field('developerIP'),
      );
    } on FormatException {
      return null;
    }
  }
}

/// Why a TV refused the phone's connection.
enum SamsungTvRefusal {
  otherNetwork,
  developerModeOff,
  otherHostIp,
  notRestarted,
  unknown,
}

/// "Samsung TV’ye telefondan kur (Beta)": the install itself is native
/// (SamsungTvAppInstaller.kt); finding the TV is done here.
abstract final class SamsungTvInstall {
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );
  static const _infoPort = 8001;

  static bool get supported =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  @visibleForTesting
  static Future<List<String>> Function(void Function(double)? progress) scan =
      (progress) => LanScan.openHosts(_infoPort, progress: progress);

  @visibleForTesting
  static Future<String?> Function(String host) readInfo = _readInfo;

  @visibleForTesting
  static Future<List<String>> Function() phoneAddresses =
      LanTvAddress.localAddresses;

  static Future<List<String>> localAddresses() async {
    try {
      return await phoneAddresses();
    } on Exception {
      return const [];
    }
  }

  static Future<List<SamsungTvInfo>> findTvs({
    void Function(double progress)? progress,
  }) async {
    final hosts = await scan(progress);
    final infos = await Future.wait(hosts.map(info));
    return infos.nonNulls.toList();
  }

  static Future<SamsungTvInfo?> info(String host) async {
    final body = await readInfo(host);
    return body == null ? null : SamsungTvInfo.parse(host, body);
  }

  static Future<String?> _readInfo(String host) async {
    final client = HttpClient()..connectionTimeout = const Duration(seconds: 3);
    try {
      return await () async {
        final request = await client.getUrl(
          Uri(scheme: 'http', host: host, port: _infoPort, path: '/api/v2/'),
        );
        final response = await request.close();
        if (response.statusCode != HttpStatus.ok) return null;
        return response.transform(utf8.decoder).join();
      }().timeout(const Duration(seconds: 5));
    } on Exception {
      return null;
    } finally {
      client.close(force: true);
    }
  }

  static String _network(String address) =>
      address.substring(0, address.lastIndexOf('.'));

  /// The phone's address the TV must be given: the one on the TV's network.
  static String? phoneAddressFor(String host, List<String> phone) {
    if (phone.isEmpty) return null;
    if (!host.contains('.')) return phone.first;
    return phone.firstWhere(
      (address) => _network(address) == _network(host),
      orElse: () => phone.first,
    );
  }

  static SamsungTvRefusal refusal(
    String host,
    SamsungTvInfo? tv,
    List<String> phone,
  ) {
    if (phone.isNotEmpty &&
        !phone.any((address) => _network(address) == _network(host))) {
      return SamsungTvRefusal.otherNetwork;
    }
    if (tv == null || tv.developerMode == null) return SamsungTvRefusal.unknown;
    if (tv.developerMode == false) return SamsungTvRefusal.developerModeOff;
    if (tv.developerIp.isEmpty || phone.isEmpty) {
      return SamsungTvRefusal.unknown;
    }
    return phone.contains(tv.developerIp)
        ? SamsungTvRefusal.notRestarted
        : SamsungTvRefusal.otherHostIp;
  }

  /// False when an install is already running. [replace]: the user agreed to
  /// remove the copy that is on the TV now.
  static Future<bool> start(String host, {bool replace = false}) async =>
      await _channel.invokeMethod<bool>('startSamsungTvInstall', {
        'host': host,
        'replace': replace,
      }) ??
      false;

  static Future<Map<String, Object?>> status() async =>
      await _channel.invokeMapMethod<String, Object?>(
        'getSamsungTvInstallStatus',
      ) ??
      const {'step': 'idle', 'running': false};

  static Future<void> cancel() =>
      _channel.invokeMethod<void>('cancelSamsungTvInstall');
}
