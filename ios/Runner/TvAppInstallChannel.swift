import CryptoKit
import Flutter
import Foundation
import Security
import Shared
import UIKit

/// iOS side of "TV uygulamasını güncelle / kur" (stage 5a, Android: TvAppInstaller.kt): the TV has developer options
/// and network debugging on; the phone connects to its ADB port with this device's key (the TV asks to trust it once),
/// downloads the website's TV APK for the TV's ABI (https only, size and SHA-256 checked), pushes it, installs it over
/// the old one (`pm install -r`, settings and pairing are kept) and opens the app again. The ADB protocol is the
/// shared Kotlin one (AdbClient.kt, IosAdb.ios.kt). Steps, status keys and error codes are Android's; Dart polls
/// `getTvAppInstallStatus`. Steps run on [worker]; state is read from any thread under [lock].
final class TvAppInstallChannel: NSObject {
  static let shared = TvAppInstallChannel()
  static let tvPackage = "com.abrebostudio.consolegametranslator_tv"
  private static let remoteApk = "/data/local/tmp/oyuncevirmeni-tv.apk"
  private static let maxRedirects = 5

  struct Apk {
    let abi: String
    let url: URL
    let sha256: String
    let bytes: Int64
  }

  private let worker = DispatchQueue(label: "com.abrebostudio.consolegametranslator.tv-app-install")
  private let lock = NSLock()
  private var state: [String: Any] = ["step": "idle", "running": false]
  private var cancelled = false
  private var session: IosAdbSession?
  private var download: URLSessionTask?
  /// The size of the APK being pushed (the upload's progress).
  private var uploadBytes: Int64 = 1

  /// The TV app install methods of `ps5_registration`; false for any other method.
  func handle(_ call: FlutterMethodCall, _ result: @escaping FlutterResult) -> Bool {
    switch call.method {
    case "startTvAppInstall": start(call.arguments, result)
    case "getTvAppInstallStatus": result(locked { state })
    case "cancelTvAppInstall":
      cancel()
      result(nil)
    default: return false
    }
    return true
  }

  // MARK: - Start and cancel (RemotePlayController.kt startTvAppInstall, TvAppInstaller.start / cancel)

