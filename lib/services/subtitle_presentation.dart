import '../models/subtitle_settings.dart';
import 'game_fonts.dart';

/// Keeps mobile, Android TV and Samsung TV on the same per-area appearance.
Map<String, Object> subtitlePresentation(SubtitleSettings settings) => {
  'enabled': true,
  'targetLanguage': settings.targetLanguageCode,
  'textDirection': settings.subtitleTextDirection.name,
  ..._appearance(settings.settingsForSubtitle(0)),
  'subtitleBounds': settings.effectiveSubtitleRegions.first.toMap(),
  'subtitleRegions': settings.effectiveSubtitleRegions
      .map((r) => r.toMap())
      .toList(),
  'subtitleStyles': [
    for (
      var index = 0;
      index < settings.effectiveSubtitleRegions.length;
      index++
    )
      {
        ..._appearance(settings.settingsForSubtitle(index)),
        // This area is drawn over the English it read instead of in its fixed
        // box. Older receivers ignore the flag and keep the fixed box.
        if (settings.coversEnglishFor(index)) 'coverEnglish': true,
      },
    ...extraCoverStyles(settings),
  ],
};

/// Cover area of "Ekran yazılarını otomatik çevir" (screen text outside the
/// user's areas): the first area's look, drawn over the English.
const screenTextArea = 9;

bool isScreenTextArea(int area) => area == screenTextArea;

/// Styles after the user's areas, up to the 12 receivers know: the screen
/// text's ([screenTextArea]) and the GTA 6 phone's ([gtaPhoneStyles]), with
/// empty fillers between.
List<Map<String, Object>> extraCoverStyles(SubtitleSettings settings) {
  final areas = settings.effectiveSubtitleRegions.length;
  final phone = gtaPhoneStyles(settings);
  final extra = <int, Map<String, Object>>{
    if (settings.screenTextActive && areas <= screenTextArea)
      screenTextArea: {
        ..._appearance(settings.settingsForSubtitle(0)),
        'coverEnglish': true,
      },
    if (phone.isNotEmpty) ...{
      gtaPhoneIncomingArea: phone[0],
      gtaPhoneOutgoingArea: phone[1],
    },
  };
  if (extra.isEmpty) return const [];
  final last = extra.keys.reduce((a, b) => a > b ? a : b);
  return [
    for (var index = areas; index <= last; index++)
      extra[index] ?? const <String, Object>{},
  ];
}

/// Cover areas of the GTA 6 phone's bubbles ("GTA 6 telefonunu çevir"): the
/// other side's ([gtaPhoneIncomingArea]) and the player's
/// ([gtaPhoneOutgoingArea]), in the game's bubble colours. They sit at the end
/// of the 12 areas receivers know, after empty fillers, so existing TV apps
/// draw them with their usual cover code.
const gtaPhoneIncomingArea = 10;
const gtaPhoneOutgoingArea = 11;
const gtaPhoneIncomingBackground = 0xFFF6EFE8;
const gtaPhoneOutgoingBackground = 0xFFD3DCF4;
const gtaPhoneBubbleText = 0xFF2A2A2A;

/// Round corners of the phone bubbles' covers, as a share of the English line
/// height (the game's bubbles are well rounded). TV apps that do not know the
/// key keep their small corner.
const gtaPhoneCornerLines = 0.45;

bool isGtaPhoneArea(int area) =>
    area == gtaPhoneIncomingArea || area == gtaPhoneOutgoingArea;

/// The two bubble styles (incoming, outgoing), or none.
List<Map<String, Object>> gtaPhoneStyles(SubtitleSettings settings) {
  final areas = settings.effectiveSubtitleRegions.length;
  if (!settings.gtaPhone || areas > gtaPhoneIncomingArea) return const [];
  Map<String, Object> bubble(int background) => {
    'backgroundColor': background,
    'backgroundOpacity': 1.0,
    'backgroundAlpha': 255,
    'textColor': gtaPhoneBubbleText,
    // The size follows the English line; this only caps it.
    'fontSize': 40.0,
    'useGameFont': false,
    'centered': false,
    'bold': false,
    'backgroundFitToText': true,
    'coverEnglish': true,
    'coverCornerLines': gtaPhoneCornerLines,
  };
  return [
    bubble(gtaPhoneIncomingBackground),
    bubble(gtaPhoneOutgoingBackground),
  ];
}

Map<String, Object> _appearance(SubtitleSettings settings) => {
  ...settings.appearance.toMap(),
  'backgroundColor': settings.effectiveBackgroundColor,
  'backgroundOpacity': settings.backgroundOpacity.clamp(0.0, 1.0),
  'backgroundAlpha': (settings.backgroundOpacity * 255).round(),
  if (GameFonts.forSettings(settings) case final font?)
    'fontSha256': font.sha256,
};

bool subtitlePresentationUsesFont(Map presentation, String hash) =>
    presentation['fontSha256'] == hash ||
    (presentation['subtitleStyles'] is List &&
        (presentation['subtitleStyles'] as List).whereType<Map>().any(
          (style) => style['fontSha256'] == hash,
        ));
