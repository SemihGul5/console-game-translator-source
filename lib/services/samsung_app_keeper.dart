// SPDX-License-Identifier: AGPL-3.0-only
// The rules and their numbers are CouchSubs' SamsungOpenRule, SamsungRemoteRule and SamsungSourceSwitch
// (couchsubs-android, commit 556cb4d).
import 'dart:async';

/// What the TV's developer connection (sdb) did with our app. [failed]: the TV
/// answered but did not open it; [resumed]: it was running and only came to
/// the front; [unreachable]: no developer connection (developer mode off, its
/// Host PC IP is another device, or the TV is off).
enum SamsungSdbOpen { failed, launched, resumed, unreachable }

/// When a Samsung TV whose app is not connected is touched again: at once,
/// then after 30 s, 1, 2 and 5 minutes, [maxAttempts] times at most. Endless
/// tries clogged the TV's remote-control service. Ten minutes without a drop
/// start the count anew.
class SamsungOpenRule {
  static const maxAttempts = 6;
  static const interval = Duration(seconds: 30);
  static const backoff = [1, 2, 4, 10];
  static const healthyReset = Duration(minutes: 10);

  int _attempts = 0;
  DateTime? _lastAttempt;
  DateTime? _connectedSince;
  int get attempts => _attempts;
  bool get exhausted => _attempts >= maxAttempts;

  Duration get wait => _attempts == 0
      ? Duration.zero
      : interval * backoff[(_attempts - 1).clamp(0, backoff.length - 1)];

  /// True: the app is to be opened now, and this counts as an attempt.
  bool shouldTry({required bool connected, required DateTime now}) {
    if (connected) {
      final since = _connectedSince ??= now;
      if (now.difference(since) >= healthyReset) {
        _attempts = 0;
        _lastAttempt = null;
      }
      return false;
    }
    _connectedSince = null;
    if (exhausted) return false;
    final last = _lastAttempt;
    if (last != null && now.difference(last) < wait) return false;
    _lastAttempt = now;
    _attempts++;
    return true;
  }

  void reset() {
    _attempts = 0;
    _lastAttempt = null;
    _connectedSince = null;
  }
}

/// What to do when sdb could not open the app.
enum SamsungRemoteStep { connected, wait, remote }

/// The TV's remote-control connection (8002) asks on the TV and restarts a
/// running app, so it is not used for a short network drop on a TV that sdb
/// opens. After [maxWaits] misses in a row sdb no longer works there.
abstract final class SamsungRemoteRule {
  static const maxWaits = 2;

  static SamsungRemoteStep step({
    required bool connected,
    required bool asked,
    required SamsungSdbOpen sdb,
    required bool sdbKnown,
    int waits = 0,
  }) => connected
      ? SamsungRemoteStep.connected
      : !asked &&
            sdbKnown &&
            sdb == SamsungSdbOpen.unreachable &&
            waits < maxWaits
      ? SamsungRemoteStep.wait
      : SamsungRemoteStep.remote;
}

/// Notices that the TV itself jumps to the console's input seconds after our
/// app opens (Anynet+ / HDMI-CEC or automatic source switching). Then the app
/// is not opened again for [reopenEvery], and the user is told why.
class SamsungSourceSwitch {
  static const shortOpen = 3;
  static const window = Duration(minutes: 2);
  static const needed = 2;

  /// The same drop may be reported twice.
  static const duplicate = Duration(seconds: 6);
  static const reopenEvery = Duration(minutes: 5);

  final _drops = <DateTime>[];
  DateTime? _lastShort;
  bool _looping = false;
  bool get isLooping => _looping;

  /// The app went to the background after [open] seconds. True once, when
  /// this makes it a loop.
  bool note(int open, DateTime at) {
    if (open > shortOpen) {
      // It stayed open: the TV does not jump by itself (or the user left).
      reset();
      return false;
    }
    _drops.removeWhere((drop) => at.difference(drop).abs() > window);
    if (_drops.any((drop) => at.difference(drop).abs() < duplicate)) {
      return false;
    }
    _drops.add(at);
    final last = _lastShort;
    if (last == null || at.isAfter(last)) _lastShort = at;
    if (_looping || _drops.length < needed) return false;
    return _looping = true;
  }

