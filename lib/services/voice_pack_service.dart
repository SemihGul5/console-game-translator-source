import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:crypto/crypto.dart' as crypto;
import 'package:firebase_auth/firebase_auth.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../models/subtitle_settings.dart';
import 'access_service.dart';
import 'app_links.dart';
import 'game_catalog_access.dart';

/// One file of an encrypted voice pack, as voice-catalog.json lists it.
@immutable
class VoicePackFile {
  const VoicePackFile({
    required this.path,
    required this.bytes,
    required this.sha256,
  });

  /// Relative to the server: `voices/<packId>/index.bin` or `part-NNN.bin`.
  final String path;
  final int bytes;
  final String sha256;

  String get name => path.split('/').last;

  static final _digest = RegExp(r'^[a-f0-9]{64}$');
  static final _name = RegExp(r'^(index|part-\d{3})\.bin$');

  /// Null when the entry is not a file of [packId] (another folder, `..`, a bad
  /// size or hash): such a catalog is not used.
  static VoicePackFile? fromJson(Object? value, String packId) {
    if (value is! Map) return null;
    final path = value['path'];
    final bytes = value['bytes'];
    final sha256 = value['sha256'];
    if (path is! String ||
        bytes is! num ||
        sha256 is! String ||
        !_digest.hasMatch(sha256) ||
        bytes <= 0 ||
        bytes > VoicePackService.maxFileBytes) {
      return null;
    }
    final segments = path.split('/');
    if (segments.length != 3 ||
        segments[0] != 'voices' ||
        segments[1] != packId ||
        !_name.hasMatch(segments[2])) {
      return null;
    }
    return VoicePackFile(path: path, bytes: bytes.toInt(), sha256: sha256);
  }
}

/// A game's voice pack in voice-catalog.json (docs/seslendirme/guvenli-paket.tr.md).
@immutable
class VoicePackInfo {
  const VoicePackInfo({
    required this.game,
    required this.lang,
    required this.packId,
    required this.access,
    required this.index,
    required this.parts,
    required this.totalBytes,
    required this.lines,
    required this.seconds,
  });

  final String game;
  final String lang;
  final String packId;

  /// "premium": only Premium accounts get the key.
  final String access;
  final VoicePackFile index;
  final List<VoicePackFile> parts;
  final int totalBytes;
  final int lines;
  final double seconds;

  List<VoicePackFile> get files => [index, ...parts];

  static final _packId = RegExp(
    r'^[a-z0-9][a-z0-9-]{0,63}\.[a-z]{2,8}\.voice\.[0-9a-f]{16}$',
  );

  static bool isValidPackId(String value) => _packId.hasMatch(value);

  /// Null when the entry is not a usable voice pack.
  static VoicePackInfo? fromJson(Object? value) {
    if (value is! Map || value['kind'] != 'voice') return null;
    final game = value['game'];
    final lang = value['lang'];
    final packId = value['packId'];
    if (game is! String ||
        lang is! String ||
        packId is! String ||
        !isValidPackId(packId) ||
        !packId.startsWith('$game.$lang.voice.')) {
      return null;
    }
    final index = VoicePackFile.fromJson(value['index'], packId);
    final rawParts = value['parts'];
    if (index == null || index.name != 'index.bin' || rawParts is! List) {
      return null;
    }
    final parts = <VoicePackFile>[];
    for (var i = 0; i < rawParts.length; i++) {
      final part = VoicePackFile.fromJson(rawParts[i], packId);
      if (part == null ||
          part.name != 'part-${i.toString().padLeft(3, '0')}.bin') {
        return null;
      }
      parts.add(part);
    }
    if (parts.isEmpty) return null;
    final total = [index, ...parts].fold<int>(0, (sum, f) => sum + f.bytes);
    return VoicePackInfo(
      game: game,
      lang: lang,
      packId: packId,
      access: value['access'] is String ? value['access'] as String : 'premium',
      index: index,
      parts: List.unmodifiable(parts),
      totalBytes: total,
      lines: value['lines'] is num ? (value['lines'] as num).toInt() : 0,
      seconds: value['seconds'] is num
          ? (value['seconds'] as num).toDouble()
          : 0,
    );
  }

  /// The game and language a pack id names (`<game>.<lang>.voice.<hash>`).
  static (String, String)? gameAndLang(String packId) {
    if (!isValidPackId(packId)) return null;
    final pieces = packId.split('.');
    return (pieces[0], pieces[1]);
  }
}

