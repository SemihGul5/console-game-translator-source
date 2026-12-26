import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter/foundation.dart';

import '../models/subtitle_settings.dart';
import 'game_fonts.dart';
import 'lan_discovery.dart';
import 'lan_scan.dart';
import 'lan_tv_address.dart';
import 'subtitle_presentation.dart';
import 'tv_link_log.dart';
import 'tv_secure_transport.dart';

enum TvSubtitleConnectionState { disconnected, connecting, connected }

/// Why a paired TV stays unconnected, as far as the phone can tell.
enum TvLinkProblem {
  /// The TV answers, but its app is not running.
  appNotRunning,

  /// Nothing answers: the TV is off or on another network.
  unreachable,

  /// The TV no longer knows this phone; only pairing again helps.
  pairingLost,
}

/// The TV refused the saved session or the code.
class TvPairingRejected extends WebSocketException {
  const TvPairingRejected()
    : super('TV eşleştirme kodunu kabul etmedi.');
}

/// Mobile-side LAN client for the TV receiver. It only sends translated text
/// and presentation settings, never PSN credentials or video frames.
class TvSubtitleClient {
  static const int discoveryPort = 43821;

  /// The ports of the TV app (TvReceiverService.kt).
  static const int receiverPort = 43822;
  static const int secureReceiverPort = 43823;

  /// The waits before each new try. A drop is tried again at once, as most are
  /// over in a moment; a TV that stays away is asked every 10 s, and after
  /// [_patientAttempts] tries every 30 s.
  static const _reconnectDelays = [
    Duration(milliseconds: 250),
    Duration(seconds: 1),
    Duration(seconds: 2),
    Duration(seconds: 3),
    Duration(seconds: 5),
    Duration(seconds: 8),
    Duration(seconds: 10),
  ];
  static const _patientAttempts = 40;

  @visibleForTesting
  static Duration reconnectDelay(int attempt) => attempt > _patientAttempts
      ? const Duration(seconds: 30)
      : _reconnectDelays[(attempt - 1).clamp(0, _reconnectDelays.length - 1)];

  /// A connection that ends sooner does not start the waits over, so a TV that
  /// takes the phone and drops it at once is not asked in a tight loop.
  static const _steadyLink = Duration(seconds: 10);

  /// Failed tries in a row before the user is told what may be wrong.
  static const _problemAttempts = 3;

  /// How long a TV that is on may refuse the phone before its app counts as
  /// closed: a TV just switched on starts the app itself, some 20 s later.
  @visibleForTesting
  Duration appStartGrace = const Duration(seconds: 45);
  DateTime? _refusedSince;

