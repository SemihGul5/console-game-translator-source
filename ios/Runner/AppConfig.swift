import CryptoKit
import Foundation

/// Values from Runner/Secrets.xcconfig, passed through Info.plist
/// (the iOS counterpart of Android's BuildConfig fields from access.properties).
enum AppConfig {
  private static func value(_ key: String) -> String {
    (Bundle.main.object(forInfoDictionaryKey: key) as? String)?
      .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
  }

  static var revenueCatPublicKey: String { value("RevenueCatPublicKey") }
  static var privacyUrl: String { value("PrivacyPolicyUrl") }
  static var termsUrl: String { value("TermsOfUseUrl") }
}

enum Sha256 {
  static func hex(_ data: Data) -> String {
    SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
  }
}
