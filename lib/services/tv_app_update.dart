import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'app_links.dart';
import 'tv_output_service.dart';

/// One downloadable TV app build from the website's `downloads/android-tv.json`.
@immutable
class TvAppApk {
  const TvAppApk({
    required this.abi,
    required this.url,
    required this.sha256,
    required this.bytes,
  });

  final String abi;
  final String url;
  final String sha256;
  final int bytes;

  Map<String, Object> toMap() => {
    'abi': abi,
    'url': url,
    'sha256': sha256,
    'bytes': bytes,
  };
}

/// The newest Android TV app the website offers.
@immutable
class TvAppRelease {
  const TvAppRelease({
    required this.version,
    required this.versionCode,
    required this.apks,
  });

  final String version;
  final int versionCode;
  final List<TvAppApk> apks;

  /// Reads the manifest [value] fetched from [source]; null when it is not usable.
  static TvAppRelease? parse(Object? value, Uri source) {
    if (value is! Map) return null;
    if (value['applicationId'] != tvAppPackage) return null;
    final versionCode = value['versionCode'];
    final version = value['version'];
    if (versionCode is! num || versionCode <= 0 || version is! String) {
      return null;
    }
    final rawApks = value['apks'];
    if (rawApks is! List) return null;
    final downloadUrl = value['downloadUrl'];
    final apks = <TvAppApk>[];
    for (final raw in rawApks) {
      if (raw is! Map) continue;
      final sha256 = raw['sha256'];
      final bytes = raw['bytes'];
      if (sha256 is! String ||
          !RegExp(r'^[0-9a-fA-F]{64}$').hasMatch(sha256) ||
          bytes is! num ||
          bytes <= 0) {
        continue;
      }
      // A build's own link; a single build may use the manifest's download
      // link; otherwise the file sits next to the manifest.
      final url = raw['url'] is String
          ? raw['url'] as String
          : rawApks.length == 1 && downloadUrl is String
          ? downloadUrl
          : raw['file'] is String
          ? source.resolve(raw['file'] as String).toString()
          : null;
      final uri = url == null ? null : Uri.tryParse(url);
      if (uri == null || uri.scheme != 'https' || uri.host.isEmpty) continue;
      apks.add(
        TvAppApk(
          abi: raw['abi'] is String ? raw['abi'] as String : 'universal',
          url: uri.toString(),
          sha256: sha256.toLowerCase(),
          bytes: bytes.toInt(),
        ),
      );
    }
    if (apks.isEmpty) return null;
    return TvAppRelease(
      version: version,
      versionCode: versionCode.toInt(),
      apks: List.unmodifiable(apks),
    );
  }
}

const tvAppPackage = 'com.abrebostudio.consolegametranslator_tv';

/// "TV uygulaması güncellendi": compares the paired Android TV app's version
/// with the website's newest build. The phone shows the update window once per
/// new build; until the TV is updated the home screen's TV card keeps an
/// update button.
class TvAppUpdates extends ChangeNotifier {
  TvAppUpdates._() {
    TvOutputService.instance.connectionStateChanges.listen((_) {
      notifyListeners();
      if (TvOutputService.instance.isConnected) unawaited(refresh());
    });
  }

  static final instance = TvAppUpdates._();
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  /// TV apps report their version from this build (1.0.8) on; one that says
  /// nothing is taken for the build before it.
  static const firstReportingVersionCode = 10;

  TvAppRelease? _latest;
  DateTime? _checkedAt;
  Future<void>? _refreshing;

  TvAppRelease? get latest => _latest;

  bool get _androidTvConnected =>
      TvOutputService.instance.kind == TvOutputKind.android &&
      TvOutputService.instance.isConnected;

  /// The TV's version code; a TV app too old to say is counted as 1.0.7.
  int get tvVersionCode =>
      TvOutputService.instance.androidTvAppVersionCode ??
      firstReportingVersionCode - 1;

  String? get tvVersionName =>
      TvOutputService.instance.androidTvAppVersionName;

  /// An Android TV is paired and the website has a newer TV app for it.
  bool get updateAvailable {
    final latest = _latest;
    return _androidTvConnected &&
        latest != null &&
        tvVersionCode < latest.versionCode;
  }

