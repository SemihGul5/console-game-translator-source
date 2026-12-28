import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/services/store_review.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );
  late DateTime time;
  late StoreReview review;
  late int stored;
  late int requests;
  late bool storeThere;

  setUp(() {
    time = DateTime(2026);
    review = StoreReview(now: () => time);
    stored = 0;
    requests = 0;
    storeThere = true;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          switch (call.method) {
            case 'getStoreReviewSessions':
              return stored;
            case 'saveStoreReviewSessions':
              stored = call.arguments as int;
            case 'requestStoreReview':
              requests++;
              return storeThere;
          }
          return null;
        });
  });

  Future<void> session({
    int lines = 60,
    Duration length = const Duration(minutes: 30),
    bool stopped = true,
    bool mayAsk = true,
  }) async {
    review.sessionStarted();
    for (var i = 0; i < lines; i++) {
      review.lineShown('Line $i');
      review.lineShown('Line $i'); // sent again
      review.lineShown('');
    }
    time = time.add(length);
    if (stopped) review.userStopped();
    await review.afterSession(mayAsk: mayAsk);
  }

  test('the third good session asks, and none after it', () async {
    await session();
    await session();
    expect(requests, 0);
    await session();
    expect(requests, 1);
    await session();
    await session();
    expect(requests, 1);
  });

  test('short, quiet and broken sessions do not count', () async {
    stored = 2;
    await session(length: const Duration(minutes: 9));
    await session(lines: 39);
    await session(stopped: false);
    expect(stored, 2);
    expect(requests, 0);
  });

  test('one session is counted once', () async {
    await session();
    await review.afterSession(mayAsk: true);
    expect(stored, 1);
  });

  test('a bad moment or a missing store leaves it to the next one', () async {
    stored = 2;
    await session(mayAsk: false);
    expect(requests, 0);
    storeThere = false;
    await session();
    expect(requests, 1);
    storeThere = true;
    await session();
    expect(requests, 2);
    expect(stored, -1);
  });
}
