import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../models/subtitle_settings.dart';
import '../services/voice_pack_service.dart';
import 'settings_section.dart';

const _dubbingColor = Color(0xFFFFAB91);
const _muted = Color(0xFF929DB4);

/// A pack's size as the store shows it: decimal megabytes, rounded.
String voicePackMegabytes(int bytes) => (bytes / 1000000).round().toString();

/// The home screen's choice for a game with a voice pack, above "ÇEVİRİYİ
/// BAŞLAT": "Çeviri" or "Dublaj + Çeviri", the latter with "Çeviriyi gösterme"
/// ([DubbingMode.dub]); with a dubbing mode and no pack on the phone, the
/// download button and its progress.
class DubbingModeCard extends StatelessWidget {
  const DubbingModeCard({
    super.key,
    required this.mode,
    required this.pack,
    required this.status,
    required this.onModeChanged,
    required this.onDownload,
    this.enabled = true,
    this.message,
  });

  final DubbingMode mode;
  final VoicePackInfo pack;
  final VoicePackStatus status;
  final ValueChanged<DubbingMode>? onModeChanged;
  final VoidCallback? onDownload;
  final bool enabled;

  /// A short note under the choice (a failed download).
  final String? message;

  @override
  Widget build(BuildContext context) {
    final downloading = status.state == VoicePackState.downloading;
    final needsDownload =
        mode.speaks &&
        (status.state == VoicePackState.none ||
            status.state == VoicePackState.outdated);
    return Container(
      key: const ValueKey('dubbing-mode-card'),
      padding: const EdgeInsets.fromLTRB(12, 12, 12, 12),
      decoration: BoxDecoration(
        color: const Color(0xFF151D30),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: const Color(0xFF293249)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SizedBox(
            width: double.infinity,
            child: SegmentedButton<bool>(
              key: const ValueKey('dubbing-mode'),
              segments: [
                ButtonSegment(
                  value: false,
                  icon: const Icon(Icons.subtitles_outlined, size: 18),
                  label: Text(
                    context.tr('Çeviri'),
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
                ButtonSegment(
                  value: true,
                  icon: const Icon(Icons.record_voice_over_outlined, size: 18),
                  label: Text(
                    context.tr('Dublaj + Çeviri'),
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
              ],
              selected: {mode.speaks},
              showSelectedIcon: false,
              style: const ButtonStyle(
                visualDensity: VisualDensity.compact,
                textStyle: WidgetStatePropertyAll(TextStyle(fontSize: 12)),
              ),
              onSelectionChanged: enabled && onModeChanged != null
                  ? (selection) => onModeChanged!(
                      selection.first
                          ? DubbingMode.subtitleAndDub
                          : DubbingMode.subtitle,
                    )
                  : null,
            ),
          ),
          // "Dublaj" (the spoken line's translation is not shown) is a choice
          // within "Dublaj + Çeviri", not a third mode (Semih, 14 Dec).
          if (mode.speaks)
            SwitchListTile(
              key: const ValueKey('dubbing-hide-translation'),
              contentPadding: const EdgeInsets.only(left: 4),
              dense: true,
              title: Text(
                context.tr('Çeviriyi gösterme'),
                style: const TextStyle(fontSize: 13),
              ),
              subtitle: Text(
                context.tr('Seslendirilen satırın yalnız sesi gelir.'),
                style: const TextStyle(color: _muted, fontSize: 11),
              ),
              value: mode == DubbingMode.dub,
              activeThumbColor: _dubbingColor,
              onChanged: enabled && onModeChanged != null
                  ? (hide) => onModeChanged!(
                      hide ? DubbingMode.dub : DubbingMode.subtitleAndDub,
                    )
                  : null,
            ),
          if (downloading) ...[
            const SizedBox(height: 10),
            LinearProgressIndicator(
              key: const ValueKey('dubbing-download-progress'),
              value: status.progress.clamp(0.0, 1.0),
              minHeight: 4,
              color: _dubbingColor,
            ),
            const SizedBox(height: 6),
            Text(
              context.tr(
                'Dublaj indiriliyor: %{0}. Bitene kadar altyazı çalışır, sonra ses kendiliğinden başlar.',
                [(status.progress * 100).floor()],
              ),
              style: const TextStyle(color: _muted, fontSize: 11),
            ),
          ] else if (needsDownload) ...[
            const SizedBox(height: 10),
            FilledButton.tonalIcon(
              key: const ValueKey('dubbing-download'),
              onPressed: enabled ? onDownload : null,
              icon: const Icon(Icons.download_rounded),
              label: Text(
                status.state == VoicePackState.outdated
                    ? context.tr('Dublajı güncelle ({0} MB)', [
                        voicePackMegabytes(pack.totalBytes),
                      ])
                    : context.tr('Dublajı indir ({0} MB)', [
                        voicePackMegabytes(pack.totalBytes),
                      ]),
              ),
            ),
          ],
          if (message != null) ...[
            const SizedBox(height: 6),
            Text(
              message!,
              style: const TextStyle(color: Color(0xFFFFB74D), fontSize: 11),
            ),
          ],
        ],
      ),
    );
  }
}

/// Ayarlar → Dublaj: how loud the dubbing voice plays, on the TV and on this
/// device. The game's own sound is not changed. "Varsayılana döndür" goes back
/// to [SubtitleSettings.defaultDubbingVolume].
class DubbingVolumeEntry extends StatelessWidget {
  const DubbingVolumeEntry({
    super.key,
    required this.value,
    required this.onChanged,
  });

  final double value;

  /// Null while the settings are loading: the slider is shown disabled.
  final ValueChanged<double>? onChanged;

  @override
  Widget build(BuildContext context) {
    const fallback = SubtitleSettings.defaultDubbingVolume;
    final atDefault = (value - fallback).abs() < 0.005;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SettingsEntry(
          icon: Icons.volume_up_rounded,
          color: _dubbingColor,
          title: context.tr('Dublaj ses seviyesi: %{0}', [
            (value * 100).round(),
          ]),
          subtitle: context.tr(
            '%100 kaydın kendi sesi, üstü sesi yükseltir. Oyunun sesi değişmez.',
          ),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 0, 12, 0),
          child: Slider(
            key: const ValueKey('dubbing-volume'),
            value: value.clamp(0.0, SubtitleSettings.maxDubbingVolume),
            max: SubtitleSettings.maxDubbingVolume,
            divisions: 40,
            activeColor: _dubbingColor,
            onChanged: onChanged,
          ),
        ),
        Align(
          alignment: AlignmentDirectional.centerEnd,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(12, 0, 12, 8),
            child: TextButton.icon(
              key: const ValueKey('dubbing-volume-default'),
              onPressed: onChanged == null || atDefault
                  ? null
                  : () => onChanged!(fallback),
              icon: const Icon(Icons.restart_alt_rounded, size: 18),
              label: Text(
                context.tr('Varsayılana döndür (%{0})', [
                  (fallback * 100).round(),
                ]),
              ),
            ),
          ),
        ),
      ],
    );
  }
}

/// Ayarlar → Dublaj: the game's own sound cannot be changed from here (the
/// PS5 sends it straight to the TV), but most games have their own dialogue
/// volume: turned down, the English voices stay quiet while music and effects
/// stay as they are, and the dubbing stands out (Semih, 16 Dec).
class DubbingDialogueTip extends StatelessWidget {
  const DubbingDialogueTip({super.key});

  @override
  Widget build(BuildContext context) => Padding(
    key: const ValueKey('dubbing-dialogue-tip'),
    padding: const EdgeInsets.fromLTRB(16, 4, 16, 12),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Icon(
          Icons.lightbulb_outline_rounded,
          size: 18,
          color: _dubbingColor,
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Text(
            context.tr(
              'İpucu: oyunun ses ayarlarından yalnız diyalog (konuşma) sesini kıs. Müzik ve efektler aynı kalır, Türkçe dublaj öne çıkar.',
            ),
            style: const TextStyle(color: _muted, fontSize: 12, height: 1.35),
          ),
        ),
      ],
    ),
  );
}
