import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/l10n/messages_ar.dart';
import 'package:gametranslate/l10n/messages_en.dart';
import 'package:gametranslate/l10n/messages_fa.dart';
import 'package:gametranslate/l10n/messages_hu.dart';
import 'package:gametranslate/l10n/messages_vi.dart';
import 'package:gametranslate/l10n/messages_id.dart';
import 'package:gametranslate/l10n/messages_cs.dart';
import 'package:gametranslate/l10n/messages_uk.dart';
import 'package:gametranslate/l10n/messages_th.dart';
import 'package:gametranslate/services/deepl_language_support.dart';
import 'package:gametranslate/services/deepl_languages.dart';
import 'package:gametranslate/services/subtitle_settings_store.dart';

/// DeepL's target for any language the user picks: its own code or DeepL's
/// regional form of it; a language DeepL lacks stays chosen and is flagged,
/// never quietly replaced by another language (user report, December 2026).
void main() {
  List<TranslationLanguageModel> list(List<String> codes) => [
    for (final code in codes)
      TranslationLanguageModel(code: code, name: code, downloaded: true),
  ];

  test('every language of the app is a DeepL target in the built-in list', () {
    for (final code in ['tr', 'en', 'ar', 'th', 'hu', 'fa', 'vi', 'id', 'cs', 'uk']) {
      final choice = deepLTargetFor(code, deepLTargetLanguages);
      expect(choice.supported, isTrue, reason: code);
    }
    expect(deepLTargetFor('en', deepLTargetLanguages).code, 'en-us');
    expect(deepLTargetFor('fa', deepLTargetLanguages).code, 'fa');
    for (final code in ['tr', 'en', 'ar', 'th', 'hu', 'fa', 'vi', 'id', 'cs', 'uk']) {
      expect(
        deepLSupportsSource(code, deepLSourceLanguages),
        isTrue,
        reason: code,
      );
    }
  });

  test('the built-in lists follow DeepL\'s table and have no duplicates', () {
    for (final rows in [deepLSourceLanguages, deepLTargetLanguages]) {
      final codes = rows.map((row) => row.code).toList();
      expect(codes.toSet().length, codes.length);
      for (final row in rows) {
        expect(row.code, matches(RegExp(r'^[a-z]{2,3}(-[a-z0-9]{2,4})?$')));
        expect(row.name.trim(), isNotEmpty, reason: row.code);
        expect(row.nativeName.trim(), isNotEmpty, reason: row.code);
      }
    }
    // A few of DeepL's newer languages (developers.deepl.com, December 2026).
    for (final code in ['fa', 'he', 'vi', 'hi', 'ur', 'sw', 'ka', 'ps']) {
      expect(
        deepLTargetLanguages.any((row) => row.code == code),
        isTrue,
        reason: code,
      );
    }
    // Regional forms only where DeepL wants them as targets.
    expect(deepLTargetLanguages.any((row) => row.code == 'en'), isFalse);
    expect(deepLTargetLanguages.any((row) => row.code == 'zh'), isFalse);
  });

  test(
    'regional forms of the same language are used, never another language',
    () {
      final targets = list([
        'de',
        'en-gb',
        'en-us',
        'pt-br',
        'pt-pt',
        'zh-hans',
        'zh-hant',
        'es-419',
        'es',
      ]);
      expect(
        deepLTargetFor('en', targets),
        const DeepLTargetChoice('en-us', supported: true),
      );
      expect(
        deepLTargetFor('pt', targets),
        const DeepLTargetChoice('pt-pt', supported: true),
      );
      expect(
        deepLTargetFor('zh', targets),
        const DeepLTargetChoice('zh-hans', supported: true),
      );
      expect(
        deepLTargetFor('EN-GB', targets),
        const DeepLTargetChoice('en-gb', supported: true),
      );
      expect(
        deepLTargetFor('de-ch', targets),
        const DeepLTargetChoice('de', supported: true),
      );
      expect(
        deepLTargetFor('es-mx', targets),
        const DeepLTargetChoice('es', supported: true),
      );
      expect(
        deepLTargetFor('pt-ao', list(['pt-br'])),
        const DeepLTargetChoice('pt-br', supported: true),
      );
    },
  );

  test(
    'a language missing from DeepL\'s list stays chosen and is flagged, for any language',
    () {
      // An account's /v2/languages answer without some languages.
      final targets = list(['de', 'en-us', 'fr', 'tr']);
      for (final code in [
        'fa',
        'ar',
        'th',
        'hu',
        'vi',
        'id',
        'cs',
        'uk',
        'he',
        'sw',
        'xx',
      ]) {
        final choice = deepLTargetFor(code, targets);
        expect(choice.supported, isFalse, reason: code);
        expect(
          choice.code,
          code,
          reason: 'no quiet switch to Turkish or English',
        );
      }
      expect(deepLTargetFor('', targets).supported, isFalse);
      expect(deepLSupportsSource('fa', list(['en', 'de'])), isFalse);
    },
  );

  test('the warnings are written in every app language', () {
    const keys = [
      'DeepL {0} dilini desteklemiyor. Bu dile DeepL ile çeviri yapılmaz; başka bir model seç ya da hedef dili değiştir.',
      'DeepL seçilen hedef dile çeviri yapmıyor. Çeviri yapılmadı; başka bir model ya da hedef dil seç.',
    ];
    final languages = {
      'en': englishMessages,
      'ar': arabicMessages,
      'th': thaiMessages,
      'hu': hungarianMessages,
      'fa': persianMessages,
      'vi': vietnameseMessages,
      'id': indonesianMessages,
      'cs': czechMessages,
      'uk': ukrainianMessages,
    };
    for (final MapEntry(key: language, value: messages) in languages.entries) {
      for (final key in keys) {
        expect(messages[key], isNotNull, reason: '$language: $key');
        if (key.contains('{0}'))
          expect(messages[key], contains('{0}'), reason: language);
        expect(messages[key], contains('DeepL'), reason: language);
      }
    }
  });
}
