import 'package:flutter/material.dart';

/// Whether the "colour speaker names" setting is shown: in every build. Its
/// card says which TV app version draws the colours and links to the website.
const speakerColorsAvailable = true;

/// The first TV app version that draws speaker colours: its settings card
/// asks for a TV app update while the paired TV's app is older. [name] is
/// shown, [code] (the build number) is compared.
const speakerColorsMinTvVersion = (name: '1.0.6', code: 8);

/// The first TV app version that draws covers over the English, which the
/// GTA 6 phone's translation is made of.
const gtaPhoneMinTvVersion = (name: '1.0.5', code: 7);

/// The first TV app version that draws the GTA 6 phone's notes ("Yeni
/// mesajlar") beside the phone as faded, centred text; older TV apps get the
/// chat without them.
const gtaPhoneNotesMinTvVersion = (name: '1.0.9', code: 12);

/// Whether a game library id is GTA 6 ("gta6", "gta6-en-tr"): only then is
/// "GTA 6 telefonunu çevir" offered and used.
bool isGta6GameId(String? id) {
  final value = id?.trim().toLowerCase();
  if (value == null) return false;
  return value == 'gta6' ||
      value.startsWith('gta6-') ||
      value.startsWith('gta6.') ||
      value.startsWith('gta6_');
}

/// "Ekran yazılarını otomatik çevir" draws with the same cover code as the
/// GTA 6 phone (TV app 1.0.5).
const screenTextMinTvVersion = (name: '1.0.5', code: 7);

/// Dublaj on the TV: the voice played by the TV app, and the frosted glass box.
/// Older TV apps keep the voice on the phone and draw no glass. Tried as test
/// builds 1.0.10-1.0.13; the first one on Google Play after 1.0.9 (12) is
/// 1.0.10 (13) and has all of it, so the three steps below open together.
const dubbingMinTvVersion = (name: '1.0.10', code: 13);

/// "Kutup ışığı", and "Arka plan saydamlığı" in the styles with an edge of
/// light: older TV apps draw the first flat and the glossy box at one strength.
const backgroundStyleMinTvVersion = (name: '1.0.12', code: 15);

/// The look of the subtitle box ("Arka plan stili").
enum SubtitleBackgroundStyle {
  flat,

  /// "Parlak kenarlı" (once "Buzlu cam").
  glass,

  /// "Kutup ışığı".
  aurora;

  static SubtitleBackgroundStyle? fromId(Object? id) =>
      values.where((style) => style.name == id).firstOrNull;
}

/// The TV app tells the phone when each dubbing line really starts and ends,
/// so the phone paces the voice by the TV's clock ([dubbingMinTvVersion]).
const dubbingEventsMinTvVersion = dubbingMinTvVersion;

/// The TV app plays the dubbing voice as raw sound the phone decoded and cut:
/// one audio track kept open, so a line starts at once there
/// ([dubbingMinTvVersion]).
const dubbingPcmMinTvVersion = dubbingMinTvVersion;

/// Whether Dublaj (the game's encrypted voice pack, docs/seslendirme/
/// guvenli-paket.tr.md) is offered: the mode choice on the home screen and the
/// Dublaj tab. On in every build since the update that released it (Semih,
/// 17 Dec 2026); the native sides open with it (iOS VoicePackPlayer.available,
/// Android TURKISH_VOICE_AVAILABLE). It is shown only where the catalog has
/// dubbing in the user's language.
const turkishVoiceAvailable = true;

/// What the user chose when starting the translation (shared DubbingMode.kt:
/// the same ids). Each line is decided on its own: in [dub] a line with a pack
/// recording is spoken and its subtitle hidden, a line without one is shown.
enum DubbingMode {
  /// Subtitles only: today's behaviour and the default.
  subtitle('subtitle'),

  /// Subtitles always; a line with a pack recording is also spoken.
  subtitleAndDub('subtitleAndDub'),

  /// A line with a pack recording is spoken instead of shown.
  dub('dub');

  const DubbingMode(this.id);

  final String id;

  bool get speaks => this != DubbingMode.subtitle;

  static DubbingMode? fromId(Object? id) {
    for (final mode in values) {
      if (mode.id == id) return mode;
    }
    return null;
  }
}

const subtitleOcrSamplingRatesHz = <double>[0.25, 0.5, 1, 2, 5, 10, 15, 20];

/// The scan rate of an OCR area added after the first (OCR 2, 3, ...): half of
/// OCR 1's 10 a second, so several areas do not load the phone as much.
const addedOcrRegionSampleRateHz = 5.0;
const subtitleOcrCaptureScales = <double>[1, 1.5, 2];

double normalizeSubtitleOcrCaptureScale(num? value) {
  if (value == null || !value.isFinite) return 1;
  // Older settings allowed 3x. PixelCopy was capped at 1600px, so keep those
  // profiles at the new 2x maximum instead of silently reducing their scale.
  if (value >= 2.5) return 2;
  return subtitleOcrCaptureScales.reduce(
    (a, b) => (a - value).abs() <= (b - value).abs() ? a : b,
  );
}

double normalizeSubtitleSamplingRate(num? value) {
  if (value == null || !value.isFinite) return 10;
  return subtitleOcrSamplingRatesHz.reduce(
    (a, b) => (a - value).abs() <= (b - value).abs() ? a : b,
  );
}

/// All coordinates are fractions of the native video surface, never screen pixels.
@immutable
class NormalizedRect {
  const NormalizedRect({
    required this.left,
    required this.top,
    required this.width,
    required this.height,
  });

  final double left;
  final double top;
  final double width;
  final double height;

  Rect get rect => Rect.fromLTWH(left, top, width, height);

