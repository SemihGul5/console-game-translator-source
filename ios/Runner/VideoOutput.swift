import AVFoundation
import CoreMedia
import Flutter
import Foundation
import UIKit
import VideoToolbox

/// Splits an Annex B (start-code) H.264 stream into NAL units.
enum AnnexB {
  static func nalUnits(in buffer: UnsafeBufferPointer<UInt8>) -> [ArraySlice<UInt8>] {
    let bytes = Array(buffer)
    var starts: [Int] = []
    var i = 0
    while i + 3 <= bytes.count {
      if bytes[i] == 0, bytes[i + 1] == 0, bytes[i + 2] == 1 {
        starts.append(i + 3)
        i += 3
      } else {
        i += 1
      }
    }
    var units: [ArraySlice<UInt8>] = []
    for (n, start) in starts.enumerated() {
      var end = n + 1 < starts.count ? starts[n + 1] - 3 : bytes.count
      // The leading zero of a 4-byte start code does not belong to the previous unit.
      if n + 1 < starts.count, end > start, bytes[end - 1] == 0 { end -= 1 }
      if end > start { units.append(bytes[start..<end]) }
    }
    return units
  }
}

/// Decodes the PS5's H.264 frames with VideoToolbox, the counterpart of video-decoder.c's MediaCodec decoder.
/// Every frame is decoded (later frames depend on earlier ones). Based on CouchSubs H264FrameDecoder.swift
/// (commit 8e57aa8, docs/couchsubs-alinanlar.md). Called on chiaki's video thread.
final class H264Decoder {
  private var sps: [UInt8]?
  private var pps: [UInt8]?
  private var format: CMVideoFormatDescription?
  private var session: VTDecompressionSession?
  private var loggedFailure = false
  private var rebuilds = 0
  private let lock = NSLock()
  private var latest: CVPixelBuffer?
  private var latestAt: CFTimeInterval = 0
  /// Receives each decoded frame (on chiaki's video thread).
  var onFrame: ((CVPixelBuffer) -> Void)?

  deinit {
    if let session { Self.close(session) }
  }

  /// The last decoded frame, kept for OCR (stage 3), as Android's BackgroundVideoFrameReader keeps its latest.
  var latestFrame: CVPixelBuffer? {
    lock.lock(); defer { lock.unlock() }
    return latest
  }

  /// The last decoded frame and when it was decoded (`CACurrentMediaTime`), for the PiP window's
  /// "no new frame" text (TranslationForegroundService.kt frame watchdog).
  var latestFrameWithTime: (frame: CVPixelBuffer, at: CFTimeInterval)? {
    lock.lock(); defer { lock.unlock() }
    return latest.map { ($0, latestAt) }
  }

  /// Rebuild the session and retry the frame once: invalid after sleep, or the decoder service crashed or was
  /// closed under memory pressure (otherwise every later frame goes to a dead session).
  private static func rebuildsSession(after status: OSStatus) -> Bool {
    status == kVTInvalidSessionErr || status == kVTVideoDecoderMalfunctionErr || status == kVTVideoDecoderNotAvailableNowErr
  }

  private static func close(_ session: VTDecompressionSession) {
    VTDecompressionSessionWaitForAsynchronousFrames(session)
    VTDecompressionSessionInvalidate(session)
  }

