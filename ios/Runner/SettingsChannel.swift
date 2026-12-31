import Flutter
import Foundation
import Shared
import StoreKit
import UIKit

/// iOS side of `com.abrebostudio.consolegametranslator/ps5_registration`, stage 1:
/// settings and storage only. Keys, defaults and validation follow
/// RemotePlayController.kt so Dart sees the same values on both platforms.
/// Remote Play (stage 2), OCR/translation engines (stage 3) and model downloads
/// (stage 5) answer with an idle state or `IOS_NOT_AVAILABLE`; the TV app install is in TvAppInstallChannel.
final class SettingsChannel {
  static let name = "com.abrebostudio.consolegametranslator/ps5_registration"
  private static let appLanguages: Set<String> = ["system", "tr", "en", "ar", "th", "hu", "fa", "vi", "id", "cs", "uk"]
  /// Model C (HPLT) never comes to iOS, nor Model A (OPUS; Semih, 2026-12-06): an old "hplt" or "opus" value falls
  /// back to ML Kit ("Yerel - Hızlı").
  private static let engines: Set<String> = ["mlkit", "deepl", "gemini", "apple"]
  private static let geminiModel = "gemini-3.5-flash-lite"
  private static let geminiMaxKeys = 5

  private let prefs = UserDefaults.standard
  /// The selected game's translation pack (shared/iosMain GameMemories.ios.kt); the OCR layer reads it (3e).
  static let gameMemories = IosGameMemories(cacheRoot: gameCatalogDirectory().path)

  static func gameCatalogDirectory() -> URL {
    FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
      .appendingPathComponent("game_catalog", isDirectory: true)
  }
  private let channel: FlutterMethodChannel

  init(messenger: FlutterBinaryMessenger) {
    channel = FlutterMethodChannel(name: Self.name, binaryMessenger: messenger)
    applyFreshInstallDefaults()
    _ = translationEngine() // Migrate a retired engine before Dart reads settings.
    channel.setMethodCallHandler { [weak self] call, result in
      self?.handle(call, result) ?? result(FlutterMethodNotImplemented)
      // The OCR controller follows every saved setting it reads (RemotePlayController.kt configureSubtitleOcr).
      if Self.ocrSettingMethods.contains(call.method) { OcrService.shared.reconfigure() }
    }
    OcrService.shared.settings = { [weak self] in
      guard let self else { return ([:], "mlkit", nil) }
      // The cloud keys come from the Keychain with every configuration (Android: the credential stores).
      var settings = self.subtitleSettings()
      settings["deepLApiKey"] = SecureStore.read("deepl_api_key") ?? ""
      settings["geminiApiKeys"] = self.geminiKeys()
      return (settings, self.translationEngine(), self.prefs.string(forKey: "selected_game_id"))
    }
  }

  /// "Ekran yazıları" and "Oyundaki renkler" start on for a new user (Android: FreshInstall.kt). iOS tells no install
  /// time to compare, so whoever has saved a setting, a game or a setup step is not new. Decided once.
  private func applyFreshInstallDefaults() {
    let decided = "fresh_install_defaults_decided"
    guard !prefs.bool(forKey: decided) else { return }
    prefs.set(true, forKey: decided)
    let own = Bundle.main.bundleIdentifier.flatMap { prefs.persistentDomain(forName: $0) } ?? [:]
    let usedBefore = ["font_size", "selected_game_id", "translation_engine", "app_language", "screen_text",
                      "preferred_source_language", "preferred_target_language", "tv_app_update_prompted_code",
                      "game_library_target", "setup_checklist_json", "subtitle_setup_prompt_dismissed", "tv_pairing_address"]
    guard !usedBefore.contains(where: { own[$0] != nil }) else { return }
    prefs.set(true, forKey: "screen_text")
    prefs.set(true, forKey: "speaker_colors")
  }

  private static let ocrSettingMethods: Set<String> = [
    "saveSubtitleSettings", "saveSelectedGameId", "commitGameTranslationSelection", "setTranslationEngine",
    "saveGameLibraryTargetLanguage", "clearDeepLApiKey", "clearGeminiApiKey", "removeGeminiApiKey",
  ]
  /// DeepL/Gemini requests and checks, one at a time off the main thread (Android: deepLWorker).
  private static let cloudQueue = DispatchQueue(label: "cloud-settings", qos: .userInitiated)

  // MARK: - Dispatch

