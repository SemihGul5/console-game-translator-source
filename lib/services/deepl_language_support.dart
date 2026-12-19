import 'subtitle_settings_store.dart';

/// The target DeepL is asked for, for any language the user picked.
///
/// [supported] is false when DeepL's list (from its API, else the built-in
/// one) has neither the language nor a regional form of it. The target then
/// stays what the user chose — it is never quietly swapped for another
/// language — and the app says plainly that DeepL cannot translate into it.
class DeepLTargetChoice {
  const DeepLTargetChoice(this.code, {required this.supported});

  final String code;
  final bool supported;

  @override
  bool operator ==(Object other) =>
      other is DeepLTargetChoice &&
      other.code == code &&
      other.supported == supported;

  @override
  int get hashCode => Object.hash(code, supported);

  @override
  String toString() => 'DeepLTargetChoice($code, supported: $supported)';
}

/// Regional forms DeepL wants instead of the bare code ("en" → "en-us").
/// These are the same language, so choosing one is not a fallback.
const _preferredVariants = {'en': 'en-us', 'pt': 'pt-pt', 'zh': 'zh-hans'};

DeepLTargetChoice deepLTargetFor(
  String target,
  List<TranslationLanguageModel> targets,
) {
  final code = target.toLowerCase();
  final codes = targets.map((row) => row.code.toLowerCase()).toSet();
  if (code.isEmpty) return DeepLTargetChoice(code, supported: false);
  if (codes.contains(code)) return DeepLTargetChoice(code, supported: true);
  final base = code.split('-').first;
  final preferred = _preferredVariants[base];
  if (preferred != null && codes.contains(preferred)) {
    return DeepLTargetChoice(preferred, supported: true);
  }
  if (codes.contains(base)) return DeepLTargetChoice(base, supported: true);
  final variants = codes.where((c) => c.startsWith('$base-')).toList()..sort();
  if (variants.isNotEmpty) {
    return DeepLTargetChoice(variants.first, supported: true);
  }
  return DeepLTargetChoice(code, supported: false);
}

/// Whether DeepL can translate from [source] (a bare language code).
bool deepLSupportsSource(
  String source,
  List<TranslationLanguageModel> sources,
) {
  final base = source.toLowerCase().split('-').first;
  return sources.any((row) => row.code.toLowerCase().split('-').first == base);
}
