import FirebaseAuth
import FirebaseCore
import FirebaseFirestore
import Flutter
import Foundation
import RevenueCat
import UserNotifications

/// Monotonic milliseconds that keep counting while the phone sleeps
/// (Android: SystemClock.elapsedRealtime).
func elapsedMs() -> Int64 { Int64(clock_gettime_nsec_np(CLOCK_MONOTONIC) / 1_000_000) }

/// In-memory access derived from RevenueCat (SubscriptionAccess.kt).
struct SubscriptionAccess {
  var state = "inactive"
  var expiresAtMs: Int64?
  var deadlineElapsedMs: Int64 = 0
  var willRenew = false

  /// The live RevenueCat project uses the first ID; the second is kept for old configurations.
  static let entitlementIds = ["console_game_translator_premium", "premium"]

  func isActive(_ now: Int64) -> Bool {
    ["trial", "premium", "lifetime"].contains(state) && now < deadlineElapsedMs
  }

  static func from(_ info: CustomerInfo, wallNowMs: Int64, elapsedNowMs: Int64,
                   previous: SubscriptionAccess) -> SubscriptionAccess {
    let active = entitlementIds.compactMap { info.entitlements.active[$0] }
    let entitlement = active.first
    return fromEntitlement(
      active: entitlement != nil,
      verificationFailed: info.entitlements.verification == .failed ||
        active.contains { $0.verification == .failed },
      trial: entitlement?.periodType == .trial,
      expiresAtMs: entitlement?.expirationDate.map { Int64($0.timeIntervalSince1970 * 1000) },
      willRenew: entitlement?.willRenew == true,
      serverNowMs: Int64(info.requestDate.timeIntervalSince1970 * 1000),
      wallNowMs: wallNowMs, elapsedNowMs: elapsedNowMs, previous: previous)
  }

  static func fromEntitlement(active: Bool, verificationFailed: Bool, trial: Bool, expiresAtMs: Int64?,
                              willRenew: Bool, serverNowMs: Int64, wallNowMs: Int64, elapsedNowMs: Int64,
                              previous: SubscriptionAccess) -> SubscriptionAccess {
    if verificationFailed { return SubscriptionAccess(state: "verification_required") }
    if !active { return SubscriptionAccess() }
    guard let expiresAtMs else {
      return trial ? SubscriptionAccess(state: "verification_required")
        : SubscriptionAccess(state: "lifetime", deadlineElapsedMs: Int64.max)
    }
    let remaining = max(expiresAtMs - max(serverNowMs, wallNowMs), 0)
    var deadline = elapsedNowMs + remaining
    // Re-reading the same cached purchase cannot extend it after a clock change.
    if previous.expiresAtMs == expiresAtMs && previous.deadlineElapsedMs > 0 {
      deadline = min(deadline, previous.deadlineElapsedMs)
    }
    if deadline <= elapsedNowMs { return SubscriptionAccess(state: "expired", expiresAtMs: expiresAtMs) }
    return SubscriptionAccess(state: trial ? "trial" : "premium", expiresAtMs: expiresAtMs,
                              deadlineElapsedMs: deadline, willRenew: willRenew)
  }
}

/// One free trial per PSN account, phone and (when known) PS5 (TrialClaims.kt). Only SHA-256 digests leave the
/// device; Firestore rules make every digest create-only, so a fresh account on the same PSN account, phone or PS5
/// cannot start another trial. PSN and PS5 digests are computed exactly as on Android, so they hold across platforms.
struct TrialClaims {
  var psn: String?
  var device: String?
  var console: String?

  static let none = TrialClaims()
  private static let domain = "cgt-trial-claim-v1"
  private static let deviceIdAccount = "trial_device_id"

  var all: [String] {
    var seen = Set<String>()
    return [psn, device, console].compactMap { $0 }.filter { seen.insert($0).inserted }
  }
  /// Rules require the PSN claim; Remote Play cannot connect without that account.
  var canStart: Bool { psn != nil }

  static func digest(_ kind: String, _ value: Data) -> String {
    var data = Data("\(domain)|\(kind)|".utf8)
    data.append(value)
    return Sha256.hex(data)
  }

  static func collect() -> TrialClaims {
    let psn = RegisteredConsoleStore.loadAccountId().map { digest("psn", $0) }
    let console = RegisteredConsoleStore.load()?.serverMac
      .flatMap { mac in mac.count == 6 && mac.contains(where: { $0 != 0 }) ? digest("ps5", mac) : nil }
    return TrialClaims(psn: psn, device: deviceId().map { digest("ios", Data($0.utf8)) }, console: console)
  }

