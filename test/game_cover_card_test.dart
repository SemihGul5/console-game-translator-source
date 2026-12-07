import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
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
}
