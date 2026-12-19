import 'dart:async';
import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../l10n/app_language.dart';
import '../l10n/app_localizations.dart';
import '../models/game_catalog_entry.dart';
import '../services/voice_pack_service.dart';
import '../widgets/dubbing_mode_card.dart';

const _panel = Color(0xFF151D30);
const _border = Color(0xFF293249);
const _muted = Color(0xFF929DB4);
const _accent = Color(0xFF36D6BE);
const _dubbingColor = Color(0xFFFFAB91);

/// The name a dubbing language is listed under: its own name, and the
/// interface's name for it when that differs ("Türkçe (Turkish)" in English).
String dubbingLanguageLabel(BuildContext context, String code) {
  final native = AppLanguage.nativeName(code);
  final key = switch (code) {
    'tr' => 'Türkçe',
    'ar' => 'Arapça',
    _ => null,
  };
  if (key == null) return native;
  final local = context.tr(key);
  return local == native ? native : '$native ($local)';
}

/// "Dublaj" tab: the voice catalog's games in the app's language when the
/// catalog has dubbing in it (no choice then), else in the chosen "Dublaj
/// dili" (picked above the list among the catalog's languages; see
/// [VoicePackService.dubbingLanguage] for the default), each with its
/// language, the game library's cover and name, size and what can be done
/// (İndir /
/// İndiriliyor % / Hazır / Güncelle / Sil). Without Premium on a monthly or
/// longer plan the cards are locked and open the Premium screen (on the weekly
/// plan, to upgrade: [upgrade]).
class DubbingTab extends StatefulWidget {
  const DubbingTab({
    super.key,
    this.targetLanguage,
    this.appLanguage,
    required this.games,
    required this.premium,
    this.upgrade = false,
    required this.loadCover,
    required this.showCovers,
    required this.onOpenPremium,
    required this.onDownload,
    required this.onDelete,
  });

  /// The translation's target language: the next default after [appLanguage]
  /// (an English app translating into Arabic gets Arabic).
  final String? targetLanguage;

  /// The app's language: when the catalog has dubbing in it, the only one
  /// listed, with no language choice.
  final String? appLanguage;
  final List<GameCatalogEntry> games;
  final bool premium;

  /// Premium on the weekly plan: the lock says to move to a longer plan.
  final bool upgrade;
  final Future<Uint8List?> Function(GameCatalogEntry) loadCover;
  final bool showCovers;
  final VoidCallback onOpenPremium;
  final Future<void> Function(VoicePackInfo) onDownload;
  final Future<void> Function(VoicePackInfo) onDelete;

  @override
  State<DubbingTab> createState() => _DubbingTabState();
}

class _DubbingTabState extends State<DubbingTab> {
  final _service = VoicePackService.instance;

  @override
  void initState() {
    super.initState();
    _service.refresh();
  }

