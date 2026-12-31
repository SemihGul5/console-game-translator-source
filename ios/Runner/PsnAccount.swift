import Foundation
import UIKit
import WebKit

/// Native UI text in the app language (AppUiLanguage.kt): the saved preference, else the device language.
enum NativeText {
  private static let languages: Set<String> = ["tr", "en", "ar", "th", "hu", "fa", "vi", "id", "cs", "uk"]
  private static let table: [String: [String: String]] = [
    "Güvenli bağlantı": ["en": "Secure connection", "ar": "اتصال آمن", "th": "การเชื่อมต่อที่ปลอดภัย",
                         "hu": "Biztonságos kapcsolat", "fa": "اتصال امن", "vi": "Kết nối an toàn", "id": "Koneksi aman",
                         "cs": "Zabezpečené připojení", "uk": "Захищене з’єднання"],
    "İptal": ["en": "Cancel", "ar": "إلغاء", "th": "ยกเลิก", "hu": "Mégse", "fa": "لغو", "vi": "Hủy", "id": "Batal", "cs": "Zrušit", "uk": "Скасувати"],
    "Ücretsiz denemen bitiyor": [
      "en": "Your free trial is ending",
      "ar": "تجربتك المجانية على وشك الانتهاء",
      "th": "ช่วงทดลองใช้ฟรีใกล้หมดแล้ว",
      "hu": "Hamarosan lejár az ingyenes próba",
      "fa": "دوره آزمایشی رایگان شما رو به پایان است",
      "vi": "Sắp hết thời gian dùng thử miễn phí",
      "id": "Uji coba gratismu hampir berakhir",
      "cs": "Bezplatná zkušební doba brzy skončí",
      "uk": "Безплатний пробний період закінчується",
    ],
    "{0} dakika kaldı. Paketlere bakmak için dokun.": [
      "en": "{0} min left. Tap to see the plans.",
      "ar": "بقي {0} دقيقة. اضغط لعرض الباقات.",
      "th": "เหลืออีก {0} นาที แตะเพื่อดูแพ็กเกจ",
      "hu": "Még {0} perc. Koppints a csomagok megtekintéséhez.",
      "fa": "{0} دقیقه باقی مانده است. برای دیدن طرح‌ها ضربه بزنید.",
      "vi": "Còn {0} phút. Chạm để xem các gói.",
      "id": "Sisa {0} menit. Ketuk untuk melihat paket.",
      "cs": "Zbývá {0} min. Klepnutím zobrazíte tarify.",
      "uk": "Залишилося {0} хв. Торкніться, щоб переглянути тарифи.",
    ],
    "Ücretsiz denemen sona erdi": [
      "en": "Your free trial has ended",
      "ar": "انتهت تجربتك المجانية",
      "th": "ช่วงทดลองใช้ฟรีสิ้นสุดแล้ว",
      "hu": "Az ingyenes próba lejárt",
      "fa": "دوره آزمایشی رایگان شما تمام شد",
      "vi": "Đã hết thời gian dùng thử miễn phí",
      "id": "Uji coba gratismu sudah berakhir",
      "cs": "Bezplatná zkušební doba skončila",
      "uk": "Безплатний пробний період закінчився",
    ],
    "Çeviriye devam etmek için dokun ve bir paket seç.": [
      "en": "Tap and choose a plan to keep translating.",
      "ar": "اضغط واختر باقة لمواصلة الترجمة.",
      "th": "แตะแล้วเลือกแพ็กเกจเพื่อแปลต่อ",
      "hu": "Koppints, és válassz csomagot a fordítás folytatásához.",
      "fa": "ضربه بزنید و برای ادامه ترجمه یک طرح انتخاب کنید.",
      "vi": "Chạm và chọn một gói để tiếp tục dịch.",
      "id": "Ketuk dan pilih paket untuk terus menerjemahkan.",
      "cs": "Chcete-li překládat dál, klepněte a vyberte tarif.",
      "uk": "Щоб перекладати далі, торкніться й виберіть тариф.",
    ],
  ]