  factory NormalizedRect.fromRect(Rect rect) => NormalizedRect(
    left: rect.left.clamp(0.0, 1.0).toDouble(),
    top: rect.top.clamp(0.0, 1.0).toDouble(),
    width: rect.width.clamp(0.0, 1.0).toDouble(),
    height: rect.height.clamp(0.0, 1.0).toDouble(),
  );

  factory NormalizedRect.fromMap(Object? value, NormalizedRect fallback) {
    if (value is! Map) return fallback;
    double read(String key, double defaultValue) {
      final raw = value[key];
      if (raw is num && raw.isFinite) return raw.toDouble();
      return defaultValue;
    }

    final left = read('left', fallback.left).clamp(0.0, 0.98).toDouble();
    final top = read('top', fallback.top).clamp(0.0, 0.98).toDouble();
    final width = read(
      'width',
      fallback.width,
    ).clamp(0.02, 1.0 - left).toDouble();
    final height = read(
      'height',
      fallback.height,
    ).clamp(0.02, 1.0 - top).toDouble();
    return NormalizedRect(left: left, top: top, width: width, height: height);
  }

  Map<String, double> toMap() => {
    'left': left,
    'top': top,
    'width': width,
    'height': height,
  };
}

/// Where OCR area 1 starts: centred at the bottom (the subtitle strip).
/// x 0.21-0.79 holds the widest GTA 6 subtitle lines measured (0.221-0.776)
/// and stops where the text of the second area (the bottom-right corner) begins.
/// From y 0.76: with three speakers at once the top line starts at about 0.775,
/// and from 0.78 it was cut ("Lourists: Yo, youre tuckin", iPad, 23 Dec 2026).
const defaultOcrRegion = NormalizedRect(
  left: 0.21,
  top: 0.76,
  width: 0.58,
  height: 0.24,
);

/// Where a newly added OCR area starts: the second in the bottom-right corner
/// (a phone), the third in the top-left corner (notices, tips), later ones in
/// the middle above the subtitles.
NormalizedRect defaultAddedOcrRegion(int index) => switch (index) {
  // From x 0.775, right of the widest subtitles: GTA 6's notifications start
  // left of 0.79, where their first letters were cut ("ley Lu" for "Hey Lu",
  // iPad, 23 Dec 2026).
  1 => const NormalizedRect(left: 0.775, top: 0.72, width: 0.225, height: 0.28),
  2 => const NormalizedRect(left: 0.0, top: 0.0, width: 0.328, height: 0.20),
  _ => const NormalizedRect(left: 0.28, top: 0.72, width: 0.44, height: 0.12),
};

@immutable
class SubtitleSettings {
  const SubtitleSettings({
    this.ocrRegion = defaultOcrRegion,
    this.ocrRegions = const [],
    this.subtitleBounds = defaultOcrRegion,
    this.subtitleRegions = const [],
    this.subtitleStyles = const [],
    this.ocrRegionSettings = const [],
    this.sourceLanguageCode = 'en',
    this.targetLanguageCode = 'tr',
    this.sampleRateHz = 10,
    this.ocrPreprocessingMode = 0,
    this.ocrPreprocessingModes = const [],
    this.ocrDialogueFilter = false,
    this.ocrDialogueFilters = const [],
    this.ocrCaptureScale = 1,
    this.holdSeconds = 2.5,
    this.autoHideAfterSeconds = 2,
    this.backgroundColor = 0xFF000000,
    this.backgroundOpacity = 1,
    this.textColor = 0xFFFFFFFF,
    this.fontSize = 22,
    this.useGameFont = true,
    this.centered = true,
    this.bold = false,
    this.backgroundFitToText = true,
    this.speakerNames = true,
    this.speakerColors = false,
    this.speakerFixedColor = 0,
    this.dubbingMode,
    this.backgroundStyle = SubtitleBackgroundStyle.flat,
    this.coverVoicedLines = false,
    this.dubbingAudioOnTv = true,
    this.dubbingVolume = defaultDubbingVolume,
    this.gtaPhone = true,
    this.gtaPhoneChosen = false,
    this.gtaPhoneBeside = false,
    this.screenText = false,
    this.screenTextMission = true,
    this.screenTextHelp = true,
    this.screenTextOther = true,
    this.screenTextMenu = true,
    this.screenTextMenuBeside = false,
    this.gameOcrState = '',
  });

  final NormalizedRect ocrRegion;
  final List<NormalizedRect> ocrRegions;

  List<NormalizedRect> get effectiveOcrRegions =>
      ocrRegions.isEmpty ? <NormalizedRect>[ocrRegion] : ocrRegions;
  final NormalizedRect subtitleBounds;
  final List<NormalizedRect> subtitleRegions;
  final List<SubtitleAppearance> subtitleStyles;
  final List<OcrRegionSettings> ocrRegionSettings;
  List<NormalizedRect> get effectiveSubtitleRegions => subtitleRegions.isEmpty
      ? <NormalizedRect>[subtitleBounds]
      : subtitleRegions;
  final String sourceLanguageCode;
  final String targetLanguageCode;

  TextDirection get subtitleTextDirection =>
      const {
        'ae',
        'ar',
        'dv',
        'fa',
        'he',
        'ks',
        'ps',
        'sd',
        'ug',
        'ur',
        'yi',
      }.contains(targetLanguageCode.split('-').first)
      ? TextDirection.rtl
      : TextDirection.ltr;

  final double sampleRateHz;

  /// 0 = original, 1 = grayscale/contrast, 2 = adaptive threshold.
  final int ocrPreprocessingMode;

