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
import 'package:gametranslate/services/tv_output_service.dart';
import 'package:gametranslate/widgets/tv_feature_summary.dart';

void main() {
  test('only Android TV plays the dubbing voice itself', () {
    expect(tvFeatures(TvOutputKind.android, dubbing: true).last, (
      TvFeatureSupport.yes,
      "Dublaj TV'den",
    ));
    for (final kind in [
      TvOutputKind.lg,
      TvOutputKind.samsung,
      TvOutputKind.lgApp,
    ]) {
      expect(tvFeatures(kind, dubbing: true).last, (
        TvFeatureSupport.onPhone,
        'Dublaj telefondan',
      ));
    }
  });

  test('dubbing is left out where it is not offered', () {
    for (final kind in TvOutputKind.values) {
      expect(
        tvFeatures(kind, dubbing: false).where((f) => f.$2.contains('Dublaj')),
        isEmpty,
      );
    }
  });

  test('every feature is translated', () {
    for (final messages in [
      englishMessages,
      arabicMessages,
      persianMessages,
      hungarianMessages,
      vietnameseMessages,
      indonesianMessages,
      czechMessages,
      ukrainianMessages,
      thaiMessages,
    ]) {
      for (final kind in TvOutputKind.values) {
        for (final (_, label) in tvFeatures(kind, dubbing: true)) {
          expect(messages, contains(label));
        }
      }
    }
  });
}