  private func handle(_ call: FlutterMethodCall, _ result: @escaping FlutterResult) {
    if RemotePlayController.shared.handle(call, result) { return }
    if VoicePackPlayer.shared.handle(call, result) { return }
    if BackgroundPiP.shared.handle(call, result) { return }
    if TranslationCacheChannel.shared.handle(call, result) { return }
    if TvAppInstallChannel.shared.handle(call, result) { return }
    let args = call.arguments
    switch call.method {
    case "getGameCatalogAppCheckDebugToken":
      // The Apple debug provider prints its token to the Xcode console instead.
      result(nil)
    case "getGameCatalogCacheDirectory":
      result(Self.gameCatalogDirectory().path)
    case "getAppInfo":
      let info = Bundle.main.infoDictionary ?? [:]
      result([
        "version": info["CFBundleShortVersionString"] as? String ?? "",
        "build": Int(info["CFBundleVersion"] as? String ?? "") ?? 0,
        "privacyUrl": AppConfig.privacyUrl,
        "termsUrl": AppConfig.termsUrl,
      ])

    case "getAppLanguage":
      let saved = prefs.string(forKey: "app_language") ?? "system"
      result(Self.appLanguages.contains(saved) ? saved : "system")
    case "setAppLanguage":
      guard let language = args as? String, Self.appLanguages.contains(language) else {
        return result(error("INVALID_APP_LANGUAGE", "Dil tercihi kaydedilemedi. Tekrar dene."))
      }
      prefs.set(language, forKey: "app_language")
      result(true)

    case "getSubtitleSettings": result(subtitleSettings())
    case "saveSubtitleSettings":
      guard let settings = args as? [String: Any] else {
        return result(error("INVALID_SUBTITLE_SETTINGS", "Altyazı ayarları okunamadı."))
      }
      saveSubtitleSettings(settings)
      result(true)
    case "updateSubtitleSettingsRuntime": result(true)
    case "getSubtitleProfiles":
      let raw = prefs.string(forKey: "profiles_json")
      result(raw.flatMap { Self.isJsonArray($0) ? $0 : nil } ?? "[]")
    case "saveSubtitleProfiles": saveSubtitleProfiles(args, result)
    case "getSubtitleSnapshot": subtitleSnapshot(args, result)
    case "captureSubtitleSnapshot":
      result(error("VIDEO_VIEW_UNAVAILABLE", "PS5 görüntü alanı hazır değil."))

    case "getSelectedGameId": result(prefs.string(forKey: "selected_game_id"))
    case "saveSelectedGameId":
      if let id = args as? String, !id.trimmingCharacters(in: .whitespaces).isEmpty {
        prefs.set(id, forKey: "selected_game_id")
      } else {
        prefs.removeObject(forKey: "selected_game_id")
      }
      result(true)
    case "setGameTranslationMemory":
      let contentKey = (args as? [String: Any])?["contentKey"] as? String
      Self.gameMemories.load(arguments: args as? [AnyHashable: Any], progress: { [weak self] percent in
        self?.channel.invokeMethod("gameMemoryProgress",
                                   arguments: ["contentKey": contentKey ?? "", "percent": percent.intValue])
      }) { value, code, message in
        // Dart shows one general message for every failure; the reason goes to the device log.
        if let code {
          NSLog("GameTranslatePack load failed code=%@ message=%@", code, message ?? "-")
          result(FlutterError(code: code, message: message, details: nil))
        } else {
          result(flutterValue(value))
        }
      }
    case "activateCachedGameTranslationMemory":
      result(flutterValue(Self.gameMemories.activateCached(arguments: args as? [AnyHashable: Any])))
    case "commitGameTranslationSelection": commitGameTranslationSelection(args, result)
    case "forgetGameTranslationMemory":
      Self.gameMemories.forget(arguments: args)
      result(true)
    case "testOcrSelectedRegion": testOcrSelectedRegion(args, result)
    case "getGameLibraryTargetLanguage": result(prefs.string(forKey: "game_library_target") ?? "tr")
    case "saveGameLibraryTargetLanguage":
      saveLanguage(args, key: "game_library_target", code: "INVALID_GAME_LANGUAGE",
                   message: "Hedef dil kodu geçersiz.", result)
    case "getPreferredSourceLanguage": result(prefs.string(forKey: "preferred_source_language"))
    case "savePreferredSourceLanguage":
      saveLanguage(args, key: "preferred_source_language", code: "INVALID_SOURCE_LANGUAGE",
                   message: "Kaynak dil kodu geçersiz.", result)
    case "getPreferredTargetLanguage": result(prefs.string(forKey: "preferred_target_language"))
    case "savePreferredTargetLanguage":
      saveLanguage(args, key: "preferred_target_language", code: "INVALID_TARGET_LANGUAGE",
                   message: "Hedef dil kodu geçersiz.", result)

    case "getSubtitleSetupPromptDismissed":
      result(prefs.bool(forKey: "subtitle_setup_prompt_dismissed"))
    case "setSubtitleSetupPromptDismissed":
      guard let dismissed = args as? Bool else {
        return result(error("INVALID_ARGUMENT", "Uyarı tercihi geçersiz."))
      }
      prefs.set(dismissed, forKey: "subtitle_setup_prompt_dismissed")
      result(true)
    case "getTvAppUpdatePrompted": result(prefs.integer(forKey: "tv_app_update_prompted_code"))
    case "setTvAppUpdatePrompted":
      guard let code = (args as? NSNumber)?.intValue else {
        return result(error("INVALID_ARGUMENT", "Sürüm kodu geçersiz."))
      }
      prefs.set(code, forKey: "tv_app_update_prompted_code")
      result(nil)
    // StoreReview (Dart): good sessions so far, -1 once the rating window was asked for.
    case "getStoreReviewSessions": result(prefs.integer(forKey: "store_review_sessions"))
    case "saveStoreReviewSessions":
      guard let sessions = (args as? NSNumber)?.intValue else {
        return result(error("INVALID_ARGUMENT", "Oturum sayısı geçersiz."))
      }
      prefs.set(sessions, forKey: "store_review_sessions")
      result(nil)
    case "requestStoreReview":
      // The App Store's own rating window; Apple decides whether it shows and never says.
      let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        .first { $0.activationState == .foregroundActive }
      if let scene { SKStoreReviewController.requestReview(in: scene) }
      result(scene != nil)
    case "getSetupChecklist":
      let data = (prefs.string(forKey: "setup_checklist_json") ?? "[]").data(using: .utf8)!
      let values = (try? JSONSerialization.jsonObject(with: data)) as? [Any] ?? []
      result(values.map { ($0 as? Bool) ?? false })
    case "saveSetupChecklist":
      guard let checks = args as? [Any], checks.count <= 16,
            checks.allSatisfy({ Self.isBool($0) }) else {
        return result(error("INVALID_SETUP_CHECKLIST", "Kurulum işaretleri geçersiz."))
      }
      prefs.set(Self.json(checks.map { ($0 as! NSNumber).boolValue }), forKey: "setup_checklist_json")
      result(true)

    case "getTranslationEngine": result(translationEngine())
    case "setTranslationEngine":
      guard let engine = args as? String, Self.engines.contains(engine) else {
        return result(error("INVALID_TRANSLATION_ENGINE", "Çeviri motoru seçimi geçersiz."))
      }
      prefs.set(engine, forKey: "translation_engine")
      result(true)
    case "getHpltModelStatus": result(false)
    case "downloadHpltModel":
      result(error("HPLT_UNSUPPORTED", "Model C iPhone'da kullanılamıyor."))

    // Translation engines and model downloads arrive in stages 3 and 5.
    case "isAppleTranslationAvailable": result(AppleTranslation.isAvailable)
    case "getTranslationLanguageModels":
      // Apple Çeviri's languages while it is the engine (3e-6), else ML Kit's.
      if translationEngine() == "apple" {
        Task {
          let rows = await AppleTranslation.languageModels()
          await MainActor.run { result(rows) }
        }
      } else {
        result(OcrService.shared.translationLanguageModels())
      }
    case "downloadTranslationLanguage" where translationEngine() == "apple":
      // Apple's own sheet, for the language's pair with English (English: with Turkish).
      guard let code = args as? String, AppleTranslation.codes.contains(code) else {
        return result(error("UNSUPPORTED_TRANSLATION_LANGUAGE", "Bu çeviri dili desteklenmiyor."))
      }
      Task { @MainActor in
        AppleTranslation.download(code, code == "en" ? "tr" : "en") { ok in
          result(ok ? true : self.error("TRANSLATION_MODEL_DOWNLOAD_FAILED",
                                       "Dil paketi indirilemedi. İnternet bağlantını kontrol edip yeniden dene."))
          OcrService.shared.reconfigure()
        }
      }
    case "downloadTranslationLanguage":
      guard let code = args as? String, OcrService.shared.supportsTranslation(code) else {
        return result(error("UNSUPPORTED_TRANSLATION_LANGUAGE", "Bu çeviri dili desteklenmiyor."))
      }
      OcrService.shared.downloadTranslationLanguage(code) { ok in
        result(ok ? true : self.error("TRANSLATION_MODEL_DOWNLOAD_FAILED",
                                     "Dil paketi indirilemedi. İnternet bağlantını kontrol edip yeniden dene."))
      }
    case "prepareTranslationModels": prepareTranslationModels(result)
    case "getOfflineTranslationModels": result([Any]())
    case "getOpusModelStatus": result(false)
    case "getGeminiRuntimeStatus": OcrService.shared.geminiRuntimeStatus { status in result(status) }
    case "saveDeepLApiKey":
      let value = args as? String ?? ""
      cloudCall(result, { IosCloudCalls.shared.saveDeepLKey(value: value) }) { answer in
        guard let key = answer as? String, SecureStore.write("deepl_api_key", key) else {
          return self.error("DEEPL_KEY_STORAGE", "DeepL anahtarı kaydedilemedi. Tekrar dene.")
        }
        OcrService.shared.reconfigure()
        return true
      }
    case "testDeepLConnection":
      let key = SecureStore.read("deepl_api_key") ?? ""
      cloudCall(result, { IosCloudCalls.shared.testDeepL(key: key) })
    case "getDeepLUsage":
      let key = SecureStore.read("deepl_api_key") ?? ""
      cloudCall(result, { IosCloudCalls.shared.deepLUsage(key: key) })
    case "getDeepLTranslationLanguages":
      let key = SecureStore.read("deepl_api_key") ?? ""
      cloudCall(result, { IosCloudCalls.shared.deepLLanguages(key: key) })
    case "saveGeminiApiKey":
      let value = args as? String ?? ""
      let saved = geminiKeys()
      cloudCall(result, { IosCloudCalls.shared.addGeminiKey(saved: saved, value: value) }) { answer in
        guard let keys = answer as? [String], SecureStore.write("gemini_api_keys", Self.json(keys)) else {
          return self.error("GEMINI_KEY_STORAGE", "Gemini anahtarı kaydedilemedi. Tekrar dene.")
        }
        OcrService.shared.reconfigure()
        return true
      }
    case "testGeminiConnection":
      let key = geminiKeys().first ?? ""
      cloudCall(result, { IosCloudCalls.shared.testGemini(key: key) })
    case "getDeepLSettings": result(["hasKey": !(SecureStore.read("deepl_api_key") ?? "").isEmpty])
    case "clearDeepLApiKey":
      SecureStore.delete("deepl_api_key")
      result(true)
    case "getGeminiSettings": result(geminiMetadata(geminiKeys()))
    case "clearGeminiApiKey":
      SecureStore.delete("gemini_api_keys")
      result(true)
    case "removeGeminiApiKey":
      let id = args as? String ?? ""
      let keys = geminiKeys().filter { Self.geminiKeyId($0) != id }
      SecureStore.write("gemini_api_keys", keys.isEmpty ? nil : Self.json(keys))
      result(geminiMetadata(keys))

    // TV pairing: secrets in the Keychain, the rest in preferences.
    case "getSmartTvPairing": result(SecureStore.read("smart_tv_pairing"))
    case "saveSmartTvPairing":
      let record = args as? String
      if let record, record.count > 4096 {
        return result(error("TV_PAIRING_SAVE_FAILED", "TV eşleştirme bilgileri geçersiz."))
      }
      guard SecureStore.write("smart_tv_pairing", record) else {
        return result(error("TV_PAIRING_SAVE_FAILED", "TV eşleştirmesi kaydedilemedi."))
      }
      result(true)
    case "getTvPairing":
      result([
        "address": prefs.string(forKey: "tv_pairing_address") as Any,
        "sessionToken": SecureStore.read("tv_pairing_session_token") as Any,
        "certificateFingerprint": prefs.string(forKey: "tv_pairing_certificate") as Any,
      ])
    case "saveTvPairing": saveTvPairing(args, result)
    case "clearTvPairing":
      prefs.removeObject(forKey: "tv_pairing_address")
      prefs.removeObject(forKey: "tv_pairing_certificate")
      SecureStore.delete("tv_pairing_session_token")
      result(true)
    case "getTvPairingAddress": result(prefs.string(forKey: "tv_pairing_address"))
    case "saveTvPairingAddress":
      guard let address = args as? String, !address.trimmingCharacters(in: .whitespaces).isEmpty else {
        return result(error("TV_PAIRING_SAVE_FAILED", "TV adresi kaydedilemedi."))
      }
      prefs.set(address, forKey: "tv_pairing_address")
      result(true)
    case "clearTvPairingAddress":
      prefs.removeObject(forKey: "tv_pairing_address")
      result(true)

    // Remote Play sessions arrive later in stage 2: report an idle app.
    case "startTranslationForeground":
      do {
        try OcrService.shared.startTranslation()
        result(true)
      } catch {
        result(self.error("ACCESS_REQUIRED", (error as? LocalizedError)?.errorDescription ?? "\(error)"))
      }
    case "stopTranslationForeground":
      OcrService.shared.stopTranslation()
      result(true)
    case "isTranslationForegroundRunning": result(OcrService.shared.translationRunning)
    case "reportSubtitlePresentation": result(nil)

    case "downloadOpusModel", "selectOfflineTranslationTarget":
      result(error("IOS_NOT_AVAILABLE", "Bu özellik iPhone sürümünde henüz yok."))
    default:
      result(FlutterMethodNotImplemented)
    }
  }

