import 'package:flutter/foundation.dart';

/// Finding the PS5 and the TV receiver with a UDP broadcast needs Apple's
/// multicast networking entitlement on iPhone. There every address is asked by
/// itself instead: LanScan for the TV, ConsoleLocator.swift for the PS5.
abstract final class LanDiscovery {
  static bool get broadcastAvailable =>
      defaultTargetPlatform != TargetPlatform.iOS;
}
