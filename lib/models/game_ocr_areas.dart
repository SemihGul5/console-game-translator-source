import 'dart:convert';

import 'subtitle_settings.dart';

/// The OCR areas a game starts with after the first (OCR 2, OCR 3), by game
/// id: where that game writes its tips, objectives and messages during play.
/// OCR 1, the subtitles, is in [gameSubtitleAreas]. Only games whose
/// places were measured on frames of the game are here; the others keep the
/// areas they are played with now.
const gameOcrAreas = <String, List<NormalizedRect>>{
  // The phone's notifications bottom right, the tip box on the left, whose first
  // line stands at 0.27 (24 Dec 2026): under the signs often read above it.
  'gta6': [
    NormalizedRect(left: 0.775, top: 0.72, width: 0.225, height: 0.28),
    NormalizedRect(left: 0.01, top: 0.25, width: 0.25, height: 0.22),
  ],
  // Tips top left.
  'rdr2': [NormalizedRect(left: 0, top: 0, width: 0.30, height: 0.22)],
  // Tips in the middle of the right side, the quest top left.
  'ac-valhalla': [
    NormalizedRect(left: 0.735, top: 0.36, width: 0.235, height: 0.34),
    NormalizedRect(left: 0, top: 0.09, width: 0.26, height: 0.13),
  ],
  // Tips in the middle of the left side, the mission top right.
  'spiderman-remastered': [
    NormalizedRect(left: 0.01, top: 0.36, width: 0.27, height: 0.24),
    NormalizedRect(left: 0.80, top: 0.16, width: 0.20, height: 0.14),
  ],
  // Tips in the middle of the left side.
  'wolverine': [
    NormalizedRect(left: 0.01, top: 0.31, width: 0.29, height: 0.32),
  ],
  // The objective top left, tips right of the middle.
  'mafia-old-country': [
    NormalizedRect(left: 0, top: 0, width: 0.32, height: 0.12),
    NormalizedRect(left: 0.66, top: 0.44, width: 0.31, height: 0.22),
  ],
};

/// Where OCR 1, the subtitles, starts in a game that writes them outside
/// [defaultOcrRegion]; every other game starts with that one.
const gameSubtitleAreas = <String, NormalizedRect>{
  // Two lines stand at 0.71-0.77, the last one always at 0.76, so the shared
  // area cuts the first line (28 Dec 2026).
  'jedi-survivor': NormalizedRect(
    left: 0.21,
    top: 0.64,
    width: 0.58,
    height: 0.20,
  ),
};

NormalizedRect _subtitleArea(Object? gameId) =>
    gameSubtitleAreas[gameId] ?? defaultOcrRegion;

/// Places the app itself gave OCR 1 and the areas added later, in this version
/// and earlier ones: areas standing there were never placed by the user.
const _knownStarts = <List<double>>[
  [0.21, 0.76, 0.58, 0.24],
  [0.21, 0.78, 0.58, 0.22],
  [0.20, 0.78, 0.60, 0.22],
  [0.10, 0.78, 0.80, 0.22],
  [0.08, 0.70, 0.84, 0.24],
  [0.775, 0.72, 0.225, 0.28],
  [0.79, 0.72, 0.21, 0.28],
  [0.743, 0.72, 0.257, 0.28],
  [0, 0, 0.328, 0.20],
  [0.28, 0.72, 0.44, 0.12],
];

/// The set shared by the games without areas of their own.
const _general = '';

/// The OCR areas belong to the game being played ([SubtitleSettings.gameOcrState]
/// keeps the other games' areas): a game starts with [gameSubtitleAreas] and
/// [gameOcrAreas], and what the user changes stays with that game.
extension GameOcrAreas on SubtitleSettings {
  /// These settings with the areas of [gameId] (a game's id, "rdr2"; null
  /// without a game). Choosing the game already in use changes nothing.
  SubtitleSettings forGame(String? gameId) {
    final key = gameId?.trim().toLowerCase() ?? _general;
    final state = _state;
    final sets = _sets(state);
    final now = _areaSet();
    final preset = _presetSet(key);
    final before = state?['game'];

    if (before is! String) {
      // The first time: areas the user placed stay for the game in use, and
      // for the games without areas of their own.
      final placed = !effectiveOcrRegions.every(_isKnownStart);
      if (placed || effectiveOcrRegions.length > 1) sets[_general] = now;
      return preset != null && !placed
          ? _withSet(preset)._remember(key, sets)
          : _remember(key, sets, edited: placed);
    }

    final edited = jsonEncode(state?['start']) != jsonEncode(now);
    if (before == key) {
      // Untouched areas follow a newer app's better places.
      final moved =
          preset != null &&
          jsonEncode(preset['areas']) != jsonEncode(now['areas']);
      return !edited && moved && !sets.containsKey(key)
          ? _withSet(preset)._remember(key, sets)
          : this;
    }
    if (edited) {
      sets[before] = now;
      if (!_hasOwnAreas(before)) sets[_general] = now;
    }
    final next =
        sets[key] ?? preset ?? sets[_general] ?? _presetSet(key, any: true)!;
    return _withSet(next)._remember(key, sets);
  }

  /// Whether the game in use has areas of its own to start with.
  bool get hasGameOcrAreas => _hasOwnAreas(_state?['game']);

  /// Whether the areas in use stand where the game starts with them.
  bool get usesGameOcrAreas {
    final preset = _presetSet('${_state?['game']}');
    return preset != null &&
        jsonEncode(preset['areas']) == jsonEncode(_areaSet()['areas']);
  }

