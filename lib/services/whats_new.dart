import 'package:flutter/services.dart';

import 'tv_output_service.dart';

/// One piece of news in the "Yenilikler" window.
enum WhatsNewItem { samsung, lg }

/// "Yenilikler": shown once after an update brought something the user has to
/// do something for. People who install the app for the first time never see
/// it, nor do they see old news after their first update.
class WhatsNew {
  WhatsNew._();

  /// Raise it, and change the texts in WhatsNewDialog, for the next news.
  static const news = 1;

  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  /// The phone was updated to this news and has not shown it yet. Not on
  /// iPhone, which does not have the method: no news there needs a window.
  static Future<bool> pending() async {
    try {
      return await _channel.invokeMethod<bool>('isWhatsNewPending', news) ??
          false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  static Future<void> markSeen() async {
    try {
      await _channel.invokeMethod<void>('setWhatsNewSeen', news);
    } on PlatformException {
      // The window may show once more; nothing else depends on it.
    } on MissingPluginException {
      // Preview only.
    }
  }

  /// What concerns this user. Samsung was never remembered before this news,
  /// so everyone without a saved TV gets both.
  static List<WhatsNewItem> itemsFor({
    required bool tvSaved,
    required TvOutputKind kind,
  }) => !tvSaved
      ? WhatsNewItem.values
      : switch (kind.brand) {
          TvOutputKind.samsung => const [WhatsNewItem.samsung],
          TvOutputKind.lg => const [WhatsNewItem.lg],
          _ => const [],
        };
}
