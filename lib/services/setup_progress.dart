import 'package:flutter/services.dart';

import 'tv_output_service.dart';

enum SetupStep { account, addToPs5, code, xbox, tv, finish }

/// Where the user is in the setup guide. What the app can see for itself (PSN
/// account, saved PS5, Xbox, TV) comes from there; only the rest is kept.
class SetupProgress {
  const SetupProgress({
    this.addedToPs5 = false,
    this.finished = false,
    this.tv,
  });

  /// The account was added to the PS5: only the user knows.
  final bool addedToPs5;

  /// A translation has started: the setup works from end to end.
  final bool finished;

  /// The TV chosen on the first page; null: not chosen yet.
  final TvOutputKind? tv;

  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  /// The native side keeps a list of ticks; the old guide's had eight. This
  /// one: [addedToPs5], [finished], then one tick per
  /// [TvOutputKind.brands].
  static const _length = 5;
  static const _oldLength = 8;

  factory SetupProgress.fromTicks(List<bool>? ticks) {
    if (ticks == null) return const SetupProgress();
    // The old guide's last step was "Çeviriyi başlat ve PS5'te oyna".
    if (ticks.length == _oldLength) return SetupProgress(finished: ticks.last);
    if (ticks.length != _length) return const SetupProgress();
    return SetupProgress(
      addedToPs5: ticks[0],
      finished: ticks[1],
      tv: TvOutputKind.brands
          .where((kind) => ticks[2 + kind.index])
          .firstOrNull,
    );
  }

  List<bool> toTicks() => [
    addedToPs5,
    finished,
    for (final kind in TvOutputKind.brands) kind == tv?.brand,
  ];

  SetupProgress copyWith({bool? addedToPs5, bool? finished, TvOutputKind? tv}) =>
      SetupProgress(
        addedToPs5: addedToPs5 ?? this.addedToPs5,
        finished: finished ?? this.finished,
        tv: tv ?? this.tv,
      );

  static Future<SetupProgress> load() async {
    try {
      return SetupProgress.fromTicks(
        await _channel.invokeListMethod<bool>('getSetupChecklist'),
      );
    } on PlatformException {
      return const SetupProgress();
    } on MissingPluginException {
      return const SetupProgress();
    }
  }

  Future<void> save() async {
    try {
      await _channel.invokeMethod<void>('saveSetupChecklist', toTicks());
    } on PlatformException {
      // The guide still works; it only starts from the first open step again.
    } on MissingPluginException {
      // Desktop preview.
    }
  }
}

/// What is ready right now, for the guide's steps and the home page's button.
class SetupState {
  const SetupState({
    this.xbox = false,
    this.accountLinked = false,
    this.consoleReady = false,
    this.tvReady = false,
    this.languagesReady = false,
    this.progress = const SetupProgress(),
  });

  final bool xbox;
  final bool accountLinked;
  final bool consoleReady;
  final bool tvReady;
  final bool languagesReady;
  final SetupProgress progress;

  List<SetupStep> get steps => xbox
      ? const [SetupStep.xbox, SetupStep.tv, SetupStep.finish]
      : const [
          SetupStep.account,
          SetupStep.addToPs5,
          SetupStep.code,
          SetupStep.tv,
          SetupStep.finish,
        ];

  bool isDone(SetupStep step) => switch (step) {
    // A saved PS5 proves the two steps before it.
    SetupStep.account => accountLinked || consoleReady,
    SetupStep.addToPs5 => consoleReady || (accountLinked && progress.addedToPs5),
    SetupStep.code || SetupStep.xbox => consoleReady,
    SetupStep.tv => tvReady,
    SetupStep.finish =>
      consoleReady &&
          tvReady &&
          // Set up before this guide, which starts by asking for the TV: the
          // phone is not sent through it again.
          (progress.finished || (progress.tv == null && languagesReady)),
  };

  int get doneCount => steps.where(isDone).length;

  bool get complete => doneCount == steps.length;

  /// The step to open: the first one still to do.
  SetupStep get next =>
      steps.firstWhere((step) => !isDone(step), orElse: () => steps.last);
}