  GameCatalogEntry? _game(VoicePackInfo pack) {
    GameCatalogEntry? fallback;
    for (final game in widget.games) {
      if (game.gameId != pack.game) continue;
      if (game.targetLanguage == pack.lang) return game;
      fallback ??= game;
    }
    return fallback;
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: _service,
    builder: (context, _) {
      final languages = _service.languages;
      // An app in a dubbing language (Turkish, Arabic) lists that language's
      // dubbing only, with no choice: the others are not the user's.
      final app = widget.appLanguage?.split(RegExp('[-_]')).first;
      final fixed = languages.contains(app) ? app : null;
      final language =
          fixed ??
          _service.dubbingLanguage(
            targetLanguage: widget.targetLanguage,
            appLanguage: widget.appLanguage,
          );
      final packs = _service.packs
          .where((pack) => pack.lang == language)
          .toList();
      return RefreshIndicator(
        onRefresh: () => _service.refresh(force: true),
        child: ListView(
          key: const PageStorageKey('dubbing-scroll'),
          padding: const EdgeInsets.fromLTRB(20, 18, 20, 24),
          children: [
            Text(
              context.tr('Dublaj'),
              style: const TextStyle(fontSize: 24, fontWeight: FontWeight.w800),
            ),
            const SizedBox(height: 6),
            Text(
              context.tr(
                'Karakterlere özel seslendirme; aylık, yıllık ve süresiz Premium’a dahil.',
              ),
              style: const TextStyle(color: _muted, fontSize: 13),
            ),
            const SizedBox(height: 16),
            if (language != null && fixed == null) ...[
              DropdownButtonFormField<String>(
                key: ValueKey('dubbing-language-$language'),
                initialValue: language,
                isExpanded: true,
                dropdownColor: _panel,
                decoration: InputDecoration(
                  labelText: context.tr('Dublaj dili'),
                  prefixIcon: const Icon(
                    Icons.record_voice_over_rounded,
                    color: _dubbingColor,
                  ),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                ),
                items: [
                  for (final code in languages)
                    DropdownMenuItem(
                      key: ValueKey('dubbing-language-item-$code'),
                      value: code,
                      child: Text(
                        dubbingLanguageLabel(context, code),
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                ],
                onChanged: (code) {
                  if (code != null) unawaited(_service.selectLanguage(code));
                },
              ),
              const SizedBox(height: 16),
            ],
            if (packs.isEmpty)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 32),
                child: Text(
                  context.tr('Bu dil için henüz dublaj yok.'),
                  textAlign: TextAlign.center,
                  style: const TextStyle(color: _muted),
                ),
              ),
            for (final pack in packs) ...[
              _DubbingPackCard(
                key: ValueKey('dubbing-pack-${pack.packId}'),
                pack: pack,
                game: _game(pack),
                status: _service.statusFor(pack.game, pack.lang),
                premium: widget.premium,
                upgrade: widget.upgrade,
                showCover: widget.showCovers,
                loadCover: widget.loadCover,
                onOpenPremium: widget.onOpenPremium,
                onDownload: () => widget.onDownload(pack),
                onDelete: () => widget.onDelete(pack),
              ),
              const SizedBox(height: 12),
            ],
          ],
        ),
      );
    },
  );
}

class _DubbingPackCard extends StatelessWidget {
  const _DubbingPackCard({
    super.key,
    required this.pack,
    required this.game,
    required this.status,
    required this.premium,
    required this.upgrade,
    required this.showCover,
    required this.loadCover,
    required this.onOpenPremium,
    required this.onDownload,
    required this.onDelete,
  });

