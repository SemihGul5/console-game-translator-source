import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_language.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/widgets/dim_screen_card.dart';

void main() {
  const channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  testWidgets('the dim screen card fits and is translated everywhere', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 640);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final calls = <MethodCall>[];
    final messenger = tester.binding.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      return true;
    });
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
    final seen = <String>{};
    for (final locale in AppLanguage.supportedLocales) {
      await tester.pumpWidget(
        MaterialApp(
          key: UniqueKey(),
          locale: locale,
          supportedLocales: AppLanguage.supportedLocales,
          localizationsDelegates: const [
            AppLocalizations.delegate,
            GlobalMaterialLocalizations.delegate,
            GlobalWidgetsLocalizations.delegate,
            GlobalCupertinoLocalizations.delegate,
          ],
          home: const MediaQuery(
            data: MediaQueryData(textScaler: TextScaler.linear(2)),
            child: Scaffold(
              body: SingleChildScrollView(
                padding: EdgeInsets.all(16),
                child: DimScreenCard(),
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(
        find.textContaining('yavaşlayabilir'),
        locale.languageCode == 'tr' ? findsOneWidget : findsNothing,
        reason: '$locale',
      );
      await tester.tap(find.byType(OutlinedButton));
      await tester.pump();
      expect(calls.last.method, 'dimScreen');
      seen.add((calls.last.arguments as Map)['wake'] as String);
      expect(tester.takeException(), isNull);
    }
    expect(seen, hasLength(AppLanguage.supportedLocales.length));
  });
}
