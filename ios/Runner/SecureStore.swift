import Foundation
import Security

/// Keychain storage for secrets (Android keeps these in Keystore-encrypted files).
/// Items stay on this device and are readable after the first unlock.
enum SecureStore {
  private static let service = "com.abrebostudio.consolegametranslator"

  private static func query(_ account: String) -> [String: Any] {
    [kSecClass as String: kSecClassGenericPassword,
     kSecAttrService as String: service,
     kSecAttrAccount as String: account]
  }

  static func read(_ account: String) -> String? {
    var request = query(account)
    request[kSecReturnData as String] = true
    request[kSecMatchLimit as String] = kSecMatchLimitOne
    var item: CFTypeRef?
    guard SecItemCopyMatching(request as CFDictionary, &item) == errSecSuccess,
          let data = item as? Data else { return nil }
    return String(data: data, encoding: .utf8)
  }

  @discardableResult
  static func write(_ account: String, _ value: String?) -> Bool {
    guard let value else { return delete(account) }
    let data = Data(value.utf8)
    let update = [kSecValueData as String: data] as CFDictionary
    let status = SecItemUpdate(query(account) as CFDictionary, update)
    if status == errSecSuccess { return true }
    guard status == errSecItemNotFound else { return false }
    var item = query(account)
    item[kSecValueData as String] = data
    item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
    return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
  }

  @discardableResult
  static func delete(_ account: String) -> Bool {
    let status = SecItemDelete(query(account) as CFDictionary)
    return status == errSecSuccess || status == errSecItemNotFound
  }
}
