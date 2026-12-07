import CChiaki
import Foundation
import os

// Swift counterpart of android/app/src/main/cpp/chiaki-jni.c and com.metallic.chiaki.lib.Chiaki.kt, limited to what
// RemotePlayController uses: session lifecycle, IDR requests, session events and registration. Discovery (UDP
// broadcast) waits for Apple's multicast entitlement; the PS5 address is typed in until then.

private let remotePlayLog = Logger(subsystem: "com.abrebostudio.consolegametranslator", category: "GameTranslateRemotePlay")

/// A ChiakiLog with a stable address, forwarding lines to the unified log (Android: logcat via log.c).
final class ChiakiLogger {
  let pointer: UnsafeMutablePointer<ChiakiLog>

  init(levelMask: UInt32) {
    pointer = .allocate(capacity: 1)
    chiaki_log_init(pointer, levelMask, { level, message, _ in
      guard let message else { return }
      let text = String(cString: message)
      if level == CHIAKI_LOG_ERROR {
        remotePlayLog.error("[chiaki] \(text, privacy: .public)")
      } else {
        remotePlayLog.info("[chiaki] \(text, privacy: .public)")
      }
    }, nil)
  }

  deinit { pointer.deallocate() }
}

enum Chiaki {
  /// JNI_OnLoad: library log without verbose lines, then chiaki_lib_init once.
  /// CHIAKI_LOG_ALL is a computed C macro, which Swift does not import.
  static let logAll: UInt32 = (1 << 5) - 1
  static let libraryLog = ChiakiLogger(levelMask: logAll & ~UInt32(CHIAKI_LOG_VERBOSE.rawValue))
  private static let initResult: ChiakiErrorCode = {
    let result = chiaki_lib_init()
    remotePlayLog.info("Chiaki Library Init Result: \(errorString(result), privacy: .public)")
    return result
  }()

  static func initialize() -> ChiakiErrorCode { initResult }
  static func errorString(_ code: ChiakiErrorCode) -> String { String(cString: chiaki_error_string(code)) }
  static func quitReasonString(_ reason: ChiakiQuitReason) -> String {
    String(cString: chiaki_quit_reason_string(reason))
  }
  static func quitReasonIsError(_ reason: ChiakiQuitReason) -> Bool { chiaki_quit_reason_is_error(reason) }
}

struct ChiakiError: Error, CustomStringConvertible {
  let code: ChiakiErrorCode
  var description: String { Chiaki.errorString(code) }
}

extension ChiakiErrorCode {
  var isSuccess: Bool { self == CHIAKI_ERR_SUCCESS }
}

struct ChiakiVideoProfile {
  var width: UInt32
  var height: UInt32
  var maxFps: UInt32
  var bitrate: UInt32
  var codec: ChiakiCodec

  static func preset(_ resolution: ChiakiVideoResolutionPreset, _ fps: ChiakiVideoFPSPreset,
                     codec: ChiakiCodec) -> ChiakiVideoProfile {
    var profile = ChiakiConnectVideoProfile()
    chiaki_connect_video_profile_preset(&profile, resolution, fps)
    return ChiakiVideoProfile(width: profile.width, height: profile.height, maxFps: profile.max_fps,
                              bitrate: profile.bitrate, codec: codec)
  }
}

struct ChiakiConnectionInfo {
  var ps5: Bool
  var host: String
  var registKey: Data // CHIAKI_SESSION_AUTH_SIZE bytes
  var morning: Data // 0x10 bytes
  var videoProfile: ChiakiVideoProfile
}

enum ChiakiSessionEvent {
  case connected
  case loginPinRequest(pinIncorrect: Bool)
  case quit(reason: ChiakiQuitReason, reasonString: String?)
  case rumble(left: UInt8, right: UInt8)
}

/// Copies `data` into a fixed C array (a Swift tuple), which must be exactly as large.
private func copy<T>(_ data: Data, into tuple: inout T) -> Bool {
  withUnsafeMutableBytes(of: &tuple) { destination in
    guard data.count == destination.count else { return false }
    data.copyBytes(to: destination.bindMemory(to: UInt8.self))
    return true
  }
}

private func bytes<T>(of tuple: T) -> Data { withUnsafeBytes(of: tuple) { Data($0) } }

