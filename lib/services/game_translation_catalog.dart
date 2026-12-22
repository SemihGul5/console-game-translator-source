import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:crypto/crypto.dart' as crypto;
import 'package:firebase_auth/firebase_auth.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../models/game_catalog_entry.dart';
import 'access_service.dart';
import 'app_links.dart';
import 'game_catalog_access.dart';
import 'game_catalog_cache.dart';
import 'game_translation_pack.dart';

/// Why the server would not give a game translation pack (see [GamePackAccessException]).
enum GamePackAccess {
  /// No account or Premium phone was sent, or the sign-in has expired.
  signInRequired,

  /// Signed out: only Premium bought on this phone counts (the trial goes by the account).
  premiumRequired,

  /// The account has neither Premium nor an unused or running trial.
  accessRequired,
}

/// The pack server refused the download: the caller is not entitled to game packs.
class GamePackAccessException implements Exception {
  const GamePackAccessException(this.reason);

  final GamePackAccess reason;

  @override
  String toString() => 'GamePackAccessException(${reason.name})';
}

/// Headers naming who downloads a game pack: the Firebase ID token, or signed
/// out the anonymous RevenueCat customer a Premium plan was bought with; null
/// when there is neither. [force] refreshes an expired ID token.
typedef GamePackIdentity = Future<Map<String, String>?> Function({bool force});

/// Loads the last server catalog immediately, then refreshes it separately.
/// The production bundle contains no games; test bundles may provide fixtures.
/// Packs are authenticated, verified and cached by content hash across launches.
class GameTranslationCatalog {
  factory GameTranslationCatalog() => _shared;

  GameTranslationCatalog._({
    required this.catalogUri,
    required AssetBundle bundle,
    required Future<String> Function() token,
    required GameCatalogCache cache,
    DateTime Function()? now,
    Future<String> Function()? appBuild,
    GamePackIdentity? packIdentity,
    this.allowLoopbackHttp = false,
  }) : _bundle = bundle,
       _token = token,
       _packIdentity = packIdentity,
       _cache = cache,
       _now = now ?? DateTime.now,
       _appBuild = appBuild;

  @visibleForTesting
  factory GameTranslationCatalog.testing({
    required Uri catalogUri,
    required Future<Directory?> Function() cacheDirectory,
    AssetBundle? bundle,
    Future<String> Function()? token,
    DateTime Function()? now,
    Future<String> Function()? appBuild,
    GamePackIdentity? packIdentity,
  }) => GameTranslationCatalog._(
    catalogUri: catalogUri,
    bundle: bundle ?? rootBundle,
    token: token ?? () async => 'test-app-check-token',
    now: now,
    appBuild: appBuild,
    packIdentity: packIdentity,
    cache: GameCatalogCache(catalogUri.toString(), directory: cacheDirectory),
    allowLoopbackHttp: true,
  );

  static const catalogUrl = String.fromEnvironment(
    'GAME_CATALOG_URL',
    defaultValue:
        'https://YOUR_CATALOG_HOST/catalog.json',
  );
  static const maxManifestBytes = 512 * 1024;
  static const catalogFreshness = Duration(hours: 6);

  /// An automatic check that failed is tried again after this (opening the
  /// app or coming back to it), not on every return.
  static const automaticRetry = Duration(minutes: 30);
  static const manualRefreshCooldown = Duration(seconds: 30);
  static const maxPackBytes = 25 * 1024 * 1024;
  static const maxExpandedPackBytes = 64 * 1024 * 1024;
  static const maxCoverBytes = 5 * 1024 * 1024;
  static const maxFontBytes = 2 * 1024 * 1024;
  static const _catalogAsset = 'assets/games/catalog.json';
  static final _shared = GameTranslationCatalog._(
    appBuild: () async => (await AppInformation.load()).build,
    catalogUri: Uri.parse(catalogUrl),
    bundle: rootBundle,
    token: GameCatalogAccess.token,
    packIdentity: _signedInOrPremiumPhone,
    cache: GameCatalogCache(catalogUrl),
  );

  static Future<Map<String, String>?> _signedInOrPremiumPhone({
    bool force = false,
  }) async {
    try {
      final token = await FirebaseAuth.instance.currentUser?.getIdToken(force);
      if (token != null && token.isNotEmpty) {
        return {HttpHeaders.authorizationHeader: 'Bearer $token'};
      }
    } catch (_) {
      // No Firebase on this host, or the token could not be refreshed.
    }
    final customer = await AccessService.instance.anonymousCustomerId();
    return customer == null ? null : {'X-RevenueCat-Customer': customer};
  }