enum VoicePackState {
  /// Not on this device.
  none,

  /// Being downloaded ([VoicePackStatus.progress]).
  downloading,

  /// On this device and the catalog's current pack.
  ready,

  /// On this device, but the catalog has a newer pack: "Güncelle".
  outdated,
}

@immutable
class VoicePackStatus {
  const VoicePackStatus(this.state, {this.progress = 0, this.installedPackId});

  final VoicePackState state;

  /// 0..1 while downloading.
  final double progress;
  final String? installedPackId;

  bool get installed => installedPackId != null;
}

/// The outcome of a download or of opening a pack.
enum VoicePackResult {
  ok,

  /// The account is not Premium (server 403): the Premium screen opens.
  premiumRequired,

  /// Premium, but on the weekly plan (server 403 "dubbing_plan_required"):
  /// Dublaj comes with the monthly, annual and lifetime plans.
  dubbingPlanRequired,

  /// No signed-in account, or the server refused its sign-in (401).
  signInRequired,

  /// Too many key requests (429): try again later.
  rateLimited,

  /// Network, storage or a file that did not match the catalog.
  failed,
}

/// The "Dublaj dili" to list and download in, among [languages] (the voice
/// catalog's, in its order): the one the user picked or last downloaded
/// ([saved]), else the app's language (Turkish in a Turkish app, Arabic in an
/// Arabic one), else the translation's target language, else Turkish; the catalog's first language when it has none of these, null
/// when it has no packs.
String? chooseDubbingLanguage(
  List<String> languages, {
  String? saved,
  String? targetLanguage,
  String? appLanguage,
}) {
  for (final code in [saved, appLanguage, targetLanguage, 'tr']) {
    final base = code?.split(RegExp('[-_]')).first.toLowerCase();
    if (base != null && languages.contains(base)) return base;
  }
  return languages.firstOrNull;
}

/// The device side of [VoicePackService]: the folder and the key store are the
/// platform's (Android noBackupFilesDir + Keystore, iOS Application Support +
/// Keychain), so is opening a pack for the player.
abstract class VoicePackNative {
  Future<Directory> storageDirectory();
  Future<void> storeKey(String packId, String keyBase64);
  Future<bool> hasKey(String packId);

  /// [packId] null: every key.
  Future<void> deleteKey(String? packId);

  /// The pack the player uses (null: none) and the mode it plays in: the
  /// native side follows the mode chosen here, whatever it read from its own
  /// settings. True when the pack opened.
  /// [save]: the user chose [mode]; it is kept as their choice. Otherwise it
  /// is only used (the default for a pack on the phone).
  Future<bool> setVoicePack(
    String? packId, {
    DubbingMode mode = DubbingMode.subtitle,
    bool save = false,
  });
}

class _ChannelVoicePackNative implements VoicePackNative {
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  @override
  Future<Directory> storageDirectory() async {
    final path = await _channel.invokeMethod<String>('voiceStorageDirectory');
    if (path == null || path.isEmpty) {
      throw StateError('Dublaj klasörü açılamadı.');
    }
    return Directory(path);
  }

  @override
  Future<void> storeKey(String packId, String keyBase64) =>
      _channel.invokeMethod<bool>('storeVoiceKey', {
        'packId': packId,
        'key': keyBase64,
      });

  @override
  Future<bool> hasKey(String packId) async =>
      await _channel.invokeMethod<bool>('hasVoiceKey', {'packId': packId}) ==
      true;

  @override
  Future<void> deleteKey(String? packId) =>
      _channel.invokeMethod<bool>('deleteVoiceKey', {'packId': packId});

  @override
  Future<bool> setVoicePack(
    String? packId, {
    DubbingMode mode = DubbingMode.subtitle,
    bool save = false,
  }) async =>
      await _channel.invokeMethod<bool>('setVoicePack', {
        'packId': packId,
        'mode': mode.id,
        'save': save,
      }) ==
      true;
}