  /// iOS has no ANDROID_ID: a random ID kept in the Keychain, which survives reinstalling the app.
  private static func deviceId() -> String? {
    if let saved = SecureStore.read(deviceIdAccount), !saved.isEmpty { return saved }
    let created = UUID().uuidString.lowercased()
    return SecureStore.write(deviceIdAccount, created) ? created : nil
  }
}

/// One immutable end time per Google or Apple account (FirestoreTrialStore.kt).
/// Google accounts keep their existing document IDs; Apple accounts use "apple:<sub>".
final class FirestoreTrialStore {
  struct Result {
    let uid: String
    let expiresAtMs: Int64?
    let serverNowMs: Int64
    let requestStartedElapsedMs: Int64
    let durationMinutes: Int?
    var usedElsewhere = false
  }

  enum Failure: LocalizedError {
    case message(String)
    var errorDescription: String? { if case .message(let text) = self { return text }; return nil }
  }

  static let maxMinutes = 1440
  private let claims: () -> TrialClaims
  init(claims: @escaping () -> TrialClaims) { self.claims = claims }

  private var db: Firestore { Firestore.firestore() }
  private var configuration: DocumentReference { db.collection("appConfig").document("freeTrial") }
  private func claim(_ id: String) -> DocumentReference { db.collection("trialClaims").document(id) }

  /// FreeTrialPolicy.minutes: a whole number between 1 and 1440, as the rules enforce.
  static func minutes(_ value: Any?) throws -> Int {
    guard let number = value as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID(),
          !CFNumberIsFloatType(number), (1...Int64(maxMinutes)).contains(number.int64Value) else {
      throw Failure.message("Deneme süresi sunucuda geçerli bir tam sayı olarak ayarlanmalı.")
    }
    return number.intValue
  }

  /// The trial document ID for the provider this session signed in with.
  static func subject(user: User, provider: String?) -> String? {
    func uid(_ id: String) -> String? {
      user.providerData.first { $0.providerID == id }?.uid.nilIfEmpty
    }
    switch provider {
    case "google.com": return uid("google.com")
    case "apple.com": return uid("apple.com").map { "apple:\($0)" }
    default: return nil
    }
  }

  func loadConfiguration(_ done: @escaping (Int?) -> Void) {
    configuration.getDocument(source: .server) { snapshot, _ in
      done(try? Self.minutes(snapshot?.get("durationMinutes")))
    }
  }

  /// A free claim reads as missing; one owned by another account is unreadable.
  /// Answers true/false, or nil when the check itself failed.
  private func claimedByAnotherAccount(_ ids: [String], _ done: @escaping (Bool?) -> Void) {
    if ids.isEmpty { return done(false) }
    let group = DispatchGroup()
    var taken = false
    var failed = false
    for id in ids {
      group.enter()
      claim(id).getDocument(source: .server) { _, error in
        if let error = error as NSError? {
          if error.domain == FirestoreErrorDomain && error.code == FirestoreErrorCode.permissionDenied.rawValue {
            taken = true
          } else {
            failed = true
          }
        }
        group.leave()
      }
    }
    group.notify(queue: .main) { done(failed ? nil : taken) }
  }

