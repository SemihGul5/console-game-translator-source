// SPDX-License-Identifier: AGPL-3.0-only
// The rule and its limits are CouchSubs' LgKeeper.kt.
import 'dart:async';
import 'dart:collection';

/// Whether our LG app is to be brought back to the front. In a game the PS
/// button makes the TV jump to the console's own HDMI input (HDMI-CEC), which
/// leaves our app and its subtitles behind.
///
/// - Another app the user opened (Netflix) is left alone.
/// - A jump to the input our app shows is never taken for insisting; only
///   [consoleLoopLimit] of them within a minute (an endless CEC loop) end it.
/// - Another HDMI number or live TV: after [standDownAfter] returns within
///   [standDownWindow] the user means it, and the TV is left there until our
///   app is in front again.
/// - After a launch [settle] is waited: the TV still names the old input.
class LgKeeperRule {
  LgKeeperRule([DateTime Function()? now]) : _now = now ?? DateTime.now;
  static const appId = 'com.abrebostudio.consolegametranslator.tv';
  static const standDownAfter = 3;
  static const standDownWindow = Duration(seconds: 90);
  static const consoleLoopLimit = 10;
  static const consoleLoopWindow = Duration(minutes: 1);
  static const settle = Duration(seconds: 2);

  final DateTime Function() _now;
  final _forced = Queue<DateTime>();
  final _consoleReturns = Queue<DateTime>();
  DateTime? _lastLaunch;
  bool _stoodDown = false;
  bool get stoodDown => _stoodDown;

  bool get settling {
    final last = _lastLaunch;
    return last != null && _now().difference(last) < settle;
  }

  /// True: our app is to be launched; it counts as launched from now on.
  bool decide(String current, int? shownPort) {
    final time = _now();
    if (current == appId) {
      if (_stoodDown) reset(); // The user opened it again.
      return false;
    }
    if (_stoodDown || !isInputOrLiveTv(current)) return false;
    final console = isConsoleInput(current, shownPort);
    final returns = console ? _consoleReturns : _forced;
    final window = console ? consoleLoopWindow : standDownWindow;
    while (returns.isNotEmpty && time.difference(returns.first) > window) {
      returns.removeFirst();
    }
    if (returns.length >= (console ? consoleLoopLimit : standDownAfter)) {
      _stoodDown = true;
      return false;
    }
    returns.add(time);
    _lastLaunch = time;
    return true;
  }

  void reset() {
    _stoodDown = false;
    _forced.clear();
    _consoleReturns.clear();
    _lastLaunch = null;
  }

  static bool isInputOrLiveTv(String id) =>
      id.startsWith('com.webos.app.hdmi') ||
      id.startsWith('com.webos.app.externalinput') ||
      id == 'com.webos.app.livetv';

  static bool isConsoleInput(String id, int? port) =>
      port != null && port >= 1 && port <= 4 && id == 'com.webos.app.hdmi$port';

  /// The HDMI input the TV went to if it is not the one our app shows: the app
  /// may show the wrong one.
  static int? seenInput(String id, int? port) {
    const prefix = 'com.webos.app.hdmi';
    if (!id.startsWith(prefix)) return null;
    final number = int.tryParse(id.substring(prefix.length));
    return number != null && number >= 1 && number <= 4 && number != port
        ? number
        : null;
  }
}

/// What the keeper needs from the TV.
abstract interface class LgControl {
  bool get isConnected;

  /// Connects again unless it is already trying; never asks the user.
  void reconnect();
  Future<String> foregroundAppId();
  Future<void> launch({int? seenInput});
}

/// Asks the TV every second which app is in front, while the game is being
/// translated, and brings ours back by [LgKeeperRule].
class LgAppKeeper {
  LgAppKeeper(
    this._control, {
    required this.shownPort,
    required this.left,
    required this.log,
    LgKeeperRule? rule,
  }) : rule = rule ?? LgKeeperRule();

  static const interval = Duration(seconds: 1);
  static const _failureLimit = 5;

  final LgControl _control;
  final LgKeeperRule rule;

  /// The HDMI input our app shows.
  final int? Function() shownPort;

  /// The user left our app on the TV.
  final bool Function() left;
  final void Function(String line) log;
  Timer? _timer;
  bool _busy = false;
  bool _gaveUp = false;
  int _failures = 0;
  bool get isRunning => _timer != null;

  void start() => _timer ??= Timer.periodic(interval, (_) => tick());

  void stop() {
    _timer?.cancel();
    _timer = null;
  }

  Future<void> tick() async {
    if (_busy || _gaveUp || rule.settling) return;
    if (!_control.isConnected) return _control.reconnect();
    if (left()) return;
    _busy = true;
    try {
      final current = await _control.foregroundAppId();
      _failures = 0;
      final port = shownPort();
      final stoodDown = rule.stoodDown;
      if (!left() && rule.decide(current, port)) {
        log('TV $current girişine geçti, uygulama öne getiriliyor');
        await _control.launch(
          seenInput: LgKeeperRule.seenInput(current, port),
        );
      } else if (rule.stoodDown && !stoodDown) {
        log('TV $current girişinde bırakıldı');
      }
    } catch (error) {
      // A closed connection is made again; a TV that refuses is not asked on.
      if (_control.isConnected && ++_failures >= _failureLimit) {
        _gaveUp = true;
        log('TV öndeki uygulamayı söylemiyor (${error.runtimeType})');
      }
    } finally {
      _busy = false;
    }
  }
}
