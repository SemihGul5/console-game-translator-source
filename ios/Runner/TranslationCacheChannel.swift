import Flutter
import Foundation
import Shared
import UIKit
import UniformTypeIdentifiers

/// iOS side of the translation cache screen (TranslationCacheDocuments.kt): DeepL and Gemini caches' limits,
/// clearing, and backups through the system's document picker (no broad file access; no cache data crosses to
/// Flutter, only counts and an opaque import token). The repository and the backup format are shared with Android
/// (shared/.../TranslationCacheRepository.kt, TranslationCacheBackup.kt), so a backup made on one platform imports on
/// the other. The live translators use the same caches (OcrService passes them to the OCR controller). The
/// developer contribution e-mail is not on iPhone for now (Semih, 2026-12-05). Main thread, file work on [worker].
final class TranslationCacheChannel: NSObject, UIDocumentPickerDelegate, UIAdaptivePresentationControllerDelegate {
  static let shared = TranslationCacheChannel()
  /// The limits (Android: SharedPreferences "translation_cache_limits" › "policy").
  static let policyKey = "translation_cache_policy"
  /// Android's suggested file name for an export.
  static let exportName = "Oyun Çevirmeni-ceviri-onbellegi.jsonl"

  let caches: IosTranslationCaches
  private let worker = DispatchQueue(label: "com.abrebostudio.consolegametranslator.translation-cache")
  private var changing = false
  private var pending: FlutterResult?
  private var exporting = false
  private var exportFile: URL?
  /// Touched only on [worker].
  private var stageToken: String?
  private let stageFile = FileManager.default.temporaryDirectory
    .appendingPathComponent("translation-cache-import.stage")

  private override init() {
    caches = IosTranslationCaches(directory: OcrService.translationCacheDirectory(),
                                  savedPolicy: UserDefaults.standard.dictionary(forKey: Self.policyKey))
    super.init()
    worker.async { [stageFile] in try? FileManager.default.removeItem(at: stageFile) }
  }

  /// The translation cache methods of `ps5_registration`; false for any other method.
  func handle(_ call: FlutterMethodCall, _ result: @escaping FlutterResult) -> Bool {
    switch call.method {
    case "getTranslationCacheStatus": work(result) { [self] in status() }
    case "saveTranslationCachePolicy":
      let policy = call.arguments as? [AnyHashable: Any] ?? [:]
      change(result) { [self] in try savePolicy(caches.configure(policy: policy)) }
    case "resetTranslationCachePolicy":
      change(result) { [self] in try savePolicy(caches.reset()) }
    case "clearTranslationCache":
      let provider = call.arguments as? String ?? ""
      change(result) { [self] in
        _ = try value(caches.clear(provider: provider))
        return status()
      }
    case "exportTranslationCache": pick(result, export: true)
    case "previewTranslationCacheImport": pick(result, export: false)
    case "commitTranslationCacheImport":
      let token = call.arguments as? String
      change(result) { [self] in
        defer {
          stageToken = nil
          try? FileManager.default.removeItem(at: stageFile)
        }
        guard let token, token == stageToken, FileManager.default.fileExists(atPath: stageFile.path) else {
          throw Failure.operation
        }
        _ = try value(caches.importFile(path: stageFile.path))
        return status()
      }
    case "cancelTranslationCacheImport":
      work(result) { [self] in
        stageToken = nil
        try? FileManager.default.removeItem(at: stageFile)
        return true
      }
    case "prepareTranslationCacheContribution", "openTranslationCacheContributionDraft",
         "discardTranslationCacheContribution":
      result(FlutterError(code: "IOS_NOT_AVAILABLE", message: "Bu özellik iPhone sürümünde henüz yok.", details: nil))
    default: return false
    }
    return true
  }

  // MARK: - Work (TranslationCacheDocuments.kt work / change)

  private enum Failure: Error {
    case operation
    case answer(String, String)
  }

  private var translating: Bool { OcrService.shared.translationRunning }

  /// Counts and limits, plus whether translation runs (the screen locks its buttons then). On [worker].
  private func status() -> Any? {
    var map = flutterValue(caches.statistics()) as? [String: Any] ?? [:]
    map["translationRunning"] = DispatchQueue.main.sync { translating }
    return map
  }

  private func value(_ answer: IosCloudAnswer) throws -> Any? {
    if let code = answer.code { throw Failure.answer(code, answer.message ?? "") }
    return answer.value
  }

  /// The policy Kotlin applied, saved for the next start.
  private func savePolicy(_ answer: IosCloudAnswer) throws -> Any? {
    guard let policy = try value(answer) as? [AnyHashable: Any] else { throw Failure.operation }
    // Plain numbers: Kotlin's boxed numbers are not property list values.
    let plain = policy.reduce(into: [String: Int]()) { saved, item in
      if let number = item.value as? NSNumber { saved["\(item.key)"] = number.intValue }
    }
    UserDefaults.standard.set(plain, forKey: Self.policyKey)
    return status()
  }

