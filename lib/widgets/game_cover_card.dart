import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../models/game_catalog_entry.dart';
import '../l10n/app_localizations.dart';

/// Short, recognisable letters for a game without a cover:
/// "Red Dead Redemption 2" → RDR + 2, "Grand Theft Auto VI" → GTA + VI.
({String letters, String suffix}) gameInitials(String name) {
  final words = name
      .split(RegExp(r"[\s:\-–—_/&+.,!?()\[\]]+"))
      .map((word) => word.replaceAll(RegExp(r"['’]s$"), ''))
      .where((word) => word.isNotEmpty)
      .toList();
  var suffix = '';
  if (words.length > 1 &&
      RegExp(r'^(\d{1,2}|[IVX]{1,4})$').hasMatch(words.last)) {
    suffix = words.removeLast();
  }
  // "Part" and long numbers (years, "2077") make poor initials.
  words.removeWhere(
    (word) =>
        word.toLowerCase() == 'part' || RegExp(r'^\d{3,}$').hasMatch(word),
  );
  if (words.isEmpty) return (letters: suffix, suffix: '');
  final letters = words.length == 1
      ? words.single.characters.take(2).toString()
      : words.take(4).map((word) => word.characters.first).join();
  return (letters: letters.toUpperCase(), suffix: suffix);
}

/// What a busy game pack is doing, with its percent when that is known
/// ([progress] 0..1). Null when only a spinner can be shown.
String? gamePackStepText(
  BuildContext context, {
  required bool downloading,
  required double? progress,
}) => progress == null
    ? null
    : context.tr(downloading ? 'İndiriliyor %{0}' : 'Hazırlanıyor %{0}', [
        (progress * 100).floor(),
      ]);

class GameCoverCard extends StatefulWidget {
  // Every game uses the same portrait frame and two-line title area.
  static const coverAspectRatio = 2 / 3;

  // Without covers (first iOS release) a short landscape tile holds the badges.
  static const plainAspectRatio = 3 / 2;

  static double artAspectRatio(bool showCover) =>
      showCover ? coverAspectRatio : plainAspectRatio;

  static double titleHeight(TextScaler scaler) =>
      (scaler.scale(12) * 1.3).ceilToDouble() * 2;

  static double languageHeight(TextScaler scaler) =>
      (scaler.scale(9) * 1.4).ceilToDouble();

  static double heightFor(
    double width,
    TextScaler scaler, {
    bool showCover = true,
  }) =>
      width / artAspectRatio(showCover) +
      titleHeight(scaler) +
      languageHeight(scaler) +
      20;

  const GameCoverCard({
    super.key,
    required this.game,
    required this.selected,
    required this.downloading,
    required this.preparing,
    required this.onTap,
    required this.loadCover,
    this.progress,
    this.downloaded = false,
    this.dubbing = false,
    this.showCover = true,
    this.onLongPress,
  });

  final GameCatalogEntry game;
  final bool selected;
  final bool downloading;
  final bool downloaded;
  final bool preparing;

  /// How far the download or the preparation is, 0..1; null: not known.
  final double? progress;

  /// The game has a Dublaj voice pack: a small badge on the cover.
  final bool dubbing;

  /// False: the cover is never requested; the app's own plain tile is shown.
  final bool showCover;
  final VoidCallback? onTap;
  final VoidCallback? onLongPress;
  final Future<Uint8List?> Function(GameCatalogEntry) loadCover;

  @override
  State<GameCoverCard> createState() => _GameCoverCardState();
}

class _GameCoverCardState extends State<GameCoverCard> {
  Future<Uint8List?>? _cover;

  Future<Uint8List?>? _requestCover() =>
      widget.showCover ? widget.loadCover(widget.game) : null;

  @override
  void initState() {
    super.initState();
    _cover = _requestCover();
  }