  bool holdsOpen(DateTime now) {
    final last = _lastShort;
    return _looping && last != null && now.difference(last) < reopenEvery;
  }

  void reset() {
    _drops.clear();
    _lastShort = null;
    _looping = false;
  }
}

/// While a game is translated, opens our app on the TV again when it is not
/// connected. A Samsung TV does not say which app is in front, so a user who
/// went somewhere else is recognised by leaving the app again: after
/// [standDownAfter] short returns in a row the TV is left alone until the app
/// is opened there or from the phone.
class SamsungAppKeeper {
  SamsungAppKeeper({
    required this.connected,
    required this.busy,
    required this.left,
    required this.open,
    required this.log,
    DateTime Function()? now,
  }) : _now = now ?? DateTime.now;

  static const interval = Duration(seconds: 2);

  /// The app was in front no longer than this after we had opened it.
  static const shortReturn = 30;
  static const standDownAfter = 3;

  final bool Function() connected;

  /// The app is being opened from elsewhere.
  final bool Function() busy;

  /// The user left our app on the TV with its Back button.
  final bool Function() left;

  /// [asking]: the app has not connected since the start or the user's last
  /// request, so the TV may show its permission question.
  final Future<void> Function({required bool asking}) open;
  final void Function(String line) log;
  final DateTime Function() _now;

  final rule = SamsungOpenRule();
  final sourceSwitch = SamsungSourceSwitch();
  Timer? _timer;
  bool _busy = false;
  bool _asking = true;
  bool _opened = false;
  bool _stoodDown = false;
  bool _saidExhausted = false;
  int _shortReturns = 0;
  bool get isRunning => _timer != null;
  bool get stoodDown => _stoodDown;

  void start() => _timer ??= Timer.periodic(interval, (_) => tick());

  void stop() {
    _timer?.cancel();
    _timer = null;
  }

  /// The user opened the app, from the phone or on the TV.
  void reset() {
    rule.reset();
    sourceSwitch.reset();
    _stoodDown = _opened = _saidExhausted = false;
    _asking = true;
    _shortReturns = 0;
  }

  /// The TV app went to the background after [open] seconds. True once, when
  /// the TV turns out to jump to the console by itself.
  bool hidden(int open) {
    final loops = sourceSwitch.note(open, _now());
    if (loops) {
      log(
        'TV, uygulama açıldıktan sonra kendi konsol girişine geçiyor '
        '(Anynet+ / HDMI-CEC); 5 dk yeniden açılmayacak',
      );
    }
    if (!_opened || open > shortReturn) {
      _shortReturns = 0;
    } else if (++_shortReturns >= standDownAfter && !_stoodDown) {
      _stoodDown = true;
      log('TV uygulamasından her seferinde çıkıldı, yeniden açılmayacak');
    }
    _opened = false;
    return loops;
  }

  Future<void> tick() async {
    if (_busy || busy() || left()) return;
    final isConnected = connected();
    if (isConnected) {
      if (_stoodDown) reset();
      _asking = false;
    }
    final now = _now();
    if (!isConnected && (_stoodDown || sourceSwitch.holdsOpen(now))) return;
    if (!rule.shouldTry(connected: isConnected, now: now)) {
      if (!isConnected && rule.exhausted && !_saidExhausted) {
        _saidExhausted = true;
        log('TV uygulaması ${rule.attempts} denemede bağlanmadı, durdu');
      }
      return;
    }
    _busy = true;
    _opened = true;
    try {
      log('TV uygulaması bağlı değil, açılıyor (${rule.attempts}. deneme)');
      await open(asking: _asking);
    } finally {
      _busy = false;
    }
  }
}
