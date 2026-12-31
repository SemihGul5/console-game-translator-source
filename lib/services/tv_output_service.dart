import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';

import '../models/subtitle_settings.dart';
import 'app_suspension.dart';
import 'lg_app_keeper.dart';
import 'lg_tv_install.dart';
import 'lg_webos_client.dart';
import 'samsung_app_keeper.dart';
import 'samsung_paired_tv.dart';
import 'samsung_remote.dart';
import 'samsung_tv_install.dart';
import 'samsung_tv_session.dart';
import 'tv_link_log.dart';
import 'tv_subtitle_client.dart';
import 'game_fonts.dart';
import 'usage_statistics.dart';

export 'tv_subtitle_client.dart'
    show TvLinkProblem, TvSubtitleConnectionState;

/// [lg]: lines as TV notifications, nothing to install. [lgApp]: our own LG TV
/// app (Beta), which draws like the Samsung one. Add new kinds at the end: the
/// setup guide saves the first three by position.
enum TvOutputKind {
  android,
  lg,
  samsung,
  lgApp;

  /// The kinds the user chooses between; [lgApp] is a choice within LG.
  static const brands = [android, lg, samsung];

  TvOutputKind get brand => this == lgApp ? lg : this;
}

/// Routes subtitle output without changing the proven Android TV protocol.
class TvOutputService {
  TvOutputService._() {
    _android.connectionStateChanges.listen((_) => _emit());
    samsung.changes.listen((_) => _emit());
    lgApp.changes.listen((_) {
      if (_activateLgAppWhenReady && lgApp.isConnected) {
        _activateLgAppWhenReady = false;
        unawaited(activateLgApp().catchError((Object _) {}));
      }
      _emit();
    });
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
        case TvOutputKind.lgApp:
          if (lgApp.isRunning) await lgApp.reviveIfSilent();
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
  late final samsung = SamsungTvSession(
    onHidden: _samsungHidden,
    onStranger: (host) => unawaited(_followSamsung(host)),
  );
  late final lgApp = SamsungTvSession.lg(onReceiverLog: _lgAppLogged);

  /// The TV our LG app was last opened on.
  String? _lgAppHost;
  bool _openingLgApp = false;

  /// Switching modes: the TV app takes over once the TV shows the game in it.
  bool _activateLgAppWhenReady = false;

  /// The phone's address and code the LG app was last opened with.
  ({String address, String code})? lgAppPairing;

  /// The LG app is open and connected, but the user still has to confirm the
  /// HDMI input on the TV before a mode switch is complete.
  bool get lgAppAwaitsTv => _activateLgAppWhenReady && lgApp.hasReceiver;

  /// LG notifications can be used again without a new permission on the TV.
  bool get hasLgNotifications => _lg?.host != null && _lg?.clientKey != null;

  /// The chosen TV can be connected again without setting it up.
  bool get hasSavedPairing =>
      sessionToken != null ||
      (kind == TvOutputKind.lgApp && _lgAppHost != null) ||
      (kind == TvOutputKind.samsung && _samsungTv != null);

  /// The Samsung TV that is set up, and what this phone knows about it.
  SamsungPairedTv? _samsungTv;
  bool _openingSamsung = false;
  SamsungAppKeeper? _samsungKeeper;
  String? get samsungHost => _samsungTv?.host;
  bool get samsungOpening => _openingSamsung;

  /// The TV shows a question that only the user can answer there.
  bool get samsungAsksOnTv => _samsungAsksOnTv;
  bool _samsungAsksOnTv = false;

  /// The TV jumps from our app to the console by itself (Anynet+).
  bool get samsungJumpsAway => _samsungJumpsAway;
  bool _samsungJumpsAway = false;

  /// Our app on the TV is older than the one in this phone app.
  bool get samsungAppOutdated =>
      samsung.hasReceiver &&
      !_atLeast(samsung.receiverVersion, samsungAppVersion);

  /// The version in assets/tv/samsung-receiver.zip (a test compares them).
  static const samsungAppVersion = '1.2.0';

  static bool _atLeast(String? version, String wanted) {
    if (version == null) return false;
    final has = version.split('.').map(int.parse).toList();
    final needs = wanted.split('.').map(int.parse).toList();
    for (var i = 0; i < needs.length; i++) {
      final part = i < has.length ? has[i] : 0;
      if (part != needs[i]) return part > needs[i];
    }
    return true;
  }

  void _lgAppLogged(String line) {
    final host = _lgAppHost;
    if (host != null && line.startsWith('tv webOS')) {
      LgTvInstall.rememberScreen(host, line);
    }
  }

  /// The session of the TV app that is in use, for what the connected app
  /// can draw; null for Android TV and LG notifications.
  SamsungTvSession? get appSession => switch (kind) {
    TvOutputKind.samsung => samsung,
    TvOutputKind.lgApp => lgApp,
    TvOutputKind.android || TvOutputKind.lg => null,
  };

  LgWebOsClient? _lg;
  StreamSubscription<void>? _lgSubscription;
  final _states = StreamController<TvSubtitleConnectionState>.broadcast();
  TvOutputKind kind = TvOutputKind.android;
  SubtitleSettings? _latestSettings;

  String get name => switch (kind) {
    TvOutputKind.android => 'Android TV',
    TvOutputKind.lg => 'LG webOS',
    TvOutputKind.samsung => 'Samsung Tizen',
    TvOutputKind.lgApp => 'LG webOS',
  };
  bool get isConnected => switch (kind) {
    TvOutputKind.android => _android.isConnected,
    TvOutputKind.lg => _lg?.isConnected ?? false,
    TvOutputKind.samsung => samsung.isConnected,
    TvOutputKind.lgApp => lgApp.isConnected,
  };
  bool get isConnecting => switch (kind) {
    TvOutputKind.android => _android.isConnecting,
    TvOutputKind.lg => _lg?.isConnecting ?? false,
    TvOutputKind.samsung => _openingSamsung,
    TvOutputKind.lgApp => _openingLgApp,
  };
  /// Why the paired Android TV stays unconnected, for the home screen's hint.
  TvLinkProblem? get problem =>
      kind == TvOutputKind.android ? _android.problem : null;
  String? get address => switch (kind) {
    TvOutputKind.android => _android.address,
    TvOutputKind.lg => _lg?.host,
    TvOutputKind.samsung => _samsungTv?.host ?? samsung.endpoints.firstOrNull,
    TvOutputKind.lgApp => lgApp.endpoints.firstOrNull ?? _lgAppHost,
  };
  String? get sessionToken => switch (kind) {
    TvOutputKind.android => _android.sessionToken,
    TvOutputKind.lg => _lg?.clientKey,
    TvOutputKind.samsung || TvOutputKind.lgApp => null,
  };
  String? get certificateFingerprint => switch (kind) {
    TvOutputKind.android => _android.certificateFingerprint,
    TvOutputKind.lg => _lg?.certificateFingerprint,
    TvOutputKind.samsung || TvOutputKind.lgApp => null,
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

  void _emit() {
    if (isConnected) UsageStatistics.instance.tvConnected(kind.name);
    _syncKeeper();
    _syncSamsungKeeper();
    _states.add(
      isConnected
          ? TvSubtitleConnectionState.connected
          : isConnecting
          ? TvSubtitleConnectionState.connecting
          : TvSubtitleConnectionState.disconnected,
    );
  }

  /// The TV's permission to bring our LG app back, with its own key: the
  /// notifications' permission does not cover it.
  LgWebOsClient? _control;
  LgAppKeeper? _keeper;
  bool _translating = false;

  /// Only while a game is translated is the LG TV kept in our app.
  set translating(bool value) {
    if (_translating == value) return;
    _translating = value;
    _syncKeeper();
    _syncSamsungKeeper();
  }

  bool hasLgControl(String host) =>
      _control?.clientKey != null && _control?.host == host;

  void _syncKeeper() {
    final control = _control;
    final wanted =
        _translating &&
        kind == TvOutputKind.lgApp &&
        lgApp.isRunning &&
        control?.clientKey != null;
    if (wanted == (_keeper != null)) return;
    if (!wanted) {
      _keeper?.stop();
      _keeper = null;
      unawaited(control?.disconnect());
      return;
    }
    _keeper = LgAppKeeper(
      control!,
      shownPort: () => lgApp.shownInput,
      left: () => lgApp.receiverLeft,
      log: (line) => TvLinkLog.add('lg-app', line),
    )..start();
  }

  void _useControl(LgWebOsClient client) {
    client.launchParams = () => {
      'address': _lgAppAddress(client.host!),
      'session': lgApp.resumeToken,
    };
    client.onMoved = () => unawaited(_saveAgain());
    _control = client;
  }

  /// Asks on the TV once, right after the user accepted the app in its setup.
  /// Without it everything works, only the PS button leaves the app.
  Future<void> _askLgControl(String host) async {
    if (hasLgControl(host)) return;
    final client = newKeeperClient();
    for (final encrypted in const [true, false]) {
      try {
        await client.connect(host, encrypted: encrypted);
        break;
      } catch (error) {
        await client.disconnect();
        if (error is LgPairingError) return;
      }
    }
    if (client.clientKey == null || !client.isConnected) return;
    await client.disconnect();
    _keeper?.stop();
    _keeper = null;
    _useControl(client);
    await _saveAgain();
    _syncKeeper();
  }

  @visibleForTesting
  LgWebOsClient Function() newKeeperClient = LgWebOsClient.keeper;

  /// The saved pairing with what has changed since.
  Future<void> _saveAgain() async {
    final lg = _lg;
    try {
      if (kind == TvOutputKind.lgApp) await _saveLgApp();
      if (kind == TvOutputKind.lg && lg != null) await _saveLg(lg);
    } catch (_) {
      // The live connection stays; the TV is only asked again another time.
    }
  }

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
    await lgApp.stop();
    kind = TvOutputKind.android;
    await _save(null);
    _emit();
  }

  Future<void> activateLg(LgWebOsClient client) async {
    await _saveLg(client);
    await _android.disconnect();
    await samsung.stop();
    await lgApp.stop();
    await _lgSubscription?.cancel();
    await _lg?.disconnect();
    _lg = client;
    client.onMoved = () => _lgMoved(client);
    kind = TvOutputKind.lg;
    _lgSubscription = client.changes.listen((_) => _emit());
    _emit();
  }

  // --- Samsung ---

  /// The session the Samsung app connects to, with a fresh pairing code. The TV
  /// used until now stays in use until [activateSamsung].
  Future<void> startSamsung() async {
    if (samsung.isRunning) {
      samsung.openPairing();
    } else {
      await samsung.start();
    }
    _emit();
  }

  /// The setup closed without a new TV: the one set up before stays.
  Future<void> cancelSamsungSetup() async {
    _cancelSamsungOpening();
    if (kind != TvOutputKind.samsung || _samsungTv == null) {
      await samsung.stop();
      samsung.tvHost = null;
    } else {
      samsung.closePairing();
      final host = _samsungTv!.host;
      if (samsung.tvHost != host) await _listenForSamsung(host);
    }
    _emit();
  }

  @visibleForTesting
  SamsungRemote Function(SamsungPairedTv tv) newSamsungRemote = (tv) =>
      SamsungRemote(tv.host, token: tv.token, fingerprint: tv.fingerprint);
  @visibleForTesting
  Duration samsungTick = const Duration(milliseconds: 400);

  /// Lets the TV that is set up connect whenever its app is open.
  Future<void> _listenForSamsung(String host) async {
    try {
      await samsung.start(pairing: false);
      samsung.tvHost = host;
    } catch (_) {
      // No Wi-Fi now: tried again when the app returns or the TV is opened.
    }
  }

  /// What is known about the TV at [host]: the one that is set up, or one
  /// that is being set up now.
  SamsungPairedTv _samsungAt(String host) {
    final paired = _samsungTv;
    if (paired != null && paired.host == host) return paired;
    final found = _samsungFound;
    if (found != null && found.host == host) return found;
    return _samsungFound = SamsungPairedTv(host);
  }

  int _samsungAttempt = 0;
  SamsungRemote? _samsungRemote;
  void _cancelSamsungOpening() {
    _samsungAttempt++;
    _samsungRemote?.cancel();
  }

  /// Opens our app on the TV at [host] and waits for it to connect. Null when
  /// it did, otherwise an error for [SamsungTvInstall.openErrorText]. First the
  /// developer connection, which asks nothing on the TV; then the remote
  /// control's, which asks once. [asked]: the user wants it now. [mayAsk]: the
  /// TV may show that question.
  Future<String?> openSamsungApp(
    String host, {
    bool asked = true,
    bool? mayAsk,
  }) async {
    if (_openingSamsung) return 'busy';
    _openingSamsung = true;
    final attempt = ++_samsungAttempt;
    if (asked) {
      _samsungKeeper?.reset();
      _samsungJumpsAway = false;
    }
    _emit();
    try {
      if (!samsung.isRunning) {
        try {
          await samsung.start(pairing: asked);
        } catch (_) {
          return 'no_session';
        }
      }
      samsung.tvHost = host;
      final ask = mayAsk ?? asked;
      if (asked) {
        _samsungAt(host)
          ..waits = 0
          ..refused = false;
      }
      var error = await _openSamsungOn(_samsungAt(host), ask);
      if (error == 'tv_not_found') {
        // The router may have given the TV another address since.
        final moved = await _findMovedSamsung(host);
        if (attempt != _samsungAttempt) return 'cancelled';
        if (moved != null) {
          samsung.tvHost = moved;
          error = await _openSamsungOn(_samsungAt(moved), ask);
        }
      }
      // The TV that is set up stays the one that may connect.
      if (error != null &&
          kind == TvOutputKind.samsung &&
          _samsungTv != null &&
          !samsung.hasReceiver) {
        samsung.tvHost = _samsungTv!.host;
      }
      return error;
    } finally {
      _openingSamsung = _samsungAsksOnTv = false;
      _emit();
    }
  }

  Future<String?> _openSamsungOn(SamsungPairedTv tv, bool mayAsk) async {
    final attempt = _samsungAttempt;
    samsung.receiverLeft = false;
    // Also when the user has closed the app on the TV again meanwhile.
    bool cancelled() =>
        attempt != _samsungAttempt ||
        !samsung.isRunning ||
        samsung.receiverLeft;
    // True when the app has connected after at most [ticks].
    Future<bool> connects(int ticks) async {
      for (var i = 0; i < ticks && !samsung.hasReceiver && !cancelled(); i++) {
        await Future<void>.delayed(samsungTick);
      }
      return samsung.hasReceiver;
    }

    if (samsung.hasReceiver) return null;
    if (cancelled()) return 'cancelled';
    var sdb = await SamsungTvInstall.open(tv.host);
    if (sdb == SamsungSdbOpen.resumed) {
      // Running already: it looks for the phone when it comes to the front,
      // which takes up to 13 seconds on a whole network.
      if (await connects(40)) return _samsungOpened(tv, sdb);
      if (cancelled()) return 'cancelled';
      TvLinkLog.add(
        'samsung-tv',
        'TV uygulaması açıktı ama bağlanmadı, kapatılıp açılıyor',
      );
      sdb = await SamsungTvInstall.open(tv.host, restart: true);
    }
    if (sdb == SamsungSdbOpen.launched || sdb == SamsungSdbOpen.resumed) {
      if (await connects(60)) return _samsungOpened(tv, sdb);
      return cancelled() ? 'cancelled' : 'no_answer';
    }
    if (cancelled()) return 'cancelled';
    // Asked before the remote connection: it says whether the TV is there.
    final info = await SamsungTvInstall.info(tv.host);
    if (samsung.hasReceiver) return _samsungOpened(tv, sdb);
    if (cancelled()) return 'cancelled';
    if (info == null || info.isTv(tv.id, tv.mac) == false) {
      return SamsungTvInstall.refusal(tv.host, null, samsung.addresses) ==
              SamsungTvRefusal.otherNetwork
          ? 'other_network'
          : 'tv_not_found';
    }
    final step = SamsungRemoteRule.step(
      connected: samsung.hasReceiver,
      asked: mayAsk,
      sdb: sdb,
      sdbKnown: tv.sdb,
      waits: tv.waits,
    );
    if (step == SamsungRemoteStep.wait) {
      tv.waits++;
      return 'unreachable';
    }
    final phone = _samsungAddress(tv.host);
    final code = samsung.pairingCode;
    final remote = _samsungRemote = newSamsungRemote(tv);
    TvLinkLog.add(
      'samsung-tv',
      'geliştirici bağlantısı ${sdb.name}, kumanda bağlantısı deneniyor'
          '${remote.token == null ? ', izin yok' : ''}',
    );
    final result = await remote.open(
      {'address': phone, 'code': ?code},
      mayAsk: mayAsk,
      knownInstalled: tv.installed,
      connected: () => samsung.hasReceiver,
      onAsk: () {
        _samsungAsksOnTv = remote.token == null;
        _emit();
      },
    );
    _samsungAsksOnTv = false;
    TvLinkLog.add('samsung-tv', 'kumanda bağlantısı: ${result.name}');
    tv
      ..token = remote.token
      ..fingerprint = remote.fingerprint;
    _samsungRemote = null;
    if (samsung.hasReceiver) return _samsungOpened(tv, sdb);
    if (cancelled()) return 'cancelled';
    switch (result) {
      case SamsungRemoteResult.sent || SamsungRemoteResult.alreadyConnected:
        // Only once without the TV's list saying that the app is there.
        tv.installed = false;
        await _saveSamsungAgain(tv);
        if (await connects(60)) return _samsungOpened(tv, sdb);
        return cancelled() ? 'cancelled' : 'no_answer';
      case SamsungRemoteResult.denied:
        tv.refused = true;
        return 'denied';
      case SamsungRemoteResult.notInstalled:
        return 'not_installed';
      case SamsungRemoteResult.notAsked || SamsungRemoteResult.unreachable:
        return 'unreachable';
    }
  }

  Future<String?> _samsungOpened(SamsungPairedTv tv, SamsungSdbOpen sdb) async {
    tv
      ..installed = true
      ..waits = 0;
    if (sdb == SamsungSdbOpen.launched || sdb == SamsungSdbOpen.resumed) {
      tv.sdb = true;
    }
    await _saveSamsungAgain(tv);
    return null;
  }

  /// What was learned about a TV that is not activated yet.
  SamsungPairedTv? _samsungFound;

  /// This phone's address in the network of the TV at [host].
  String _samsungAddress(String host) {
    String network(String address) =>
        address.substring(0, address.lastIndexOf('.'));
    final own = samsung.addresses.firstWhere(
      (address) => network(address) == network(host),
      orElse: () => samsung.addresses.first,
    );
    return '$own:${samsung.port}';
  }

  /// The set-up TV at its new address: the same id, or the only Samsung TV on
  /// the network when the TVs do not say who they are.
  Future<String?> _findMovedSamsung(String host) async {
    final tv = _samsungTv;
    if (tv == null || tv.host != host) return null;
    final List<SamsungTvInfo> found;
    try {
      found = await SamsungTvInstall.findTvs();
    } on Exception {
      return null;
    }
    final others = found.where((info) => info.host != host).toList();
    final same = others.where((info) => info.isTv(tv.id, tv.mac) == true);
    final moved =
        same.firstOrNull ??
        (others.length == 1 && others.single.isTv(tv.id, tv.mac) == null
            ? others.single
            : null);
    if (moved == null) return null;
    await _samsungMoved(moved.host);
    return moved.host;
  }

  Future<void> _samsungMoved(String host) async {
    final tv = _samsungTv;
    if (tv == null) return;
    TvLinkLog.add('samsung-tv', 'TV ağda yeni adresinde bulundu');
    tv.host = host;
    samsung.tvHost = host;
    await _saveSamsungAgain(tv);
  }

  bool _following = false;
  final _followed = <String, DateTime>{};

  /// A Samsung app asks for this phone from an unknown address while the TV
  /// that is set up is away: it may be that TV with a new address.
  Future<void> _followSamsung(String host) async {
    final tv = _samsungTv;
    final last = _followed[host];
    if (kind != TvOutputKind.samsung ||
        tv == null ||
        _following ||
        _openingSamsung ||
        samsung.hasReceiver ||
        (last != null &&
            DateTime.now().difference(last) < const Duration(minutes: 1))) {
      return;
    }
    _following = true;
    _followed[host] = DateTime.now();
    try {
      if (await isSamsungTvMovedTo(tv, host)) await _samsungMoved(host);
    } on Exception {
      // Asked again in a minute.
    } finally {
      _following = false;
    }
  }

  /// The user has seen the sample on the TV: subtitles go there from now on,
  /// and this TV connects without a code.
  Future<void> activateSamsung() async {
    final host = samsung.tvHost;
    if (!samsung.isConnected || host == null) throw StateError('Not ready');
    final found = _samsungFound;
    final tv = found?.host == host ? found! : _samsungAt(host);
    tv.installed = true;
    await _saveSamsung(tv);
    _samsungTv = tv;
    _samsungFound = null;
    samsung.closePairing();
    await _android.disconnect();
    await _lg?.disconnect();
    await lgApp.stop();
    kind = TvOutputKind.samsung;
    final settings = _latestSettings;
    if (settings != null) samsung.updateSettings(settings);
    _emit();
    unawaited(_learnSamsungIdentity(tv));
  }

  Future<void> _learnSamsungIdentity(SamsungPairedTv tv) async {
    final info = await SamsungTvInstall.info(tv.host);
    if (info == null || !identical(tv, _samsungTv)) return;
    if (info.id == tv.id && info.mac == tv.mac) return;
    tv
      ..id = info.id
      ..mac = info.mac;
    await _saveSamsungAgain(tv);
  }

  void _syncSamsungKeeper() {
    final wanted =
        _translating &&
        kind == TvOutputKind.samsung &&
        _samsungTv != null &&
        samsung.isRunning;
    if (samsung.isConnected) {
      _samsungTv?.waits = 0;
      // The user came back and the TV stayed: the hint has done its work.
      if (_samsungKeeper?.sourceSwitch.isLooping != true) {
        _samsungJumpsAway = false;
      }
    }
    if (wanted == (_samsungKeeper?.isRunning ?? false)) return;
    if (!wanted) {
      _samsungKeeper?.stop();
      return;
    }
    (_samsungKeeper ??= SamsungAppKeeper(
        connected: () => samsung.hasReceiver,
        busy: () => _openingSamsung,
        left: () => samsung.receiverLeft,
        open: ({required asking}) => openSamsungApp(
          _samsungTv!.host,
          asked: false,
          mayAsk: asking && !_samsungTv!.refused,
        ),
        log: (line) => TvLinkLog.add('samsung-tv', line),
      ))
      ..reset()
      ..start();
  }

  void _samsungHidden(int open) {
    final keeper = _samsungKeeper;
    if (keeper == null || !keeper.isRunning) return;
    if (keeper.hidden(open)) {
      _samsungJumpsAway = true;
      _emit();
    }
  }

  Future<void> _saveSamsung(SamsungPairedTv tv) => _save(tv.toJson());

  Future<void> _saveSamsungAgain(SamsungPairedTv tv) async {
    if (kind != TvOutputKind.samsung || !identical(tv, _samsungTv)) return;
    try {
      await _saveSamsung(tv);
    } catch (_) {
      // The live connection stays.
    }
  }

  /// A fresh session and code for our LG app, and the launch parameters that
  /// make the app on [host] connect by itself. The TV used until now stays in
  /// use until [activateLgApp].
  Future<({String address, String code})> startLgApp(
    String host, {
    @visibleForTesting InternetAddress? bindAddress,
    @visibleForTesting List<String>? localAddresses,
  }) async {
    _activateLgAppWhenReady = false;
    await lgApp.start(bindAddress: bindAddress, localAddresses: localAddresses);
    _lgAppHost = host;
    return (address: _lgAppAddress(host), code: lgApp.pairingCode!);
  }

  /// This phone's address in the network of the TV at [host].
  String _lgAppAddress(String host) {
    String network(String address) =>
        address.substring(0, address.lastIndexOf('.'));
    final own = lgApp.addresses.firstWhere(
      (address) => network(address) == network(host),
      orElse: () => lgApp.addresses.first,
    );
    return '$own:${lgApp.port}';
  }

  /// Opens our app on the TV and waits a little for it to connect. Null when
  /// the TV did its part, otherwise an error for [LgTvInstall.errorText].
  /// [lgApp] says whether the app has connected and shows the game.
  Future<String?> openLgApp(String host) async {
    if (_openingLgApp) return 'busy';
    _openingLgApp = true;
    _emit();
    try {
      final error = await _openLgAppOn(host);
      if (error != 'tv_not_found' && error != 'unreachable') return error;
      // The router may have given the TV another address since.
      final found = await LgTvInstall.findTvs();
      if (!lgApp.isRunning) return 'cancelled';
      if (found.length != 1 || found.single == host) return error;
      return await _openLgAppOn(found.single);
    } finally {
      _openingLgApp = false;
      _emit();
    }
  }

  Future<String?> _openLgAppOn(String host) async {
    lgAppPairing = null;
    final ({String address, String code}) pairing;
    try {
      pairing = await startLgApp(host);
    } catch (_) {
      return 'no_session';
    }
    lgAppPairing = pairing;
    _emit();
    try {
      if (!await LgTvInstall.start(
        host,
        address: pairing.address,
        code: pairing.code,
      )) {
        return 'busy';
      }
      const tick = Duration(milliseconds: 400);
      var status = await LgTvInstall.status();
      while (status['running'] == true) {
        await Future<void>.delayed(tick);
        if (!lgApp.isRunning) return 'cancelled';
        status = await LgTvInstall.status();
      }
      if (status['step'] == 'failed') {
        return status['error']?.toString() ?? 'install_failed';
      }
      for (var i = 0; i < 40 && !lgApp.hasReceiver; i++) {
        await Future<void>.delayed(tick);
        if (!lgApp.isRunning) return 'cancelled';
      }
      return null;
    } catch (_) {
      return 'install_failed';
    }
  }

  /// One tap to our LG app on a TV that has it. The TV in use stays until the
  /// app shows the game; an input confirmed before needs nothing on the TV.
  Future<String?> useLgApp(String host) async {
    var error = await openLgApp(host);
    if (error == null && !lgApp.hasReceiver) error = 'no_answer';
    if (error != null) {
      if (error != 'busy') await lgApp.stop();
      return error;
    }
    if (!lgApp.isConnected) {
      _activateLgAppWhenReady = true;
      _emit();
      return null;
    }
    try {
      await activateLgApp();
      return null;
    } catch (_) {
      await lgApp.stop();
      return 'install_failed';
    }
  }

  /// The user stays with notifications while the opened LG app still waits for
  /// its HDMI input.
  Future<void> keepLgNotifications() async {
    if (kind == TvOutputKind.lgApp || !lgAppAwaitsTv) return;
    _activateLgAppWhenReady = false;
    await lgApp.stop();
    _emit();
  }

  /// One tap back to LG notifications with the permission the TV gave before.
  Future<void> useLgNotifications() async {
    final client = _lg;
    if (client == null || !hasLgNotifications) throw StateError('Not paired');
    await _saveLg(client);
    _activateLgAppWhenReady = false;
    await lgApp.stop();
    kind = TvOutputKind.lg;
    _emit();
    // A TV that is off is tried again by the client itself.
    unawaited(client.retry().catchError((Object _) {}));
  }

  /// The user has seen the sample on the TV: subtitles go there from now on.
  /// [askControl]: the TV then asks for the permission of [_askLgControl].
  Future<void> activateLgApp({bool askControl = false}) async {
    if (!lgApp.isConnected) throw StateError('Not ready');
    // The mode and its TV are kept, and the notifications' permission with
    // them; the code and the token last for this session only.
    await _saveLgApp();
    await _android.disconnect();
    await _lg?.disconnect();
    await samsung.stop();
    kind = TvOutputKind.lgApp;
    final settings = _latestSettings;
    if (settings != null) lgApp.updateSettings(settings);
    _emit();
    final host = _lgAppHost;
    if (askControl && host != null) unawaited(_askLgControl(host));
  }

  Future<bool> restoreSmartPairing() async {
    // Multiple home routes share one output instance during translation.
    if (kind != TvOutputKind.android &&
        (isConnected ||
            isConnecting ||
            samsung.isRunning ||
            lgApp.isRunning)) {
      return true;
    }
    try {
      final raw = await _storage.invokeMethod<String>('getSmartTvPairing');
      if (raw == null) return false;
      final record = jsonDecode(raw);
      if (record is! Map) return false;
      if (record['kind'] == 'samsung') {
        final tv = SamsungPairedTv.fromJson(record);
        if (tv != null) {
          // Nothing opens on the TV by itself; its app connects when the user
          // opens it there or here.
          kind = TvOutputKind.samsung;
          _samsungTv = tv;
          await _listenForSamsung(tv.host);
          _emit();
          return true;
        }
        // Older builds saved the chosen brand before a receiver had even paired.
        kind = TvOutputKind.android;
        await _save(null);
        _emit();
        return false;
      }
      if (LgTvInstall.supported && _keeper == null) {
        final control = _savedClient(record['control'], newKeeperClient());
        if (control != null) _useControl(control);
      }
      if (record['kind'] == 'lgApp') {
        final host = record['host'];
        if (!LgTvInstall.supported || host is! String) return false;
        // Nothing opens on the TV by itself: the home page offers it.
        kind = TvOutputKind.lgApp;
        _lgAppHost = host;
        final client = _savedClient(record['notifications'], LgWebOsClient());
        if (client != null) {
          client.onMoved = () => _lgMoved(client);
          await _lgSubscription?.cancel();
          _lg = client;
          _lgSubscription = client.changes.listen((_) => _emit());
        }
        _emit();
        return true;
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

  Future<void> _saveLg(LgWebOsClient client) =>
      _save({..._lgRecord(client), ..._controlRecord()});

  Future<void> _saveLgApp() => _save({
    'kind': 'lgApp',
    'host': _lgAppHost,
    if (hasLgNotifications) 'notifications': _lgRecord(_lg!),
    ..._controlRecord(),
  });

  Map<String, Object?> _controlRecord() => {
    if (_control?.clientKey != null) 'control': _lgRecord(_control!),
  };

  /// A saved TV permission, not connected; null if the record is not whole.
  static LgWebOsClient? _savedClient(Object? saved, LgWebOsClient client) {
    if (saved is! Map ||
        saved['host'] is! String ||
        saved['key'] is! String ||
        saved['secure'] is! bool) {
      return null;
    }
    return client
      ..host = saved['host'] as String
      ..clientKey = saved['key'] as String
      ..secure = saved['secure'] as bool
      ..certificateFingerprint = saved['fingerprint'] as String?;
  }

  Map<String, Object?> _lgRecord(LgWebOsClient client) => {
    'kind': 'lg',
    'host': client.host,
    'key': client.clientKey,
    'secure': client.secure,
    'fingerprint': client.certificateFingerprint,
  };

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
        _samsungKeeper?.stop();
        _samsungKeeper = null;
        _samsungTv = _samsungFound = null;
        _samsungJumpsAway = false;
        _cancelSamsungOpening();
        await samsung.stop();
        samsung.tvHost = null;
      case TvOutputKind.lgApp:
        await lgApp.stop();
        _activateLgAppWhenReady = false;
        _lgAppHost = null;
        _keeper?.stop();
        _keeper = null;
        await _control?.disconnect();
        _control = null;
        _lg?.clientKey = null;
        _lg?.certificateFingerprint = null;
        _lg?.host = null;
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
        _cancelSamsungOpening();
        await samsung.stop();
        final tv = _samsungTv;
        if (tv != null) await _listenForSamsung(tv.host);
      case TvOutputKind.lgApp:
        await lgApp.stop();
    }
    _emit();
  }

  Future<void> retrySavedPairing() async {
    if (kind == TvOutputKind.android) await _android.retrySavedPairing();
    if (kind == TvOutputKind.lg) await _lg?.retry();
    if (kind == TvOutputKind.samsung) {
      final tv = _samsungTv;
      if (tv != null && !samsung.isRunning && !_openingSamsung) {
        await _listenForSamsung(tv.host);
        _emit();
      } else if (!samsung.hasReceiver) {
        await samsung.readAddresses().catchError((Object _) {});
      }
    }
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
      case TvOutputKind.lgApp:
        lgApp.updateSubtitles(texts, settings, covers: covers, rich: rich);
    }
  }

  /// Translations drawn over the English subtitle lines. The Android TV
  /// receiver and the Samsung and LG apps that say they draw them get the same
  /// covers; LG notifications keep the fixed subtitle area.
  void updateCovers(
    List<Map<String, Object>> covers,
    SubtitleSettings settings,
  ) {
    _latestSettings = settings;
    if (kind == TvOutputKind.android) _android.updateCovers(covers, settings);
    appSession?.updateCovers(covers, settings);
  }

  void updateSettings(SubtitleSettings settings) {
    _latestSettings = settings;
    if (kind == TvOutputKind.android) _android.updateSettings(settings);
    appSession?.updateSettings(settings);
  }
}