  /// Reads the website's manifest again unless it was read in the last
  /// [maxAge] (pass [force] to skip that).
  Future<void> refresh({
    bool force = false,
    Duration maxAge = const Duration(minutes: 30),
  }) {
    final checkedAt = _checkedAt;
    if (!force &&
        checkedAt != null &&
        DateTime.now().difference(checkedAt) < maxAge) {
      return Future.value();
    }
    return _refreshing ??= _fetch().whenComplete(() => _refreshing = null);
  }

  Future<void> _fetch() async {
    final info = await AppInformation.load();
    final source = manifestUri(info);
    if (source == null) return;
    final client = HttpClient()..connectionTimeout = const Duration(seconds: 10);
    try {
      final request = await client.getUrl(source);
      request.headers.set(HttpHeaders.cacheControlHeader, 'no-cache');
      final response = await request.close().timeout(
        const Duration(seconds: 15),
      );
      if (response.statusCode != HttpStatus.ok) return;
      final body = await response
          .transform(utf8.decoder)
          .join()
          .timeout(const Duration(seconds: 15));
      final release = TvAppRelease.parse(jsonDecode(body), source);
      if (release == null) return;
      _latest = release;
      _checkedAt = DateTime.now();
      notifyListeners();
    } on Exception {
      // Offline or a broken manifest: no update is offered this time.
    } finally {
      client.close(force: true);
    }
  }

  /// `downloads/android-tv.json` next to the website's privacy page.
  @visibleForTesting
  static Uri? manifestUri(AppInformation info) {
    final base = Uri.tryParse(info.privacyUrl);
    if (base == null ||
        base.scheme != 'https' ||
        base.host.isEmpty ||
        base.userInfo.isNotEmpty) {
      return null;
    }
    return base.resolve('downloads/android-tv.json');
  }

  /// True once per new TV build while it is newer than the TV's app.
  Future<bool> shouldPrompt() async {
    final latest = _latest;
    if (!updateAvailable || latest == null) return false;
    try {
      final prompted = await _channel.invokeMethod<int>(
        'getTvAppUpdatePrompted',
      );
      return (prompted ?? 0) != latest.versionCode;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  Future<void> markPrompted() async {
    final latest = _latest;
    if (latest == null) return;
    try {
      await _channel.invokeMethod<void>(
        'setTvAppUpdatePrompted',
        latest.versionCode,
      );
    } on PlatformException {
      // The window may show once more; nothing else depends on it.
    }
  }

  /// Starts updating the TV app at [host]; poll [installStatus].
  Future<bool> startInstall(String host, {int port = 5555}) async {
    final latest = _latest;
    if (latest == null) return false;
    final started = await _channel.invokeMethod<bool>('startTvAppInstall', {
      'host': host,
      'port': port,
      'apks': [for (final apk in latest.apks) apk.toMap()],
    });
    return started ?? false;
  }

  Future<Map<String, Object?>> installStatus() async {
    final status = await _channel.invokeMapMethod<String, Object?>(
      'getTvAppInstallStatus',
    );
    return status ?? const {'step': 'idle', 'running': false};
  }

  Future<void> cancelInstall() =>
      _channel.invokeMethod<void>('cancelTvAppInstall');

  /// "TV’yi ağda bul" before the TV app is installed: the phone's Wi-Fi
  /// networks (/24) are scanned for devices with the network debugging port
  /// open. Only a TCP connection is made, so nothing appears on the TV.
  /// [progress] gets 0..1.
  static Future<List<String>> findDebuggableTvs({
    int port = 5555,
    void Function(double progress)? progress,
  }) async {
    final own = <String>{};
    final prefixes = <String>{};
    try {
      for (final interface in await NetworkInterface.list(
        type: InternetAddressType.IPv4,
      )) {
        for (final address in interface.addresses) {
          final parts = address.address.split('.');
          if (parts.length != 4 || !_isPrivate(parts)) continue;
          own.add(address.address);
          prefixes.add('${parts[0]}.${parts[1]}.${parts[2]}');
        }
      }
    } on Exception {
      return const [];
    }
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
        progress?.call(hosts.isEmpty ? 1 : done / hosts.length);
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

  static bool _isPrivate(List<String> parts) {
    final first = int.tryParse(parts[0]) ?? 0;
    final second = int.tryParse(parts[1]) ?? 0;
    return first == 10 ||
        (first == 192 && second == 168) ||
        (first == 172 && second >= 16 && second <= 31);
  }
}
