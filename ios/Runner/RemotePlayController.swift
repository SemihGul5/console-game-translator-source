import CChiaki
import Flutter
import Foundation

/// Registered PS5 and PSN account ID (RegisteredConsoleStore.kt). Android encrypts them with a Keystore AES key;
/// here they live in the Keychain (this device only, after first unlock).
enum RegisteredConsoleStore {
  struct Console {
    let host: String
    let nickname: String
    let registrationKey: Data
    let morning: Data
    /// PS5 MAC from registration.
    let serverMac: Data?
  }

  private static let consoleAccount = "registered_console"
  private static let accountIdAccount = "psn_account_id"
  static let accountIdSize = 8

  static func save(_ console: Console) throws {
    var json: [String: Any] = [
      "host": console.host, "nickname": console.nickname,
      "registrationKey": console.registrationKey.base64EncodedString(),
      "morning": console.morning.base64EncodedString(),
    ]
    if let mac = console.serverMac { json["serverMac"] = mac.base64EncodedString() }
    let data = try JSONSerialization.data(withJSONObject: json)
    guard SecureStore.write(consoleAccount, String(decoding: data, as: UTF8.self)) else {
      throw StoreError.message("Konsol bilgileri güvenli depoya yazılamadı.")
    }
  }

  static func load() -> Console? {
    guard let text = SecureStore.read(consoleAccount),
          let json = (try? JSONSerialization.jsonObject(with: Data(text.utf8))) as? [String: Any],
          let host = json["host"] as? String,
          let key = (json["registrationKey"] as? String).flatMap({ Data(base64Encoded: $0) }),
          let morning = (json["morning"] as? String).flatMap({ Data(base64Encoded: $0) }) else { return nil }
    return Console(host: host, nickname: json["nickname"] as? String ?? "", registrationKey: key, morning: morning,
                   serverMac: (json["serverMac"] as? String).flatMap { Data(base64Encoded: $0) })
  }

  /// The console got a new network address; a pairing removed or replaced meanwhile is left alone.
  static func updateHost(_ console: Console, host: String) throws {
    guard let current = load(), current.registrationKey == console.registrationKey else { return }
    try save(.init(host: host, nickname: current.nickname, registrationKey: current.registrationKey,
                   morning: current.morning, serverMac: current.serverMac))
  }

  /// Removes the console and the PSN account ID, as Android's clear() empties its whole store.
  static func clear() throws {
    guard SecureStore.delete(consoleAccount), SecureStore.delete(accountIdAccount) else {
      throw StoreError.message("Güvenli kayıt silinemedi.")
    }
  }

  static func saveAccountId(_ accountId: Data) throws {
    guard accountId.count == accountIdSize else { throw StoreError.message("PSN Account ID 8 bayt olmalı.") }
    guard SecureStore.write(accountIdAccount, accountId.base64EncodedString()) else {
      throw StoreError.message("PSN Account ID güvenli depoya yazılamadı.")
    }
  }

  static func loadAccountId() -> Data? {
    guard let data = SecureStore.read(accountIdAccount).flatMap({ Data(base64Encoded: $0) }),
          data.count == accountIdSize else { return nil }
    return data
  }

  static func clearAccountId() throws {
    guard SecureStore.delete(accountIdAccount) else {
      throw StoreError.message("PSN Account ID güvenli depodan silinemedi.")
    }
  }

  enum StoreError: LocalizedError {
    case message(String)
    var errorDescription: String? { if case .message(let text) = self { return text }; return nil }
  }
}

/// iOS side of RemotePlayController.kt: PS5 registration, saved console and the `ps5_events` stream.
/// Sessions and video arrive in the next step. Runs on the main thread.
final class RemotePlayController: NSObject, FlutterStreamHandler {
  static let shared = RemotePlayController()
  static let eventsChannel = "com.abrebostudio.consolegametranslator/ps5_events"

