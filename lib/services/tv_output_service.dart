import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';

import '../models/subtitle_settings.dart';
import 'app_suspension.dart';
import 'lg_webos_client.dart';
import 'samsung_tv_session.dart';
import 'tv_subtitle_client.dart';
import 'game_fonts.dart';

export 'tv_subtitle_client.dart'
    show TvLinkProblem, TvSubtitleConnectionState;

enum TvOutputKind { android, lg, samsung }

/// Routes subtitle output without changing the proven Android TV protocol.
class TvOutputService {
  TvOutputService._() {
    _android.connectionStateChanges.listen((_) => _emit());
    samsung.changes.listen((_) => _emit());
    GameFonts.active.addListener(() {
      final settings = _latestSettings;
      if (settings != null) updateSettings(settings);
    });
    // Android keeps the TV connection in its foreground service; iPhone
    // checks it on every return from the background.
    if (defaultTargetPlatform == TargetPlatform.iOS) {
      _lifecycle = AppLifecycleListener(onStateChange: _lifecycleChanged);
    }
  }
  // Registered with the binding for the app's lifetime.
  // ignore: unused_field
  AppLifecycleListener? _lifecycle;
  final _suspension = AppSuspensionClock();
  Timer? _backgroundTicker;

  void _lifecycleChanged(AppLifecycleState state) {
    if (state == AppLifecycleState.paused && !_suspension.away) {
      _suspension.left();
      _backgroundTicker?.cancel();
      _backgroundTicker = Timer.periodic(
        const Duration(seconds: 1),
        (_) => _suspension.tick(),
      );
    } else if (state == AppLifecycleState.resumed) {
      _backgroundTicker?.cancel();
      _backgroundTicker = null;
      if (!_suspension.away) return;
      unawaited(afterBackground(suspended: _suspension.returned()));
    }
  }

  /// Back from the background on iPhone. After a suspension the Android TV
  /// and LG sockets are dead although they may look open: they reconnect now
  /// with the saved session instead of after the next 15 s ping. Samsung's
  /// receiver connects to this phone, whose listener iOS may have closed: it
  /// is checked after every trip and reopened on the same port if silent.
  @visibleForTesting
  Future<void> afterBackground({required bool suspended}) async {
    try {
      switch (kind) {
        case TvOutputKind.android:
          if (suspended) await _android.reconnectAfterSuspension();
        case TvOutputKind.lg:
          if (suspended) await _lg?.reconnectAfterSuspension();
        case TvOutputKind.samsung:
          if (samsung.isRunning) await samsung.reviveIfSilent();
      }
    } catch (_) {
      // The clients' own retries and the home screen's retry still run.
    }
    _emit();
  }

