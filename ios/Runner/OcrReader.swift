import Accelerate
import CoreGraphics
import CoreVideo
import Foundation
import MLKitTranslate
import Shared
import UIKit
import Vision

/// One OCR area cut out of a decoded frame (stage 3e): its pixels for the shared decision code and the same pixels
/// as an image for Apple Vision. Sizes as on Android (`iosOcrCrop`: the area on a 1280×720 frame, scaled by its
/// capture scale).
final class OcrCrop: NSObject, IosOcrCropHandle {
  let pixels: BgraOcrPixels
  let image: CGImage
  let width: Int
  let height: Int
  /// Cutting and scaling the area out of the frame (Android: GPU read-back), then building pixels and image.
  let copyMs: Int32
  let cropMs: Int32

  init(pixels: BgraOcrPixels, image: CGImage, width: Int, height: Int, copyMs: Int, cropMs: Int) {
    self.pixels = pixels
    self.image = image
    self.width = width
    self.height = height
    self.copyMs = Int32(clamping: copyMs)
    self.cropMs = Int32(clamping: cropMs)
  }
}

enum OcrFrameReader {
  /// Area [region] (left, top, width, height as shares of the frame) of [frame] (BGRA), or nil.
  static func crop(_ frame: CVPixelBuffer, region: [String: Double], captureScale: Float) -> OcrCrop? {
    guard CVPixelBufferGetPixelFormatType(frame) == kCVPixelFormatType_32BGRA else { return nil }
    let started = DispatchTime.now()
    CVPixelBufferLockBaseAddress(frame, .readOnly)
    defer { CVPixelBufferUnlockBaseAddress(frame, .readOnly) }
    guard let base = CVPixelBufferGetBaseAddress(frame) else { return nil }
    let frameWidth = CVPixelBufferGetWidth(frame)
    let frameHeight = CVPixelBufferGetHeight(frame)
    let bytesPerRow = CVPixelBufferGetBytesPerRow(frame)
    let plan = IosOcrFrame_iosKt.iosOcrCrop(
      frameWidth: Int32(frameWidth), frameHeight: Int32(frameHeight),
      left: Float(region["left"] ?? 0.21), top: Float(region["top"] ?? 0.76),
      width: Float(region["width"] ?? 0.58), height: Float(region["height"] ?? 0.24),
      captureScale: captureScale)
    let x = min(max(Int(plan.sourceLeft.rounded(.down)), 0), frameWidth - 1)
    let y = min(max(Int(plan.sourceTop.rounded(.down)), 0), frameHeight - 1)
    let sourceWidth = min(max(Int(plan.sourceWidth.rounded()), 1), frameWidth - x)
    let sourceHeight = min(max(Int(plan.sourceHeight.rounded()), 1), frameHeight - y)
    let width = Int(plan.width)
    let height = Int(plan.height)
    var source = vImage_Buffer(data: base.advanced(by: y * bytesPerRow + x * 4), height: vImagePixelCount(sourceHeight),
                               width: vImagePixelCount(sourceWidth), rowBytes: bytesPerRow)
    let rowBytes = width * 4
    guard let bytes = malloc(rowBytes * height) else { return nil }
    var target = vImage_Buffer(data: bytes, height: vImagePixelCount(height), width: vImagePixelCount(width), rowBytes: rowBytes)
    guard vImageScale_ARGB8888(&source, &target, nil, vImage_Flags(kvImageNoFlags)) == kvImageNoError else {
      free(bytes)
      return nil
    }
    let copied = DispatchTime.now()
    let data = NSData(bytesNoCopy: bytes, length: rowBytes * height, freeWhenDone: true)
    let pixels = BgraOcrPixels.companion.fromBgra(data: data as Data, width: Int32(width), height: Int32(height),
                                                  bytesPerRow: Int32(rowBytes))
    guard let image = Self.cgImage(data, width: width, height: height, rowBytes: rowBytes) else { return nil }
    let done = DispatchTime.now()
    return OcrCrop(pixels: pixels, image: image, width: width, height: height,
                   copyMs: Self.millis(started, copied), cropMs: Self.millis(copied, done))
  }

  /// [pixels] (a part of a crop, or a crop in an image enhancement mode) as a crop Vision can read: the iOS side of
  /// SubtitleOcrController.cropShare / preprocessCrop, whose pixels the shared code made.
  static func image(_ pixels: BgraOcrPixels) -> OcrCrop? {
    let width = Int(pixels.width)
    let height = Int(pixels.height)
    let data = pixels.bgraData() as NSData
    guard let image = cgImage(data, width: width, height: height, rowBytes: width * 4) else { return nil }
    return OcrCrop(pixels: pixels, image: image, width: width, height: height, copyMs: 0, cropMs: 0)
  }

