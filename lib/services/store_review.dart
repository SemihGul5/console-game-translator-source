import 'package:flutter/services.dart';

/// Asks for a store rating once, with the store's own window (Google Play
/// in-app review, App Store review prompt): after [_sessionsBeforeAsking]
/// sessions in which translation worked, when the user has just stopped one.
/// The stores forbid asking "do you like the app?" first, so nothing comes
/// before their window. They may also decide not to show it, without saying.
class StoreReview {
  StoreReview({DateTime Function()? now}) : _now = now ?? DateTime.now;

  static StoreReview instance = StoreReview();

  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );
  static const _sessionsBeforeAsking = 3;
  static const _goodLines = 40;
  static const _goodTime = Duration(minutes: 10);

  /// Kept instead of the session count once the window was asked for.
  static const _asked = -1;

  final DateTime Function() _now;
  DateTime? _firstLineAt;
  String _lastLine = '';
  int _lines = 0;
  bool _due = false;

  /// A good session just ended and [afterSession] has not run for it yet.
  bool get due => _due;

  void sessionStarted() {
    _firstLineAt = null;
    _lastLine = '';
    _lines = 0;
    _due = false;
  }

  /// A translation on the TV; the same one sent again is not counted.
  void lineShown(String text) {
    if (text.isEmpty || text == _lastLine) return;
    _lastLine = text;
    _lines++;
    _firstLineAt ??= _now();
  }

  /// The user stopped the translation. A lost connection or an error is not a
  /// moment to ask, so those do not come here.
  void userStopped() {
    final first = _firstLineAt;
    final good =
        first != null &&
        _lines >= _goodLines &&
        _now().difference(first) >= _goodTime;
    sessionStarted();
    _due = good;
  }

  /// Counts the good session that just ended, and asks when it is time.
  /// [mayAsk]: the home screen is in front and Premium or the trial goes on.
  Future<void> afterSession({required bool mayAsk}) async {
    if (!_due) return;
    _due = false;
    try {
      final before =
          await _channel.invokeMethod<int>('getStoreReviewSessions') ?? 0;
      if (before == _asked) return;
      final sessions = before + 1;
      await _channel.invokeMethod<void>('saveStoreReviewSessions', sessions);
      if (sessions < _sessionsBeforeAsking || !mayAsk) return;
      // False: the store is not there (sideloaded, offline); the next good
      // session tries again.
      if (await _channel.invokeMethod<bool>('requestStoreReview') == true) {
        await _channel.invokeMethod<void>('saveStoreReviewSessions', _asked);
      }
    } on PlatformException {
      // Asking for a rating never gets in the way.
    } on MissingPluginException {
      // Desktop preview.
    }
  }
}