  func load(start: Bool, success: @escaping (Result) -> Void, failure: @escaping (Error) -> Void) {
    guard let user = Auth.auth().currentUser else {
      return failure(Failure.message("Deneme için Google veya Apple hesabınla giriş yap."))
    }
    let owned = claims()
    let before = elapsedMs()
    // The signed token's issue time gives server UTC without a clock document
    // or dependence on the phone's clock.
    user.getIDTokenResult(forcingRefresh: true) { [self] token, error in
      guard let token else { return failure(error ?? Failure.message("Hesap zamanı doğrulanamadı.")) }
      guard let subject = Self.subject(user: user, provider: token.signInProvider) else {
        return failure(Failure.message("Deneme için Google veya Apple hesabınla giriş yap."))
      }
      let issuedAtMs = Int64(token.issuedAtDate.timeIntervalSince1970) * 1000
      guard issuedAtMs > 0 else { return failure(Failure.message("Hesap zamanı doğrulanamadı.")) }
      // iat is rounded down to seconds. Round up for checking and anchor
      // before network I/O so access cannot exceed its deadline.
      func result(_ expiresAtMs: Int64?, _ minutes: Int?, usedElsewhere: Bool = false) -> Result {
        Result(uid: user.uid, expiresAtMs: expiresAtMs, serverNowMs: issuedAtMs + 1000,
               requestStartedElapsedMs: before, durationMinutes: minutes, usedElsewhere: usedElsewhere)
      }
      let ref = db.collection("translationTrials").document(subject)
      db.runTransaction({ [self] transaction, errorPointer -> Any? in
        do {
          let snapshot = try transaction.getDocument(ref)
          if snapshot.exists {
            guard let end = (snapshot.get("expiresAt") as? Timestamp)?.dateValue() else {
              throw Failure.message("Deneme kaydı geçersiz.")
            }
            return [Int64(end.timeIntervalSince1970 * 1000)]
          }
          guard start else { return [Int64]() }
          guard owned.canStart, let psn = owned.psn else {
            throw Failure.message("Deneme için PSN hesabı bağlantısı gerekiyor.")
          }
          // Read inside this transaction too: a changed offer never creates a
          // deadline from an old cached campaign duration.
          let minutes = try Self.minutes(try transaction.getDocument(configuration).get("durationMinutes"))
          let end = issuedAtMs + Int64(minutes) * 60_000
          var trial: [String: Any] = [
            "expiresAt": Timestamp(date: Date(timeIntervalSince1970: Double(end) / 1000)),
            "psnClaim": psn,
          ]
          if let device = owned.device { trial["deviceClaim"] = device }
          if let console = owned.console { trial["consoleClaim"] = console }
          transaction.setData(trial, forDocument: ref)
          // Create-only in rules: a claim held by another account fails the whole commit.
          for id in owned.all { transaction.setData(["subject": subject], forDocument: claim(id)) }
          return [end, Int64(minutes)]
        } catch {
          errorPointer?.pointee = error as NSError
          return nil
        }
      }, completion: { [self] value, error in
        if let values = value as? [Int64], let end = values.first {
          return success(result(end, values.count > 1 ? Int(values[1]) : nil))
        }
        if let error {
          if !start || owned.all.isEmpty { return failure(error) }
          return claimedByAnotherAccount(owned.all) { taken in
            taken == true ? success(result(nil, nil, usedElsewhere: true)) : failure(error)
          }
        }
        // Unused on this account: show "already used" before the user connects
        // if this PSN account, phone or PS5 already had a trial.
        claimedByAnotherAccount(owned.all) { taken in
          success(taken == true ? result(nil, nil, usedElsewhere: true) : result(nil, nil))
        }
      })
    }
  }
}

/// One claim when requested Remote Play connects (RemotePlayTrialGate.kt).
final class RemotePlayTrialGate {
  private enum Phase { case idle, connected, claiming }
  private var phase = Phase.idle
  var hasPendingConnection: Bool { phase != .idle }
  func connected() { if phase == .idle { phase = .connected } }
  func takeClaim(translationRequested: Bool, unusedTrialVerified: Bool, storeBusy: Bool) -> Bool {
    guard phase == .connected, translationRequested, unusedTrialVerified, !storeBusy else { return false }
    phase = .claiming
    return true
  }
  func reset() { phase = .idle }
}

/// "Your free trial is ending": due once per trial, in its last ten minutes (TrialEndingNotice.kt).
final class TrialEndingNotice {
  private var noticedExpiresAtMs: Int64?

  func take(expiresAtMs: Int64?, remainingMs: Int64) -> Int? {
    let minute: Int64 = 60_000
    guard let expiresAtMs, expiresAtMs != noticedExpiresAtMs,
          remainingMs >= minute, remainingMs <= 10 * minute else { return nil }
    noticedExpiresAtMs = expiresAtMs
    return Int((remainingMs + minute - 1) / minute)
  }
}

/// The free trial is ending or has ended; a tap opens the plans (TrialNotifications.kt).
final class TrialNotifications: NSObject, UNUserNotificationCenterDelegate {
  static let shared = TrialNotifications()
  private static let identifier = "free_trial"
  private var center: UNUserNotificationCenter { .current() }

  /// Before the app finished launching, so a tap that starts the app arrives too.
  func start() { center.delegate = self }

  /// iOS asks the user once.
  func askPermission() {
    center.requestAuthorization(options: [.alert, .sound]) { _, _ in }
  }