  static final instance = TvOutputService._();
  static const _storage = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );
  final _android = TvSubtitleClient.instance;
  final samsung = SamsungTvSession();
  LgWebOsClient? _lg;
  StreamSubscription<void>? _lgSubscription;
  final _states = StreamController<TvSubtitleConnectionState>.broadcast();
  TvOutputKind kind = TvOutputKind.android;
  SubtitleSettings? _latestSettings;

  String get name => switch (kind) {
    TvOutputKind.android => 'Android TV',
    TvOutputKind.lg => 'LG webOS',
    TvOutputKind.samsung => 'Samsung Tizen',
  };
  bool get isConnected => switch (kind) {
    TvOutputKind.android => _android.isConnected,
    TvOutputKind.lg => _lg?.isConnected ?? false,
    TvOutputKind.samsung => samsung.isConnected,
  };
  bool get isConnecting => switch (kind) {
    TvOutputKind.android => _android.isConnecting,
    TvOutputKind.lg => _lg?.isConnecting ?? false,
    TvOutputKind.samsung => false,
  };
  /// Why the paired Android TV stays unconnected, for the home screen's hint.
  TvLinkProblem? get problem =>
      kind == TvOutputKind.android ? _android.problem : null;
  String? get address => switch (kind) {
    TvOutputKind.android => _android.address,
    TvOutputKind.lg => _lg?.host,
    TvOutputKind.samsung => samsung.endpoints.firstOrNull,
  };
  String? get sessionToken => switch (kind) {
    TvOutputKind.android => _android.sessionToken,
    TvOutputKind.lg => _lg?.clientKey,
    TvOutputKind.samsung => null,
  };
  String? get certificateFingerprint => switch (kind) {
    TvOutputKind.android => _android.certificateFingerprint,
    TvOutputKind.lg => _lg?.certificateFingerprint,
    TvOutputKind.samsung => null,
  };
  bool get usesSecureTransport => kind == TvOutputKind.android
      ? _android.usesSecureTransport
      : kind == TvOutputKind.lg && (_lg?.secure ?? false);

  /// The Android TV app's version code (null: not paired, another TV kind,
  /// or a TV app before 1.0.8 that did not report it).
  int? get androidTvAppVersionCode =>
      kind == TvOutputKind.android ? _android.tvAppVersionCode : null;
  String? get androidTvAppVersionName =>
      kind == TvOutputKind.android ? _android.tvAppVersionName : null;

  /// The paired Android TV's address, for updating its app over the network.
  String? get androidTvHost =>
      kind == TvOutputKind.android ? _android.host : null;
  double? get tvDisplayHeightDp =>
      kind == TvOutputKind.android ? _android.tvDisplayHeightDp : 540;
  Stream<TvSubtitleConnectionState> get connectionStateChanges =>
      _states.stream;

  void _emit() => _states.add(
    isConnected
        ? TvSubtitleConnectionState.connected
        : isConnecting
        ? TvSubtitleConnectionState.connecting
        : TvSubtitleConnectionState.disconnected,
  );

  Future<List<String>> discoverReceivers() => _android.discoverReceivers();
  Future<void> restorePairing(
    String address,
    String token, {
    String? certificateFingerprint,
  }) async {
    kind = TvOutputKind.android;
    await _android.restorePairing(
      address,
      token,
      certificateFingerprint: certificateFingerprint,
    );
  }

  Future<void> connect(
    String address,
    String code, {
    Future<bool> Function(String)? verifyCertificate,
  }) async {
    await _android.connect(address, code, verifyCertificate: verifyCertificate);
    await _lg?.disconnect();
    await samsung.stop();
    kind = TvOutputKind.android;
    await _save(null);
    _emit();
  }

  Future<void> activateLg(LgWebOsClient client) async {
    await _saveLg(client);
    await _android.disconnect();
    await samsung.stop();
    await _lgSubscription?.cancel();
    await _lg?.disconnect();
    _lg = client;
    client.onMoved = () => _lgMoved(client);
    kind = TvOutputKind.lg;
    _lgSubscription = client.changes.listen((_) => _emit());
    _emit();
  }

  Future<void> startSamsung() async {
    await samsung.start();
    try {
      // Samsung credentials are session-only; opening setup is not a saved pairing.
      await _save(null);
    } catch (_) {
      await samsung.stop();
      rethrow;
    }
    await _android.disconnect();
    await _lg?.disconnect();
    kind = TvOutputKind.samsung;
    _emit();
  }

  Future<bool> restoreSmartPairing() async {
    // Multiple home routes share one output instance during translation.
    if (kind != TvOutputKind.android &&
        (isConnected || isConnecting || samsung.isRunning)) {
      return true;
    }
    try {
      final raw = await _storage.invokeMethod<String>('getSmartTvPairing');
      if (raw == null) return false;
      final record = jsonDecode(raw);
      if (record is! Map) return false;
      if (record['kind'] == 'samsung') {
        // Older builds saved the chosen brand before a receiver had even paired.
        // There are no persistent Samsung credentials to restore.
        kind = TvOutputKind.android;
        await _save(null);
        _emit();
        return false;
      }
      if (record['kind'] != 'lg' ||
          record['host'] is! String ||
          record['key'] is! String ||
          record['secure'] is! bool ||
          (record['secure'] == true && record['fingerprint'] is! String)) {
        return false;
      }
      kind = TvOutputKind.lg;
      final client = LgWebOsClient();
      _lg = client;
      client.onMoved = () => _lgMoved(client);
      _lgSubscription = client.changes.listen((_) => _emit());
      unawaited(
        client
            .connect(
              record['host'] as String,
              savedKey: record['key'] as String,
              encrypted: record['secure'] as bool,
              fingerprint: record['fingerprint'] as String?,
            )
            .catchError((Object _) {}),
      );
      _emit();
      return true;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    } on FormatException {
      return false;
    }
  }

  Future<void> _saveLg(LgWebOsClient client) => _save({
    'kind': 'lg',
    'host': client.host,
    'key': client.clientKey,
    'secure': client.secure,
    'fingerprint': client.certificateFingerprint,
  });

  /// The TV was found at a new address: the next start uses it at once.
  void _lgMoved(LgWebOsClient client) {
    if (kind != TvOutputKind.lg || !identical(_lg, client)) return;
    // The live connection stays even if the new address cannot be saved.
    unawaited(_saveLg(client).catchError((Object _) {}));
  }

  Future<void> _save(Map<String, Object?>? value) async {
    try {
      await _storage.invokeMethod<void>(
        'saveSmartTvPairing',
        value == null ? null : jsonEncode(value),
      );
    } on MissingPluginException {
      /* Desktop preview. */
    }
  }

  Future<void> disconnect() async {
    switch (kind) {
      case TvOutputKind.android:
        await _android.disconnect();
      case TvOutputKind.lg:
        await _lg?.disconnect();
        _lg?.clientKey = null;
        _lg?.certificateFingerprint = null;
        _lg?.host = null;
      case TvOutputKind.samsung:
        await samsung.stop();
    }
    await _save(null);
    _emit();
  }

  Future<void> cancelConnectionAttempt() async {
    switch (kind) {
      case TvOutputKind.android:
        await _android.cancelConnectionAttempt();
      case TvOutputKind.lg:
        await _lg?.disconnect();
      case TvOutputKind.samsung:
        await samsung.stop();
    }
    _emit();
  }

  Future<void> retrySavedPairing() async {
    if (kind == TvOutputKind.android) await _android.retrySavedPairing();
    if (kind == TvOutputKind.lg) await _lg?.retry();
  }

  void updateSubtitle(String text, SubtitleSettings settings) =>
      updateSubtitles([text], settings, covers: const []);
  /// The paired TV plays the dubbing voice and draws the glass box (Android TV
  /// app 1.0.10). LG and Samsung do not yet.
  bool get dubbingOnTv =>
      kind == TvOutputKind.android && isConnected && _android.supportsDubbing;

  /// The TV reports when each line starts and ends (Android TV app 1.0.10).
  bool get dubbingEventsOnTv => dubbingOnTv && _android.reportsDubbing;

  /// The TV plays raw dubbing sound (Android TV app 1.0.10).
  bool get dubbingPcmOnTv => dubbingEventsOnTv && _android.playsRawDubbing;

  /// Dublaj from the TV ([TvSubtitleClient.sendVoice]).
  void sendVoice(
    String action, {
    int? id,
    Uint8List? data,
    double? rate,
    double? volume,
    String? format,
    int? sampleRate,
    int? channels,
  }) {
    if (kind == TvOutputKind.android) {
      _android.sendVoice(
        action,
        id: id,
        data: data,
        rate: rate,
        volume: volume,
        format: format,
        sampleRate: sampleRate,
        channels: channels,
      );
    }
  }

  void updateSubtitles(
    List<String> texts,
    SubtitleSettings settings, {
    List<Map<String, Object>>? covers,
    List<Map<String, Object>>? rich,
    List<int> glassAreas = const [],
  }) {
    _latestSettings = settings;
    switch (kind) {
      case TvOutputKind.android:
        _android.updateSubtitles(
          texts,
          settings,
          covers: covers,
          rich: rich,
          glassAreas: glassAreas,
        );
      case TvOutputKind.lg:
        _lg?.updateSubtitles(texts);
      case TvOutputKind.samsung:
        samsung.updateSubtitles(texts, settings, covers: covers, rich: rich);
    }
  }

  /// Translations drawn over the English subtitle lines. The Android TV
  /// receiver and Samsung receivers that say they draw them get the same
  /// covers; LG keeps the fixed subtitle area.
  void updateCovers(
    List<Map<String, Object>> covers,
    SubtitleSettings settings,
  ) {
    _latestSettings = settings;
    if (kind == TvOutputKind.android) _android.updateCovers(covers, settings);
    if (kind == TvOutputKind.samsung) samsung.updateCovers(covers, settings);
  }

  void updateSettings(SubtitleSettings settings) {
    _latestSettings = settings;
    if (kind == TvOutputKind.android) _android.updateSettings(settings);
    if (kind == TvOutputKind.samsung) samsung.updateSettings(settings);
  }
}