  // MARK: - Translation models (RemotePlayController.kt prepareTranslationModels)

  /// The selected languages' ML Kit models before translation starts. A verified game pack for those languages
  /// works without them. iOS translates live with ML Kit until DeepL/Gemini (3e-4) and OPUS (stage 5) arrive.
  private func prepareTranslationModels(_ result: @escaping FlutterResult) {
    let source = prefs.string(forKey: "translation_source") ?? "en"
    let target = prefs.string(forKey: "translation_target") ?? "tr"
    if let pack = Self.gameMemories.selected, pack.sourceLanguage == source, pack.targetLanguage == target {
      return result(true)
    }
    // A cloud engine needs a stored key; starting translation spends no request.
    switch translationEngine() {
    case "deepl":
      let key = SecureStore.read("deepl_api_key") ?? ""
      return cloudCall(result, { IosCloudCalls.shared.checkDeepLKey(key: key) })
    case "gemini":
      let key = geminiKeys().first ?? ""
      return cloudCall(result, { IosCloudCalls.shared.checkGeminiKey(key: key) })
    case "apple":
      // Installed: ready. Downloadable: Apple's sheet first (as ML Kit downloads here). Else another pair is needed.
      Task {
        let status = await AppleTranslation.status(source, target)
        await MainActor.run {
          switch status {
          case "installed": result(true)
          case "supported":
            AppleTranslation.download(source, target) { ok in
              result(ok ? true : self.error("MODEL_PREPARATION_FAILED",
                                           "Apple Çeviri dil paketleri indirilemedi. Tekrar dene."))
              OcrService.shared.reconfigure()
            }
          default:
            result(self.error("INVALID_LANGUAGE_PAIR", "Bu dil çifti Apple Çeviri'de yok. Başka bir dil seç."))
          }
        }
      }
      return
    default: break
    }
    guard source != target, OcrService.shared.supportsTranslation(source), OcrService.shared.supportsTranslation(target) else {
      return result(error("INVALID_LANGUAGE_PAIR", "Kaynak ve hedef dil seçimini kontrol et."))
    }
    OcrService.shared.ensureTranslationModel(source: source, target: target) { ready in
      DispatchQueue.main.async {
        result(ready.boolValue ? true : self.error("MODEL_PREPARATION_FAILED",
                                                   "Çeviri dil paketleri indirilemedi. İnternet bağlantını kontrol et."))
      }
    }
  }

