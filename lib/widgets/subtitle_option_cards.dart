import 'dart:async';

import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../models/subtitle_settings.dart';
import '../screens/tv_app_update_screen.dart';
import '../services/subtitle_presentation.dart';
import '../services/tv_app_update.dart';
import '../services/tv_output_service.dart';

/// The options under the Ayarlar tab's switches: each shows [settings] and
/// reports every change through [onChanged]. They open below their switch
/// while it is on (see SettingsToggleEntry); the switch itself is the row's.

const _accent = Color(0xFF5B97FF);
const _muted = Color(0xFF9FABC6);

Widget _label(String text) => Padding(
  padding: const EdgeInsets.fromLTRB(4, 6, 4, 6),
  child: Text(text, style: const TextStyle(color: _muted, fontSize: 12)),
);

/// A setting the TV draws only from a given TV app version on: while the
/// paired Android TV's app is older, says so and opens the phone's TV app
/// update screen. A TV app before 1.0.8 does not say its version, so it gets
/// the note too; with no Android TV paired there is nothing to say.
class TvVersionNote extends StatelessWidget {
  const TvVersionNote(this.minVersion, {super.key});

  final ({String name, int code}) minVersion;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: TvAppUpdates.instance,
    builder: (context, _) {
      final tv = TvOutputService.instance;
      final code = tv.androidTvAppVersionCode;
      if (tv.kind != TvOutputKind.android ||
          !tv.isConnected ||
          (code != null && code >= minVersion.code)) {
        return const SizedBox.shrink();
      }
      return Padding(
        padding: const EdgeInsets.fromLTRB(4, 2, 4, 4),
        child: Row(
          children: [
            const Icon(Icons.tv_rounded, size: 16, color: Color(0xFFFFC46B)),
            const SizedBox(width: 6),
            Expanded(
              child: Text(
                context.tr(
                  "Çalışması için TV uygulaması en az {0} sürümü olmalı.",
                  [minVersion.name],
                ),
                style: const TextStyle(color: Color(0xFFFFC46B), fontSize: 12),
              ),
            ),
            TextButton.icon(
              key: ValueKey('tv-version-${minVersion.name}'),
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => const TvAppUpdateScreen(),
                ),
              ),
              icon: const Icon(Icons.system_update_tv_rounded, size: 16),
              label: Text(context.tr("Güncelle")),
              style: TextButton.styleFrom(
                foregroundColor: _accent,
                visualDensity: VisualDensity.compact,
                padding: const EdgeInsets.symmetric(horizontal: 6),
                textStyle: const TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ],
        ),
      );
    },
  );
}

/// The Samsung TV app version that draws covers and rich text (receiver.js
/// FEATURES: "covers", "rich").
const samsungCoversMinTvVersion = '1.1.0';

/// What a TV shows of a setting the phone, Android TV and Samsung TV app
/// [samsungCoversMinTvVersion] draw: [feature] is the Samsung receiver's
/// feature it needs ("covers" or "rich"). Null when nothing needs saying:
/// Android TV (see [TvVersionNote]), a Samsung receiver not connected yet
/// (its features are unknown) or one that draws it.
String? smartTvFeatureNote({
  required TvOutputKind kind,
  required bool connected,
  required Set<String> receiverFeatures,
  required String feature,
}) => switch (kind) {
  // The LG app always draws what the phone can send: the phone updates it.
  TvOutputKind.android || TvOutputKind.lgApp => null,
  TvOutputKind.lg => "LG TV'de gösterilmez.",
  TvOutputKind.samsung =>
    connected && !receiverFeatures.contains(feature)
        ? "Samsung TV'de çalışması için TV uygulaması en az {0} sürümü olmalı."
        : null,
};

/// A small note under a setting LG TVs and older Samsung TV apps do not
/// draw, so it is not taken for broken there ([smartTvFeatureNote]).
class SmartTvFeatureNote extends StatelessWidget {
  const SmartTvFeatureNote(this.feature, {super.key});