  func showEnding(minutes: Int) {
    show("Ücretsiz denemen bitiyor",
         NativeText.text("{0} dakika kaldı. Paketlere bakmak için dokun.")
           .replacingOccurrences(of: "{0}", with: String(minutes)))
  }

  func showEnded() {
    show("Ücretsiz denemen sona erdi", NativeText.text("Çeviriye devam etmek için dokun ve bir paket seç."))
  }

  func cancel() { center.removeDeliveredNotifications(withIdentifiers: [Self.identifier]) }

  private func show(_ title: String, _ text: String) {
    let content = UNMutableNotificationContent()
    content.title = NativeText.text(title)
    content.body = text
    content.sound = .default
    center.add(UNNotificationRequest(identifier: Self.identifier, content: content, trigger: nil))
  }

  func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                              withCompletionHandler completionHandler:
                                @escaping (UNNotificationPresentationOptions) -> Void) {
    completionHandler([.banner, .list, .sound])
  }

  func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                              withCompletionHandler completionHandler: @escaping () -> Void) {
    if response.notification.request.identifier == Self.identifier,
       response.actionIdentifier == UNNotificationDefaultActionIdentifier {
      DispatchQueue.main.async { AccessController.shared.requestPlans() }
    }
    completionHandler()
  }
}

/// iOS side of `com.abrebostudio.consolegametranslator/access`
/// (TranslationAccessController.kt). Runs on the main thread.
final class AccessController {
  static let shared = AccessController()
  private init() {}

  private var access = SubscriptionAccess()
  private(set) var armed = false
  private var inFlight = false
  private var trialStartInFlight = false
  private var generation = 0
  private var accessOwnerUid: String?
  private var accessSource = "store"
  private lazy var trials = FirestoreTrialStore { TrialClaims.collect() }
  /// This PSN account, phone or PS5 already had a free trial on another account.
  private var trialUsedElsewhere = false
  private var freeTrialMinutes: Int?
  private let connectionTrial = RemotePlayTrialGate()
  private var remotePlayConnected = false
  var onChanged: (() -> Void)?
  var onStatusChanged: (() -> Void)?
  var onDenied: (() -> Void)?
  /// The free trial ends in this many minutes; once per trial.
  var onTrialEnding: ((Int) -> Void)?
  /// The free trial's time ran out while translation was running (instead of `onDenied`).
  var onTrialEnded: (() -> Void)?
  private let endingNotice = TrialEndingNotice()
  private var channel: FlutterMethodChannel?
  /// The trial notification was tapped; Dart takes it once (it may still be starting).
  private var plansRequested = false

  private func uid() -> String? { FirebaseApp.app() == nil ? nil : Auth.auth().currentUser?.uid }
  private func eligible() -> Bool {
    access.isActive(elapsedMs()) && (accessSource != "free_trial" || accessOwnerUid == uid())
  }
  var hasAccess: Bool { armed && eligible() }
  private func unusedTrialVerified() -> Bool {
    access.state == "available" && accessSource == "free_trial" &&
      accessOwnerUid != nil && accessOwnerUid == uid() && freeTrialMinutes != nil
  }

  private func configured() -> Bool {
    let key = AppConfig.revenueCatPublicKey
    return key.hasPrefix("appl_") && !key.localizedCaseInsensitiveContains("REPLACE")
  }

  private func status() -> [String: Any] {
    let expired = ["trial", "premium", "lifetime"].contains(access.state) && !eligible()
    return [
      "state": expired ? "expired" : access.state,
      "expiresAtMs": access.expiresAtMs as Any,
      "source": accessSource,
      "freeTrialMinutes": freeTrialMinutes as Any,
      "trialRemainingMs": accessSource == "free_trial" ? max(access.deadlineElapsedMs - elapsedMs(), 0) : 0,
      "willRenew": access.willRenew,
      "translationAllowed": hasAccess,
      "trialUsedElsewhere": trialUsedElsewhere && accessSource == "free_trial",
    ]
  }

