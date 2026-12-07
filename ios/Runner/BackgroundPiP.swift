import AVFoundation
import AVKit
import Flutter
import UIKit
import VideoToolbox

/// Stage 4: "Arka planda sürdür (Resim içinde resim)", the iOS counterpart of Android's foreground service
/// (TranslationForegroundService.kt). iOS suspends an app soon after it leaves the screen, which would stop Remote
/// Play, OCR and Dart's TV connection. While translation runs, the game picture with the live subtitle plays in a
/// small window that iOS shows over other apps (Picture in Picture); while that window is open, iOS keeps the app
/// running. When the user closes it, iOS suspends the app as usual.
///
/// App Store: PiP needs the "Audio, AirPlay, and Picture in Picture" background mode (`UIBackgroundModes: audio`)
/// and a `.playback` audio session. No sound is ever played: the visible window keeps the app alive. The session
/// mixes with other apps, so music on the phone keeps playing. The window opens only when the user leaves the app
/// while the inline preview is on screen (the system's own automatic start) or taps the button.
///
/// The idea (a sample buffer layer moved to the topmost on-screen host, a few frames a second with the subtitle
/// drawn in) comes from CouchSubs' BackgroundPiP.swift; no code was taken. Main thread.
final class BackgroundPiP: NSObject, FlutterStreamHandler {
  static let shared = BackgroundPiP()
  static let eventsChannel = "com.abrebostudio.consolegametranslator/pip_events"
  static let enabledKey = "background_pip"
  /// The window's picture: the stream's 16:9 at half of 720p.
  static let size = CGSize(width: 640, height: 360)
  /// Frames a second: enough for a subtitle and the game picture, light on the processor in the background.
  static let framesPerSecond = 3.0
  /// No new frame for this long: "translation waiting" (TranslationForegroundService.kt FRAME_STALE_TIMEOUT_MS).
  static let staleFrameSeconds: CFTimeInterval = 15
  /// The background clock (ticking every second) stopped for longer than this: iOS had suspended the app (screen
  /// locked, or no window). iOS suspends at once on the lock button, and even a 4 s lock kills the PS5 sockets.
  static let suspendedSeconds: CFTimeInterval = 2.5
  /// Back in the app and no new video frame for this long although the session is connected: its sockets died in
  /// the background (chiaki keeps sending to a dead socket and never ends the session by itself).
  static let returnFrameSeconds: TimeInterval = 4

  /// Seconds on a clock that keeps counting while the device sleeps (a locked iPad), unlike CACurrentMediaTime.
  static func clock() -> CFTimeInterval { CFTimeInterval(clock_gettime_nsec_np(CLOCK_MONOTONIC)) / 1_000_000_000 }

  let displayLayer = AVSampleBufferDisplayLayer()
  private var controller: AVPictureInPictureController?
  private var possibleObservation: NSKeyValueObservation?
  private var renderTimer: Timer?
  private let renderQueue = DispatchQueue(label: "com.abrebostudio.consolegametranslator.pip", qos: .utility)
  private var rendering = false
  private var ownsAudioSession = false
  private var hosts: [WeakHost] = []
  private var eventSink: FlutterEventSink?

  private var translationRunning = false
  private var isPossible = false
  private var isActive = false
  private var starting = false
  /// In the background a timer ticks every second; it stops while iOS suspends the app. The gap tells whether the
  /// app was suspended, whatever the window did (the lock screen suspends the app with the window still open).
  private var backgroundClock: Timer?
  private var lastBackgroundTick: CFTimeInterval?
  /// Translation stopped in the background (no window, or the window was closed): Dart shows a note.
  private var pausedWhileAway = false

  /// The subtitles Dart shows, by area (the `subtitleText` / `subtitleCleared` events).
  private var subtitles: [Int: String] = [:]
  /// Texts drawn in the window, in the app's language (Dart sends them; Swift has no translations).
  private var waitingText = "Remote Play karesi bekleniyor"
  private var staleText = "Çeviri beklemede"
  let dimmer = ScreenDimmer()
  private let health = SessionHealth()