  private var eventSink: FlutterEventSink?
  private var activeRegistration: ChiakiRegistration?
  private var pendingRegistrationResult: FlutterResult?
  private var registrationHost = ""
  private var activeDiscovery: Discovery?
  private var psnExchangeInFlight = false
  private var psnTurnstile: PsnTurnstileViewController?

  // Session state lives on the main thread; chiaki's blocking calls run on `worker` (Android's worker executor).
  private let worker = DispatchQueue(label: "com.abrebostudio.consolegametranslator.remoteplay")
  private var activeSession: ChiakiStreamSession?
  private var activeDecoder: H264Decoder?
  private var sessionConnected = false
  private var sessionStartPending = false
  private var sessionStopPending = false
  private var sessionCancellationRequested = false
  private weak var videoView: ChiakiVideoView?
  private let videoLock = NSLock()

  /// The newest video view gets the picture (Android: the newest PlatformView surface wins).
  func attachVideoView(_ view: ChiakiVideoView) {
    videoLock.lock()
    videoView = view
    videoLock.unlock()
  }

  private func currentVideoView() -> ChiakiVideoView? {
    videoLock.lock(); defer { videoLock.unlock() }
    return videoView
  }

  /// The last decoded PS5 frame, for OCR in stage 3.
  var latestVideoFrame: CVPixelBuffer? { activeDecoder?.latestFrame }
  /// The last decoded frame and its decode time, for the PiP window (BackgroundPiP).
  var latestVideoFrameWithTime: (frame: CVPixelBuffer, at: CFTimeInterval)? { activeDecoder?.latestFrameWithTime }

  func configure(messenger: FlutterBinaryMessenger) {
    FlutterEventChannel(name: Self.eventsChannel, binaryMessenger: messenger).setStreamHandler(self)
    let access = AccessController.shared
    access.onDenied = { [weak self] in
      self?.emit(["type": "accessDenied"])
      self?.stopAfterAccessEnded()
    }
    access.onTrialEnding = { [weak self] minutes in
      TrialNotifications.shared.showEnding(minutes: minutes)
      self?.emit(["type": "trialEnding", "minutes": minutes])
    }
    access.onTrialEnded = { [weak self] in
      TrialNotifications.shared.showEnded()
      self?.emit(["type": "subtitleCleared"])
      self?.emit(["type": "accessDenied", "reason": "trial_ended"])
      // Translation is already off. The session stays a moment, so the app may still send the TV its message and
      // take it down again (RemotePlayController.kt TRIAL_ENDED_MESSAGE_MS).
      DispatchQueue.main.asyncAfter(deadline: .now() + 12) { self?.stopAfterAccessEnded() }
    }
  }

  /// Not when a plan was bought and translation started again meanwhile.
  private func stopAfterAccessEnded() {
    guard !AccessController.shared.armed else { return }
    OcrService.shared.stopTranslation()
    stopSession()
  }

