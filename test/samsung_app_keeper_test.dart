// SPDX-License-Identifier: AGPL-3.0-only
// The rules for opening our app on a Samsung TV, against CouchSubs' own
// fixtures (test/fixtures/couchsubs, commit 556cb4d) and its tests.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/services/samsung_app_keeper.dart';
import 'package:gametranslate/services/samsung_paired_tv.dart';
import 'package:gametranslate/services/samsung_tv_install.dart';

Map<String, dynamic> _fixture(String name) =>
    jsonDecode(File('test/fixtures/couchsubs/$name.json').readAsStringSync())
        as Map<String, dynamic>;

class _Keeper {
  _Keeper() {
    keeper = SamsungAppKeeper(
      connected: () => connected,
      busy: () => busy,
      left: () => left,
      open: ({required asking}) async {
        opens.add((time.inSeconds, asking));
        connected = connects;
      },
      log: log.add,
      now: () => DateTime(2026).add(time),
    );
  }
  late final SamsungAppKeeper keeper;
  var time = Duration.zero;
  var connected = false;
  var connects = false;
  var busy = false;
  var left = false;
  final opens = <(int, bool)>[];
  final log = <String>[];

  /// The second of each opening.
  List<int> get times => [for (final (second, _) in opens) second];

  Future<void> run(int seconds) async {
    for (var i = 0; i < seconds; i += 2) {
      await keeper.tick();
      time += const Duration(seconds: 2);
    }
  }
}