/// Dublaj packs: the voice catalog, downloads checked file by file against it,
/// the pack key from the server, and what the player uses
/// (docs/seslendirme/guvenli-paket.tr.md, "İstemci"). One implementation for
/// both platforms; the key store, decryption and playback are native.
class VoicePackService extends ChangeNotifier {
  VoicePackService._({
    required Uri baseUri,
    required Future<String> Function() appCheckToken,
    required Future<String?> Function({bool force}) idToken,
    required VoicePackNative native,
    required bool Function() premium,
    DateTime Function()? now,
    Future<String> Function()? appBuild,
    Future<String?> Function()? anonymousCustomer,
  }) : _anonymousCustomer = anonymousCustomer,
       _baseUri = baseUri,
       _appCheckToken = appCheckToken,
       _idToken = idToken,
       _native = native,
       _premium = premium,
       _now = now ?? DateTime.now,
       _appBuild = appBuild;

  /// Signed out: the anonymous RevenueCat customer a plan may have been bought
  /// with ([AccessService.anonymousCustomerId]); the key server takes it for
  /// voice packs.
  final Future<String?> Function()? _anonymousCustomer;

  /// This app's build: a new build checks the catalog at once (as the game
  /// catalog does), so packs updated with the app reach users that day.
  final Future<String> Function()? _appBuild;

  static final instance = VoicePackService._(
    baseUri: Uri.parse(baseUrl),
    appCheckToken: GameCatalogAccess.token,
    idToken: _firebaseIdToken,
    native: _ChannelVoicePackNative(),
    appBuild: () async => (await AppInformation.load()).build,
    anonymousCustomer: () => AccessService.instance.anonymousCustomerId(),
    // Dublaj needs Premium on a monthly or longer plan; while the store has not
    // said which plan, Premium is enough here (the key server checks the plan).
    premium: () {
      final access = AccessService.instance;
      return access.status.premium &&
          (!access.dubbingPlanKnown || access.dubbingPlan);
    },
  ).._watchAccess();

  @visibleForTesting
  factory VoicePackService.testing({
    required Uri baseUri,
    required VoicePackNative native,
    Future<String> Function()? appCheckToken,
    Future<String?> Function({bool force})? idToken,
    bool Function()? premium,
    DateTime Function()? now,
    Future<String> Function()? appBuild,
    Future<String?> Function()? anonymousCustomer,
  }) => VoicePackService._(
    baseUri: baseUri,
    appCheckToken: appCheckToken ?? () async => 'test-app-check-token',
    idToken: idToken ?? ({bool force = false}) async => 'test-id-token',
    native: native,
    premium: premium ?? () => true,
    now: now,
    appBuild: appBuild,
    anonymousCustomer: anonymousCustomer,
  );

  static const baseUrl = String.fromEnvironment(
    'VOICE_CATALOG_BASE_URL',
    defaultValue:
        'https://YOUR_CATALOG_HOST',
  );
  static const maxCatalogBytes = 512 * 1024;
  static const maxFileBytes = 32 * 1024 * 1024;
  static const catalogFreshness = Duration(hours: 6);
  static const downloadAttempts = 3;

  static Future<String?> _firebaseIdToken({bool force = false}) async =>
      FirebaseAuth.instance.currentUser?.getIdToken(force);

  final Uri _baseUri;
  final Future<String> Function() _appCheckToken;
  final Future<String?> Function({bool force}) _idToken;
  final VoicePackNative _native;
  final bool Function() _premium;
  final DateTime Function() _now;

  List<VoicePackInfo> _packs = const [];
  DateTime? _catalogCheckedAt;
  Future<void>? _refreshing;
  Directory? _root;

  /// packId -> progress (0..1) while downloading.
  final _downloads = <String, double>{};
  final _downloadRuns = <String, Future<VoicePackResult>>{};

  /// game.lang -> the packId on this device (complete).
  Map<String, String> _installed = const {};
  bool _installedRead = false;

  List<VoicePackInfo> get packs => _packs;

  /// Each language the catalog has dubbing in, in its order.
  List<String> get languages => {for (final pack in _packs) pack.lang}.toList();

  /// The dubbing language the user picked or downloaded last, kept in the
  /// voice folder ([selectLanguage]); null before either.
  String? _savedLanguage;

  /// The language of the pack completed last on this device: downloads made
  /// before the choice was kept count as the last download.
  String? _newestInstalledLanguage;

  /// The user's dubbing language so far ([chooseDubbingLanguage]'s `saved`).
  String? get savedLanguage => _savedLanguage ?? _newestInstalledLanguage;

  /// The "Dublaj dili" the Dublaj tab lists and downloads in.
  String? dubbingLanguage({String? targetLanguage, String? appLanguage}) =>
      chooseDubbingLanguage(
        languages,
        saved: savedLanguage,
        targetLanguage: targetLanguage,
        appLanguage: appLanguage,
      );