  // MARK: - OCR area test

  /// RemotePlayController.kt `testOcrSelectedRegion`: one read of the selected OCR area of the latest frame
  /// (OcrReader.swift), sent as an `ocrDebug` event and as the answer.
  private func testOcrSelectedRegion(_ args: Any?, _ result: @escaping FlutterResult) {
    OcrService.shared.captureOnce((args as? NSNumber)?.intValue ?? 0) { text, timings in
      RemotePlayController.shared.emit(["type": "ocrDebug", "text": text, "timings": timings])
      result(["text": text, "timings": timings as Any])
    }
  }

  // MARK: - Game translation packs

  /// RemotePlayController.kt `commitGameTranslationSelection`: only the pack that is ready is saved as the game.
  private func commitGameTranslationSelection(_ args: Any?, _ result: FlutterResult) {
    let arguments = args as? [AnyHashable: Any]
    if let code = Self.gameMemories.commitError(arguments: arguments) {
      return result(error(code, "Dil paketi henüz hazır değil."))
    }
    guard let key = Self.gameMemories.selectedKey, let packId = arguments?["packId"] as? String else {
      return result(error("GAME_SELECTION_NOT_READY", "Dil paketi henüz hazır değil."))
    }
    prefs.set(packId, forKey: "selected_game_id")
    prefs.set(key.targetLanguage, forKey: "game_library_target")
    prefs.set(key.sourceLanguage, forKey: "translation_source")
    prefs.set(key.targetLanguage, forKey: "translation_target")
    result(nil)
  }

