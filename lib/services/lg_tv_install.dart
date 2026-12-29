import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'lan_scan.dart';

/// "LG TV uygulaması (Beta)": our webOS app goes to the TV over LG's developer
/// mode and is opened with this phone's address and pairing code. The work is
/// native (LgTvAppInstaller.kt); finding the TV is done here.
abstract final class LgTvInstall {
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  /// Android only: there is no SSH client in the iPhone app.
  static bool get supported =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  @visibleForTesting
  static Future<List<String>> Function(void Function(double)? progress) scan =
      _scan;

  /// webOS TVs listen for apps on 3001 (encrypted) and, before the 2023
  /// updates, on 3000. Other devices can too, so nothing here says "LG".
  static Future<List<String>> _scan(void Function(double)? progress) async {
    final done = [0.0, 0.0];
    void Function(double) part(int index) => (value) {
      done[index] = value;
      progress?.call((done[0] + done[1]) / 2);
    };
    final lists = await Future.wait([
      LanScan.openHosts(3001, progress: part(0)),
      LanScan.openHosts(3000, progress: part(1)),
    ]);
    return {...lists[0], ...lists[1]}.toList();
  }

  /// Devices on the network that may be the TV.
  static Future<List<String>> findTvs({
    void Function(double progress)? progress,
  }) async {
    try {
      return await scan(progress);
    } on Exception {
      return const [];
    }
  }

  /// The TV our app is on and whose key this phone still has; null: none.
  static Future<String?> savedHost() async {
    if (!supported) return null;
    try {
      return await _channel.invokeMethod<String>('getLgTvSavedHost');
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  /// Installs or updates our app if needed and opens it. [passphrase] is
  /// needed once per TV; [address] and [code] tell the opened app where to
  /// connect. False when an install is already running.
  static Future<bool> start(
    String host, {
    String passphrase = '',
    bool replace = false,
    String? address,
    String? code,
  }) async =>
      await _channel.invokeMethod<bool>('startLgTvInstall', {
        'host': host,
        'passphrase': passphrase,
        'replace': replace,
        'address': ?address,
        'code': ?code,
      }) ??
      false;

  static Future<Map<String, Object?>> status() async =>
      await _channel.invokeMapMethod<String, Object?>('getLgTvInstallStatus') ??
      const {'step': 'idle', 'running': false};

  /// The TV app's own line about its screen: an old Full HD TV whose system
  /// does not say its size gets the fitting package at the next install.
  static void rememberScreen(String host, String line) => unawaited(
    _channel
        .invokeMethod<void>('rememberLgTvScreen', {'host': host, 'line': line})
        .catchError((Object _) {}),
  );

  /// Turkish source text for an error of [status].
  static String errorText(String error) => switch (error) {
    'passphrase_needed' => 'TV’deki 6 karakterli Passphrase’i yaz.',
    'wrong_passphrase' =>
      'Passphrase doğru değil. TV ekranındakiyle karşılaştır.',
    'key_refused' =>
      'TV kayıtlı anahtarı artık kabul etmiyor. TV’de Developer Mode uygulamasını aç, Key Server’ı aç ve Passphrase’i yeniden yazarak kur.',
    'key_server_off' =>
      'TV’den anahtar alınamadı. Developer Mode uygulamasında Key Server açık olsun ve uygulama ekranda kalsın.',
    'dev_mode_off' =>
      'TV açık ama geliştirici modu kapalı ya da süresi dolmuş. Developer Mode uygulamasında Dev Mode Status’u aç; TV yeniden başladıktan sonra Key Server’ı açıp tekrar dene.',
    'restart_needed' =>
      'Geliştirici modu açık ama TV kurulum bağlantısını kabul etmiyor. TV’nin fişini 30 saniye çek, Developer Mode uygulamasını ve Key Server’ı yeniden açıp tekrar dene.',
    'tv_not_found' || 'unreachable' =>
      'TV bu adreste yanıt vermiyor. TV açık ve telefonla aynı Wi-Fi’da mı? TV’yi ağda yeniden ara.',
    'not_enough_space' => 'TV’de yeterli boş yer yok.',
    'tv_clock_wrong' =>
      'TV’nin tarihi ve saati yanlış olduğu için paketi kabul etmedi. TV’nin tarih ve saatini düzelt, TV’yi yeniden başlat ve tekrar dene.',
    'foreign_app' =>
      'TV’de uygulamamızın kimliğini kullanan başka bir uygulama var. Kaldırılıp bizimki kurulabilir.',
    'no_session' =>
      'Yerel TV oturumu açılamadı. Telefonun Wi-Fi bağlantısını kontrol et.',
    'no_answer' =>
      'TV uygulaması açıldı ama telefona bağlanmadı. Telefon ve TV aynı Wi-Fi’da mı? Tekrar dene.',
    'busy' =>
      'TV ile önceki işlem hâlâ sürüyor. Birkaç saniye bekleyip tekrar dene.',
    _ =>
      'TV uygulaması kurulamadı. Tekrar dene; yine olmazsa “Sorun bildir” ile bize gönder.',
  };
}