  /// Optional filter override for each OCR region, in region order.
  final List<int> ocrPreprocessingModes;
  List<int> get effectiveOcrPreprocessingModes => effectiveOcrSettings
      .map((settings) => settings.ocrPreprocessingMode.clamp(0, 9))
      .toList();
  int ocrPreprocessingModeFor(int index) =>
      index >= 0 && index < effectiveOcrRegions.length
      ? effectiveOcrPreprocessingModes[index]
      : ocrPreprocessingMode;

  /// Optional dialogue-only recognition per OCR region; disabled by default.
  final bool ocrDialogueFilter;
  final List<bool> ocrDialogueFilters;
  List<bool> get effectiveOcrDialogueFilters => effectiveOcrSettings
      .map((settings) => settings.ocrDialogueFilter)
      .toList();
  bool ocrDialogueFilterFor(int index) =>
      index >= 0 && index < effectiveOcrRegions.length
      ? effectiveOcrDialogueFilters[index]
      : ocrDialogueFilter;

  final double ocrCaptureScale;
  final double holdSeconds;
  bool get autoHideEnabled => true;
  final double autoHideAfterSeconds;
  final int backgroundColor;

  /// Background opacity, independent of the ARGB color's alpha byte.
  /// 0.0 is invisible; 1.0 is fully opaque.
  final double backgroundOpacity;
  int get effectiveBackgroundColor => Color(
    backgroundColor,
  ).withValues(alpha: backgroundOpacity.clamp(0.0, 1.0)).toARGB32();
  final int textColor;
  final double fontSize;

  /// A personal preference; selecting/reloading a game must not overwrite it.
  final bool useGameFont;
  final bool centered;
  final bool bold;
  final bool backgroundFitToText;

  /// "Lucia:" in front of what she says, as the game shows it. Off: subtitle
  /// areas show only the words; dubbing still knows who speaks.
  final bool speakerNames;

  /// Speaker names ("Lucia:") in the colour the game paints them in. Off by
  /// default: no frame is sampled and every name keeps the text colour.
  final bool speakerColors;

  /// With [speakerColors] on: the colour (ARGB) of names the game writes
  /// without one. 0: such names keep the text colour.
  final int speakerFixedColor;

  /// The mode the user chose on the home screen ("Altyazı", "Altyazı +
  /// Dublaj", "Dublaj"); null until they choose one: a game whose pack is on
  /// the phone then uses [DubbingMode.subtitleAndDub], any other subtitles
  /// ([effectiveDubbingMode]). The old "Türkçe seslendirme" switch, when it was
  /// on, counts as [DubbingMode.subtitleAndDub].
  final DubbingMode? dubbingMode;

  /// The look of the subtitle box, in every mode.
  final SubtitleBackgroundStyle backgroundStyle;

  /// Dublaj: a spoken line's place is covered with the frosted glass box,
  /// empty, so the game's English line is not readable ("Dublaj" mode hides
  /// the Turkish line; without this its English stays visible). Lines that
  /// are not spoken (menus, documents) are shown as usual.
  final bool coverVoicedLines;

  /// "Dublaj sesi TV'den gelsin": with an Android TV app that plays it
  /// ([dubbingMinTvVersion]), the dubbing voice comes from the TV; off, or
  /// without such a TV, from this device. On by default.
  final bool dubbingAudioOnTv;

  /// The dubbing voice's loudness, on the TV and on this device; the game's
  /// own sound is not changed. 1 is the recording as it is (the default and
  /// "Varsayılana döndür"); up to [maxDubbingVolume] makes it louder than the
  /// recording (Semih, 17 Dec: 100 % was not enough over the game).
  final double dubbingVolume;
  static const defaultDubbingVolume = 1.0;
  static const maxDubbingVolume = 2.0;

  /// The mode in use for a game; [packReady]: its voice pack is on the phone.
  DubbingMode effectiveDubbingMode({required bool packReady}) =>
      dubbingMode ??
      (packReady ? DubbingMode.subtitleAndDub : DubbingMode.subtitle);

  /// "GTA 6 telefonunu çevir": the in-game phone's messages are translated
  /// bubble by bubble. On by default, but it only works while GTA 6 is the
  /// game selected in the game library (the phone app decides that).
  final bool gtaPhone;

  /// The user set [gtaPhone] themselves: their choice stays. Until then the
  /// Ayarlar switch shows it on only once GTA 6 is downloaded
  /// ([gtaPhoneShown]); the phone app reads it only while GTA 6 is selected.
  final bool gtaPhoneChosen;

  /// What the "GTA 6 telefonu" switch shows; [gta6Downloaded]: GTA 6 is in
  /// the user's library.
  bool gtaPhoneShown({required bool gta6Downloaded}) =>
      gtaPhoneChosen ? gtaPhone : gta6Downloaded;

  /// With [gtaPhone] on: the translated chat stands beside the phone
  /// ("Telefonun yanında") instead of over its bubbles (the default).
  final bool gtaPhoneBeside;

  /// "Ekran yazılarını otomatik çevir": screen text outside the user's OCR
  /// areas (objectives, help boxes and prompts, other labels) is read over
  /// the whole frame and drawn translated over the English. Off by default,
  /// for every game.
  final bool screenText;

  /// Kinds of screen text translated while [screenText] is on.
  final bool screenTextMission;
  final bool screenTextHelp;
  final bool screenTextOther;

  /// Game menus (pause menu, map, settings): while one is up the whole screen
  /// is translated and the OCR areas wait.
  final bool screenTextMenu;

  /// "Menülerde Türkçeyi yanına yaz": a menu label's translation stands next
  /// to its English instead of over it, where there is room.
  final bool screenTextMenuBeside;

