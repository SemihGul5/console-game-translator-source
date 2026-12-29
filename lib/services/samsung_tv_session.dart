import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../models/subtitle_settings.dart';
import 'lan_tv_address.dart';
import 'game_fonts.dart';
import 'subtitle_presentation.dart';
import 'tv_link_log.dart';

/// A session-scoped, explicitly unencrypted LAN channel for the Tizen receiver.
/// The PIN expires, only one receiver pairs, and reconnect needs a random token.
/// Samsung: the TV paired before ([tvHost]) is let in from its address alone.
/// Our LG webOS app (Beta) speaks the same protocol ([SamsungTvSession.lg]).
class SamsungTvSession {
  SamsungTvSession({
    DateTime Function()? now,
    this.onHidden,
    this.onStranger,
  }) : _now = now ?? DateTime.now,
       _logName = 'samsung-tv',
       _servesReceiver = true,
       onReceiverLog = null;

  /// For the LG app: it is installed over the TV's developer mode, not fetched
  /// from here.
  SamsungTvSession.lg({DateTime Function()? now, this.onReceiverLog})
    : _now = now ?? DateTime.now,
      _logName = 'lg-app',
      _servesReceiver = false,
      onHidden = null,
      onStranger = null;

  /// Samsung's developer connection opens the TV app without parameters, so
  /// the app looks for this phone on the network: at the last address, then on
  /// these ports of every address (samsung_tv/app.js). Any free port still
  /// works with the typed address.
  static const ports = [43824, 43825, 43826];

  /// Loopback in tests, so no firewall asks about them.
  @visibleForTesting
  InternetAddress listenOn = InternetAddress.anyIPv4;

  final String _logName;
  static const _pairingTime = Duration(minutes: 10);
  final bool _servesReceiver;

  /// The TV left the app (Home, or its own switch to the console's input) and
  /// how many seconds the app had been open.
  final void Function(int open)? onHidden;

  /// Our TV app asked for this phone from another address than [tvHost] while
  /// that TV is not connected: the router may have moved the TV.
  final void Function(String host)? onStranger;

  /// The paired TV's address. That TV connects without a code, always.
  String? tvHost;

  /// The connected TV app's own version; null before 1.2.0.
  String? receiverVersion;

  /// Gets each line the receiver sent for the log.
  final void Function(String line)? onReceiverLog;
  static const _maxReceiverLogs = 400;
  int _receiverLogs = 0;
  final DateTime Function() _now;
  final _changes = StreamController<void>.broadcast();
  final _sockets = <WebSocket>{};
  HttpServer? _server;
  InternetAddress? _bindAddress;
  bool _listening = false;
  bool _reopening = false;
  WebSocket? _receiver;
  String? _sentFont;
  String? _token;
  String? _code;
  DateTime? _pairingDeadline;
  int _failures = 0;
  bool _ready = false;
  Map<String, Object> _current = const {
    'type': 'clear',
    'text': '',
    'texts': <String>[],
  };

  /// Translations drawn over the English lines and the areas' rich text
  /// (button icons, speaker colours), as the Android TV receiver gets them.
  /// Sent only to a receiver that lists them in [receiverFeatures]: older
  /// receivers keep getting exactly the packets they always got.
  List<Map<String, Object>> _covers = const [];
  List<Map<String, Object>> _rich = const [];
  bool _coverMode = false;

  /// What the connected receiver said it can do ("covers", "rich", "hold").
  Set<String> receiverFeatures = const {};

  /// After a short drop of a receiver that keeps its subtitle ("hold"), the
  /// latest subtitle is kept until then and sent again when it comes back.
  DateTime? _heldUntil;

  /// A little longer than the receiver's own 10 s, so both agree.
  @visibleForTesting
  Duration holdWindow = const Duration(seconds: 12);
  bool get _holding => _heldUntil != null && _now().isBefore(_heldUntil!);
  Uint8List? _receiverArchive;
  List<String> addresses = const [];

  Stream<void> get changes => _changes.stream;
  bool get isRunning => _server != null;

  /// The listener is open. iOS may close it while the app is suspended.
  bool get isListening => _server != null && _listening;
  bool get isConnected => _receiver != null && _ready;
  bool get hasReceiver => _receiver != null;

