import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_language.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/services/tv_output_service.dart';
import 'package:gametranslate/widgets/tv_link_hint.dart';

void main() {
  testWidgets('every problem says what to do and fits a small phone', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 640);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    const turkish = {
      TvLinkProblem.appNotRunning: 'TV’de bir kez aç',
      TvLinkProblem.unreachable: 'aynı ağda',
      TvLinkProblem.pairingLost: 'yeniden eşleştir',
    };
    for (final locale in AppLanguage.supportedLocales) {
      for (final MapEntry(key: problem, value: words) in turkish.entries) {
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
            home: MediaQuery(
              data: const MediaQueryData(textScaler: TextScaler.linear(2)),
              child: Scaffold(
                body: Padding(
                  padding: const EdgeInsets.all(34),
                  child: TvLinkHint(problem),
                ),
              ),
            ),
          ),
        );
        await tester.pumpAndSettle();
        expect(
          find.textContaining(words),
          locale.languageCode == 'tr' ? findsOneWidget : findsNothing,
          reason: '$locale',
        );
        expect(tester.takeException(), isNull);
      }
    }
  });
}
