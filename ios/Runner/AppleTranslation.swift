import Foundation
import SwiftUI
import Translation
import UIKit

/// Apple Çeviri (stage 3e-6): Apple's on-device Translation framework as a translation engine, beside ML Kit.
/// iOS 26+ only (Semih, 2026-12-05): from iOS 26 a session for installed languages translates without any UI
/// (`TranslationSession(installedSource:target:)`), which the OCR controller needs. Language packs download only
/// through Apple's own sheet (`prepareTranslation()` inside a SwiftUI `translationTask`), from the settings.
/// Language codes are the app's (ML Kit's: "en", "tr", "zh"); Apple's languages map to them by language code.
enum AppleTranslation {
  static var isAvailable: Bool {
    if #available(iOS 26.0, *) { return true }
    return false
  }

  private static let lock = NSLock()
  /// App code → Apple's `Locale.Language` (iOS 16+; kept untyped for the iOS 15.5 deployment target).
  private static var languageMap: [String: Any] = [:]

  /// The app codes Apple Çeviri offers, as last loaded ([load]); empty below iOS 26 or before loading.
  static var codes: Set<String> {
    lock.lock()
    defer { lock.unlock() }
    return Set(languageMap.keys)
  }

  @available(iOS 26.0, *)
  static func language(_ code: String) -> Locale.Language? {
    lock.lock()
    defer { lock.unlock() }
    return languageMap[code] as? Locale.Language
  }

  /// Loads Apple's supported languages once (at launch and before the language list is shown).
  static func load() async {
    guard #available(iOS 26.0, *) else { return }
    var map: [String: Locale.Language] = [:]
    for language in await LanguageAvailability().supportedLanguages {
      guard let code = language.languageCode?.identifier.lowercased() else { continue }
      // One Apple language per app code; Chinese is Simplified, as ML Kit's "zh".
      if map[code] == nil || (code == "zh" && language.script?.identifier == "Hans") { map[code] = language }
    }
    lock.lock()
    languageMap = map
    lock.unlock()
  }

  /// Whether the packs for [source] → [target] are installed ("installed"), downloadable ("supported") or not
  /// offered ("unsupported").
  static func status(_ source: String, _ target: String) async -> String {
    guard #available(iOS 26.0, *) else { return "unsupported" }
    if codes.isEmpty { await load() }
    guard source != target, let from = language(source), let to = language(target) else { return "unsupported" }
    switch await LanguageAvailability().status(from: from, to: to) {
    case .installed: return "installed"
    case .supported: return "supported"
    default: return "unsupported"
    }
  }

  /// The settings' language list (`getTranslationLanguageModels` with Apple Çeviri), in ML Kit's row shape:
  /// "downloaded" is whether the language's pack is on the device (its pair with English; English with Turkish).
  static func languageModels() async -> [[String: Any]] {
    if codes.isEmpty { await load() }
    let turkish = Locale(identifier: "tr")
    let english = Locale(identifier: "en")
    var rows: [[String: Any]] = []
    for code in codes.sorted() {
      let partner = code == "en" ? "tr" : "en"
      let installed = await status(code, partner) == "installed"
      rows.append([
        "code": code,
        "name": turkish.localizedString(forLanguageCode: code) ?? code,
        "englishName": english.localizedString(forLanguageCode: code) ?? code,
        "nativeName": Locale(identifier: code).localizedString(forLanguageCode: code) ?? code,
        "downloaded": installed,
      ])
    }
    return rows
  }

  /// Translates with installed packs only; nil on any failure (missing pack, unsupported pair).
  static func translate(_ source: String, _ target: String, _ text: String, done: @escaping (String?) -> Void) {
    guard #available(iOS 26.0, *), let from = language(source), let to = language(target) else { return done(nil) }
    Task { done(await Translator.shared.translate(text, from: from, to: to)) }
  }

  /// Shows Apple's download sheet for [source] → [target] (a no-op when installed); [done] on the main thread with
  /// whether the packs are installed afterwards.
  @MainActor
  static func download(_ source: String, _ target: String, done: @escaping (Bool) -> Void) {
    guard #available(iOS 26.0, *), let from = language(source), let to = language(target),
          let top = topViewController() else { return done(false) }
    var host: UIHostingController<DownloadView>?
    let view = DownloadView(source: from, target: to) { prepared in
      host?.dismiss(animated: false) {
        Task {
          let installed = await status(source, target) == "installed"
          await MainActor.run { done(prepared && installed) }
        }
      }
    }
    let controller = UIHostingController(rootView: view)
    controller.modalPresentationStyle = .overFullScreen
    controller.view.backgroundColor = .clear
    host = controller
    top.present(controller, animated: false)
  }

  @MainActor
  private static func topViewController() -> UIViewController? {
    guard var top = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
      .flatMap(\.windows).first(where: \.isKeyWindow)?.rootViewController else { return nil }
    while let presented = top.presentedViewController { top = presented }
    return top
  }

  /// A clear view that only hosts Apple's download sheet (the session exists only inside `translationTask`).
  @available(iOS 26.0, *)
  struct DownloadView: View {
    let source: Locale.Language
    let target: Locale.Language
    let finish: (Bool) -> Void

    var body: some View {
      Color.clear
        .ignoresSafeArea()
        .translationTask(source: source, target: target) { session in
          let prepared: Bool
          do {
            try await session.prepareTranslation()
            prepared = true
          } catch {
            prepared = false
          }
          await MainActor.run { finish(prepared) }
        }
    }
  }

  /// One session per language pair, kept while the pair stays; a failed one is made again next time.
  @available(iOS 26.0, *)
  private actor Translator {
    static let shared = Translator()
    private var session: TranslationSession?
    private var pair = ""

    func translate(_ text: String, from: Locale.Language, to: Locale.Language) async -> String? {
      let key = "\(from.minimalIdentifier)>\(to.minimalIdentifier)"
      if pair != key || session == nil {
        session = TranslationSession(installedSource: from, target: to)
        pair = key
      }
      do {
        return try await session?.translate(text).targetText
      } catch {
        session = nil
        return nil
      }
    }
  }
}