  /// The Samsung receiver feature the setting needs: "covers" or "rich".
  final String feature;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: TvAppUpdates.instance,
    builder: (context, _) {
      final tv = TvOutputService.instance;
      final note = smartTvFeatureNote(
        kind: tv.kind,
        connected: tv.isConnected,
        receiverFeatures: tv.samsung.receiverFeatures,
        feature: feature,
      );
      if (note == null) return const SizedBox.shrink();
      return Padding(
        key: ValueKey('smart-tv-note-$feature'),
        padding: const EdgeInsets.fromLTRB(4, 2, 4, 4),
        child: Row(
          children: [
            const Icon(Icons.tv_rounded, size: 14, color: _muted),
            const SizedBox(width: 6),
            Expanded(
              child: Text(
                context.tr(note, [samsungCoversMinTvVersion]),
                style: const TextStyle(color: _muted, fontSize: 11),
              ),
            ),
          ],
        ),
      );
    },
  );
}

/// [TvVersionNote] (Android TV) and [SmartTvFeatureNote] (LG, Samsung) of
/// one setting, one under the other; at most one shows, for the chosen TV.
class TvFeatureNotes extends StatelessWidget {
  const TvFeatureNotes(this.minVersion, this.feature, {super.key});

  final ({String name, int code}) minVersion;
  final String feature;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    mainAxisSize: MainAxisSize.min,
    children: [TvVersionNote(minVersion), SmartTvFeatureNote(feature)],
  );
}

/// What the screen text translation covers, each kind its own row with a
/// clear tick. Shown while "Ekran yazıları" is on.
class ScreenTextOptions extends StatelessWidget {
  const ScreenTextOptions({
    super.key,
    required this.settings,
    required this.onChanged,
  });

  final SubtitleSettings settings;
  final ValueChanged<SubtitleSettings> onChanged;

  @override
  Widget build(BuildContext context) {
    Widget kind({
      required Key key,
      required String label,
      required IconData icon,
      required bool selected,
      required SubtitleSettings Function(bool) toggle,
    }) => InkWell(
      key: key,
      borderRadius: BorderRadius.circular(10),
      onTap: () => onChanged(toggle(!selected)),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 4),
        child: Row(
          children: [
            Icon(icon, size: 20, color: selected ? _accent : _muted),
            const SizedBox(width: 12),
            Expanded(
              child: Text(
                label,
                style: TextStyle(
                  fontSize: 14,
                  color: selected ? null : _muted,
                ),
              ),
            ),
            Checkbox(
              value: selected,
              activeColor: _accent,
              checkColor: Colors.black,
              side: const BorderSide(color: _muted, width: 1.5),
              onChanged: (value) => onChanged(toggle(value ?? false)),
            ),
          ],
        ),
      ),
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _label(context.tr("Neler çevrilsin?")),
        kind(
          key: const ValueKey('screen-text-menu'),
          label: context.tr("Menüler (duraklatma, harita, ayarlar)"),
          icon: Icons.menu,
          selected: settings.screenTextMenu,
          toggle: (value) => settings.copyWith(screenTextMenu: value),
        ),
        if (settings.screenTextMenu)
          Padding(
            padding: const EdgeInsetsDirectional.only(start: 32),
            child: SwitchListTile.adaptive(
              key: const ValueKey('screen-text-menu-beside'),
              dense: true,
              contentPadding: const EdgeInsets.symmetric(horizontal: 4),
              activeThumbColor: Colors.white,
              activeTrackColor: const Color(0xFF2B6BF0),
              title: Text(
                context.tr("Menülerde Türkçeyi yanına yaz"),
                style: const TextStyle(fontSize: 13),
              ),
              value: settings.screenTextMenuBeside,
              onChanged: (value) =>
                  onChanged(settings.copyWith(screenTextMenuBeside: value)),
            ),
          ),
        kind(
          key: const ValueKey('screen-text-mission'),
          label: context.tr("Görev ve hedef yazısı"),
          icon: Icons.flag_outlined,
          selected: settings.screenTextMission,
          toggle: (value) => settings.copyWith(screenTextMission: value),
        ),
        kind(
          key: const ValueKey('screen-text-help'),
          label: context.tr("Yardım kutuları ve tuş ipuçları"),
          icon: Icons.help_outline,
          selected: settings.screenTextHelp,
          toggle: (value) => settings.copyWith(screenTextHelp: value),
        ),
        kind(
          key: const ValueKey('screen-text-other'),
          label: context.tr("Diğer ekran yazıları"),
          icon: Icons.text_fields,
          selected: settings.screenTextOther,
          toggle: (value) => settings.copyWith(screenTextOther: value),
        ),
        if (settings.effectiveSubtitleRegions.length > screenTextArea)
          Padding(
            padding: const EdgeInsets.fromLTRB(4, 6, 4, 0),
            child: Text(
              context.tr(
                "En fazla 9 OCR alanıyla çalışır; fazlası olunca ekran yazıları okunmaz.",
              ),
              style: const TextStyle(color: Color(0xFFFFB86B), fontSize: 12),
            ),
          ),
      ],
    );
  }
}