  static final _digest = RegExp(r'^[a-f0-9]{64}$');

  /// The first iOS release shows no Game Library covers (they are publishers'
  /// artwork; App Store 5.2.1): on iOS they are neither downloaded nor shown,
  /// and covers cached by earlier builds are deleted. Android is unchanged.
  static bool get coversEnabled => defaultTargetPlatform != TargetPlatform.iOS;

  final Uri catalogUri;
  final bool allowLoopbackHttp;
  final AssetBundle _bundle;
  final Future<String> Function() _token;
  final GamePackIdentity? _packIdentity;
  final GameCatalogCache _cache;
  final DateTime Function() _now;
  final _dataLoads = <String, Future<String>>{};
  final _fileLoads = <String, Future<String?>>{};
  final _coverLoads = <String, Future<Uint8List?>>{};
  final _fontLoads = <String, Future<Uint8List>>{};
  final _downloadedPackKeys = <String>{};
  final _packDeletions = <String, Future<void>>{};
  final _downloadingPacks = ValueNotifier<Set<String>>(const {});
  final _downloadProgress = ValueNotifier<Map<String, double>>(const {});
  final _downloadedPacks = ValueNotifier<Set<String>>(const {});
  final _packStatusEpochs = <String, int>{};

  /// Network transfers only; loading a local pack or native indexes isn't a download.
  ValueListenable<Set<String>> get downloadingPacks => _downloadingPacks;

  /// The part of each [downloadingPacks] transfer that arrived, 0..1 by
  /// `contentKey`; a pack is missing until its first bytes arrive.
  ValueListenable<Map<String, double>> get downloadProgress =>
      _downloadProgress;
  ValueListenable<Set<String>> get downloadedPacks => _downloadedPacks;

  void _markDownloaded(GameCatalogEntry game) {
    _downloadedPackKeys.add(game.contentKey);
    _packStatusEpochs.update(game.id, (value) => value + 1, ifAbsent: () => 1);
    if (!_downloadedPacks.value.contains(game.contentKey)) {
      _downloadedPacks.value = {..._downloadedPacks.value, game.contentKey};
    }
  }

  /// Restore badges from local file metadata, without loading any translations.
  Future<void> refreshDownloadedPacks(Iterable<GameCatalogEntry> values) async {
    final games = values.toList();
    final epochs = {
      for (final game in games) game.id: _packStatusEpochs[game.id] ?? 0,
    };
    final present = await Future.wait(
      games.map((game) async {
        if (_downloadedPackKeys.contains(game.contentKey)) return true;
        if (!_digest.hasMatch(game.sha256) || game.bytes <= 0) return false;
        return await _cache.contains(_packCacheName(game), game.bytes) ||
            !game.isCompressedPack &&
                await _cache.contains('pack-${game.sha256}.jsonl', game.bytes);
      }),
    );
    final next = {..._downloadedPacks.value};
    for (var i = 0; i < games.length; i++) {
      final game = games[i];
      // A download or deletion completed while file metadata was being read.
      if ((_packStatusEpochs[game.id] ?? 0) != epochs[game.id] ||
          _packDeletions.containsKey(game.id))
        continue;
      if (present[i]) {
        next.add(game.contentKey);
      } else {
        next.remove(game.contentKey);
      }
    }
    if (!setEquals(next, _downloadedPacks.value)) _downloadedPacks.value = next;
  }

  Future<List<GameCatalogEntry>>? _bootstrap;
  Future<List<GameCatalogEntry>>? _refreshing;
  Future<List<GameCatalogEntry>>? _manualRefreshing;
  List<GameCatalogEntry> _bundled = const [];
  List<GameCatalogEntry>? _catalog;
  DateTime? _lastAutomaticAttempt;
  DateTime? _lastCatalogCheck;

  /// The app build that made the last check: a new build checks at once, so a
  /// game translation updated together with the app reaches its users the day
  /// they update, not up to [catalogFreshness] later (Semih, 18 Dec).
  final Future<String> Function()? _appBuild;
  String? _checkedBuild;
  DateTime? _lastManualRefresh;

  Duration get manualRefreshRemaining {
    if (_lastManualRefresh == null) return Duration.zero;
    final elapsed = _now().difference(_lastManualRefresh!);
    if (elapsed.isNegative || elapsed >= manualRefreshCooldown) {
      return Duration.zero;
    }
    return manualRefreshCooldown - elapsed;
  }

  String? _build;