  /// Whether [other]'s areas stand in the same places.
  bool sameOcrAreas(SubtitleSettings other) =>
      jsonEncode(_areaSet()['areas']) == jsonEncode(other._areaSet()['areas']);

  /// Back to the areas the game in use starts with; the user's are forgotten.
  SubtitleSettings withGameOcrAreas() {
    final state = _state;
    final key = '${state?['game']}';
    final preset = _presetSet(key);
    if (preset == null) return this;
    return _withSet(preset)._remember(key, _sets(state)..remove(key));
  }

  /// These settings with the areas [other] has ("Geri al").
  SubtitleSettings withOcrAreasOf(SubtitleSettings other) =>
      _withSet(other._areaSet()).copyWith(gameOcrState: other.gameOcrState);

  /// Where area [index] stands before the user moves it, in the game in use.
  NormalizedRect startingOcrRegion(int index) {
    if (index <= 0) return _subtitleArea(_state?['game']);
    final areas = gameOcrAreas[_state?['game']] ?? const <NormalizedRect>[];
    return index <= areas.length
        ? areas[index - 1]
        : defaultAddedOcrRegion(index);
  }

  Map<String, dynamic>? get _state {
    try {
      final value = jsonDecode(gameOcrState);
      return value is Map<String, dynamic> ? value : null;
    } on FormatException {
      return null;
    }
  }

  static Map<String, Map<String, dynamic>> _sets(Map<String, dynamic>? state) {
    final value = state?['sets'];
    return {
      if (value is Map<String, dynamic>)
        for (final entry in value.entries)
          if (entry.value is Map<String, dynamic>)
            entry.key: entry.value as Map<String, dynamic>,
    };
  }

  SubtitleSettings _remember(
    String key,
    Map<String, Map<String, dynamic>> sets, {
    bool edited = false,
  }) => copyWith(
    gameOcrState: jsonEncode({
      'game': key,
      'start': edited ? null : _areaSet(),
      'sets': sets,
    }),
  );

  /// The areas in use. OCR 1's look and reading settings are the user's
  /// general choice and stay out; those of the added areas belong to them.
  Map<String, dynamic> _areaSet() => {
    'areas': effectiveOcrRegions.map(_numbers).toList(),
    'subtitles': effectiveSubtitleRegions.map(_numbers).toList(),
    'settings': effectiveOcrSettings.skip(1).map((s) => s.toMap()).toList(),
    'styles': effectiveSubtitleStyles.skip(1).map((s) => s.toMap()).toList(),
  };

  /// The areas [key] starts with as a set; null when it has none of its own,
  /// unless [any].
  Map<String, dynamic>? _presetSet(String key, {bool any = false}) {
    if (!any && !_hasOwnAreas(key)) return null;
    final areas = gameOcrAreas[key] ?? const <NormalizedRect>[];
    const reading = OcrRegionSettings(
      sampleRateHz: addedOcrRegionSampleRateHz,
      subtitleFollowsOcr: true,
    );
    return {
      'areas': [_subtitleArea(key), ...areas].map(_numbers).toList(),
      'subtitles': [
        effectiveSubtitleRegions.first,
        ...areas,
      ].map(_numbers).toList(),
      'settings': [for (final _ in areas) reading.toMap()],
      'styles': [for (final _ in areas) effectiveSubtitleStyles.first.toMap()],
    };
  }

  SubtitleSettings _withSet(Map<String, dynamic> set) {
    List<Object?> list(String name) =>
        set[name] is List ? (set[name] as List).take(12).toList() : const [];
    final areas = list('areas').map(_rect).nonNulls.toList();
    final subtitles = list('subtitles').map(_rect).nonNulls.toList();
    if (areas.isEmpty || subtitles.isEmpty) return this;
    final reading = [
      effectiveOcrSettings.first,
      ...list('settings').map(OcrRegionSettings.fromMap),
    ];
    return copyWith(
      ocrRegion: areas.first,
      ocrRegions: areas,
      subtitleBounds: subtitles.first,
      subtitleRegions: subtitles,
      subtitleStyles: [
        effectiveSubtitleStyles.first,
        ...list('styles').map(SubtitleAppearance.fromMap),
      ],
      ocrRegionSettings: reading,
      ocrPreprocessingModes: reading
          .map((s) => s.ocrPreprocessingMode)
          .toList(),
      ocrDialogueFilters: reading.map((s) => s.ocrDialogueFilter).toList(),
    ).withFollowingSubtitles();
  }
}

bool _hasOwnAreas(Object? gameId) =>
    gameOcrAreas.containsKey(gameId) || gameSubtitleAreas.containsKey(gameId);

bool _isKnownStart(NormalizedRect rect) {
  final numbers = _numbers(rect);
  return _knownStarts.any(
    (start) => Iterable<int>.generate(
      4,
    ).every((index) => (start[index] - numbers[index]).abs() < 0.002),
  );
}

/// Rounded, so a rect that went through the phone's storage stays equal.
List<double> _numbers(NormalizedRect rect) => [
  for (final value in [rect.left, rect.top, rect.width, rect.height])
    (value * 10000).round() / 10000,
];

NormalizedRect? _rect(Object? value) {
  if (value is! List || value.length != 4 || value.any((v) => v is! num)) {
    return null;
  }
  return NormalizedRect.fromMap({
    'left': value[0],
    'top': value[1],
    'width': value[2],
    'height': value[3],
  }, defaultOcrRegion);
}