  static var code: String {
    let saved = UserDefaults.standard.string(forKey: "app_language") ?? "system"
    if saved != "system", languages.contains(saved) { return saved }
    let device = Locale.preferredLanguages.first.flatMap { Locale(identifier: $0).languageCode } ?? "en"
    return languages.contains(device) ? device : "en"
  }

  static func text(_ source: String) -> String {
    let language = code
    return language == "tr" ? source : table[source]?[language] ?? source
  }
}

/// Public broker address only; Sony credentials and tokens never enter the app (PsnBrokerClient.kt).
struct PsnBrokerClient {
  enum Failure: LocalizedError {
    case message(String)
    /// The broker page never loaded (network, DNS or TLS), so another origin of the same broker may work.
    case unreachable(String)
    var errorDescription: String? {
      switch self {
      case .message(let text), .unreachable(let text): return text
      }
    }
  }

  /// Android's PSN broker origin (android/gradle.properties `psnBrokerUrl`).
  static let configuredOrigin = "https://YOUR_PSN_BROKER_HOST"
  /// The same broker on another Cloudflare domain (`psnBrokerFallbackUrl`); some operators block pages.dev.
  static let fallbackOrigin = "https://YOUR_PSN_BROKER_FALLBACK_HOST"

  let origin: String

  init(origin: String) throws {
    self.origin = try Self.validateOrigin(origin)
  }

  static func validateOrigin(_ value: String) throws -> String {
    guard let url = URLComponents(string: value), url.scheme == "https", let host = url.host, !host.isEmpty,
          url.user == nil, url.password == nil, url.port == nil || url.port == 443,
          url.path.isEmpty || url.path == "/", url.query == nil, url.fragment == nil else {
      throw Failure.message("PSN hesap doğrulama sunucusu yapılandırılmamış.")
    }
    return "https://\(host.lowercased())"
  }

  static func codeDigest(_ code: String) -> String { Sha256.hex(Data(code.utf8)) }

  /// Canonical Base64 of exactly 8 bytes, including zero padding bits; the JSON has only this key.
  static func parseAccountId(_ response: Data) throws -> String {
    guard let json = (try? JSONSerialization.jsonObject(with: response)) as? [String: Any], json.count == 1,
          let accountId = json["accountId"] as? String,
          SettingsChannel.fullMatch(accountId, "^[A-Za-z0-9+/]{10}[AEIMQUYcgkosw048]=$") else {
      throw Failure.message("PSN hesap yanıtı geçersiz.")
    }
    return accountId
  }

  func exchange(code: String, turnstileToken: String) async throws -> String {
    var request = URLRequest(url: URL(string: "\(origin)/v1/psn/account-id")!)
    request.httpMethod = "POST"
    request.cachePolicy = .reloadIgnoringLocalAndRemoteCacheData
    request.timeoutInterval = 60
    request.setValue("application/json", forHTTPHeaderField: "Content-Type")
    request.setValue("application/json", forHTTPHeaderField: "Accept")
    request.setValue("no-store", forHTTPHeaderField: "Cache-Control")
    request.httpBody = try JSONSerialization.data(withJSONObject: ["code": code, "turnstileToken": turnstileToken])
    let configuration = URLSessionConfiguration.ephemeral
    configuration.timeoutIntervalForRequest = 60
    configuration.urlCache = nil
    let session = URLSession(configuration: configuration, delegate: NoRedirects(), delegateQueue: nil)
    defer { session.finishTasksAndInvalidate() }
    let (data, response) = try await session.data(for: request)
    let status = (response as? HTTPURLResponse)?.statusCode ?? 0
    guard (200...299).contains(status) else {
      // Do not display or log arbitrary upstream bodies or URLs.
      let message = switch status {
      case 400: "PSN giriş kodu kabul edilmedi. PSN ile yeniden giriş yap."
      case 403: "Güvenlik doğrulaması tamamlanamadı. Tekrar dene."
      case 429: "Çok fazla doğrulama denemesi yapıldı. Bir dakika sonra tekrar dene."
      case 503: "PSN hesap doğrulama hizmeti henüz hazır değil."
      default: "PSN hesap doğrulama hizmetine ulaşılamadı. Tekrar dene."
      }
      throw Failure.message(message)
    }
    guard data.count <= 4096 else { throw Failure.message("PSN hesap yanıtı geçersiz.") }
    return try Self.parseAccountId(data)
  }