  func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
    eventSink = events
    OcrService.shared.listenerAttached()
    return nil
  }

  func onCancel(withArguments arguments: Any?) -> FlutterError? {
    eventSink = nil
    return nil
  }

  func emit(_ event: [String: Any?]) {
    let send: () -> Void = { [weak self] in
      // Dublaj (debug only for now): each line is decided before it is shown, so a line spoken in "Dublaj" mode
      // never flashes on screen, in the PiP window or on the TV (VoicePackPlayer, shared DubbingDirector).
      let shown = VoicePackPlayer.shared.decide(event)
      // The PiP window draws the same subtitles Dart shows (BackgroundPiP).
      BackgroundPiP.shared.observe(shown)
      self?.eventSink?(shown.mapValues { $0 ?? NSNull() })
    }
    if Thread.isMainThread { send() } else { DispatchQueue.main.async(execute: send) }
  }

  /// Handles the Remote Play methods of the `ps5_registration` channel; false for any other method.
  func handle(_ call: FlutterMethodCall, _ result: @escaping FlutterResult) -> Bool {
    switch call.method {
    case "registerPs5": startRegistration(call.arguments as? [String: Any], result)
    case "cancelRegistration":
      activeRegistration?.stop()
      result(true)
    case "getSavedConsole":
      result(RegisteredConsoleStore.load().map { ["host": $0.host, "nickname": $0.nickname] })
    case "startDiscovery": startDiscovery(result)
    case "stopDiscovery":
      stopDiscovery()
      result(true)
    case "getPsnAccountIdState": result(RegisteredConsoleStore.loadAccountId() != nil)
    case "exchangePsnCode": exchangePsnCode(call.arguments as? [String: Any], result)
    case "deleteSavedConsole":
      stopSession { [weak self] stopError in
        guard let self else { return }
        if let stopError { return self.fail(result, "SESSION_STOP_FAILED", stopError) }
        do {
          try RegisteredConsoleStore.clear()
          result(true)
        } catch {
          self.fail(result, "SECURE_STORAGE_DELETE_FAILED", "Kayıtlı PSN ve PS5 bilgileri silinemedi.")
        }
      }
    case "startSession": startSession(result)
    case "stopSession":
      stopSession { [weak self] stopError in
        if let stopError { self?.fail(result, "SESSION_STOP_FAILED", stopError) } else { result(true) }
      }
    case "getSessionState":
      result([
        "active": (activeSession != nil && !sessionStopPending) || sessionStartPending,
        "connected": sessionConnected && !sessionStopPending,
        "starting": sessionStartPending,
        "videoReady": !sessionStopPending && activeSession != nil,
      ])
    // The decoder needs no surface; the view only displays frames.
    case "isVideoSurfaceReady": result(true)
    case "recoverVideoOutput": result(true)
    default: return false
    }
    return true
  }

  // MARK: - Registration (RemotePlayController.kt startRegistration / handleRegistrationEvent)

  private func fail(_ result: FlutterResult, _ code: String, _ message: String) {
    result(FlutterError(code: code, message: message, details: nil))
  }

  private func startRegistration(_ arguments: [String: Any]?, _ result: @escaping FlutterResult) {
    if activeRegistration != nil {
      return fail(result, "REGISTRATION_BUSY", "Bir PS5 kayıt işlemi zaten çalışıyor.")
    }
    let host = (arguments?["host"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    registrationHost = host
    let pinText = (arguments?["pin"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    guard Self.isValidIpv4(host) else { return fail(result, "INVALID_HOST", "PS5 IPv4 adresini kontrol et.") }
    guard let accountId = RegisteredConsoleStore.loadAccountId() else {
      return fail(result, "PSN_AUTH_REQUIRED", "Önce PSN hesabını doğrula.")
    }
    guard SettingsChannel.fullMatch(pinText, "^[0-9]{8}$"), let pin = UInt32(pinText) else {
      return fail(result, "INVALID_PIN", "PIN kodu 8 rakam olmalı.")
    }
    pendingRegistrationResult = result
    do {
      // Chiaki diagnostic messages may contain registration or session data: log mask 0, as on Android.
      activeRegistration = try ChiakiRegistration(target: CHIAKI_TARGET_PS5_1, host: host, broadcast: false,
                                                  psnAccountId: accountId, pin: pin) { [weak self] event in
        DispatchQueue.main.async { self?.handleRegistrationEvent(event) }
      }
    } catch {
      pendingRegistrationResult = nil
      activeRegistration = nil
      fail(result, "REGISTRATION_START_FAILED", "Chiaki kayıt işlemi başlatılamadı.")
    }
  }

  private func handleRegistrationEvent(_ event: RegistrationEvent) {
    guard let result = pendingRegistrationResult else { return }
    pendingRegistrationResult = nil
    defer { releaseRegistration() }
    switch event {
    case .success(let host):
      do {
        try RegisteredConsoleStore.save(.init(host: registrationHost, nickname: host.serverNickname,
                                              registrationKey: host.rpRegistKey, morning: host.rpKey,
                                              serverMac: host.serverMac))
        result(["status": "success", "host": registrationHost, "nickname": host.serverNickname,
                "accessPointName": host.apName])
        emit(["type": "registered", "nickname": host.serverNickname])
      } catch {
        fail(result, "SECURE_STORAGE_FAILED", "PS5 kaydı alındı ancak güvenli depoya yazılamadı.")
      }
    case .failed:
      fail(result, "REGISTRATION_FAILED",
           "Chiaki-ng PS5 kaydını tamamlayamadı. Host ve PIN bilgilerini kontrol edip yeniden dene.")
    case .canceled:
      fail(result, "REGISTRATION_CANCELED", "PS5 kayıt işlemi iptal edildi.")
    }
  }

  /// Runs on the main thread, never on chiaki's registration thread (dispose joins that thread).
  private func releaseRegistration() {
    let current = activeRegistration
    activeRegistration = nil
    current?.dispose()
  }

  // MARK: - PSN account (RemotePlayController.kt exchangePsnCode)

  private func exchangePsnCode(_ arguments: [String: Any]?, _ result: @escaping FlutterResult) {
    let code = (arguments?["code"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    guard !code.isEmpty, code.utf16.count <= 4096,
          !code.unicodeScalars.contains(where: { $0.value <= 0x20 || $0.value == 0x7f }) else {
      return fail(result, "INVALID_AUTH_CODE", "PSN yönlendirme kodu geçersiz.")
    }
    guard !psnExchangeInFlight else { return fail(result, "PSN_AUTH_BUSY", "PSN hesabı zaten doğrulanıyor.") }
    let clients: [PsnBrokerClient]
    do {
      // The fallback is the same broker on another Cloudflare domain; some operators block one of them.
      let primary = try PsnBrokerClient(origin: PsnBrokerClient.configuredOrigin)
      let fallback = try? PsnBrokerClient(origin: PsnBrokerClient.fallbackOrigin)
      clients = [primary] + (fallback.map { [$0] } ?? [])
    } catch {
      return fail(result, "PSN_BROKER_NOT_CONFIGURED", "PSN hesap doğrulama sunucusu yapılandırılmamış.")
    }
    psnExchangeInFlight = true
    emit(["type": "psnProgress", "stage": "securityCheck"])
    guard clients.count > 1 else { return startPsnChallenge(clients, index: 0, code: code, result: result) }
    Task { @MainActor in
      // Start from the first origin the exchange request can reach; if none answers, try them in order.
      var first = 0
      for index in clients.indices {
        if await clients[index].isReachable() {
          first = index
          break
        }
      }
      self.startPsnChallenge(clients, index: first, code: code, result: result)
    }
  }

  private func startPsnChallenge(_ clients: [PsnBrokerClient], index: Int, code: String,
                                 result: @escaping FlutterResult) {
    let client = clients[index]
    let hasFallback = index + 1 < clients.count
    let challenge = PsnTurnstileViewController(origin: client.origin, digest: PsnBrokerClient.codeDigest(code),
                                               maxRetries: hasFallback ? 0 : 2) {
      [weak self] proof in
      guard let self else { return }
      self.psnTurnstile = nil
      if hasFallback, case .failure(let error) = proof,
         case .unreachable? = error as? PsnBrokerClient.Failure {
        // Let the first sheet finish dismissing before presenting the next one.
        // The proof is bound to the page's host, so the exchange uses the same client.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
          self?.startPsnChallenge(clients, index: index + 1, code: code, result: result)
        }
        return
      }
      switch proof {
      case .failure(let error):
        self.psnExchangeInFlight = false
        result(FlutterError(code: "PSN_SECURITY_CHECK_FAILED", message: error.localizedDescription, details: nil))
      case .success(let token):
        self.emit(["type": "psnProgress", "stage": "broker"])
        Task { @MainActor in
          do {
            let encoded = try await client.exchange(code: code, turnstileToken: token)
            guard let accountId = Data(base64Encoded: encoded), accountId.count == RegisteredConsoleStore.accountIdSize else {
              throw PsnBrokerClient.Failure.message("PSN hesap yanıtı geçersiz.")
            }
            try RegisteredConsoleStore.saveAccountId(accountId)
            self.psnExchangeInFlight = false
            self.emit(["type": "psnAuthenticated"])
            result(true)
          } catch {
            self.psnExchangeInFlight = false
            result(FlutterError(code: "PSN_AUTH_FAILED", message: Self.psnFailureMessage(error), details: nil))
          }
        }
      }
    }
    psnTurnstile = challenge
    do {
      try challenge.show()
    } catch {
      psnTurnstile = nil
      psnExchangeInFlight = false
      fail(result, "PSN_SECURITY_CHECK_FAILED",
           "Güvenlik doğrulaması açılamadı. Uygulamayı yeniden açıp tekrar dene.")
    }
  }

  private static func psnFailureMessage(_ error: Error) -> String {
    if let failure = error as? PsnBrokerClient.Failure { return failure.localizedDescription }
    if let failure = error as? RegisteredConsoleStore.StoreError { return failure.localizedDescription }
    let code = (error as? URLError)?.code
    switch code {
    case .timedOut?: return "Hesap doğrulama sunucusundan yanıt alınamadı. Tekrar dene."
    case .secureConnectionFailed?, .serverCertificateUntrusted?, .serverCertificateHasBadDate?,
         .serverCertificateHasUnknownRoot?, .serverCertificateNotYetValid?:
      return "Hesap doğrulama sunucusunun TLS sertifikası doğrulanamadı."
    // The numeric code (never the description, which may hold a URL) tells support what failed.
    default:
      let suffix = (error as? URLError).map { " (NSURLError \($0.errorCode))" } ?? ""
      return "PSN hesabı doğrulanamadı. Giriş akışını yeniden başlatıp tekrar dene.\(suffix)"
    }
  }

  // MARK: - "Ağda PS5 ara" (RemotePlayController.kt startDiscovery / stopDiscovery)

  private final class Discovery {
    private let lock = NSLock()
    private var stopped = false
    /// Dart stops it after 8 s; this holds should that never come.
    private let end = Date(timeIntervalSinceNow: 30)

    var isStopped: Bool {
      lock.lock(); defer { lock.unlock() }
      return stopped || Date() > end
    }

    func stop() {
      lock.lock(); defer { lock.unlock() }
      stopped = true
    }
  }

  private func startDiscovery(_ result: FlutterResult) {
    if let running = activeDiscovery, !running.isStopped { return result(true) }
    let discovery = Discovery()
    activeDiscovery = discovery
    DispatchQueue.global(qos: .userInitiated).async { [weak self] in
      ConsoleLocator.discover(isStopped: { discovery.isStopped }) { consoles in
        let hosts = consoles.map { ["host": $0.host, "nickname": $0.nickname, "state": $0.state] }
        DispatchQueue.main.async {
          guard let self, self.activeDiscovery === discovery else { return }
          self.emit(["type": "discovery", "hosts": hosts])
        }
      }
    }
    result(true)
    emit(["type": "discovering"])
  }

  private func stopDiscovery() {
    activeDiscovery?.stop()
    activeDiscovery = nil
  }

  // MARK: - Session (RemotePlayController.kt startSession / handleSessionEvent / stopSession)

  private func startSession(_ result: @escaping FlutterResult) {
    if activeSession != nil || sessionStartPending || sessionStopPending {
      return fail(result, "SESSION_BUSY", "Bir Remote Play oturumu zaten açık.")
    }
    guard let console = RegisteredConsoleStore.load() else {
      return fail(result, "NO_REGISTERED_CONSOLE", "Önce bir PS5'i kaydet.")
    }
    sessionCancellationRequested = false
    sessionStartPending = true
    emit(["type": "connecting", "host": console.host])
    let profile = ChiakiVideoProfile.preset(CHIAKI_VIDEO_RESOLUTION_PRESET_720p, CHIAKI_VIDEO_FPS_PRESET_30,
                                            codec: CHIAKI_CODEC_H264)
    NSLog("GameTranslateRemotePlay: SESSION_VIDEO_PROFILE profile=%ux%u@%ufps bitrate=%u",
          profile.width, profile.height, profile.maxFps, profile.bitrate)
    worker.async { [weak self] in
      let info = ChiakiConnectionInfo(ps5: true, host: Self.locateConsole(console), registKey: console.registrationKey,
                                      morning: console.morning, videoProfile: profile)
      let created: ChiakiStreamSession
      do {
        created = try ChiakiStreamSession(info)
      } catch {
        DispatchQueue.main.async { self?.sessionStartFailed(result) }
        return
      }
      let decoder = H264Decoder()
      decoder.onFrame = { [weak self] frame in self?.currentVideoView()?.show(frame) }
      created.onVideoSample = { buffer, _, _ in decoder.decode(buffer) }
      created.onEvent = { [weak self, weak created] event in
        DispatchQueue.main.async {
          guard let self, let created else { return }
          self.handleSessionEvent(created, event)
        }
      }
      DispatchQueue.main.async {
        guard let self else { return }
        if self.sessionCancellationRequested {
          self.sessionStartPending = false
          self.worker.async { created.dispose() }
          self.emit(["type": "stopped"])
          return self.fail(result, "SESSION_CANCELLED", "PS5 bağlantısı iptal edildi.")
        }
        self.activeSession = created
        self.activeDecoder = decoder
        self.sessionConnected = false
        self.worker.async {
          let started = created.start()
          DispatchQueue.main.async {
            self.sessionStartPending = false
            guard started.isSuccess else {
              NSLog("GameTranslateRemotePlay: Chiaki session could not start: %@", Chiaki.errorString(started))
              if self.activeSession === created { self.activeSession = nil; self.activeDecoder = nil }
              self.worker.async { created.dispose() }
              return self.sessionStartFailed(result)
            }
            if self.sessionCancellationRequested {
              if self.activeSession === created { self.activeSession = nil; self.activeDecoder = nil }
              self.worker.async { created.stopAndDispose() }
              self.emit(["type": "stopped"])
              return self.fail(result, "SESSION_CANCELLED", "PS5 bağlantısı iptal edildi.")
            }
            result(true)
          }
        }
      }
    }
  }

  /// Where the paired PS5 is now; a new address is kept. The saved one when it does not answer.
  private static func locateConsole(_ console: RegisteredConsoleStore.Console) -> String {
    let found = ConsoleLocator.find(savedHost: console.host, mac: console.serverMac, nickname: console.nickname)
    NSLog("GameTranslateRemotePlay: CONSOLE_LOOKUP answered=%@ moved=%@", found != nil ? "true" : "false",
          found != nil && found != console.host ? "true" : "false")
    guard let found, found != console.host else { return console.host }
    // The session can use the new address even if it cannot be stored now.
    try? RegisteredConsoleStore.updateHost(console, host: found)
    return found
  }

  private func sessionStartFailed(_ result: FlutterResult) {
    sessionStartPending = false
    if sessionCancellationRequested {
      emit(["type": "stopped"])
    } else {
      emit(["type": "error", "message": "Remote Play oturumu başlatılamadı."])
    }
    fail(result, "SESSION_START_FAILED", "Remote Play oturumu başlatılamadı.")
  }

  private func handleSessionEvent(_ session: ChiakiStreamSession, _ event: ChiakiSessionEvent) {
    guard activeSession === session else { return }
    switch event {
    case .connected:
      sessionConnected = true
      BackgroundPiP.shared.sessionReconnected()
      AccessController.shared.onRemotePlayConnectionChanged(sessionConnected && !sessionStopPending)
      OcrService.shared.sessionChanged(connected: sessionConnected && !sessionStopPending)
      worker.async { [weak self, weak session] in
        guard let session else { return }
        // Ask for a key frame once connected, as Android does.
        let result = session.requestIdr()
        if !result.isSuccess { self?.emit(["type": "videoRecoveryUnavailable"]) }
      }
      emit(["type": "connected"])
    case .loginPinRequest(let incorrect):
      emit(["type": "loginPinRequired", "incorrect": incorrect])
    case .rumble:
      emit(["type": "rumble"])
    case .quit(let reason, let reasonString):
      activeSession = nil
      activeDecoder = nil
      sessionConnected = false
      AccessController.shared.onRemotePlayConnectionChanged(false)
      OcrService.shared.sessionChanged(connected: false)
      emit(["type": "subtitleCleared"])
      let reasonText = Chiaki.quitReasonString(reason)
      NSLog("GameTranslateRemotePlay: Remote Play session ended: reason=%@, message=%@", reasonText, reasonString ?? "")
      emit(["type": "disconnected", "reason": reasonText, "message": reasonString ?? reasonText])
      worker.async { session.dispose() }
    }
  }

  /// iOS suspended the app (screen locked, or left without the PiP window): the PS5 connection is dead, but chiaki
  /// notices only much later, so Dart kept showing a running session and translation needed a manual restart. The
  /// session ends now as a dropped connection and Dart reconnects as after any drop (ps5_stream_screen.dart
  /// `disconnected`; the message also delays the attempt by 5 s). The old session is closed on the worker first.
  @discardableResult
  func dropSessionAfterSuspension() -> Bool {
    guard let current = activeSession, !sessionStopPending, !sessionStartPending else { return false }
    activeSession = nil
    activeDecoder = nil
    sessionConnected = false
    AccessController.shared.onRemotePlayConnectionChanged(false)
    OcrService.shared.sessionChanged(connected: false)
    emit(["type": "subtitleCleared"])
    NSLog("GameTranslateRemotePlay: session dropped after the app was suspended; Dart reconnects")
    emit(["type": "disconnected", "reason": "background",
          "message": "Arka plan dönüşü için Remote Play yeniden kuruluyor."])
    worker.async { _ = current.stopAndDispose() }
    return true
  }

  /// A Remote Play session is connected (main thread).
  var isSessionConnected: Bool { activeSession != nil && sessionConnected && !sessionStopPending }

  /// Stops and frees the session; `onStopped` gets an error message, or nil when stopped.
  private func stopSession(_ onStopped: ((String?) -> Void)? = nil) {
    if sessionStopPending { onStopped?(nil); return }
    sessionCancellationRequested = true
    if activeSession == nil && !sessionStartPending {
      // The console was switched off first: without this Dart's waiting reconnect starts a session again.
      emit(["type": "stopped", "userInitiated": true])
      onStopped?(nil)
      return
    }
    sessionStopPending = true
    let current = activeSession
    let decoder = activeDecoder
    let wasConnected = sessionConnected
    activeSession = nil
    activeDecoder = nil
    sessionConnected = false
    AccessController.shared.onRemotePlayConnectionChanged(false)
    OcrService.shared.sessionChanged(connected: false)
    emit(["type": "subtitleCleared"])
    worker.async { [weak self] in
      let result = current?.stopAndDispose() ?? CHIAKI_ERR_SUCCESS
      DispatchQueue.main.async {
        guard let self else { return }
        self.sessionStartPending = false
        self.sessionStopPending = false
        if result.isSuccess {
          self.emit(["type": "stopped", "userInitiated": true])
          onStopped?(nil)
        } else {
          let message = "Chiaki oturumu kapatılamadı: \(Chiaki.errorString(result))"
          self.activeSession = current
          self.activeDecoder = decoder
          self.sessionConnected = wasConnected
          AccessController.shared.onRemotePlayConnectionChanged(wasConnected)
          OcrService.shared.sessionChanged(connected: wasConnected)
          self.emit(["type": "error", "message": message])
          onStopped?(message)
        }
      }
    }
  }

  /// RemotePlayController.kt isValidIpv4: four 1-3 digit parts, each 0...255.
  static func isValidIpv4(_ value: String) -> Bool {
    let parts = value.split(separator: ".", omittingEmptySubsequences: false)
    guard parts.count == 4 else { return false }
    return parts.allSatisfy { part in
      !part.isEmpty && part.count <= 3 && part.allSatisfy(\.isASCII) && part.allSatisfy(\.isNumber)
        && (Int(part).map { (0...255).contains($0) } ?? false)
    }
  }
}
