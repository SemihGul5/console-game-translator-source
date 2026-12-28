import 'dart:convert';
import 'dart:math';

import 'package:flutter/services.dart';

import 'psn_auth_service.dart';

/// How the sign-in inside the app ended.
enum PsnSignInResult {
  signedIn,

  /// The user closed the page.
  cancelled,

  /// The user asked for the browser, or this phone has no page in the app.
  browser,

  /// "Google ile giriş": Google allows it only in a browser.
  google,
}

/// One sign-in to Sony: its page, its one-time state and the exchange of the
/// code. Never log the page's last address or the code.
class PsnSignIn {
  PsnSignIn(this.languageCode);

  final String languageCode;
  String _state = _newState();

  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  static String _newState() => base64UrlEncode(
    List<int>.generate(32, (_) => Random.secure().nextInt(256)),
  ).replaceAll('=', '');

  /// Sony's page has no Persian.
  static String _locale(String language) => switch (language) {
    'tr' => 'tr_TR',
    'ar' => 'ar_AE',
    'th' => 'th_TH',
    'hu' => 'hu_HU',
    _ => 'en_US',
  };

  /// A new address for each sign-in, with a new state.
  Uri newPage() {
    _state = _newState();
    return Uri.parse(
      'https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize'
      '?service_entity=urn:service-entity:psn'
      '&response_type=code'
      '&client_id=ba495a24-818c-472b-b12d-ff231c1b5745'
      '&redirect_uri=https://remoteplay.dl.playstation.net/remoteplay/redirect'
      '&scope=psn:clientapp'
      '&request_locale=${_locale(languageCode)}'
      '&ui=pr'
      '&service_logo=ps'
      '&layout_type=popup'
      '&smcid=remoteplay'
      '&prompt=always'
      '&PlatformPrivacyWs1=minimal'
      '&state=$_state',
    );
  }

  static Future<bool> accountLinked() async {
    try {
      return await _channel.invokeMethod<bool>('getPsnAccountIdState') == true;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  /// Sony's page inside the app. [onVerifying] is called when the user is done
  /// there and the account is being checked.
  Future<PsnSignInResult> openInApp({VoidCallback? onVerifying}) async {
    final Map<String, dynamic>? answer;
    try {
      answer = await _channel.invokeMapMethod<String, dynamic>(
        'openPsnSignIn',
        {'url': newPage().toString()},
      );
    } on MissingPluginException {
      return PsnSignInResult.browser; // iPhone
    }
    switch (answer?['end']) {
      case 'redirect':
        onVerifying?.call();
        await finish(answer!['url']?.toString() ?? '');
        return PsnSignInResult.signedIn;
      case 'google':
        return PsnSignInResult.google;
      case 'browser':
        return PsnSignInResult.browser;
      default:
        return PsnSignInResult.cancelled;
    }
  }

  /// Whether [address] is the last page of this sign-in.
  bool isAnswer(String address) =>
      PsnAuthService.extractAuthorizationCode(address, expectedState: _state) !=
      null;

  /// Links the account from the sign-in's last address.
  Future<void> finish(String address) async {
    final code = PsnAuthService.extractAuthorizationCode(
      address,
      expectedState: _state,
    );
    if (code == null) {
      throw PlatformException(
        code: 'NO_CODE',
        message: 'Sony girişi tamamlanmadı. Tekrar dene.',
      );
    }
    _state = _newState();
    if (await _channel.invokeMethod<bool>('exchangePsnCode', {'code': code}) !=
        true) {
      throw PlatformException(
        code: 'PSN_AUTH_FAILED',
        message: 'PSN hesabı doğrulanamadı. Tekrar dene.',
      );
    }
  }
}