  final VoicePackInfo pack;
  final GameCatalogEntry? game;
  final VoicePackStatus status;
  final bool premium;
  final bool upgrade;
  final bool showCover;
  final Future<Uint8List?> Function(GameCatalogEntry) loadCover;
  final VoidCallback onOpenPremium;
  final VoidCallback onDownload;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final name = game?.name ?? pack.game;
    final details = '${voicePackMegabytes(pack.totalBytes)} MB';
    return Material(
      color: _panel,
      borderRadius: BorderRadius.circular(16),
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: premium ? null : onOpenPremium,
        child: Container(
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(16),
            border: Border.all(color: _border),
          ),
          child: Row(
            children: [
              _Cover(
                game: game,
                showCover: showCover,
                loadCover: loadCover,
                locked: !premium,
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      name,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 15,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Row(
                      key: ValueKey('dubbing-pack-language-${pack.packId}'),
                      children: [
                        const Icon(
                          Icons.record_voice_over_rounded,
                          size: 14,
                          color: _dubbingColor,
                        ),
                        const SizedBox(width: 4),
                        Flexible(
                          child: Text(
                            context.tr('{0} dublaj', [
                              dubbingLanguageLabel(context, pack.lang),
                            ]),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              color: _dubbingColor,
                              fontSize: 12,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 2),
                    Text(
                      details,
                      style: const TextStyle(color: _muted, fontSize: 12),
                    ),
                    const SizedBox(height: 10),
                    if (!premium)
                      Row(
                        children: [
                          const Icon(
                            Icons.lock_outline_rounded,
                            size: 16,
                            color: _dubbingColor,
                          ),
                          const SizedBox(width: 6),
                          Flexible(
                            child: Text(
                              context.tr(
                                upgrade ? 'Aylık plana geç' : 'Premium ile aç',
                              ),
                              style: const TextStyle(
                                color: _dubbingColor,
                                fontWeight: FontWeight.w700,
                              ),
                            ),
                          ),
                        ],
                      )
                    else
                      _actions(context),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _actions(BuildContext context) {
    switch (status.state) {
      case VoicePackState.downloading:
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            LinearProgressIndicator(
              value: status.progress.clamp(0.0, 1.0),
              minHeight: 4,
              color: _dubbingColor,
            ),
            const SizedBox(height: 6),
            Text(
              context.tr('İndiriliyor %{0}', [(status.progress * 100).floor()]),
              style: const TextStyle(color: _muted, fontSize: 12),
            ),
          ],
        );
      case VoicePackState.none:
        return FilledButton.tonalIcon(
          key: ValueKey('dubbing-download-${pack.packId}'),
          onPressed: onDownload,
          icon: const Icon(Icons.download_rounded),
          label: Text(context.tr('İndir')),
        );
      case VoicePackState.ready:
      case VoicePackState.outdated:
        return Wrap(
          spacing: 8,
          runSpacing: 6,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            if (status.state == VoicePackState.outdated)
              FilledButton.tonalIcon(
                key: ValueKey('dubbing-update-${pack.packId}'),
                onPressed: onDownload,
                icon: const Icon(Icons.system_update_alt_rounded),
                label: Text(context.tr('Güncelle')),
              )
            else
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(
                    Icons.check_circle_rounded,
                    size: 18,
                    color: _accent,
                  ),
                  const SizedBox(width: 6),
                  Text(
                    context.tr('Hazır'),
                    style: const TextStyle(
                      color: _accent,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ],
              ),
            TextButton.icon(
              key: ValueKey('dubbing-delete-${pack.packId}'),
              onPressed: onDelete,
              icon: const Icon(Icons.delete_outline_rounded, size: 18),
              label: Text(context.tr('Sil')),
            ),
          ],
        );
    }
  }
}

class _Cover extends StatefulWidget {
  const _Cover({
    required this.game,
    required this.showCover,
    required this.loadCover,
    required this.locked,
  });

  final GameCatalogEntry? game;
  final bool showCover;
  final Future<Uint8List?> Function(GameCatalogEntry) loadCover;
  final bool locked;

  @override
  State<_Cover> createState() => _CoverState();
}

class _CoverState extends State<_Cover> {
  Future<Uint8List?>? _cover;

  @override
  void initState() {
    super.initState();
    final game = widget.game;
    if (widget.showCover && game != null) _cover = widget.loadCover(game);
  }

  @override
  Widget build(BuildContext context) {
    final placeholder = Container(
      color: const Color(0xFF1E2840),
      alignment: Alignment.center,
      child: const Icon(
        Icons.record_voice_over_rounded,
        color: _dubbingColor,
        size: 30,
      ),
    );
    return ClipRRect(
      borderRadius: BorderRadius.circular(10),
      child: SizedBox(
        width: 64,
        height: 96,
        child: Stack(
          fit: StackFit.expand,
          children: [
            if (_cover == null)
              placeholder
            else
              FutureBuilder<Uint8List?>(
                future: _cover,
                builder: (context, snapshot) {
                  final bytes = snapshot.data;
                  return bytes == null
                      ? placeholder
                      : Image.memory(bytes, fit: BoxFit.cover);
                },
              ),
            if (widget.locked)
              Container(
                color: const Color(0x99101829),
                alignment: Alignment.center,
                child: const Icon(
                  Icons.lock_rounded,
                  color: Colors.white,
                  size: 22,
                ),
              ),
          ],
        ),
      ),
    );
  }
}
