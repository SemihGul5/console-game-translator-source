import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../l10n/app_localizations.dart';

/// Android only, while translation runs: "Ekranı karart" (ScreenDimmer.kt).
/// A locked phone keeps translating, but some phones slow a sleeping app down;
/// a black screen keeps the phone awake. iPhone has the button in
/// `background_pip_card.dart`.
class DimScreenCard extends StatelessWidget {
  const DimScreenCard({super.key});

  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  Future<void> _dim(String wakeText) async {
    try {
      await _channel.invokeMethod<Object?>('dimScreen', {'wake': wakeText});
    } on PlatformException {
      // The screen stays as it is; translation goes on.
    } on MissingPluginException {
      // Not on Android.
    }
  }

  @override
  Widget build(BuildContext context) => Container(
    key: const ValueKey('home-dim-screen'),
    padding: const EdgeInsets.fromLTRB(14, 12, 14, 12),
    decoration: BoxDecoration(
      color: const Color(0xFF171D31),
      borderRadius: BorderRadius.circular(16),
      border: Border.all(color: const Color(0xFF2E395D)),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        OutlinedButton.icon(
          onPressed: () =>
              unawaited(_dim(context.tr('Ekranı açmak için dokun'))),
          icon: const Icon(Icons.brightness_2_outlined, size: 18),
          label: Text(context.tr('Ekranı karart')),
        ),
        const SizedBox(height: 8),
        Text(
          context.tr(
            'En hızlı çeviri için ekranı karart. Telefon biraz daha ısınır, pil daha çabuk azalır. Kilitlersen çeviri sürer ama yavaşlayabilir.',
          ),
          textAlign: TextAlign.center,
          style: const TextStyle(
            color: Color(0xFFB6C0D0),
            fontSize: 12.5,
            height: 1.45,
          ),
        ),
      ],
    ),
  );
}