  /// The HDMI input the LG app shows, and whether the user left the app on the
  /// TV; for [LgAppKeeper].
  int? shownInput;
  bool receiverLeft = false;

  /// Lets the TV that is paired already go on when its app starts anew.
  String? get resumeToken => _token;
  String? get pairingCode => _code;
  bool get _pairing =>
      _code != null && _failures < 5 && _now().isBefore(_pairingDeadline!);

  /// Kept at bind time: a listener iOS closed no longer reports its port.
  int get port => _server == null ? 0 : _port;
  int _port = 0;
  List<String> get endpoints =>
      isRunning ? addresses.map((ip) => '$ip:$port').toList() : const [];

  Future<void> start({
    InternetAddress? bindAddress,
    List<String>? localAddresses,
    Uint8List? archive,
    bool pairing = true,
  }) async {
    await stop();
    addresses = localAddresses ?? await LanTvAddress.localAddresses();
    if (addresses.isEmpty) {
      throw const SocketException('Yerel Wi-Fi adresi bulunamadı.');
    }
    if (_servesReceiver) {
      _receiverArchive =
          archive ??
          (await rootBundle.load(
            'assets/tv/samsung-receiver.zip',
          )).buffer.asUint8List();
    }
    if (pairing) _newCode();
    _receiverLogs = 0;
    shownInput = null;
    receiverLeft = false;
    _bindAddress = bindAddress ?? listenOn;
    _listen(await _bind(_servesReceiver ? ports : const []));
    _changes.add(null);
  }

  Future<HttpServer> _bind(List<int> wanted) async {
    for (final port in wanted) {
      try {
        return await HttpServer.bind(_bindAddress, port);
      } on SocketException {
        // Taken by another app.
      }
    }
    return HttpServer.bind(_bindAddress, 0);
  }

  void _newCode() {
    _code = Random.secure().nextInt(1000000).toString().padLeft(6, '0');
    _pairingDeadline = _now().add(_pairingTime);
    _failures = 0;
  }

  /// A fresh code in the running session, for a TV this phone does not know.
  /// The TV in use stays connected until the other one has typed it.
  void openPairing() {
    if (!isRunning) return;
    _newCode();
    _changes.add(null);
  }

  void closePairing() {
    if (_code == null) return;
    _code = null;
    _changes.add(null);
  }

  /// This phone's addresses may have changed since the start (another Wi-Fi).
  Future<void> readAddresses() async {
    final now = await LanTvAddress.localAddresses();
    if (isRunning && now.isNotEmpty) addresses = now;
  }

  void _listen(HttpServer server) {
    _server = server;
    _port = server.port;
    _listening = true;
    server.listen(
      (request) => unawaited(_handle(request, server)),
      onError: (_) {},
      onDone: () {
        if (identical(_server, server)) _listening = false;
      },
    );
  }

  /// Whether a connection to the listener on this phone succeeds now.
  Future<bool> answers() async {
    final server = _server;
    if (server == null || !_listening) return false;
    try {
      final socket = await Socket.connect(
        InternetAddress.loopbackIPv4,
        _port,
        timeout: const Duration(seconds: 2),
      );
      socket.destroy();
      return true;
    } on SocketException {
      return false;
    } on TimeoutException {
      return false;
    }
  }

  /// Back from the background on iPhone: iOS may have closed the listener
  /// while the app was suspended, and a listener that still looks open may not
  /// accept connections. Unless it answers (asked twice, half a second apart,
  /// as a just-resumed app can miss one), it is reopened on the same port: the
  /// TV keeps the phone's address and resumes with its session token, then
  /// confirms HDMI again as after any reconnect. A receiver whose socket died
  /// with the suspension is dropped. True if the listener answered.
  Future<bool> reviveIfSilent() async {
    if (_server == null || _reopening) return true;
    if (await answers()) return true;
    await Future<void>.delayed(reviveRetryDelay);
    if (_server == null || _reopening) return true;
    if (await answers()) return true;
    await _reopen();
    return false;
  }

  @visibleForTesting
  Duration reviveRetryDelay = const Duration(milliseconds: 500);