void main() {
  group('the remote-control rule', () {
    for (final item
        in (_fixture('samsung-remote-rule')['steps'] as List).cast<Map>()) {
      test(item['name'], () {
        expect(
          SamsungRemoteRule.step(
            connected: item['connected'] as bool,
            asked: item['asked'] as bool,
            sdb: SamsungSdbOpen.values.byName(item['sdb'] as String),
            sdbKnown: item['sdbKnown'] as bool,
            waits: item['waits'] as int? ?? 0,
          ).name,
          item['step'],
        );
      });
    }
  });

  group('the TV that jumps to the console', () {
    for (final item
        in (_fixture('source-switch-loop')['cases'] as List).cast<Map>()) {
      test(item['name'], () {
        final loop = SamsungSourceSwitch();
        for (final step in (item['steps'] as List).cast<Map>()) {
          final now = DateTime(
            2026,
          ).add(Duration(milliseconds: ((step['at'] as num) * 1000).round()));
          if (step['reset'] == true) loop.reset();
          final open = RegExp(
            r'app hidden; open (\d+)s',
          ).firstMatch(step['event'] as String? ?? '');
          if (open != null) {
            final age = int.parse(step['age'] as String? ?? '0');
            expect(
              loop.note(
                int.parse(open.group(1)!),
                now.subtract(Duration(seconds: age)),
              ),
              step['detects'],
              reason: '$step',
            );
          }
          if (step.containsKey('holds')) {
            expect(loop.holdsOpen(now), step['holds'], reason: '$step');
          }
          if (step.containsKey('looping')) {
            expect(loop.isLooping, step['looping'], reason: '$step');
          }
        }
      });
    }
  });

  group('a TV with a new address', () {
    final scan = SamsungTvInstall.scan, read = SamsungTvInstall.readInfo;
    tearDown(() {
      SamsungTvInstall.scan = scan;
      SamsungTvInstall.readInfo = read;
    });
    for (final item
        in (_fixture('samsung-follow')['cases'] as List).cast<Map>()) {
      test(item['name'], () async {
        String answer(Map tv) => jsonEncode({
          'device': {
            'type': tv['brand'] == 'samsung' ? 'Samsung SmartTV' : 'TV',
            'name': tv['name'],
            'id': ?tv['uuid'],
            'wifiMac': ?tv['mac'],
          },
        });
        final network = (item['network'] as List?)?.cast<Map>();
        final known = <String, Map>{
          for (final tv in network ?? const <Map>[]) tv['host'] as String: tv,
          ...(item['identify'] as Map).cast<String, Map>(),
        };
        SamsungTvInstall.readInfo = (host) async =>
            known.containsKey(host) ? answer(known[host]!) : null;
        SamsungTvInstall.scan = (_) async =>
            network?.map((tv) => tv['host'] as String).toList() ??
            (throw StateError('must not search the network'));
        final saved = item['saved'] as Map;
        // Kept as the TV's own answer is read.
        final who = SamsungTvInfo.parse(
          '',
          answer({...saved, 'brand': 'samsung'}),
        )!;
        final moved = await isSamsungTvMovedTo(
          SamsungPairedTv(saved['host'] as String, id: who.id, mac: who.mac),
          item['reporter'] as String,
        );
        expect(moved ? item['reporter'] : null, (item['expect'] as Map?)?['host']);
      });
    }
  });

  test('openings thin out, stop after six and start anew after ten minutes', () {
    final start = DateTime(2026);
    DateTime at(int seconds) => start.add(Duration(seconds: seconds));
    final rule = SamsungOpenRule();
    final tries = [
      for (var second = 0; second < 7200; second++)
        if (rule.shouldTry(connected: false, now: at(second))) second,
    ];
    expect(tries, [0, 30, 90, 210, 510, 810]);
    expect(rule.exhausted, isTrue);
    expect(rule.shouldTry(connected: true, now: at(7200)), isFalse);
    expect(rule.exhausted, isTrue);
    expect(rule.shouldTry(connected: true, now: at(7800)), isFalse);
    expect(rule.exhausted, isFalse);
    expect(rule.shouldTry(connected: false, now: at(7801)), isTrue);
  });

  test('a connected app is never touched', () async {
    final tv = _Keeper()..connected = true;
    await tv.run(3600);
    expect(tv.opens, isEmpty);
  });

  test(
    'the app is opened at the start and after a drop; the TV asks only before the first connection',
    () async {
      final tv = _Keeper();
      await tv.run(32);
      tv.connected = true;
      await tv.run(700);
      tv.connected = false;
      await tv.run(2);
      expect(tv.opens, [(0, true), (30, true), (732, false)]);
      expect(tv.keeper.rule.attempts, 1);
    },
  );

  test('an opening from the phone goes first', () async {
    final tv = _Keeper()..busy = true;
    await tv.run(20);
    expect(tv.opens, isEmpty);
  });

  test('the user who left the app with Back is not followed', () async {
    final tv = _Keeper()..left = true;
    await tv.run(600);
    expect(tv.opens, isEmpty);
  });

  test(
    'the user who leaves for Home three times in a row is left alone until the app is back',
    () async {
      final tv = _Keeper()..connects = true;
      for (var i = 0; i < 3; i++) {
        await tv.run(400);
        tv.connected = false;
        expect(tv.keeper.hidden(12), isFalse);
      }
      await tv.run(3600);
      expect(tv.opens, hasLength(3), reason: '${tv.times}');
      expect(tv.keeper.stoodDown, isTrue);
      expect(tv.log.last, contains('yeniden açılmayacak'));
      // Opened on the TV: from now on it is kept again.
      tv.connected = true;
      await tv.run(10);
      tv.connected = false;
      await tv.run(10);
      expect(tv.opens, hasLength(4));
    },
  );

  test('an Anynet+ loop is named once and waits five minutes', () async {
    final tv = _Keeper()..connects = true;
    await tv.run(2);
    tv.connected = false;
    expect(tv.keeper.hidden(2), isFalse);
    await tv.run(40);
    tv.connected = false;
    expect(tv.keeper.hidden(2), isTrue);
    final before = tv.time.inSeconds;
    final opened = tv.opens.length;
    await tv.run(290);
    expect(tv.opens, hasLength(opened));
    await tv.run(30);
    expect(tv.opens, hasLength(opened + 1));
    expect(tv.times.last - before, greaterThanOrEqualTo(298));
    expect(tv.log.where((line) => line.contains('Anynet+')), hasLength(1));
  });
}
