import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/services/app_suspension.dart';

void main() {
  late DateTime now;
  late AppSuspensionClock clock;

  setUp(() {
    now = DateTime(2026, 12, 5, 15);
    clock = AppSuspensionClock(now: () => now);
  });

  void advance(int milliseconds) =>
      now = now.add(Duration(milliseconds: milliseconds));

  test('a running background trip with ticks is not a suspension', () {
    clock.left();
    for (var second = 0; second < 30; second++) {
      advance(1000);
      clock.tick();
    }
    advance(900);
    expect(clock.returned(), isFalse);
  });

  test('a late timer tick is not a suspension', () {
    clock.left();
    advance(2400);
    clock.tick();
    advance(2400);
    expect(clock.returned(), isFalse);
  });

  test('the clock stopping for a short lock is a suspension', () {
    // The iPad log: the app was suspended for 3.5 s on the lock button.
    clock.left();
    advance(3500);
    expect(clock.returned(), isTrue);
  });

  test('ticks before a suspension do not hide it', () {
    clock.left();
    for (var second = 0; second < 5; second++) {
      advance(1000);
      clock.tick();
    }
    advance(40000);
    expect(clock.returned(), isTrue);
  });

  test('a return without leaving, or a second return, is not a suspension', () {
    advance(10000);
    expect(clock.returned(), isFalse);
    clock.left();
    advance(10000);
    expect(clock.away, isTrue);
    expect(clock.returned(), isTrue);
    expect(clock.away, isFalse);
    advance(10000);
    expect(clock.returned(), isFalse);
  });

  test('ticks while in the foreground do nothing', () {
    clock.tick();
    expect(clock.away, isFalse);
  });
}