  private override init() {
    super.init()
    displayLayer.videoGravity = .resizeAspect
    displayLayer.backgroundColor = UIColor.black.cgColor
    let center = NotificationCenter.default
    center.addObserver(self, selector: #selector(enteredBackground), name: UIApplication.didEnterBackgroundNotification,
                       object: nil)
    center.addObserver(self, selector: #selector(willEnterForeground),
                       name: UIApplication.willEnterForegroundNotification, object: nil)
    center.addObserver(self, selector: #selector(willResignActive), name: UIApplication.willResignActiveNotification,
                       object: nil)
  }

  static var isSupported: Bool { AVPictureInPictureController.isPictureInPictureSupported() }

  var enabled: Bool {
    get { UserDefaults.standard.object(forKey: Self.enabledKey) as? Bool ?? true }
    set {
      UserDefaults.standard.set(newValue, forKey: Self.enabledKey)
      update()
    }
  }

  func configure(messenger: FlutterBinaryMessenger) {
    FlutterEventChannel(name: Self.eventsChannel, binaryMessenger: messenger).setStreamHandler(self)
  }

  func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
    eventSink = events
    sendState()
    return nil
  }

  func onCancel(withArguments arguments: Any?) -> FlutterError? {
    eventSink = nil
    return nil
  }

  /// The `ps5_registration` methods of the PiP card; false for any other method.
  func handle(_ call: FlutterMethodCall, _ result: @escaping FlutterResult) -> Bool {
    switch call.method {
    case "getBackgroundPipState": result(state)
    case "setBackgroundPipEnabled":
      guard let value = call.arguments as? Bool else {
        result(FlutterError(code: "INVALID_ARGUMENT", message: "Geçersiz ayar.", details: nil))
        return true
      }
      enabled = value
      result(state)
    case "setBackgroundPipTexts":
      let texts = call.arguments as? [String: Any]
      if let text = texts?["waiting"] as? String, !text.isEmpty { waitingText = text }
      if let text = texts?["stale"] as? String, !text.isEmpty { staleText = text }
      if let text = texts?["wake"] as? String, !text.isEmpty { dimmer.wakeText = text }
      result(true)
    case "startPictureInPicture":
      guard let controller, controller.isPictureInPicturePossible, !controller.isPictureInPictureActive else {
        result(false)
        return true
      }
      controller.startPictureInPicture()
      result(true)
    case "dismissBackgroundPipNote":
      pausedWhileAway = false
      sendState()
      result(true)
    case "dimScreen": result(translationRunning && dimmer.dim())
    default: return false
    }
    return true
  }

  private var state: [String: Any] {
    [
      "supported": Self.isSupported,
      "enabled": enabled,
      "prepared": controller != nil,
      "possible": isPossible,
      "active": isActive,
      "pausedWhileAway": pausedWhileAway,
    ]
  }

  private func sendState() {
    eventSink?(state)
  }

  // MARK: - Translation (OcrService.startTranslation / stopTranslation)

  func translationChanged(running: Bool) {
    translationRunning = running
    if running { health.start() } else { health.stop() }
    if !running {
      dimmer.wake()
      pausedWhileAway = false
      subtitles = [:]
    }
    update()
  }

  private func update() {
    if translationRunning && enabled && Self.isSupported { prepare() } else { tearDown() }
    sendState()
  }

  private func prepare() {
    configureAudio()
    if controller == nil {
      let source = AVPictureInPictureController.ContentSource(sampleBufferDisplayLayer: displayLayer,
                                                              playbackDelegate: self)
      let made = AVPictureInPictureController(contentSource: source)
      made.delegate = self
      // A live picture: no skip buttons.
      made.requiresLinearPlayback = true
      made.canStartPictureInPictureAutomaticallyFromInline = true
      possibleObservation = made.observe(\.isPictureInPicturePossible, options: [.initial, .new]) {
        [weak self] controller, _ in
        let possible = controller.isPictureInPicturePossible
        DispatchQueue.main.async {
          guard let self, self.isPossible != possible else { return }
          self.isPossible = possible
          self.sendState()
        }
      }
      controller = made
      NSLog("GameTranslatePiP: prepared")
    }
    guard renderTimer == nil else { return }
    renderFrame()
    renderTimer = Timer.scheduledTimer(withTimeInterval: 1 / Self.framesPerSecond, repeats: true) { [weak self] _ in
      self?.renderFrame()
    }
  }

  private func tearDown() {
    renderTimer?.invalidate()
    renderTimer = nil
    if controller?.isPictureInPictureActive == true { controller?.stopPictureInPicture() }
    possibleObservation = nil
    if controller != nil { NSLog("GameTranslatePiP: removed") }
    controller = nil
    isPossible = false
    isActive = false
    starting = false
    displayLayer.flushAndRemoveImage()
    releaseAudio()
  }

  // MARK: - Audio session (needed by PiP; nothing is played)

  private func configureAudio() {
    guard !ownsAudioSession else { return }
    do {
      let session = AVAudioSession.sharedInstance()
      // `.mixWithOthers`: `.playback` alone would stop the music playing on the phone.
      try session.setCategory(.playback, mode: .moviePlayback, options: [.mixWithOthers])
      try session.setActive(true)
      ownsAudioSession = true
    } catch {
      NSLog("GameTranslatePiP: audio session could not be opened: %@", error.localizedDescription)
    }
  }

  private func releaseAudio() {
    guard ownsAudioSession else { return }
    ownsAudioSession = false
    try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
  }

  // MARK: - Background trips

  @objc private func willResignActive() {
    // Control Center, a call, the lock button or leaving the app: the dimmed screen comes back first.
    dimmer.wake()
  }

  @objc private func enteredBackground() {
    lastBackgroundTick = Self.clock()
    backgroundClock?.invalidate()
    backgroundClock = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
      self?.lastBackgroundTick = Self.clock()
    }
    NSLog("GameTranslatePiP: app in background (translating %@, window %@)", translationRunning ? "yes" : "no",
          isActive || starting ? "open" : "closed")
  }

  /// Back from a trip during which iOS suspended the app (screen locked, or no window): the Remote Play session is
  /// rebuilt at once (RemotePlayController.dropSessionAfterSuspension) and, while translating, the card says so.
  @objc private func willEnterForeground() {
    backgroundClock?.invalidate()
    backgroundClock = nil
    guard let last = lastBackgroundTick else { return }
    lastBackgroundTick = nil
    let suspended = Self.clock() - last
    if suspended >= Self.suspendedSeconds {
      NSLog("GameTranslatePiP: app was suspended in the background for about %.1f s", suspended)
      return sessionDiedInBackground()
    }
    // Not suspended by the clock: still make sure the picture comes back.
    let returnedAt = CACurrentMediaTime()
    DispatchQueue.main.asyncAfter(deadline: .now() + Self.returnFrameSeconds) { [weak self] in
      guard let self, UIApplication.shared.applicationState == .active,
            RemotePlayController.shared.isSessionConnected else { return }
      let lastFrame = RemotePlayController.shared.latestVideoFrameWithTime?.at ?? 0
      guard lastFrame < returnedAt else { return }
      NSLog("GameTranslatePiP: no video frame %.0f s after returning; the connection died in the background",
            Self.returnFrameSeconds)
      self.sessionDiedInBackground()
    }
  }

  /// Remote Play is connected again: the "iOS stopped translation" note has done its job.
  func sessionReconnected() {
    guard pausedWhileAway else { return }
    pausedWhileAway = false
    sendState()
  }

  private func sessionDiedInBackground() {
    guard RemotePlayController.shared.dropSessionAfterSuspension() else { return }
    if translationRunning {
      pausedWhileAway = true
      sendState()
    }
  }

  // MARK: - Inline preview (the PiP card on the home screen)

  fileprivate func attach(_ host: PipPreviewView) {
    hosts.removeAll { $0.view == nil || $0.view === host }
    hosts.append(WeakHost(view: host))
    moveLayer()
  }

  fileprivate func detach(_ host: PipPreviewView) {
    hosts.removeAll { $0.view == nil || $0.view === host }
    moveLayer()
  }

  fileprivate func layout(_ host: PipPreviewView) {
    guard displayLayer.superlayer === host.layer else { return }
    CATransaction.begin()
    CATransaction.setDisableActions(true)
    displayLayer.frame = host.bounds
    CATransaction.commit()
  }

  private func moveLayer() {
    guard let top = hosts.last(where: { $0.view?.window != nil })?.view else {
      displayLayer.removeFromSuperlayer()
      return
    }
    if displayLayer.superlayer !== top.layer { top.layer.addSublayer(displayLayer) }
    layout(top)
  }

  // MARK: - Subtitles (RemotePlayController.emit)

  func observe(_ event: [String: Any?]) {
    guard let type = event["type"] as? String else { return }
    let area = (event["regionIndex"] as? NSNumber)?.intValue
    switch type {
    case "subtitleText":
      let text = (event["text"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
      subtitles[area ?? 0] = text.isEmpty ? nil : text
    case "subtitleCleared":
      if let area { subtitles[area] = nil } else { subtitles = [:] }
    default: break
    }
  }

  // MARK: - Picture

  private func renderFrame() {
    guard !rendering else { return }
    let latest = RemotePlayController.shared.latestVideoFrameWithTime
    let stale = latest.map { CACurrentMediaTime() - $0.at > Self.staleFrameSeconds } ?? true
    let status = latest == nil ? waitingText : stale ? staleText : nil
    let subtitle = status == nil ? subtitles.keys.sorted().compactMap { subtitles[$0] }.joined(separator: "\n") : ""
    let frame = status == nil ? latest?.frame : nil
    rendering = true
    renderQueue.async { [weak self] in
      let sample = PipFrame.render(frame: frame, subtitle: subtitle, status: status, size: Self.size)
        .flatMap(PipFrame.sampleBuffer)
      DispatchQueue.main.async {
        guard let self else { return }
        self.rendering = false
        guard let sample, self.controller != nil else { return }
        if self.displayLayer.status == .failed { self.displayLayer.flush() }
        self.displayLayer.enqueue(sample)
      }
    }
  }

  private struct WeakHost {
    weak var view: PipPreviewView?
  }
}

extension BackgroundPiP: AVPictureInPictureControllerDelegate {
  func pictureInPictureControllerWillStartPictureInPicture(_ controller: AVPictureInPictureController) {
    DispatchQueue.main.async { self.starting = true }
  }

  func pictureInPictureControllerDidStartPictureInPicture(_ controller: AVPictureInPictureController) {
    DispatchQueue.main.async {
      self.starting = false
      self.isActive = true
      NSLog("GameTranslatePiP: window opened")
      self.sendState()
    }
  }

  func pictureInPictureController(_ controller: AVPictureInPictureController,
                                  failedToStartPictureInPictureWithError error: Error) {
    DispatchQueue.main.async {
      self.starting = false
      NSLog("GameTranslatePiP: window could not open: %@", error.localizedDescription)
      self.sendState()
    }
  }

  func pictureInPictureControllerDidStopPictureInPicture(_ controller: AVPictureInPictureController) {
    DispatchQueue.main.async {
      self.isActive = false
      self.starting = false
      // Closed in the background (the window's close button): iOS suspends the app shortly; the background clock
      // tells on return.
      if UIApplication.shared.applicationState == .background {
        NSLog("GameTranslatePiP: window closed in the background")
      }
      self.sendState()
    }
  }

  func pictureInPictureController(_ controller: AVPictureInPictureController,
                                  restoreUserInterfaceForPictureInPictureStopWithCompletionHandler
                                  completionHandler: @escaping (Bool) -> Void) {
    // Back to the app from the window: the home screen with the card is already there.
    completionHandler(true)
  }
}

extension BackgroundPiP: AVPictureInPictureSampleBufferPlaybackDelegate {
  func pictureInPictureController(_ controller: AVPictureInPictureController, setPlaying playing: Bool) {
    // A live picture cannot pause; translation stops with the app's own button.
  }

  func pictureInPictureControllerTimeRangeForPlayback(_ controller: AVPictureInPictureController) -> CMTimeRange {
    // Live: no progress bar.
    CMTimeRange(start: .negativeInfinity, duration: .positiveInfinity)
  }

  func pictureInPictureControllerIsPlaybackPaused(_ controller: AVPictureInPictureController) -> Bool { false }

  func pictureInPictureController(_ controller: AVPictureInPictureController,
                                  didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}

  func pictureInPictureController(_ controller: AVPictureInPictureController, skipByInterval skipInterval: CMTime,
                                  completion completionHandler: @escaping () -> Void) {
    completionHandler()
  }
}

// MARK: - Drawing

/// One window frame: the game picture with the subtitle in a band at the bottom, or a status text on black. CPU
/// drawing only (Core Graphics), so it also works in the background where GPU work is not allowed.
enum PipFrame {
  static func render(frame: CVPixelBuffer?, subtitle: String, status: String?, size: CGSize) -> CVPixelBuffer? {
    let attributes: [CFString: Any] = [kCVPixelBufferCGImageCompatibilityKey: true,
                                       kCVPixelBufferCGBitmapContextCompatibilityKey: true,
                                       kCVPixelBufferIOSurfacePropertiesKey: [:] as CFDictionary]
    var output: CVPixelBuffer?
    guard CVPixelBufferCreate(kCFAllocatorDefault, Int(size.width), Int(size.height), kCVPixelFormatType_32BGRA,
                              attributes as CFDictionary, &output) == kCVReturnSuccess, let buffer = output else {
      return nil
    }
    CVPixelBufferLockBaseAddress(buffer, [])
    defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
    guard let context = CGContext(
      data: CVPixelBufferGetBaseAddress(buffer), width: Int(size.width), height: Int(size.height),
      bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
      bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
    else { return nil }
    let bounds = CGRect(origin: .zero, size: size)
    context.setFillColor(UIColor.black.cgColor)
    context.fill(bounds)
    if let frame {
      var image: CGImage?
      VTCreateCGImageFromCVPixelBuffer(frame, options: nil, imageOut: &image)
      if let image {
        context.interpolationQuality = .low
        // Core Graphics draws images upright in its own (bottom-up) space.
        context.draw(image, in: aspectFit(CGSize(width: image.width, height: image.height), in: bounds))
      }
    }
    // UIKit text drawing expects top-down coordinates.
    context.translateBy(x: 0, y: size.height)
    context.scaleBy(x: 1, y: -1)
    UIGraphicsPushContext(context)
    defer { UIGraphicsPopContext() }
    if let status {
      drawCentered(status, in: bounds)
      return buffer
    }
    guard !subtitle.isEmpty else { return buffer }
    let paragraph = NSMutableParagraphStyle()
    paragraph.alignment = .center
    paragraph.lineBreakMode = .byWordWrapping
    let text = NSAttributedString(string: subtitle, attributes: [
      .font: UIFont.systemFont(ofSize: 28, weight: .semibold), .foregroundColor: UIColor.white,
      .paragraphStyle: paragraph,
    ])
    let inset: CGFloat = 18
    let width = size.width - inset * 2
    let measured = text.boundingRect(with: CGSize(width: width, height: size.height * 0.6),
                                     options: [.usesLineFragmentOrigin, .usesFontLeading], context: nil)
    let height = min(ceil(measured.height), size.height * 0.6)
    let band = CGRect(x: 0, y: size.height - height - inset * 1.5, width: size.width, height: height + inset * 1.5)
    UIColor(white: 0, alpha: 0.72).setFill()
    context.fill(band)
    text.draw(with: CGRect(x: inset, y: band.minY + inset * 0.75, width: width, height: height),
              options: [.usesLineFragmentOrigin, .usesFontLeading, .truncatesLastVisibleLine], context: nil)
    return buffer
  }

  private static func drawCentered(_ string: String, in bounds: CGRect) {
    let paragraph = NSMutableParagraphStyle()
    paragraph.alignment = .center
    let text = NSAttributedString(string: string, attributes: [
      .font: UIFont.systemFont(ofSize: 26, weight: .medium), .foregroundColor: UIColor(white: 1, alpha: 0.75),
      .paragraphStyle: paragraph,
    ])
    let width = bounds.width - 48
    let measured = text.boundingRect(with: CGSize(width: width, height: bounds.height),
                                     options: [.usesLineFragmentOrigin, .usesFontLeading], context: nil)
    text.draw(with: CGRect(x: 24, y: (bounds.height - measured.height) / 2, width: width, height: ceil(measured.height)),
              options: [.usesLineFragmentOrigin, .usesFontLeading], context: nil)
  }

  static func aspectFit(_ content: CGSize, in bounds: CGRect) -> CGRect {
    guard content.width > 0, content.height > 0 else { return bounds }
    let scale = min(bounds.width / content.width, bounds.height / content.height)
    let size = CGSize(width: content.width * scale, height: content.height * scale)
    return CGRect(x: bounds.midX - size.width / 2, y: bounds.midY - size.height / 2, width: size.width,
                  height: size.height)
  }

  /// A frame shown at once (live picture; time from the host clock).
  static func sampleBuffer(_ pixelBuffer: CVPixelBuffer) -> CMSampleBuffer? {
    var format: CMVideoFormatDescription?
    guard CMVideoFormatDescriptionCreateForImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pixelBuffer,
                                                       formatDescriptionOut: &format) == noErr, let format else {
      return nil
    }
    var timing = CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: CMClockGetTime(CMClockGetHostTimeClock()),
                                    decodeTimeStamp: .invalid)
    var sample: CMSampleBuffer?
    guard CMSampleBufferCreateReadyWithImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pixelBuffer,
                                                   formatDescription: format, sampleTiming: &timing,
                                                   sampleBufferOut: &sample) == noErr, let sample else { return nil }
    if let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: true),
       CFArrayGetCount(attachments) > 0 {
      let dictionary = unsafeBitCast(CFArrayGetValueAtIndex(attachments, 0), to: CFMutableDictionary.self)
      CFDictionarySetValue(dictionary, Unmanaged.passUnretained(kCMSampleAttachmentKey_DisplayImmediately).toOpaque(),
                           Unmanaged.passUnretained(kCFBooleanTrue).toOpaque())
    }
    return sample
  }
}

