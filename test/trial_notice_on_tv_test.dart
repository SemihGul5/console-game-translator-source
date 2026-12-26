import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/screens/ps5_stream_screen.dart';
import 'package:gametranslate/services/tv_subtitle_client.dart';

import 'support/turkish_test_app.dart';

const _native = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _events = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_events',
);
const _ending =
    'Ücretsiz denemenin bitmesine 10 dakika kaldı. Paketler mobil uygulamada.';
const _ended =
    'Ücretsiz denemen sona erdi. Devam etmek için mobil uygulamada bir paket seç.';

void main() {
  final sent = <Map<String, Object>>[];

  Future<Future<void> Function(Map<String, Object?>)> open(
    WidgetTester tester,
  ) async {
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(_native, (call) async {
      return switch (call.method) {
        'getSessionState' => {
          'active': true,
          'connected': true,
          'videoReady': true,
        },
        // The default: subtitles are drawn over the English.
        'getSubtitleSettings' => const SubtitleSettings().toMap(),
        _ => null,
      };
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
    sent.clear();
    TvSubtitleClient.instance.onSend = sent.add;
    addTearDown(() {
      TvSubtitleClient.instance.onSend = null;
      for (final channel in [_native, _events, SystemChannels.platform_views]) {
        messenger.setMockMethodCallHandler(channel, null);
      }
    });
    await tester.pumpWidget(const TurkishTestApp(home: Ps5StreamScreen()));
    await tester.pumpAndSettle();
    return (event) async {
      await messenger.handlePlatformMessage(
        _events.name,
        const StandardMethodCodec().encodeSuccessEnvelope(event),
        (_) {},
      );
      await tester.pump();
    };
  }

  /// What a TV shows in the subtitle box: nothing in an area that writes over
  /// the English.
  String? box() {
    final message = sent.last;
    final styles = (message['presentation'] as Map)['subtitleStyles'] as List;
    final covering = (styles.first as Map)['coverEnglish'] == true;
    final texts = message['texts'] as List;
    return covering || texts.isEmpty ? null : texts.first as String;
  }

  testWidgets('the ten minutes message shows for ten seconds and goes away', (
    tester,
  ) async {
    final emit = await open(tester);
    await emit({'type': 'trialEnding', 'minutes': 10});
    expect(box(), _ending);
    expect(sent.last['type'], 'subtitle');
    await tester.pump(const Duration(seconds: 9));
    expect(box(), _ending);
    await tester.pump(const Duration(seconds: 2));
    expect(box(), isNull);
    expect(sent.last['type'], 'clear');
  });

  testWidgets('a subtitle is never replaced by the message', (tester) async {
    final emit = await open(tester);
    await emit({'type': 'subtitleText', 'text': 'Merhaba.', 'regionIndex': 0});
    final before = sent.last;
    await emit({'type': 'trialEnding', 'minutes': 10});
    expect(sent.last['texts'], ['Merhaba.']);
    expect(sent.last['presentation'], before['presentation']);
    // The line is gone: now the message has its place.
    await emit({'type': 'subtitleCleared', 'regionIndex': 0});
    expect(box(), _ending);
    await emit({'type': 'subtitleText', 'text': 'Gidelim.', 'regionIndex': 0});
    expect(sent.last['texts'], ['Gidelim.']);
    await tester.pump(const Duration(seconds: 11));
    expect(sent.last['texts'], ['Gidelim.']);
  });

  testWidgets('a message that finds no free moment is dropped', (tester) async {
    final emit = await open(tester);
    await emit({'type': 'subtitleText', 'text': 'Merhaba.', 'regionIndex': 0});
    await emit({'type': 'trialEnding', 'minutes': 10});
    await tester.pump(const Duration(seconds: 61));
    await emit({'type': 'subtitleCleared', 'regionIndex': 0});
    expect(sent.last['type'], 'clear');
  });

  testWidgets('the end of the trial is told on the TV and on the screen', (
    tester,
  ) async {
    final emit = await open(tester);
    await emit({'type': 'subtitleCleared'});
    await emit({'type': 'accessDenied', 'reason': 'trial_ended'});
    expect(box(), _ended);
    await tester.pump(const Duration(seconds: 11));
    expect(sent.last['type'], 'clear');
    // Access lost for another reason says nothing on the TV.
    sent.clear();
    await emit({'type': 'accessDenied'});
    expect(sent, isEmpty);
  });

  testWidgets('leaving the screen takes the message down', (tester) async {
    final emit = await open(tester);
    await emit({'type': 'trialEnding', 'minutes': 10});
    expect(box(), _ending);
    await tester.pumpWidget(const SizedBox.shrink());
    expect(sent.last['type'], 'clear');
  });
}