  @override
  void didUpdateWidget(GameCoverCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.game.coverKey != oldWidget.game.coverKey ||
        widget.showCover != oldWidget.showCover) {
      _cover = _requestCover();
    }
  }

  Widget _placeholder() => Container(
    decoration: const BoxDecoration(
      gradient: LinearGradient(
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
        colors: [Color(0xFF183A5E), Color(0xFF101A2E)],
      ),
    ),
    alignment: Alignment.center,
    child: const Icon(
      Icons.sports_esports_rounded,
      color: Color(0xFF6387AE),
      size: 28,
    ),
  );

  // Light tint for the letters' suffix, deep tone for the tile; navy like the app.
  static const _palette = [
    (Color(0xFF4DE2D0), Color(0xFF0F4A4F)),
    (Color(0xFF8A9BFF), Color(0xFF26306E)),
    (Color(0xFFC48BFF), Color(0xFF452070)),
    (Color(0xFFFF8FA8), Color(0xFF6A2035)),
    (Color(0xFFFFC76B), Color(0xFF6A4512)),
    (Color(0xFF7BE3A0), Color(0xFF1C5233)),
    (Color(0xFF7CCBFF), Color(0xFF17466B)),
    (Color(0xFFFF9E7A), Color(0xFF6B2E1E)),
  ];

  /// The same game always gets the same colour (FNV-1a; String.hashCode
  /// is not guaranteed stable across runs).
  static (Color, Color) _colorsFor(String key) {
    var hash = 0x811c9dc5;
    for (final unit in key.codeUnits) {
      hash = ((hash ^ unit) * 0x01000193) & 0xffffffff;
    }
    return _palette[hash % _palette.length];
  }

  Widget _plainTile() {
    final (tint, tone) = _colorsFor(widget.game.gameId);
    final initials = gameInitials(widget.game.name);
    return Container(
      key: ValueKey('game-initials-${widget.game.id}'),
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [tone, const Color(0xFF101A2E)],
        ),
      ),
      child: Stack(
        fit: StackFit.expand,
        children: [
          Positioned(
            right: -14,
            bottom: -18,
            child: Transform.rotate(
              angle: -0.35,
              child: Icon(
                Icons.sports_esports_rounded,
                size: 72,
                color: tint.withValues(alpha: 0.10),
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
            child: Center(
              child: FittedBox(
                fit: BoxFit.scaleDown,
                child: Text.rich(
                  TextSpan(
                    children: [
                      TextSpan(text: initials.letters),
                      if (initials.suffix.isNotEmpty)
                        TextSpan(
                          text: RegExp(r'^\d+$').hasMatch(initials.suffix)
                              ? initials.suffix
                              : ' ${initials.suffix}',
                          style: TextStyle(color: tint),
                        ),
                    ],
                  ),
                  maxLines: 1,
                  // The name is read from the title below.
                  semanticsLabel: '',
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 30,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 1.5,
                    height: 1,
                    shadows: [Shadow(color: Colors.black38, blurRadius: 8)],
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  /// The current step's icon and percent inside a ring that fills up; the
  /// ring turns while the percent is not known yet.
  Widget _busyRing(Color accent) {
    final progress = widget.progress;
    final percent = progress == null ? null : (progress * 100).floor();
    final turkish = AppLocalizations.of(context).isTurkish;
    return Stack(
      alignment: Alignment.center,
      children: [
        Positioned.fill(
          child: CircularProgressIndicator(
            value: progress,
            strokeWidth: 3,
            color: accent,
            backgroundColor: accent.withValues(alpha: 0.18),
            semanticsLabel: context.tr(
              widget.downloading
                  ? 'Çeviri dosyası indiriliyor…'
                  : 'Çeviri belleğe yükleniyor…',
            ),
          ),
        ),
        Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              widget.downloading
                  ? Icons.download_rounded
                  : Icons.memory_rounded,
              color: accent,
              size: percent == null ? 20 : 14,
            ),
            if (percent != null)
              ExcludeSemantics(
                child: Text(
                  turkish ? '%$percent' : '$percent%',
                  textDirection: TextDirection.ltr,
                  // The ring has a fixed size.
                  textScaler: TextScaler.noScaling,
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 11,
                    height: 1.15,
                    fontWeight: FontWeight.w800,
                    fontFeatures: [FontFeature.tabularFigures()],
                  ),
                ),
              ),
          ],
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final step = widget.downloading || widget.preparing
        ? gamePackStepText(
            context,
            downloading: widget.downloading,
            progress: widget.progress,
          )
        : null;
    const accent = Color(0xFF4DE2D0);
    return Semantics(
      button: true,
      selected: widget.selected,
      enabled: widget.onTap != null,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 180),
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(12),
          boxShadow: widget.selected
              ? [
                  BoxShadow(
                    color: accent.withValues(alpha: 0.08),
                    blurRadius: 10,
                  ),
                ]
              : const [],
        ),
        child: Material(
          color: const Color(0xFF131E30),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(12),
            side: BorderSide(
              color: widget.selected ? accent : const Color(0xFF293B54),
              width: widget.selected ? 1.5 : 1,
            ),
          ),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: widget.onTap,
            onLongPress: widget.onLongPress,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                AspectRatio(
                  aspectRatio: GameCoverCard.artAspectRatio(widget.showCover),
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      if (_cover == null)
                        _plainTile()
                      else
                        FutureBuilder<Uint8List?>(
                          future: _cover,
                          builder: (context, snapshot) => snapshot.data == null
                              ? _placeholder()
                              : Image.memory(
                                  snapshot.data!,
                                  fit: BoxFit.cover,
                                  cacheWidth: 320,
                                  excludeFromSemantics: true,
                                  errorBuilder: (_, _, _) => _placeholder(),
                                ),
                        ),
                      const DecoratedBox(
                        decoration: BoxDecoration(
                          gradient: LinearGradient(
                            begin: Alignment.topCenter,
                            end: Alignment.bottomCenter,
                            stops: [0.5, 1],
                            colors: [Colors.transparent, Color(0x55101829)],
                          ),
                        ),
                      ),
                      if (widget.selected &&
                          !widget.downloading &&
                          !widget.preparing)
                        Positioned(
                          top: 6,
                          right: 6,
                          child: Container(
                            padding: const EdgeInsets.all(3),
                            decoration: BoxDecoration(
                              color: accent,
                              shape: BoxShape.circle,
                              border: Border.all(
                                color: Colors.white.withValues(alpha: 0.7),
                              ),
                              boxShadow: const [
                                BoxShadow(color: Colors.black45, blurRadius: 8),
                              ],
                            ),
                            child: const Icon(
                              Icons.check_rounded,
                              color: Color(0xFF062E2C),
                              size: 14,
                            ),
                          ),
                        ),
                      if (widget.dubbing)
                        Positioned(
                          top: 6,
                          left: 6,
                          child: Container(
                            key: ValueKey('game-dubbing-${widget.game.id}'),
                            padding: const EdgeInsets.symmetric(
                              horizontal: 6,
                              vertical: 3,
                            ),
                            decoration: BoxDecoration(
                              color: const Color(0xE6101729),
                              borderRadius: BorderRadius.circular(8),
                              border: Border.all(
                                color: const Color(0xFFFFAB91),
                              ),
                            ),
                            child: Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                const Icon(
                                  Icons.record_voice_over_rounded,
                                  color: Color(0xFFFFAB91),
                                  size: 12,
                                ),
                                const SizedBox(width: 3),
                                Text(
                                  context.tr('Dublaj'),
                                  style: const TextStyle(
                                    color: Color(0xFFFFAB91),
                                    fontSize: 10,
                                    fontWeight: FontWeight.w700,
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      // Hidden while the ring is there: a short tile has no room for both.
                      if (widget.downloaded &&
                          !widget.downloading &&
                          !widget.preparing)
                        Positioned(
                          bottom: 6,
                          right: 6,
                          child: Tooltip(
                            key: ValueKey('game-downloaded-${widget.game.id}'),
                            message: context.tr('İndirildi'),
                            child: Container(
                              padding: const EdgeInsets.all(5),
                              decoration: BoxDecoration(
                                color: const Color(0xE6101729),
                                borderRadius: BorderRadius.circular(8),
                                border: Border.all(
                                  color: accent.withValues(alpha: 0.6),
                                ),
                              ),
                              child: const Icon(
                                Icons.download_done_rounded,
                                color: accent,
                                size: 18,
                              ),
                            ),
                          ),
                        ),
                      if (widget.downloading || widget.preparing)
                        Center(
                          child: Container(
                            padding: const EdgeInsets.all(6),
                            decoration: const BoxDecoration(
                              color: Color(0xE60A1624),
                              shape: BoxShape.circle,
                            ),
                            child: SizedBox(
                              width: 44,
                              height: 44,
                              child: _busyRing(accent),
                            ),
                          ),
                        ),
                    ],
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.all(8),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      SizedBox(
                        height: GameCoverCard.titleHeight(
                          MediaQuery.textScalerOf(context),
                        ),
                        child: Text(
                          widget.game.name,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontWeight: FontWeight.w700,
                            fontSize: 12,
                            height: 1.3,
                          ),
                        ),
                      ),
                      const SizedBox(height: 4),
                      SizedBox(
                        height: GameCoverCard.languageHeight(
                          MediaQuery.textScalerOf(context),
                        ),
                        child: Text(
                          step ??
                              '${widget.game.sourceLanguage.toUpperCase()} → ${widget.game.targetLanguage.toUpperCase()}',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(
                            color: widget.selected || step != null
                                ? accent
                                : const Color(0xFF91A6C2),
                            fontSize: 9,
                            height: 1.4,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