  /// Tests: the saved dubbing language as if read.
  @visibleForTesting
  set debugSavedLanguage(String? lang) {
    _savedLanguage = lang;
    _newestInstalledLanguage = null;
    notifyListeners();
  }

  File _languageFile(Directory root) =>
      File('${root.path}/dubbing-language.txt');

  /// Keeps [lang] as the dubbing language (picked in the Dublaj tab, or that of
  /// a download). Not being able to write it only loses it after a restart.
  Future<void> selectLanguage(String lang) async {
    if (_savedLanguage == lang) return;
    _savedLanguage = lang;
    notifyListeners();
    try {
      await _languageFile(await _storage()).writeAsString(lang, flush: true);
    } catch (error) {
      debugPrint('Dublaj dili kaydedilemedi: ${error.runtimeType}');
    }
  }

  /// Tests: the catalog as if read.
  @visibleForTesting
  set debugPacks(List<VoicePackInfo> packs) {
    _packs = packs;
    notifyListeners();
  }

  /// The catalog has dubbing in [lang] (for any game).
  bool offersLanguage(String lang) => _packs.any((pack) => pack.lang == lang);

  static String _key(String game, String lang) => '$game.$lang';

  /// The catalog's pack of [game] in [lang]; null when it has none.
  VoicePackInfo? packFor(String game, String lang) {
    for (final pack in _packs) {
      if (pack.game == game && pack.lang == lang) return pack;
    }
    return null;
  }

  bool hasPack(String game, String lang) => packFor(game, lang) != null;

  VoicePackStatus statusFor(String game, String lang) {
    final current = packFor(game, lang);
    final installed = _installed[_key(game, lang)];
    final progress = current == null ? null : _downloads[current.packId];
    if (progress != null) {
      return VoicePackStatus(
        VoicePackState.downloading,
        progress: progress,
        installedPackId: installed,
      );
    }
    if (installed == null) return const VoicePackStatus(VoicePackState.none);
    if (current != null && current.packId != installed) {
      return VoicePackStatus(
        VoicePackState.outdated,
        installedPackId: installed,
      );
    }
    return VoicePackStatus(VoicePackState.ready, installedPackId: installed);
  }

  Future<Directory> _storage() async {
    final root = _root ??= await _native.storageDirectory();
    if (!root.existsSync()) await root.create(recursive: true);
    return root;
  }

  File _catalogFile(Directory root) => File('${root.path}/voice-catalog.json');

  /// The last catalog on this device, then the server's when it is older than
  /// [catalogFreshness] (or [force]). Errors leave the last catalog in place.
  Future<void> refresh({bool force = false}) {
    return _refreshing ??= _refresh(force).whenComplete(() {
      _refreshing = null;
    });
  }

  Future<void> _refresh(bool force) async {
    final root = await _storage();
    if (!_installedRead) {
      await _readInstalled(root);
      notifyListeners();
    }
    _accessChanged();
    final file = _catalogFile(root);
    if (_packs.isEmpty && file.existsSync()) {
      try {
        _packs = parseCatalog(await file.readAsString());
        _catalogCheckedAt ??= file.lastModifiedSync();
        notifyListeners();
      } on FormatException {
        // A damaged copy is replaced by the server's.
      }
    }
    final checked = _catalogCheckedAt;
    final buildFile = File('${root.path}/voice-catalog-build.txt');
    final build = await _currentBuild();
    final newBuild =
        build != null &&
        (!buildFile.existsSync() || buildFile.readAsStringSync() != build);
    if (!force &&
        !newBuild &&
        checked != null &&
        _now().difference(checked) < catalogFreshness &&
        _packs.isNotEmpty) {
      return;
    }
    try {
      final bytes = await _get(
        _baseUri.resolve('voice-catalog.json'),
        maxCatalogBytes,
      );
      final text = utf8.decode(bytes);
      _packs = parseCatalog(text);
      _catalogCheckedAt = _now();
      await file.writeAsString(text, flush: true);
      if (build != null) await buildFile.writeAsString(build, flush: true);
      notifyListeners();
    } catch (error) {
      debugPrint('Dublaj kataloğu yenilenemedi: ${error.runtimeType}');
    }
  }

  Future<String?> _currentBuild() async {
    final read = _appBuild;
    if (read == null) return null;
    try {
      final build = (await read()).trim();
      return build.isEmpty ? null : build;
    } catch (_) {
      return null;
    }
  }