/// Where the GTA 6 phone's translation shows: over each bubble or beside the
/// phone. Shown while "GTA 6 telefonu" is on.
class GtaPhoneOptions extends StatelessWidget {
  const GtaPhoneOptions({
    super.key,
    required this.settings,
    required this.onChanged,
  });

  final SubtitleSettings settings;
  final ValueChanged<SubtitleSettings> onChanged;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      _label(context.tr("Telefon çevirisi nerede gösterilsin?")),
      SegmentedButton<bool>(
        key: const ValueKey('gta-phone-place'),
        segments: [
          ButtonSegment(
            value: false,
            icon: const Icon(Icons.smartphone),
            label: Text(context.tr("Telefonun üzerinde")),
          ),
          ButtonSegment(
            value: true,
            icon: const Icon(Icons.chat_bubble_outline),
            label: Text(context.tr("Telefonun yanında")),
          ),
        ],
        selected: {settings.gtaPhoneBeside},
        showSelectedIcon: false,
        onSelectionChanged: (selection) =>
            onChanged(settings.copyWith(gtaPhoneBeside: selection.first)),
      ),
      // Beside the phone, its notes ("Yeni mesajlar") need TV app 1.0.9.
      if (settings.gtaPhoneBeside)
        const TvVersionNote(gtaPhoneNotesMinTvVersion),
      const SizedBox(height: 4),
    ],
  );
}

/// A fixed colour for names the game writes without one. Shown while
/// "Oyundaki renkler" is on.
class SpeakerColorOptions extends StatelessWidget {
  const SpeakerColorOptions({
    super.key,
    required this.settings,
    required this.onChanged,
  });

  final SubtitleSettings settings;
  final ValueChanged<SubtitleSettings> onChanged;