  // MARK: - Subtitle settings

  private func double(_ key: String, _ fallback: Double) -> Double {
    (prefs.object(forKey: key) as? NSNumber)?.doubleValue ?? fallback
  }

  private func bool(_ key: String, _ fallback: Bool) -> Bool {
    (prefs.object(forKey: key) as? NSNumber)?.boolValue ?? fallback
  }

  private func int(_ key: String, _ fallback: Int) -> Int {
    (prefs.object(forKey: key) as? NSNumber)?.intValue ?? fallback
  }

  private func jsonArray(_ key: String) -> [Any] {
    guard let data = prefs.string(forKey: key)?.data(using: .utf8) else { return [] }
    return (try? JSONSerialization.jsonObject(with: data)) as? [Any] ?? []
  }

  private func rect(_ prefix: String, _ defaults: [Double]) -> [String: Double] {
    ["left": double("\(prefix)_left", defaults[0]), "top": double("\(prefix)_top", defaults[1]),
     "width": double("\(prefix)_width", defaults[2]), "height": double("\(prefix)_height", defaults[3])]
  }

  private func rects(_ key: String, _ defaults: [Double]) -> [[String: Double]] {
    jsonArray(key).prefix(12).compactMap { $0 as? [String: Any] }.map { item in
      func value(_ name: String, _ fallback: Double) -> Double {
        (item[name] as? NSNumber)?.doubleValue ?? fallback
      }
      return ["left": value("left", defaults[0]), "top": value("top", defaults[1]),
              "width": value("width", defaults[2]), "height": value("height", defaults[3])]
    }
  }