  /// voice-catalog.json (schemaVersion 1); entries that are not usable voice
  /// packs are skipped. [FormatException] when it is not such a catalog.
  static List<VoicePackInfo> parseCatalog(String json) {
    final Object? root;
    try {
      root = jsonDecode(json);
    } on FormatException {
      rethrow;
    }
    if (root is! Map || root['schemaVersion'] != 1 || root['packs'] is! List) {
      throw const FormatException('Dublaj kataloğu geçersiz.');
    }
    return List.unmodifiable(
      (root['packs'] as List).map(VoicePackInfo.fromJson).nonNulls,
    );
  }

  Future<void> _readInstalled(Directory root) async {
    final installed = <String, String>{};
    DateTime? newest;
    if (root.existsSync()) {
      await for (final entry in root.list(followLinks: false)) {
        if (entry is! Directory) continue;
        final packId = entry.path.split(Platform.pathSeparator).last;
        final pair = VoicePackInfo.gameAndLang(packId);
        final marker = File('${entry.path}/.complete');
        if (pair == null || !marker.existsSync()) continue;
        installed[_key(pair.$1, pair.$2)] = packId;
        final completed = marker.lastModifiedSync();
        if (newest == null || completed.isAfter(newest)) {
          newest = completed;
          _newestInstalledLanguage = pair.$2;
        }
      }
    }
    final languageFile = _languageFile(root);
    if (_savedLanguage == null && languageFile.existsSync()) {
      final saved = languageFile.readAsStringSync().trim();
      if (RegExp(r'^[a-z]{2,8}$').hasMatch(saved)) _savedLanguage = saved;
    }
    _installed = installed;
    _installedRead = true;
  }

  /// Downloads [pack]: its key first (so a non-Premium account downloads
  /// nothing), then each file, checked against the catalog's SHA-256; a file
  /// that does not match is deleted and fetched again. The older pack of the
  /// same game and language is deleted when this one is complete.
  Future<VoicePackResult> download(VoicePackInfo pack) =>
      _downloadRuns[pack.packId] ??= _download(pack).whenComplete(() {
        _downloadRuns.remove(pack.packId);
        _downloads.remove(pack.packId);
        notifyListeners();
      });

  Future<VoicePackResult> _download(VoicePackInfo pack) async {
    _downloads[pack.packId] = 0;
    notifyListeners();
    final key = await _fetchKey(pack.packId);
    if (key != VoicePackResult.ok) return key;
    final root = await _storage();
    final dir = Directory('${root.path}/${pack.packId}');
    await dir.create(recursive: true);
    var done = 0;
    for (final file in pack.files) {
      final target = File('${dir.path}/${file.name}');
      if (!await _matches(target, file)) {
        var saved = false;
        for (
          var attempt = 1;
          attempt <= downloadAttempts && !saved;
          attempt++
        ) {
          try {
            await _fetchFile(file, target, (received) {
              _downloads[pack.packId] = (done + received) / pack.totalBytes;
              notifyListeners();
            });
            saved = true;
          } catch (error) {
            debugPrint(
              'Dublaj dosyası indirilemedi (${file.name}, deneme '
              '$attempt): ${error.runtimeType}',
            );
            if (attempt < downloadAttempts) {
              await Future<void>.delayed(Duration(seconds: attempt * 2));
            }
          }
        }
        if (!saved) return VoicePackResult.failed;
      }
      done += file.bytes;
      _downloads[pack.packId] = done / pack.totalBytes;
      notifyListeners();
    }
    await File('${dir.path}/.complete').writeAsString(pack.packId, flush: true);
    final key2 = _key(pack.game, pack.lang);
    final previous = _installed[key2];
    _installed = {..._installed, key2: pack.packId};
    if (previous != null && previous != pack.packId) {
      await _deletePackFiles(previous);
    }
    await selectLanguage(pack.lang);
    return VoicePackResult.ok;
  }

  /// Whether [target] already holds [file] (a download resumed after the app
  /// was closed checks what it has instead of fetching it again).
  Future<bool> _matches(File target, VoicePackFile file) async {
    if (!target.existsSync() || await target.length() != file.bytes) {
      return false;
    }
    final digest = await crypto.sha256.bind(target.openRead()).first;
    return digest.toString() == file.sha256;
  }