// MARK: - Inline preview platform view (`pip_preview`)

/// Holds the PiP layer on screen; the newest one on screen gets it. Leaving the app while it is visible opens the
/// window by itself.
final class PipPreviewView: UIView {
  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .black
    isUserInteractionEnabled = false
  }

  required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

  override func didMoveToWindow() {
    super.didMoveToWindow()
    if window != nil { BackgroundPiP.shared.attach(self) } else { BackgroundPiP.shared.detach(self) }
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    BackgroundPiP.shared.layout(self)
  }
}

final class PipPreviewViewFactory: NSObject, FlutterPlatformViewFactory {
  static let viewType = "com.abrebostudio.consolegametranslator/pip_preview"

  func create(withFrame frame: CGRect, viewIdentifier viewId: Int64, arguments args: Any?) -> FlutterPlatformView {
    PipPreviewPlatformView(frame: frame)
  }
}

final class PipPreviewPlatformView: NSObject, FlutterPlatformView {
  let preview: PipPreviewView
  init(frame: CGRect) { preview = PipPreviewView(frame: frame) }
  func view() -> UIView { preview }
}

// MARK: - Dimmed screen

/// "Ekranı karart": while translating, the screen stays on but turns black at the lowest brightness. iOS stops the
/// app when the screen locks (Android keeps running with a wake lock); a dimmed screen keeps Remote Play, OCR and the
/// TV connection going, saves battery and does not light up a dark room. A tap, stopping translation or leaving the
/// app brings the screen and its brightness back. Idea from CouchSubs (#1584); no code taken. Main thread.
final class ScreenDimmer {
  var wakeText = "Ekranı açmak için dokun"
  private var window: UIWindow?
  private var savedBrightness: CGFloat?

