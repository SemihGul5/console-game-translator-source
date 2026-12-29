import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/tv_output_service.dart';

/// How a TV type shows one thing: on the TV, from the phone instead, or not.
enum TvFeatureSupport { yes, onPhone, no }

/// What each TV type does with the current TV apps. Keep it in step with
/// [TvOutputService]: LG notifications only get plain texts, the Samsung and LG
/// apps also covers and rich text, and only Android TV plays the dubbing voice.
List<(TvFeatureSupport, String)> tvFeatures(
  TvOutputKind kind, {
  required bool dubbing,
}) => [
  ...switch (kind) {
    TvOutputKind.android ||
    TvOutputKind.samsung ||
    TvOutputKind.lgApp => const [
      (TvFeatureSupport.yes, 'Altyazı istediğin yerde'),
      (TvFeatureSupport.yes, 'Menü ve harita'),
      (TvFeatureSupport.yes, 'Renk ve tuş simgesi'),
    ],
    TvOutputKind.lg => const [
      (TvFeatureSupport.yes, 'Altyazı: TV bildirimi'),
      (TvFeatureSupport.no, 'Altyazı yeri ve boyutu'),
      (TvFeatureSupport.no, 'Menü ve harita'),
    ],
  },
  if (dubbing)
    kind == TvOutputKind.android
        ? (TvFeatureSupport.yes, "Dublaj TV'den")
        : (TvFeatureSupport.onPhone, 'Dublaj telefondan'),
];

/// A small two-column list of what the chosen TV type supports.
class TvFeatureSummary extends StatelessWidget {
  const TvFeatureSummary({super.key, required this.kind, this.dubbing = false});

  final TvOutputKind kind;

  /// Dublaj is offered in one of the user's languages.
  final bool dubbing;

  @override
  Widget build(BuildContext context) {
    final items = [
      for (final (support, label) in tvFeatures(kind, dubbing: dubbing))
        _item(context, support, label),
    ];
    // Large system text needs the whole width for a label.
    final columns = MediaQuery.textScalerOf(context).scale(10) > 13 ? 1 : 2;
    return Container(
      padding: const EdgeInsets.fromLTRB(10, 10, 10, 4),
      decoration: BoxDecoration(
        color: Colors.white.withValues(alpha: 0.04),
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: Colors.white.withValues(alpha: 0.08)),
      ),
      child: Column(
        children: [
          for (var i = 0; i < items.length; i += columns)
            Padding(
              padding: const EdgeInsets.only(bottom: 6),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(child: items[i]),
                  if (columns == 2) ...[
                    const SizedBox(width: 8),
                    Expanded(
                      child: i + 1 < items.length
                          ? items[i + 1]
                          : const SizedBox.shrink(),
                    ),
                  ],
                ],
              ),
            ),
        ],
      ),
    );
  }

  Widget _item(BuildContext context, TvFeatureSupport support, String label) {
    const accent = Color(0xFF8AB6FF);
    const muted = Color(0xFF8793A8);
    final no = support == TvFeatureSupport.no;
    return MergeSemantics(
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(
            switch (support) {
              TvFeatureSupport.yes => Icons.check_circle_rounded,
              TvFeatureSupport.onPhone => Icons.smartphone_rounded,
              TvFeatureSupport.no => Icons.cancel_outlined,
            },
            size: 15,
            color: no ? muted : accent,
            semanticLabel: context.tr(no ? 'Desteklenmiyor' : 'Destekleniyor'),
          ),
          const SizedBox(width: 5),
          Expanded(
            child: Text(
              context.tr(label),
              style: TextStyle(
                color: no ? muted : const Color(0xFFC9D3E3),
                fontSize: 12,
                height: 1.35,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
