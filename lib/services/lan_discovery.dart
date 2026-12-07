import 'package:flutter/foundation.dart';

/// Finding the PS5 and the TV receiver uses UDP broadcast, which on iPhone needs
/// Apple's multicast networking entitlement. Until Apple approves it, iPhone
/// users type the address in by hand.
abstract final class LanDiscovery {
  static bool get available => defaultTargetPlatform != TargetPlatform.iOS;
}