  /// This app's build number; null when unknown (tests, a platform error).
  Future<String?> _currentBuild() async {
    if (_build != null) return _build;
    final read = _appBuild;
    if (read == null) return null;
    try {
      final build = (await read()).trim();
      return build.isEmpty ? null : _build = build;
    } catch (_) {
      return null;
    }
  }

  Future<List<GameCatalogEntry>> loadCatalog() =>
      _catalog != null ? Future.value(_catalog!) : _bootstrap ??= _loadLocal();

  Future<List<GameCatalogEntry>> _loadLocal() async {
    final decoded = jsonDecode(await _bundle.loadString(_catalogAsset));
    if (decoded is! List) {
      throw const FormatException('Oyun kataloğu bir liste değil.');
    }
    _bundled = _parseEntries(decoded, remote: false);
    if (!coversEnabled) {
      await _cache.removeWhere((name) => name.startsWith('cover-'));
    }
    final manualCheck = await _cache.read('catalog-manual-refresh-at.txt', 64);
    if (manualCheck != null) {
      _lastManualRefresh = DateTime.tryParse(
        utf8.decode(manualCheck, allowMalformed: true),
      );
    }
    try {
      final saved = await _cache.read('catalog.json', maxManifestBytes);
      if (saved != null) {
        final entries = _parseRemote(utf8.decode(saved));
        final check = await _cache.read('catalog-checked-at.txt', 64);
        if (check != null) {
          _lastCatalogCheck = DateTime.tryParse(
            utf8.decode(check, allowMalformed: true),
          );
        }
        final build = await _cache.read('catalog-checked-build.txt', 64);
        if (build != null) {
          _checkedBuild = utf8.decode(build, allowMalformed: true);
        }
        return _catalog = entries;
      }
    } on FormatException {
      // A damaged cache must not hide the packaged game library.
    }
    return _catalog = _bundled;
  }

  Future<List<GameCatalogEntry>> refresh({bool force = false}) async {
    await loadCatalog();
    if (_refreshing != null) return _refreshing!;
    // Reuse a recent disk cache even after restarting the app. Future timestamps
    // are ignored so a device clock change cannot freeze catalog updates.
    final age = _lastCatalogCheck == null
        ? null
        : _now().difference(_lastCatalogCheck!);
    final build = await _currentBuild();
    final newBuild = build != null && build != _checkedBuild;
    if (!force &&
        !newBuild &&
        age != null &&
        !age.isNegative &&
        age < catalogFreshness) {
      return _catalog!;
    }
    // Restarting after a failed manual request must not bypass its cooldown
    // through the automatic startup check.
    if (!force && manualRefreshRemaining > Duration.zero) {
      throw GameCatalogRefreshCooldown(manualRefreshRemaining);
    }
    // Automatic attempts (opening the app, coming back to it) are spaced; only
    // explicit retries bypass it. The app may live in the background for days:
    // one attempt per process left it on an old catalog.
    final last = _lastAutomaticAttempt;
    if (!force &&
        last != null &&
        _now().difference(last) < automaticRetry &&
        !_now().isBefore(last)) {
      return _catalog!;
    }
    _lastAutomaticAttempt = _now();
    final operation = _fetchCatalog();
    _refreshing = operation;
    try {
      return await operation;
    } finally {
      _refreshing = null;
    }
  }

  /// Manual refreshes bypass freshness, but not the shared 30-second limit.
  /// Failed attempts also count; reopening the app does not reset the limit.
  Future<List<GameCatalogEntry>> refreshManually() async {
    await loadCatalog();
    if (_manualRefreshing != null) return _manualRefreshing!;
    if (_refreshing != null) return _refreshing!;
    final remaining = manualRefreshRemaining;
    if (remaining > Duration.zero) {
      throw GameCatalogRefreshCooldown(remaining);
    }
    _lastManualRefresh = _now().toUtc();
    final operation = _runManualRefresh();
    _manualRefreshing = operation;
    try {
      return await operation;
    } finally {
      _manualRefreshing = null;
    }
  }

  Future<List<GameCatalogEntry>> _runManualRefresh() async {
    await _cache.write(
      'catalog-manual-refresh-at.txt',
      Uint8List.fromList(utf8.encode(_lastManualRefresh!.toIso8601String())),
    );
    return refresh(force: true);
  }