  Future<void> _fetchFile(
    VoicePackFile file,
    File target,
    void Function(int received) onProgress,
  ) async {
    final partial = File('${target.path}.download');
    final client = HttpClient()
      ..connectionTimeout = const Duration(seconds: 15);
    try {
      final token = await _appCheckToken().timeout(const Duration(seconds: 15));
      final request = await client
          .getUrl(_baseUri.resolve(file.path))
          .timeout(const Duration(seconds: 30));
      // Never forward attestation tokens through a redirect.
      request.followRedirects = false;
      request.headers.set('X-Firebase-AppCheck', token);
      request.headers.set(HttpHeaders.acceptEncodingHeader, 'identity');
      final response = await request.close().timeout(
        const Duration(seconds: 30),
      );
      if (response.statusCode != HttpStatus.ok ||
          (response.contentLength >= 0 &&
              response.contentLength != file.bytes)) {
        throw HttpException('HTTP ${response.statusCode}');
      }
      final sink = partial.openWrite();
      final digestSink = _DigestSink();
      final hasher = crypto.sha256.startChunkedConversion(digestSink);
      var received = 0;
      try {
        await for (final chunk in response.timeout(
          const Duration(seconds: 60),
        )) {
          received += chunk.length;
          if (received > file.bytes) {
            throw const FormatException('Dublaj dosyası beklenenden büyük.');
          }
          hasher.add(chunk);
          sink.add(chunk);
          onProgress(received);
        }
      } finally {
        await sink.close();
      }
      hasher.close();
      if (received != file.bytes ||
          digestSink.value.toString() != file.sha256) {
        throw const FormatException('Dublaj dosyası doğrulanamadı.');
      }
      await partial.rename(target.path);
    } catch (_) {
      if (partial.existsSync()) await partial.delete();
      rethrow;
    } finally {
      client.close(force: true);
    }
  }

  /// POST /keys: the pack key, kept by the platform's key store.
  Future<VoicePackResult> _fetchKey(String packId) async {
    if (await _native.hasKey(packId)) return VoicePackResult.ok;
    for (final force in [false, true]) {
      final idToken = await _idToken(force: force);
      String? customer;
      if (idToken == null || idToken.isEmpty) {
        // Signed out: a plan bought without signing in is the anonymous
        // customer's.
        customer = await _anonymousCustomer?.call();
        if (customer == null) return VoicePackResult.signInRequired;
      }
      final client = HttpClient()
        ..connectionTimeout = const Duration(seconds: 15);
      try {
        final appCheck = await _appCheckToken().timeout(
          const Duration(seconds: 15),
        );
        final request = await client
            .postUrl(_baseUri.resolve('keys'))
            .timeout(const Duration(seconds: 30));
        request.followRedirects = false;
        request.headers.set('X-Firebase-AppCheck', appCheck);
        if (customer == null) {
          request.headers.set(
            HttpHeaders.authorizationHeader,
            'Bearer $idToken',
          );
        }
        request.headers.contentType = ContentType.json;
        request.write(jsonEncode({'packId': packId, 'customer': ?customer}));
        final response = await request.close().timeout(
          const Duration(seconds: 30),
        );
        final body = await utf8.decoder
            .bind(response)
            .join()
            .timeout(const Duration(seconds: 30));
        switch (response.statusCode) {
          case HttpStatus.ok:
            final decoded = jsonDecode(body);
            final key = decoded is Map ? decoded['key'] : null;
            if (key is! String || base64.decode(key).length != 32) {
              return VoicePackResult.failed;
            }
            await _native.storeKey(packId, key);
            return VoicePackResult.ok;
          case HttpStatus.unauthorized:
            // An expired sign-in is refreshed once.
            if (!force && customer == null) continue;
            return VoicePackResult.signInRequired;
          case HttpStatus.forbidden:
            await forgetAll();
            final decoded = _jsonOrNull(body);
            return decoded is Map && decoded['error'] == 'dubbing_plan_required'
                ? VoicePackResult.dubbingPlanRequired
                : VoicePackResult.premiumRequired;
          case HttpStatus.tooManyRequests:
            return VoicePackResult.rateLimited;
          default:
            return VoicePackResult.failed;
        }
      } catch (error) {
        debugPrint('Dublaj anahtarı alınamadı: ${error.runtimeType}');
        return VoicePackResult.failed;
      } finally {
        client.close(force: true);
      }
    }
    return VoicePackResult.failed;
  }

  /// The voice folder; the dubbing samples keep theirs in it (`samples`).
  Future<Directory> storage() => _storage();

