import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// An Xbox of the signed-in Microsoft account.
class XboxConsole {
  const XboxConsole({
    required this.id,
    required this.name,
    required this.model,
    required this.ready,
  });

  factory XboxConsole.fromMap(Map<Object?, Object?> map) => XboxConsole(
    id: map['id']?.toString() ?? '',
    name: map['name']?.toString() ?? '',
    model: map['model']?.toString() ?? '',
    ready: map['ready'] == true,
  );

  final String id;
  final String name;
  final String model;

  /// Remote play is switched on in the Xbox's settings.
  final bool ready;

  /// "XboxSeriesX" → "Xbox Series X".
  String get modelLabel => model
      .replaceAllMapped(RegExp('(?<=[a-z])(?=[A-Z])'), (_) => ' ')
      .replaceFirst('XboxOne', 'Xbox One')
      .trim();
}

/// What the Xbox session last told; [text] is Turkish source text for `tr`.
class XboxProblem implements Exception {
  const XboxProblem(this.name, {this.code, this.isFinal = true});

  final String name;
  final String? code;

  /// The session gave up; else it is connecting again by itself.
  final bool isFinal;

  static const _remoteFeatures =
      'Xbox’ta Ayarlar › Cihazlar ve bağlantılar › Uzak özellikler’i aç ve uzaktan oynatmayı etkinleştir.';

  String get text => switch (name) {
    'SIGN_IN_REQUIRED' =>
      'Microsoft girişinin süresi doldu. Xbox ayarlarından yeniden giriş yap.',
    'CODE_EXPIRED' => 'Kodun süresi doldu. Yeni kod al.',
    'SIGN_IN_DECLINED' => 'Microsoft sayfasında izin verilmedi. Tekrar dene.',
    'NO_XBOX_ACCOUNT' =>
      'Bu Microsoft hesabının Xbox profili yok. Xbox’ta kullandığın hesapla giriş yap.',
    'CONSOLE_UNAVAILABLE' ||
    'STOPPED_CONSOLE_UNAVAILABLE' => 'Xbox’a ulaşılamadı. $_remoteFeatures',
    'BUSY' || 'STOPPED_BUSY' =>
      'Xbox şu an başka bir cihaza yayın yapıyor. Oradaki uzaktan oynatmayı kapatıp yeniden dene.',
    'TIMEOUT' => 'Xbox yanıt vermedi.',
    'NETWORK' => 'İnternet bağlantısı kurulamadı ya da koptu.',
    'NO_PICTURE' => 'Xbox’tan gelen görüntü kesildi.',
    'NO_FIRST_FRAME' || 'STOPPED_NO_PICTURE' =>
      'Xbox’tan görüntü gelmedi. Oyunu tamamen kapatıp yeniden aç. Düzelmezse Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, sonra tekrar aç.',
    'STOPPED_STUCK_PICTURE' =>
      'Xbox ses gönderdi ama görüntü göndermedi. Oyunu tamamen kapatıp yeniden aç. Düzelmezse Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, sonra tekrar aç.',
    'STOPPED_SERVICE_NOT_READY' || 'STOPPED_START_FAILED' =>
      'Xbox uzaktan oynatmayı başlatamadı. Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, tekrar açıp yeniden dene.',
    'DEVICE_NETWORK' =>
      'Telefonun Wi-Fi bağlantısı koptu. Bağlantı dönünce kendiliğinden yeniden bağlanılacak.',
    'STOPPED_DEVICE_NETWORK' =>
      'Telefonun Wi-Fi bağlantısı sık sık kopuyor ya da geri gelmiyor. Telefonu modeme yaklaştır. Düzelmezse modemi ve telefonu yeniden başlatıp tekrar bağlan.',
    'SERVER_CLOSED' || 'STOPPED_DROPPED' =>
      'Xbox bağlantısı koptu. Sık oluyorsa Xbox’ı modeme kabloyla bağla.',
    _ => 'Xbox hizmeti beklenmedik bir yanıt verdi. Biraz sonra yeniden dene.',
  };

  /// For the problem report; no user data.
  String get reportLabel => code == null ? name : '$name $code';
}

/// Xbox (Beta) on Android: sign-in, the chosen console and the last problem.
/// The PS5's saved console and settings are elsewhere and never touched here.
class XboxService extends ChangeNotifier {
  XboxService._() {
    if (_supported) _channel.setMethodCallHandler(_onNativeCall);
  }