  private static func cgImage(_ data: NSData, width: Int, height: Int, rowBytes: Int) -> CGImage? {
    guard let provider = CGDataProvider(data: data as CFData) else { return nil }
    return CGImage(width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: rowBytes,
                   space: CGColorSpaceCreateDeviceRGB(),
                   bitmapInfo: CGBitmapInfo(rawValue: CGBitmapInfo.byteOrder32Little.rawValue
                     | CGImageAlphaInfo.noneSkipFirst.rawValue),
                   provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
  }

  static func millis(_ from: DispatchTime, _ to: DispatchTime) -> Int {
    Int((to.uptimeNanoseconds - from.uptimeNanoseconds) / 1_000_000)
  }
}

/// Reads text with Apple Vision into the shared OcrText model (Semih, 2026-12-03: iOS ML Kit gives no line
/// confidence). Vision gives lines; `visionOcrText` groups them into blocks as ML Kit does, `visionOcrLine` takes
/// the angle from the corners. Language correction is off, so the words are what is on screen (as ML Kit reads).
/// Synchronous: call it off the main thread, one read at a time per reader.
final class VisionTextReader {
  /// The Vision language for the app's source language code (`translation_source`).
  static func languages(for source: String) -> [String] {
    let regions = ["en": "en-US", "de": "de-DE", "fr": "fr-FR", "es": "es-ES", "it": "it-IT", "pt": "pt-BR"]
    return [regions[source] ?? source]
  }

  /// [padBelow]: a user's area down to the frame's bottom edge (OcrFrameGeometry.kt ocrPadsBelow).
  func read(_ crop: OcrCrop, source: String, padBelow: Bool = false) throws -> OcrText {
    do {
      return try read(crop, languages: Self.languages(for: source), padBelow: padBelow)
    } catch {
      // A language Vision does not read: English, as the source default.
      return try read(crop, languages: ["en-US"], padBelow: padBelow)
    }
  }

  private func read(_ crop: OcrCrop, languages: [String], padBelow: Bool) throws -> OcrText {
    let request = VNRecognizeTextRequest()
    request.recognitionLevel = .accurate
    request.usesLanguageCorrection = false
    request.recognitionLanguages = languages
    // A few rows below the crop (OcrFrameGeometry.kt ocrBottomPadding): letters touching the bottom edge were
    // misread (GTA V's objective line on the frame's last rows: "Beverlv's motorcvcle"). Added below, so the
    // boxes, measured from the top, are the crop's own; the shares are of the padded height.
    let padded = padBelow ? Self.paddedBelow(crop) : nil
    try VNImageRequestHandler(cgImage: padded?.image ?? crop.image, options: [:]).perform([request])
    let width = Double(crop.width)
    let height = Double(padded?.height ?? crop.height)
    // Vision's coordinates are shares of the image from the bottom left; the model's are pixels from the top left.
    // A box reaching into the added rows ends at the crop's last row.
    let lastRow = Double(crop.height)
    func y(_ share: CGFloat) -> Int32 { Int32(min(((1 - share) * height).rounded(), lastRow)) }
    func point(_ p: CGPoint) -> OcrPoint {
      OcrPoint(x: Int32((p.x * width).rounded()), y: y(p.y))
    }
    func rect(_ r: CGRect) -> OcrRect {
      OcrRect(left: Int32((r.minX * width).rounded()), top: y(r.maxY),
              right: Int32((r.maxX * width).rounded()), bottom: y(r.minY))
    }
    var lines: [OcrLine] = []
    for observation in request.results ?? [] {
      guard let candidate = observation.topCandidates(1).first else { continue }
      let text = candidate.string
      let box = rect(observation.boundingBox)
      let confidence = candidate.confidence
      // Words as ML Kit's elements: the text split at spaces, each with Vision's box for it.
      var elements: [OcrElement] = []
      var index = text.startIndex
      while index < text.endIndex {
        guard let start = text[index...].firstIndex(where: { !$0.isWhitespace }) else { break }
        let end = text[start...].firstIndex(where: { $0.isWhitespace }) ?? text.endIndex
        let word = String(text[start..<end])
        let wordBox = (try? candidate.boundingBox(for: start..<end)).map { rect($0.boundingBox) } ?? box
        elements.append(OcrElement(text: word, boundingBox: wordBox, confidence: confidence))
        index = end
      }
      let corners = [observation.topLeft, observation.topRight, observation.bottomRight, observation.bottomLeft].map(point)
      lines.append(IosOcrFrame_iosKt.visionOcrLine(text: text, box: box, corners: corners, elements: elements,
                                                   confidence: confidence))
    }
    return IosOcrFrame_iosKt.visionOcrText(lines: lines)
  }

