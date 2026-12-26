import AVFoundation
import AudioToolbox
import Flutter
import Foundation
import Shared

/// Dublaj on iOS (docs/seslendirme/guvenli-paket.tr.md, "İstemci"): the game's encrypted voice pack, with the mode
/// the user chose when starting (shared DubbingMode). Each subtitle line is decided before it is shown (shared
/// DubbingDirector, called from RemotePlayController.emit): in "Dublaj" mode a line with a recording is hidden
/// (its event carries `voiceOnly`, which Dart, the TV and the PiP window honour) and spoken; a line without one is
/// shown, silent. Only pack recordings play: the device's own voices were removed. Android: RemotePlayController.kt
/// and VoicePackPlayer.kt, with the same queue: a new subtitle's recordings join it (at most DubbingPace.BACKLOG
/// wait, the oldest goes first), `subtitleCleared` keeps them, one waiting longer than DubbingPace.MAX_WAIT_MS is
/// dropped, `stopped` / `disconnected` stop everything. A recording longer than the English line plays faster,
/// pitch kept (shared DubbingPace; AVAudioUnitTimePitch), and its leading/trailing silence is cut.
///
/// Recordings are Ogg/Opus, decrypted in memory and never written to disk. AVAudioPlayer crashes on Ogg in
/// `prepareToPlay` and AVPlayer refuses it (9 Dec 2026), but Core Audio's file reader decodes it: it is given the
/// bytes through AudioFileOpenWithCallbacks (no file), decoded to PCM and played on an AVAudioPlayerNode.
///
/// On in every build since the update that released Dublaj (17 Dec 2026); its diagnostic log lines stay in debug and
/// TURKISH_VOICE test builds. Main thread only.
final class VoicePackPlayer {
  static let shared = VoicePackPlayer()

  static let available = true

  /// UserDefaults key of the mode (SettingsChannel: Dart's `dubbingMode`).
  static let modeDefaultsKey = "dubbing_mode"

  /// [shownAt]: when its subtitle appeared; [sourceChars]: its English source length (the time budget).
  private typealias Item = (clip: VoiceClip, shownAt: Int64, sourceChars: Int32)

  private let director = DubbingDirector(now: { KotlinLong(value: VoicePackPlayer.nowMs()) })
  private var opened: SecureVoiceStore.Opened?
  /// The pack Dart asked for; nil: none. Lines are shown and silent until it is open.
  private var wantedPackId: String?
  /// The mode Dart uses now (setVoicePack): the user's choice or the default for a pack on the phone.
  private var modeFromDart: DubbingMode?

  private var pending: [Item] = []
  /// The item being said; callbacks of an older one are ignored.
  private var playing: Int?
  private var counter = 0
  /// The recording playing: its length at 1.0 (ms), how much of it was played and since when at [rate].
  private var playingMs = 0.0
  private var playedMs = 0.0
  private var rateSince: Int64 = 0
  private var rate = 1.0

  /// Dublaj from the TV ("Dublaj sesi TV'den gelsin", TV app 1.0.10): each recording, decrypted here, goes to the
  /// TV (RemotePlayController.emit -> Dart -> the TV app) instead of playing on this device: `voiceClip` (id,
  /// data, rate), `voiceRate`, `voiceStop`. The queue and the speed stay here; the recording's length comes from
  /// the pack index. Nil: this device plays. Android: VoicePackPlayer.remote.
  private var remote: (([String: Any?]) -> Void)? {
    didSet { if (oldValue == nil) != (remote == nil) { stop() } }
  }
  private var remoteEnd: DispatchWorkItem?
  /// The TV reports when each line really starts and ends (TV app 1.0.11, voiceRemoteEvent): the next line goes when
  /// the TV is done and lateness is measured on its clock; the estimated end is then only a fallback.
  private var remoteEvents = false
  /// The TV plays raw sound (TV app 1.0.12): each line goes decoded and cut, so it starts at once there.
  private var remotePcm = false
  /// Raw sound for the TV: speech needs no more, and it halves what goes over the network.
  static let tvSampleRate = 24_000.0

  /// With the TV's reports: the next line, already sent while [playing] plays, so the TV opens it meanwhile and
  /// starts it the moment that one ends. Opening a recording takes the TV about 0.6 s; sent only after the last line
  /// ended, every line started that much late (13 Dec TV test). Android: VoicePackPlayer.ahead.
  private typealias Ahead = (item: Item, token: Int, lengthMs: Double, rate: Double)
  private var ahead: Ahead?
  /// The voice's loudness ("Dublaj ses seviyesi"), here and on the TV: 1 is the recording as it is, up to 2
  /// louder ([boost] raises the sound itself; a player's volume stops at 1).
  private var volume: Float = 1 {
    didSet { node.volume = min(1, volume) }
  }