  Future<List<GameCatalogEntry>> _fetchCatalog() async {
    // Keep the same cache namespace and old endpoint available during rollout.
    Uint8List? multilingual;
    if (!allowLoopbackHttp && catalogUri.path.endsWith('/catalog.json')) {
      // v3 also lists .json.gz packs; v2 and v1 remain for older deployments.
      for (final name in const ['catalog-v3.json', 'catalog-v2.json']) {
        try {
          multilingual = await _download(
            catalogUri.resolve(name),
            maxManifestBytes,
            const Duration(seconds: 15),
          );
          break;
        } on FormatException {
          // An older deployment can still supply its verified Turkish catalog.
        }
      }
    }
    final data =
        multilingual ??
        await _download(
          catalogUri,
          maxManifestBytes,
          const Duration(seconds: 15),
        );
    final entries = _parseRemote(utf8.decode(data));
    await _cache.write('catalog.json', data);
    _lastCatalogCheck = _now().toUtc();
    await _cache.write(
      'catalog-checked-at.txt',
      Uint8List.fromList(utf8.encode(_lastCatalogCheck!.toIso8601String())),
    );
    final build = await _currentBuild();
    if (build != null) {
      _checkedBuild = build;
      await _cache.write(
        'catalog-checked-build.txt',
        Uint8List.fromList(utf8.encode(build)),
      );
    }
    return _catalog = entries;
  }

  List<GameCatalogEntry> _parseRemote(String json) {
    final decoded = jsonDecode(json);
    if (decoded is! Map ||
        !const [1, 2, 3].contains(decoded['schemaVersion']) ||
        decoded['games'] is! List) {
      throw const FormatException('Oyun kataloğu kaydı geçersiz.');
    }
    if (decoded['schemaVersion'] == 1)
      return _parseEntries(decoded['games'] as List, remote: true);
    if (decoded['packs'] is! List ||
        decoded['languages'] is! List ||
        (decoded['games'] as List).length > 1000 ||
        (decoded['languages'] as List).length > 200) {
      throw const FormatException('Oyun kataloğu kaydı geçersiz.');
    }
    final games = <String, Map>{};
    final languages = <String, Map>{};
    for (final game in decoded['games'] as List) {
      if (game is! Map ||
          game['id'] is! String ||
          games.containsKey(game['id']))
        throw const FormatException('Oyun kataloğu kaydı geçersiz.');
      games[game['id'] as String] = game;
    }
    for (final language in decoded['languages'] as List) {
      if (language is! Map ||
          language['code'] is! String ||
          language['names'] is! Map ||
          language['nativeName'] is! String ||
          !const ['ltr', 'rtl'].contains(language['direction']) ||
          languages.containsKey(language['code']))
        throw const FormatException('Oyun kataloğu dil bilgileri geçersiz.');
      languages[language['code'] as String] = language;
    }
    final tuples = <String>{};
    return _parseEntries(
      (decoded['packs'] as List).map((pack) {
        if (pack is! Map ||
            games[pack['gameId']] == null ||
            languages[pack['targetLanguage']] == null ||
            !const [1, 2].contains(pack['formatVersion']) ||
            !tuples.add(
              '${pack['gameId']}:${pack['sourceLanguage']}:${pack['targetLanguage']}',
            ))
          throw const FormatException(
            'Oyun kataloğu paket bilgileri geçersiz.',
          );
        final language = languages[pack['targetLanguage']]!;
        return <String, dynamic>{
          ...Map<String, dynamic>.from(games[pack['gameId']]!),
          ...Map<String, dynamic>.from(pack),
          'targetLanguageName': language['names']['tr'] ?? '',
          'targetLanguageEnglishName': language['names']['en'] ?? '',
          'targetLanguageNativeName': language['nativeName'],
        };
      }).toList(),
      remote: true,
    );
  }

