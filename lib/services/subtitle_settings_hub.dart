import 'package:flutter/foundation.dart';

import '../models/game_ocr_areas.dart';
import '../models/subtitle_settings.dart';
import 'subtitle_settings_store.dart';

/// Which part of the stream screen's settings panel opens.
enum SubtitleEditor { appearance, ocrAreas }

/// The one copy of the subtitle settings shared by the stream screen (which
/// keeps its own live copy while open) and the switches of the Ayarlar tab.
/// The tab saves through [saveChange]; an open stream screen takes the change
/// from [external], so its next save never writes an older copy back.
class SubtitleSettingsHub {
  SubtitleSettingsHub._();

  static final instance = SubtitleSettingsHub._();

  final _store = const SubtitleSettingsStore();

  /// Settings the Ayarlar tab just saved.
  final external = ValueNotifier<SubtitleSettings?>(null);

  /// The open stream screen's copy, null while none is open.
  SubtitleSettings? live;

  /// The editor the next settings panel opens with.
  SubtitleEditor requestedEditor = SubtitleEditor.appearance;

  Future<SubtitleSettings> load() async => live ?? await _store.load();

  /// Saves what [after] changed from [before] (one switch or choice of the
  /// Ayarlar tab) onto the newest settings: the open stream screen's copy, or
  /// else the stored one. A tab that has been open for a while holds an older
  /// copy; only the fields it changed are written, so nothing changed
  /// meanwhile on the stream screen or the home page is undone.
  Future<SubtitleSettings> saveChange(
    SubtitleSettings before,
    SubtitleSettings after,
  ) async {
    final merged = (await load()).toMap();
    final old = before.toMap();
    after.toMap().forEach((key, value) {
      if (!_same(old[key], value)) merged[key] = value;
    });
    final settings = SubtitleSettings.fromMap(merged);
    if (live != null) live = settings;
    external.value = settings;
    await _store.save(settings);
    return settings;
  }

  /// Puts the OCR areas of [gameId] in place: the user's own for that game,
  /// else the ones the game starts with (game_ocr_areas.dart).
  Future<SubtitleSettings> applyGame(String? gameId) async {
    final before = await load();
    final after = before.forGame(gameId);
    return identical(before, after) ? before : saveChange(before, after);
  }
}

bool _same(Object? a, Object? b) {
  if (a is Map && b is Map) {
    return a.length == b.length &&
        a.keys.every((key) => b.containsKey(key) && _same(a[key], b[key]));
  }
  if (a is List && b is List) {
    if (a.length != b.length) return false;
    for (var index = 0; index < a.length; index++) {
      if (!_same(a[index], b[index])) return false;
    }
    return true;
  }
  return a == b;
}