  /// [crop]'s image with `ocrBottomPadding` rows of `ocrPaddingColor` below it, or nil (then the crop as it is).
  private static func paddedBelow(_ crop: OcrCrop) -> (image: CGImage, height: Int)? {
    let pad = Int(OcrFrameGeometryKt.ocrBottomPadding(height: Int32(crop.height)))
    let height = crop.height + pad
    guard let context = CGContext(data: nil, width: crop.width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue
                                    | CGImageAlphaInfo.noneSkipFirst.rawValue) else { return nil }
    let argb = UInt32(bitPattern: OcrFrameGeometryKt.ocrPaddingColor(pixels: crop.pixels))
    context.setFillColor(red: CGFloat((argb >> 16) & 0xff) / 255, green: CGFloat((argb >> 8) & 0xff) / 255,
                         blue: CGFloat(argb & 0xff) / 255, alpha: 1)
    context.fill(CGRect(x: 0, y: 0, width: crop.width, height: height))
    // Core Graphics counts from the bottom: the picture sits on top of the added rows.
    context.draw(crop.image, in: CGRect(x: 0, y: pad, width: crop.width, height: crop.height))
    guard let image = context.makeImage() else { return nil }
    return (image, height)
  }
}

/// A value from the shared Kotlin code, ready for Flutter's codec. A Kotlin Boolean reaches Swift as KotlinBoolean,
/// which the codec sends as the number 1 or 0 (it sends true/false only for Foundation's own booleans), so Dart's
/// `== true` checks failed ("loaded", covers' "fit"). Lists and maps are converted all the way down; null is NSNull.
func flutterValue(_ value: Any?) -> Any? {
  switch value {
  case let flag as KotlinBoolean: return flag.boolValue
  case let map as [AnyHashable: Any]: return map.mapValues { flutterValue($0) ?? NSNull() }
  case let list as [Any]: return list.map { flutterValue($0) ?? NSNull() }
  default: return value
  }
}

/// The iOS OCR controller's platform (IosSubtitleOcrController.ios.kt, stage 3e-3): the latest frame, Apple Vision,
/// ML Kit translation and the `ps5_events` channel. OCR runs while a Remote Play session is connected and
/// translation is armed (`startTranslationForeground`), as on Android.
final class OcrService: NSObject, IosOcrPlatform {
  static let shared = OcrService()
  #if DEBUG
  private static let diagnostics = true
  #else
  private static let diagnostics = false
  #endif

  /// Set once the controller is made (Android: subtitleOcrDelegate.isInitialized()).
  private var controllerMade = false
  private lazy var controller = IosSubtitleOcrController(platform: self, diagnostics: Self.diagnostics,
                                                         deepLTransport: IosDeepLTransport(),
                                                         geminiTransport: IosGeminiTransport(),
                                                         caches: TranslationCacheChannel.shared.caches)
  private let reader = VisionTextReader()
  private let translatorLock = NSLock()
  private var translators: [String: Translator] = [:]
  /// SettingsChannel's saved settings: (subtitle settings, engine, the selected game's id). Main thread.
  var settings: (() -> (settings: [AnyHashable: Any], engine: String, gameId: String?))?
  private var sessionConnected = false
  /// AccessController is main-thread state; the turn queues read this copy (refreshed every second while connected).
  private let accessLock = NSLock()
  private var accessAllowed = false
  private var accessTimer: Timer?

  private override init() {
    super.init()
    // Apple Çeviri's language list, so the controller knows the engine without waiting (iOS 26+).
    Task { [weak self] in
      await AppleTranslation.load()
      await MainActor.run { self?.reconfigure() }
    }
    SettingsChannel.gameMemories.onSelectionChanged = { [weak self] memory in
      self?.controller.setGameTranslationMemory(memory: memory)
    }
  }

  // MARK: - Lifecycle (main thread)

  func sessionChanged(connected: Bool) {
    sessionConnected = connected
    accessTimer?.invalidate()
    accessTimer = nil
    if connected {
      accessTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
        // The trial or subscription may have ended (Android: TranslationForegroundService accessWatchdog).
        AccessController.shared.tick()
        self?.refreshAccess()
      }
    }
    refreshAccess()
    reconfigure()
  }