  /// Probes with the same URLSession stack as `exchange`. WKWebView may still reach a host over HTTP/3 (QUIC)
  /// when an operator blocks its TCP connections, so a loaded challenge page proves nothing here.
  func isReachable() async -> Bool {
    var request = URLRequest(url: URL(string: "\(origin)/health")!)
    request.cachePolicy = .reloadIgnoringLocalAndRemoteCacheData
    request.timeoutInterval = 5
    let configuration = URLSessionConfiguration.ephemeral
    configuration.timeoutIntervalForRequest = 5
    configuration.urlCache = nil
    let session = URLSession(configuration: configuration, delegate: NoRedirects(), delegateQueue: nil)
    defer { session.finishTasksAndInvalidate() }
    do {
      let (_, response) = try await session.data(for: request)
      return (response as? HTTPURLResponse)?.statusCode == 200
    } catch {
      return false
    }
  }

  /// instanceFollowRedirects = false.
  private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
      completionHandler(nil)
    }
  }
}

/// Keeps the broker page fixed while allowing Turnstile's nested challenge resources (PsnTurnstilePolicy.kt).
struct PsnTurnstilePolicy {
  let page: String

  func allowsNavigation(_ url: String, isMainFrame: Bool) -> Bool {
    url == page || (!isMainFrame && (allowsResource(url) || Self.isLocalData(url)))
  }

  /// blob: and data: never reach Android's shouldInterceptRequest, so Turnstile may use them there; WebKit
  /// rules see them, so they are allowed explicitly (they carry no network request).
  static func isLocalData(_ url: String) -> Bool { url.hasPrefix("blob:") || url.hasPrefix("data:") }

  func allowsResource(_ url: String) -> Bool {
    if url == page || url == "about:blank" || url == "about:srcdoc" { return true }
    guard let components = URLComponents(string: url), components.scheme == "https",
          components.user == nil, components.password == nil,
          components.port == nil || components.port == 443, let host = components.host?.lowercased() else {
      return false
    }
    // Turnstile chooses different challenge/probe endpoints per session.
    return Self.challengeHosts.contains(host) || host.hasSuffix(".challenges.cloudflare.com")
  }

  static let challengeHosts: Set<String> = [
    "challenges.cloudflare.com", "ca1.cloudflarecaptcha.com", "ca2.cloudflarecaptcha.com", "dnstest.dev",
  ]