  private func subtitleSettings() -> [String: Any] {
    let fallbackRegion = rect("ocr", [0.21, 0.76, 0.58, 0.24])
    var regions = rects("ocr_regions_json", [0.21, 0.76, 0.58, 0.24])
    if regions.isEmpty { regions = [fallbackRegion] }
    let regionCount = min(max(regions.count, 1), 12)
    let preprocessingFallback = min(max(int("ocr_preprocessing_mode", 0), 0), 9)
    let savedModes = jsonArray("ocr_preprocessing_modes_json").map {
      min(max(($0 as? NSNumber)?.intValue ?? preprocessingFallback, 0), 9)
    }
    let filterFallback = bool("ocr_dialogue_filter", false)
    let savedFilters = jsonArray("ocr_dialogue_filters_json").map { ($0 as? Bool) ?? filterFallback }
    let backgroundColor = Int64(truncating: prefs.object(forKey: "background_color") as? NSNumber ?? 0xFF00_0000)
    let backgroundOpacity: Double
    if prefs.object(forKey: "background_opacity") != nil {
      backgroundOpacity = double("background_opacity", 1)
    } else if prefs.object(forKey: "background_color") != nil {
      backgroundOpacity = Double((backgroundColor >> 24) & 0xFF) / 255.0
    } else {
      backgroundOpacity = 1
    }
    return [
      "ocrRegion": fallbackRegion,
      "ocrRegions": regions,
      "subtitleBounds": rect("subtitle", [0.10, 0.78, 0.80, 0.22]),
      "subtitleRegions": rects("subtitle_regions_json", [0.10, 0.78, 0.80, 0.22]),
      "subtitleStyles": jsonArray("subtitle_styles_json").prefix(12).map { $0 as? [String: Any] ?? [:] },
      "ocrRegionSettings": jsonArray("ocr_region_settings_json").prefix(12).map { $0 as? [String: Any] ?? [:] },
      "enabled": true,
      "sourceLanguageCode": prefs.string(forKey: "translation_source") ?? "en",
      "targetLanguageCode": prefs.string(forKey: "translation_target") ?? "tr",
      "sampleRateHz": min(max(double("sample_rate_hz", 10), 0.25), 20),
      "ocrPreprocessingMode": int("ocr_preprocessing_mode", 0),
      "ocrPreprocessingModes": (0..<regionCount).map { $0 < savedModes.count ? savedModes[$0] : preprocessingFallback },
      "ocrDialogueFilter": filterFallback,
      "ocrDialogueFilters": (0..<regionCount).map { $0 < savedFilters.count ? savedFilters[$0] : filterFallback },
      "ocrCaptureScale": Double(int("ocr_capture_scale_tenths", 10)) / 10.0,
      "holdSeconds": double("hold_seconds", 2.5),
      "autoHideEnabled": true,
      "autoHideAfterSeconds": double("auto_hide_after_seconds", 2),
      "backgroundColor": backgroundColor,
      "backgroundOpacity": backgroundOpacity,
      "textColor": Int64(truncating: prefs.object(forKey: "text_color") as? NSNumber ?? 0xFFFF_FFFF),
      "fontSize": double("font_size", 22),
      "useGameFont": bool("use_game_font", true),
      "centered": bool("centered", true),
      "bold": bool("bold", false),
      "backgroundFitToText": bool("background_fit_text", true),
      "backgroundGlass": bool("background_glass", false),
      "backgroundStyle": prefs.string(forKey: "background_style"),
      "coverVoicedLines": bool("cover_voiced_lines", false),
      "dubbingAudioOnTv": bool("dubbing_audio_on_tv", true),
      "dubbingVolume": double("dubbing_volume", 1),
      "speakerNames": bool("speaker_names", true),
      "speakerColors": bool("speaker_colors", false),
      "speakerFixedColor": Int64(truncating: prefs.object(forKey: "speaker_fixed_color") as? NSNumber ?? 0),
      // The old "Türkçe seslendirme" switch is read only to move it (Dart: Altyazı + Dublaj).
      "turkishVoice": bool("turkish_voice", false),
      "dubbingMode": prefs.string(forKey: VoicePackPlayer.modeDefaultsKey),
      "gtaPhone": bool("gta_phone", true),
      "gtaPhoneChosen": bool("gta_phone_chosen", false),
      "gtaPhoneBeside": bool("gta_phone_beside", false),
      "screenText": bool("screen_text", false),
      "screenTextMission": bool("screen_text_mission", true),
      "screenTextHelp": bool("screen_text_help", true),
      "screenTextOther": bool("screen_text_other", true),
      "screenTextMenu": bool("screen_text_menu", true),
      "screenTextMenuBeside": bool("screen_text_menu_beside", false),
      "gameOcrState": prefs.string(forKey: "game_ocr_state_json") ?? "",
    ]
  }

  private static func finite(_ value: Any?) -> Double? {
    guard let number = value as? NSNumber, !isBool(number) else { return nil }
    let double = number.doubleValue
    return double.isFinite ? double : nil
  }

  private static func clamp(_ value: Double, _ low: Double, _ high: Double) -> Double {
    min(max(value, low), high)
  }

  /// Same bounds as RemotePlayController.saveRect: inside the frame, at least 2%.
  private static func normalizedRect(_ value: Any?, _ defaults: [Double]) -> [String: Double] {
    let rect = value as? [String: Any]
    let left = clamp(finite(rect?["left"]) ?? defaults[0], 0, 0.98)
    let top = clamp(finite(rect?["top"]) ?? defaults[1], 0, 0.98)
    return ["left": left, "top": top,
            "width": clamp(finite(rect?["width"]) ?? defaults[2], 0.02, 1 - left),
            "height": clamp(finite(rect?["height"]) ?? defaults[3], 0.02, 1 - top)]
  }

  private func putRect(_ rect: [String: Double], prefix: String) {
    for (name, value) in rect { prefs.set(value, forKey: "\(prefix)_\(name)") }
  }

