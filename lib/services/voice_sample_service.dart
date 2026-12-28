import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart' as crypto;
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'voice_pack_service.dart';

/// One line of a sample and when it starts in the recording.
@immutable
class VoiceSampleLine {
  const VoiceSampleLine({
    required this.speaker,
    required this.text,
    required this.start,
  });

  final String speaker;
  final String text;
  final Duration start;
}

/// A short scene of a game's dubbing that anyone may hear, as
/// voice-samples.json lists it (docs/seslendirme/ornekler.tr.md).
@immutable
class VoiceSample {
  const VoiceSample({
    required this.game,
    required this.lang,
    required this.titles,
    required this.path,
    required this.bytes,
    required this.sha256,
    required this.duration,
    required this.lines,
  });

  static const maxBytes = 2 * 1024 * 1024;

  final String game;
  final String lang;

  /// Interface language -> the scene's name.
  final Map<String, String> titles;

  /// Relative to the server: `samples/<game>.<lang>.<number>.<hash>.m4a`.
  final String path;
  final int bytes;
  final String sha256;
  final Duration duration;
  final List<VoiceSampleLine> lines;

  String get fileName => path.split('/').last;

  String title(String language) =>
      titles[language] ?? titles['en'] ?? titles.values.first;

  /// The line being said at [position].
  int lineAt(Duration position) {
    var current = 0;
    for (var i = 0; i < lines.length; i++) {
      if (lines[i].start <= position) current = i;
    }
    return current;
  }

  static final _path = RegExp(
    r'^samples/([a-z0-9-]+)\.([a-z]{2,3})\.\d{1,2}\.([0-9a-f]{16})\.m4a$',
  );
  static final _digest = RegExp(r'^[0-9a-f]{64}$');

  static Duration _seconds(num value) =>
      Duration(milliseconds: (value * 1000).round());

  /// Null when the entry is not a usable sample.
  static VoiceSample? fromJson(Object? value) {
    if (value is! Map) return null;
    final path = value['path'];
    final match = path is String ? _path.firstMatch(path) : null;
    final bytes = value['bytes'];
    final sha256 = value['sha256'];
    final seconds = value['seconds'];
    final title = value['title'];
    final rawLines = value['lines'];
    if (match == null ||
        match[1] != value['game'] ||
        match[2] != value['lang'] ||
        bytes is! int ||
        bytes <= 0 ||
        bytes > maxBytes ||
        sha256 is! String ||
        !_digest.hasMatch(sha256) ||
        !sha256.startsWith(match[3]!) ||
        seconds is! num ||
        seconds <= 0 ||
        title is! Map ||
        rawLines is! List) {
      return null;
    }
    final titles = {
      for (final entry in title.entries)
        if (entry.key is String && entry.value is String)
          entry.key as String: entry.value as String,
    };
    final lines = <VoiceSampleLine>[];
    for (final line in rawLines) {
      if (line is! Map || line['text'] is! String || line['start'] is! num) {
        return null;
      }
      lines.add(
        VoiceSampleLine(
          speaker: line['speaker'] is String ? line['speaker'] as String : '',
          text: line['text'] as String,
          start: _seconds(line['start'] as num),
        ),
      );
    }
    if (titles.isEmpty || lines.isEmpty) return null;
    return VoiceSample(
      game: match[1]!,
      lang: match[2]!,
      titles: titles,
      path: path as String,
      bytes: bytes,
      sha256: sha256,
      duration: _seconds(seconds),
      lines: List.unmodifiable(lines),
    );
  }
}

/// The platform's own player (Android MediaPlayer, iOS AVAudioPlayer).
abstract class VoiceSamplePlayer {
  /// Called when a recording ends by itself or cannot go on.
  set onFinished(VoidCallback? callback);
  Future<bool> play(String path);
  Future<void> stop();
}

class _ChannelVoiceSamplePlayer implements VoiceSamplePlayer {
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/voice_samples',
  );

  @override
  set onFinished(VoidCallback? callback) =>
      _channel.setMethodCallHandler((call) async {
        if (call.method == 'finished') callback?.call();
      });

  @override
  Future<bool> play(String path) async =>
      await _channel.invokeMethod<bool>('play', {'path': path}) == true;

  @override
  Future<void> stop() => _channel.invokeMethod<void>('stop');
}

/// Dubbing samples: a few short, unencrypted scenes per dubbed game, heard
/// without Premium or an account, so people know what the dubbing is like
/// before buying it. The packs themselves stay encrypted
/// ([VoicePackService]).
class VoiceSampleService extends ChangeNotifier {
  VoiceSampleService._({
    required Future<Uint8List> Function(String path, int limit) fetch,
    required Future<Directory> Function() storage,
    required VoiceSamplePlayer player,
    DateTime Function()? now,
  }) : _fetch = fetch,
       _storage = storage,
       _player = player,
       _now = now ?? DateTime.now;

  static final instance = VoiceSampleService._(
    fetch: VoicePackService.instance.fetchPublic,
    storage: VoicePackService.instance.storage,
    player: _ChannelVoiceSamplePlayer(),
  );

  @visibleForTesting
  factory VoiceSampleService.testing({
    required Future<Uint8List> Function(String path, int limit) fetch,
    required Future<Directory> Function() storage,
    required VoiceSamplePlayer player,
    DateTime Function()? now,
  }) => VoiceSampleService._(
    fetch: fetch,
    storage: storage,
    player: player,
    now: now,
  );

