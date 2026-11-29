import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/screens/setup_guide_screen.dart';

void main() {
  const none = <bool>[];

  int count({bool ps5 = false, bool tv = false, bool model = false}) =>
      SetupGuideScreen.completedCount(
        none,
        ps5Ready: ps5,
        tvReady: tv,
        modelReady: model,
      );

  test('PS5, TV and model ready completes the whole guide', () {
    expect(count(ps5: true, tv: true, model: true), SetupGuideScreen.totalSteps);
  });

  test('partial readiness counts the implied steps', () {
    expect(count(ps5: true), 3); // network, Remote Play, PS5
    expect(count(tv: true), 3); // network, TV app, pairing
    expect(count(ps5: true, tv: true), 5);
    expect(count(ps5: true, tv: true, model: false), lessThan(8));
  });

  test('PS5 and TV steps follow only the real state', () {
    final allTicked = List<bool>.filled(SetupGuideScreen.totalSteps, true);
    expect(
      SetupGuideScreen.completedCount(
        allTicked,
        ps5Ready: false,
        tvReady: false,
        modelReady: false,
      ),
      SetupGuideScreen.totalSteps - 2,
    );
  });
}
