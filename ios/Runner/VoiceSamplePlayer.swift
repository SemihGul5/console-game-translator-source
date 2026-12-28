import AVFoundation
import Flutter
import Foundation

/// "Örnek dinle" in the Dublaj tab: plays one short, unencrypted scene (AAC, which AVAudioPlayer plays; the packs'
/// Ogg it does not) from the samples folder. Apart from VoicePackPlayer, which speaks the encrypted packs while a game
/// is translated. Android: VoiceSamplePlayer.kt. Main thread only.
final class VoiceSamplePlayer: NSObject, AVAudioPlayerDelegate {
  static let shared = VoiceSamplePlayer()

  private var channel: FlutterMethodChannel?
  private var player: AVAudioPlayer?

  func configure(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(name: "com.abrebostudio.consolegametranslator/voice_samples",
                                       binaryMessenger: messenger)
    channel.setMethodCallHandler { [weak self] call, result in
      switch call.method {
      case "play":
        result(self?.play((call.arguments as? [String: Any])?["path"] as? String) ?? false)
      case "stop":
        self?.release()
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
    self.channel = channel
  }

  private func play(_ path: String?) -> Bool {
    release()
    guard let path, let root = try? SecureVoiceStore.root() else { return false }
    let folder = root.appendingPathComponent("samples").resolvingSymlinksInPath().standardizedFileURL
    let file = URL(fileURLWithPath: path).resolvingSymlinksInPath().standardizedFileURL
    guard file.deletingLastPathComponent().path == folder.path else { return false }
    do {
      // Heard with the ringer off too, like the dubbing; the category it uses is left as it is.
      let session = AVAudioSession.sharedInstance()
      if session.category != .playback {
        try session.setCategory(.playback, mode: .spokenAudio, options: [.mixWithOthers])
      }
      try session.setActive(true)
      let player = try AVAudioPlayer(contentsOf: file)
      player.delegate = self
      self.player = player
      if player.play() { return true }
    } catch {
      NSLog("GameTranslateDubbing: sample: %@", error.localizedDescription)
    }
    release()
    return false
  }

  private func release() {
    player?.delegate = nil
    player?.stop()
    player = nil
  }

  private func finish(_ ended: AVAudioPlayer) {
    guard ended === player else { return }
    release()
    channel?.invokeMethod("finished", arguments: nil)
  }

  func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) { finish(player) }

  func audioPlayerDecodeErrorDidOccur(_ player: AVAudioPlayer, error: Error?) { finish(player) }
}