  /// An unencrypted file of the server ([path] relative to it) that needs no
  /// Premium or account: the dubbing samples ([VoiceSampleService]).
  Future<Uint8List> fetchPublic(String path, int limit) =>
      _get(_baseUri.resolve(path), limit);

  Future<Uint8List> _get(Uri uri, int limit) async {
    final token = await _appCheckToken().timeout(const Duration(seconds: 15));
    final client = HttpClient()
      ..connectionTimeout = const Duration(seconds: 15);
    try {
      final request = await client
          .getUrl(uri)
          .timeout(const Duration(seconds: 30));
      request.followRedirects = false;
      request.headers.set('X-Firebase-AppCheck', token);
      final response = await request.close().timeout(
        const Duration(seconds: 30),
      );
      if (response.statusCode != HttpStatus.ok ||
          response.contentLength > limit) {
        throw HttpException('HTTP ${response.statusCode}');
      }
      final builder = BytesBuilder(copy: false);
      await for (final chunk in response.timeout(const Duration(seconds: 30))) {
        if (builder.length + chunk.length > limit) {
          throw const FormatException('Dublaj kataloğu çok büyük.');
        }
        builder.add(chunk);
      }
      return builder.takeBytes();
    } finally {
      client.close(force: true);
    }
  }

  /// Deletes [game]'s pack in [lang] and its key.
  Future<void> delete(String game, String lang) async {
    final packId = _installed[_key(game, lang)];
    if (packId == null) return;
    _installed = {..._installed}..remove(_key(game, lang));
    await _deletePackFiles(packId);
    notifyListeners();
  }

  Future<void> _deletePackFiles(String packId) async {
    await _native.deleteKey(packId);
    final root = await _storage();
    final dir = Directory('${root.path}/$packId');
    if (dir.existsSync()) await dir.delete(recursive: true);
  }

  /// Premium ended or the server refused the key: every key and pack goes.
  Future<void> forgetAll() async {
    final packIds = _installed.values.toList();
    _installed = const {};
    await _native.deleteKey(null);
    final root = await _storage();
    for (final packId in packIds) {
      final dir = Directory('${root.path}/$packId');
      if (dir.existsSync()) await dir.delete(recursive: true);
    }
    // Half-finished downloads too.
    if (root.existsSync()) {
      await for (final entry in root.list(followLinks: false)) {
        final name = entry.path.split(Platform.pathSeparator).last;
        if (entry is Directory && VoicePackInfo.isValidPackId(name)) {
          await entry.delete(recursive: true);
        }
      }
    }
    await _native.setVoicePack(null);
    notifyListeners();
  }

  /// The pack the player uses for [game] in [lang] while [mode] speaks: the
  /// one on this device whose key is kept (fetched again if it is not). False
  /// when none is ready: lines are then shown and silent.
  Future<bool> activate(
    String? game,
    String lang,
    DubbingMode mode, {
    bool save = false,
  }) async {
    if (!turkishVoiceAvailable || game == null || !mode.speaks) {
      await _native.setVoicePack(null, mode: mode, save: save);
      return false;
    }
    final root = await _storage();
    if (!_installedRead) await _readInstalled(root);
    final packId = _installed[_key(game, lang)];
    if (packId == null || !_premium()) {
      await _native.setVoicePack(null, mode: mode, save: save);
      return false;
    }
    if (await _fetchKey(packId) != VoicePackResult.ok) {
      await _native.setVoicePack(null, mode: mode, save: save);
      return false;
    }
    return _native.setVoicePack(packId, mode: mode, save: save);
  }

  AccessService? _access;

  void _watchAccess() {
    final access = _access = AccessService.instance;
    access.addListener(_accessChanged);
  }

  void _accessChanged() {
    final access = _access;
    // Only losing Premium deletes packs; the dubbing plan is read from the
    // store's kept answer, which may be behind (and the key server checks it).
    if (access == null || !access.statusConfirmed || access.status.premium) {
      return;
    }
    if (_installed.isEmpty && _downloads.isEmpty) return;
    unawaited(forgetAll());
  }
}

Object? _jsonOrNull(String body) {
  try {
    return jsonDecode(body);
  } on FormatException {
    return null;
  }
}

class _DigestSink implements Sink<crypto.Digest> {
  late crypto.Digest value;

  @override
  void add(crypto.Digest data) => value = data;

  @override
  void close() {}
}