  /// Which game the OCR areas belong to and the areas kept for the other games
  /// (JSON, game_ocr_areas.dart); empty until a game was chosen.
  final String gameOcrState;

  bool get screenTextActive =>
      screenText &&
      (screenTextMission ||
          screenTextHelp ||
          screenTextMenu ||
          screenTextOther);

  SubtitleAppearance get appearance => SubtitleAppearance(
    backgroundColor: backgroundColor,
    backgroundOpacity: backgroundOpacity,
    textColor: textColor,
    fontSize: fontSize,
    useGameFont: useGameFont,
    centered: centered,
    bold: bold,
    backgroundFitToText: backgroundFitToText,
  );

  List<SubtitleAppearance> get effectiveSubtitleStyles => List.generate(
    effectiveSubtitleRegions.length,
    (index) =>
        index < subtitleStyles.length ? subtitleStyles[index] : appearance,
  );

  SubtitleSettings settingsForSubtitle(int index) =>
      effectiveSubtitleStyles[index].applyTo(this);

  List<OcrRegionSettings> get effectiveOcrSettings => List.generate(
    effectiveOcrRegions.length,
    (index) => index < ocrRegionSettings.length
        ? ocrRegionSettings[index]
        : OcrRegionSettings(
            sampleRateHz: sampleRateHz,
            ocrPreprocessingMode: index < ocrPreprocessingModes.length
                ? ocrPreprocessingModes[index]
                : ocrPreprocessingMode,
            ocrDialogueFilter: index < ocrDialogueFilters.length
                ? ocrDialogueFilters[index]
                : ocrDialogueFilter,
            ocrCaptureScale: ocrCaptureScale,
            holdSeconds: holdSeconds,
            autoHideAfterSeconds: autoHideAfterSeconds,
          ),
  );

  /// True when OCR 1 draws its translations over the English subtitle.
  bool get coversEnglishSubtitle => coversEnglishFor(0);

  /// True when OCR area [index] draws its translations over the English it
  /// read instead of in subtitle area [index]'s fixed box.
  bool coversEnglishFor(int index) {
    final settings = effectiveOcrSettings;
    return index >= 0 &&
        index < settings.length &&
        settings[index].coverEnglishSubtitle;
  }

  /// True when area [index]'s covers take the game's own colours: the colours
  /// chosen for it are then not used. Never the first area (the subtitles).
  bool takesGameColours(int index) =>
      index > 0 &&
      coversEnglishFor(index) &&
      effectiveOcrSettings[index].coverGameColours;

  /// True when area [index]'s covers are written at the English text's own size:
  /// the size chosen for it would only cap them. A subtitle strip (wide and
  /// centred: isSubtitleShapedRegion in SceneTextFilter.kt) keeps the chosen size.
  bool takesEnglishSize(int index) {
    if (index <= 0 || !coversEnglishFor(index)) return false;
    final area = effectiveOcrRegions[index];
    return area.width < 0.40 ||
        (area.left + area.width / 2 - 0.5).abs() > 0.15;
  }

  /// Area [index]'s look as its translations are drawn, here and on the TV: at
  /// the English size, a small size chosen earlier caps nothing any more.
  SubtitleSettings drawnSettingsFor(int index) {
    final settings = settingsForSubtitle(index);
    return takesEnglishSize(index) && settings.fontSize < englishSizeCap
        ? settings.copyWith(fontSize: englishSizeCap)
        : settings;
  }

  /// The largest size a cover written at the English text's size may have.
  static const englishSizeCap = 40.0;

  /// True when at least one OCR area draws over the English.
  bool get coversAnyEnglish =>
      effectiveOcrSettings.any((settings) => settings.coverEnglishSubtitle);

  /// Puts every subtitle area that follows its OCR area back onto it.
  SubtitleSettings withFollowingSubtitles() {
    final ocr = effectiveOcrRegions;
    final settings = effectiveOcrSettings;
    final subtitles = List<NormalizedRect>.of(effectiveSubtitleRegions);
    var changed = false;
    for (var index = 0; index < ocr.length && index < subtitles.length; index++) {
      if (index >= settings.length || !settings[index].subtitleFollowsOcr) {
        continue;
      }
      final from = ocr[index];
      final to = subtitles[index];
      if (from.left == to.left &&
          from.top == to.top &&
          from.width == to.width &&
          from.height == to.height) {
        continue;
      }
      subtitles[index] = from;
      changed = true;
    }
    return changed
        ? copyWith(subtitleBounds: subtitles.first, subtitleRegions: subtitles)
        : this;
  }

  /// Turns following on or off for the given areas, then lines them up.
  SubtitleSettings withSubtitleFollowing(Map<int, bool> follows) {
    final values = effectiveOcrSettings;
    var changed = false;
    follows.forEach((index, follow) {
      if (index < 0 || index >= values.length) return;
      if (values[index].subtitleFollowsOcr == follow) return;
      values[index] = values[index].copyWith(subtitleFollowsOcr: follow);
      changed = true;
    });
    if (!changed) return withFollowingSubtitles();
    return copyWith(ocrRegionSettings: values).withFollowingSubtitles();
  }

  SubtitleSettings withSubtitleStyle(int index, SubtitleSettings settings) {
    final styles = effectiveSubtitleStyles;
    styles[index] = settings.appearance;
    return styles.first.applyTo(this).copyWith(subtitleStyles: styles);
  }

