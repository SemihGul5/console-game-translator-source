import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/whats_new.dart';

/// "Yenilikler": closes with the item whose button was pressed, or null.
class WhatsNewDialog extends StatelessWidget {
  const WhatsNewDialog({super.key, required this.items});

  final List<WhatsNewItem> items;

  static const _accent = Color(0xFF8AB6FF);

  @override
  Widget build(BuildContext context) => AlertDialog(
    scrollable: true,
    icon: const Icon(Icons.auto_awesome_rounded, color: _accent),
    title: Text(context.tr('Yenilikler')),
    content: Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (final (index, item) in items.indexed) ...[
          if (index > 0) const Divider(height: 28),
          ..._item(context, item),
        ],
      ],
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.of(context).pop(),
        child: Text(context.tr('Tamam')),
      ),
    ],
  );

  List<Widget> _item(BuildContext context, WhatsNewItem item) {
    final (title, text, button) = switch (item) {
      WhatsNewItem.samsung => (
        'Samsung TV’de artık kod yok',
        'TV telefonu kendisi bulur, oyundan çıkınca altyazı geri gelir. Bunun için TV’deki uygulamamızı bir kez güncelle.',
        'Samsung TV’yi güncelle veya kur',
      ),
      WhatsNewItem.lg => (
        'LG TV için yeni uygulama • Beta',
        'Altyazının yerini sen seçersin, menüler ve ekran yazıları da çevrilir. Bildirim modu da aynen çalışmaya devam eder.',
        'LG TV uygulamasını kur',
      ),
    };
    return [
      Text(
        context.tr(title),
        style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w700),
      ),
      const SizedBox(height: 6),
      Text(
        context.tr(text),
        style: const TextStyle(fontSize: 13.5, height: 1.45),
      ),
      const SizedBox(height: 10),
      FilledButton.tonal(
        onPressed: () => Navigator.of(context).pop(item),
        child: Text(context.tr(button), textAlign: TextAlign.center),
      ),
    ];
  }
}
