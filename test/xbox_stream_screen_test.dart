import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/screens/ps5_stream_screen.dart';
import 'package:gametranslate/services/tv_subtitle_client.dart';
import 'package:gametranslate/services/xbox_service.dart';

import 'support/turkish_test_app.dart';

const _native = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _events = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_events',
);
const _xbox = MethodChannel('com.abrebostudio.consolegametranslator/xbox');

/// The connection screen while the chosen console is the Xbox (Beta). The
/// session reconnects by itself on the phone's native side, so this screen must
/// never start a second one.
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late List<String> calls;
  final sent = <Map<String, Object>>[];
  PlatformException? refused;

  Future<Future<void> Function(Map<String, Object?>)> open(
    WidgetTester tester, {
    bool xbox = true,
  }) async {
    calls = [];
    refused = null;
    messenger.setMockMethodCallHandler(
      _xbox,
      (call) async => call.method == 'state'
          ? {'enabled': xbox, 'selected': xbox, 'signedIn': xbox}
          : null,
    );
    await XboxService.instance.load();
    messenger.setMockMethodCallHandler(_native, (call) async {
      calls.add(call.method);
      switch (call.method) {
        case 'getSessionState':
          return {'active': false, 'connected': false, 'videoReady': false};
        case 'isVideoSurfaceReady':
          return true;
        case 'getSubtitleSettings':
          return const SubtitleSettings().toMap();
        case 'startSession':
          if (refused case final error?) throw error;
          return true;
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
    sent.clear();
    TvSubtitleClient.instance.onSend = sent.add;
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

  tearDown(() async {
    TvSubtitleClient.instance.onSend = null;
    // The service lives as long as the app: back to "PS5 only".
    messenger.setMockMethodCallHandler(_xbox, (_) async => {'enabled': false});
    await XboxService.instance.load();
    for (final channel in [
      _native,
      _events,
      _xbox,
      SystemChannels.platform_views,
    ]) {
      messenger.setMockMethodCallHandler(channel, null);
    }
  });

  testWidgets('a drop is told and only the native side connects again', (
    tester,
  ) async {
    final emit = await open(tester);
    await emit({'type': 'connecting'});
    await emit({'type': 'connected'});
    calls.clear();
    await emit({
      'type': 'xboxProblem',
      'problem': 'NO_PICTURE',
      'final': false,
    });
    expect(find.text('Yeniden bağlanılıyor…'), findsWidgets);
    expect(find.text('Xbox’tan gelen görüntü kesildi.'), findsOneWidget);
    expect(find.text('Bağlantıyı iptal et'), findsOneWidget);
    await tester.pump(const Duration(minutes: 5));
    expect(calls, isNot(contains('startSession')));
    await emit({'type': 'connected'});
    expect(find.text('Xbox’tan gelen görüntü kesildi.'), findsNothing);
    expect(find.text('Bağlandı'), findsOneWidget);
  });

  testWidgets('after giving up nothing connects until the user asks', (
    tester,
  ) async {
    final emit = await open(tester);
    await emit({'type': 'connecting'});
    await emit({'type': 'connected'});
    calls.clear();
    await emit({
      'type': 'xboxProblem',
      'problem': 'STOPPED_DROPPED',
      'final': true,
    });
    await emit({'type': 'stopped', 'userInitiated': true});
    await tester.pump(const Duration(minutes: 5));
    expect(calls, isNot(contains('startSession')));
    expect(find.textContaining('Xbox bağlantısı koptu.'), findsOneWidget);
    // The PS5's hint about the main account has nothing to do with the Xbox.
    expect(find.textContaining('PS5'), findsNothing);
    await tester.ensureVisible(find.text('Xbox’a bağlan'));
    await tester.tap(find.text('Xbox’a bağlan'));
    await tester.pump(const Duration(milliseconds: 100));
    expect(calls, contains('startSession'));
  });

  testWidgets('an ended Microsoft sign-in is explained and not retried', (
    tester,
  ) async {
    await open(tester);
    refused = PlatformException(
      code: 'XBOX_NOT_READY',
      message: 'SIGN_IN_REQUIRED',
    );
    await tester.ensureVisible(find.text('Xbox’a bağlan'));
    await tester.tap(find.text('Xbox’a bağlan'));
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.textContaining('SIGN_IN_REQUIRED'), findsNothing);
    expect(
      find.text(
        'Microsoft girişinin süresi doldu. Xbox ayarlarından yeniden giriş yap.',
      ),
      findsOneWidget,
    );
    await tester.pump(const Duration(minutes: 5));
    expect(calls.where((call) => call == 'startSession'), hasLength(1));
    expect(find.text('Xbox’a bağlan'), findsOneWidget);
  });

  testWidgets('a PS5 that cannot be started is still tried again', (
    tester,
  ) async {
    await open(tester, xbox: false);
    refused = PlatformException(
      code: 'SESSION_START_FAILED',
      message: 'Remote Play oturumu başlatılamadı.',
    );
    await tester.ensureVisible(find.text('PS5’e bağlan'));
    await tester.tap(find.text('PS5’e bağlan'));
    await tester.pump(const Duration(milliseconds: 100));
    await tester.pump(const Duration(seconds: 21));
    expect(
      calls.where((call) => call == 'startSession').length,
      greaterThan(1),
    );
    await tester.pumpWidget(const TurkishTestApp(home: SizedBox()));
  });

  testWidgets('subtitles reach the TV and leave it when the picture stops', (
    tester,
  ) async {
    final emit = await open(tester);
    await emit({'type': 'connected'});
    await emit({'type': 'subtitleText', 'text': 'Merhaba.', 'regionIndex': 0});
    expect(sent.last['type'], 'subtitle');
    expect(sent.last['texts'], ['Merhaba.']);
    // The order the phone sends them in (startXboxSession).
    await emit({'type': 'subtitleCleared'});
    await emit({'type': 'xboxProblem', 'problem': 'NETWORK', 'final': false});
    expect(sent.last['type'], 'clear');
    await emit({'type': 'connected'});
    await emit({'type': 'subtitleText', 'text': 'Gidelim.', 'regionIndex': 0});
    expect(sent.last['texts'], ['Gidelim.']);
  });

  testWidgets('the end of the free trial ends the Xbox session too', (
    tester,
  ) async {
    final emit = await open(tester);
    await emit({'type': 'connected'});
    calls.clear();
    await emit({'type': 'subtitleCleared'});
    await emit({'type': 'accessDenied', 'reason': 'trial_ended'});
    expect(
      sent.last['texts'],
      contains(startsWith('Ücretsiz denemen sona erdi.')),
    );
    await emit({'type': 'stopped', 'userInitiated': true});
    await tester.pump(const Duration(minutes: 5));
    expect(calls, isNot(contains('startSession')));
    expect(sent.last['type'], 'clear');
  });
}
