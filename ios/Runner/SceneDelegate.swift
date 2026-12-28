import Flutter
import UIKit

class SceneDelegate: FlutterSceneDelegate {
  private var activationObserver: NSObjectProtocol?
  private var iconRequestInFlight = false

  override init() {
    super.init()
    activationObserver = NotificationCenter.default.addObserver(
      forName: UIScene.didActivateNotification, object: nil, queue: .main
    ) { [weak self] _ in
      self?.scheduleLocalizedIcon()
    }
  }

  deinit {
    if let activationObserver {
      NotificationCenter.default.removeObserver(activationObserver)
    }
  }

  /// Android picks the launcher icon of the language from `mipmap-<lang>`; iOS cannot
  /// localize the home screen icon, so the app switches to AppIconTr, AppIconAr or
  /// AppIconTh when the device language is Turkish, Arabic or Thai. iOS often refuses the request while the scene is still
  /// activating, so it is made a moment later and retried on the next activation
  /// until it succeeds.
  private func scheduleLocalizedIcon() {
    DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [weak self] in
      self?.updateLocalizedIcon()
    }
  }

  private func updateLocalizedIcon() {
    let application = UIApplication.shared
    guard application.supportsAlternateIcons, application.applicationState == .active,
          !iconRequestInFlight else { return }
    let language = Locale.preferredLanguages.first
      .flatMap { Locale(identifier: $0).languageCode } ?? "en"
    let iconName: String? = ["tr": "AppIconTr", "ar": "AppIconAr", "th": "AppIconTh"][language]
    guard application.alternateIconName != iconName else { return }
    iconRequestInFlight = true
    // iOS shows its own "icon changed" alert once the change succeeds.
    application.setAlternateIconName(iconName) { [weak self] error in
      DispatchQueue.main.async {
        self?.iconRequestInFlight = false
        if let error { NSLog("GameTranslate: app icon change failed: \(error)") }
      }
    }
  }
}