  SubtitleSettings withOcrSettings(int index, OcrRegionSettings settings) {
    final values = effectiveOcrSettings;
    values[index] = settings;
    final first = values.first;
    return copyWith(
      ocrRegionSettings: values,
      sampleRateHz: first.sampleRateHz,
      ocrCaptureScale: first.ocrCaptureScale,
      holdSeconds: first.holdSeconds,
      autoHideAfterSeconds: first.autoHideAfterSeconds,
      ocrPreprocessingMode: first.ocrPreprocessingMode,
      ocrDialogueFilter: first.ocrDialogueFilter,
      ocrPreprocessingModes: values.map((s) => s.ocrPreprocessingMode).toList(),
      ocrDialogueFilters: values.map((s) => s.ocrDialogueFilter).toList(),
    );
  }

  SubtitleSettings copyWith({
    NormalizedRect? ocrRegion,
    List<NormalizedRect>? ocrRegions,
    NormalizedRect? subtitleBounds,
    List<NormalizedRect>? subtitleRegions,
    List<SubtitleAppearance>? subtitleStyles,
    List<OcrRegionSettings>? ocrRegionSettings,
    String? sourceLanguageCode,
    String? targetLanguageCode,
    double? sampleRateHz,
    int? ocrPreprocessingMode,
    List<int>? ocrPreprocessingModes,
    bool? ocrDialogueFilter,
    List<bool>? ocrDialogueFilters,
    double? ocrCaptureScale,
    double? holdSeconds,
    double? autoHideAfterSeconds,
    int? backgroundColor,
    double? backgroundOpacity,
    int? textColor,
    double? fontSize,
    bool? useGameFont,
    bool? centered,
    bool? bold,
    bool? backgroundFitToText,
    bool? speakerNames,
    bool? speakerColors,
    int? speakerFixedColor,
    DubbingMode? dubbingMode,
    SubtitleBackgroundStyle? backgroundStyle,
    bool? coverVoicedLines,
    bool? dubbingAudioOnTv,
    double? dubbingVolume,
    bool? gtaPhone,
    bool? gtaPhoneChosen,
    bool? gtaPhoneBeside,
    bool? screenText,
    bool? screenTextMission,
    bool? screenTextHelp,
    bool? screenTextOther,
    bool? screenTextMenu,
    bool? screenTextMenuBeside,
    String? gameOcrState,
  }) => SubtitleSettings(
    ocrRegion: ocrRegion ?? this.ocrRegion,
    ocrRegions: ocrRegions ?? this.ocrRegions,
    subtitleBounds:
        subtitleBounds ??
        (subtitleRegions != null && subtitleRegions.isNotEmpty
            ? subtitleRegions.first
            : this.subtitleBounds),
    subtitleRegions: subtitleRegions ?? this.subtitleRegions,
    subtitleStyles: subtitleStyles ?? this.subtitleStyles,
    ocrRegionSettings: ocrRegionSettings ?? this.ocrRegionSettings,
    sourceLanguageCode: sourceLanguageCode ?? this.sourceLanguageCode,
    targetLanguageCode: targetLanguageCode ?? this.targetLanguageCode,
    sampleRateHz: sampleRateHz ?? this.sampleRateHz,
    ocrPreprocessingMode: ocrPreprocessingMode ?? this.ocrPreprocessingMode,
    ocrPreprocessingModes: ocrPreprocessingModes ?? this.ocrPreprocessingModes,
    ocrDialogueFilter: ocrDialogueFilter ?? this.ocrDialogueFilter,
    ocrDialogueFilters: ocrDialogueFilters ?? this.ocrDialogueFilters,
    ocrCaptureScale: ocrCaptureScale ?? this.ocrCaptureScale,
    holdSeconds: holdSeconds ?? this.holdSeconds,
    autoHideAfterSeconds: autoHideAfterSeconds ?? this.autoHideAfterSeconds,
    backgroundColor: backgroundColor ?? this.backgroundColor,
    backgroundOpacity: backgroundOpacity ?? this.backgroundOpacity,
    textColor: textColor ?? this.textColor,
    fontSize: fontSize ?? this.fontSize,
    useGameFont: useGameFont ?? this.useGameFont,
    centered: centered ?? this.centered,
    bold: bold ?? this.bold,
    backgroundFitToText: backgroundFitToText ?? this.backgroundFitToText,
    speakerNames: speakerNames ?? this.speakerNames,
    speakerColors: speakerColors ?? this.speakerColors,
    speakerFixedColor: speakerFixedColor ?? this.speakerFixedColor,
    dubbingMode: dubbingMode ?? this.dubbingMode,
    backgroundStyle: backgroundStyle ?? this.backgroundStyle,
    coverVoicedLines: coverVoicedLines ?? this.coverVoicedLines,
    dubbingAudioOnTv: dubbingAudioOnTv ?? this.dubbingAudioOnTv,
    dubbingVolume: dubbingVolume ?? this.dubbingVolume,
    gtaPhone: gtaPhone ?? this.gtaPhone,
    gtaPhoneChosen: gtaPhoneChosen ?? this.gtaPhoneChosen,
    gtaPhoneBeside: gtaPhoneBeside ?? this.gtaPhoneBeside,
    screenText: screenText ?? this.screenText,
    screenTextMission: screenTextMission ?? this.screenTextMission,
    screenTextHelp: screenTextHelp ?? this.screenTextHelp,
    screenTextOther: screenTextOther ?? this.screenTextOther,
    screenTextMenu: screenTextMenu ?? this.screenTextMenu,
    screenTextMenuBeside: screenTextMenuBeside ?? this.screenTextMenuBeside,
    gameOcrState: gameOcrState ?? this.gameOcrState,
  );