  Future<void> _reopen() async {
    final old = _server;
    final address = _bindAddress;
    if (old == null || address == null) return;
    final port = _port;
    _reopening = true;
    try {
      _server = null;
      _listening = false;
      _receiver = null;
      _ready = false;
      for (final socket in _sockets.toList()) {
        unawaited(
          socket.close(WebSocketStatus.goingAway).catchError((Object _) {}),
        );
      }
      _sockets.clear();
      await old.close(force: true).catchError((Object _) {});
      // The closed listener may hold the port for a moment.
      for (var attempt = 1; ; attempt++) {
        try {
          _listen(await HttpServer.bind(address, port));
          return;
        } on SocketException {
          if (attempt >= 10) break;
          await Future<void>.delayed(const Duration(milliseconds: 100));
        }
      }
    } finally {
      _reopening = false;
      _changes.add(null);
    }
    // The port is gone: the TV cannot find the phone again. End the session
    // so the phone shows Samsung as stopped instead of a dead address.
    await stop();
  }

  /// Closes the listener as iOS does while the app is suspended (tests).
  @visibleForTesting
  Future<void> closeListenerForTesting() async {
    await _server?.close(force: true);
    _listening = false;
  }

  Future<void> _handle(HttpRequest request, HttpServer server) async {
    if (!identical(_server, server)) {
      await request.response.close();
      return;
    }
    final remote = request.connectionInfo?.remoteAddress;
    if (remote == null ||
        (!remote.isLoopback && !LanTvAddress.isPrivateIpv4(remote.address))) {
      request.response.statusCode = HttpStatus.forbidden;
      await request.response.close();
      return;
    }
    if (request.method == 'GET' &&
        request.uri.path == '/receiver.zip' &&
        _receiverArchive != null) {
      request.response.headers.contentType = ContentType('application', 'zip');
      request.response.headers.set(
        'Content-Disposition',
        'attachment; filename="samsung-receiver.zip"',
      );
      request.response.headers.set('Cache-Control', 'no-store');
      request.response.add(_receiverArchive!);
      await request.response.close();
      return;
    }
    if (_servesReceiver &&
        request.method == 'GET' &&
        request.uri.path == '/hello') {
      final known = remote.address == tvHost;
      if (!known && tvHost != null && _receiver == null) {
        onStranger?.call(remote.address);
      }
      // The TV app's page comes from the TV itself, so it may only read the
      // answer with this header. It says no more than that this is our app.
      request.response.headers
        ..set('Access-Control-Allow-Origin', '*')
        ..set('Cache-Control', 'no-store')
        ..contentType = ContentType.json;
      request.response.write(
        jsonEncode({
          'app': 'console-game-translator',
          'known': known,
          'waiting': _pairing,
        }),
      );
      await request.response.close();
      return;
    }
    if (request.uri.path != '/subtitles' ||
        !WebSocketTransformer.isUpgradeRequest(request) ||
        _sockets.length >= 4) {
      request.response.statusCode = HttpStatus.notFound;
      await request.response.close();
      return;
    }
    try {
      final socket = await WebSocketTransformer.upgrade(request);
      if (!identical(_server, server)) {
        await socket.close();
        return;
      }
      _sockets.add(socket);
      socket.pingInterval = const Duration(seconds: 10);
      var authenticated = false;
      final timeout = Timer(const Duration(seconds: 10), () {
        if (!authenticated) {
          unawaited(socket.close(WebSocketStatus.policyViolation));
        }
      });
      final heartbeat = Timer.periodic(const Duration(seconds: 5), (_) {
        if (authenticated && _sockets.contains(socket)) {
          socket.add('{"type":"ping"}');
        }
      });
      socket.listen(
        (raw) {
          if (!_sockets.contains(socket)) return;
          try {
            if (raw is! String || raw.length > 4096) {
              throw const FormatException();
            }
            final message = jsonDecode(raw);
            if (message is! Map) throw const FormatException();
            if (!authenticated) {
              final pairing =
                  message['type'] == 'pair' &&
                  _pairing &&
                  message['code'] == _code;
              // The paired TV's app was opened anew and has no token.
              final known =
                  _servesReceiver &&
                  message['type'] == 'pair' &&
                  message['known'] == true &&
                  tvHost != null &&
                  remote.address == tvHost;
              final resume =
                  message['type'] == 'resume' &&
                  _token != null &&
                  message['sessionToken'] == _token;
              // After a Wi-Fi drop the TV is back before this phone notices that
              // the old connection is dead. Refusing it then ended the whole
              // session on the TV; the token is known to that TV alone, so its
              // new connection replaces the old one.
              // The same for a TV app that was opened anew, and for the TV
              // the user has just typed a fresh code on.
              if (resume || known || pairing) {
                _releaseReceiver('yerine yenisi geldi');
              }
              if (!pairing && !resume && !known) {
                _failures++;
                unawaited(
                  socket.close(
                    WebSocketStatus.policyViolation,
                    'Pairing rejected',
                  ),
                );
                return;
              }
              authenticated = true;
              timeout.cancel();
              _receiver = socket;
              receiverFeatures = _features(message['features']);
              _sentFont = null;
              _ready = false;
              receiverLeft = false;
              // Another TV must not keep the way in that the last one had.
              if (pairing) {
                _token = null;
                shownInput = null;
              }
              _token ??= base64UrlEncode(
                List<int>.generate(32, (_) => Random.secure().nextInt(256)),
              );
              if (pairing) {
                _code = null; // A PIN cannot enroll a second receiver.
                if (_servesReceiver) tvHost = remote.address;
              }
              final version = message['app'];
              receiverVersion =
                  version is String &&
                      RegExp(r'^\d+(\.\d+){1,3}$').hasMatch(version)
                  ? version
                  : null;
              socket.add(
                jsonEncode({'type': 'paired', 'sessionToken': _token}),
              );
              TvLinkLog.add(
                _logName,
                '${resume
                    ? 'yeniden bağlandı'
                    : known
                    ? 'kayıtlı TV bağlandı'
                    : 'eşleşti'}'
                '${receiverVersion == null ? '' : ' (TV uygulaması $receiverVersion)'}',
              );
              _changes.add(null);
            } else if (message['type'] == 'ready' &&
                message['hdmiVisible'] == true) {
              _ready =
                  true; // Sent only after the user's physical HDMI + subtitle check.
              _noteInput(message['input']);
              if (message['features'] != null) {
                receiverFeatures = _features(message['features']);
              }
              // Back too late: the kept subtitle is no longer current.
              if (_heldUntil != null && !_holding) _clearCurrent();
              _heldUntil = null;
              _sendCurrent();
              _changes.add(null);
            } else if (message['type'] == 'notReady') {
              _ready = false;
              _heldUntil = null;
              _clearCurrent();
              _changes.add(null);
            } else if (message['type'] == 'input') {
              _noteInput(message['input']);
            } else if (message['type'] == 'left') {
              receiverLeft = true;
            } else if (message['type'] == 'hidden') {
              final open = message['open'];
              if (open is int && open >= 0) {
                TvLinkLog.add(
                  _logName,
                  'TV uygulaması arka plana geçti, $open sn açıktı',
                );
                onHidden?.call(open);
              }
            } else if (message['type'] == 'log') {
              final text = message['text'];
              if (text is String && _receiverLogs++ < _maxReceiverLogs) {
                final line = text.length > 200 ? text.substring(0, 200) : text;
                TvLinkLog.add(_logName, 'TV: $line');
                onReceiverLog?.call(line);
              }
            }
          } catch (_) {
            unawaited(
              socket.close(WebSocketStatus.policyViolation, 'Invalid message'),
            );
          }
        },
        onDone: () {
          timeout.cancel();
          heartbeat.cancel();
          _sockets.remove(socket);
          if (identical(_receiver, socket)) {
            _releaseReceiver(TvLinkLog.ending(socket));
            _changes.add(null);
          }
        },
        onError: (_) {
          unawaited(socket.close());
        },
      );
    } catch (_) {
      // A peer can disconnect while upgrading.
    }
  }

  void _noteInput(Object? input) {
    if (input is int && input >= 1 && input <= 4) shownInput = input;
  }

  /// Lets the current receiver go. One that keeps its subtitle through a short
  /// drop gets the latest one again if it is back within [holdWindow].
  void _releaseReceiver(String why) {
    final socket = _receiver;
    if (socket == null) return;
    TvLinkLog.add(_logName, 'bağlantı bitti, $why');
    final hold = _ready && receiverFeatures.contains('hold');
    _receiver = null;
    _ready = false;
    if (hold) {
      _heldUntil = _now().add(holdWindow);
    } else if (!_holding) {
      _heldUntil = null;
      _current = const {'type': 'clear', 'text': '', 'texts': <String>[]};
      _covers = const [];
      _rich = const [];
    }
    if (_sockets.remove(socket)) {
      unawaited(
        socket
            .close(WebSocketStatus.goingAway, 'Replaced')
            .catchError((Object _) {}),
      );
    }
  }

  void updateSubtitles(
    List<String> texts,
    SubtitleSettings settings, {
    List<Map<String, Object>>? covers,
    List<Map<String, Object>>? rich,
  }) {
    final keep = isConnected || _holding;
    if (covers != null) _covers = List.unmodifiable(covers);
    if (rich != null) _rich = List.unmodifiable(rich);
    if (!keep) {
      texts = const [];
      _covers = const [];
      _rich = const [];
    }
    final text = texts.where((t) => t.isNotEmpty).join('\n');
    _current = {
      'type': text.isEmpty ? 'clear' : 'subtitle',
      'text': text,
      'texts': texts,
      'presentation': _presentationFrom(settings),
    };
    if (isConnected) _sendCurrent();
  }

  /// Translations drawn over the English subtitle lines (cover mode).
  void updateCovers(
    List<Map<String, Object>> covers,
    SubtitleSettings settings,
  ) {
    _covers = isConnected || _holding ? List.unmodifiable(covers) : const [];
    _current = {..._current, 'presentation': _presentationFrom(settings)};
    if (isConnected) _sendCurrent();
  }

  void updateSettings(SubtitleSettings settings) {
    _current = {..._current, 'presentation': _presentationFrom(settings)};
    if (isConnected) {
      _sendCurrent(type: 'presentation');
    }
  }

  Map<String, Object> _presentationFrom(SubtitleSettings settings) {
    // As the Android TV client: cover mode is on while an area covers the
    // English or the screen text / GTA 6 phone covers are on.
    _coverMode =
        settings.coversAnyEnglish || extraCoverStyles(settings).isNotEmpty;
    if (!_coverMode) _covers = const [];
    return presentation(settings);
  }

  void _clearCurrent() {
    _current = {..._current, 'type': 'clear', 'text': '', 'texts': <String>[]};
    _covers = const [];
    _rich = const [];
  }

  static Set<String> _features(Object? value) => value is List
      ? value.whereType<String>().where((f) => f.length <= 32).take(16).toSet()
      : const {};

  /// The packet for the receiver: today's fields, plus `covers` (while the
  /// cover mode is on) and `rich` (when any area has some) for a receiver
  /// that draws them, the same lists the Android TV receiver gets.
  @visibleForTesting
  Map<String, Object> message({String? type}) {
    final covers = receiverFeatures.contains('covers') && _coverMode;
    final rich =
        receiverFeatures.contains('rich') && _rich.any((r) => r.isNotEmpty);
    // As on Android TV, covers alone are a subtitle too.
    final drawsCovers = covers && _covers.isNotEmpty;
    return {
      ..._current,
      'type':
          type ??
          (drawsCovers && _current['type'] == 'clear'
              ? 'subtitle'
              : _current['type']!),
      if (covers) 'covers': _covers,
      if (rich) 'rich': _rich,
    };
  }

  void _sendCurrent({String? type}) {
    final socket = _receiver;
    if (socket == null) return;
    final font = GameFonts.active.value;
    final presentation = _current['presentation'];
    if (font != null &&
        presentation is Map &&
        subtitlePresentationUsesFont(presentation, font.sha256) &&
        _sentFont != font.sha256) {
      socket.add(jsonEncode(font.packet));
      _sentFont = font.sha256;
    }
    socket.add(jsonEncode(message(type: type)));
  }

  static Map<String, Object> presentation(SubtitleSettings settings) =>
      subtitlePresentation(settings);

  Future<void> stop() async {
    final server = _server;
    _server = null;
    _listening = false;
    _code = null;
    _token = null;
    _receiver = null;
    _ready = false;
    addresses = const [];
    _receiverArchive = null;
    _current = const {'type': 'clear', 'text': '', 'texts': <String>[]};
    _covers = const [];
    _rich = const [];
    _heldUntil = null;
    receiverFeatures = const {};
    receiverVersion = null;
    for (final socket in _sockets.toList()) {
      await TvLinkLog.close(
        socket,
        WebSocketStatus.goingAway,
        'Session ended',
      );
    }
    _sockets.clear();
    await server?.close(force: true);
    _changes.add(null);
  }
}