  static const catalogPath = 'voice-samples.json';
  static const maxCatalogBytes = 256 * 1024;

  /// The interface languages that offer the samples: the dubbing's own
  /// (Turkish, Arabic) and English, whose Dublaj tab has a language choice.
  static const interfaceLanguages = {'tr', 'ar', 'en'};

  final Future<Uint8List> Function(String path, int limit) _fetch;
  final Future<Directory> Function() _storage;
  final VoiceSamplePlayer _player;
  final DateTime Function() _now;

  List<VoiceSample> _samples = const [];
  DateTime? _checkedAt;
  Future<void>? _refreshing;

  VoiceSample? _current;
  bool _loading = false;
  final _clock = Stopwatch();

  /// Raised by every [play] and [stop]: an older download does not start.
  int _run = 0;

  List<VoiceSample> samplesFor(String game, String lang) => [
    for (final sample in _samples)
      if (sample.game == game && sample.lang == lang) sample,
  ];

  /// The sample playing or being fetched to play.
  VoiceSample? get current => _current;
  bool get loading => _loading;
  Duration get position => _clock.elapsed;

  @visibleForTesting
  set debugSamples(List<VoiceSample> samples) {
    _samples = samples;
    notifyListeners();
  }

  static List<VoiceSample> parseCatalog(String json) {
    final root = jsonDecode(json);
    if (root is! Map ||
        root['schemaVersion'] != 1 ||
        root['samples'] is! List) {
      throw const FormatException('Dublaj örnekleri geçersiz.');
    }
    return List.unmodifiable(
      (root['samples'] as List).map(VoiceSample.fromJson).nonNulls,
    );
  }

  Future<Directory> _folder() async {
    final folder = Directory('${(await _storage()).path}/samples');
    if (!folder.existsSync()) await folder.create(recursive: true);
    return folder;
  }

  /// The list on this device, then the server's when it is older than the
  /// voice catalog may be. Errors leave the last list; without one the
  /// samples are simply not offered.
  Future<void> refresh({bool force = false}) =>
      _refreshing ??= _refresh(force).whenComplete(() => _refreshing = null);

  Future<void> _refresh(bool force) async {
    try {
      final file = File('${(await _folder()).path}/$catalogPath');
      if (_samples.isEmpty && file.existsSync()) {
        try {
          _samples = parseCatalog(await file.readAsString());
          _checkedAt ??= file.lastModifiedSync();
          notifyListeners();
        } on FormatException {
          // A damaged copy is replaced by the server's.
        }
      }
      final checked = _checkedAt;
      if (!force &&
          checked != null &&
          _now().difference(checked) < VoicePackService.catalogFreshness) {
        return;
      }
      final text = utf8.decode(await _fetch(catalogPath, maxCatalogBytes));
      _samples = parseCatalog(text);
      _checkedAt = _now();
      await file.writeAsString(text, flush: true);
      await _prune(file.parent);
      notifyListeners();
    } catch (error) {
      debugPrint('Dublaj örnekleri yenilenemedi: ${error.runtimeType}');
    }
  }

  /// Recordings the list no longer has.
  Future<void> _prune(Directory folder) async {
    final kept = {for (final sample in _samples) sample.fileName, catalogPath};
    await for (final entry in folder.list(followLinks: false)) {
      final name = entry.path.split(RegExp(r'[\\/]')).last;
      if (entry is File && !kept.contains(name)) await entry.delete();
    }
  }

  static bool _matches(VoiceSample sample, Uint8List data) =>
      data.length == sample.bytes &&
      crypto.sha256.convert(data).toString() == sample.sha256;

  Future<File> _load(VoiceSample sample) async {
    final file = File('${(await _folder()).path}/${sample.fileName}');
    if (file.existsSync() && _matches(sample, await file.readAsBytes())) {
      return file;
    }
    final data = await _fetch(sample.path, sample.bytes);
    if (!_matches(sample, data)) {
      throw const FormatException('Dublaj örneği doğrulanamadı.');
    }
    return file.writeAsBytes(data, flush: true);
  }

  /// Plays [sample] from its start, instead of whatever plays; false when it
  /// could not be fetched or played.
  Future<bool> play(VoiceSample sample) async {
    final run = ++_run;
    _clock
      ..stop()
      ..reset();
    _current = sample;
    _loading = true;
    notifyListeners();
    _player.onFinished = _finished;
    try {
      await _player.stop();
      final file = await _load(sample);
      if (run != _run) return true;
      final playing = await _player.play(file.path);
      if (run != _run) {
        // Stopped (or another chosen) while the player was starting.
        if (playing && _current == null) await _player.stop();
        return true;
      }
      if (playing) {
        _loading = false;
        _clock.start();
        notifyListeners();
        return true;
      }
    } catch (error) {
      debugPrint('Dublaj örneği çalınamadı: ${error.runtimeType}');
      if (run != _run) return true;
    }
    _finished();
    return false;
  }

  Future<void> stop() async {
    if (_current == null) return;
    _finished();
    try {
      await _player.stop();
    } catch (error) {
      debugPrint('Dublaj örneği durdurulamadı: ${error.runtimeType}');
    }
  }

  void _finished() {
    _run++;
    _current = null;
    _loading = false;
    _clock
      ..stop()
      ..reset();
    notifyListeners();
  }
}