  /// Returns false when the frame could not be decoded, so chiaki recovers the stream (as when MediaCodec
  /// has no input buffer on Android).
  func decode(_ annexB: UnsafeBufferPointer<UInt8>) -> Bool {
    var slices: [ArraySlice<UInt8>] = []
    var newSPS: [UInt8]?
    var newPPS: [UInt8]?
    for nal in AnnexB.nalUnits(in: annexB) {
      switch nal.first.map({ $0 & 0x1F }) {
      case 7: newSPS = Array(nal)
      case 8: newPPS = Array(nal)
      case 1, 5: slices.append(nal)
      default: break
      }
    }
    if let newSPS, let newPPS, newSPS != sps || newPPS != pps {
      sps = newSPS
      pps = newPPS
      makeSession()
    }
    // Frames before the first parameter sets are dropped, as Android drops early data before its decoder is ready.
    guard session != nil, format != nil else { return true }
    guard !slices.isEmpty else { return true }

    // VideoToolbox expects 4-byte length prefixes instead of start codes.
    var avcc = Data()
    for slice in slices {
      var length = UInt32(slice.count).bigEndian
      avcc.append(Data(bytes: &length, count: 4))
      avcc.append(contentsOf: slice)
    }
    var (status, output) = decodeFrame(avcc)
    if Self.rebuildsSession(after: status) {
      rebuilds += 1
      if status != kVTInvalidSessionErr, rebuilds <= 3 {
        NSLog("GameTranslateRemotePlay: video decoder session rebuilt (OSStatus %d, %d)", status, rebuilds)
      }
      makeSession()
      (status, output) = decodeFrame(avcc)
    }
    guard status == noErr, let output else {
      noteFailure("frame could not be decoded (OSStatus \(status))")
      return false
    }
    lock.lock()
    latest = output
    latestAt = CACurrentMediaTime()
    lock.unlock()
    onFrame?(output)
    return true
  }

  private func decodeFrame(_ avcc: Data) -> (OSStatus, CVPixelBuffer?) {
    guard let session, let format, let sample = makeSampleBuffer(avcc, format: format) else {
      return (kVTInvalidSessionErr, nil)
    }
    var output: CVPixelBuffer?
    // No flags: synchronous decoding, the handler runs before this returns.
    let status = VTDecompressionSessionDecodeFrame(session, sampleBuffer: sample, flags: [], infoFlagsOut: nil) {
      status, _, imageBuffer, _, _ in
      if status == noErr { output = imageBuffer }
    }
    return (status, output)
  }

  private func makeSession() {
    if let session { Self.close(session) }
    session = nil
    format = nil
    guard let sps, let pps else { return }
    var description: CMVideoFormatDescription?
    let status: OSStatus = sps.withUnsafeBufferPointer { spsBytes in
      pps.withUnsafeBufferPointer { ppsBytes in
        let pointers = [spsBytes.baseAddress!, ppsBytes.baseAddress!]
        let sizes = [sps.count, pps.count]
        return CMVideoFormatDescriptionCreateFromH264ParameterSets(
          allocator: nil, parameterSetCount: 2, parameterSetPointers: pointers, parameterSetSizes: sizes,
          nalUnitHeaderLength: 4, formatDescriptionOut: &description)
      }
    }
    guard status == noErr, let description else { return noteFailure("bad parameter sets (OSStatus \(status))") }
    // BGRA: displayed directly and readable by the OCR in stage 3.
    let attributes: [CFString: Any] = [kCVPixelBufferPixelFormatTypeKey: kCVPixelFormatType_32BGRA,
                                       kCVPixelBufferIOSurfacePropertiesKey: [:] as CFDictionary]
    var newSession: VTDecompressionSession?
    let created = VTDecompressionSessionCreate(
      allocator: nil, formatDescription: description, decoderSpecification: nil,
      imageBufferAttributes: attributes as CFDictionary, outputCallback: nil, decompressionSessionOut: &newSession)
    guard created == noErr else { return noteFailure("decoder could not be created (OSStatus \(created))") }
    format = description
    session = newSession
  }

  private func noteFailure(_ text: String) {
    guard !loggedFailure else { return }
    loggedFailure = true
    NSLog("GameTranslateRemotePlay: video decoder: %@", text)
  }

