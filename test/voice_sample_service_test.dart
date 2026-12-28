import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart' as crypto;
import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/services/voice_sample_service.dart';

class _Player implements VoiceSamplePlayer {
  VoidCallback? finished;
  final played = <String>[];
  int stops = 0;
  bool works = true;

  @override
  set onFinished(VoidCallback? callback) => finished = callback;

  @override
  Future<bool> play(String path) async {
    played.add(path.split(RegExp(r'[\\/]')).last);
    return works;
  }

  @override
  Future<void> stop() async => stops++;
}

final _audio = List<int>.filled(500, 7);
final _hash = crypto.sha256.convert(_audio).toString();

Map<String, Object?> _entry({int number = 1, String lang = 'tr'}) => {
  'game': 'silenthillf',
  'lang': lang,
  'title': {'tr': 'Sahne $number', 'en': 'Scene $number'},
  'path': 'samples/silenthillf.$lang.$number.${_hash.substring(0, 16)}.m4a',
  'bytes': _audio.length,
  'sha256': _hash,
  'seconds': 12.5,
  'lines': [
    {'speaker': 'Hinako', 'text': 'Bir', 'start': 0},
    {'speaker': '', 'text': 'İki', 'start': 4.25},
  ],
};

String _catalog(List<Object?> samples) =>
    jsonEncode({'schemaVersion': 1, 'samples': samples});

void main() {
  late Directory root;
  late _Player player;
  late Map<String, List<int>> files;
  late List<String> requests;
  Completer<void>? hold;

  VoiceSampleService service() => VoiceSampleService.testing(
    storage: () async => root,
    player: player,
    fetch: (path, limit) async {
      requests.add(path);
      await hold?.future;
      final data = files[path];
      if (data == null) throw const HttpException('HTTP 404');
      return Uint8List.fromList(data);
    },
  );

  setUp(() async {
    root = await Directory.systemTemp.createTemp('voice-samples');
    player = _Player();
    requests = [];
    hold = null;
    files = {
      'voice-samples.json': utf8.encode(
        _catalog([_entry(), _entry(number: 2), _entry(lang: 'ar')]),
      ),
      for (final entry in [_entry(), _entry(number: 2), _entry(lang: 'ar')])
        entry['path']! as String: _audio,
    };
  });
  tearDown(() => root.delete(recursive: true));

  test('entries that are not samples are skipped', () {
    final samples = VoiceSampleService.parseCatalog(
      _catalog([
        _entry(),
        {..._entry(), 'path': '../voices/x.m4a'},
        {..._entry(), 'game': 'wolverine'},
        {..._entry(), 'sha256': '0' * 64},
        {..._entry(), 'bytes': VoiceSample.maxBytes + 1},
        {..._entry(), 'lines': <Object?>[]},
        'x',
      ]),
    );
    expect(samples, hasLength(1));
    final sample = samples.single;
    expect(sample.title('tr'), 'Sahne 1');
    expect(sample.title('fa'), 'Scene 1');
    expect(sample.lineAt(Duration.zero), 0);
    expect(sample.lineAt(const Duration(seconds: 5)), 1);
    expect(
      () => VoiceSampleService.parseCatalog('{"schemaVersion":2}'),
      throwsFormatException,
    );
  });

  test('lists by game and language, once per freshness period', () async {
    final samples = service();
    await samples.refresh();
    expect(samples.samplesFor('silenthillf', 'tr'), hasLength(2));
    expect(samples.samplesFor('silenthillf', 'ar'), hasLength(1));
    expect(samples.samplesFor('wolverine', 'tr'), isEmpty);
    await samples.refresh();
    expect(requests, ['voice-samples.json']);
    // The next start reads the kept list, also with no server.
    files.clear();
    final next = service();
    await next.refresh(force: true);
    expect(next.samplesFor('silenthillf', 'tr'), hasLength(2));
  });

  test('a server without samples offers none', () async {
    files.clear();
    final samples = service();
    await samples.refresh();
    expect(samples.samplesFor('silenthillf', 'tr'), isEmpty);
  });

  test('fetches a sample once, plays it and ends with it', () async {
    final samples = service();
    await samples.refresh();
    final sample = samples.samplesFor('silenthillf', 'tr').first;
    expect(await samples.play(sample), isTrue);
    expect(samples.current, same(sample));
    expect(samples.loading, isFalse);
    expect(player.played, [sample.fileName]);
    player.finished!();
    expect(samples.current, isNull);
    expect(await samples.play(sample), isTrue);
    expect(requests.where((path) => path == sample.path), hasLength(1));
    await samples.stop();
    expect(samples.current, isNull);
  });

  test('a changed file or a player error is told', () async {
    final samples = service();
    await samples.refresh();
    final sample = samples.samplesFor('silenthillf', 'tr').first;
    files[sample.path] = List.filled(500, 8);
    expect(await samples.play(sample), isFalse);
    expect(player.played, isEmpty);
    files[sample.path] = _audio;
    player.works = false;
    expect(await samples.play(sample), isFalse);
    expect(samples.current, isNull);
  });

  test('stopped or replaced while fetching: the older one never starts', () async {
    final samples = service();
    await samples.refresh();
    final [first, second] = samples.samplesFor('silenthillf', 'tr');
    hold = Completer();
    final a = samples.play(first);
    await Future<void>.delayed(Duration.zero);
    expect(samples.loading, isTrue);
    final b = samples.play(second);
    hold!.complete();
    expect(await a, isTrue);
    expect(await b, isTrue);
    expect(player.played, [second.fileName]);
    expect(samples.current, same(second));
  });

  test('recordings the list no longer has are deleted', () async {
    final samples = service();
    await samples.refresh();
    final [first, second] = samples.samplesFor('silenthillf', 'tr');
    await samples.play(first);
    await samples.play(second);
    files['voice-samples.json'] = utf8.encode(_catalog([_entry(number: 2)]));
    await samples.refresh(force: true);
    final names = Directory('${root.path}/samples')
        .listSync()
        .map((entry) => entry.path.split(RegExp(r'[\\/]')).last)
        .toSet();
    expect(names, {'voice-samples.json', second.fileName});
  });
}