  List<GameCatalogEntry> _parseEntries(List values, {required bool remote}) {
    if (values.length > 1000) {
      throw const FormatException('Oyun kataloğu kaydı geçersiz.');
    }
    final ids = <String>{};
    final entries = <GameCatalogEntry>[];
    for (final item in values) {
      if (item is! Map) {
        throw const FormatException('Oyun kataloğu kaydı geçersiz.');
      }
      final value = Map<String, dynamic>.from(item);
      // Shipped metadata can point to a server pack without including its data.
      if (!remote &&
          value['file'] is String &&
          !(value['file'] as String).startsWith('assets/games/')) {
        value['file'] = _resolveUrl(value['file']).toString();
      }
      if (remote) {
        value['file'] = _resolveUrl(value['file']).toString();
        value['cover'] = _resolveUrl(value['cover']).toString();
        if (value['sha256'] is! String ||
            !_digest.hasMatch(value['sha256'] as String) ||
            value['coverSha256'] is! String ||
            !_digest.hasMatch(value['coverSha256'] as String) ||
            value['bytes'] is! int ||
            (value['bytes'] as int) <= 0 ||
            (value['bytes'] as int) > maxPackBytes) {
          throw const FormatException('Oyun kataloğu kaydı geçersiz.');
        }
      }
      final game = GameCatalogEntry.fromJson(value);
      if (!RegExp(r'^[a-z0-9][a-z0-9_-]{0,111}$').hasMatch(game.id) ||
          !RegExp(r'^[a-z0-9][a-z0-9_-]{0,95}$').hasMatch(game.gameId) ||
          !game.coverAspectRatio.isFinite ||
          game.coverAspectRatio < 0.25 ||
          game.coverAspectRatio > 4 ||
          game.name.length > 180 ||
          !RegExp(
            r'^[a-z]{2,3}(?:-[A-Za-z0-9]{2,8})?$',
          ).hasMatch(game.sourceLanguage) ||
          !RegExp(
            r'^[a-z]{2,3}(?:-[A-Za-z0-9]{2,8})?$',
          ).hasMatch(game.targetLanguage)) {
        throw const FormatException('Oyun kataloğu kaydı geçersiz.');
      }
      if (!ids.add(game.id)) {
        throw const FormatException('Oyun kataloğunda yinelenen ID var.');
      }
      entries.add(game);
    }
    return List.unmodifiable(entries);
  }

  Uri _resolveUrl(Object? path) {
    if (path is! String || path.trim().isEmpty) {
      throw const FormatException('Oyun kataloğu kaydı geçersiz.');
    }
    final uri = catalogUri.resolve(path);
    final secure =
        uri.scheme == 'https' ||
        allowLoopbackHttp &&
            uri.scheme == 'http' &&
            const ['127.0.0.1', 'localhost', '::1'].contains(uri.host);
    if (!secure ||
        uri.host != catalogUri.host ||
        uri.port != catalogUri.port ||
        uri.userInfo.isNotEmpty ||
        uri.hasFragment ||
        uri.hasQuery ||
        !uri.path.startsWith(catalogUri.resolve('.').path) ||
        uri.pathSegments.any((p) => p == '..' || p == '.')) {
      throw const FormatException('Oyun kataloğu kaydı geçersiz.');
    }
    return uri;
  }

  Future<String> loadJson(GameCatalogEntry game) async {
    final deleting = _packDeletions[game.id];
    if (deleting != null) await deleting;
    final pending = _dataLoads.putIfAbsent(
      game.contentKey,
      () => _loadJson(game),
    );
    try {
      return await pending;
    } catch (_) {
      if (identical(_dataLoads[game.contentKey], pending)) {
        _dataLoads.remove(game.contentKey);
      }
      rethrow;
    }
  }

  /// Native verifies and parses an already downloaded JSON directly.
  Future<String?> cachedJsonFile(GameCatalogEntry game) async {
    final deleting = _packDeletions[game.id];
    if (deleting != null) await deleting;
    if (!game.isRemote ||
        !(Uri.parse(game.file).path.endsWith('.json') ||
            game.isCompressedPack) ||
        !_digest.hasMatch(game.sha256) ||
        game.bytes <= 0)
      return null;
    return _cache.pathIfPresent(_packCacheName(game), game.bytes);
  }

  /// A `.json.gz` pack is downloaded, hash-checked and stored as-is; native
  /// code expands and parses it in one streaming pass. It is never decoded in
  /// Dart or sent over the platform channel, unlike the plain JSON path.
  Future<String?> downloadPackFile(GameCatalogEntry game) async {
    final deleting = _packDeletions[game.id];
    if (deleting != null) await deleting;
    if (!game.isRemote ||
        !game.isCompressedPack ||
        !_digest.hasMatch(game.sha256) ||
        game.bytes <= 0 ||
        game.bytes > maxPackBytes)
      return null;
    final pending = _fileLoads.putIfAbsent(
      game.contentKey,
      () => _downloadPackFile(game),
    );
    try {
      return await pending;
    } finally {
      if (identical(_fileLoads[game.contentKey], pending)) {
        _fileLoads.remove(game.contentKey);
      }
    }
  }

