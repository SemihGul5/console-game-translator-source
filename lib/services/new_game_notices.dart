import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// "Yeni oyun bildirimleri": a silent notification when games were added in
/// the user's language (Android; NewGameNotices.kt).
class NewGameNotices extends ChangeNotifier {
  NewGameNotices._();
  static final instance = NewGameNotices._();

  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/new_games',
  );

  static bool get supported =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  bool _enabled = true;
  bool _allowed = false;
  bool _loaded = false;
  String? _language;
  bool _languageSent = false;

  bool get loaded => _loaded;

  /// The phone lets the app show notifications.
  bool get allowed => _allowed;

  /// Notices really arrive: switched on here and allowed on the phone.
  bool get on => _enabled && _allowed;

  /// The user tapped a notice: whoever listens asks [takeOpened].
  final openRequests = ValueNotifier<int>(0);

  /// The tapped notice's game name, "" for several games; null: none tapped.
  Future<String?> takeOpened() async {
    if (!supported) return null;
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'opened') openRequests.value++;
    });
    return _call<String>('takeOpened');
  }

  Future<void> load() async => _apply(await _call<Map>('status'));

  /// Switching on without the phone's permission opens the phone's settings.
  Future<void> setEnabled(bool value) async {
    _apply(await _call<Map>('setEnabled', value));
    if (value && !_allowed) await _call<void>('openPermission');
  }

  /// The game language the notices are about; null: not known yet, none come.
  Future<void> setLanguage(String? language) async {
    if (!supported || _languageSent && language == _language) return;
    _language = language;
    _languageSent = true;
    await _call<void>('setLanguage', language);
  }

  void _apply(Map? status) {
    if (status == null) return;
    _enabled = status['enabled'] == true;
    _allowed = status['allowed'] == true;
    _loaded = true;
    notifyListeners();
  }

  Future<T?> _call<T>(String method, [Object? argument]) async {
    if (!supported) return null;
    try {
      return await _channel.invokeMethod<T>(method, argument);
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }
}

/// The language of the games a user looks for. With an English interface the
/// library starts on Turkish without having been asked, so only a choice of the
/// user counts there.
String? newGameNoticeLanguage({
  required String interfaceLanguage,
  required String libraryLanguage,
  String? selectedGameLanguage,
  String? preferredTargetLanguage,
}) {
  if (interfaceLanguage != 'en') return interfaceLanguage;
  if (selectedGameLanguage != null) return selectedGameLanguage;
  if (libraryLanguage != 'tr') return libraryLanguage;
  final preferred = preferredTargetLanguage ?? '';
  return preferred.isEmpty ? null : preferred;
}
