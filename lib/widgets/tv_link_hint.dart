import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/tv_output_service.dart';

/// What to do when the paired TV stays unconnected, under the TV card's status.
/// The app keeps trying meanwhile, except when the TV forgot this phone.
class TvLinkHint extends StatelessWidget {
  const TvLinkHint(this.problem, {super.key});
  final TvLinkProblem problem;

  @override
  Widget build(BuildContext context) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      const Padding(
        padding: EdgeInsets.only(top: 1),
        child: Icon(
          Icons.info_outline_rounded,
          size: 17,
          color: Colors.orangeAccent,
        ),
      ),
      const SizedBox(width: 8),
      Expanded(
        child: Text(
          switch (problem) {
            TvLinkProblem.appNotRunning => context.tr(
              'TV’deki uygulamamız kapalı görünüyor. TV’de bir kez aç, kendiliğinden bağlanır.',
            ),
            TvLinkProblem.unreachable => context.tr(
              'TV’ye ulaşılamıyor. TV açık ve telefonla aynı ağda mı bak, sonra TV’deki uygulamamızı bir kez aç.',
            ),
            TvLinkProblem.pairingLost => context.tr(
              'TV bu telefonu artık tanımıyor. “TV’yi eşleştir”e dokunup yeniden eşleştir.',
            ),
          },
          style: const TextStyle(
            color: Colors.orangeAccent,
            fontSize: 12,
            height: 1.35,
          ),
        ),
      ),
    ],
  );
}