  factory SubtitleSettings.fromMap(Object? value) {
    final defaults = const SubtitleSettings();
    if (value is! Map) return defaults;
    final region = NormalizedRect.fromMap(
      value['ocrRegion'],
      defaults.ocrRegion,
    );
    final regionsValue = value['ocrRegions'];
    final regions = regionsValue is List
        ? regionsValue
              .map((entry) => NormalizedRect.fromMap(entry, region))
              .toList()
        : <NormalizedRect>[];
    final subtitle = NormalizedRect.fromMap(
      value['subtitleBounds'],
      defaults.subtitleBounds,
    );
    final subtitleRegionsValue = value['subtitleRegions'];
    final subtitleRegions = subtitleRegionsValue is List
        ? subtitleRegionsValue
              .map((entry) => NormalizedRect.fromMap(entry, subtitle))
              .toList()
        : <NormalizedRect>[];
    final rate = value['sampleRateHz'];
    final hold = value['holdSeconds'];
    final autoHideAfter = value['autoHideAfterSeconds'];
    final font = value['fontSize'];
    final bg = value['backgroundColor'];
    final fg = value['textColor'];
    final preprocessingModesValue = value['ocrPreprocessingModes'];
    final preprocessingModes = preprocessingModesValue is List
        ? preprocessingModesValue
              .whereType<num>()
              .map((mode) => mode.round().clamp(0, 9))
              .take(12)
              .toList()
        : <int>[];
    final dialogueFilterFallback = value['ocrDialogueFilter'] is bool
        ? value['ocrDialogueFilter'] as bool
        : false;
    final dialogueFiltersValue = value['ocrDialogueFilters'];
    final dialogueFilters = dialogueFiltersValue is List
        ? dialogueFiltersValue
              .map((filter) => filter is bool ? filter : dialogueFilterFallback)
              .take(12)
              .toList()
        : <bool>[];
    return SubtitleSettings(
      ocrRegion: region,
      ocrRegions: regions,
      subtitleBounds: subtitle,
      subtitleRegions: subtitleRegions,
      subtitleStyles: value['subtitleStyles'] is List
          ? (value['subtitleStyles'] as List)
                .take(12)
                .map(SubtitleAppearance.fromMap)
                .toList()
          : const [],
      ocrRegionSettings: value['ocrRegionSettings'] is List
          ? (value['ocrRegionSettings'] as List)
                .take(12)
                .map(OcrRegionSettings.fromMap)
                .toList()
          : const [],
      sourceLanguageCode: value['sourceLanguageCode'] is String
          ? value['sourceLanguageCode'] as String
          : 'en',
      targetLanguageCode: value['targetLanguageCode'] is String
          ? value['targetLanguageCode'] as String
          : 'tr',
      sampleRateHz: normalizeSubtitleSamplingRate(rate is num ? rate : null),
      ocrPreprocessingMode: value['ocrPreprocessingMode'] is num
          ? (value['ocrPreprocessingMode'] as num).round().clamp(0, 9)
          : 0,
      ocrPreprocessingModes: preprocessingModes,
      ocrDialogueFilter: dialogueFilterFallback,
      ocrDialogueFilters: dialogueFilters,
      ocrCaptureScale: normalizeSubtitleOcrCaptureScale(
        value['ocrCaptureScale'] is num
            ? value['ocrCaptureScale'] as num
            : null,
      ),
      holdSeconds: hold is num ? hold.toDouble().clamp(0, 10).toDouble() : 2.5,
      autoHideAfterSeconds: autoHideAfter is num
          ? autoHideAfter.toDouble().clamp(0.5, 30).toDouble()
          : 2,
      backgroundColor: bg is num ? bg.toInt() : defaults.backgroundColor,
      backgroundOpacity: value['backgroundOpacity'] is num
          ? (value['backgroundOpacity'] as num)
                .toDouble()
                .clamp(0.0, 1.0)
                .toDouble()
          : bg is num
          ? Color(bg.toInt()).a
          : defaults.backgroundOpacity,
      textColor: fg is num ? fg.toInt() : defaults.textColor,
      fontSize: font is num ? font.toDouble().clamp(4, 64).toDouble() : 22,
      useGameFont: value['useGameFont'] is bool
          ? value['useGameFont'] as bool
          : true,
      centered: value['centered'] is bool ? value['centered'] as bool : true,
      bold: value['bold'] is bool ? value['bold'] as bool : false,
      backgroundFitToText: value['backgroundFitToText'] is bool
          ? value['backgroundFitToText'] as bool
          : defaults.backgroundFitToText,
      speakerNames: value['speakerNames'] != false,
      speakerColors: value['speakerColors'] == true,
      speakerFixedColor: value['speakerFixedColor'] is num
          ? (value['speakerFixedColor'] as num).toInt() & 0xFFFFFFFF
          : 0,
      dubbingMode:
          DubbingMode.fromId(value['dubbingMode']) ??
          (value['turkishVoice'] == true ? DubbingMode.subtitleAndDub : null),
      // App 1.3 saved only whether it was "Parlak kenarlı".
      backgroundStyle:
          SubtitleBackgroundStyle.fromId(value['backgroundStyle']) ??
          (value['backgroundGlass'] == true
              ? SubtitleBackgroundStyle.glass
              : SubtitleBackgroundStyle.flat),
      // "Seslendirilen satırları boş kutuyla kapat" was removed (14 Dec): a
      // saved choice no longer applies.
      coverVoicedLines: false,
      dubbingAudioOnTv: value['dubbingAudioOnTv'] != false,
      dubbingVolume: value['dubbingVolume'] is num
          ? (value['dubbingVolume'] as num)
                .toDouble()
                .clamp(0.0, maxDubbingVolume)
                .toDouble()
          : defaultDubbingVolume,
      // Not chosen by the user: on (it only works while GTA 6 is selected, which
      // needs it downloaded), whatever the old default saved.
      gtaPhone: value['gtaPhoneChosen'] == true && value['gtaPhone'] is bool
          ? value['gtaPhone'] as bool
          : true,
      gtaPhoneChosen: value['gtaPhoneChosen'] == true,
      gtaPhoneBeside: value['gtaPhoneBeside'] == true,
      screenText: value['screenText'] == true,
      screenTextMission: value['screenTextMission'] != false,
      screenTextHelp: value['screenTextHelp'] != false,
      screenTextOther: value['screenTextOther'] != false,
      screenTextMenu: value['screenTextMenu'] != false,
      screenTextMenuBeside: value['screenTextMenuBeside'] == true,
      gameOcrState: value['gameOcrState'] is String
          ? value['gameOcrState'] as String
          : '',
    );
  }