  /// Settings, language, engine or game changed (RemotePlayController.kt configureSubtitleOcr).
  func reconfigure() {
    guard let current = settings?() else { return }
    controllerMade = true
    let gameId = current.gameId?.trimmingCharacters(in: .whitespaces)
    controller.configure(settings: current.settings, engine: current.engine, isEnabled: sessionConnected,
                         hasSelectedGame: !(gameId ?? "").isEmpty || SettingsChannel.gameMemories.selected != nil,
                         gameId: gameId)
  }

  /// Whether dubbing reads this area: its pack speaks the target language, not a HUD/cover-only area
  /// (Android SubtitleOcrController.isDubbingArea). Main thread (VoicePackPlayer).
  func isDubbingArea(_ index: Int, dubbing: DubbingDirector) -> Bool {
    controllerMade && controller.isDubbingArea(index: Int32(index), dubbing: dubbing)
  }

  /// A Dart listener attached to `ps5_events`: the shown subtitles again (RemotePlayController.kt onListen →
  /// resendCurrentCachedSubtitles). Main thread.
  func listenerAttached() {
    guard controllerMade, sessionConnected, hasAccess() else { return }
    controller.resendCurrentCachedSubtitles()
  }

  private func refreshAccess() {
    let allowed = sessionConnected && AccessController.shared.hasAccess
    accessLock.lock()
    accessAllowed = allowed
    accessLock.unlock()
  }

  // MARK: - IosOcrPlatform (turn queues and any thread)

  func crop(left: Float, top: Float, width: Float, height: Float, captureScale: Float) -> IosOcrCropHandle? {
    guard let frame = RemotePlayController.shared.latestVideoFrame else { return nil }
    return OcrFrameReader.crop(frame, region: ["left": Double(left), "top": Double(top), "width": Double(width),
                                               "height": Double(height)], captureScale: captureScale)
  }

  func image(pixels: BgraOcrPixels) -> IosOcrCropHandle? {
    OcrFrameReader.image(pixels)
  }

  func recognize(crop: IosOcrCropHandle, sourceLanguage: String, padBelow: Bool) -> OcrText? {
    guard let crop = crop as? OcrCrop else { return nil }
    return try? reader.read(crop, source: sourceLanguage, padBelow: padBelow)
  }

  /// The OCR correction table Android ships in its assets (`ocr/ocr_corrections.v1.json`), bundled from the same
  /// file (Xcode: Runner › Resources).
  func ocrCorrections() -> String? {
    guard let url = Bundle.main.url(forResource: "ocr_corrections.v1", withExtension: "json") else { return nil }
    return try? String(contentsOf: url, encoding: .utf8)
  }

  func appleTranslationLanguages() -> Set<String> {
    AppleTranslation.codes
  }

  func ensureAppleTranslation(source: String, target: String, done: @escaping (KotlinBoolean) -> Void) {
    Task { done(KotlinBoolean(bool: await AppleTranslation.status(source, target) == "installed")) }
  }

  func appleTranslate(source: String, target: String, text: String, done: @escaping (String?) -> Void) {
    AppleTranslation.translate(source, target, text, done: done)
  }

  func isTranslationModelDownloaded(language: String) -> Bool {
    let code = TranslateLanguage(rawValue: language)
    guard TranslateLanguage.allLanguages().contains(code) else { return false }
    return ModelManager.modelManager().isModelDownloaded(TranslateRemoteModel.translateRemoteModel(language: code))
  }

  /// Android keeps the DeepL/Gemini caches in the app's own files; here Application Support (not the Caches folder,
  /// which iOS may empty).
  func cloudCacheDirectory() -> String { Self.translationCacheDirectory() }

  /// Kept out of iCloud and computer backups, like Android's cache (not in its backup or device transfer; the
  /// privacy policy says so).
  static func translationCacheDirectory() -> String {
    var directory = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
      .appendingPathComponent("translation_cache", isDirectory: true)
    try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    var values = URLResourceValues()
    values.isExcludedFromBackup = true
    try? directory.setResourceValues(values)
    return directory.path
  }

  // MARK: - Translation cache screen (TranslationCacheChannel; RemotePlayController.kt cacheDocuments hooks)

  /// Before the screen changes the caches: the request being sent finishes first. Blocks; off the main thread.
  func awaitCloudWorkBeforeCacheChange() {
    if controllerMade { controller.awaitCloudWorkBeforeCacheChange() }
  }

  /// After the screen changed the caches: the translators look their lines up again. Main thread.
  func translationCacheChanged() {
    if controllerMade { controller.onManagedCacheChanged() }
  }

