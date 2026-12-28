import Flutter
import UIKit

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  private var settingsChannel: SettingsChannel?

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    TrialNotifications.shared.start()
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    let messenger = engineBridge.pluginRegistry.registrar(forPlugin: "GameTranslateChannels")!.messenger()
    settingsChannel = SettingsChannel(messenger: messenger)
    AccessController.shared.configure(messenger: messenger)
    RemotePlayController.shared.configure(messenger: messenger)
    VoiceSamplePlayer.shared.configure(messenger: messenger)
    engineBridge.pluginRegistry.registrar(forPlugin: "GameTranslateVideo")!
      .register(ChiakiVideoViewFactory(), withId: ChiakiVideoViewFactory.viewType)
    BackgroundPiP.shared.configure(messenger: messenger)
    engineBridge.pluginRegistry.registrar(forPlugin: "GameTranslatePiP")!
      .register(PipPreviewViewFactory(), withId: PipPreviewViewFactory.viewType)
    // Posted with scenes too, unlike the app delegate callback.
    NotificationCenter.default.addObserver(
      forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main
    ) { _ in AccessController.shared.onResume() }
  }
}