  private func start(_ arguments: Any?, _ result: @escaping FlutterResult) {
    let map = arguments as? [String: Any]
    let host = (map?["host"] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
    let port = (map?["port"] as? NSNumber)?.intValue ?? Int(AdbClient.companion.DEFAULT_PORT)
    let apks: [Apk] = ((map?["apks"] as? [Any]) ?? []).compactMap { raw in
      guard let apk = raw as? [String: Any], let link = apk["url"] as? String, link.hasPrefix("https://"),
            let url = URL(string: link),
            let sha256 = apk["sha256"] as? String, sha256.count == 64, sha256.allSatisfy(\.isHexDigit),
            let bytes = (apk["bytes"] as? NSNumber)?.int64Value, bytes > 0 else { return nil }
      return Apk(abi: apk["abi"] as? String ?? "universal", url: url, sha256: sha256.lowercased(), bytes: bytes)
    }
    if host.isEmpty || host.contains("/") || !(1...65535).contains(port) || apks.isEmpty {
      return result(FlutterError(code: "INVALID_ARGUMENT", message: "TV adresi veya indirme bilgisi geçersiz.",
                                 details: nil))
    }
    let started: Bool = locked {
      if state["running"] as? Bool == true { return false }
      cancelled = false
      state = ["step": "connecting", "progress": NSNull(), "running": true]
      return true
    }
    if started {
      // Leaving the app mid-update: ask iOS for time to finish (it suspends the app otherwise and the TV
      // connection ends: "connection_lost").
      let background = UIApplication.shared.beginBackgroundTask(withName: "TV app update")
      worker.async { [self] in
        run(host: host, port: port, apks: apks)
        DispatchQueue.main.async { UIApplication.shared.endBackgroundTask(background) }
      }
    }
    result(started)
  }

  private func cancel() {
    let (session, download): (IosAdbSession?, URLSessionTask?) = locked {
      cancelled = true
      return (self.session, self.download)
    }
    session?.cancel()
    download?.cancel()
  }

  // MARK: - The steps (TvAppInstaller.run)

  private struct InstallFailure: Error {
    let code: String
    let detail: String
  }

  private func run(host: String, port: Int, apks: [Apk]) {
    let session = IosAdbSession(key: AdbKeychainKey.shared, keyName: Self.keyName(), listener: Listener(self))
    locked { self.session = session }
    defer {
      session.close()
      locked { self.session = nil }
    }
    do {
      try check(session.connect(host: host, port: Int32(port)))
      try checkCancelled()
      let abiList = try check(session.shell(command: "getprop ro.product.cpu.abilist"))
      guard let apk = Self.chooseApk(apks, abiList: abiList.trimmingCharacters(in: .whitespacesAndNewlines)) else {
        let abi = try check(session.shell(command: "getprop ro.product.cpu.abi"))
        throw InstallFailure(code: "abi_unsupported", detail: abi.trimmingCharacters(in: .whitespacesAndNewlines))
      }
      let file = try downloaded(apk)
      try checkCancelled()
      locked { uploadBytes = max(apk.bytes, 1) }
      update("uploading", 0)
      try check(session.push(path: file.path, remotePath: Self.remoteApk))
      update("installing")
      let installed = try check(session.shell(command: "pm install -r \"\(Self.remoteApk)\""))
        .trimmingCharacters(in: .whitespacesAndNewlines)
      try check(session.shell(command: "rm -f \"\(Self.remoteApk)\""))
      if !installed.contains("Success") {
        let code = installed.range(of: "INSTALL_[A-Z_]+", options: .regularExpression).map { String(installed[$0]) }
        throw InstallFailure(code: "install_failed", detail: code ?? String(installed.prefix(200)))
      }
      update("starting")
      // The update stops the TV app; open it again so the phone can reconnect.
      try check(session.shell(command: "monkey -p \(Self.tvPackage) -c android.intent.category.LEANBACK_LAUNCHER 1"))
      update("done", running: false)
    } catch let failure as InstallFailure {
      fail(failure.code, failure.detail)
    } catch {
      fail(isCancelled ? "cancelled" : "connection_lost", "\(error)")
    }
  }

  /// The answer's text, or its error as an [InstallFailure]; a cancelled update fails as "cancelled".
  @discardableResult
  private func check(_ answer: IosAdbAnswer) throws -> String {
    if let code = answer.code {
      throw InstallFailure(code: isCancelled ? "cancelled" : code, detail: answer.detail)
    }
    return answer.text
  }

  private func checkCancelled() throws {
    if isCancelled { throw InstallFailure(code: "cancelled", detail: "") }
  }

  private var isCancelled: Bool { locked { cancelled } }

  /// The build for the TV's ABIs ([abiList] is ro.product.cpu.abilist); a universal one fits all.
  static func chooseApk(_ apks: [Apk], abiList: String) -> Apk? {
    if let universal = apks.first(where: { $0.abi == "universal" }) { return universal }
    let abis = abiList.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    for abi in abis {
      if let apk = apks.first(where: { $0.abi == abi }) { return apk }
    }
    return apks.count == 1 && abis.isEmpty ? apks[0] : nil
  }

  /// "OyunCevirmeni@iPad" (Android: "OyunCevirmeni@" + Build.MODEL); the TV shows it in its trust question.
  private static func keyName() -> String {
    let model = UIDevice.current.model.replacingOccurrences(of: "[^A-Za-z0-9._-]", with: "_",
                                                              options: .regularExpression)
    return "OyunCevirmeni@" + (model.isEmpty ? "iPhone" : model)
  }

  // MARK: - Download (TvAppInstaller.download)

  /// The APK in Caches/tv-app (once per checksum), size and SHA-256 checked.
  private func downloaded(_ apk: Apk) throws -> URL {
    let directory = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
      .appendingPathComponent("tv-app", isDirectory: true)
    try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    let target = directory.appendingPathComponent("\(apk.sha256).apk")
    if let size = (try? FileManager.default.attributesOfItem(atPath: target.path)[.size] as? NSNumber)?.int64Value,
       size == apk.bytes, Self.sha256(of: target) == apk.sha256 {
      return target
    }
    for old in (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? [] {
      try? FileManager.default.removeItem(at: old)
    }
    update("downloading", 0)
    let partial = directory.appendingPathComponent("download.part")
    do {
      try Downloader(apk: apk, file: partial, owner: self).run()
      try FileManager.default.moveItem(at: partial, to: target)
      return target
    } catch let failure as InstallFailure {
      try? FileManager.default.removeItem(at: partial)
      throw failure
    } catch {
      try? FileManager.default.removeItem(at: partial)
      if isCancelled { throw InstallFailure(code: "cancelled", detail: "") }
      throw InstallFailure(code: "download_failed", detail: error.localizedDescription)
    }
  }

  private static func sha256(of file: URL) -> String? {
    guard let handle = try? FileHandle(forReadingFrom: file) else { return nil }
    defer { try? handle.close() }
    var hasher = SHA256()
    while let chunk = try? handle.read(upToCount: 64 * 1024), !chunk.isEmpty { hasher.update(data: chunk) }
    return hasher.finalize().map { String(format: "%02x", $0) }.joined()
  }

  /// One download, blocking [worker]: https redirects only (at most 5), 15 s to connect and 30 s between data
  /// (Android's timeouts), the size and hash checked as the bytes arrive.
  private final class Downloader: NSObject, URLSessionDataDelegate {
    private let apk: Apk
    private let file: URL
    private weak var owner: TvAppInstallChannel?
    private let done = DispatchSemaphore(value: 0)
    private var output: FileHandle?
    private var hasher = SHA256()
    private var received: Int64 = 0
    private var redirects = 0
    private var failure: Error?

    init(apk: Apk, file: URL, owner: TvAppInstallChannel) {
      self.apk = apk
      self.file = file
      self.owner = owner
    }

    func run() throws {
      FileManager.default.createFile(atPath: file.path, contents: nil)
      output = try FileHandle(forWritingTo: file)
      defer { try? output?.close() }
      let configuration = URLSessionConfiguration.ephemeral
      configuration.timeoutIntervalForRequest = 30
      configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
      let session = URLSession(configuration: configuration, delegate: self, delegateQueue: nil)
      defer { session.finishTasksAndInvalidate() }
      var request = URLRequest(url: apk.url)
      request.timeoutInterval = 30
      let task = session.dataTask(with: request)
      guard owner?.register(task) == true else { throw InstallFailure(code: "cancelled", detail: "") }
      task.resume()
      done.wait()
      _ = owner?.register(nil)
      if let failure { throw failure }
      let hash = hasher.finalize().map { String(format: "%02x", $0) }.joined()
      if received != apk.bytes || hash != apk.sha256 {
        throw InstallFailure(code: "checksum", detail: "\(received) bytes, \(hash)")
      }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
      redirects += 1
      if request.url?.scheme != "https" {
        failure = InstallFailure(code: "download_failed", detail: "https only")
        return completionHandler(nil)
      }
      if redirects > maxRedirects {
        failure = InstallFailure(code: "download_failed", detail: "too many redirects")
        return completionHandler(nil)
      }
      completionHandler(request)
    }

    private var maxRedirects: Int { TvAppInstallChannel.maxRedirects }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
      let code = (response as? HTTPURLResponse)?.statusCode ?? 0
      if failure == nil, code != 200 {
        failure = InstallFailure(code: "download_failed", detail: "HTTP \(code)")
        return completionHandler(.cancel)
      }
      completionHandler(failure == nil ? .allow : .cancel)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
      guard failure == nil else { return }
      do {
        try output?.write(contentsOf: data)
      } catch {
        failure = InstallFailure(code: "download_failed", detail: "cache")
        return dataTask.cancel()
      }
      hasher.update(data: data)
      received += Int64(data.count)
      if received > apk.bytes + 1024 {
        failure = InstallFailure(code: "checksum", detail: "too large")
        return dataTask.cancel()
      }
      owner?.update("downloading", min(1, max(0, Double(received) / Double(max(apk.bytes, 1)))))
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
      if failure == nil, let error {
        failure = owner?.isCancelled == true
          ? InstallFailure(code: "cancelled", detail: "")
          : InstallFailure(code: "download_failed", detail: error.localizedDescription)
      }
      done.signal()
    }
  }

  /// The download [cancel] stops; false when the update was already cancelled.
  fileprivate func register(_ task: URLSessionTask?) -> Bool {
    locked {
      download = task
      return !cancelled
    }
  }

  // MARK: - State (TvAppInstaller.update / fail)

  fileprivate func update(_ step: String, _ progress: Double? = nil, running: Bool = true) {
    locked { state = ["step": step, "progress": progress.map { $0 as Any } ?? NSNull(), "running": running] }
  }

  private func fail(_ code: String, _ detail: String) {
    NSLog("TvAppInstall failed code=%@ detail=%@", code, detail)
    locked {
      state = ["step": "failed", "error": code, "detail": String(detail.prefix(300)), "running": false]
    }
  }

  @discardableResult
  fileprivate func locked<T>(_ work: () -> T) -> T {
    lock.lock()
    defer { lock.unlock() }
    return work()
  }

  /// The TV's trust question and the upload's progress.
  private final class Listener: NSObject, IosAdbListener {
    private weak var owner: TvAppInstallChannel?
    init(_ owner: TvAppInstallChannel) { self.owner = owner }

    func approvalNeeded() { owner?.update("approval") }

    func sent(bytes: Int64) {
      guard let owner else { return }
      let total = owner.locked { owner.uploadBytes }
      owner.update("uploading", min(1, max(0, Double(bytes) / Double(total))))
    }
  }
}

/// This device's ADB key (RSA 2048; Android: AdbKey in tv_adb_key.pk8). Kept in the Keychain for this device only,
/// so it never goes to a backup or another device, and the TV asks to trust it once.
final class AdbKeychainKey: NSObject, IosAdbKey {
  static let shared = AdbKeychainKey()
  private static let tag = Data("com.abrebostudio.consolegametranslator.adb-key".utf8)
  private let lock = NSLock()
  private var key: SecKey?