  Map<String, Object> toMap() => {
    'ocrRegion': ocrRegion.toMap(),
    'ocrRegions': effectiveOcrRegions.map((rect) => rect.toMap()).toList(),
    'subtitleBounds': effectiveSubtitleRegions.first.toMap(),
    'subtitleRegions': effectiveSubtitleRegions
        .map((rect) => rect.toMap())
        .toList(),
    'subtitleStyles': effectiveSubtitleStyles.map((s) => s.toMap()).toList(),
    'ocrRegionSettings': effectiveOcrSettings.map((s) => s.toMap()).toList(),
    // Older Android and TV builds still read this field.
    'enabled': true,
    'sourceLanguageCode': sourceLanguageCode,
    'targetLanguageCode': targetLanguageCode,
    'sampleRateHz': sampleRateHz,
    'ocrPreprocessingMode': ocrPreprocessingMode,
    'ocrPreprocessingModes': effectiveOcrPreprocessingModes,
    'ocrDialogueFilter': ocrDialogueFilter,
    'ocrDialogueFilters': effectiveOcrDialogueFilters,
    'ocrCaptureScale': ocrCaptureScale,
    'holdSeconds': holdSeconds,
    'autoHideEnabled': true,
    'autoHideAfterSeconds': autoHideAfterSeconds,
    'backgroundColor': effectiveBackgroundColor,
    'backgroundOpacity': backgroundOpacity.clamp(0.0, 1.0),
    'textColor': textColor,
    'fontSize': fontSize,
    'useGameFont': useGameFont,
    'centered': centered,
    'bold': bold,
    'backgroundFitToText': backgroundFitToText,
    'speakerNames': speakerNames,
    'speakerColors': speakerColors,
    'speakerFixedColor': speakerFixedColor,
    'backgroundStyle': backgroundStyle.name,
    'backgroundGlass': backgroundStyle == SubtitleBackgroundStyle.glass,
    'coverVoicedLines': coverVoicedLines,
    'dubbingAudioOnTv': dubbingAudioOnTv,
    'dubbingVolume': dubbingVolume.clamp(0.0, maxDubbingVolume),
    // [dubbingMode] is not saved with the rest: screens save their own copies
    // of these settings, and an older copy put back a mode chosen since (10 Dec
    // iPad test). The mode is saved only when chosen, with the voice pack
    // (VoicePackService.activate -> setVoicePack).
    'gtaPhone': gtaPhone,
    'gtaPhoneChosen': gtaPhoneChosen,
    'gtaPhoneBeside': gtaPhoneBeside,
    'screenText': screenText,
    'screenTextMission': screenTextMission,
    'screenTextHelp': screenTextHelp,
    'screenTextOther': screenTextOther,
    'screenTextMenu': screenTextMenu,
    'screenTextMenuBeside': screenTextMenuBeside,
    'gameOcrState': gameOcrState,
  };
}

@immutable
class SubtitleAppearance {
  const SubtitleAppearance({
    this.backgroundColor = 0xFF000000,
    this.backgroundOpacity = 1,
    this.textColor = 0xFFFFFFFF,
    this.fontSize = 22,
    this.useGameFont = true,
    this.centered = true,
    this.bold = false,
    this.backgroundFitToText = true,
  });

  final int backgroundColor;
  final double backgroundOpacity;
  final int textColor;
  final double fontSize;
  final bool useGameFont;
  final bool centered;
  final bool bold;
  final bool backgroundFitToText;

  SubtitleAppearance copyWith({
    int? backgroundColor,
    double? backgroundOpacity,
    int? textColor,
    double? fontSize,
    bool? useGameFont,
    bool? centered,
    bool? bold,
    bool? backgroundFitToText,
  }) => SubtitleAppearance(
    backgroundColor: backgroundColor ?? this.backgroundColor,
    backgroundOpacity: backgroundOpacity ?? this.backgroundOpacity,
    textColor: textColor ?? this.textColor,
    fontSize: fontSize ?? this.fontSize,
    useGameFont: useGameFont ?? this.useGameFont,
    centered: centered ?? this.centered,
    bold: bold ?? this.bold,
    backgroundFitToText: backgroundFitToText ?? this.backgroundFitToText,
  );

  SubtitleSettings applyTo(SubtitleSettings settings) => settings.copyWith(
    backgroundColor: backgroundColor,
    backgroundOpacity: backgroundOpacity,
    textColor: textColor,
    fontSize: fontSize,
    useGameFont: useGameFont,
    centered: centered,
    bold: bold,
    backgroundFitToText: backgroundFitToText,
  );

