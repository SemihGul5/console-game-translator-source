import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/app_language.dart';
import 'package:gametranslate/l10n/app_localizations.dart';
import 'package:gametranslate/models/game_catalog_entry.dart';
import 'package:gametranslate/widgets/game_cover_card.dart';

void main() {
  for (final scale in [1.0, 2.0]) {
    testWidgets('covers and titles keep equal card sizes at text scale $scale', (
      tester,
    ) async {
      tester.view.physicalSize = const Size(390, 844);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      final scaler = TextScaler.linear(scale);
      await tester.pumpWidget(
        MaterialApp(
          home: MediaQuery(
            data: MediaQueryData(textScaler: scaler),
            child: Scaffold(
              body: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: List.generate(3, (index) {
                  return SizedBox(
                    width: 110,
                    child: GameCoverCard(
                      game: GameCatalogEntry(
                        id: '$index',
                        name: index == 0
                            ? 'Short'
                            : 'A very long game title with an extended edition',
                        sourceLanguage: 'en',
                        targetLanguage: 'tr',
                        file: 'test',
                        coverAspectRatio: [0.5, 1.0, 2.0][index],
                      ),
                      selected: index == 1,
                      downloaded: index != 2,
                      downloading: index == 2,
                      preparing: false,
                      onTap: () {},
                      loadCover: (_) async => Uint8List(0),
                    ),
                  );
                }),
              ),
            ),
          ),
        ),
      );
      await tester.pump();
      final sizes = tester.getSize(find.byType(GameCoverCard).first);
      for (final card in find.byType(GameCoverCard).evaluate()) {
        expect(tester.getSize(find.byWidget(card.widget)), sizes);
      }
      expect(sizes.width, 110);
      expect(sizes.height, closeTo(GameCoverCard.heightFor(110, scaler), 0.01));
      expect(tester.takeException(), isNull);
    });
  }

  test('initials stay short and keep sequel numbers', () {
    String shown(String name) {
      final initials = gameInitials(name);
      return '${initials.letters}|${initials.suffix}';
    }

    expect(shown('Red Dead Redemption 2'), 'RDR|2');
    expect(shown('Grand Theft Auto VI'), 'GTA|VI');
    expect(shown('The Last of Us Part II'), 'TLOU|II');
    expect(shown('Kingdom Come: Deliverance II'), 'KCD|II');
    expect(shown("Marvel's Spider-Man 2"), 'MSM|2');
    expect(shown('Cyberpunk 2077'), 'CY|');
    expect(shown('Elden Ring'), 'ER|');
    expect(shown('Starfield'), 'ST|');
    expect(shown('Mafia: The Old Country'), 'MTOC|');
  });

  testWidgets(
    'a card without covers never requests one and keeps a short tile',
    (tester) async {
      var requests = 0;
      const scaler = TextScaler.noScaling;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: List.generate(2, (index) {
                return SizedBox(
                  width: 110,
                  child: GameCoverCard(
                    game: GameCatalogEntry(
                      id: '$index',
                      name: index == 0
                          ? 'Short'
                          : 'A very long game title with an extended edition',
                      sourceLanguage: 'en',
                      targetLanguage: 'tr',
                      file: 'test',
                      cover: 'https://example.invalid/cover.png',
                    ),
                    selected: index == 1,
                    downloaded: true,
                    downloading: false,
                    preparing: false,
                    showCover: false,
                    onTap: () {},
                    loadCover: (_) async {
                      requests++;
                      return Uint8List(0);
                    },
                  ),
                );
              }),
            ),
          ),
        ),
      );
      await tester.pump();
      expect(requests, 0);
      expect(find.byType(Image), findsNothing);
      expect(find.byKey(const ValueKey('game-initials-0')), findsOneWidget);
      expect(find.byKey(const ValueKey('game-initials-1')), findsOneWidget);
      expect(find.text('Short'), findsOneWidget);
      for (final card in find.byType(GameCoverCard).evaluate()) {
        expect(
          tester.getSize(find.byWidget(card.widget)).height,
          closeTo(GameCoverCard.heightFor(110, scaler, showCover: false), 0.01),
        );
      }
      expect(
        GameCoverCard.heightFor(110, scaler, showCover: false),
        lessThan(GameCoverCard.heightFor(110, scaler)),
      );
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('a busy card names its step and percent, in every card size', (
    tester,
  ) async {
    Widget card({
      bool downloading = false,
      bool preparing = false,
      double? progress,
      bool showCover = true,
      String language = 'tr',
      double scale = 1,
    }) => MaterialApp(
      locale: Locale(language),
      localizationsDelegates: const [
        AppLocalizations.delegate,
        ...GlobalMaterialLocalizations.delegates,
      ],
      supportedLocales: AppLanguage.supportedLocales,
      home: MediaQuery(
        data: MediaQueryData(textScaler: TextScaler.linear(scale)),
        child: Scaffold(
          body: Align(
            alignment: Alignment.topLeft,
            child: SizedBox(
              width: 110,
              child: GameCoverCard(
                game: GameCatalogEntry(
                  id: 'gta6',
                  name: 'GTA VI',
                  sourceLanguage: 'en',
                  targetLanguage: 'tr',
                  file: 'test',
                ),
                selected: true,
                downloading: downloading,
                preparing: preparing,
                progress: progress,
                showCover: showCover,
                onTap: () {},
                loadCover: (_) async => null,
              ),
            ),
          ),
        ),
      ),
    );
    double? ring() => tester
        .widget<CircularProgressIndicator>(
          find.byType(CircularProgressIndicator),
        )
        .value;

    for (final showCover in [true, false]) {
      for (final scale in [1.0, 2.0]) {
        await tester.pumpWidget(
          card(
            downloading: true,
            progress: 0.429,
            showCover: showCover,
            scale: scale,
          ),
        );
        expect(ring(), 0.429);
        expect(find.byIcon(Icons.download_rounded), findsOneWidget);
        expect(find.text('%42'), findsOneWidget);
        expect(find.text('İndiriliyor %42'), findsOneWidget);
        expect(tester.takeException(), isNull);
      }
    }
    await tester.pumpWidget(card(preparing: true, progress: 0.07));
    expect(find.byIcon(Icons.memory_rounded), findsOneWidget);
    expect(find.text('Hazırlanıyor %7'), findsOneWidget);
    await tester.pumpWidget(
      card(preparing: true, progress: 0.07, language: 'en'),
    );
    await tester.pump();
    expect(find.text('7%'), findsOneWidget);
    expect(find.text('Preparing 7%'), findsOneWidget);
    // Nothing reported (yet): only the turning ring, as before.
    await tester.pumpWidget(card(preparing: true));
    await tester.pump();
    expect(ring(), isNull);
    expect(find.textContaining('%'), findsNothing);
    expect(find.text('EN → TR'), findsOneWidget);
    await tester.pumpWidget(card(progress: 0.5));
    await tester.pump();
    expect(find.byType(CircularProgressIndicator), findsNothing);
    expect(find.text('EN → TR'), findsOneWidget);
  });
}