  /// Fetches the pack and tells how far it is ([downloadingPacks],
  /// [downloadProgress]).
  Future<Uint8List> _transferPack(GameCatalogEntry game) async {
    final key = game.contentKey;
    _downloadingPacks.value = {..._downloadingPacks.value, key};
    try {
      return await _download(
        Uri.parse(game.file),
        maxPackBytes,
        const Duration(seconds: 90),
        exactBytes: game.isCompressedPack,
        packAccess: true,
        onReceived: (received) {
          if (game.bytes <= 0) return;
          // Whole percents only, so a card is not rebuilt for every chunk.
          final share = (received * 100 ~/ game.bytes).clamp(0, 100) / 100;
          if (_downloadProgress.value[key] != share) {
            _downloadProgress.value = {..._downloadProgress.value, key: share};
          }
        },
      );
    } finally {
      _downloadProgress.value = {..._downloadProgress.value}..remove(key);
      _downloadingPacks.value = {..._downloadingPacks.value}..remove(key);
    }
  }

  Future<String?> _downloadPackFile(GameCatalogEntry game) async {
    final name = _packCacheName(game);
    final present = await _cache.pathIfPresent(name, game.bytes);
    if (present != null) {
      _markDownloaded(game);
      return present;
    }
    final bytes = await _transferPack(game);
    _verify(bytes, game.sha256);
    if (bytes.length != game.bytes) {
      throw const FormatException('Oyun çeviri dosyası doğrulanamadı.');
    }
    await _cache.write(name, bytes);
    final path = await _cache.pathIfPresent(name, game.bytes);
    if (path == null) {
      throw const FileSystemException('Oyun çeviri dosyası kaydedilemedi.');
    }
    _markDownloaded(game);
    return path;
  }

  String _packCacheName(GameCatalogEntry game) => game.isCompressedPack
      ? 'pack-${game.sha256}.json.gz'
      : 'pack-${game.sha256}.json';

  Future<Uint8List> loadFont(Map<String, dynamic> font) async {
    final hash = font['sha256'];
    final file = font['file'];
    final size = font['bytes'];
    if (hash is! String ||
        !_digest.hasMatch(hash) ||
        file is! String ||
        !RegExp(r'^fonts/[a-z0-9._-]+\.ttf$').hasMatch(file) ||
        size is! int ||
        size <= 0 ||
        size > maxFontBytes) {
      throw const FormatException('Oyun fontu kaydı geçersiz.');
    }
    final uri = _resolveUrl(file);
    final operation = _fontLoads.putIfAbsent(hash, () async {
      final cached = await _cache.read(
        'font-$hash.ttf',
        maxFontBytes,
        sha256: hash,
      );
      if (cached != null && cached.length == size) return cached;
      final bytes = await _download(
        uri,
        maxFontBytes,
        const Duration(seconds: 30),
      );
      _verify(bytes, hash);
      if (bytes.length != size) {
        throw const FormatException('Oyun fontu doğrulanamadı.');
      }
      await _cache.write('font-$hash.ttf', bytes);
      return bytes;
    });
    try {
      return await operation;
    } catch (_) {
      _fontLoads.remove(hash);
      rethrow;
    }
  }

  Future<String> _loadJson(GameCatalogEntry game) async {
    if (!game.isRemote) return _decodePack(await _asset(game.file), game);
    final cached = await _readCachedPack(game);
    if (cached != null) {
      final json = _decodePack(cached, game);
      _markDownloaded(game);
      return json;
    }
    for (final bundled in _bundled) {
      if (!bundled.isRemote &&
          bundled.id == game.id &&
          bundled.sha256 == game.sha256) {
        final bytes = await _asset(bundled.file);
        _verify(bytes, game.sha256);
        return _decodePack(bytes, game);
      }
    }
    final bytes = await _transferPack(game);
    _verify(bytes, game.sha256);
    if (bytes.length != game.bytes) {
      throw const FormatException('Oyun çeviri dosyası doğrulanamadı.');
    }
    final json = _decodePack(bytes, game);
    await _cache.write(_packCacheName(game), bytes);
    _markDownloaded(game);
    return json;
  }

  Future<Uint8List?> _readCachedPack(GameCatalogEntry game) async =>
      await _cache.read(
        _packCacheName(game),
        maxPackBytes,
        sha256: game.sha256,
      ) ??
      // Keep existing verified downloads usable during the server migration.
      await _cache.read(
        'pack-${game.sha256}.jsonl',
        maxPackBytes,
        sha256: game.sha256,
      );

  Future<bool> hasDownloadedPack(GameCatalogEntry game) async {
    if (_downloadedPackKeys.contains(game.contentKey)) return true;
    if (!_digest.hasMatch(game.sha256)) return false;
    if (game.isCompressedPack) {
      // Native verifies the hash when it reads the file; presence is enough here.
      if (!await _cache.contains(_packCacheName(game), game.bytes)) return false;
      _markDownloaded(game);
      return true;
    }
    final cached = await _readCachedPack(game);
    if (cached == null) return false;
    _markDownloaded(game);
    return true;
  }

