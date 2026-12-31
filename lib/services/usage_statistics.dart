import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// Usage statistics and crash reports (Android; UsageStatistics.kt), sent only
/// after the user agreed. Every event is a method here or in [UsageSession],
/// so this file is the whole list the privacy policy describes. No subtitles,
/// translations, names, e-mails, addresses or TV names.
class UsageStatistics extends ChangeNotifier {
  UsageStatistics._();
  static final instance = UsageStatistics._();

  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/usage',
  );

  static bool get supported =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  bool _available = false;
  bool? _allowed;
  bool _postponed = false;

  /// This build can send statistics at all.
  bool get available => _available;

  /// The user's answer; null: not asked yet.
  bool? get allowed => _allowed;

  /// Whether to ask now: once, and again at the next start when the question
  /// was closed without an answer.
  bool get mustAsk => _available && _allowed == null && !_postponed;

  late final session = UsageSession(_send);

  Future<void> load() async => _apply(await _call<Map>('status'));

  Future<void> setAllowed(bool value) async =>
      _apply(await _call<Map>('setAllowed', value));

  /// The question was closed without an answer.
  void postpone() => _postponed = true;

  /// A page of the setup guide was opened ("start" is the two questions).
  void setupStep(String step, {required String console}) =>
      _send('setup_step', {'step': step, 'console': console});

  final _connectedTvs = <String>{};

  /// The first connection to this kind of TV since the app started.
  void tvConnected(String tv) {
    if (_allowed == true && _connectedTvs.add(tv)) {
      _send('tv_connected', {'tv': tv});
    }
  }

  /// Installing our app on a Samsung or LG TV: "started", "done" or the error.
  void tvInstall(String tv, String result) =>
      _send('tv_install', {'tv': tv, 'result': result});

  void trialStarted() => _send('trial_started');
  void trialEnded() => _send('trial_ended');
  void plansOpened() => _send('plans_opened');

  /// [result]: "done", "cancelled" or "failed".
  void planPurchase(String plan, String result) =>
      _send('plan_purchase', {'plan': plan, 'result': result});

  int _errors = 0;
  static const _maxErrors = 10;

  /// An error nobody caught. The text of most errors may quote what the app was
  /// reading (a subtitle, an address), so only their kind is sent; the few
  /// that hold nothing but our own words or types keep it.
  void unexpectedError(Object error, StackTrace? stack) {
    if (_allowed != true || _errors >= _maxErrors) return;
    _errors++;
    unawaited(
      _call<void>('error', {
        'text': describeError(error),
        'stack': (stack ?? StackTrace.empty).toString(),
      }),
    );
  }

  @visibleForTesting
  static String describeError(Object error) => switch (error) {
    PlatformException(:final code) => 'PlatformException $code',
    TypeError() ||
    StateError() ||
    AssertionError() => '${error.runtimeType}: $error',
    _ => '${error.runtimeType}',
  };

  void _send(String name, [Map<String, Object?> values = const {}]) {
    if (_allowed != true) return;
    unawaited(_call<void>('event', {'name': name, 'values': values}));
  }

  void _apply(Map? status) {
    if (status == null) return;
    _available = status['available'] == true;
    _allowed = status['allowed'] as bool?;
    notifyListeners();
  }

  Future<T?> _call<T>(String method, [Object? argument]) async {
    if (!supported) return null;
    try {
      return await _channel.invokeMethod<T>(method, argument);
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }
}

/// What a translation session was about.
typedef UsageContext = ({
  String console,
  String tv,
  String game,
  String source,
  String target,
  String model,
  bool dubbing,
});

/// One translation session: did the console connect, did a subtitle come, and
/// was it a good session. Reconnects belong to the same session.
class UsageSession {
  UsageSession(this._send, {DateTime Function()? now})
    : _now = now ?? DateTime.now;

  final void Function(String name, [Map<String, Object?> values]) _send;
  final DateTime Function() _now;

  /// The same measure as for the store rating ([StoreReview]).
  static const successLines = 40;
  static const successTime = Duration(minutes: 10);

  UsageContext? _context;
  DateTime? _startedAt;
  DateTime? _connectedAt;
  DateTime? _firstLineAt;
  String _lastLine = '';
  int _lines = 0;
  bool _success = false;

  Map<String, Object?> get _about {
    final about = _context;
    if (about == null) return const {};
    return {
      'console': about.console,
      'tv': about.tv,
      'game': about.game,
      'source': about.source,
      'target': about.target,
      'model': about.model,
      'dubbing': about.dubbing,
    };
  }

  /// The user starts Remote Play or a translation. One that is already running
  /// keeps its counts and only takes over the new choices.
  void about(UsageContext context) {
    if (_connectedAt == null) _reset();
    _context = context;
  }

  void connecting() => _startedAt ??= _now();

  void connected() {
    if (_connectedAt != null) return;
    final now = _now();
    _connectedAt = now;
    _send('session_connect', {
      ..._about,
      'result': 'connected',
      'seconds': now.difference(_startedAt ?? now).inSeconds,
    });
  }

  /// The app gave up connecting. After a connection this is the session's end.
  void failed(String reason) {
    if (_startedAt == null) return;
    if (_connectedAt == null) {
      _send('session_connect', {
        ..._about,
        'result': 'failed',
        'reason': reason,
      });
      _reset();
    } else {
      ended(reason);
    }
  }

  /// A translated line; the same one again is not counted.
  void line(String text) {
    final connectedAt = _connectedAt;
    if (connectedAt == null || text.isEmpty || text == _lastLine) return;
    _lastLine = text;
    _lines++;
    final now = _now();
    final first = _firstLineAt;
    if (first == null) {
      _firstLineAt = now;
      _send('first_subtitle', {
        ..._about,
        'seconds': now.difference(connectedAt).inSeconds,
      });
    } else if (!_success &&
        _lines >= successLines &&
        now.difference(first) >= successTime) {
      // Sent at once: the app may be closed without an end.
      _success = true;
      _send('translation_success', _about);
    }
  }

  void ended(String reason) {
    final connectedAt = _connectedAt;
    if (connectedAt != null) {
      _send('translation_session', {
        ..._about,
        'minutes': _now().difference(connectedAt).inMinutes,
        'lines': _lines,
        'success': _success,
        'reason': reason,
      });
    }
    _reset();
  }

  void _reset() {
    _startedAt = null;
    _connectedAt = null;
    _firstLineAt = null;
    _lastLine = '';
    _lines = 0;
    _success = false;
  }
}