  func signToken(token: Data) -> Data? {
    guard let key = privateKey() else { return nil }
    return SecKeyCreateSignature(key, .rsaSignatureDigestPKCS1v15SHA1, token as CFData, nil) as Data?
  }

  func publicKeyPkcs1() -> Data? {
    guard let key = privateKey(), let publicKey = SecKeyCopyPublicKey(key) else { return nil }
    return SecKeyCopyExternalRepresentation(publicKey, nil) as Data?
  }

  /// The saved key, made on first use. If the Keychain refuses, a key for this update only (the TV asks again).
  private func privateKey() -> SecKey? {
    lock.lock()
    defer { lock.unlock() }
    if let key { return key }
    let query: [CFString: Any] = [kSecClass: kSecClassKey, kSecAttrApplicationTag: Self.tag,
                                  kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecReturnRef: true]
    var item: CFTypeRef?
    if SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let item,
       CFGetTypeID(item) == SecKeyGetTypeID() {
      key = (item as! SecKey)
      return key
    }
    func make(permanent: Bool) -> SecKey? {
      var privateAttributes: [CFString: Any] = [kSecAttrIsPermanent: permanent]
      if permanent {
        privateAttributes[kSecAttrApplicationTag] = Self.tag
        privateAttributes[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
      }
      let attributes: [CFString: Any] = [kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeySizeInBits: 2048,
                                         kSecPrivateKeyAttrs: privateAttributes]
      return SecKeyCreateRandomKey(attributes as CFDictionary, nil)
    }
    key = make(permanent: true) ?? make(permanent: false)
    return key
  }
}
