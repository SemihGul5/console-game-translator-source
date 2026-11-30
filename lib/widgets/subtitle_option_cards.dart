import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../l10n/app_localizations.dart';
import '../models/subtitle_settings.dart';
import '../screens/tv_app_update_screen.dart';
import '../services/subtitle_presentation.dart';
import '../services/tv_app_update.dart';
import '../services/tv_output_service.dart';

/// The options under the Ayarlar tab's switches: each shows [settings] and
/// reports every change through [onChanged]. They open below their switch
/// while it is on (see SettingsToggleEntry); the switch itself is the row's.

const _accent = Color(0xFF36D6BE);
const _muted = Color(0xFF929DB4);
const _warning = Color(0xFFFFB74D);

const _channel = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);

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
              activeThumbColor: _accent,
              activeTrackColor: _accent.withValues(alpha: 0.45),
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
/// "Konuşmacı adları" is on.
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

/// Turkish dubbing (first stage, debug builds only): the voice for unknown
/// characters, a sample, and a note when the phone has no Turkish voice.
/// Shown while "Türkçe seslendirme" is on; the voice is checked on opening.
class TurkishVoiceOptions extends StatefulWidget {
  const TurkishVoiceOptions({
    super.key,
    required this.settings,
    required this.onChanged,
  });

  final SubtitleSettings settings;
  final ValueChanged<SubtitleSettings> onChanged;

  @override
  State<TurkishVoiceOptions> createState() => _TurkishVoiceOptionsState();
}

class _TurkishVoiceOptionsState extends State<TurkishVoiceOptions> {
  /// Whether the last check found no Turkish voice on this phone.
  bool _voiceMissing = false;

  @override
  void initState() {
    super.initState();
    unawaited(_checkVoice());
  }

  Future<void> _checkVoice() async {
    try {
      final status = await _channel.invokeMapMethod<String, Object?>(
        'getTurkishVoiceStatus',
      );
      if (!mounted || status == null) return;
      setState(() => _voiceMissing = status['turkish'] != true);
    } on PlatformException {
      // A phone without a speech engine shows the same note.
      if (mounted) setState(() => _voiceMissing = true);
    } on MissingPluginException {
      // Nothing to check outside the Android app.
    }
  }

  @override
  Widget build(BuildContext context) {
    final settings = widget.settings;
    final female = settings.turkishVoiceUnknownFemale;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (!settings.targetLanguageCode.startsWith('tr'))
          Padding(
            padding: const EdgeInsets.fromLTRB(4, 4, 4, 2),
            child: Text(
              context.tr("Seslendirme yalnız çeviri dili Türkçeyken çalışır."),
              style: const TextStyle(color: _warning, fontSize: 12),
            ),
          ),
        if (_voiceMissing)
          Padding(
            padding: const EdgeInsets.fromLTRB(4, 4, 4, 0),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  context.tr(
                    "Telefonda Türkçe ses bulunamadı. Metin okuma ayarlarından Türkçe ses paketini indir.",
                  ),
                  style: const TextStyle(color: _warning, fontSize: 12),
                ),
                TextButton.icon(
                  onPressed: () => _channel
                      .invokeMethod<bool>('openTurkishVoiceSettings')
                      .catchError((Object _) => false),
                  icon: const Icon(Icons.download_outlined),
                  label: Text(context.tr("Türkçe ses paketini aç")),
                ),
              ],
            ),
          ),
        _label(context.tr("Adı tanınmayan karakterlerin sesi")),
        SizedBox(
          width: double.infinity,
          child: SegmentedButton<bool>(
            segments: [
              ButtonSegment(
                value: false,
                icon: const Icon(Icons.man_outlined),
                label: Text(context.tr("Erkek")),
              ),
              ButtonSegment(
                value: true,
                icon: const Icon(Icons.woman_outlined),
                label: Text(context.tr("Kadın")),
              ),
            ],
            selected: {female},
            showSelectedIcon: false,
            onSelectionChanged: (selection) => widget.onChanged(
              settings.copyWith(turkishVoiceUnknownFemale: selection.first),
            ),
          ),
        ),
        TextButton.icon(
          onPressed: () => _channel
              .invokeMethod<void>('previewTurkishVoice', {'female': female})
              .catchError((Object _) {}),
          icon: const Icon(Icons.volume_up_outlined),
          label: Text(context.tr("Dinle")),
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
    backgroundColor: const Color(0xFF171D30),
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