  static final XboxService instance = XboxService._();
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/xbox',
  );
  static bool get _supported =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  bool _enabled = false;
  bool _selected = false;

  /// Offered on this phone (Android only, and not switched off remotely).
  bool get enabled => _enabled && _supported;

  /// The Xbox tab is the chosen one.
  bool get selected => enabled && _selected;
  bool signedIn = false;
  bool playAudio = true;
  XboxConsole? console;
  XboxProblem? problem;

  /// Set while the sign-in page is open, for the running sign-in's end.
  void Function(XboxProblem? error)? onSignInFinished;

  bool get ready => signedIn && console != null;

  Future<dynamic> _onNativeCall(MethodCall call) async {
    final arguments = call.arguments is Map ? call.arguments as Map : const {};
    switch (call.method) {
      case 'changed':
        await load();
      case 'signInFinished':
        final error = arguments['error']?.toString();
        // "The sign-in has ended" is over.
        if (error == null) problem = null;
        await load();
        onSignInFinished?.call(error == null ? null : XboxProblem(error));
      case 'problem':
        final name = arguments['problem']?.toString();
        problem = name == null
            ? null
            : XboxProblem(
                name,
                code: arguments['code']?.toString(),
                isFinal: arguments['final'] == true,
              );
        notifyListeners();
    }
  }

  Future<void> load() async {
    if (!_supported) return;
    try {
      final state = await _channel.invokeMapMethod<String, dynamic>('state');
      if (state == null) return;
      _enabled = state['enabled'] == true;
      _selected = state['selected'] == true;
      signedIn = state['signedIn'] == true;
      playAudio = state['playAudio'] != false;
      console = state['console'] is Map
          ? XboxConsole.fromMap(state['console'] as Map)
          : null;
      notifyListeners();
    } on PlatformException {
      // Keeps what was known; without it the app shows only the PS5.
    } on MissingPluginException {
      // Tests and older native builds.
    }
  }

  Future<void> select(bool xbox) async {
    _selected = xbox;
    notifyListeners();
    try {
      await _channel.invokeMethod<void>('select', {'xbox': xbox});
    } on PlatformException {
      await load();
    }
  }

  /// Runs [call]; a failure comes back as an [XboxProblem].
  Future<T> _run<T>(Future<T> Function() call) async {
    try {
      return await call();
    } on PlatformException catch (error) {
      throw XboxProblem(error.code);
    }
  }

  Future<({String code, Uri page})> signIn() => _run(() async {
    final answer = await _channel.invokeMapMethod<String, dynamic>('signIn');
    return (
      code: answer?['code']?.toString() ?? '',
      page: signInPage(answer?['url']?.toString()),
    );
  });

  /// Only Microsoft's own page is ever opened for the sign-in.
  static Uri signInPage(String? url) {
    final uri = Uri.tryParse(url ?? '');
    final host = uri?.host ?? '';
    final microsoft = const [
      'microsoft.com',
      'live.com',
      'microsoftonline.com',
    ].any((domain) => host == domain || host.endsWith('.$domain'));
    return uri != null && uri.scheme == 'https' && microsoft
        ? uri
        : Uri.parse('https://www.microsoft.com/link');
  }

  Future<void> cancelSignIn() => _channel.invokeMethod<void>('cancelSignIn');

  Future<List<XboxConsole>> consoles() => _run(() async {
    final found = await _channel.invokeListMethod<Object?>('consoles');
    // The list may rename the chosen console, or drop another account's.
    await load();
    return [
      for (final item in found ?? const [])
        if (item is Map) XboxConsole.fromMap(item),
    ];
  });

  Future<void> choose(XboxConsole chosen) async {
    await _channel.invokeMethod<void>('chooseConsole', {
      'id': chosen.id,
      'name': chosen.name,
      'model': chosen.model,
      'ready': chosen.ready,
    });
    console = chosen;
    problem = null;
    notifyListeners();
  }

  Future<void> signOut() => _run(() async {
    await _channel.invokeMethod<void>('signOut');
    problem = null;
    await load();
  });

  Future<void> setPlayAudio(bool on) async {
    playAudio = on;
    notifyListeners();
    await _channel.invokeMethod<void>('setPlayAudio', {'on': on});
  }

  void clearProblem() {
    if (problem == null) return;
    problem = null;
    notifyListeners();
  }
}