  @override
  Widget build(BuildContext context) {
    final fixed = settings.speakerFixedColor;
    Widget choice(Color? color) {
      final selected = color == null
          ? fixed == 0
          : fixed != 0 &&
                (fixed & 0x00FFFFFF) == (color.toARGB32() & 0x00FFFFFF);
      return InkWell(
        onTap: () => onChanged(
          settings.copyWith(speakerFixedColor: color?.toARGB32() ?? 0),
        ),
        borderRadius: BorderRadius.circular(24),
        child: Tooltip(
          message: color == null
              ? context.tr("Sabit renk yok")
              : '#${color.toARGB32().toRadixString(16).padLeft(8, '0').substring(2).toUpperCase()}',
          child: Container(
            width: 38,
            height: 38,
            decoration: BoxDecoration(
              color: color ?? Colors.transparent,
              shape: BoxShape.circle,
              border: Border.all(
                color: selected ? Colors.white : Colors.white38,
                width: selected ? 3 : 1,
              ),
            ),
            child: color == null
                ? Icon(
                    Icons.block,
                    color: selected ? Colors.white : Colors.white54,
                    size: 18,
                  )
                : selected
                ? const Icon(Icons.check, color: Colors.black, size: 18)
                : null,
          ),
        ),
      );
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _label(context.tr("Oyunda renksiz yazılan adlar için sabit renk")),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 4),
          child: Wrap(
            spacing: 10,
            runSpacing: 8,
            children: [
              choice(null),
              for (final color in const [
                Color(0xFFFFEB3B),
                Color(0xFF80DEEA),
                Color(0xFFA5D6A7),
                Color(0xFFFFAB91),
                Color(0xFFCE93D8),
              ])
                choice(color),
            ],
          ),
        ),
        TextButton.icon(
          onPressed: () async {
            final color = await showSubtitleColorPicker(
              context,
              fixed == 0 ? const Color(0xFFFFEB3B) : Color(fixed),
            );
            if (color == null) return;
            onChanged(
              settings.copyWith(
                speakerFixedColor: color.withValues(alpha: 1).toARGB32(),
              ),
            );
          },
          icon: Icon(
            Icons.color_lens_outlined,
            color: fixed == 0 ? Colors.white54 : Color(fixed),
          ),
          label: Text(context.tr("Özel ad rengi seç")),
        ),
      ],
    );
  }
}

/// A colour picker sheet (hue, saturation, brightness); null when dismissed.
Future<Color?> showSubtitleColorPicker(BuildContext context, Color initial) {
  var hsv = HSVColor.fromColor(initial);
  Widget slider({
    required String label,
    required double value,
    required double min,
    required double max,
    required Color color,
    required ValueChanged<double> onChanged,
  }) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Text('$label: ${value.toStringAsFixed(2)}'),
      Slider(
        value: value.clamp(min, max),
        min: min,
        max: max,
        activeColor: color,
        onChanged: onChanged,
      ),
    ],
  );
  return showModalBottomSheet<Color>(
    context: context,
    isScrollControlled: true,
    backgroundColor: const Color(0xFF191F34),
    builder: (sheetContext) => StatefulBuilder(
      builder: (context, setSheetState) => SafeArea(
        child: SingleChildScrollView(
          padding: EdgeInsets.fromLTRB(
            20,
            20,
            20,
            20 + MediaQuery.viewInsetsOf(context).bottom,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                context.tr("Renk seç · #{0}", [
                  hsv
                      .toColor()
                      .toARGB32()
                      .toRadixString(16)
                      .padLeft(8, '0')
                      .substring(2)
                      .toUpperCase(),
                ]),
                style: const TextStyle(
                  fontSize: 18,
                  fontWeight: FontWeight.bold,
                ),
              ),
              const SizedBox(height: 14),
              Container(
                height: 58,
                decoration: BoxDecoration(
                  color: hsv.toColor(),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: Colors.white54),
                ),
              ),
              const SizedBox(height: 14),
              slider(
                label: context.tr("Ton"),
                value: hsv.hue,
                min: 0,
                max: 360,
                color: hsv.toColor(),
                onChanged: (value) =>
                    setSheetState(() => hsv = hsv.withHue(value)),
              ),
              slider(
                label: context.tr("Doygunluk"),
                value: hsv.saturation,
                min: 0,
                max: 1,
                color: hsv.toColor(),
                onChanged: (value) =>
                    setSheetState(() => hsv = hsv.withSaturation(value)),
              ),
              slider(
                label: context.tr("Parlaklık"),
                value: hsv.value,
                min: 0,
                max: 1,
                color: hsv.toColor(),
                onChanged: (value) =>
                    setSheetState(() => hsv = hsv.withValue(value)),
              ),
              const SizedBox(height: 8),
              FilledButton.icon(
                onPressed: () => Navigator.pop(sheetContext, hsv.toColor()),
                icon: const Icon(Icons.check),
                label: Text(context.tr("Rengi uygula")),
              ),
            ],
          ),
        ),
      ),
    ),
  );
}