  var isDimmed: Bool { window != nil }

  /// True if the screen was dimmed now.
  func dim() -> Bool {
    guard window == nil,
          let scene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first(where: { $0.activationState == .foregroundActive }) else { return false }
    let made = UIWindow(windowScene: scene)
    made.windowLevel = .alert + 1
    made.backgroundColor = .black
    let controller = UIViewController()
    controller.view.backgroundColor = .black
    let label = UILabel()
    label.text = wakeText
    label.textColor = UIColor(white: 1, alpha: 0.35)
    label.font = .systemFont(ofSize: 15)
    label.numberOfLines = 0
    label.textAlignment = .center
    label.translatesAutoresizingMaskIntoConstraints = false
    controller.view.addSubview(label)
    // OLED: the text is not always at the same place.
    let share = CGFloat.random(in: 0.2...0.8)
    NSLayoutConstraint.activate([
      label.centerXAnchor.constraint(equalTo: controller.view.centerXAnchor),
      label.widthAnchor.constraint(lessThanOrEqualTo: controller.view.widthAnchor, constant: -48),
      NSLayoutConstraint(item: label, attribute: .centerY, relatedBy: .equal, toItem: controller.view,
                         attribute: .bottom, multiplier: share, constant: 0),
    ])
    controller.view.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tapped)))
    made.rootViewController = controller
    made.isHidden = false
    window = made
    savedBrightness = scene.screen.brightness
    scene.screen.brightness = 0
    NSLog("GameTranslatePiP: screen dimmed")
    return true
  }

  @objc private func tapped() { wake() }

  func wake() {
    guard let current = window else { return }
    if let savedBrightness { current.windowScene?.screen.brightness = savedBrightness }
    savedBrightness = nil
    current.isHidden = true
    window = nil
    NSLog("GameTranslatePiP: screen woke")
  }
}

