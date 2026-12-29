import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/services/tv_output_service.dart';
import 'package:gametranslate/widgets/subtitle_option_cards.dart';

import 'support/turkish_test_app.dart';

const _lgNote = "LG TV'de gösterilmez.";
const _samsungNote =
    "Samsung TV'de çalışması için TV uygulaması en az {0} sürümü olmalı.";

void main() {
  group('smartTvFeatureNote', () {
    String? note(
      TvOutputKind kind, {
      bool connected = true,
      Set<String> features = const {},
      String feature = 'covers',
    }) => smartTvFeatureNote(
      kind: kind,
      connected: connected,
      receiverFeatures: features,
      feature: feature,
    );

    test('Android TV gets no note here (TvVersionNote speaks for it)', () {
      expect(note(TvOutputKind.android), isNull);
      expect(note(TvOutputKind.android, connected: false), isNull);
      expect(note(TvOutputKind.lgApp), isNull);
    });

    test('LG always gets the note while it is the chosen TV', () {
      expect(note(TvOutputKind.lg), _lgNote);
      expect(note(TvOutputKind.lg, connected: false), _lgNote);
      expect(note(TvOutputKind.lg, feature: 'rich'), _lgNote);
    });

    test('a Samsung TV app from before covers gets the update note', () {
      // Receivers before 1.1.0 announce no features at all.
      expect(note(TvOutputKind.samsung), _samsungNote);
      expect(note(TvOutputKind.samsung, feature: 'rich'), _samsungNote);
    });

    test('Samsung TV app 1.1.0 gets no note for what it draws', () {
      const current = {'covers', 'rich', 'hold'};
      expect(note(TvOutputKind.samsung, features: current), isNull);
      expect(
        note(TvOutputKind.samsung, features: current, feature: 'rich'),
        isNull,
      );
      // Each setting checks its own feature.
      expect(
        note(TvOutputKind.samsung, features: {'rich'}, feature: 'covers'),
        _samsungNote,
      );
      expect(
        note(TvOutputKind.samsung, features: {'covers'}, feature: 'rich'),
        _samsungNote,
      );
    });

    test('a Samsung TV not connected yet says nothing (version unknown)', () {
      expect(note(TvOutputKind.samsung, connected: false), isNull);
    });

    test('the Samsung version matches the receiver that draws covers', () {
      expect(samsungCoversMinTvVersion, '1.1.0');
    });
  });

  group('SmartTvFeatureNote', () {
    final tv = TvOutputService.instance;
    late TvOutputKind kind;
    setUp(() => kind = tv.kind);
    tearDown(() => tv.kind = kind);

    Widget app(Widget child, {Locale? locale}) => locale == null
        ? TurkishTestApp(home: Scaffold(body: child))
        : MaterialApp(
            locale: locale,
            supportedLocales: [locale],
            localizationsDelegates: const [
              AppLocalizations.delegate,
              ...GlobalMaterialLocalizations.delegates,
            ],
            home: Scaffold(body: child),
          );

    testWidgets('shows a small note while LG is the chosen TV', (tester) async {
      tv.kind = TvOutputKind.lg;
      await tester.pumpWidget(app(const SmartTvFeatureNote('covers')));
      expect(find.text(_lgNote), findsOneWidget);
      final text = tester.widget<Text>(find.text(_lgNote));
      expect(text.style?.fontSize, 11);
    });

    testWidgets('is translated', (tester) async {
      tv.kind = TvOutputKind.lg;
      await tester.pumpWidget(
        app(const SmartTvFeatureNote('rich'), locale: const Locale('en')),
      );
      expect(find.text('Not shown on LG TVs.'), findsOneWidget);
    });

    testWidgets('shows nothing for Android TV', (tester) async {
      tv.kind = TvOutputKind.android;
      await tester.pumpWidget(app(const SmartTvFeatureNote('covers')));
      expect(find.byKey(const ValueKey('smart-tv-note-covers')), findsNothing);
    });

    testWidgets('TvFeatureNotes shows the LG note under a setting', (
      tester,
    ) async {
      tv.kind = TvOutputKind.lg;
      await tester.pumpWidget(
        app(const TvFeatureNotes((name: '1.0.6', code: 10006), 'covers')),
      );
      expect(find.text(_lgNote), findsOneWidget);
      // The Android TV version note is for Android TV only.
      expect(find.byKey(const ValueKey('tv-version-1.0.6')), findsNothing);
    });
  });
}