  Future<void> deleteDownloadedPack(GameCatalogEntry game) async {
    final existing = _packDeletions[game.id];
    if (existing != null) return existing;
    final operation = _deletePackCopies(game);
    _packDeletions[game.id] = operation;
    try {
      await operation;
    } finally {
      if (identical(_packDeletions[game.id], operation)) {
        _packDeletions.remove(game.id);
      }
    }
  }

  Future<void> _deletePackCopies(GameCatalogEntry game) async {
    final prefix = '${game.id}:';
    final keys = {
      game.contentKey,
      ..._dataLoads.keys.where((key) => key.startsWith(prefix)),
      ..._fileLoads.keys.where((key) => key.startsWith(prefix)),
      ..._downloadedPackKeys.where((key) => key.startsWith(prefix)),
      ..._downloadedPacks.value.where((key) => key.startsWith(prefix)),
    };
    // Finish any existing write before removing its file, so it cannot reappear.
    for (final key in keys) {
      try {
        await _dataLoads[key];
        await _fileLoads[key];
      } catch (_) {
        // A failed load has nothing to retain.
      }
    }
    for (final key in keys) {
      final hash = key.substring(prefix.length);
      if (_digest.hasMatch(hash)) {
        await _cache.remove('pack-$hash.json');
        await _cache.remove('pack-$hash.jsonl');
        await _cache.remove('pack-$hash.json.gz');
      }
    }
    for (final key in keys) {
      _dataLoads.remove(key);
      _downloadedPackKeys.remove(key);
    }
    _packStatusEpochs.update(game.id, (value) => value + 1, ifAbsent: () => 1);
    _downloadedPacks.value = {..._downloadedPacks.value}
      ..removeWhere((key) => key.startsWith(prefix));
  }

  String _decodePack(Uint8List bytes, GameCatalogEntry game) => jsonEncode(
    GameTranslationPack.decode(
      utf8.decode(game.isCompressedPack ? _gunzip(bytes) : bytes),
      gameId: game.gameId,
      sourceLanguage: game.sourceLanguage,
      targetLanguage: game.targetLanguage,
    ),
  );

  Future<Uint8List?> loadCover(GameCatalogEntry game) async {
    if (!coversEnabled || game.cover.isEmpty) return null;
    final pending = _coverLoads.putIfAbsent(
      game.coverKey,
      () => _loadCover(game),
    );
    try {
      final bytes = await pending;
      if (bytes == null) _coverLoads.remove(game.coverKey);
      return bytes;
    } catch (_) {
      if (identical(_coverLoads[game.coverKey], pending)) {
        _coverLoads.remove(game.coverKey);
      }
      return null;
    }
  }

  Future<Uint8List> _loadCover(GameCatalogEntry game) async {
    if (!Uri.parse(game.cover).hasScheme) return _asset(game.cover);
    final cached = await _cache.read(
      'cover-${game.coverSha256}.image',
      maxCoverBytes,
      sha256: game.coverSha256,
    );
    if (cached != null) return cached;
    for (final bundled in _bundled) {
      if (bundled.cover.isNotEmpty && bundled.coverSha256 == game.coverSha256) {
        return _asset(bundled.cover);
      }
    }
    final bytes = await _download(
      Uri.parse(game.cover),
      maxCoverBytes,
      const Duration(seconds: 30),
    );
    _verify(bytes, game.coverSha256);
    await _cache.write('cover-${game.coverSha256}.image', bytes);
    return bytes;
  }

  String _gamePath(String path) {
    if (!path.startsWith('assets/games/') || path.split('/').contains('..')) {
      throw const FormatException('Oyun kataloğu kaydı geçersiz.');
    }
    return path;
  }