  func configure(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(name: "com.abrebostudio.consolegametranslator/access",
                                       binaryMessenger: messenger)
    self.channel = channel
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self else { return result(FlutterMethodNotImplemented) }
      switch call.method {
      case "configuration":
        result([
          "configured": configured(),
          // google_sign_in reads CLIENT_ID from GoogleService-Info.plist on iOS.
          "googleWebClientId": NSNull(),
          "revenueCatKey": AppConfig.revenueCatPublicKey,
          "premiumEntitlementIds": SubscriptionAccess.entitlementIds,
          "privacyUrl": AppConfig.privacyUrl,
          "termsUrl": AppConfig.termsUrl,
        ])
      case "status": result(status())
      case "takePlansRequest":
        result(plansRequested)
        plansRequested = false
      case "prepare":
        let force = (call.arguments as? [String: Any])?["force"] as? Bool == true
        refresh(force: force, result: result)
      case "clear":
        generation += 1
        disarm()
        access = SubscriptionAccess()
        accessOwnerUid = nil
        accessSource = "store"
        trialUsedElsewhere = false
        onChanged?()
        onStatusChanged?()
        result(true)
      default: result(FlutterMethodNotImplemented)
      }
    }
  }

  // MARK: - Translation arming (used from stage 2, when Remote Play connects)

  /// Opens the plans in the app (trial notification).
  func requestPlans() {
    plansRequested = true
    channel?.invokeMethod("plansRequested", arguments: nil)
  }

  func arm() throws {
    guard configured() && (eligible() || unusedTrialVerified()) else {
      throw FirestoreTrialStore.Failure.message("Çeviri için aktif deneme veya Premium gerekiyor.")
    }
    armed = true
    if accessSource == "free_trial" { TrialNotifications.shared.askPermission() }
    TrialNotifications.shared.cancel()
    onChanged?()
    if remotePlayConnected {
      connectionTrial.connected()
      completeConnectionTrial()
    }
  }

  func disarm() {
    armed = false
    connectionTrial.reset()
    onChanged?()
    onStatusChanged?()
  }

  func onRemotePlayConnectionChanged(_ connected: Bool) {
    remotePlayConnected = connected
    guard connected else { connectionTrial.reset(); return }
    connectionTrial.connected()
    completeConnectionTrial()
  }

  private func completeConnectionTrial() {
    guard connectionTrial.hasPendingConnection, remotePlayConnected, armed else { return }
    if hasAccess {
      connectionTrial.reset()
    } else if connectionTrial.takeClaim(translationRequested: armed, unusedTrialVerified: unusedTrialVerified(),
                                        storeBusy: inFlight) {
      loadTrial(start: true, result: nil)
    }
  }

  func onResume() {
    if armed && accessSource == "store" && configured() && Purchases.isConfigured && !inFlight {
      refresh(force: false, result: nil)
    }
  }

  /// Local expiry check only. Fetch again when the known store period ends.
  func tick() {
    if hasAccess && accessSource == "free_trial",
       let minutes = endingNotice.take(expiresAtMs: access.expiresAtMs,
                                       remainingMs: access.deadlineElapsedMs - elapsedMs()) {
      onTrialEnding?(minutes)
    }
    if !armed || hasAccess || unusedTrialVerified() || inFlight { return }
    onChanged?()
    if accessSource == "free_trial" {
      let ranOut = access.state == "trial" && accessOwnerUid == uid()
      access = SubscriptionAccess(state: "expired", expiresAtMs: access.expiresAtMs)
      disarm()
      if ranOut { onTrialEnded?() } else { onDenied?() }
    } else {
      refresh(force: true, result: nil)
    }
  }

  // MARK: - Store and trial reads

  private func fail(_ result: FlutterResult?, _ code: String, _ message: String) {
    result?(FlutterError(code: code, message: message, details: nil))
  }

  private func refresh(force: Bool, result: FlutterResult?) {
    if inFlight {
      // Stopping/restarting while the connection's one-time claim completes must
      // not send a verified unused account back to the subscription screen.
      if trialStartInFlight && unusedTrialVerified() { result?(status()) }
      else { fail(result, "ACCESS_BUSY", "Satın alma kontrolü devam ediyor.") }
      return
    }
    guard configured(), Purchases.isConfigured else {
      return fail(result, "ACCESS_UNCONFIGURED", "Satın alma hizmeti henüz kullanıma hazır değil.")
    }
    inFlight = true
    let version = generation
    Purchases.shared.getCustomerInfo(fetchPolicy: force ? .fetchCurrent : .cachedOrFetched) { [weak self] info, _ in
      DispatchQueue.main.async {
        guard let self else { return }
        self.inFlight = false
        if version != self.generation { return self.fail(result, "ACCESS_CHANGED", "Hesap değişti.") }
        guard let info else {
          if self.armed && !self.hasAccess {
            self.access = SubscriptionAccess(state: "verification_required")
            self.disarm()
            self.onDenied?()
          }
          return self.fail(result, "ACCESS_FAILED", "Satın alma durumu alınamadı. İnternete bağlanıp tekrar dene.")
        }
        let now = elapsedMs()
        let paid = SubscriptionAccess.from(
          info, wallNowMs: Int64(Date().timeIntervalSince1970 * 1000), elapsedNowMs: now,
          previous: self.accessSource == "store" ? self.access : SubscriptionAccess())
        if !paid.isActive(now) && paid.state != "verification_required" {
          if self.accessSource == "free_trial" && self.accessOwnerUid == self.uid() && self.access.state != "available" {
            result?(self.status())
            self.onStatusChanged?()
            self.completeConnectionTrial()
          } else {
            self.refreshFreeTrialOffer(version: version, result: result)
          }
          return
        }
        self.access = paid
        self.accessOwnerUid = nil
        self.accessSource = "store"
        self.onChanged?()
        self.onStatusChanged?()
        if self.armed && !self.access.isActive(now) {
          self.disarm()
          self.onDenied?()
        }
        result?(self.status())
        self.completeConnectionTrial()
      }
    }
  }

  private func refreshFreeTrialOffer(version: Int, result: FlutterResult?) {
    inFlight = true
    trials.loadConfiguration { [weak self] minutes in
      DispatchQueue.main.async {
        guard let self else { return }
        self.inFlight = false
        if version != self.generation { return self.fail(result, "ACCESS_CHANGED", "Hesap değişti.") }
        // A failed setting fetch disables new offers. Existing trial deadlines
        // and paid access never depend on this configuration read.
        self.freeTrialMinutes = minutes
        if self.uid() != nil {
          self.loadTrial(start: false, result: result)
        } else {
          self.access = SubscriptionAccess(state: "signed_out")
          self.onChanged?()
          self.onStatusChanged?()
          result?(self.status())
        }
      }
    }
  }

  private func loadTrial(start: Bool, result: FlutterResult?) {
    if inFlight { return fail(result, "ACCESS_BUSY", "Erişim kontrolü devam ediyor.") }
    let version = generation
    let expectedUid = uid()
    inFlight = true
    trialStartInFlight = start
    trials.load(start: start, success: { [weak self] trial in
      DispatchQueue.main.async {
        guard let self else { return }
        self.inFlight = false
        self.trialStartInFlight = false
        guard self.generation == version, self.uid() == expectedUid, self.uid() == trial.uid else {
          return self.fail(result, "ACCESS_CHANGED", "Hesap değişti.")
        }
        self.trialUsedElsewhere = trial.usedElsewhere
        if trial.usedElsewhere {
          self.access = SubscriptionAccess(state: "expired")
          self.accessOwnerUid = trial.uid
          self.accessSource = "free_trial"
          if self.armed { self.disarm(); self.onDenied?() }
          self.onChanged?()
          self.onStatusChanged?()
          return result?(self.status()) ?? ()
        }
        let previous = self.accessSource == "free_trial" && self.accessOwnerUid == trial.uid
          ? self.access : SubscriptionAccess()
        self.access = trial.expiresAtMs.map {
          SubscriptionAccess.fromEntitlement(
            active: true, verificationFailed: false, trial: true, expiresAtMs: $0, willRenew: false,
            serverNowMs: trial.serverNowMs, wallNowMs: trial.serverNowMs,
            elapsedNowMs: trial.requestStartedElapsedMs, previous: previous)
        } ?? SubscriptionAccess(state: "available")
        self.accessOwnerUid = trial.uid
        self.accessSource = "free_trial"
        if let minutes = trial.durationMinutes { self.freeTrialMinutes = minutes }
        self.onChanged?()
        self.onStatusChanged?()
        result?(self.status())
        self.completeConnectionTrial()
      }
    }, failure: { [weak self] _ in
      DispatchQueue.main.async {
        guard let self else { return }
        self.inFlight = false
        self.trialStartInFlight = false
        self.fail(result, "TRIAL_FAILED",
                  "Deneme durumu alınamadı. Hesap girişini ve internet bağlantını kontrol et.")
        if self.generation == version && self.uid() == expectedUid && self.connectionTrial.hasPendingConnection {
          self.access = SubscriptionAccess(state: "verification_required")
          self.disarm()
          self.onDenied?()
        }
      }
    })
  }
}

private extension String {
  var nilIfEmpty: String? { isEmpty ? nil : self }
}