  private func work(_ result: @escaping FlutterResult, _ action: @escaping () throws -> Any?) {
    worker.async {
      do {
        let value = try action()
        DispatchQueue.main.async { result(value) }
      } catch let Failure.answer(code, message) {
        DispatchQueue.main.async { result(FlutterError(code: code, message: message, details: nil)) }
      } catch {
        DispatchQueue.main.async {
          result(FlutterError(code: "CACHE_OPERATION",
                              message: "Önbellek işlemi tamamlanamadı. Dosyayı ve kullanılabilir alanı kontrol et.",
                              details: nil))
        }
      }
    }
  }

  /// A change waits for the request being sent, then the translators look their lines up again. Not while
  /// translating (Android's rule).
  private func change(_ result: @escaping FlutterResult, _ action: @escaping () throws -> Any?) {
    if translating {
      return result(FlutterError(code: "CACHE_TRANSLATING", message: "Önbelleği değiştirmeden önce çeviriyi durdur.",
                                 details: nil))
    }
    if changing {
      return result(FlutterError(code: "CACHE_BUSY", message: "Önbellek işleminin tamamlanmasını bekle.", details: nil))
    }
    changing = true
    let finish: (Any?) -> Void = { [weak self] value in
      self?.changing = false
      result(value)
    }
    work(finish) {
      guard !DispatchQueue.main.sync(execute: { self.translating }) else { throw Failure.operation }
      OcrService.shared.awaitCloudWorkBeforeCacheChange()
      let value = try action()
      DispatchQueue.main.async { OcrService.shared.translationCacheChanged() }
      return value
    }
  }

  // MARK: - Document picker (TranslationCacheDocuments.kt pick / onActivityResult)

  private func pick(_ result: @escaping FlutterResult, export: Bool) {
    if pending != nil {
      return result(FlutterError(code: "CACHE_PICKER_BUSY", message: "Önce açık dosya seçimini tamamla.", details: nil))
    }
    guard let top = Self.topViewController() else {
      return result(FlutterError(code: "CACHE_NO_ACTIVITY", message: "Dosya seçimi için uygulamayı aç.", details: nil))
    }
    pending = result
    exporting = export
    if !export {
      return present(UIDocumentPickerViewController(forOpeningContentTypes: [.item], asCopy: true), on: top)
    }
    // The backup is written first; the picker then copies it where the user chooses.
    let file = FileManager.default.temporaryDirectory.appendingPathComponent(Self.exportName)
    worker.async { [self] in
      try? FileManager.default.removeItem(at: file)
      let written = caches.export(path: file.path).code == nil
      DispatchQueue.main.async { [self] in
        guard written, let top = Self.topViewController() else {
          try? FileManager.default.removeItem(at: file)
          return finishPick(FlutterError(code: "CACHE_OPERATION",
            message: "Önbellek işlemi tamamlanamadı. Dosyayı ve kullanılabilir alanı kontrol et.", details: nil))
        }
        exportFile = file
        present(UIDocumentPickerViewController(forExporting: [file], asCopy: true), on: top)
      }
    }
  }

  private func present(_ picker: UIDocumentPickerViewController, on top: UIViewController) {
    picker.delegate = self
    picker.allowsMultipleSelection = false
    top.present(picker, animated: true)
    picker.presentationController?.delegate = self
  }

  private func finishPick(_ value: Any?) {
    let result = pending
    pending = nil
    if let file = exportFile {
      exportFile = nil
      try? FileManager.default.removeItem(at: file)
    }
    result?(value)
  }

  func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
    guard let result = pending else { return }
    if exporting { return finishPick(["cancelled": false]) }
    pending = nil
    guard let picked = urls.first else { return result(["cancelled": true]) }
    work(result) { [self] in
      stageToken = nil
      try? FileManager.default.removeItem(at: stageFile)
      do {
        let size = (try FileManager.default.attributesOfItem(atPath: picked.path)[.size] as? NSNumber)?.int64Value
        guard let size, size <= TranslationCacheBackup.shared.MAX_FILE_BYTES else { throw Failure.operation }
        try FileManager.default.copyItem(at: picked, to: stageFile)
        try? FileManager.default.removeItem(at: picked) // The picker's own copy.
        var report = try value(caches.preview(path: stageFile.path)) as? [String: Any] ?? [:]
        report = flutterValue(report) as? [String: Any] ?? [:]
        let token = UUID().uuidString
        stageToken = token
        report["cancelled"] = false
        report["token"] = token
        return report
      } catch {
        try? FileManager.default.removeItem(at: stageFile)
        throw error
      }
    }
  }

  func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
    finishPick(["cancelled": true])
  }

  /// Swiped away: the same as cancelling.
  func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
    finishPick(["cancelled": true])
  }

  private static func topViewController() -> UIViewController? {
    guard var top = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
      .flatMap(\.windows).first(where: \.isKeyWindow)?.rootViewController else { return nil }
    while let presented = top.presentedViewController { top = presented }
    return top
  }
}