  /// WKWebView cannot answer each sub-resource request like Android's shouldInterceptRequest; a content rule
  /// list blocks every load except the broker host and the challenge hosts above.
  func contentRules(brokerHost: String) -> String {
    func escaped(_ host: String) -> String { host.replacingOccurrences(of: ".", with: "\\\\.") }
    var rules = [#"{"trigger":{"url-filter":".*"},"action":{"type":"block"}}"#]
    for scheme in ["about", "blob", "data"] {
      rules.append(#"{"trigger":{"url-filter":"^\#(scheme):"},"action":{"type":"ignore-previous-rules"}}"#)
    }
    for host in [brokerHost] + Self.challengeHosts.sorted() {
      rules.append(#"{"trigger":{"url-filter":"^https://\#(escaped(host))(:443)?/"},"action":{"type":"ignore-previous-rules"}}"#)
    }
    rules.append(#"{"trigger":{"url-filter":"^https://[^/:]+\\.challenges\\.cloudflare\\.com(:443)?/"},"action":{"type":"ignore-previous-rules"}}"#)
    return "[" + rules.joined(separator: ",") + "]"
  }
}

/// Loads only our HTTPS challenge page and Cloudflare resources; no Sony login (PsnTurnstileDialog.kt).
final class PsnTurnstileViewController: UIViewController, WKNavigationDelegate {
  private let page: String
  private let policy: PsnTurnstilePolicy
  private let brokerHost: String
  private let onComplete: (Result<String, Error>) -> Void
  private var webView: WKWebView?
  private var finished = false
  private var pageLoadRetries = 0
  /// 0 when another broker origin can be tried: switching is faster than retrying a blocked host.
  private let maxRetries: Int
  private var timeout: DispatchWorkItem?

  init(origin: String, digest: String, maxRetries: Int = 2, onComplete: @escaping (Result<String, Error>) -> Void) {
    self.maxRetries = maxRetries
    page = "\(origin)/turnstile?cdata=\(digest)"
    policy = PsnTurnstilePolicy(page: page)
    brokerHost = URL(string: origin)?.host ?? ""
    self.onComplete = onComplete
    super.init(nibName: nil, bundle: nil)
    modalPresentationStyle = .formSheet
    isModalInPresentation = true
    title = NativeText.text("Güvenli bağlantı")
  }

  required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

  /// Presents the challenge over the app's top view controller.
  func show() throws {
    guard let root = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
      .flatMap(\.windows).first(where: \.isKeyWindow)?.rootViewController else {
      throw PsnBrokerClient.Failure.message("Doğrulama için uygulamayı yeniden aç.")
    }
    var top = root
    // Skip a challenge still animating away when the fallback origin is presented right after it.
    while let presented = top.presentedViewController, !presented.isBeingDismissed { top = presented }
    let navigation = UINavigationController(rootViewController: self)
    navigation.modalPresentationStyle = .formSheet
    navigation.isModalInPresentation = true
    navigation.preferredContentSize = CGSize(width: 420, height: 280)
    top.present(navigation, animated: true)
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = .systemBackground
    navigationItem.leftBarButtonItem = UIBarButtonItem(
      title: NativeText.text("İptal"), style: .plain, target: self, action: #selector(cancelTapped))
    let configuration = WKWebViewConfiguration()
    configuration.preferences.javaScriptCanOpenWindowsAutomatically = false
    let view = WKWebView(frame: self.view.bounds, configuration: configuration)
    view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.navigationDelegate = self
    self.view.addSubview(view)
    webView = view
    let work = DispatchWorkItem { [weak self] in self?.fail("Güvenlik doğrulaması zaman aşımına uğradı. Tekrar dene.") }
    timeout = work
    DispatchQueue.main.asyncAfter(deadline: .now() + 120, execute: work)
    WKContentRuleListStore.default().compileContentRuleList(
      forIdentifier: "gametranslate-turnstile", encodedContentRuleList: policy.contentRules(brokerHost: brokerHost)
    ) { [weak self] rules, _ in
      guard let self, !self.finished, let webView = self.webView else { return }
      guard let rules else { return self.fail("Güvenlik doğrulama sayfası açılamadı. Tekrar dene.") }
      webView.configuration.userContentController.add(rules)
      self.load()
    }
  }

  private func load() {
    guard let url = URL(string: page) else { return fail("Güvenlik doğrulama adresi geçersiz.") }
    webView?.load(URLRequest(url: url))
  }

  @objc private func cancelTapped() { cancel() }

  func cancel() { fail("Güvenlik doğrulaması iptal edildi. Tekrar deneyebilirsin.") }

  // MARK: - WKNavigationDelegate

  func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
               decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
    guard let url = action.request.url else { return decisionHandler(.cancel) }
    let isMainFrame = action.targetFrame?.isMainFrame ?? true
    if url.scheme == "gametranslate-turnstile" {
      decisionHandler(.cancel)
      let components = URLComponents(url: url, resolvingAgainstBaseURL: false)
      let tokens = components?.queryItems?.filter { $0.name == "token" } ?? []
      if isMainFrame, webView.url?.absoluteString == page, url.host == "complete", url.path.isEmpty,
         url.fragment == nil, tokens.count == 1, let token = tokens[0].value, (1...2048).contains(token.count) {
        // Finish after WebKit has returned from this callback.
        DispatchQueue.main.async { [weak self] in self?.finish(.success(token)) }
      }
      return
    }
    if policy.allowsNavigation(url.absoluteString, isMainFrame: isMainFrame) {
      decisionHandler(.allow)
    } else {
      // Scheme and host only: the path and query can carry proof material.
      NSLog("PsnTurnstile: blocked navigation %@://%@ main=%d", url.scheme ?? "", url.host ?? "", isMainFrame ? 1 : 0)
      decisionHandler(.cancel)
      if isMainFrame { fail("Güvenlik doğrulama adresi geçersiz.") }
    }
  }

  func webView(_ webView: WKWebView, decidePolicyFor response: WKNavigationResponse,
               decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
    if response.isForMainFrame, let http = response.response as? HTTPURLResponse, http.statusCode >= 400 {
      decisionHandler(.cancel)
      return fail("PSN hesap doğrulama hizmetine ulaşılamadı. Tekrar dene. (HTTP \(http.statusCode))")
    }
    decisionHandler(.allow)
  }

  func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
    mainFrameFailed(error)
  }

  func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
    mainFrameFailed(error)
  }

  func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
    fail("Güvenlik doğrulaması kesildi. Tekrar deneyebilirsin.")
  }

  private func mainFrameFailed(_ error: Error) {
    let error = error as NSError
    guard !finished, error.domain == NSURLErrorDomain, error.code != NSURLErrorCancelled else { return }
    // Record only the numeric error; URLs can contain proof material.
    NSLog("PsnTurnstile: challenge page load failed (NSURLError %d)", error.code)
    let certificate = [NSURLErrorServerCertificateUntrusted, NSURLErrorServerCertificateHasBadDate,
                       NSURLErrorServerCertificateHasUnknownRoot, NSURLErrorServerCertificateNotYetValid,
                       NSURLErrorSecureConnectionFailed, NSURLErrorClientCertificateRejected]
    // The numeric code tells support whether DNS, TLS, the clock or a blocker stopped the page.
    if certificate.contains(error.code) {
      return unreachable("Güvenlik doğrulaması için güvenli bağlantı kurulamadı. (NSURLError \(error.code))")
    }
    // These repeat on every attempt. Mobile networks often drop the first DNS or TLS try, so retry the rest.
    let permanent = [NSURLErrorBadURL, NSURLErrorUnsupportedURL, NSURLErrorAppTransportSecurityRequiresSecureConnection]
    if pageLoadRetries < maxRetries && !permanent.contains(error.code) {
      let delay = Double(1 << pageLoadRetries)
      pageLoadRetries += 1
      DispatchQueue.main.asyncAfter(deadline: .now() + delay) { [weak self] in
        guard let self, !self.finished else { return }
        self.load()
      }
    } else {
      unreachable("Güvenlik doğrulama sayfası açılamadı. Tekrar dene. (NSURLError \(error.code))")
    }
  }

  private func fail(_ message: String) { finish(.failure(PsnBrokerClient.Failure.message(message))) }

  private func unreachable(_ message: String) { finish(.failure(PsnBrokerClient.Failure.unreachable(message))) }

  private func finish(_ result: Result<String, Error>) {
    guard !finished else { return }
    finished = true
    timeout?.cancel()
    webView?.stopLoading()
    webView?.navigationDelegate = nil
    webView?.removeFromSuperview()
    webView = nil
    (navigationController ?? self).dismiss(animated: true)
    onComplete(result)
  }
}