  factory SubtitleAppearance.fromMap(Object? value) {
    final map = value is Map ? value : const <String, Object>{};
    return SubtitleAppearance(
      backgroundColor: _regionNumber(
        map['backgroundColor'],
        0xFF000000,
      ).toInt(),
      backgroundOpacity: _regionNumber(
        map['backgroundOpacity'],
        ((_regionNumber(map['backgroundColor'], 0xFF000000).toInt() >> 24) &
                255) /
            255,
      ).clamp(0.0, 1.0).toDouble(),
      textColor: _regionNumber(map['textColor'], 0xFFFFFFFF).toInt(),
      fontSize: _regionNumber(map['fontSize'], 22).clamp(4, 64).toDouble(),
      useGameFont: map['useGameFont'] is bool
          ? map['useGameFont'] as bool
          : true,
      centered: map['centered'] is bool ? map['centered'] as bool : true,
      bold: map['bold'] is bool ? map['bold'] as bool : false,
      backgroundFitToText: map['backgroundFitToText'] is bool
          ? map['backgroundFitToText'] as bool
          : true,
    );
  }

  Map<String, Object> toMap() => {
    'backgroundColor': backgroundColor,
    'backgroundOpacity': backgroundOpacity,
    'textColor': textColor,
    'fontSize': fontSize,
    'useGameFont': useGameFont,
    'centered': centered,
    'bold': bold,
    'backgroundFitToText': backgroundFitToText,
  };
}

@immutable
class OcrRegionSettings {
  const OcrRegionSettings({
    this.sampleRateHz = 10,
    this.ocrPreprocessingMode = 0,
    this.ocrDialogueFilter = false,
    this.ocrCaptureScale = 1,
    this.holdSeconds = 2.5,
    this.autoHideAfterSeconds = 2,
    this.coverEnglishSubtitle = true,
    this.coverGameColours = true,
    this.subtitleFollowsOcr = false,
  });

  final double sampleRateHz;
  final int ocrPreprocessingMode;
  final bool ocrDialogueFilter;
  final double ocrCaptureScale;
  final double holdSeconds;
  final double autoHideAfterSeconds;

  /// Draws each translation directly over the English text it came from
  /// instead of in the fixed subtitle box. Every OCR area has its own switch;
  /// a row of button prompts is covered label by label.
  final bool coverEnglishSubtitle;

  /// Those covers take the colour behind the English and of its letters, as
  /// the whole screen's do, instead of the area's own. For areas after the
  /// first (a mission box, a prompt), on unless switched off; subtitles keep the
  /// player's look.
  final bool coverGameColours;

  /// The subtitle area with the same number sits exactly on this OCR area and
  /// moves with it. Set for areas added later; moving the subtitle area by hand
  /// turns it off.
  final bool subtitleFollowsOcr;

  OcrRegionSettings copyWith({
    double? sampleRateHz,
    int? ocrPreprocessingMode,
    bool? ocrDialogueFilter,
    double? ocrCaptureScale,
    double? holdSeconds,
    double? autoHideAfterSeconds,
    bool? coverEnglishSubtitle,
    bool? coverGameColours,
    bool? subtitleFollowsOcr,
  }) => OcrRegionSettings(
    sampleRateHz: sampleRateHz ?? this.sampleRateHz,
    ocrPreprocessingMode: ocrPreprocessingMode ?? this.ocrPreprocessingMode,
    ocrDialogueFilter: ocrDialogueFilter ?? this.ocrDialogueFilter,
    ocrCaptureScale: ocrCaptureScale ?? this.ocrCaptureScale,
    holdSeconds: holdSeconds ?? this.holdSeconds,
    autoHideAfterSeconds: autoHideAfterSeconds ?? this.autoHideAfterSeconds,
    coverEnglishSubtitle: coverEnglishSubtitle ?? this.coverEnglishSubtitle,
    coverGameColours: coverGameColours ?? this.coverGameColours,
    subtitleFollowsOcr: subtitleFollowsOcr ?? this.subtitleFollowsOcr,
  );

  factory OcrRegionSettings.fromMap(Object? value) {
    final map = value is Map ? value : const <String, Object>{};
    return OcrRegionSettings(
      sampleRateHz: normalizeSubtitleSamplingRate(
        map['sampleRateHz'] is num ? map['sampleRateHz'] as num : null,
      ),
      ocrPreprocessingMode: _regionNumber(
        map['ocrPreprocessingMode'],
        0,
      ).round().clamp(0, 9),
      ocrDialogueFilter: map['ocrDialogueFilter'] is bool
          ? map['ocrDialogueFilter'] as bool
          : false,
      ocrCaptureScale: normalizeSubtitleOcrCaptureScale(
        map['ocrCaptureScale'] is num ? map['ocrCaptureScale'] as num : null,
      ),
      holdSeconds: _regionNumber(
        map['holdSeconds'],
        2.5,
      ).clamp(0, 10).toDouble(),
      autoHideAfterSeconds: _regionNumber(
        map['autoHideAfterSeconds'],
        2,
      ).clamp(0.5, 30).toDouble(),
      coverEnglishSubtitle: map['ocrCoverEnglish'] is bool
          ? map['ocrCoverEnglish'] as bool
          : true,
      coverGameColours: map['ocrGameColours'] is bool
          ? map['ocrGameColours'] as bool
          : true,
      subtitleFollowsOcr: map['ocrSubtitleFollows'] == true,
    );
  }

  Map<String, Object> toMap() => {
    'sampleRateHz': sampleRateHz,
    'ocrPreprocessingMode': ocrPreprocessingMode,
    'ocrDialogueFilter': ocrDialogueFilter,
    'ocrCaptureScale': ocrCaptureScale,
    'holdSeconds': holdSeconds,
    'autoHideAfterSeconds': autoHideAfterSeconds,
    'ocrCoverEnglish': coverEnglishSubtitle,
    'ocrGameColours': coverGameColours,
    'ocrSubtitleFollows': subtitleFollowsOcr,
  };
}

num _regionNumber(Object? value, num fallback) =>
    value is num && value.isFinite ? value : fallback;
