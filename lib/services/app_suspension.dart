/// Tells whether iOS suspended the app while it was in the background.
///
/// iPhone has no foreground service: without the Picture in Picture window,
/// and always on the lock button, iOS suspends the app and its sockets die
/// although they may still look open. While the app is in the background but
/// running, a timer calls [tick] every second; a suspended app's timer stops,
/// so a long gap between the last tick and the return means a suspension
/// (the same rule as ios/Runner/BackgroundPiP.swift). The clock is the wall
/// clock, so time the locked device slept counts too.
class AppSuspensionClock {
  AppSuspensionClock({
    DateTime Function()? now,
    this.threshold = const Duration(milliseconds: 2500),
  }) : _now = now ?? DateTime.now;

  final DateTime Function() _now;

  /// Longer than one tick plus timer lateness.
  final Duration threshold;
  DateTime? _last;

  bool get away => _last != null;

  /// The app went to the background.
  void left() => _last = _now();

  /// Called every second while the app runs in the background.
  void tick() {
    if (_last != null) _last = _now();
  }

  /// The app is back. True if it was suspended in between.
  bool returned() {
    final last = _last;
    _last = null;
    return last != null && _now().difference(last) >= threshold;
  }
}