// MARK: - Long session health

/// While translating, every ten minutes (and on each memory warning) one line in the device log: memory, heat,
/// time since the last video frame, whether the app is in front. For long sessions (stage 4e): CouchSubs saw iOS
/// close its app after 40-45 minutes for memory, without a crash report. Main thread.
final class SessionHealth {
  static let interval: TimeInterval = 600
  private var timer: Timer?
  private var startedAt: Date?
  private var warnings = 0
  private var observer: NSObjectProtocol?

  func start() {
    guard timer == nil else { return }
    startedAt = Date()
    warnings = 0
    write("started")
    timer = Timer.scheduledTimer(withTimeInterval: Self.interval, repeats: true) { [weak self] _ in
      self?.write("every 10 min")
    }
    observer = NotificationCenter.default.addObserver(
      forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main
    ) { [weak self] _ in
      self?.warnings += 1
      self?.write("memory warning")
    }
  }

  func stop() {
    guard timer != nil else { return }
    write("stopped")
    timer?.invalidate()
    timer = nil
    if let observer { NotificationCenter.default.removeObserver(observer) }
    observer = nil
    startedAt = nil
  }

  private func write(_ reason: String) {
    let minutes = startedAt.map { Int(Date().timeIntervalSince($0) / 60) } ?? 0
    let frameAge = RemotePlayController.shared.latestVideoFrameWithTime
      .map { String(format: "%.1f s", CACurrentMediaTime() - $0.at) } ?? "none"
    let thermal: String
    switch ProcessInfo.processInfo.thermalState {
    case .nominal: thermal = "nominal"
    case .fair: thermal = "fair"
    case .serious: thermal = "serious"
    case .critical: thermal = "critical"
    @unknown default: thermal = "unknown"
    }
    let state: String
    switch UIApplication.shared.applicationState {
    case .active: state = "front"
    case .inactive: state = "inactive"
    case .background: state = "background"
    @unknown default: state = "unknown"
    }
    NSLog("GameTranslateHealth: %@; translating %d min; memory %d MB; memory warnings %d; thermal %@; last frame %@; app %@",
          reason, minutes, Self.footprintMB(), warnings, thermal, frameAge, state)
  }

  /// The app's memory footprint as iOS counts it against its limit (phys_footprint).
  static func footprintMB() -> Int {
    var info = task_vm_info_data_t()
    var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
    let result = withUnsafeMutablePointer(to: &info) {
      $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
        task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
      }
    }
    return result == KERN_SUCCESS ? Int(info.phys_footprint / 1_048_576) : -1
  }
}
