import CryptoKit
import Foundation
import Security
import Shared

/// The encrypted voice packs on this device (docs/seslendirme/guvenli-paket.tr.md, "İstemci"): Dart downloads and
/// checks the files into `root/<packId>/` (Application Support, excluded from backup), gets the pack key from the
/// server and hands it here. The key is kept in the Keychain (this device only, after first unlock); recordings
/// are decrypted in memory only. Android: SecureVoiceStore.kt.
enum SecureVoiceStore {
  private static let keychainService = "com.abrebostudio.consolegametranslator.voice-pack-key"
  private static let nonceBytes = 12
  private static let tagBytes = 16
  private static let packIdPattern = try! NSRegularExpression(
    pattern: "^[a-z0-9][a-z0-9-]{0,63}\\.[a-z]{2,8}\\.voice\\.[0-9a-f]{16}$")

  static func isValidPackId(_ packId: String?) -> Bool {
    guard let packId else { return false }
    let range = NSRange(packId.startIndex..., in: packId)
    return packIdPattern.firstMatch(in: packId, range: range) != nil
  }

  /// Application Support/voices, not in backups, kept across app updates.
  static func root() throws -> URL {
    let support = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                              appropriateFor: nil, create: true)
    var url = support.appendingPathComponent("voices", isDirectory: true)
    try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
    var values = URLResourceValues()
    values.isExcludedFromBackup = true
    try url.setResourceValues(values)
    return url
  }

  static func packDir(_ packId: String) throws -> URL {
    guard isValidPackId(packId) else { throw StoreError.invalidPackId }
    return try root().appendingPathComponent(packId, isDirectory: true)
  }

  enum StoreError: Error { case invalidPackId, invalidKey, keychain(OSStatus), recordOutsidePart }

  // MARK: - Keys (Keychain)

  static func storeKey(_ key: Data, packId: String) throws {
    guard isValidPackId(packId) else { throw StoreError.invalidPackId }
    guard key.count == 32 else { throw StoreError.invalidKey }
    deleteKey(packId: packId)
    let attributes: [String: Any] = [
      kSecClass as String: kSecClassGenericPassword,
      kSecAttrService as String: keychainService,
      kSecAttrAccount as String: packId,
      kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
      kSecValueData as String: key,
    ]
    let status = SecItemAdd(attributes as CFDictionary, nil)
    guard status == errSecSuccess else { throw StoreError.keychain(status) }
  }

  static func loadKey(packId: String) -> Data? {
    guard isValidPackId(packId) else { return nil }
    let query: [String: Any] = [
      kSecClass as String: kSecClassGenericPassword,
      kSecAttrService as String: keychainService,
      kSecAttrAccount as String: packId,
      kSecReturnData as String: true,
      kSecMatchLimit as String: kSecMatchLimitOne,
    ]
    var item: CFTypeRef?
    guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
          let data = item as? Data, data.count == 32 else { return nil }
    return data
  }

  /// Forgets [packId]'s key; every key when nil (Premium ended).
  static func deleteKey(packId: String?) {
    var query: [String: Any] = [
      kSecClass as String: kSecClassGenericPassword,
      kSecAttrService as String: keychainService,
    ]
    if let packId { query[kSecAttrAccount as String] = packId }
    SecItemDelete(query as CFDictionary)
  }

  // MARK: - Records

  /// A record of the pack: nonce (12) | AES-256-GCM ciphertext + tag (16), AAD = packId (CryptoKit's combined form).
  static func decrypt(key: Data, packId: String, record: Data) throws -> Data {
    guard record.count > nonceBytes + tagBytes else { throw StoreError.recordOutsidePart }
    let box = try AES.GCM.SealedBox(combined: record)
    return try AES.GCM.open(box, using: SymmetricKey(data: key), authenticating: Data(packId.utf8))
  }

  /// The pack ready to play: the key and the decrypted index.
  final class Opened {
    let packId: String
    let dir: URL
    let pack: VoicePack
    private let key: Data

    init(packId: String, dir: URL, key: Data, pack: VoicePack) {
      self.packId = packId
      self.dir = dir
      self.key = key
      self.pack = pack
    }

    /// [clip]'s recording (an Ogg/Opus file) decrypted in memory; never written to disk.
    func recording(_ clip: VoiceClip) throws -> Data {
      let url = dir.appendingPathComponent(VoicePack.companion.partFileName(part: clip.part))
      let handle = try FileHandle(forReadingFrom: url)
      defer { try? handle.close() }
      let size = try handle.seekToEnd()
      guard clip.offset >= 0, UInt64(clip.offset) + UInt64(clip.length) <= size else {
        throw StoreError.recordOutsidePart
      }
      try handle.seek(toOffset: UInt64(clip.offset))
      guard let record = try handle.read(upToCount: Int(clip.length)), record.count == Int(clip.length) else {
        throw StoreError.recordOutsidePart
      }
      return try SecureVoiceStore.decrypt(key: key, packId: packId, record: record)
    }
  }

  /// Opens [packId]: its key and index. Nil when either is missing or does not open. Any thread.
  static func open(packId: String) -> Opened? {
    guard let key = loadKey(packId: packId), let dir = try? packDir(packId),
          let index = try? Data(contentsOf: dir.appendingPathComponent("index.bin")),
          let plain = try? decrypt(key: key, packId: packId, record: index),
          let json = String(data: plain, encoding: .utf8),
          let pack = try? VoicePack.companion.parse(indexJson: json, packId: packId) else { return nil }
    return Opened(packId: packId, dir: dir, key: key, pack: pack)
  }
}