  private func makeSampleBuffer(_ data: Data, format: CMVideoFormatDescription) -> CMSampleBuffer? {
    var block: CMBlockBuffer?
    guard CMBlockBufferCreateWithMemoryBlock(
      allocator: nil, memoryBlock: nil, blockLength: data.count, blockAllocator: nil, customBlockSource: nil,
      offsetToData: 0, dataLength: data.count, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block) == noErr,
      let block else { return nil }
    let copied = data.withUnsafeBytes {
      CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block, offsetIntoDestination: 0,
                                    dataLength: data.count)
    }
    guard copied == noErr else { return nil }
    var sample: CMSampleBuffer?
    var size = data.count
    guard CMSampleBufferCreateReady(
      allocator: nil, dataBuffer: block, formatDescription: format, sampleCount: 1, sampleTimingEntryCount: 0,
      sampleTimingArray: nil, sampleSizeEntryCount: 1, sampleSizeArray: &size, sampleBufferOut: &sample) == noErr else {
      return nil
    }
    return sample
  }
}

/// The Remote Play picture on screen (ChiakiVideoPlatformView.kt). Removing it never stops decoding or OCR.
final class ChiakiVideoView: UIView {
  override class var layerClass: AnyClass { AVSampleBufferDisplayLayer.self }
  private var displayLayer: AVSampleBufferDisplayLayer { layer as! AVSampleBufferDisplayLayer }
  private var pending = false
  private let pendingLock = NSLock()

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .black
    displayLayer.videoGravity = .resizeAspect
  }

  required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

  /// Shows a decoded frame. Called on chiaki's video thread; a frame still waiting for the main thread is
  /// replaced rather than queued, so the picture never falls behind the stream.
  func show(_ pixelBuffer: CVPixelBuffer) {
    pendingLock.lock()
    let busy = pending
    pending = true
    pendingLock.unlock()
    guard !busy else { return }
    DispatchQueue.main.async { [weak self] in
      guard let self else { return }
      self.pendingLock.lock()
      self.pending = false
      self.pendingLock.unlock()
      self.enqueue(pixelBuffer)
    }
  }

  private func enqueue(_ pixelBuffer: CVPixelBuffer) {
    var format: CMVideoFormatDescription?
    guard CMVideoFormatDescriptionCreateForImageBuffer(
      allocator: nil, imageBuffer: pixelBuffer, formatDescriptionOut: &format) == noErr, let format else { return }
    var timing = CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: .zero, decodeTimeStamp: .invalid)
    var sample: CMSampleBuffer?
    guard CMSampleBufferCreateReadyWithImageBuffer(
      allocator: nil, imageBuffer: pixelBuffer, formatDescription: format, sampleTiming: &timing,
      sampleBufferOut: &sample) == noErr, let sample else { return }
    if let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: true),
       CFArrayGetCount(attachments) > 0 {
      let dictionary = unsafeBitCast(CFArrayGetValueAtIndex(attachments, 0), to: CFMutableDictionary.self)
      CFDictionarySetValue(dictionary, Unmanaged.passUnretained(kCMSampleAttachmentKey_DisplayImmediately).toOpaque(),
                           Unmanaged.passUnretained(kCFBooleanTrue).toOpaque())
    }
    if displayLayer.status == .failed { displayLayer.flush() }
    displayLayer.enqueue(sample)
  }
}

/// Registers the platform view used by ps5_stream_screen.dart (`chiaki_video`).
final class ChiakiVideoViewFactory: NSObject, FlutterPlatformViewFactory {
  static let viewType = "com.abrebostudio.consolegametranslator/chiaki_video"

  func create(withFrame frame: CGRect, viewIdentifier viewId: Int64, arguments args: Any?) -> FlutterPlatformView {
    let view = ChiakiVideoPlatformView(frame: frame)
    RemotePlayController.shared.attachVideoView(view.videoView)
    return view
  }

  func createArgsCodec() -> FlutterMessageCodec & NSObjectProtocol { FlutterStandardMessageCodec.sharedInstance() }
}

final class ChiakiVideoPlatformView: NSObject, FlutterPlatformView {
  let videoView: ChiakiVideoView
  init(frame: CGRect) { videoView = ChiakiVideoView(frame: frame) }
  func view() -> UIView { videoView }
}
