import 'package:flutter/foundation.dart';

/// Store-specific wording and links. Android keeps its Google Play text as is;
/// iPhone uses App Store text. Each variant is a complete Turkish source
/// message, so `context.tr` finds its translation unchanged.
class StorePlatform {
  const StorePlatform._();

  static bool get apple => defaultTargetPlatform == TargetPlatform.iOS;

  static String text(String googlePlay, String appStore) =>
      apple ? appStore : googlePlay;

  static Uri get manageSubscriptions => apple
      ? Uri.https('apps.apple.com', '/account/subscriptions')
      : Uri.https('play.google.com', '/store/account/subscriptions');
}