  private func saveSubtitleSettings(_ settings: [String: Any]) {
    for (field, key) in [("subtitleStyles", "subtitle_styles_json"), ("ocrRegionSettings", "ocr_region_settings_json")] {
      let values = (settings[field] as? [Any] ?? []).prefix(12).map { $0 as? [String: Any] ?? [:] }
      prefs.set(Self.json(Array(values)), forKey: key)
    }
    let inputRegions = (settings["ocrRegions"] as? [Any] ?? []).prefix(12).compactMap { $0 as? [String: Any] }
    let regions = inputRegions.map { Self.normalizedRect($0, [0.20, 0.78, 0.60, 0.22]) }
    let firstRegion: Any? = inputRegions.first ?? settings["ocrRegion"]
    putRect(Self.normalizedRect(firstRegion, [0.21, 0.76, 0.58, 0.24]), prefix: "ocr")
    prefs.set(Self.json(regions), forKey: "ocr_regions_json")
    putRect(Self.normalizedRect(settings["subtitleBounds"], [0.21, 0.76, 0.58, 0.24]), prefix: "subtitle")
    let subtitleRegions = (settings["subtitleRegions"] as? [Any] ?? []).prefix(12)
      .compactMap { $0 as? [String: Any] }.map { Self.normalizedRect($0, [0.10, 0.78, 0.80, 0.22]) }
    prefs.set(Self.json(subtitleRegions), forKey: "subtitle_regions_json")
    prefs.removeObject(forKey: "enabled")
    // Android also checks ML Kit's language list for local engines; that arrives with stage 3.
    if let source = settings["sourceLanguageCode"] as? String, Self.isLanguageCode(source) {
      prefs.set(source, forKey: "translation_source")
    }
    if let target = settings["targetLanguageCode"] as? String, Self.isLanguageCode(target) {
      prefs.set(target, forKey: "translation_target")
    }
    if let rate = Self.finite(settings["sampleRateHz"]) {
      prefs.set(Self.clamp(rate, 0.25, 20), forKey: "sample_rate_hz")
    }
    if let mode = Self.finite(settings["ocrPreprocessingMode"]) {
      prefs.set(Int(Self.clamp(mode, 0, 9)), forKey: "ocr_preprocessing_mode")
    }
    let modes = (settings["ocrPreprocessingModes"] as? [Any] ?? []).prefix(12)
      .map { Int(Self.clamp(Self.finite($0) ?? 0, 0, 9)) }
    prefs.set(Self.json(Array(modes)), forKey: "ocr_preprocessing_modes_json")
    if let filter = settings["ocrDialogueFilter"] as? Bool { prefs.set(filter, forKey: "ocr_dialogue_filter") }
    let filters = (settings["ocrDialogueFilters"] as? [Any] ?? []).prefix(12).map { ($0 as? Bool) ?? false }
    prefs.set(Self.json(Array(filters)), forKey: "ocr_dialogue_filters_json")
    if let scale = Self.finite(settings["ocrCaptureScale"]) {
      let tenths = abs(scale - 1) < 0.01 ? 10 : abs(scale - 1.5) < 0.01 ? 15 : 20
      prefs.set(tenths, forKey: "ocr_capture_scale_tenths")
    }
    if let hold = Self.finite(settings["holdSeconds"]) { prefs.set(Self.clamp(hold, 0, 10), forKey: "hold_seconds") }
    prefs.set(true, forKey: "auto_hide_enabled")
    if let hide = Self.finite(settings["autoHideAfterSeconds"]) {
      prefs.set(Self.clamp(hide, 0.5, 30), forKey: "auto_hide_after_seconds")
    }
    for (field, key) in [("backgroundColor", "background_color"), ("textColor", "text_color"),
                         ("speakerFixedColor", "speaker_fixed_color")] {
      if let color = settings[field] as? NSNumber, !Self.isBool(color) {
        prefs.set(color.int64Value & 0xFFFF_FFFF, forKey: key)
      }
    }
    if let opacity = Self.finite(settings["backgroundOpacity"]) {
      prefs.set(Self.clamp(opacity, 0, 1), forKey: "background_opacity")
    }
    if let size = Self.finite(settings["fontSize"]) { prefs.set(Self.clamp(size, 4, 64), forKey: "font_size") }
    if let volume = Self.finite(settings["dubbingVolume"]) {
      prefs.set(Self.clamp(volume, 0, 2), forKey: "dubbing_volume")
    }
    for (field, key) in [("useGameFont", "use_game_font"), ("centered", "centered"), ("bold", "bold"),
                         ("backgroundFitToText", "background_fit_text"), ("speakerColors", "speaker_colors"),
                         ("speakerNames", "speaker_names"),
                         ("backgroundGlass", "background_glass"), ("coverVoicedLines", "cover_voiced_lines"),
                         ("dubbingAudioOnTv", "dubbing_audio_on_tv"),
                         ("gtaPhone", "gta_phone"), ("gtaPhoneChosen", "gta_phone_chosen"),
                         ("gtaPhoneBeside", "gta_phone_beside"),
                         ("screenText", "screen_text"), ("screenTextMission", "screen_text_mission"),
                         ("screenTextHelp", "screen_text_help"), ("screenTextOther", "screen_text_other"),
                         ("screenTextMenu", "screen_text_menu"),
                         ("screenTextMenuBeside", "screen_text_menu_beside")] {
      if let value = settings[field] as? Bool { prefs.set(value, forKey: key) }
    }
    if let style = settings["backgroundStyle"] as? String { prefs.set(style, forKey: "background_style") }
    // The OCR areas of each game: only Dart reads them (game_ocr_areas.dart).
    if let areas = settings["gameOcrState"] as? String { prefs.set(areas, forKey: "game_ocr_state_json") }
    if let mode = settings["dubbingMode"] as? String {
      prefs.set(DubbingMode.companion.fromId(id: mode).id, forKey: VoicePackPlayer.modeDefaultsKey)
      // Moved: the old voice switches are no longer read.
      prefs.removeObject(forKey: "turkish_voice")
      prefs.removeObject(forKey: "turkish_voice_unknown_female")
    }
  }

  // MARK: - Profiles and snapshots

  private func saveSubtitleProfiles(_ args: Any?, _ result: FlutterResult) {
    guard let profiles = args as? [Any] else {
      return result(error("INVALID_SUBTITLE_PROFILES", "Oyun profilleri okunamadı."))
    }
    var saved: [[String: Any]] = []
    for case let map as [String: Any] in profiles.prefix(50) {
      guard let name = map["name"] as? String, let settings = map["settings"] as? [String: Any] else { continue }
      var profile: [String: Any] = ["name": String(name.prefix(48)), "settings": settings,
                                    "isDefault": map["isDefault"] as? Bool == true]
      if let id = map["snapshotId"] as? String, Self.isSnapshotId(id) { profile["snapshotId"] = id }
      saved.append(profile)
    }
    guard JSONSerialization.isValidJSONObject(saved) else {
      return result(error("SUBTITLE_PROFILES_SAVE_FAILED", "Oyun profilleri kaydedilemedi."))
    }
    prefs.set(Self.json(saved), forKey: "profiles_json")
    result(true)
  }

