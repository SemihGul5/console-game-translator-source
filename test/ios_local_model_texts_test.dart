import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/screens/help_screen.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';

/// iPhone has no Model A (OPUS); its only local model is "Yerel - Hızlı"
/// (Semih, 2026-12-06). Android keeps Model A and Model B.
void main() {
  Future<void> pumpHelp(WidgetTester tester) async {
    // Tall enough for every question to be built.
    tester.view.physicalSize = const Size(1200, 12000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      const MaterialApp(
        locale: Locale('tr'),
        supportedLocales: [Locale('tr'), Locale('en')],
        localizationsDelegates: [
          AppLocalizations.delegate,
          ...GlobalMaterialLocalizations.delegates,
        ],
        home: HelpScreen(),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('iPhone help has no Model A/B question', (tester) async {
    debugDefaultTargetPlatformOverride = TargetPlatform.iOS;
    try {
      await pumpHelp(tester);
      expect(
        find.text('Model A ve Model B arasındaki fark nedir?'),
        findsNothing,
      );
      expect(
        find.text(
          'İstediğim dil neden kaynak veya hedef listesinde görünmüyor?',
        ),
        findsOneWidget,
      );
    } finally {
      debugDefaultTargetPlatformOverride = null;
    }
  });

  testWidgets('Android help keeps the Model A/B question', (tester) async {
    await pumpHelp(tester);
    expect(
      find.text('Model A ve Model B arasındaki fark nedir?'),
      findsOneWidget,
    );
  });
}