  /// `testOcrSelectedRegion`: area [index] read raw, in contrast and in adaptive threshold (the controller's
  /// captureOnce, as on Android); [done] on the main thread.
  func captureOnce(_ index: Int, _ done: @escaping (String, Any?) -> Void) {
    reconfigure()
    controller.captureOnce(regionIndex: Int32(index)) { text, timings in
      DispatchQueue.main.async { done(text, flutterValue(timings)) }
    }
  }

  /// `getGeminiRuntimeStatus`; [done] on the main thread.
  func geminiRuntimeStatus(_ done: @escaping (Any?) -> Void) {
    controller.geminiRuntimeStatus { status in
      DispatchQueue.main.async { done(flutterValue(status)) }
    }
  }

  func translationLanguages() -> Set<String> {
    Set(TranslateLanguage.allLanguages().map(\.rawValue))
  }

  private func translator(_ source: String, _ target: String) -> Translator? {
    let languages = TranslateLanguage.allLanguages()
    let from = TranslateLanguage(rawValue: source)
    let to = TranslateLanguage(rawValue: target)
    guard languages.contains(from), languages.contains(to), from != to else { return nil }
    translatorLock.lock()
    defer { translatorLock.unlock() }
    let key = "\(source)>\(target)"
    if let existing = translators[key] { return existing }
    let made = Translator.translator(options: TranslatorOptions(sourceLanguage: from, targetLanguage: to))
    translators[key] = made
    return made
  }

  func ensureTranslationModel(source: String, target: String, done: @escaping (KotlinBoolean) -> Void) {
    guard let translator = translator(source, target) else { return done(KotlinBoolean(bool: false)) }
    let conditions = ModelDownloadConditions(allowsCellularAccess: true, allowsBackgroundDownloading: true)
    translator.downloadModelIfNeeded(with: conditions) { error in done(KotlinBoolean(bool: error == nil)) }
  }

  func translate(source: String, target: String, text: String, done: @escaping (String?) -> Void) {
    guard let translator = translator(source, target) else { return done(nil) }
    translator.translate(text) { result, error in done(error == nil ? result : nil) }
  }

  // MARK: - Language models (the settings' translation language list; main thread)

  func supportsTranslation(_ code: String) -> Bool {
    TranslateLanguage.allLanguages().contains(TranslateLanguage(rawValue: code))
  }

  /// RemotePlayController.kt getTranslationLanguageModels: every ML Kit language, its names and whether its
  /// model is on the device.
  func translationLanguageModels() -> [[String: Any]] {
    let manager = ModelManager.modelManager()
    let turkish = Locale(identifier: "tr")
    let english = Locale(identifier: "en")
    return TranslateLanguage.allLanguages().map(\.rawValue).sorted().map { code in
      let model = TranslateRemoteModel.translateRemoteModel(language: TranslateLanguage(rawValue: code))
      return [
        "code": code,
        "name": turkish.localizedString(forLanguageCode: code) ?? code,
        "englishName": english.localizedString(forLanguageCode: code) ?? code,
        "nativeName": Locale(identifier: code).localizedString(forLanguageCode: code) ?? code,
        "downloaded": manager.isModelDownloaded(model),
      ]
    }
  }

  /// Downloads [code]'s model (through an English pair: English is always on the device). [done] on the main thread.
  func downloadTranslationLanguage(_ code: String, done: @escaping (Bool) -> Void) {
    if code == "en" { return done(true) }
    ensureTranslationModel(source: "en", target: code) { ready in
      DispatchQueue.main.async { done(ready.boolValue) }
    }
  }

  func hasAccess() -> Bool {
    accessLock.lock()
    defer { accessLock.unlock() }
    return accessAllowed
  }

  func emit(event: [String: Any]) {
    RemotePlayController.shared.emit(event.mapValues { $0 is NSNull ? nil : flutterValue($0) })
  }

  func log(message: String) {
    NSLog("GameTranslateOCR %@", message)
  }

  // MARK: - Translation start/stop (RemotePlayController.kt start/stopTranslationForeground; main thread)

  /// Arms translation (subscription or trial) and keeps the screen on while it runs. iOS has no foreground
  /// service; in the background translation keeps running in the PiP window (BackgroundPiP).
  func startTranslation() throws {
    try AccessController.shared.arm()
    AccessController.shared.onRemotePlayConnectionChanged(sessionConnected)
    UIApplication.shared.isIdleTimerDisabled = true
    refreshAccess()
    BackgroundPiP.shared.translationChanged(running: true)
  }

  func stopTranslation() {
    AccessController.shared.disarm()
    UIApplication.shared.isIdleTimerDisabled = false
    refreshAccess()
    BackgroundPiP.shared.translationChanged(running: false)
  }

  var translationRunning: Bool { AccessController.shared.armed }
}
