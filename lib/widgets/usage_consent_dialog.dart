import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/app_links.dart';

/// Asks for usage statistics and crash reports. Closes with the answer, or
/// null when it was closed without one. Both answers look the same: none is
/// recommended.
class UsageConsentDialog extends StatelessWidget {
  const UsageConsentDialog({super.key, this.privacyUrl = ''});

  final String privacyUrl;

  static const _text = TextStyle(fontSize: 13.5, height: 1.45);

  @override
  Widget build(BuildContext context) => AlertDialog(
    scrollable: true,
    icon: const Icon(Icons.insights_rounded, color: Color(0xFF8AB6FF)),
    title: Text(context.tr('Uygulamayı geliştirmemize yardım eder misin?')),
    content: Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (final text in const [
          'Kullanım istatistiği ve çökme raporu gönderilsin mi? Böylece kurulumun veya çevirinin nerede takıldığını görüp düzeltiriz.',
          'Gönderilir: telefon modeli, kurulum adımları, bağlantının ve çevirinin çalışıp çalışmadığı, seçtiğin oyun ve dil, deneme ve satın alma adımları, hata kayıtları.',
          'Gönderilmez: oyundaki yazılar, çeviriler, adın, e-postan ve konsol hesabın. Reklam için kullanılmaz.',
          'İstediğin zaman Ayarlar’dan değiştirebilirsin.',
        ]) ...[
          Text(context.tr(text), style: _text),
          const SizedBox(height: 10),
        ],
        if (privacyUrl.isNotEmpty)
          TextButton(
            style: TextButton.styleFrom(padding: EdgeInsets.zero),
            onPressed: () => AppLinks.openWeb(context, privacyUrl),
            child: Text(context.tr('Gizlilik politikası')),
          ),
        const SizedBox(height: 6),
        for (final (key, label, answer) in const [
          ('usage-allow', 'İzin ver', true),
          ('usage-refuse', 'İzin verme', false),
        ]) ...[
          SizedBox(
            width: double.infinity,
            child: FilledButton.tonal(
              key: ValueKey(key),
              onPressed: () => Navigator.of(context).pop(answer),
              child: Text(context.tr(label), textAlign: TextAlign.center),
            ),
          ),
          const SizedBox(height: 8),
        ],
      ],
    ),
  );
}