/// NUL-terminated C string in a fixed array; non-ASCII bytes become "?" as in chiaki-jni.c's strdup_jni.
private func ascii<T>(of tuple: T) -> String {
  let raw = bytes(of: tuple)
  let end = raw.firstIndex(of: 0) ?? raw.endIndex
  return String(decoding: raw[..<end].map { $0 & 0x80 != 0 ? UInt8(ascii: "?") : $0 }, as: UTF8.self)
}

/// One Remote Play session (Chiaki.kt `Session`). Callbacks run on chiaki's threads.
final class ChiakiStreamSession {
  private let session: UnsafeMutablePointer<ChiakiSession>
  // Session INFO logs include transient session identifiers and control packets: errors only (chiaki-jni.c).
  private let log = ChiakiLogger(levelMask: UInt32(CHIAKI_LOG_ERROR.rawValue))
  private var initialized = false
  private var started = false

  var onEvent: ((ChiakiSessionEvent) -> Void)?
  /// One encoded frame (H.264 Annex B). Return false to signal that decoding failed.
  var onVideoSample: ((UnsafeBufferPointer<UInt8>, _ framesLost: Int32, _ frameRecovered: Bool) -> Bool)?

  init(_ info: ChiakiConnectionInfo) throws {
    let lib = Chiaki.initialize()
    guard lib.isSuccess else { throw ChiakiError(code: lib) }
    var connect = ChiakiConnectInfo()
    connect.ps5 = info.ps5
    // GameTranslate uses Remote Play only as a video source for OCR: no PS5 audio on the phone.
    connect.audio_video_disabled = CHIAKI_AUDIO_DISABLED
    guard copy(info.registKey, into: &connect.regist_key) else {
      remotePlayLog.error("Regist Key has invalid length")
      throw ChiakiError(code: CHIAKI_ERR_INVALID_DATA)
    }
    guard copy(info.morning, into: &connect.morning) else {
      remotePlayLog.error("Morning has invalid length")
      throw ChiakiError(code: CHIAKI_ERR_INVALID_DATA)
    }
    connect.video_profile.width = info.videoProfile.width
    connect.video_profile.height = info.videoProfile.height
    connect.video_profile.max_fps = info.videoProfile.maxFps
    connect.video_profile.bitrate = info.videoProfile.bitrate
    connect.video_profile.codec = info.videoProfile.codec
    connect.video_profile_auto_downgrade = true

    session = .allocate(capacity: 1)
    session.initialize(to: ChiakiSession())
    // chiaki_session_init copies the host string.
    let result = info.host.withCString { host -> ChiakiErrorCode in
      connect.host = host
      return chiaki_session_init(session, &connect, log.pointer)
    }
    guard result.isSuccess else {
      remotePlayLog.error("ChiakiSession failed to init: \(Chiaki.errorString(result), privacy: .public)")
      session.deallocate()
      throw ChiakiError(code: result)
    }
    initialized = true
    // The session never outlives this object: dispose() joins chiaki's threads before deinit frees it.
    let user = Unmanaged.passUnretained(self).toOpaque()
    chiaki_session_set_event_cb(session, { event, user in
      guard let event, let user else { return }
      let owner = Unmanaged<ChiakiStreamSession>.fromOpaque(user).takeUnretainedValue()
      switch event.pointee.type {
      case CHIAKI_EVENT_CONNECTED:
        owner.onEvent?(.connected)
      case CHIAKI_EVENT_LOGIN_PIN_REQUEST:
        owner.onEvent?(.loginPinRequest(pinIncorrect: event.pointee.login_pin_request.pin_incorrect))
      case CHIAKI_EVENT_QUIT:
        let text = event.pointee.quit.reason_str.map { String(cString: $0) }
        owner.onEvent?(.quit(reason: event.pointee.quit.reason, reasonString: text))
      case CHIAKI_EVENT_RUMBLE:
        owner.onEvent?(.rumble(left: event.pointee.rumble.left, right: event.pointee.rumble.right))
      default:
        break
      }
    }, user)
    chiaki_session_set_video_sample_cb(session, { buffer, size, framesLost, frameRecovered, user in
      guard let buffer, let user else { return false }
      let owner = Unmanaged<ChiakiStreamSession>.fromOpaque(user).takeUnretainedValue()
      return owner.onVideoSample?(UnsafeBufferPointer(start: buffer, count: size), framesLost, frameRecovered) ?? true
    }, user)
  }

  deinit { dispose() }

  func start() -> ChiakiErrorCode {
    remotePlayLog.info("Start Session")
    let result = chiaki_session_start(session)
    started = result.isSuccess
    return result
  }

