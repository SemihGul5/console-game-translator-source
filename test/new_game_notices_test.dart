import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/services/new_game_notices.dart';
import 'package:gametranslate/widgets/account_help_buttons.dart';
import 'package:gametranslate/widgets/app_settings_entries.dart';

import 'support/turkish_test_app.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/new_games',
  );
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  test('notices follow the language the user really chose', () {
    String? language(
      String interface, {
      String library = 'tr',
      String? game,
      String? preferred,
    }) => newGameNoticeLanguage(
      interfaceLanguage: interface,
      libraryLanguage: library,
      selectedGameLanguage: game,
      preferredTargetLanguage: preferred,
    );
    expect(language('ar', game: 'tr'), 'ar');
    expect(language('en'), isNull, reason: 'Turkish was only the default');
    expect(language('en', preferred: ''), isNull);
    expect(language('en', preferred: 'vi'), 'vi');
    expect(language('en', library: 'hi', preferred: 'vi'), 'hi');
    expect(language('en', library: 'hi', game: 'tr'), 'tr');
  });

  testWidgets('the switch shows whether notices arrive and asks the phone', (
    tester,
  ) async {
    var enabled = true;
    var allowed = false;
    final calls = <String>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      calls.add(call.method);
      if (call.method == 'setEnabled') enabled = call.arguments as bool;
      return {'enabled': enabled, 'allowed': allowed};
    });
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
    await tester.pumpWidget(
      const TurkishTestApp(home: Scaffold(body: NewGameNoticesEntry())),
    );
    await tester.pumpAndSettle();
    bool on() => tester.widget<Switch>(find.byType(Switch)).value;
    expect(on(), isFalse);
    expect(
      find.text('Telefonda bildirim izni kapalı, açmak için dokun'),
      findsOneWidget,
    );
    await tester.tap(find.byType(Switch));
    await tester.pumpAndSettle();
    expect(calls, contains('openPermission'));

    // Allowed in the phone's settings, back in the app.
    allowed = true;
    calls.clear();
    for (final state in const [
      AppLifecycleState.inactive,
      AppLifecycleState.resumed,
    ]) {
      tester.binding.handleAppLifecycleStateChanged(state);
    }
    await tester.pumpAndSettle();
    expect(on(), isTrue);
    await tester.tap(find.byType(Switch));
    await tester.pumpAndSettle();
    expect(on(), isFalse);
    expect(calls, isNot(contains('openPermission')));
  });

  testWidgets('a signed-out phone can restore or sign in', (tester) async {
    final pressed = <String>[];
    Widget app({required bool busy}) => TurkishTestApp(
      home: Scaffold(
        body: AccountHelpButtons(
          onRestore: busy ? null : () => pressed.add('restore'),
          onSignIn: () => pressed.add('sign in'),
        ),
      ),
    );
    await tester.pumpWidget(app(busy: false));
    await tester.tap(find.text('Geri yükle'));
    await tester.tap(find.text('Giriş yap'));
    expect(pressed, ['restore', 'sign in']);
    await tester.pumpWidget(app(busy: true));
    await tester.tap(find.text('Geri yükle'));
    expect(pressed, hasLength(2));
  });
}
