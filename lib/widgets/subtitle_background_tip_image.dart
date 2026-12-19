import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';

/// Shows the before/after picture that explains why the game's own subtitle
/// background helps OCR. Pictures exist for Turkish and Arabic; every other
/// interface language falls back to English.
class SubtitleBackgroundTipImage extends StatelessWidget {
  const SubtitleBackgroundTipImage({super.key});

  static const semanticLabel =
      "Altyazı arka planı kapalıyken ve açıkken OCR karşılaştırması";

  static String assetFor(Locale locale) => switch (locale.languageCode) {
    'tr' => 'assets/tips/subtitle_background_tr.webp',
    'ar' => 'assets/tips/subtitle_background_ar.webp',
    _ => 'assets/tips/subtitle_background_en.webp',
  };

  @override
  Widget build(BuildContext context) => ClipRRect(
    borderRadius: BorderRadius.circular(10),
    child: AspectRatio(
      aspectRatio: 2,
      child: Image.asset(
        assetFor(AppLocalizations.of(context).locale),
        fit: BoxFit.cover,
        semanticLabel: context.tr(semanticLabel),
      ),
    ),
  );
}

/// A quiet one-line hint with a small preview; tapping it opens the full
/// picture with the longer explanation.
class SubtitleBackgroundTipCard extends StatelessWidget {
  const SubtitleBackgroundTipCard({super.key});

  static const hint =
      "İpucu: Oyunda altyazı arka planını aç, OCR daha iyi okur.";
  static const title = "OCR ipucu";
  static const details =
      'OCR ipucu: Oyun ayarları izin veriyorsa İngilizce altyazının arka planını açıp opaklığını artır. Koyu zemin ve açık renk yazı, metnin daha net okunmasına ve çevirinin iyileşmesine yardımcı olabilir.';

  static Future<void> showDetails(BuildContext context) => showDialog<void>(
    context: context,
    builder: (dialogContext) => AlertDialog(
      title: Text(context.tr(title)),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const SubtitleBackgroundTipImage(),
            const SizedBox(height: 12),
            Text(context.tr(details)),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(),
          child: Text(context.tr("Anladım")),
        ),
      ],
    ),
  );

  @override
  Widget build(BuildContext context) => Material(
    color: const Color(0x14FFFFFF),
    borderRadius: BorderRadius.circular(12),
    child: InkWell(
      key: const ValueKey('subtitle-background-tip'),
      borderRadius: BorderRadius.circular(12),
      onTap: () => showDetails(context),
      child: Padding(
        padding: const EdgeInsets.all(6),
        child: Row(
          children: [
            SizedBox(
              width: 64,
              child: ClipRRect(
                borderRadius: BorderRadius.circular(6),
                child: AspectRatio(
                  aspectRatio: 2,
                  child: Image.asset(
                    SubtitleBackgroundTipImage.assetFor(
                      AppLocalizations.of(context).locale,
                    ),
                    fit: BoxFit.cover,
                    excludeFromSemantics: true,
                  ),
                ),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                context.tr(hint),
                style: const TextStyle(
                  color: Color(0xFFB8C2D6),
                  fontSize: 12,
                  height: 1.35,
                ),
              ),
            ),
            const Icon(
              Icons.chevron_right_rounded,
              size: 20,
              color: Color(0xFF929DB4),
            ),
          ],
        ),
      ),
    ),
  );
}