  func stop() -> ChiakiErrorCode {
    remotePlayLog.info("Stop Session")
    return chiaki_session_stop(session)
  }

  func requestIdr() -> ChiakiErrorCode { chiaki_session_request_idr(session) }

  /// Stops, waits for chiaki's threads and frees the session (Chiaki.kt `stopAndDispose`).
  @discardableResult
  func stopAndDispose() -> ChiakiErrorCode {
    guard initialized else { return CHIAKI_ERR_SUCCESS }
    let stopResult = started ? stop() : CHIAKI_ERR_SUCCESS
    if started {
      let join = chiaki_session_join(session)
      guard join.isSuccess else { return join }
      started = false
    }
    free()
    return stopResult
  }

  /// Frees the session after a quit (Chiaki.kt `dispose`). Must not run on chiaki's own threads.
  func dispose() {
    guard initialized else { return }
    if started {
      guard chiaki_session_join(session).isSuccess else { return }
      started = false
    }
    free()
  }

  private func free() {
    remotePlayLog.info("Shutting down Session")
    chiaki_session_fini(session)
    session.deallocate()
    initialized = false
  }
}

struct RegisteredPS5 {
  let target: ChiakiTarget
  let apSsid: String
  let apBssid: String
  let apKey: String
  let apName: String
  let serverMac: Data
  let serverNickname: String
  let rpRegistKey: Data
  let rpKeyType: UInt32
  let rpKey: Data
}

enum RegistrationEvent {
  case canceled
  case failed
  case success(RegisteredPS5)
}

/// PS5 registration with the PIN shown on the console (Chiaki.kt `Regist`). The callback runs on chiaki's thread.
final class ChiakiRegistration {
  private let regist: UnsafeMutablePointer<ChiakiRegist>
  private let log: ChiakiLogger
  private var active = true
  private let callback: (RegistrationEvent) -> Void

  init(target: ChiakiTarget, host: String, broadcast: Bool, psnAccountId: Data?, pin: UInt32,
       logMask: UInt32 = 0, callback: @escaping (RegistrationEvent) -> Void) throws {
    let lib = Chiaki.initialize()
    guard lib.isSuccess else { throw ChiakiError(code: lib) }
    self.callback = callback
    log = ChiakiLogger(levelMask: logMask)
    regist = .allocate(capacity: 1)
    regist.initialize(to: ChiakiRegist())
    var info = ChiakiRegistInfo()
    info.target = target
    info.broadcast = broadcast
    if let psnAccountId { _ = copy(psnAccountId, into: &info.psn_account_id) }
    info.pin = pin
    let user = Unmanaged.passUnretained(self).toOpaque()
    // chiaki_regist_start copies the host string.
    let result = host.withCString { hostPointer -> ChiakiErrorCode in
      info.host = hostPointer
      return chiaki_regist_start(regist, log.pointer, &info, { event, user in
        guard let event, let user else { return }
        let owner = Unmanaged<ChiakiRegistration>.fromOpaque(user).takeUnretainedValue()
        switch event.pointee.type {
        case CHIAKI_REGIST_EVENT_TYPE_FINISHED_CANCELED:
          owner.callback(.canceled)
        case CHIAKI_REGIST_EVENT_TYPE_FINISHED_SUCCESS:
          guard let host = event.pointee.registered_host?.pointee else { return owner.callback(.failed) }
          owner.callback(.success(RegisteredPS5(
            target: host.target, apSsid: ascii(of: host.ap_ssid), apBssid: ascii(of: host.ap_bssid),
            apKey: ascii(of: host.ap_key), apName: ascii(of: host.ap_name), serverMac: bytes(of: host.server_mac),
            serverNickname: ascii(of: host.server_nickname), rpRegistKey: bytes(of: host.rp_regist_key),
            rpKeyType: host.rp_key_type, rpKey: bytes(of: host.rp_key))))
        default:
          owner.callback(.failed)
        }
      }, user)
    }
    guard result.isSuccess else {
      regist.deallocate()
      active = false
      throw ChiakiError(code: result)
    }
  }

  deinit { dispose() }

  func stop() {
    guard active else { return }
    chiaki_regist_stop(regist)
  }

  /// Waits for the registration thread and frees it. Must not run on that thread.
  func dispose() {
    guard active else { return }
    chiaki_regist_fini(regist)
    regist.deallocate()
    active = false
  }
}
