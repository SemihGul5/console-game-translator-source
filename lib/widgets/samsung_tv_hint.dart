import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../screens/samsung_tv_install_screen.dart';
import '../services/samsung_tv_install.dart';
import '../services/tv_output_service.dart';

/// What the user can do on the Samsung TV, under the TV card of the home page.
/// The page is built again on every change of the TV connection.
class SamsungTvHint extends StatelessWidget {
  const SamsungTvHint({super.key});

  static bool get available => _text(TvOutputService.instance) != null;

  static String? _text(TvOutputService tv) {
    if (tv.kind != TvOutputKind.samsung) return null;
    if (tv.samsungAsksOnTv) {
      return 'TV izin soruyor. Kumandayla “İzin ver”i seç; bir kez sorulur.';
    }
    if (tv.samsungJumpsAway) {
      return 'TV, uygulamamız açılınca kendisi konsolun girişine geçiyor. TV ayarlarında Harici Cihaz Yöneticisi’ndeki Anynet+ (HDMI-CEC) seçeneğini kapat, sonra “Tekrar dene”ye bas.';
    }
    if (tv.samsungAppOutdated) {
      return 'TV’deki uygulamamızın yeni sürümü var: TV telefonu kendisi bulur, oyundan çıkınca altyazı geri gelir.';
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final tv = TvOutputService.instance;
    final text = _text(tv);
    if (text == null) return const SizedBox.shrink();
    final update =
        tv.samsungAppOutdated &&
        !tv.samsungAsksOnTv &&
        !tv.samsungJumpsAway &&
        SamsungTvInstall.supported;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          context.tr(text),
          style: const TextStyle(
            color: Color(0xFFFFC46B),
            fontSize: 12,
            height: 1.4,
          ),
        ),
        if (update)
          TextButton.icon(
            onPressed: () => Navigator.of(context).push<String>(
              MaterialPageRoute(
                builder: (_) =>
                    SamsungTvInstallScreen(host: tv.samsungHost ?? ''),
              ),
            ),
            icon: const Icon(Icons.system_update_tv_rounded, size: 18),
            label: Text(context.tr('TV uygulamasını güncelle')),
          ),
      ],
    );
  }
}