  private let pace = DubbingPace(now: { KotlinLong(value: VoicePackPlayer.nowMs()) })

  private let engine = AVAudioEngine()
  private let node = AVAudioPlayerNode()
  private let timePitch = AVAudioUnitTimePitch()
  private var nodeFormat: AVAudioFormat?
  private var sessionReady = false

  private init() {
    engine.attach(node)
    engine.attach(timePitch)
  }

  static func nowMs() -> Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }

  // MARK: - Subtitle events (RemotePlayController.emit)

  /// Decides [event] before it is shown and starts its recordings: the event to show, with `voiceOnly` when its
  /// line is spoken in "Dublaj" mode.
  func decide(_ event: [String: Any?]) -> [String: Any?] {
    guard Self.available, let type = event["type"] as? String else { return event }
    director.setMode(value: currentMode())
    switch type {
    case "subtitleCleared":
      pace.cleared()
      director.cleared(region: (event["regionIndex"] as? NSNumber).map { KotlinInt(int: $0.int32Value) })
      // The Turkish lines can outlast the game's English subtitles: what plays and waits goes on.
    case "stopped", "disconnected":
      pace.cleared()
      pace.reset()
      director.reset()
      stop()
    case "subtitleCovers":
      // In the cover mode the translation is drawn over the English too: a hidden line's covers are hidden with it.
      if let index = (event["regionIndex"] as? NSNumber)?.intValue, director.voicesRegion(region: Int32(index)) {
        var shown = event
        shown[DubbingDirector.companion.VOICED_KEY] = true
        if director.hidesRegion(region: Int32(index)) { shown[DubbingDirector.companion.VOICE_ONLY_KEY] = true }
        return shown
      }
    case "subtitleText":
      guard director.active, let index = (event["regionIndex"] as? NSNumber)?.intValue else { return event }
      let memory = event["translationMemory"] as? [AnyHashable: Any]
      func number(_ key: String) -> Int32 { (memory?[key] as? NSNumber)?.int32Value ?? -1 }
      func share(_ key: String) -> Double { (memory?[key] as? NSNumber)?.doubleValue ?? -1 }
      let area = OcrService.shared.isDubbingArea(index, dubbing: director)
      let decision = director.decideLine(
        // "labelledText": the text with the names, when the user hides them (OcrSubtitleEvent.kt).
        region: Int32(index), dubbingArea: area,
        text: (event["labelledText"] as? String) ?? (event["text"] as? String),
        eventSpeaker: event["speaker"] as? String, entryId: memory?["id"] as? String,
        matchType: memory?["matchType"] as? String, memorySpeaker: memory?["speaker"] as? String,
        segmentIndex: number("segmentIndex"), segmentCount: number("segmentCount"),
        turns: memory?["turns"] as? String, segmentFrom: share("segmentFrom"), segmentTo: share("segmentTo"),
        segmentCuts: memory?["segmentCuts"] as? String)
      if area && !decision.voiced { logSilent("no recording", event) }
      #if DEBUG || TURKISH_VOICE
      if decision.voiced {
        NSLog("GameTranslateDubbing: DECIDED area=%d mode=%@ hidden=%@ text=\"%@\"", index + 1,
              director.mode.id, decision.hideSubtitle ? "yes" : "no",
              String(((event["text"] as? String) ?? "").prefix(80)))
      }
      #endif
      if !decision.clips.isEmpty {
        // Its time on screen teaches the game's speaking rate. A part of a row whose place is known (segmentFrom)
        // is measured by its own sentences; otherwise its source may be the whole row, and it is not measured.
        let parts = (memory?["segmentCount"] as? NSNumber)?.intValue ?? 1
        let ownSource = parts <= 1 || memory?["segmentFrom"] is NSNumber
        let chars = Self.sourceChars(event)
        pace.shown(sourceChars: ownSource ? chars : 0)
        let shownAt = Self.nowMs()
        // A part of a row starts at its natural speed: it already waits for its own sentence on screen, and the
        // next part hurries it if it is still talking ([catchUp]). Only a whole line is fitted to its English.
        enqueue(decision.clips.map { (clip: $0, shownAt: shownAt, sourceChars: $0.isPart ? 0 : chars) })
      }
      if decision.hideSubtitle || (decision.voiced && decision.wholeLine) {
        var shown = event
        if decision.hideSubtitle { shown[DubbingDirector.companion.VOICE_ONLY_KEY] = true }
        if decision.voiced && decision.wholeLine { shown[DubbingDirector.companion.VOICED_KEY] = true }
        return shown
      }
    default: break
    }
    return event
  }

  /// The saved mode; before Dart has saved one, the old "Türkçe seslendirme" switch (on: subtitles + dubbing),
  /// as Dart reads it (SubtitleSettings.fromMap). Without this the native side stayed silent while Dart showed
  /// the moved mode (10 Dec log).
  private func currentMode() -> DubbingMode {
    if let modeFromDart { return modeFromDart }
    let defaults = UserDefaults.standard
    if let id = defaults.string(forKey: Self.modeDefaultsKey) { return DubbingMode.companion.fromId(id: id) }
    return defaults.bool(forKey: "turkish_voice") ? DubbingMode.subtitleAndDub : DubbingMode.subtitle
  }

  /// The English source length of the event's memory match; 0 when there is none.
  private static func sourceChars(_ event: [String: Any?]) -> Int32 {
    let memory = event["translationMemory"] as? [AnyHashable: Any]
    let source = (memory?["source"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    return Int32(source.count)
  }

  /// Why a line stays silent: the event's memory match (id, matchType, score, speaker) and text.
  private func logSilent(_ reason: String, _ event: [String: Any?]) {
    #if DEBUG || TURKISH_VOICE
    let memory = event["translationMemory"] as? [AnyHashable: Any]
    func field(_ key: String) -> String { memory?[key].map { "\($0)" } ?? "-" }
    NSLog("GameTranslateDubbing: SILENT reason=%@ id=%@ matchType=%@ score=%@ speaker=%@ text=\"%@\"", reason,
          field("id"), field("matchType"), field("score"), field("speaker"),
          String(((event["text"] as? String) ?? "").prefix(200)))
    #endif
  }

  // MARK: - Dart (the ps5_registration channel)

  /// Handles the voice pack methods; false for any other method.
  func handle(_ call: FlutterMethodCall, _ result: @escaping FlutterResult) -> Bool {
    let arguments = call.arguments as? [String: Any]
    let packId = (arguments?["packId"] as? String).flatMap { SecureVoiceStore.isValidPackId($0) ? $0 : nil }
    switch call.method {
    case "voiceStorageDirectory":
      do { result(try SecureVoiceStore.root().path) } catch {
        result(FlutterError(code: "VOICE_STORAGE", message: "Dublaj klasörü açılamadı.", details: nil))
      }
    case "storeVoiceKey":
      guard let packId, let encoded = arguments?["key"] as? String, let key = Data(base64Encoded: encoded),
            key.count == 32 else {
        result(FlutterError(code: "VOICE_KEY_INVALID", message: "Dublaj anahtarı geçersiz.", details: nil))
        return true
      }
      do {
        try SecureVoiceStore.storeKey(key, packId: packId)
        result(true)
      } catch {
        result(FlutterError(code: "VOICE_KEY_STORE", message: "Dublaj anahtarı saklanamadı.", details: nil))
      }
    case "hasVoiceKey":
      result(packId.map { SecureVoiceStore.loadKey(packId: $0) != nil } ?? false)
    case "deleteVoiceKey":
      SecureVoiceStore.deleteKey(packId: packId)
      if packId == nil || packId == wantedPackId { usePack(nil) }
      result(true)
    case "setVoiceOutput":
      if let level = (arguments?["volume"] as? NSNumber)?.floatValue { volume = min(2, max(0, level)) }
      let onTv = arguments?["tv"] as? Bool == true
      remoteEvents = onTv && arguments?["tvEvents"] as? Bool == true
      remotePcm = remoteEvents && arguments?["tvPcm"] as? Bool == true
      setOutput(tv: onTv)
      result(nil)
    case "voiceRemoteEvent":
      if let event = arguments?["event"] as? String, let id = (arguments?["id"] as? NSNumber)?.intValue {
        remoteEvent(event, id: id)
      }
      result(nil)
    case "setVoicePack":
      // The mode Dart uses comes with the pack; it is saved only when the user chose it.
      if let id = arguments?["mode"] as? String {
        let mode = DubbingMode.companion.fromId(id: id)
        modeFromDart = mode
        if arguments?["save"] as? Bool == true {
          let defaults = UserDefaults.standard
          defaults.set(mode.id, forKey: Self.modeDefaultsKey)
          // Moved: the old voice switches are no longer read.
          defaults.removeObject(forKey: "turkish_voice")
          defaults.removeObject(forKey: "turkish_voice_unknown_female")
        }
      }
      setVoicePack(packId, result)
    default:
      return false
    }
    return true
  }

  private func setVoicePack(_ packId: String?, _ result: @escaping FlutterResult) {
    wantedPackId = packId
    guard Self.available, let packId else {
      usePack(nil)
      result(false)
      return
    }
    if opened?.packId == packId { result(true); return }
    DispatchQueue.global(qos: .utility).async {
      let pack = SecureVoiceStore.open(packId: packId)
      DispatchQueue.main.async { [weak self] in
        guard let self, self.wantedPackId == packId else { result(false); return }
        self.usePack(pack)
        #if DEBUG || TURKISH_VOICE
        NSLog("GameTranslateDubbing: voice pack %@ %@", packId,
              pack.map { "lines=\($0.pack.lineCount) entries=\($0.pack.entryCount)" } ?? "did not open")
        #endif
        result(pack != nil)
      }
    }
  }

  private func usePack(_ pack: SecureVoiceStore.Opened?) {
    if pack?.packId != opened?.packId { stop() }
    let game = pack?.pack.game
    if let game, game != opened?.pack.game { usePace(of: game) }
    opened = pack
    director.setPack(pack: pack?.pack)
  }

  /// The game's speaking rate learned in earlier sessions, kept as it learns more (shared DubbingPace).
  private func usePace(of game: String) {
    let key = "dubbing_chars_per_second_\(game)"
    let saved = UserDefaults.standard.object(forKey: key) as? Double
    pace.restore(rate: saved.map { KotlinDouble(double: $0) })
    pace.onLearned = { rate in UserDefaults.standard.set(rate.doubleValue, forKey: key) }
  }

  // MARK: - Queue

  private func enqueue(_ items: [Item]) {
    pending.append(contentsOf: items)
    let backlog = Int(DubbingPace.companion.BACKLOG)
    if pending.count > backlog {
      let dropped = pending.prefix(pending.count - backlog)
      pending.removeFirst(pending.count - backlog)
      dropped.forEach { logDropped("queue full", $0) }
    }
    if playing != nil { catchUp() }
    drain()
  }

  private func logDropped(_ reason: String, _ item: Item) {
    #if DEBUG || TURKISH_VOICE
    NSLog("GameTranslateDubbing: DROPPED reason=%@ pack=%@ speaker=%@ late=%lldms", reason, item.clip.key,
          item.clip.speaker ?? "-", Self.nowMs() - item.shownAt)
    #endif
  }

  /// The next line is waiting: the rest of the recording playing is hurried to end soon.
  private func catchUp() {
    let now = Self.nowMs()
    let played = playedMs + Double(now - rateSince) * rate
    let faster = pace.catchUpRate(remainingMs: playingMs - played, currentRate: rate)
    guard faster > rate + 0.01 else { return }
    playedMs = played
    rateSince = now
    rate = faster
    if let remote, let playing {
      remote(["type": "voiceRate", "id": playing, "rate": faster])
      scheduleRemoteEnd()
    } else {
      timePitch.rate = Float(faster)
    }
    #if DEBUG || TURKISH_VOICE
    NSLog("GameTranslateDubbing: CATCH UP rate=%.2f remaining=%.0fms", faster, playingMs - played)
    #endif
  }

  private func stop() {
    pending.removeAll()
    ahead = nil
    remoteEnd?.cancel()
    remoteEnd = nil
    if playing != nil, let remote { remote(["type": "voiceStop"]) }
    playing = nil
    if node.isPlaying { node.stop() }
  }

  private func finished(_ token: Int) {
    guard playing == token else { return }
    remoteEnd?.cancel()
    remoteEnd = nil
    playing = nil
    if ahead != nil {
      promoteAhead()
      return
    }
    drain()
  }

  /// The recording on the TV ends here when its length, at the rates sent, has passed (plus a margin).
  private func scheduleRemoteEnd() {
    remoteEnd?.cancel()
    guard let token = playing else { return }
    let played = playedMs + Double(Self.nowMs() - rateSince) * rate
    let left = max(0, (playingMs - played) / rate) + (remoteEvents ? Self.remoteFallbackMs : Self.remoteMarginMs)
    let end = DispatchWorkItem { [weak self] in self?.finished(token) }
    remoteEnd = end
    DispatchQueue.main.asyncAfter(deadline: .now() + left / 1000, execute: end)
  }

  private static let remoteMarginMs = 150.0
  /// With the TV's own reports: wait this long past the estimate before giving up on its "ended".
  private static let remoteFallbackMs = 2_500.0

  /// The TV: line [id] really "started" (its clock starts now) or "ended" (the next one may go).
  private func remoteEvent(_ event: String, id: Int) {
    guard remote != nil else { return }
    if event == "started", id == playing {
      playedMs = 0
      rateSince = Self.nowMs()
      scheduleRemoteEnd()
    } else if event == "started", id == ahead?.token {
      // The TV went on to the line sent ahead before its "ended" for the last one came.
      if let playing { finished(playing) }
    } else if event == "ended", id == playing {
      finished(id)
    } else if event == "ended", id == ahead?.token {
      // The TV dropped the line sent ahead (its queue was full): the next one may go.
      ahead = nil
      sendAhead()
    }
  }

  /// Dart: the voice plays on the TV ([tv]) or on this device.
  private func setOutput(tv: Bool) {
    remote = tv ? { event in RemotePlayController.shared.emit(event) } : nil
  }

  private func drain() {
    while playing == nil, !pending.isEmpty {
      let item = pending.removeFirst()
      if pace.stale(shownAtMs: item.shownAt) {
        logDropped("too late", item)
        continue
      }
      counter += 1
      let token = counter
      if play(item, token) {
        playing = token
        // More lines wait behind this one: it is hurried from the start.
        if !pending.isEmpty { catchUp() }
      }
    }
    sendAhead()
  }

  /// The next waiting line goes to the TV now, to be ready when the one playing ends ([ahead]).
  private func sendAhead() {
    guard let remote, remoteEvents, playing != nil, ahead == nil, let opened else { return }
    while !pending.isEmpty {
      let item = pending.removeFirst()
      if pace.stale(shownAtMs: item.shownAt) {
        logDropped("too late", item)
        continue
      }
      guard let sent = remoteClip(item.clip, from: opened) else { continue }
      counter += 1
      let token = counter
      let lengthMs = sent.lengthMs
      // Its lateness when it will really start: when the line playing ends.
      let played = playedMs + Double(Self.nowMs() - rateSince) * rate
      let untilStart = Int64(max(0, (playingMs - played) / rate))
      let startRate = pace.startRate(clipMs: lengthMs, sourceChars: item.sourceChars,
                                     shownAtMs: item.shownAt - untilStart)
      ahead = (item: item, token: token, lengthMs: lengthMs, rate: startRate)
      remote(sent.message.merging(["id": token, "rate": startRate]) { _, new in new })
      // A line waits behind the one playing: it is hurried a little, as on the phone.
      catchUp()
      return
    }
  }

  /// The line sent ahead now plays on the TV: its clock starts.
  private func promoteAhead() {
    guard let next = ahead else { return }
    ahead = nil
    playing = next.token
    rate = next.rate
    playingMs = next.lengthMs
    playedMs = 0
    rateSince = Self.nowMs()
    scheduleRemoteEnd()
    #if DEBUG || TURKISH_VOICE
    NSLog("GameTranslateDubbing: DUBBING target=tv ahead pack=%@ part=%.2f-%.2f speaker=%@ seconds=%.2f length=%.2f rate=%.2f budget=%.0fms late=%lldms cps=%.1f",
          next.item.clip.key, next.item.clip.from, next.item.clip.to, next.item.clip.speaker ?? "-",
          next.item.clip.seconds, next.lengthMs / 1000, next.rate,
          pace.budgetMs(sourceChars: next.item.sourceChars), Self.nowMs() - next.item.shownAt, pace.charsPerSecond)
    #endif
    sendAhead()
  }

  // MARK: - Recordings

  private func play(_ item: Item, _ token: Int) -> Bool {
    guard let opened else { return false }
    let clip = item.clip
    if let remote {
      guard let sent = remoteClip(clip, from: opened) else { return false }
      let now = Self.nowMs()
      playingMs = sent.lengthMs
      playedMs = 0
      rateSince = now
      rate = pace.startRate(clipMs: playingMs, sourceChars: item.sourceChars, shownAtMs: item.shownAt)
      remote(sent.message.merging(["id": token, "rate": rate]) { _, new in new })
      playing = token
      scheduleRemoteEnd()
      #if DEBUG || TURKISH_VOICE
      NSLog("GameTranslateDubbing: DUBBING target=tv pack=%@ part=%.2f-%.2f speaker=%@ seconds=%.2f length=%.2f rate=%.2f budget=%.0fms late=%lldms cps=%.1f",
            clip.key, clip.from, clip.to, clip.speaker ?? "-", clip.seconds, playingMs / 1000, rate,
            pace.budgetMs(sourceChars: item.sourceChars), now - item.shownAt, pace.charsPerSecond)
      #endif
      return true
    }
    let buffer: AVAudioPCMBuffer
    do {
      buffer = try Self.decode(try opened.recording(clip), seconds: clip.seconds)
    } catch {
      NSLog("GameTranslateDubbing: clip %@ could not be played: %@", clip.key, String(describing: error))
      return false
    }
    Self.trimSilence(buffer)
    Self.keepPart(buffer, of: clip)
    Self.boost(buffer, by: volume)
    guard buffer.frameLength > 0, prepareOutput(for: buffer.format) else { return false }
    let now = Self.nowMs()
    playingMs = Double(buffer.frameLength) / buffer.format.sampleRate * 1000
    playedMs = 0
    rateSince = now
    rate = pace.startRate(clipMs: playingMs, sourceChars: item.sourceChars, shownAtMs: item.shownAt)
    timePitch.rate = Float(rate)
    node.scheduleBuffer(buffer, at: nil, options: [], completionCallbackType: .dataPlayedBack) { [weak self] _ in
      DispatchQueue.main.async { self?.finished(token) }
    }
    if !node.isPlaying { node.play() }
    #if DEBUG || TURKISH_VOICE
    NSLog("GameTranslateDubbing: DUBBING pack=%@ part=%.2f-%.2f speaker=%@ seconds=%.2f trimmed=%.2f rate=%.2f budget=%.0fms late=%lldms cps=%.1f",
          clip.key, clip.from, clip.to, clip.speaker ?? "-", clip.seconds, playingMs / 1000, rate,
          pace.budgetMs(sourceChars: item.sourceChars), now - item.shownAt, pace.charsPerSecond)
    #endif
    return true
  }

  /// What goes to the TV for [clip], and how long it plays at 1x: raw, cut sound when the TV takes it
  /// ([remotePcm]), else the recording as it is (Ogg/Opus) with its length from the index.
  private func remoteClip(_ clip: VoiceClip, from opened: SecureVoiceStore.Opened)
    -> (message: [String: Any], lengthMs: Double)? {
    let bytes: Data
    do { bytes = try opened.recording(clip) } catch {
      NSLog("GameTranslateDubbing: clip %@ could not be read: %@", clip.key, String(describing: error))
      return nil
    }
    var message: [String: Any] = ["type": "voiceClip", "volume": Double(min(1, volume))]
    if remotePcm, let buffer = try? Self.decode(bytes, seconds: clip.seconds) {
      Self.trimSilence(buffer)
      Self.keepPart(buffer, of: clip)
      Self.boost(buffer, by: volume)
      let pcm = Self.pcm16(buffer, sampleRate: Self.tvSampleRate)
      if !pcm.isEmpty {
        message["data"] = FlutterStandardTypedData(bytes: pcm)
        message["format"] = "pcm16"
        message["sampleRate"] = Int(Self.tvSampleRate)
        message["channels"] = 1
        return (message, Double(pcm.count / 2) / Self.tvSampleRate * 1000)
      }
    }
    // An older TV plays the recording as it is: a row shown in parts is said whole on its first part.
    if clip.isPart && clip.from > 0 { return nil }
    message["data"] = FlutterStandardTypedData(bytes: bytes)
    return (message, clip.seconds > 0 ? clip.seconds * 1000 : 2_000)
  }

  /// Louder than the recording ([gain] above 1, "Dublaj ses seviyesi" over 100 %): every sample is raised, and
  /// what would pass full scale is rounded off softly instead of clipped hard (Android: VoicePcm.boost).
  static func boost(_ buffer: AVAudioPCMBuffer, by gain: Float) {
    guard gain > 1.001, let channels = buffer.floatChannelData else { return }
    let count = Int(buffer.frameLength)
    for channel in 0..<Int(buffer.format.channelCount) {
      let samples = channels[channel]
      for index in 0..<count { samples[index] = softLimit(samples[index] * gain) }
    }
  }

  /// Linear up to 0.8 of full scale, then bending to 1 (tanh): loud peaks are not cut flat.
  static func softLimit(_ value: Float) -> Float {
    let size = abs(value)
    guard size > 0.8 else { return value }
    let bent = 0.8 + 0.2 * tanh((size - 0.8) / 0.2)
    return value < 0 ? -bent : bent
  }

  /// Only [clip]'s stretch of [buffer] when it is a part of a row shown on its own ([VoiceClip.from]..[to]),
  /// cut at the pauses between its sentences (shared VoiceCut), its edges' silence trimmed again.
  static func keepPart(_ buffer: AVAudioPCMBuffer, of clip: VoiceClip) {
    guard clip.isPart, let channels = buffer.floatChannelData else { return }
    let count = Int(buffer.frameLength), channelCount = Int(buffer.format.channelCount)
    let window = max(1, Int(buffer.format.sampleRate) * Int(VoiceCut.shared.WINDOW_MS) / 1000)
    let windows = (count + window - 1) / window
    guard windows > 0 else { return }
    let levels = KotlinFloatArray(size: Int32(windows))
    for index in 0..<windows {
      var peak: Float = 0
      for frame in (index * window)..<min(count, (index + 1) * window) {
        for channel in 0..<channelCount { peak = max(peak, abs(channels[channel][frame])) }
      }
      levels.set(index: Int32(index), value: peak)
    }
    let range = VoiceCut.shared.frames(levels: levels, frames: Int32(count), from: clip.from, to: clip.to,
                                        cuts: clip.cuts)
    let start = (range.first as? KotlinInt)?.intValue ?? 0
    let end = (range.second as? KotlinInt)?.intValue ?? count
    guard end > start, start > 0 || end < count else { return }
    for channel in 0..<channelCount where start > 0 {
      memmove(channels[channel], channels[channel] + start, (end - start) * MemoryLayout<Float>.size)
    }
    buffer.frameLength = AVAudioFrameCount(end - start)
    trimSilence(buffer)
  }

  /// [buffer] as mono 16-bit little-endian samples at [sampleRate] (linear interpolation).
  static func pcm16(_ buffer: AVAudioPCMBuffer, sampleRate: Double) -> Data {
    guard let channels = buffer.floatChannelData, buffer.frameLength > 0 else { return Data() }
    let count = Int(buffer.frameLength), channelCount = Int(buffer.format.channelCount)
    func mono(_ frame: Int) -> Float {
      var sum: Float = 0
      for channel in 0..<channelCount { sum += channels[channel][frame] }
      return sum / Float(channelCount)
    }
    let step = buffer.format.sampleRate / sampleRate
    let outCount = Int(Double(count) / step)
    var out = [Int16](repeating: 0, count: outCount)
    for index in 0..<outCount {
      let position = Double(index) * step
      let left = min(count - 1, Int(position)), right = min(count - 1, left + 1)
      let fraction = Float(position - Double(left))
      let value = mono(left) * (1 - fraction) + mono(right) * fraction
      out[index] = Int16(max(-1, min(1, value)) * Float(Int16.max)).littleEndian
    }
    return out.withUnsafeBufferPointer { Data(buffer: $0) }
  }

  enum DecodeError: Error { case open(OSStatus), read(OSStatus), format }

  /// The bytes Core Audio's reader gets through its callbacks.
  private final class MemoryAudio {
    let data: Data
    init(_ data: Data) { self.data = data }
  }

  /// Decodes an Ogg/Opus file held in memory to PCM (float, non-interleaved), without writing it anywhere.
  static func decode(_ data: Data, seconds: Double) throws -> AVAudioPCMBuffer {
    let source = MemoryAudio(data)
    let client = Unmanaged.passUnretained(source).toOpaque()
    let read: AudioFile_ReadProc = { client, position, count, buffer, actual in
      let source = Unmanaged<MemoryAudio>.fromOpaque(client).takeUnretainedValue()
      let size = Int64(source.data.count)
      guard position >= 0, position < size else {
        actual.pointee = 0
        return noErr
      }
      let length = Int(min(Int64(count), size - position))
      source.data.withUnsafeBytes { raw in
        buffer.copyMemory(from: raw.baseAddress!.advanced(by: Int(position)), byteCount: length)
      }
      actual.pointee = UInt32(length)
      return noErr
    }
    let getSize: AudioFile_GetSizeProc = { client in
      Int64(Unmanaged<MemoryAudio>.fromOpaque(client).takeUnretainedValue().data.count)
    }
    var fileID: AudioFileID?
    var status = AudioFileOpenWithCallbacks(client, read, nil, getSize, nil, 0, &fileID)
    guard status == noErr, let fileID else { throw DecodeError.open(status) }
    defer { AudioFileClose(fileID) }
    var reader: ExtAudioFileRef?
    status = ExtAudioFileWrapAudioFileID(fileID, false, &reader)
    guard status == noErr, let reader else { throw DecodeError.open(status) }
    defer { ExtAudioFileDispose(reader) }

    var fileFormat = AudioStreamBasicDescription()
    var size = UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
    status = ExtAudioFileGetProperty(reader, kExtAudioFileProperty_FileDataFormat, &size, &fileFormat)
    guard status == noErr else { throw DecodeError.read(status) }
    let sampleRate = fileFormat.mSampleRate > 0 ? fileFormat.mSampleRate : 48_000
    let channels = max(1, fileFormat.mChannelsPerFrame)
    guard let format = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: sampleRate,
                                     channels: AVAudioChannelCount(channels), interleaved: false) else {
      throw DecodeError.format
    }
    var clientFormat = format.streamDescription.pointee
    status = ExtAudioFileSetProperty(reader, kExtAudioFileProperty_ClientDataFormat,
                                     UInt32(MemoryLayout<AudioStreamBasicDescription>.size), &clientFormat)
    guard status == noErr else { throw DecodeError.read(status) }

    var fileFrames: Int64 = 0
    size = UInt32(MemoryLayout<Int64>.size)
    _ = ExtAudioFileGetProperty(reader, kExtAudioFileProperty_FileLengthFrames, &size, &fileFrames)
    let capacity = AVAudioFrameCount(max(fileFrames, Int64((seconds + 1) * sampleRate), 4_096))
    guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: capacity),
          let channelData = buffer.floatChannelData else { throw DecodeError.format }
    let list = AudioBufferList.allocate(maximumBuffers: Int(channels))
    defer { free(list.unsafeMutablePointer) }
    var filled: AVAudioFrameCount = 0
    while filled < capacity {
      var frames = UInt32(min(4_096, capacity - filled))
      for channel in 0..<Int(channels) {
        list[channel] = AudioBuffer(mNumberChannels: 1, mDataByteSize: frames * UInt32(MemoryLayout<Float>.size),
                                    mData: UnsafeMutableRawPointer(channelData[channel] + Int(filled)))
      }
      status = ExtAudioFileRead(reader, &frames, list.unsafeMutablePointer)
      guard status == noErr else { throw DecodeError.read(status) }
      if frames == 0 { break }
      filled += frames
    }
    withExtendedLifetime(source) {}
    buffer.frameLength = filled
    return buffer
  }

  /// Cuts the silence TTS leaves before and after the voice (often 0.2–0.5 s), keeping [silencePad] of it:
  /// time the recording no longer needs to be sped up for.
  private static let silenceLevel: Float = 0.01  // about -40 dB
  private static let silencePad = 0.06

  private static func trimSilence(_ buffer: AVAudioPCMBuffer) {
    guard let channels = buffer.floatChannelData else { return }
    let count = Int(buffer.frameLength), channelCount = Int(buffer.format.channelCount)
    func loud(_ frame: Int) -> Bool {
      (0..<channelCount).contains { abs(channels[$0][frame]) > silenceLevel }
    }
    guard let first = (0..<count).first(where: loud), let last = (0..<count).last(where: loud) else { return }
    let pad = Int(silencePad * buffer.format.sampleRate)
    let start = max(0, first - pad), end = min(count, last + 1 + pad)
    guard start > 0 || end < count else { return }
    for channel in 0..<channelCount where start > 0 {
      memmove(channels[channel], channels[channel] + start, (end - start) * MemoryLayout<Float>.size)
    }
    buffer.frameLength = AVAudioFrameCount(end - start)
  }

  /// The session and the engine, (re)started when needed (a route change or an interruption stops the engine).
  private func prepareOutput(for format: AVAudioFormat) -> Bool {
    prepareSession()
    if nodeFormat != format {
      if engine.isRunning { engine.stop() }
      engine.disconnectNodeOutput(node)
      engine.disconnectNodeOutput(timePitch)
      engine.connect(node, to: timePitch, format: format)
      engine.connect(timePitch, to: engine.mainMixerNode, format: format)
      nodeFormat = format
    }
    if !engine.isRunning {
      do {
        try engine.start()
      } catch {
        NSLog("GameTranslateDubbing: audio engine could not start: %@", error.localizedDescription)
        return false
      }
    }
    return true
  }

  /// `.playback` with `.mixWithOthers`, as BackgroundPiP sets it: music on the phone keeps playing and the silent
  /// switch does not mute the voices. A session the PiP window already set is reused as it is, and it is never
  /// deactivated here, so the PiP window's audio setup does not change.
  private func prepareSession() {
    let session = AVAudioSession.sharedInstance()
    do {
      if session.category != .playback {
        try session.setCategory(.playback, mode: .spokenAudio, options: [.mixWithOthers])
      }
      if !sessionReady {
        try session.setActive(true)
        sessionReady = true
      }
    } catch {
      NSLog("GameTranslateDubbing: audio session: %@", error.localizedDescription)
    }
  }
}
