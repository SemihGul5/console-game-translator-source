import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/screens/ps5_stream_screen.dart';
import 'package:gametranslate/services/store_review.dart';

import 'support/turkish_test_app.dart';

const _native = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _events = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_events',
);

/// The player switches the PS5 off and stops the translation afterwards.
void main() {
  late List<String> calls;
  late int reviewSessions;
  late DateTime time;

  Future<Future<void> Function(Map<String, Object?>)> open(
    WidgetTester tester,
  ) async {
    calls = [];
    reviewSessions = 0;
    time = DateTime(2026);
    StoreReview.instance = StoreReview(now: () => time);
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(_native, (call) async {
      calls.add(call.method);
      switch (call.method) {
        case 'getSessionState':
          return {'active': false, 'connected': false, 'videoReady': false};
        case 'isVideoSurfaceReady':
          return true;
        case 'getSubtitleSettings':
          return const SubtitleSettings().toMap();
        case 'getStoreReviewSessions':
          return reviewSessions;
        case 'saveStoreReviewSessions':
          reviewSessions = call.arguments as int;
      }
      return null;
    });
    messenger.setMockMethodCallHandler(_events, (_) async => null);
    messenger.setMockMethodCallHandler(SystemChannels.platform_views, (
      call,
    ) async {
      if (call.method == 'create') return 1;
      if (call.method == 'resize') {
        final args = call.arguments as Map;
        return {'width': args['width'], 'height': args['height']};
      }
      return null;
    });
    addTearDown(() {
      StoreReview.instance = StoreReview();
      for (final channel in [_native, _events, SystemChannels.platform_views]) {
        messenger.setMockMethodCallHandler(channel, null);
      }
    });
    await tester.pumpWidget(const TurkishTestApp(home: Ps5StreamScreen()));
    await tester.pumpAndSettle();
    Future<void> emit(Map<String, Object?> event) async {
      await messenger.handlePlatformMessage(
        _events.name,
        const StandardMethodCodec().encodeSuccessEnvelope(event),
        (_) {},
      );
      await tester.pump();
    }

    await emit({'type': 'connected'});
    calls.clear();
    return emit;
  }

  const consoleOff = {
    'type': 'disconnected',
    'reason': 'Remote has disconnected from session',
    'message': 'Server shutdown',
  };

  testWidgets('a dropped connection is made again', (tester) async {
    final emit = await open(tester);
    await emit(consoleOff);
    await tester.pump(const Duration(seconds: 5));
    expect(calls, contains('startSession'));
  });

  testWidgets('stopping ends the reconnect that is waiting', (tester) async {
    final emit = await open(tester);
    await emit(consoleOff);
    await tester.pump(const Duration(seconds: 3));
    await emit({'type': 'stopped', 'userInitiated': true});
    await tester.pump(const Duration(minutes: 2));
    expect(calls, isNot(contains('startSession')));
    // The home screen, where the translation was stopped, counts the session.
    expect(calls, isNot(contains('saveStoreReviewSessions')));
  });

  for (final lines in [40, 5]) {
    testWidgets('a session the service ended with $lines lines', (
      tester,
    ) async {
      final emit = await open(tester);
      StoreReview.instance.sessionStarted();
      for (var i = 0; i < lines; i++) {
        StoreReview.instance.lineShown('Satır $i');
      }
      time = time.add(const Duration(minutes: 20));
      reviewSessions = 2;
      await emit({
        'type': 'stopped',
        'userInitiated': true,
        'fromService': true,
      });
      await tester.pumpAndSettle();
      expect(reviewSessions, lines == 40 ? 3 : 2);
      expect(calls, isNot(contains('requestStoreReview')));
    });
  }
}