  private func subtitleSnapshot(_ args: Any?, _ result: FlutterResult) {
    guard let id = args as? String, Self.isSnapshotId(id) else {
      return result(error("INVALID_SNAPSHOT_ID", "Kayıtlı ekran görüntüsü bulunamadı."))
    }
    let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
      .appendingPathComponent("subtitle_snapshots/\(id).jpg")
    result((try? Data(contentsOf: file)).map { FlutterStandardTypedData(bytes: $0) })
  }

  // MARK: - Helpers

  private func saveLanguage(_ args: Any?, key: String, code: String, message: String, _ result: FlutterResult) {
    guard let language = args as? String, Self.isLanguageCode(language) else {
      return result(error(code, message))
    }
    prefs.set(language, forKey: key)
    result(nil)
  }

  private func saveTvPairing(_ args: Any?, _ result: FlutterResult) {
    let pairing = args as? [String: Any]
    let address = pairing?["address"] as? String ?? ""
    let token = pairing?["sessionToken"] as? String
    let fingerprint = pairing?["certificateFingerprint"] as? String
    let secure = address.hasPrefix("wss://")
    guard !address.trimmingCharacters(in: .whitespaces).isEmpty,
          let token, Self.fullMatch(token, "^[A-Za-z0-9_-]{40,64}$"),
          secure ? fingerprint.map({ Self.fullMatch($0, "^[a-f0-9]{64}$") }) == true : fingerprint == nil else {
      return result(error("TV_PAIRING_SAVE_FAILED", "TV eşleştirme bilgileri geçersiz."))
    }
    guard SecureStore.write("tv_pairing_session_token", token) else {
      return result(error("TV_PAIRING_SAVE_FAILED", "TV eşleştirmesi kaydedilemedi."))
    }
    prefs.set(address, forKey: "tv_pairing_address")
    prefs.set(fingerprint, forKey: "tv_pairing_certificate")
    result(true)
  }

  private func translationEngine() -> String {
    // No choice saved yet: Apple Çeviri where the device offers it (iOS 26+; Semih, 2026-12-05), else ML Kit.
    let saved = prefs.string(forKey: "translation_engine") ?? (AppleTranslation.isAvailable ? "apple" : "mlkit")
    // Apple Çeviri needs iOS 26 (a restored backup may carry it to an older device).
    if saved == "apple" && !AppleTranslation.isAvailable {
      prefs.set("mlkit", forKey: "translation_engine")
      return "mlkit"
    }
    if Self.engines.contains(saved) { return saved }
    prefs.set("mlkit", forKey: "translation_engine")
    return "mlkit"
  }

  /// Runs a DeepL/Gemini call on [cloudQueue] and answers on the main thread: the call's error, or its value
  /// ([done] may store it and answer something else, as RemotePlayController.kt does).
  private func cloudCall(_ result: @escaping FlutterResult, _ call: @escaping () -> IosCloudAnswer,
                         _ done: ((Any?) -> Any?)? = nil) {
    Self.cloudQueue.async {
      let answer = call()
      DispatchQueue.main.async {
        if let code = answer.code { return result(self.error(code, answer.message ?? "")) }
        let value = flutterValue(answer.value)
        result(done?(value) ?? value)
      }
    }
  }

  private func geminiKeys() -> [String] {
    guard let raw = SecureStore.read("gemini_api_keys"), let data = raw.data(using: .utf8) else { return [] }
    return (try? JSONSerialization.jsonObject(with: data)) as? [String] ?? []
  }

  private func geminiMetadata(_ keys: [String]) -> [String: Any] {
    ["hasKey": !keys.isEmpty, "model": Self.geminiModel, "keyCount": keys.count, "maxKeys": Self.geminiMaxKeys,
     "keys": keys.enumerated().map { ["id": Self.geminiKeyId($1), "index": $0 + 1] }]
  }

  /// First 16 bytes of SHA-256, as GeminiKeyList.id.
  private static func geminiKeyId(_ key: String) -> String {
    String(Sha256.hex(Data(key.utf8)).prefix(32))
  }

  private func error(_ code: String, _ message: String) -> FlutterError {
    FlutterError(code: code, message: message, details: nil)
  }

  private static func isBool(_ value: Any) -> Bool {
    guard let number = value as? NSNumber else { return false }
    return CFGetTypeID(number) == CFBooleanGetTypeID()
  }

  private static func isLanguageCode(_ value: String) -> Bool {
    fullMatch(value, "^[a-z]{2,3}(?:-[a-z0-9]{2,8})*$")
  }

  private static func isSnapshotId(_ value: String) -> Bool {
    UUID(uuidString: value)?.uuidString.lowercased() == value
  }

  private static func isJsonArray(_ value: String) -> Bool {
    guard let data = value.data(using: .utf8) else { return false }
    return (try? JSONSerialization.jsonObject(with: data)) is [Any]
  }

  static func fullMatch(_ value: String, _ pattern: String) -> Bool {
    value.range(of: pattern, options: .regularExpression) != nil
  }

  private static func json(_ value: Any) -> String {
    guard let data = try? JSONSerialization.data(withJSONObject: value) else { return "[]" }
    return String(data: data, encoding: .utf8) ?? "[]"
  }
}
