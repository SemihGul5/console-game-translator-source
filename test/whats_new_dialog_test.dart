import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/services/tv_output_service.dart';
import 'package:gametranslate/services/whats_new.dart';
import 'package:gametranslate/widgets/whats_new_dialog.dart';

void main() {
  test('each user gets only what concerns their TV', () {
    List<WhatsNewItem> items(bool saved, TvOutputKind kind) =>
        WhatsNew.itemsFor(tvSaved: saved, kind: kind);
    expect(items(false, TvOutputKind.android), WhatsNewItem.values);
    expect(items(true, TvOutputKind.android), isEmpty);
    expect(items(true, TvOutputKind.lg), [WhatsNewItem.lg]);
    expect(items(true, TvOutputKind.lgApp), [WhatsNewItem.lg]);
    expect(items(true, TvOutputKind.samsung), [WhatsNewItem.samsung]);
  });

  for (final language in ['tr', 'en', 'ar', 'fa', 'hu', 'th', 'vi', 'id', 'cs', 'uk']) {
    testWidgets('$language fits a small phone with large text', (tester) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = const Size(320, 568);
      addTearDown(tester.view.reset);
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
          home: const Scaffold(
            body: WhatsNewDialog(items: WhatsNewItem.values),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
      final shown = tester
          .widgetList<Text>(find.byType(Text))
          .map((text) => text.data)
          .toList();
      expect(shown, hasLength(8));
      if (language != 'tr') {
        expect(shown, isNot(contains('Yenilikler')));
        expect(shown.join(), isNot(contains('güncelle')));
      }
      await tester.ensureVisible(find.byType(FilledButton).last);
      await tester.tap(find.byType(FilledButton).last);
    });
  }
}