  /// Android: how often every address is tried when the TV does not answer the
  /// broadcast (some routers do not pass it on). Rarely, as it loads the Wi-Fi.
  static const _androidScanInterval = Duration(minutes: 5);
  static const MethodChannel _pairingChannel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );
  TvSubtitleClient._();
  @visibleForTesting
  factory TvSubtitleClient.forTesting() => TvSubtitleClient._();

  static final TvSubtitleClient instance = TvSubtitleClient._();

  WebSocket? _socket;
  StreamSubscription<dynamic>? _subscription;
  Completer<void>? _pairCompleter;
  String? _address;
  String? _code;
  String? _sessionToken;
  String? _certificateFingerprint;
  String _subtitle = '';
  List<String> _subtitles = const [];
  Map<String, Object> _presentation = const {};
  List<Map<String, Object>> _covers = const [];
  List<Map<String, Object>> _rich = const [];

  /// Areas whose line is spoken (Dublaj): the TV draws them as an empty glass
  /// box. Only for TV apps that can ([supportsDubbing]).
  List<int> _glassAreas = const [];
  bool _coverMode = false;
  double? _tvDisplayHeightDp;
  int? _tvAppVersionCode;
  String? _tvAppVersionName;
  bool _manuallyDisconnected = false;
  bool _hasPaired = false;
  bool _socketPaired = false;
  bool _reconnectExhausted = false;
  bool _restoreCancelled = false;
  int _reconnectGeneration = 0;
  Timer? _reconnectTimer;
  int _reconnectAttempts = 0;
  bool _connecting = false;
  DateTime? _linkedAt;
  int _attemptsBeforeLink = 0;
  bool _pairingLost = false;
  TvLinkProblem? _lastFailure;
  TvLinkProblem? _lastReportedProblem;

  /// What keeps the paired TV away; null while connected and during the first
  /// tries, which a short drop needs too.
  TvLinkProblem? get problem => isConnected
      ? null
      : _pairingLost
      ? TvLinkProblem.pairingLost
      : isConnecting && _reconnectAttempts >= _problemAttempts
      ? _lastFailure
      : null;

  /// The last look for the TV on the network; null: look at the next failure.
  DateTime? _lastScan;

  /// The addresses with a port open ([LanScan.openHosts]).
  @visibleForTesting
  Duration portSearchTime = const Duration(seconds: 6);
  @visibleForTesting
  Future<List<String>> Function(int port) scanPort = LanScan.openHosts;
  final StreamController<bool> _statusController =
      StreamController<bool>.broadcast();
  final StreamController<TvSubtitleConnectionState> _connectionStateController =
      StreamController<TvSubtitleConnectionState>.broadcast();
  TvSubtitleConnectionState? _lastReportedConnectionState;
  bool? _lastReportedConnected;

  bool get isConnected => _socketPaired && _socket != null;
  bool get isConnecting => _connecting || _reconnectTimer != null;
  TvSubtitleConnectionState get connectionState => isConnected
      ? TvSubtitleConnectionState.connected
      : isConnecting
      ? TvSubtitleConnectionState.connecting
      : TvSubtitleConnectionState.disconnected;
  String? get address => _address;
  String? get sessionToken => _sessionToken;
  String? get certificateFingerprint => _certificateFingerprint;
  bool get usesSecureTransport => _address?.startsWith('wss://') == true;
  double? get tvDisplayHeightDp => _tvDisplayHeightDp;

  /// The TV app's version code, as the TV reported it when it paired. Null
  /// until then, and for TV apps before 1.0.8, which did not report it.
  int? get tvAppVersionCode => _tvAppVersionCode;

  /// The TV app plays the dubbing voice and draws the glass box (1.0.10).
  bool get supportsDubbing =>
      (_tvAppVersionCode ?? 0) >= dubbingMinTvVersion.code;

  /// The TV app reports when each dubbing line starts and ends (1.0.10).
  bool get reportsDubbing =>
      (_tvAppVersionCode ?? 0) >= dubbingEventsMinTvVersion.code;

  /// The TV app plays raw dubbing sound (1.0.10).
  bool get playsRawDubbing =>
      (_tvAppVersionCode ?? 0) >= dubbingPcmMinTvVersion.code;
  String? get tvAppVersionName => _tvAppVersionName;

  /// The TV's IP address or host name, without scheme or port.
  String? get host {
    final address = _address;
    return address == null ? null : _parseAddress(address)?.host;
  }

  Stream<bool> get statusChanges => _statusController.stream;
  Stream<TvSubtitleConnectionState> get connectionStateChanges =>
      _connectionStateController.stream;

  Future<void> restorePairing(
    String address,
    String sessionToken, {
    String? certificateFingerprint,
  }) async {
    if (_restoreCancelled) return;
    final endpoint = _parseAddress(address);
    if (endpoint == null ||
        !RegExp(r'^[A-Za-z0-9_-]{40,64}$').hasMatch(sessionToken) ||
        (endpoint.secure &&
            !TvSecureTransport.isFingerprint(certificateFingerprint)) ||
        (!endpoint.secure && certificateFingerprint != null)) {
      return;
    }
    final normalizedAddress = endpoint.address;
    if (_address == normalizedAddress &&
        _sessionToken == sessionToken &&
        _certificateFingerprint == certificateFingerprint &&
        !_manuallyDisconnected &&
        (isConnected || isConnecting || _reconnectExhausted)) {
      return;
    }
    _address = normalizedAddress;
    _sessionToken = sessionToken;
    _certificateFingerprint = endpoint.secure ? certificateFingerprint : null;
    _code = null;
    _hasPaired = true;
    _manuallyDisconnected = false;
    _reconnectAttempts = 0;
    _reconnectExhausted = false;
    _restoreCancelled = false;
    _pairingLost = false;
    _lastScan = null;
    _reconnectGeneration++;
    await _attemptReconnect();
  }

  Future<void> retrySavedPairing() async {
    final address = _address;
    final sessionToken = _sessionToken;
    if (address == null || sessionToken == null || isConnected || _connecting) {
      return;
    }
    // A foregrounded app should retry now instead of waiting for the next
    // backoff timer scheduled while it was in the background.
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _reconnectAttempts = 0;
    _reconnectExhausted = false;
    _restoreCancelled = false;
    _pairingLost = false;
    _manuallyDisconnected = false;
    _lastScan = null;
    _reconnectGeneration++;
    await _attemptReconnect();
  }

  /// iOS suspended the app (screen locked, or left without the Picture in
  /// Picture window). The socket may still look open while it is dead, and
  /// the 15 s ping would notice only later: drop it and resume the saved
  /// session now. Not used on Android, whose foreground service keeps the
  /// connection alive.
  Future<void> reconnectAfterSuspension() async {
    final socket = _socket;
    if (socket == null || !_socketPaired) return;
    await _subscription?.cancel();
    _subscription = null;
    _onSocketEnded(socket);
    unawaited(
      socket
          .close(WebSocketStatus.goingAway, 'Reconnecting')
          .catchError((Object _) {}),
    );
    await retrySavedPairing();
  }

  /// Finds TV receivers on the local Wi-Fi without sending the pairing code.
  Future<List<String>> discoverReceivers({
    Duration timeout = const Duration(seconds: 4),
    bool preferSecure = true,
  }) async {
    if (!LanDiscovery.broadcastAvailable) {
      return _findReceiversByPort(preferSecure: preferSecure);
    }
    final socket = await RawDatagramSocket.bind(
      InternetAddress.anyIPv4,
      0,
      reuseAddress: true,
    );
    socket.broadcastEnabled = true;
    final found = <String>{};
    Object? sendError;
    final subscription = socket.listen((event) {
      if (event != RawSocketEvent.read) return;
      Datagram? datagram;
      while ((datagram = socket.receive()) != null) {
        try {
          final response = jsonDecode(utf8.decode(datagram!.data));
          if (response is! Map || response['type'] != 'gametranslate_tv') {
            continue;
          }
          final securePort = response['securePort'];
          final secure =
              preferSecure &&
              securePort is int &&
              securePort > 0 &&
              securePort <= 65535;
          final port = secure ? securePort : response['port'];
          final host = datagram.address.address;
          if (port is int && port > 0 && port <= 65535) {
            found.add('${secure ? 'wss://' : ''}$host:$port');
          }
        } on FormatException {
          // Ignore unrelated packets on the local network.
        }
      }
    }, onError: (Object error) {
      // dart:io reports a failed send (e.g. no Wi-Fi, errno 1) on the socket
      // stream, not from send(); without this it would be unhandled.
      sendError ??= error;
    });
    final probe = utf8.encode(jsonEncode({'type': 'gametranslate_discover'}));
    final broadcast = InternetAddress('255.255.255.255');
    final started = DateTime.now();
    try {
      while (DateTime.now().difference(started) < timeout) {
        socket.send(probe, broadcast, discoveryPort);
        await Future<void>.delayed(const Duration(milliseconds: 500));
        if (sendError != null) break;
      }
      final error = sendError;
      if (found.isEmpty && error != null) throw error;
      return found.toList()..sort();
    } finally {
      await subscription.cancel();
      socket.close();
    }
  }

  /// The TV shows `wss://192.168.1.25:43823`; the IP address alone is enough.
  /// The encrypted port is meant then, never the plain one.
  static String completeAddress(String value) {
    final text = value.trim();
    final match = RegExp(r'^(?:wss://)?([0-9.]+)(?::(\d+))?$').firstMatch(text);
    final port = match?[2];
    if (match == null ||
        !LanTvAddress.isPrivateIpv4(match[1]!) ||
        (port != null && port != '$secureReceiverPort')) {
      return text;
    }
    return 'wss://${match[1]}:$secureReceiverPort';
  }

  Future<void> connect(
    String address,
    String code, {
    Future<bool> Function(String verificationCode)? verifyCertificate,
  }) async {
    final endpoint = _parseAddress(completeAddress(address));
    final cleanCode = code.trim();
    if (endpoint == null || !RegExp(r'^\d{6}$').hasMatch(cleanCode)) {
      throw const FormatException('TV adresi veya 6 haneli kod geçersiz.');
    }
    final generation = ++_reconnectGeneration;
    final oldSocket = _socket;
    _socket = null;
    _hasPaired = false;
    _socketPaired = false;
    _emitConnectionState();
    await _subscription?.cancel();
    _subscription = null;
    await _close(oldSocket, 'Re-pairing');
    _manuallyDisconnected = false;
    _pairingLost = false;
    _hasPaired = false;
    _socketPaired = false;
    _sessionToken = null;
    _certificateFingerprint = null;
    _reconnectExhausted = false;
    _restoreCancelled = false;
    _tvDisplayHeightDp = null;
    _tvAppVersionCode = null;
    _tvAppVersionName = null;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _address = endpoint.address;
    _code = cleanCode;
    _reconnectAttempts = 0;
    _connecting = true;
    _emitConnectionState();
    try {
      if (endpoint.secure) {
        if (verifyCertificate == null) {
          throw const HandshakeException('TV kimliği ekrandan doğrulanmalı.');
        }
        final fingerprint = await TvSecureTransport.inspect(
          endpoint.host,
          endpoint.port,
        );
        if (generation != _reconnectGeneration ||
            _restoreCancelled ||
            _manuallyDisconnected) {
          throw const HandshakeException('TV bağlantı denemesi iptal edildi.');
        }
        final verified = await verifyCertificate(
          TvSecureTransport.verificationCode(fingerprint),
        );
        if (!verified ||
            generation != _reconnectGeneration ||
            _restoreCancelled ||
            _manuallyDisconnected) {
          throw const HandshakeException('TV kimliği doğrulanmadı.');
        }
        _certificateFingerprint = fingerprint;
      }
      await _openSocket(endpoint, generation: generation);
      if (generation != _reconnectGeneration || _restoreCancelled) {
        throw const WebSocketException('TV bağlantı denemesi iptal edildi.');
      }
      final token = _sessionToken;
      if (token != null) {
        try {
          await _pairingChannel.invokeMethod<void>('saveTvPairing', {
            'address': _address,
            'sessionToken': token,
            'certificateFingerprint': _certificateFingerprint,
          });
        } on PlatformException {
          // The pairing caller also persists credentials after connect succeeds.
        }
      }
    } finally {
      _connecting = false;
      _emitConnectionState();
    }
  }

  Future<void> disconnect() async {
    _reconnectGeneration++;
    _manuallyDisconnected = true;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _code = null;
    _sessionToken = null;
    _certificateFingerprint = null;
    _hasPaired = false;
    _pairingLost = false;
    _tvDisplayHeightDp = null;
    _tvAppVersionCode = null;
    _tvAppVersionName = null;
    _address = null;
    _reconnectAttempts = 0;
    final socket = _socket;
    _socket = null;
    _socketPaired = false;
    _connecting = false;
    _emitConnectionState();
    await _subscription?.cancel();
    _subscription = null;
    await _close(socket, 'User disconnected');
  }

  static Future<void> _close(WebSocket? socket, String reason) =>
      TvLinkLog.close(socket, WebSocketStatus.goingAway, reason);

  Future<void> cancelConnectionAttempt() async {
    _reconnectGeneration++;
    _reconnectExhausted = true;
    _restoreCancelled = true;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _connecting = false;
    final pairCompleter = _pairCompleter;
    if (pairCompleter != null && !pairCompleter.isCompleted) {
      pairCompleter.complete();
    }
    _pairCompleter = null;
    final socket = _socket;
    _socket = null;
    _socketPaired = false;
    await _subscription?.cancel();
    _subscription = null;
    await _close(socket, 'Connection cancelled');
    _emitConnectionState();
  }

  void updateSubtitle(String text, SubtitleSettings settings) {
    updateSubtitles(<String>[text], settings, covers: const [], rich: const []);
  }

  void updateSubtitles(
    List<String> texts,
    SubtitleSettings settings, {
    List<Map<String, Object>>? covers,
    List<Map<String, Object>>? rich,
    List<int> glassAreas = const [],
  }) {
    _subtitles = List<String>.of(texts);
    _glassAreas = supportsDubbing ? List.unmodifiable(glassAreas) : const [];
    _subtitle = _subtitles.where((text) => text.isNotEmpty).join('\n');
    if (covers != null) _covers = List.unmodifiable(covers);
    if (rich != null) _rich = List.unmodifiable(rich);
    _presentation = _presentationFrom(settings);
    _send(_subtitleMessage());
  }

  /// Sends the translations that sit over the English subtitle lines.
  void updateCovers(
    List<Map<String, Object>> covers,
    SubtitleSettings settings,
  ) {
    _covers = List.unmodifiable(covers);
    _presentation = _presentationFrom(settings);
    _send(_subtitleMessage());
  }

  void updateSettings(SubtitleSettings settings) {
    _presentation = _presentationFrom(settings);
    _send(<String, Object>{
      'type': 'presentation',
      'text': _subtitle,
      'texts': _subtitles,
      'presentation': _presentation,
      if (_coverMode) 'covers': _coversForTv,
      if (_hasRich) 'rich': _rich,
    });
  }

  // `covers` is only added while the cover mode is on, so the message stays
  // byte-for-byte the same as before for everyone using the fixed area.
  Map<String, Object> _subtitleMessage() => <String, Object>{
    'type': _subtitle.isEmpty && _covers.isEmpty ? 'clear' : 'subtitle',
    'text': _subtitle,
    'texts': _subtitles,
    'presentation': _presentation,
    if (_coverMode) 'covers': _coversForTv,
    // Translations with button icons, per area; only sent when there are any,
    // so other messages stay exactly as before. Older receivers ignore it.
    if (_hasRich) 'rich': _rich,
    if (_glassAreas.isNotEmpty) 'glassAreas': _glassAreas,
  };

  /// Dublaj from the TV: [action] "play" (a recording, its [id], Ogg/Opus
  /// [data], [rate]), "rate" (the playing one's new speed) or "stop". Only to a
  /// TV app that plays it.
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
    if (!supportsDubbing) return;
    _send(<String, Object>{
      'type': 'voice',
      'action': action,
      'id': ?id,
      if (data != null) 'data': base64Encode(data),
      'rate': ?rate,
      'volume': ?volume,
      'format': ?format,
      'sampleRate': ?sampleRate,
      'channels': ?channels,
    });
  }

  bool get _hasRich => _rich.any((entry) => entry.isNotEmpty);

  /// The covers this TV app can draw. TV apps before 1.0.9 would draw a GTA 6
  /// phone note ("Yeni mesajlar") as a bubble, so they get the chat without it.
  List<Map<String, Object>> get _coversForTv {
    final code = _tvAppVersionCode;
    final notes = code != null && code >= gtaPhoneNotesMinTvVersion.code;
    return [
      for (final cover in _covers)
        // A spoken line's empty glass box only goes to a TV app that draws it.
        if ((notes || cover['area'] != gtaPhoneNoteArea) &&
            (supportsDubbing || cover['glass'] != true))
          cover,
    ];
  }

  Future<void> _openSocket(_Endpoint endpoint, {int? generation}) async {
    // A saved TLS identity must never be sent to a plaintext discovery result.
    if (endpoint.secure != (_certificateFingerprint != null)) {
      throw const HandshakeException('TV bağlantı güvenliği değişti.');
    }
    final completer = Completer<void>();
    _pairCompleter = completer;
    WebSocket? openedSocket;
    final httpClient = endpoint.secure
        ? TvSecureTransport.pinnedClient(_certificateFingerprint!)
        : null;
    try {
      final socket = await WebSocket.connect(
        Uri(
          scheme: endpoint.secure ? 'wss' : 'ws',
          host: endpoint.host,
          port: endpoint.port,
          path: '/subtitles',
        ).toString(),
        customClient: httpClient,
      ).timeout(const Duration(seconds: 8));
      openedSocket = socket;
      if (generation != null && generation != _reconnectGeneration) {
        throw const WebSocketException('TV bağlantı denemesi iptal edildi.');
      }
      _socket = socket;
      socket.pingInterval = const Duration(seconds: 15);
      final sessionToken = _sessionToken;
      socket.add(
        jsonEncode(
          sessionToken == null
              ? {'type': 'pair', 'code': _code}
              : {'type': 'resume', 'sessionToken': sessionToken},
        ),
      );
      _subscription = socket.listen(
        _handleMessage,
        onDone: () => _onSocketEnded(socket),
        onError: (_) => _onSocketEnded(socket),
        cancelOnError: true,
      );
      await completer.future.timeout(const Duration(seconds: 12));
    } catch (_) {
      if (openedSocket != null && identical(_socket, openedSocket)) {
        _socket = null;
        await _subscription?.cancel();
        _subscription = null;
      }
      await _close(openedSocket, 'Pairing failed');
      if (identical(_pairCompleter, completer)) {
        _pairCompleter = null;
      }
      rethrow;
    } finally {
      // Upgraded WebSockets own their socket independently of this client.
      httpClient?.close(force: openedSocket == null);
    }
  }

  void _handleMessage(dynamic message) {
    try {
      final value = jsonDecode(message.toString());
      if (value is Map && value['type'] == 'voiceEvent') {
        // A dubbing line really started or ended on the TV: the native player
        // paces the next one by it.
        final id = value['id'];
        final event = value['event'];
        if (id is int && (event == 'started' || event == 'ended')) {
          unawaited(
            _pairingChannel
                .invokeMethod<void>('voiceRemoteEvent', {
                  'event': event,
                  'id': id,
                })
                .catchError((Object _) {}),
          );
        }
        return;
      }
      if (value is Map && value['type'] == 'paired') {
        final sessionToken = value['sessionToken'];
        if (sessionToken is String && sessionToken.length >= 40) {
          _sessionToken = sessionToken;
          _code = null;
        }
        _hasPaired = true;
        _socketPaired = true;
        _linkedAt = DateTime.now();
        _attemptsBeforeLink = _reconnectAttempts;
        _reconnectAttempts = 0;
        _lastFailure = null;
        _refusedSince = null;
        _pairingLost = false;
        _reconnectExhausted = false;
        _restoreCancelled = false;
        _reconnectTimer?.cancel();
        _reconnectTimer = null;
        final displayHeight = value['displayHeightDp'];
        if (displayHeight is num &&
            displayHeight.isFinite &&
            displayHeight > 0) {
          _tvDisplayHeightDp = displayHeight.toDouble();
        }
        final versionCode = value['appVersionCode'];
        _tvAppVersionCode = versionCode is num && versionCode > 0
            ? versionCode.toInt()
            : null;
        final versionName = value['appVersionName'];
        _tvAppVersionName = versionName is String && versionName.isNotEmpty
            ? versionName
            : null;
        TvLinkLog.add(
          _logName,
          'bağlandı, TV uygulaması ${_tvAppVersionName ?? 'eski'}'
          '${_attemptsBeforeLink == 0 ? '' : ', $_attemptsBeforeLink deneme sonra'}'
          '${_tvAppLife(value)}',
        );
        _emitConnectionState();
        _pairCompleter?.complete();
        _pairCompleter = null;
        _send(_subtitleMessage());
      } else if (value is Map && value['type'] == 'pairRejected') {
        _pairCompleter?.completeError(const TvPairingRejected());
        _pairCompleter = null;
      }
    } catch (_) {
      // Ignore malformed receiver messages.
    }
  }

  void _onSocketEnded(WebSocket socket) {
    if (!identical(_socket, socket)) return;
    final wasPaired = _socketPaired;
    _socket = null;
    _socketPaired = false;
    final pairCompleter = _pairCompleter;
    if (pairCompleter != null && !pairCompleter.isCompleted) {
      pairCompleter.completeError(
        const WebSocketException(
          'TV bağlantısı eşleştirme tamamlanmadan kapandı.',
        ),
      );
      _pairCompleter = null;
    }
    _emitConnectionState();
    if (!_manuallyDisconnected && _hasPaired && _sessionToken != null) {
      if (wasPaired) {
        _lastScan = null;
        final open = DateTime.now().difference(_linkedAt ?? DateTime.now());
        TvLinkLog.add(
          _logName,
          'koptu, ${open.inSeconds} sn açıktı, ${TvLinkLog.ending(socket)}',
        );
        _reconnectAttempts = open >= _steadyLink ? 0 : _attemptsBeforeLink;
        _reconnectExhausted = false;
        _restoreCancelled = false;
      }
      _scheduleReconnect();
    }
  }

  void _scheduleReconnect() {
    if (_reconnectTimer != null ||
        _manuallyDisconnected ||
        !_hasPaired ||
        _sessionToken == null ||
        _reconnectExhausted ||
        _restoreCancelled) {
      return;
    }
    _reconnectAttempts++;
    _reconnectTimer = Timer(reconnectDelay(_reconnectAttempts), () async {
      _reconnectTimer = null;
      await _attemptReconnect();
    });
    _emitConnectionState();
  }

  Future<void> _attemptReconnect() async {
    if (_manuallyDisconnected ||
        !_hasPaired ||
        _sessionToken == null ||
        _reconnectExhausted ||
        _restoreCancelled ||
        isConnected ||
        _connecting) {
      return;
    }
    final generation = _reconnectGeneration;
    _connecting = true;
    _emitConnectionState();
    try {
      final savedAddress = _address;
      if (savedAddress != null &&
          await _tryReconnectAddress(savedAddress, generation)) {
        return;
      }
      if (generation != _reconnectGeneration ||
          _reconnectExhausted ||
          _restoreCancelled ||
          _manuallyDisconnected) {
        return;
      }

      final candidates = <String>{};
      try {
        candidates.addAll(
          LanDiscovery.broadcastAvailable
              ? await discoverReceivers(
                  timeout: const Duration(seconds: 2),
                  preferSecure: _certificateFingerprint != null,
                )
              : await _scanForReceivers(savedAddress),
        );
      } catch (_) {
        // The saved endpoint can still work when UDP discovery is unavailable.
      }
      if (candidates.isEmpty &&
          LanDiscovery.broadcastAvailable &&
          _reconnectAttempts >= _problemAttempts) {
        candidates.addAll(
          await _scanForReceivers(savedAddress, every: _androidScanInterval),
        );
      }
      if (generation != _reconnectGeneration ||
          _reconnectExhausted ||
          _restoreCancelled ||
          _manuallyDisconnected) {
        return;
      }
      for (final address in candidates) {
        if (address == savedAddress) continue;
        if (generation != _reconnectGeneration ||
            _manuallyDisconnected ||
            _reconnectExhausted ||
            _restoreCancelled ||
            !_hasPaired ||
            _sessionToken == null) {
          return;
        }
        if (await _tryReconnectAddress(address, generation)) return;
      }

      if (generation == _reconnectGeneration &&
          !_manuallyDisconnected &&
          !_restoreCancelled &&
          _hasPaired &&
          _sessionToken != null) {
        _scheduleReconnect();
      }
    } finally {
      _connecting = false;
      _emitConnectionState();
    }
  }

  /// The same on iPhone, where the broadcast is not allowed: the devices with
  /// the TV app's ports open. iOS asks the user for the local network
  /// permission at the first try, and only a later one gets through.
  Future<List<String>> _findReceiversByPort({required bool preferSecure}) async {
    final started = DateTime.now();
    while (true) {
      var [secure, plain] = await Future.wait([
        preferSecure
            ? scanPort(secureReceiverPort)
            : Future.value(const <String>[]),
        scanPort(receiverPort),
      ]);
      // The permission may have come between the two: a TV is offered without
      // encryption only when its encrypted port really does not answer.
      if (preferSecure && plain.any((host) => !secure.contains(host))) {
        secure = {...secure, ...await scanPort(secureReceiverPort)}.toList();
      }
      final found = {
        for (final host in secure) 'wss://$host:$secureReceiverPort',
        for (final host in plain)
          if (!secure.contains(host)) '$host:$receiverPort',
      };
      if (found.isNotEmpty ||
          DateTime.now().difference(started) >= portSearchTime) {
        return found.toList()..sort();
      }
      await Future<void>.delayed(const Duration(milliseconds: 500));
    }
  }

  /// Where the broadcast is not allowed (iPhone) or the router does not pass it
  /// on: the TV may have a new address, so every device listening on the saved
  /// port is a candidate. The TV's certificate and session token tell whether it
  /// is the paired one.
  Future<List<String>> _scanForReceivers(
    String? savedAddress, {
    Duration every = LanScan.retryInterval,
  }) async {
    final saved = savedAddress == null ? null : _parseAddress(savedAddress);
    final last = _lastScan;
    if (saved == null ||
        (last != null &&
            DateTime.now().difference(last) < every)) {
      return const [];
    }
    _lastScan = DateTime.now();
    return [
      for (final host in await scanPort(saved.port))
        _Endpoint(host, saved.port, secure: saved.secure).address,
    ];
  }

  Future<bool> _tryReconnectAddress(String address, int generation) async {
    if (_manuallyDisconnected ||
        _reconnectExhausted ||
        _restoreCancelled ||
        generation != _reconnectGeneration ||
        !_hasPaired ||
        _sessionToken == null) {
      return false;
    }
    final endpoint = _parseAddress(address);
    if (endpoint == null) return false;
    try {
      await _openSocket(endpoint, generation: generation);
      if (generation != _reconnectGeneration ||
          _reconnectExhausted ||
          _restoreCancelled ||
          _manuallyDisconnected) {
        final socket = _socket;
        _socket = null;
        _socketPaired = false;
        await _subscription?.cancel();
        _subscription = null;
        await _close(socket, 'Connection cancelled');
        return false;
      }
      if (!isConnected) return false;
      _address = endpoint.address;
      try {
        await _pairingChannel.invokeMethod<void>('saveTvPairing', {
          'address': _address,
          'sessionToken': _sessionToken,
          'certificateFingerprint': _certificateFingerprint,
        });
      } on PlatformException {
        // Keep the live connection even if its refreshed endpoint cannot be saved.
      }
      return true;
    } catch (error) {
      if (generation != _reconnectGeneration) return false;
      _logFailure(error);
      // The pinned certificate says it is the paired TV: its answer is final.
      // Without one the address can belong to another TV.
      if (error is TvPairingRejected && endpoint.secure) {
        _pairingLost = true;
        _reconnectExhausted = true;
        // The TV closes right after its answer, which has already set a new try.
        _reconnectTimer?.cancel();
        _reconnectTimer = null;
      }
      if (endpoint.address == _address) {
        if (TvLinkLog.isRefused(error)) {
          final since = _refusedSince ??= DateTime.now();
          _lastFailure = DateTime.now().difference(since) >= appStartGrace
              ? TvLinkProblem.appNotRunning
              : null;
        } else {
          _refusedSince = null;
          _lastFailure = TvLinkProblem.unreachable;
        }
      }
      return false;
    }
  }

  /// How long the TV app has been running and why it last ended (TV app 1.0.13;
  /// the number is Android's ApplicationExitInfo reason: 4, 5 crash, 6 not
  /// responding, 3 low memory). It tells a dying TV app from a weak network.
  static String _tvAppLife(Map paired) {
    final up = paired['upSeconds'];
    final exit = paired['lastExit'];
    final reason = exit is Map ? exit['reason'] : null;
    final ago = exit is Map ? exit['secondsAgo'] : null;
    return '${up is int ? ', $up sn önce açılmış' : ''}'
        '${reason is int && ago is int ? ', son kapanma nedeni $reason, $ago sn önce' : ''}';
  }

  static const _logName = 'android-tv';

  /// The first tries and then every tenth: a TV that is off fills no log.
  void _logFailure(Object error) {
    final attempt = _reconnectAttempts;
    if (attempt > _problemAttempts && attempt % 10 != 0) return;
    TvLinkLog.add(
      _logName,
      'deneme $attempt olmadı: '
      '${error is TvPairingRejected ? 'TV eşleştirmeyi tanımadı' : TvLinkLog.reason(error)}',
    );
  }

  void _emitConnectionState() {
    final state = connectionState;
    if (state != _lastReportedConnectionState ||
        problem != _lastReportedProblem) {
      _lastReportedConnectionState = state;
      _lastReportedProblem = problem;
      _connectionStateController.add(state);
    }
    final connected = state == TvSubtitleConnectionState.connected;
    if (connected != _lastReportedConnected) {
      _lastReportedConnected = connected;
      _statusController.add(connected);
    }
  }

  WebSocket? _fontSocket;
  String? _sentFont;
  /// Every message for the TV, also without one.
  @visibleForTesting
  void Function(Map<String, Object> message)? onSend;

  void _send(Map<String, Object> message) {
    onSend?.call(message);
    if (!isConnected) return;
    final socket = _socket;
    if (socket == null) return;
    try {
      final font = GameFonts.active.value;
      final presentation = message['presentation'];
      if (font != null &&
          presentation is Map &&
          subtitlePresentationUsesFont(presentation, font.sha256) &&
          (!identical(_fontSocket, socket) || _sentFont != font.sha256)) {
        socket.add(jsonEncode(font.packet));
        _fontSocket = socket;
        _sentFont = font.sha256;
      }
      socket.add(jsonEncode(message));
    } on WebSocketException {
      _onSocketEnded(socket);
    }
  }

  _Endpoint? _parseAddress(String value) {
    try {
      final text = value.trim();
      final uri = Uri.parse(text.contains('://') ? text : 'ws://$text');
      if ((uri.scheme != 'ws' && uri.scheme != 'wss') ||
          uri.host.isEmpty ||
          !uri.hasPort ||
          uri.port < 1 ||
          uri.port > 65535 ||
          uri.userInfo.isNotEmpty ||
          uri.hasQuery ||
          uri.hasFragment ||
          (uri.path.isNotEmpty && uri.path != '/subtitles')) {
        return null;
      }
      return _Endpoint(uri.host, uri.port, secure: uri.scheme == 'wss');
    } on FormatException {
      return null;
    }
  }

  Map<String, Object> _presentationFrom(SubtitleSettings settings) {
    // The GTA 6 phone's and the screen text's covers come without any user
    // area in the cover mode (their own styles carry the flag).
    _coverMode =
        settings.coversAnyEnglish || extraCoverStyles(settings).isNotEmpty;
    if (!_coverMode) _covers = const [];
    return subtitlePresentation(settings);
  }
}

class _Endpoint {
  const _Endpoint(this.host, this.port, {required this.secure});

  final String host;
  final int port;
  final bool secure;
  String get address =>
      '${secure ? 'wss://' : ''}'
      '${host.contains(':') ? '[$host]' : host}:$port';
}