  Future<Uint8List> _asset(String path) async {
    final data = await _bundle.load(_gamePath(path));
    return data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes);
  }

  /// Expands a verified `.json.gz` pack, stopping as soon as it exceeds the
  /// 64 MiB ceiling (a small file must not expand without bound).
  static Uint8List _gunzip(Uint8List bytes) {
    final output = _LimitedBytesSink(maxExpandedPackBytes);
    final input = gzip.decoder.startChunkedConversion(output);
    const chunk = 64 * 1024;
    for (var start = 0; start < bytes.length; start += chunk) {
      final end = start + chunk < bytes.length ? start + chunk : bytes.length;
      input.addSlice(bytes, start, end, false);
    }
    input.close();
    return output.takeBytes();
  }

  /// [packAccess]: a game translation pack, which the server gives only to an
  /// entitled caller ([GamePackIdentity]); a refusal throws
  /// [GamePackAccessException].
  Future<Uint8List> _download(
    Uri uri,
    int limit,
    Duration timeout, {
    bool exactBytes = false,
    bool packAccess = false,
    void Function(int received)? onReceived,
  }) async {
    _resolveUrl(uri.toString());
    for (final force in const [false, true]) {
      final token = await _token().timeout(const Duration(seconds: 15));
      if (token.isEmpty) throw StateError('Oyun erişimi doğrulanamadı.');
      final identity = packAccess
          ? await _packIdentity
                ?.call(force: force)
                .timeout(const Duration(seconds: 15))
          : null;
      final client = HttpClient()
        ..connectionTimeout = const Duration(seconds: 10);
      try {
        final request = await client.getUrl(uri).timeout(timeout);
        // Never forward attestation tokens through a redirect or query string.
        request.followRedirects = false;
        request.headers.set('X-Firebase-AppCheck', token);
        identity?.forEach(request.headers.set);
        // A .json.gz hash covers its exact bytes: ask proxies not to re-encode it.
        if (exactBytes) {
          request.headers.set(HttpHeaders.acceptEncodingHeader, 'identity');
        }
        final response = await request.close().timeout(timeout);
        if (packAccess &&
            (response.statusCode == HttpStatus.unauthorized ||
                response.statusCode == HttpStatus.forbidden)) {
          final error = await _errorCode(response, timeout);
          if (response.statusCode == HttpStatus.forbidden) {
            throw GamePackAccessException(
              error == 'premium_required'
                  ? GamePackAccess.premiumRequired
                  : GamePackAccess.accessRequired,
            );
          }
          final signedIn =
              identity?.keys.any(
                (name) => name.toLowerCase() == HttpHeaders.authorizationHeader,
              ) ==
              true;
          // An expired sign-in is refreshed once.
          if (signedIn && !force) continue;
          if (error == 'sign_in_required' || identity != null) {
            throw const GamePackAccessException(GamePackAccess.signInRequired);
          }
          // No identity was sent: App Check itself was refused.
          throw const FormatException('Oyun dosyası indirilemedi.');
        }
        if (response.statusCode != HttpStatus.ok ||
            response.contentLength > limit ||
            response.headers.contentType?.mimeType == 'text/html') {
          throw const FormatException('Oyun dosyası indirilemedi.');
        }
        final builder = BytesBuilder(copy: false);
        await response
            .forEach((chunk) {
              if (builder.length + chunk.length > limit) {
                throw const FormatException('Oyun dosyası çok büyük.');
              }
              builder.add(chunk);
              onReceived?.call(builder.length);
            })
            .timeout(timeout);
        return builder.takeBytes();
      } finally {
        client.close(force: true);
      }
    }
    throw const GamePackAccessException(GamePackAccess.signInRequired);
  }

  /// The `error` of a small JSON refusal, else null.
  Future<String?> _errorCode(
    HttpClientResponse response,
    Duration timeout,
  ) async {
    try {
      final builder = BytesBuilder(copy: false);
      await response
          .forEach((chunk) {
            if (builder.length + chunk.length > 4096) {
              throw const FormatException('Yanıt çok büyük.');
            }
            builder.add(chunk);
          })
          .timeout(timeout);
      final decoded = jsonDecode(utf8.decode(builder.takeBytes()));
      final error = decoded is Map ? decoded['error'] : null;
      return error is String ? error : null;
    } catch (_) {
      return null;
    }
  }

  void _verify(Uint8List bytes, String expected) {
    if (!_digest.hasMatch(expected) ||
        crypto.sha256.convert(bytes).toString() != expected) {
      throw const FormatException('Oyun çeviri dosyası doğrulanamadı.');
    }
  }
}

class _LimitedBytesSink implements Sink<List<int>> {
  _LimitedBytesSink(this.limit);

  final int limit;
  final _builder = BytesBuilder();

  @override
  void add(List<int> data) {
    if (_builder.length + data.length > limit) {
      throw const FormatException(
        'Açılmış oyun çeviri dosyası 64 MiB sınırını aşıyor.',
      );
    }
    _builder.add(data);
  }

  @override
  void close() {}

  Uint8List takeBytes() => _builder.takeBytes();
}

class GameCatalogRefreshCooldown implements Exception {
  const GameCatalogRefreshCooldown(this.remaining);

  final Duration remaining;
}
