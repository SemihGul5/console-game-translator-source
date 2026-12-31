import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/services/usage_statistics.dart';
import 'package:gametranslate/widgets/app_settings_entries.dart';
import 'package:gametranslate/widgets/usage_consent_dialog.dart';

import 'support/turkish_test_app.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('com.abrebostudio.consolegametranslator/usage');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final usage = UsageStatistics.instance;

  late bool? answer;
  late List<MethodCall> sent;
  void phone({bool available = true, bool? allowed}) {
    answer = allowed;
    sent = [];
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'setAllowed') answer = call.arguments as bool;
      if (call.method == 'event' || call.method == 'error') {
        sent.add(call);
        return null;
      }
      return {'available': available, 'allowed': answer};
    });
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
  }

  test('nothing is sent before a yes and after a no', () async {
    phone();
    await usage.load();
    expect(usage.mustAsk, isTrue);
    usage.plansOpened();
    usage.unexpectedError(StateError('x'), StackTrace.current);
    await usage.setAllowed(false);
    expect(usage.mustAsk, isFalse);
    usage.plansOpened();
    usage.tvConnected('lg');
    await pumpEventQueue();
    expect(sent, isEmpty);

    await usage.setAllowed(true);
    usage.plansOpened();
    usage.tvConnected('lg');
    usage.tvConnected('lg');
    await pumpEventQueue();
    expect(sent.map((call) => (call.arguments as Map)['name']), [
      'plans_opened',
      'tv_connected',
    ]);
  });

  test('a build that cannot send does not ask', () async {
    phone(available: false);
    await usage.load();
    expect(usage.mustAsk, isFalse);
  });

  test('errors never quote what the app was reading', () {
    const secret = 'Arthur: We have to go';
    for (final error in <Object>[
      const FormatException('bad', secret),
      ArgumentError.value(secret),
      Exception(secret),
      PlatformException(code: 'E1', message: secret),
    ]) {
      expect(UsageStatistics.describeError(error), isNot(contains('Arthur')));
    }
    expect(
      UsageStatistics.describeError(StateError('no pack')),
      contains('no pack'),
    );
  });

  group('session', () {
    late DateTime now;
    late List<(String, Map<String, Object?>)> events;
    late UsageSession session;
    setUp(() {
      now = DateTime(2027);
      events = [];
      session = UsageSession(
        (name, [values = const {}]) => events.add((name, values)),
        now: () => now,
      );
      session.about((
        console: 'ps5',
        tv: 'android',
        game: 'gta6',
        source: 'en',
        target: 'ar',
        model: 'mlkit',
        dubbing: false,
      ));
    });

    test('a good session tells everything once, reconnects included', () {
      session.connecting();
      now = now.add(const Duration(seconds: 8));
      session.connected();
      now = now.add(const Duration(seconds: 20));
      for (var i = 0; i < 45; i++) {
        session.line('line $i');
        session.line('line $i');
        now = now.add(const Duration(seconds: 20));
        if (i == 10) {
          session.connecting();
          session.connected();
        }
      }
      session.ended('user');
      session.ended('closed');
      session.failed('stopped');
      expect(events.map((event) => event.$1), [
        'session_connect',
        'first_subtitle',
        'translation_success',
        'translation_session',
      ]);
      expect(events[0].$2, containsPair('seconds', 8));
      expect(events[0].$2, containsPair('game', 'gta6'));
      expect(events[1].$2, containsPair('seconds', 20));
      expect(
        events[3].$2,
        allOf(
          containsPair('lines', 45),
          containsPair('success', true),
          containsPair('minutes', 15),
          containsPair('reason', 'user'),
        ),
      );
      // The text itself never leaves.
      expect(events.toString(), isNot(contains('line 1')));
    });

    test('a connection that never came is a failure with its reason', () {
      session.connecting();
      session.failed('QUIT_REASON_X');
      session.failed('stopped');
      expect(events.single.$1, 'session_connect');
      expect(events.single.$2, containsPair('result', 'failed'));
      expect(events.single.$2, containsPair('reason', 'QUIT_REASON_X'));
    });

    test('cancelled while connecting: nothing to tell', () {
      session.connecting();
      session.ended('user');
      expect(events, isEmpty);
    });
  });

  testWidgets('the setting shows and changes the answer', (tester) async {
    phone(allowed: true);
    await tester.pumpWidget(
      const TurkishTestApp(home: Scaffold(body: UsageStatisticsEntry())),
    );
    await tester.pumpAndSettle();
    expect(tester.widget<Switch>(find.byType(Switch)).value, isTrue);
    await tester.tap(find.byType(Switch));
    await tester.pumpAndSettle();
    expect(answer, isFalse);
    expect(tester.widget<Switch>(find.byType(Switch)).value, isFalse);

    phone(available: false);
    await usage.load();
    await tester.pumpAndSettle();
    expect(find.byType(Switch), findsNothing);
  });

  for (final language in [
    'tr',
    'en',
    'ar',
    'fa',
    'hu',
    'th',
    'vi',
    'id',
    'cs',
    'uk',
  ]) {
    testWidgets('$language: the question fits a small phone', (tester) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = const Size(320, 568);
      addTearDown(tester.view.reset);
      bool? result;
      await tester.pumpWidget(
        MaterialApp(
          locale: Locale(language),
          supportedLocales: [Locale(language)],
          localizationsDelegates: const [
            AppLocalizations.delegate,
            GlobalMaterialLocalizations.delegate,
            GlobalCupertinoLocalizations.delegate,
            GlobalWidgetsLocalizations.delegate,
          ],
          builder: (context, child) => MediaQuery.withClampedTextScaling(
            minScaleFactor: 1.5,
            maxScaleFactor: 1.5,
            child: child!,
          ),
          home: Scaffold(
            body: Builder(
              builder: (context) => TextButton(
                onPressed: () async => result = await showDialog<bool>(
                  context: context,
                  builder: (_) =>
                      const UsageConsentDialog(privacyUrl: 'https://x.test'),
                ),
                child: const Text('open'),
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('open'));
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
      if (language != 'tr') {
        final shown = tester
            .widgetList<Text>(find.byType(Text))
            .map((text) => text.data)
            .join();
        expect(shown, isNot(contains('İzin')));
        expect(shown, isNot(contains('Gönderil')));
      }
      final refuse = find.byKey(const ValueKey('usage-refuse'));
      await tester.ensureVisible(refuse);
      await tester.tap(refuse);
      await tester.pumpAndSettle();
      expect(result, isFalse);
    });
  }
}
