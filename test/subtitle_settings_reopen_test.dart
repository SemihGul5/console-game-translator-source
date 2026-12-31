import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/models/subtitle_settings.dart';
import 'package:gametranslate/screens/ps5_stream_screen.dart';
import 'package:gametranslate/services/subtitle_settings_hub.dart';

import 'support/turkish_test_app.dart';

const _native = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _events = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_events',
);

/// During a translation the home screen lies over the stream screen; its
/// subtitle settings close it and ask the stream screen for the panel.
void main() {
  testWidgets('the settings panel opens every time it is asked for', (
    tester,
  ) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(390, 844);
    addTearDown(tester.view.reset);
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(
      _native,
      (call) async => switch (call.method) {
        'getSessionState' => {
          'active': true,
          'connected': true,
          'videoReady': true,
        },
        'getSubtitleSettings' => const SubtitleSettings().toMap(),
        _ => null,
      },
    );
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
      for (final channel in [_native, _events, SystemChannels.platform_views]) {
        messenger.setMockMethodCallHandler(channel, null);
      }
      SubtitleSettingsHub.instance.requestedEditor = null;
    });

    // The first connection shows a spinner: nothing here ever settles.
    Future<void> settle() async {
      for (var i = 0; i < 8; i++) {
        await tester.pump(const Duration(milliseconds: 100));
      }
    }

    final mode = find.byKey(const ValueKey('settings-panel-mode'));
    var homeOpened = 0;
    await tester.pumpWidget(
      TurkishTestApp(
        home: Ps5StreamScreen(
          activateSubtitlesOnStart: true,
          onBackgroundTranslation: () async {
            homeOpened++;
            return true;
          },
        ),
      ),
    );
    await settle();
    expect(mode, findsNothing);

    for (final editor in [
      SubtitleEditor.appearance,
      SubtitleEditor.ocrAreas,
      SubtitleEditor.appearance,
    ]) {
      // Back to the home screen (the panel may still be open), then its row.
      SubtitleSettingsHub.instance.requestedEditor = editor;
      await tester.binding.handlePopRoute();
      await settle();
      expect(mode, findsOneWidget, reason: '$editor, home $homeOpened');
      expect(tester.widget<SegmentedButton<bool>>(mode).selected, {
        editor == SubtitleEditor.appearance,
      });
      expect(find.text('PS5 Remote Play'), findsNothing);
    }
    expect(homeOpened, 3);

    // The translation notification waits for the same home screen: asked twice.
    SubtitleSettingsHub.instance.requestedEditor = SubtitleEditor.ocrAreas;
    await messenger.handlePlatformMessage(
      _events.name,
      const StandardMethodCodec().encodeSuccessEnvelope({
        'type': 'translationNotificationTapped',
      }),
      (_) {},
    );
    await tester.binding.handlePopRoute();
    await settle();
    expect(homeOpened, 5);
    expect(tester.widget<SegmentedButton<bool>>(mode).selected, {false});
    expect(tester.takeException(), isNull);
  });
}
