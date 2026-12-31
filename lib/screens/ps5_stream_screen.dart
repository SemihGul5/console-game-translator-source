import '../l10n/app_localizations.dart';
import 'dart:async';
import '../services/xbox_service.dart';
import '../widgets/problem_report.dart';
import '../services/access_service.dart';
import 'dart:math' as math;
import 'dart:ui' show ImageFilter, TileMode;

import 'package:flutter/foundation.dart' show defaultTargetPlatform;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../models/subtitle_cover.dart';
import '../models/game_ocr_areas.dart';
import '../models/subtitle_settings.dart';
import '../services/ps5_account_hint.dart';
import '../services/store_review.dart';
import '../services/usage_statistics.dart';
import '../services/subtitle_presentation.dart';
import '../services/subtitle_settings_hub.dart';
import '../services/subtitle_settings_store.dart';
import '../services/tv_output_service.dart';
import '../widgets/aurora_subtitle_box.dart';
import '../widgets/normalized_rect_editor.dart';
import '../widgets/subtitle_option_cards.dart';
import '../widgets/game_subtitle_text.dart';
import '../widgets/subtitle_background_tip_image.dart';

const _ps5Channel = MethodChannel(
  'com.abrebostudio.consolegametranslator/ps5_registration',
);
const _ps5Events = EventChannel(
  'com.abrebostudio.consolegametranslator/ps5_events',
);
const _videoViewType = 'com.abrebostudio.consolegametranslator/chiaki_video';

class Ps5StreamScreen extends StatefulWidget {
  const Ps5StreamScreen({
    super.key,
    this.autoConnect = false,
    this.openSubtitleSettingsOnStart = false,
    this.activateSubtitlesOnStart = false,
    this.onBackgroundTranslation,
    this.onTranslationReady,
    this.initialProfileName,
  });

  final bool autoConnect;
  final bool openSubtitleSettingsOnStart;
  final bool activateSubtitlesOnStart;
  final Future<bool?> Function()? onBackgroundTranslation;
  final Future<bool?> Function()? onTranslationReady;
  final String? initialProfileName;

  @override
  State<Ps5StreamScreen> createState() => _Ps5StreamScreenState();
}

class _Ps5StreamScreenState extends State<Ps5StreamScreen>
    with WidgetsBindingObserver {
  StreamSubscription<dynamic>? _eventsSubscription;
  String _status = 'Hazır';
  String? _error;
  bool _starting = false;
  bool _stopping = false;
  String? _reportLabel;
  bool _sessionActive = false;

  /// This session is the Xbox's (Beta); it reconnects by itself.
  bool get _xbox => XboxService.instance.selected;
  String get _connectingText =>
      _xbox ? 'Xbox’a bağlanılıyor…' : "PS5’e bağlanıyor…";
  bool _remotePlaySessionConnected = false;
  bool _remotePlayVideoReady = false;
  bool _remotePlayConnected = false;
  bool _mobilePreviewHidden = false;
  bool _hidePreviewDuringAutoStart = false;
  bool _pictureInPictureMode = false;
  bool _returnedHomeForTranslation = false;
  bool _allowExitAfterTranslationStop = false;
  bool _forgettingConsole = false;
  Future<bool>? _disconnectFuture;
  SubtitleSettings _subtitleSettings = const SubtitleSettings();
  bool _subtitleSettingsVisible = false;
  bool _editingSubtitleBounds = false;
  List<String> _subtitleTexts = <String>[];
  String get _subtitleText =>
      _subtitleTexts.where((text) => text.isNotEmpty).join('\n');
  // Covers of every OCR area drawing over the English, flat for drawing and
  // for the TV, and by area so each area's update replaces only its own.
  List<SubtitleCover> _subtitleCovers = const <SubtitleCover>[];
  Map<int, List<SubtitleCover>> _coversByArea = <int, List<SubtitleCover>>{};
  // Areas whose translation carries controller button icons, by area index.
  Map<int, SubtitleRichText> _subtitleRich = <int, SubtitleRichText>{};

  /// Dublaj with "Seslendirilen satırın İngilizcesini kapat": the spoken line
  /// of an area, drawn invisible inside an empty frosted box of its size.
  Map<int, String> _coverOnlyTexts = <int, String>{};

  /// Areas whose covers (the cover mode) belong to a spoken line: drawn as
  /// empty frosted boxes over the English, or not at all without the option.
  Set<int> _glassCoverAreas = <int>{};

  /// The covers the TV gets: not those of a spoken line (no glass on the TV yet).
  List<Map<String, Object>> _tvCovers() => [
    for (final cover in _subtitleCovers)
      if (!_glassCoverAreas.contains(cover.area))
        cover.toMap()
      // A TV app that draws glass (1.0.10) gets the empty box too.
      else if (_tvSubtitleClient.dubbingOnTv)
        {...cover.toMap(), 'glass': true},
  ];

  /// The subtitles the TV gets: a spoken line covered by glass goes as its
  /// text with its area in `glassAreas`, so a TV app that draws glass sizes an
  /// empty box by it; other TVs get nothing for it.
  void _sendSubtitlesToTv({List<Map<String, Object>>? covers}) {
    if (_tvSubtitleClient.isConnected) {
      StoreReview.instance.lineShown(_subtitleText);
    }
    if (_tvNotice != null && _sendNoticeToTv()) return;
    final glass = _tvSubtitleClient.dubbingOnTv
        ? _coverOnlyTexts.keys.toList()
        : const <int>[];
    final texts = [
      for (var index = 0; index < _subtitleTexts.length; index++)
        glass.contains(index)
            ? _coverOnlyTexts[index] ?? ''
            : _subtitleTexts[index],
    ];
    _tvSubtitleClient.updateSubtitles(
      texts,
      _subtitleSettings,
      covers: covers,
      rich: _richForTv(),
      glassAreas: glass,
    );
  }

  /// A short message of the app on the TV (free trial): in the subtitles' box,
  /// only while no subtitle is there, for [_tvNoticeTime] from its first showing.
  String? _tvNotice;
  bool _tvNoticeShown = false;
  Timer? _tvNoticeTimer;

  /// Shorter than the time Android and iPhone keep the session after the trial
  /// (TRIAL_ENDED_MESSAGE_MS), so the message is taken down again.
  static const _tvNoticeTime = Duration(seconds: 10);

  void _showTvNotice(String text) {
    _tvNotice = text;
    _tvNoticeShown = false;
    _tvNoticeTimer?.cancel();
    // A long dialogue: the phone's notification is enough then.
    _tvNoticeTimer = Timer(const Duration(minutes: 1), _clearTvNotice);
    _sendSubtitlesToTv(covers: _tvCovers());
  }

  void _clearTvNotice() {
    _tvNoticeTimer?.cancel();
    _tvNoticeTimer = null;
    if (_tvNotice == null) return;
    _tvNotice = null;
    // The covers too: the message was sent with other settings.
    if (_tvNoticeShown) _sendSubtitlesToTv(covers: _tvCovers());
  }

  /// False while a subtitle is there: it goes to the TV as always.
  bool _sendNoticeToTv() {
    final busy =
        (_subtitleTexts.firstOrNull ?? '').isNotEmpty ||
        _coverOnlyTexts.containsKey(0) ||
        _coversByArea.containsKey(0);
    if (busy) return false;
    if (!_tvNoticeShown) {
      _tvNoticeShown = true;
      _tvNoticeTimer?.cancel();
      _tvNoticeTimer = Timer(_tvNoticeTime, _clearTvNotice);
    }
    final rich = _richForTv();
    _tvSubtitleClient.updateSubtitles(
      [_tvNotice!, ..._subtitleTexts.skip(1)],
      // An area that writes over the English has no box of its own on the TV.
      _subtitleSettings.withOcrSettings(
        0,
        _subtitleSettings.effectiveOcrSettings.first.copyWith(
          coverEnglishSubtitle: false,
        ),
      ),
      covers: _tvCovers(),
      rich: [const <String, Object>{}, ...rich.skip(1)],
    );
    return true;
  }

  /// The dubbing voice plays on the TV while it can and the user wants it
  /// ("Dublaj sesi TV'den gelsin"); otherwise on this device. With its volume.
  bool? _voiceOnTv;
  bool? _voiceEvents;
  bool? _voicePcm;
  double? _voiceVolume;

  void _syncVoiceOutput() {
    final onTv =
        turkishVoiceAvailable &&
        _subtitleSettings.dubbingAudioOnTv &&
        _tvSubtitleClient.dubbingOnTv;
    final volume = _subtitleSettings.dubbingVolume;
    final events = onTv && _tvSubtitleClient.dubbingEventsOnTv;
    final pcm = onTv && _tvSubtitleClient.dubbingPcmOnTv;
    if (onTv == _voiceOnTv &&
        volume == _voiceVolume &&
        events == _voiceEvents &&
        pcm == _voicePcm) {
      return;
    }
    _voiceOnTv = onTv;
    _voiceVolume = volume;
    _voiceEvents = events;
    _voicePcm = pcm;
    unawaited(
      _ps5Channel
          .invokeMethod<void>('setVoiceOutput', {
            'tv': onTv,
            'tvEvents': events,
            'tvPcm': pcm,
            'volume': volume,
          })
          .catchError((Object _) {}),
    );
  }
  List<Map<String, Object>> _richForTv() => [
    for (var index = 0; index < _subtitleTexts.length; index++)
      _subtitleRich[index]?.toMap() ?? const <String, Object>{},
  ];
  // One sticky font step for the whole session, so cover text does not change
  // size from line to line.
  double _coverFontScale = 1;
  double? _coverFontBase;
  bool get _coverModeActive => _subtitleSettings.coversAnyEnglish;

  /// The game selected in the game library: "GTA 6 telefonunu çevir" is
  /// offered (and works) only while it is GTA 6.
  String? _selectedGameId;
  bool get _gtaPhoneGame => isGta6GameId(_selectedGameId);

  Future<void> _refreshSelectedGame() async {
    try {
      final id = await _ps5Channel.invokeMethod<String>('getSelectedGameId');
      if (mounted && id != _selectedGameId) {
        setState(() => _selectedGameId = id);
      }
    } on PlatformException {
      // Without the answer the GTA 6 phone setting simply stays hidden.
    }
  }
  bool _coversArea(int index) => _subtitleSettings.coversEnglishFor(index);
  bool get _takesGameColours =>
      _subtitleSettings.takesGameColours(_selectedSubtitleIndex);
  bool get _takesEnglishSize =>
      _subtitleSettings.takesEnglishSize(_selectedSubtitleIndex);
  bool get _subtitleBoxLocked =>
      _editingSubtitleBounds && _coversArea(_selectedSubtitleIndex);

  /// Replaces one area's covers ([covers] empty removes them).
  void _setAreaCovers(int area, List<SubtitleCover> covers) {
    final byArea = Map<int, List<SubtitleCover>>.of(_coversByArea);
    if (covers.isEmpty) {
      byArea.remove(area);
    } else {
      byArea[area] = covers;
    }
    final areas = byArea.keys.toList()..sort();
    _coversByArea = byArea;
    _subtitleCovers = List<SubtitleCover>.unmodifiable([
      for (final index in areas) ...byArea[index]!,
    ]);
  }

  void _clearCovers() {
    _coversByArea = <int, List<SubtitleCover>>{};
    _subtitleCovers = const <SubtitleCover>[];
  }

  String _ocrDebugText = '';
  String _ocrStatus = 'OCR bekliyor';
  String _ocrTiming = '';
  bool _settingsLoaded = false;
  int _selectedOcrIndex = 0;
  int _selectedSubtitleIndex = 0;
  final TvOutputService _tvSubtitleClient = TvOutputService.instance;
  Timer? _runtimeSettingsTimer;
  Timer? _subtitleSettingsSaveTimer;
  bool _subtitleSettingsDirty = false;
  final GlobalKey _rectangleControlsKey = GlobalKey();

  /// Whether the OCR panel's "Gelişmiş" group is open.
  bool _ocrAdvancedOpen = false;
  Timer? _reconnectTimer;
  int _reconnectAttempt = 0;
  bool _manualDisconnectRequested = false;
  bool _hasConnectedThisScreen = false;
  StreamSubscription<Object?>? _tvStateSubscription;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _hidePreviewDuringAutoStart = widget.activateSubtitlesOnStart;
    _subtitleSettingsVisible = widget.openSubtitleSettingsOnStart;
    _editingSubtitleBounds =
        widget.openSubtitleSettingsOnStart && _takeRequestedEditor();
    // Options changed on the Ayarlar tab's pages while this screen is open.
    SubtitleSettingsHub.instance.external.addListener(_adoptExternalSettings);
    // Keep the Remote Play preview visible by default. The user can hide it
    // explicitly without stopping the native video surface or OCR sampling.
    _mobilePreviewHidden = false;
    _eventsSubscription = _ps5Events.receiveBroadcastStream().listen(
      _handleEvent,
      onError: (Object error) => setState(() => _error = error.toString()),
    );
    // The TV connecting, dropping or reporting its app version moves the voice.
    _tvStateSubscription = _tvSubtitleClient.connectionStateChanges.listen(
      (_) => _syncVoiceOutput(),
    );
    unawaited(_refreshSessionState());
    unawaited(_refreshSelectedGame());
    const SubtitleSettingsStore().load().then((settings) async {
      if (!mounted) return;
      setState(() {
        _subtitleSettings = settings;
        _settingsLoaded = true;
      });
      SubtitleSettingsHub.instance.live = settings;
      _syncVoiceOutput();
      if (widget.activateSubtitlesOnStart) {
        _tvSubtitleClient.updateSettings(settings);
        await _ps5Channel.invokeMethod<void>(
          'updateSubtitleSettingsRuntime',
          settings.toMap(),
        );
      }
    });
    if (widget.autoConnect) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _connect();
      });
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      unawaited(_refreshSessionStateAfterResume());
    } else {
      unawaited(_persistSubtitleSettings());
    }
  }

  Future<void> _refreshSessionStateAfterResume() async {
    final wasStarting = _starting;
    await _refreshSessionState(force: true);
    if (!mounted || _sessionActive || _manualDisconnectRequested) return;
    if (_hasConnectedThisScreen && _reconnectTimer == null) {
      _handleEvent({
        'type': 'disconnected',
        'message': context.tr(
          "Arka plan dönüşü için Remote Play yeniden kuruluyor.",
        ),
      });
    } else if (wasStarting) {
      _scheduleReconnect(initialFailure: !_hasConnectedThisScreen);
    }
  }

  UsageSession get _usage => UsageStatistics.instance.session;

  void _handleEvent(dynamic raw) {
    if (!mounted || raw is! Map) return;
    final event = Map<String, dynamic>.from(raw);
    switch (event['type']) {
      case 'translationNotificationTapped':
        _showHomeForTranslation();
        break;
      case 'pictureInPictureModeChanged':
        final active = event['active'] == true;
        if (_pictureInPictureMode != active) {
          setState(() => _pictureInPictureMode = active);
        }
        break;
      case 'connecting':
        _usage.connecting();
        _reconnectTimer?.cancel();
        _reconnectTimer = null;
        setState(() {
          _status = _connectingText;
          _error = null;
          _reportLabel = null;
          _sessionActive = true;
          _remotePlaySessionConnected = false;
          _remotePlayVideoReady = false;
          _remotePlayConnected = false;
          _starting = true;
          _stopping = false;
        });
        break;
      case 'connected':
        _usage.connected();
        _hasConnectedThisScreen = true;
        _remotePlaySessionConnected = true;
        _remotePlayVideoReady = true;
        _remotePlayConnected = true;
        _reconnectTimer?.cancel();
        _reconnectTimer = null;
        _reconnectAttempt = 0;
        setState(() {
          _status = "Bağlandı";
          _sessionActive = true;
          _starting = false;
          _stopping = false;
          if (_xbox) _error = null;
        });
        _returnHomeAfterTranslationStarts();
        break;
      case 'xboxProblem':
        final problem = XboxProblem(
          event['problem']?.toString() ?? '',
          code: event['code']?.toString(),
          isFinal: event['final'] == true,
        );
        if (problem.isFinal) _usage.failed(problem.reportLabel);
        setState(() {
          _remotePlaySessionConnected = false;
          _remotePlayVideoReady = false;
          _remotePlayConnected = false;
          _error = problem.text;
          _reportLabel = problem.reportLabel;
          if (problem.isFinal) {
            // "stopped" follows; nothing connects again until the user asks.
            _manualDisconnectRequested = true;
            _hidePreviewDuringAutoStart = false;
          } else {
            _starting = true;
            _status = 'Yeniden bağlanılıyor…';
          }
        });
        break;
      case 'videoOutputRecovering':
        setState(() {
          _remotePlayVideoReady = false;
          _remotePlayConnected = false;
          _status = "Görüntü yenileniyor…";
        });
        break;
      case 'videoOutputReady':
        if (_remotePlaySessionConnected) {
          setState(() {
            _remotePlayVideoReady = true;
            _remotePlayConnected = true;
            _status = "Bağlandı";
          });
        }
        break;
      case 'loginPinRequired':
        setState(() {
          _status = "PS5 kullanıcı giriş PIN’i gerekiyor";
          _error =
              "Konsol kullanıcı PIN ekranını bekliyor. Bu uygulamada PIN girişi henüz eklenmedi.";
        });
        break;
      case 'disconnected':
      case 'stopped':
        if (event['userInitiated'] == true) {
          _manualDisconnectRequested = true;
          _reconnectTimer?.cancel();
          _reconnectTimer = null;
        }
        if (event['fromService'] == true) {
          // Stopped from the notification, or after the console stayed away:
          // the session counts, but nobody is here to be asked for a rating.
          StoreReview.instance.userStopped();
          unawaited(StoreReview.instance.afterSession(mayAsk: false));
          _usage.ended('service');
        }
        if (event['userInitiated'] == true) _usage.ended('user');
        _remotePlayConnected = false;
        _remotePlaySessionConnected = false;
        _remotePlayVideoReady = false;
        final wasConnecting = _starting;
        final hadConnected = _hasConnectedThisScreen;
        final shouldReconnect =
            !_manualDisconnectRequested &&
            (hadConnected || wasConnecting) &&
            !_forgettingConsole &&
            _reconnectAttempt < 4;
        if (!shouldReconnect) {
          _usage.failed(event['reason']?.toString() ?? 'stopped');
        }
        setState(() {
          _status = "Bağlantı kesildi";
          _sessionActive = false;
          _starting = false;
          _stopping = false;
          if (!hadConnected) _hidePreviewDuringAutoStart = false;
        });
        if (event['message'] != null) {
          setState(() => _error = event['message'].toString());
        }
        if (!_xbox && hadConnected && !_manualDisconnectRequested) {
          _checkAccountHint(event['reason']?.toString() ?? '');
        }
        if (shouldReconnect) {
          final message = event['message']?.toString().toLowerCase() ?? '';
          final minimumDelay = message.contains('already in use')
              ? 8
              : message.contains('yüzey') || message.contains('arka plan')
              ? 5
              : null;
          _scheduleReconnect(
            initialFailure: !hadConnected,
            minimumSeconds: minimumDelay,
          );
        }
        break;
      case 'error':
        _remotePlayConnected = false;
        _remotePlaySessionConnected = false;
        _remotePlayVideoReady = false;
        final wasConnecting = _starting;
        final hadConnected = _hasConnectedThisScreen;
        final shouldReconnect =
            !_manualDisconnectRequested &&
            (hadConnected || wasConnecting) &&
            !_forgettingConsole &&
            _reconnectAttempt < 4;
        if (!shouldReconnect) _usage.failed('error');
        setState(() {
          _status = "Bağlantı hatası";
          _error = event['message']?.toString();
          _starting = false;
          if (!hadConnected) _hidePreviewDuringAutoStart = false;
        });
        if (shouldReconnect) {
          final message = event['message']?.toString().toLowerCase() ?? '';
          _scheduleReconnect(
            initialFailure: !hadConnected,
            minimumSeconds: message.contains('already in use') ? 30 : null,
          );
        }
        break;
      case 'ocrDebug':
        final timings = event['timings'];
        setState(() {
          _ocrDebugText = event['text']?.toString() ?? '';
          if (timings is Map) {
            _ocrTiming =
                "kopya ${timings['copyMs'] ?? '?'} ms, kırpma ${timings['cropMs'] ?? '?'} ms, filtre ${timings['preprocessMs'] ?? '?'} ms, OCR ${timings['ocrMs'] ?? '?'} ms (güven ${timings['ocrConfidence'] ?? context.tr("kıyas")}) , ${timings['cropWidth'] ?? '?'}×${timings['cropHeight'] ?? '?'}";
          }
        });
        break;
      case 'subtitleOcrStatus':
        setState(() => _ocrStatus = event['status']?.toString() ?? '');
        break;
      case 'accessChanged':
        unawaited(AccessService.instance.readNativeStatus());
        break;
      case 'trialEnding':
        _showTvNotice(
          context.tr(
            "Ücretsiz denemenin bitmesine {0} dakika kaldı. Paketler mobil uygulamada.",
            [(event['minutes'] as num?)?.toInt() ?? 10],
          ),
        );
        break;
      case 'accessDenied':
        _manualDisconnectRequested = true;
        _reconnectTimer?.cancel();
        final trialEnded = event['reason'] == 'trial_ended';
        _usage.ended(trialEnded ? 'trial_ended' : 'access');
        setState(
          () => _error = trialEnded
              ? "Ücretsiz denemen sona erdi. Çeviriye devam etmek için bir paket seçebilirsin."
              : "Çeviri erişimi sona erdi veya doğrulanamadı. Premium ekranını kontrol et.",
        );
        if (trialEnded) {
          _showTvNotice(
            context.tr(
              "Ücretsiz denemen sona erdi. Devam etmek için mobil uygulamada bir paket seç.",
            ),
          );
        }
        unawaited(AccessService.instance.readNativeStatus());
        break;
      case 'subtitleText':
        // Spoken or shown: either way the translation works.
        _usage.line(event['text']?.toString() ?? '');
        // "Dublaj": the line is spoken from the voice pack instead of shown,
        // here and on the TV (the native side decided before sending it).
        final voiceOnly = event['voiceOnly'] == true;
        if (voiceOnly && turkishVoiceAvailable) {
          debugPrint(
            'GameTranslateDubbing: Dart hides area ${(event['regionIndex'] as num?) ?? 0}',
          );
        }
        // "Seslendirilen satırları boş kutuyla kapat": a line spoken whole, in either
        // dubbing mode, is an empty glass box instead of its translation.
        final glass =
            (voiceOnly || event['voiced'] == true) &&
            _subtitleSettings.coverVoicedLines;
        final text = voiceOnly || glass ? '' : event['text']?.toString() ?? '';
        final index = (event['regionIndex'] as num?)?.toInt() ?? 0;
        final rich = voiceOnly || glass
            ? null
            : SubtitleRichText.fromEvent(event);
        final coverText = glass ? event['text']?.toString() ?? '' : '';
        setState(() {
          while (_subtitleTexts.length <= index) {
            _subtitleTexts.add('');
          }
          _subtitleTexts[index] = text;
          if (coverText.isEmpty) {
            _coverOnlyTexts.remove(index);
          } else {
            _coverOnlyTexts[index] = coverText;
          }
          if (rich == null) {
            _subtitleRich.remove(index);
          } else {
            _subtitleRich[index] = rich;
          }
        });
        _sendSubtitlesToTv();
        if (event['diagnostics'] == true) {
          final memory = event['translationMemory'];
          final id = memory is Map ? memory['id'] : null;
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (!mounted) return;
            final current =
                index < _subtitleTexts.length && _subtitleTexts[index] == text;
            final inRegion =
                index >= 0 &&
                index < _subtitleSettings.effectiveSubtitleRegions.length;
            final result = !current
                ? 'superseded'
                : !_remotePlayConnected
                ? 'disconnected'
                : !inRegion
                ? 'outside_regions'
                : _mobilePreviewHidden && !_pictureInPictureMode
                ? 'preview_hidden'
                : 'frame_built';
            unawaited(
              _ps5Channel
                  .invokeMethod<void>('reportSubtitlePresentation', {
                    'area': index + 1,
                    'result': result,
                    'id': id,
                    'chars': text.length,
                  })
                  .catchError((Object _) {}),
            );
          });
        }
        break;
      case 'subtitleCleared':
        final rawIndex = (event['regionIndex'] as num?)?.toInt();
        setState(() {
          if (rawIndex == null) {
            _subtitleTexts = <String>[];
            _clearCovers();
            _subtitleRich = <int, SubtitleRichText>{};
            _coverOnlyTexts = <int, String>{};
            _glassCoverAreas = <int>{};
          } else if (rawIndex >= 0 && rawIndex < _subtitleTexts.length) {
            _subtitleTexts[rawIndex] = '';
            _subtitleRich.remove(rawIndex);
            _coverOnlyTexts.remove(rawIndex);
            _glassCoverAreas.remove(rawIndex);
          }
        });
        _sendSubtitlesToTv(covers: rawIndex == null ? const [] : null);
        break;
      // Dublaj from the TV: the native player sends each recording as it starts.
      case 'voiceClip':
        final data = event['data'];
        if (data is Uint8List) {
          _tvSubtitleClient.sendVoice(
            'play',
            id: (event['id'] as num?)?.toInt(),
            data: data,
            rate: (event['rate'] as num?)?.toDouble(),
            volume: (event['volume'] as num?)?.toDouble(),
            format: event['format'] as String?,
            sampleRate: (event['sampleRate'] as num?)?.toInt(),
            channels: (event['channels'] as num?)?.toInt(),
          );
        }
        break;
      case 'voiceRate':
        _tvSubtitleClient.sendVoice(
          'rate',
          id: (event['id'] as num?)?.toInt(),
          rate: (event['rate'] as num?)?.toDouble(),
        );
        break;
      case 'voiceStop':
        _tvSubtitleClient.sendVoice('stop');
        break;
      case 'subtitleCovers':
        final index = (event['regionIndex'] as num?)?.toInt() ?? 0;
        if (index < 0) break;
        final rawItems = event['items'];
        final covers = rawItems is List
            ? rawItems
                  .map(SubtitleCover.tryParse)
                  .whereType<SubtitleCover>()
                  .toList(growable: false)
            : const <SubtitleCover>[];
        // A spoken line (either dubbing mode): its covers become empty glass over
        // the English, or go away when that option is off.
        final voiceOnly = event['voiceOnly'] == true;
        final glass =
            (voiceOnly || event['voiced'] == true) &&
            _subtitleSettings.coverVoicedLines;
        setState(() {
          _setAreaCovers(
            index,
            voiceOnly && !glass ? const <SubtitleCover>[] : covers,
          );
          if (glass) {
            _glassCoverAreas.add(index);
          } else {
            _glassCoverAreas.remove(index);
          }
        });
        if (_tvNotice != null) {
          _sendSubtitlesToTv(covers: _tvCovers());
        } else {
          _tvSubtitleClient.updateCovers(_tvCovers(), _subtitleSettings);
        }
        break;
    }
  }

  SubtitleSettings get _selectedSubtitleSettings =>
      _subtitleSettings.settingsForSubtitle(_selectedSubtitleIndex);

  OcrRegionSettings get _selectedOcrSettings =>
      _subtitleSettings.effectiveOcrSettings[_selectedOcrIndex];

  void _updateSelectedSubtitleSettings(SubtitleSettings settings) =>
      _updateSubtitleSettings(
        _subtitleSettings.withSubtitleStyle(_selectedSubtitleIndex, settings),
      );

  void _updateSelectedOcrSettings(OcrRegionSettings settings) =>
      _updateSubtitleSettings(
        _subtitleSettings.withOcrSettings(_selectedOcrIndex, settings),
      );

  void _setCoverEnglishSubtitle(int index, bool enabled) {
    final all = _subtitleSettings.effectiveOcrSettings;
    if (index < 0 || index >= all.length) return;
    final current = all[index];
    if (current.coverEnglishSubtitle == enabled) return;
    setState(() {
      _setAreaCovers(index, const <SubtitleCover>[]);
      _coverFontScale = 1;
      _coverFontBase = null;
    });
    _updateSubtitleSettings(
      _subtitleSettings.withOcrSettings(
        index,
        current.copyWith(coverEnglishSubtitle: enabled),
      ),
    );
  }

  void _updateSubtitleSettings(SubtitleSettings settings) {
    if (!_settingsLoaded) return;
    // Subtitle areas that follow their OCR area move with it.
    settings = settings.withFollowingSubtitles();
    setState(() {
      _subtitleSettings = settings;
    });
    SubtitleSettingsHub.instance.live = settings;
    _syncVoiceOutput();
    _subtitleSettingsDirty = true;
    _subtitleSettingsSaveTimer?.cancel();
    _subtitleSettingsSaveTimer = Timer(const Duration(milliseconds: 300), () {
      unawaited(_persistSubtitleSettings());
    });
    _tvSubtitleClient.updateSettings(settings);
    _runtimeSettingsTimer?.cancel();
    _runtimeSettingsTimer = Timer(const Duration(milliseconds: 120), () {
      _ps5Channel.invokeMethod<void>(
        'updateSubtitleSettingsRuntime',
        settings.toMap(),
      );
    });
  }

  /// Shows the settings panel. It may be open already: left open when the home
  /// screen came over this one, or asked for twice (the translation
  /// notification waits for the same home screen). It then stays open.
  void _openSubtitleSettings() {
    unawaited(_refreshSelectedGame());
    setState(() {
      _editingSubtitleBounds = _takeRequestedEditor(
        otherwise: !_subtitleSettingsVisible || _editingSubtitleBounds,
      );
      _subtitleSettingsVisible = true;
    });
  }

  /// Whether the settings panel shows the subtitle look (true) or the OCR
  /// areas, as the Ayarlar tab asked; [otherwise] when it asked for neither.
  bool _takeRequestedEditor({bool otherwise = true}) {
    final hub = SubtitleSettingsHub.instance;
    final requested = hub.requestedEditor;
    hub.requestedEditor = null;
    return requested == null
        ? otherwise
        : requested == SubtitleEditor.appearance;
  }

  /// Settings the Ayarlar tab saved while this screen is open (under the
  /// home screen during a translation): shown, sent to the TV and the OCR at
  /// once; this screen's own copy never writes them back over.
  void _adoptExternalSettings() {
    final settings = SubtitleSettingsHub.instance.external.value;
    if (settings == null ||
        !mounted ||
        !_settingsLoaded ||
        identical(settings, _subtitleSettings)) {
      return;
    }
    _subtitleSettingsSaveTimer?.cancel();
    _subtitleSettingsDirty = false;
    setState(() {
      _subtitleSettings = settings;
      // Another game may have fewer areas.
      _selectedOcrIndex = _selectedOcrIndex.clamp(
        0,
        settings.effectiveOcrRegions.length - 1,
      );
      _selectedSubtitleIndex = _selectedSubtitleIndex.clamp(
        0,
        settings.effectiveSubtitleRegions.length - 1,
      );
    });
    _tvSubtitleClient.updateSettings(settings);
    // "Dublaj sesi TV'den gelsin" and the volume live on the Ayarlar tab.
    _syncVoiceOutput();
    _runtimeSettingsTimer?.cancel();
    unawaited(
      _ps5Channel.invokeMethod<void>(
        'updateSubtitleSettingsRuntime',
        settings.toMap(),
      ),
    );
  }

  Future<void> _showHomeForTranslation() async {
    await _refreshSessionStateAfterResume();
    if (!mounted) return;
    final openSettings = await widget.onBackgroundTranslation?.call();
    if (openSettings == true && mounted) _openSubtitleSettings();
  }

  void _returnHomeAfterTranslationStarts() {
    if (!widget.activateSubtitlesOnStart ||
        _returnedHomeForTranslation ||
        widget.onTranslationReady == null) {
      return;
    }
    _returnedHomeForTranslation = true;
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      if (!mounted) return;
      final homeRoute = widget.onTranslationReady!.call();
      await Future<void>.delayed(const Duration(milliseconds: 450));
      if (mounted && _hidePreviewDuringAutoStart) {
        setState(() => _hidePreviewDuringAutoStart = false);
      }
      final openSettings = await homeRoute;
      if (openSettings == true && mounted) _openSubtitleSettings();
    });
  }

  Future<bool> _persistSubtitleSettings({bool force = false}) async {
    _subtitleSettingsSaveTimer?.cancel();
    if (!_settingsLoaded || (!_subtitleSettingsDirty && !force)) return true;
    final settings = _subtitleSettings;
    _subtitleSettingsDirty = false;
    try {
      const store = SubtitleSettingsStore();
      // The translation languages are chosen on the home screen. This screen
      // keeps a copy loaded when it opened, so write back the stored language
      // pair instead of a choice that may have changed since.
      final stored = await store.load();
      await store.save(
        settings.copyWith(
          sourceLanguageCode: stored.sourceLanguageCode,
          targetLanguageCode: stored.targetLanguageCode,
        ),
      );
      return true;
    } on PlatformException catch (error) {
      if (identical(_subtitleSettings, settings)) _subtitleSettingsDirty = true;
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              context.tr("Altyazı ayarları kaydedilemedi: {0}", [
                error.message ?? error.code,
              ]),
            ),
          ),
        );
      }
      return false;
    }
  }

  Future<void> _saveSubtitleSettings({bool closePanel = false}) async {
    if (!await _persistSubtitleSettings(force: true)) return;
    if (!mounted) return;
    setState(() {
      _subtitleSettingsVisible = !closePanel;
    });
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(context.tr("Altyazı ayarları kaydedildi."))),
    );
  }

  Future<void> _refreshSessionState({bool force = false}) async {
    try {
      final state = await _ps5Channel.invokeMapMethod<String, dynamic>(
        'getSessionState',
      );
      if (!mounted || state == null) return;
      final active = state['active'] == true;
      final sessionConnected = state['connected'] == true;
      final videoReady = state['videoReady'] == true;
      final connected = sessionConnected && videoReady;
      if (active) {
        // Reattach the preview; the decoder and OCR keep the same output
        // while the Activity or route is hidden.
        unawaited(_ps5Channel.invokeMethod<void>('recoverVideoOutput'));
      }
      if (_starting && !active && !force) return;
      setState(() {
        _sessionActive = active;
        _remotePlaySessionConnected = sessionConnected;
        _remotePlayVideoReady = videoReady;
        _remotePlayConnected = connected;
        _starting = active && !sessionConnected;
        if (connected) {
          _status = "Bağlandı";
          _hasConnectedThisScreen = true;
        } else if (sessionConnected) {
          _status = "Görüntü yenileniyor…";
        } else if (active) {
          _status = _connectingText;
        } else {
          _status = "Remote Play açık değil";
        }
      });
      if (connected) _returnHomeAfterTranslationStarts();
    } on PlatformException {
      if (mounted && !_starting && !force) {
        setState(() {
          _sessionActive = false;
          _remotePlaySessionConnected = false;
          _remotePlayVideoReady = false;
          _remotePlayConnected = false;
        });
      }
    }
  }

  Future<void> _testOcrSelectedRegion() async {
    setState(() => _ocrStatus = "Seçili alan tek karede taranıyor…");
    try {
      await _ps5Channel.invokeMethod<Object?>(
        'testOcrSelectedRegion',
        _selectedOcrIndex,
      );
    } on PlatformException catch (error) {
      if (mounted) setState(() => _ocrStatus = error.message ?? error.code);
    }
  }

  Future<void> _resetEditedRect() async {
    const defaults = SubtitleSettings();
    final subtitleIndex = _selectedSubtitleIndex;
    if (_editingSubtitleBounds &&
        subtitleIndex > 0 &&
        subtitleIndex < _subtitleSettings.effectiveOcrRegions.length) {
      // An added area's subtitle goes back onto its OCR area and follows it again.
      _updateSubtitleSettings(
        _subtitleSettings.withSubtitleFollowing({subtitleIndex: true}),
      );
      if (await _persistSubtitleSettings() && mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(context.tr("Seçili alan sıfırlandı ve kaydedildi.")),
          ),
        );
      }
      return;
    }
    final updated = _subtitleSettings.copyWith(
      ocrRegion: _editingSubtitleBounds
          ? _subtitleSettings.ocrRegion
          : _subtitleSettings.effectiveOcrRegions[_selectedOcrIndex],
      ocrRegions: _editingSubtitleBounds
          ? _subtitleSettings.ocrRegions
          : _replaceOcrRegion(
              _subtitleSettings.startingOcrRegion(_selectedOcrIndex),
            ),
      subtitleBounds: _editingSubtitleBounds
          ? _subtitleSettings.effectiveSubtitleRegions.first
          : _subtitleSettings.subtitleBounds,
      subtitleRegions: _editingSubtitleBounds
          ? _replaceSubtitleRegion(defaults.subtitleBounds)
          : _subtitleSettings.subtitleRegions,
    );
    _updateSubtitleSettings(updated);
    if (await _persistSubtitleSettings() && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(context.tr("Seçili alan sıfırlandı ve kaydedildi.")),
        ),
      );
    }
  }

  List<NormalizedRect> _replaceOcrRegion(NormalizedRect value) {
    final regions = List<NormalizedRect>.of(
      _subtitleSettings.effectiveOcrRegions,
    );
    regions[_selectedOcrIndex] = value;
    return regions;
  }

  NormalizedRect get _selectedSubtitleBounds =>
      _subtitleSettings.effectiveSubtitleRegions[_selectedSubtitleIndex.clamp(
        0,
        _subtitleSettings.effectiveSubtitleRegions.length - 1,
      )];

  NormalizedRect get _editedRect => _editingSubtitleBounds
      ? _selectedSubtitleBounds
      : _subtitleSettings.effectiveOcrRegions[_selectedOcrIndex.clamp(
          0,
          _subtitleSettings.effectiveOcrRegions.length - 1,
        )];

  void _updateEditedRect(NormalizedRect value) {
    if (_editingSubtitleBounds) {
      _updateSelectedSubtitleRegion(value);
    } else {
      _updateSubtitleSettings(
        _subtitleSettings.copyWith(
          ocrRegion: value,
          ocrRegions: _replaceOcrRegion(value),
        ),
      );
    }
  }

  void _centerAllEditedRegions() {
    NormalizedRect centered(NormalizedRect rect) => NormalizedRect(
      left: (1 - rect.width) / 2,
      top: (1 - rect.height) / 2,
      width: rect.width,
      height: rect.height,
    );

    if (_editingSubtitleBounds) {
      final regions = _subtitleSettings.effectiveSubtitleRegions
          .map(centered)
          .toList(growable: false);
      _updateSubtitleSettings(
        _subtitleSettings
            .copyWith(subtitleBounds: regions.first, subtitleRegions: regions)
            .withSubtitleFollowing({
              for (var index = 0; index < regions.length; index++) index: false,
            }),
      );
    } else {
      final regions = _subtitleSettings.effectiveOcrRegions
          .map(centered)
          .toList(growable: false);
      _updateSubtitleSettings(
        _subtitleSettings.copyWith(
          ocrRegion: regions.first,
          ocrRegions: regions,
        ),
      );
    }
  }

  String _percentLabel(double value) {
    final percent = value * 100;
    return percent == percent.roundToDouble()
        ? '${percent.round()}%'
        : '${percent.toStringAsFixed(1)}%';
  }

  /// One position or size slider of the area being edited: name and value on
  /// a line, the slider below. A value the area's size leaves no room for is
  /// shown with a disabled slider.
  Widget _coordinateControl({
    required String title,
    required IconData icon,
    required double value,
    required double min,
    required double max,
    required ValueChanged<double> onChanged,
    VoidCallback? onCenter,
    Color? accent,
  }) {
    final color = accent ?? _panelAccent;
    final movable = max - min >= 0.005;
    var divisions = ((max - min) * 200).round().clamp(2, 200);
    if (divisions.isOdd) divisions++;
    return _sliderRow(
      icon: icon,
      label: title,
      value: _percentLabel(value.clamp(0.0, 1.0).toDouble()),
      color: color,
      current: movable ? value : 0.5,
      min: movable ? min : 0,
      max: movable ? max : 1,
      divisions: movable ? divisions : null,
      onChanged: movable ? onChanged : null,
      trailing: onCenter == null
          ? null
          : IconButton(
              tooltip: context.tr("Tam ortaya hizala · %50"),
              visualDensity: VisualDensity.compact,
              constraints: const BoxConstraints(minWidth: 34, minHeight: 30),
              padding: EdgeInsets.zero,
              onPressed: movable ? onCenter : null,
              icon: Icon(Icons.filter_center_focus, color: color, size: 18),
            ),
    );
  }

  Widget _buildRectangleControls() {
    final rect = _editedRect;
    final centerX = rect.left + rect.width / 2;
    final centerY = rect.top + rect.height / 2;
    final minX = rect.width / 2;
    final maxX = 1 - rect.width / 2;
    final minY = rect.height / 2;
    final maxY = 1 - rect.height / 2;
    final maxWidth = math
        .min(centerX * 2, (1 - centerX) * 2)
        .clamp(0.04, 1.0)
        .toDouble();

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Expanded(
              child: Text(
                _editingSubtitleBounds &&
                        !_selectedSubtitleSettings.backgroundFitToText
                    ? context.tr("Arka plan konumu ve boyutu")
                    : context.tr("Konum ve boyut"),
                style: const TextStyle(
                  fontWeight: FontWeight.w700,
                  fontSize: 14,
                ),
              ),
            ),
            IconButton(
              tooltip: context.tr("Tümünü ortala"),
              visualDensity: VisualDensity.compact,
              onPressed: _centerAllEditedRegions,
              icon: Icon(
                Icons.center_focus_strong,
                size: 20,
                color: _panelAccent,
              ),
            ),
            IconButton(
              tooltip: _editingSubtitleBounds
                  ? context.tr("Altyazı kutusunu sıfırla")
                  : context.tr("Seçili OCR alanını sıfırla"),
              visualDensity: VisualDensity.compact,
              onPressed: _resetEditedRect,
              icon: const Icon(
                Icons.restart_alt,
                size: 20,
                color: Color(0xFF9FABC6),
              ),
            ),
          ],
        ),
        _coordinateControl(
          title: context.tr("Yatay merkez"),
          icon: Icons.swap_horiz_rounded,
          value: centerX,
          min: minX,
          max: maxX,
          onCenter: () => _updateEditedRect(
            NormalizedRect(
              left: (1 - rect.width) / 2,
              top: rect.top,
              width: rect.width,
              height: rect.height,
            ),
          ),
          onChanged: (value) => _updateEditedRect(
            NormalizedRect(
              left: value - rect.width / 2,
              top: rect.top,
              width: rect.width,
              height: rect.height,
            ),
          ),
        ),
        _coordinateControl(
          title: context.tr("Dikey merkez"),
          icon: Icons.swap_vert_rounded,
          value: centerY,
          min: minY,
          max: maxY,
          onCenter: () => _updateEditedRect(
            NormalizedRect(
              left: rect.left,
              top: (1 - rect.height) / 2,
              width: rect.width,
              height: rect.height,
            ),
          ),
          onChanged: (value) => _updateEditedRect(
            NormalizedRect(
              left: rect.left,
              top: value - rect.height / 2,
              width: rect.width,
              height: rect.height,
            ),
          ),
        ),
        _coordinateControl(
          title: context.tr("Genişlik"),
          icon: Icons.crop_16_9_rounded,
          value: rect.width,
          min: 0.04,
          max: maxWidth,
          accent: const Color(0xFF9A8CFF),
          onChanged: (value) => _updateEditedRect(
            NormalizedRect(
              left: centerX - value / 2,
              top: rect.top,
              width: value,
              height: rect.height,
            ),
          ),
        ),
        _coordinateControl(
          title: context.tr("Yükseklik"),
          icon: Icons.height,
          value: rect.height,
          min: 0.04,
          // Let the area grow beyond its current distance to an edge. Keep
          // the center where possible, then shift it inward as needed so the
          // enlarged rectangle remains inside the video frame.
          max: 1.0,
          accent: const Color(0xFF9A8CFF),
          onChanged: (value) {
            final nextCenterY = centerY
                .clamp(value / 2, 1 - value / 2)
                .toDouble();
            _updateEditedRect(
              NormalizedRect(
                left: rect.left,
                top: nextCenterY - value / 2,
                width: rect.width,
                height: value,
              ),
            );
          },
        ),
      ],
    );
  }

  List<NormalizedRect> _replaceSubtitleRegion(NormalizedRect value) {
    final regions = List<NormalizedRect>.of(
      _subtitleSettings.effectiveSubtitleRegions,
    );
    final index = _selectedSubtitleIndex.clamp(0, regions.length - 1);
    regions[index] = value;
    return regions;
  }

  void _updateSelectedSubtitleRegion(NormalizedRect value) {
    final regions = _replaceSubtitleRegion(value);
    final index = _selectedSubtitleIndex.clamp(0, regions.length - 1);
    // Moving the subtitle area by hand gives it its own place.
    _updateSubtitleSettings(
      _subtitleSettings
          .copyWith(subtitleBounds: regions.first, subtitleRegions: regions)
          .withSubtitleFollowing({index: false}),
    );
  }

  void _addSubtitleRegion() {
    if (_subtitleSettings.effectiveSubtitleRegions.length >= 12) return;
    final regions =
        List<NormalizedRect>.of(_subtitleSettings.effectiveSubtitleRegions)
          ..add(
            const NormalizedRect(
              left: 0.28,
              top: 0.70,
              width: 0.44,
              height: 0.12,
            ),
          );
    setState(() => _selectedSubtitleIndex = regions.length - 1);
    _updateSubtitleSettings(
      _subtitleSettings.copyWith(
        subtitleBounds: regions.first,
        subtitleRegions: regions,
        subtitleStyles: [
          ..._subtitleSettings.effectiveSubtitleStyles,
          const SubtitleAppearance(),
        ],
      ),
    );
  }

  void _removeSelectedSubtitleRegion() {
    final regions = List<NormalizedRect>.of(
      _subtitleSettings.effectiveSubtitleRegions,
    );
    if (regions.length <= 1) return;
    final removed = _selectedSubtitleIndex.clamp(0, regions.length - 1);
    final styles = _subtitleSettings.effectiveSubtitleStyles;
    styles.removeAt(removed);
    regions.removeAt(removed);
    setState(() => _selectedSubtitleIndex = 0);
    // Later subtitle areas moved up a number, so they no longer match their
    // OCR areas; they keep their places instead of following.
    final ocrCount = _subtitleSettings.effectiveOcrRegions.length;
    _updateSubtitleSettings(
      styles.first
          .applyTo(_subtitleSettings)
          .copyWith(
            subtitleBounds: regions.first,
            subtitleRegions: regions,
            subtitleStyles: styles,
          )
          .withSubtitleFollowing({
            for (var index = removed; index < ocrCount; index++) index: false,
          }),
    );
  }

  void _removeSelectedOcrRegion() {
    final ocrSettings = _subtitleSettings.effectiveOcrSettings;
    if (ocrSettings.length <= 1) return;
    final index = _selectedOcrIndex.clamp(0, ocrSettings.length - 1);
    final followed = ocrSettings[index].subtitleFollowsOcr;
    final regions = List<NormalizedRect>.of(
      _subtitleSettings.effectiveOcrRegions,
    )..removeAt(index);
    final settings = ocrSettings..removeAt(index);
    final modes = List<int>.of(_subtitleSettings.effectiveOcrPreprocessingModes)
      ..removeAt(index);
    final dialogueFilters = List<bool>.of(
      _subtitleSettings.effectiveOcrDialogueFilters,
    )..removeAt(index);
    final subtitleRegions = List<NormalizedRect>.of(
      _subtitleSettings.effectiveSubtitleRegions,
    );
    final styles = _subtitleSettings.effectiveSubtitleStyles;
    // The subtitle area made for this OCR area goes with it. Otherwise the
    // subtitle areas keep their numbers while later OCR areas move up, so
    // those no longer follow.
    final removeSubtitle =
        followed &&
        index < subtitleRegions.length &&
        subtitleRegions.length > 1;
    if (removeSubtitle) {
      subtitleRegions.removeAt(index);
      styles.removeAt(index);
    } else {
      for (var later = index; later < settings.length; later++) {
        settings[later] = settings[later].copyWith(subtitleFollowsOcr: false);
      }
    }
    setState(() {
      _selectedOcrIndex = 0;
      if (_selectedSubtitleIndex >= subtitleRegions.length) {
        _selectedSubtitleIndex = 0;
      }
    });
    final base = removeSubtitle
        ? styles.first.applyTo(_subtitleSettings)
        : _subtitleSettings;
    _updateSubtitleSettings(
      base.copyWith(
        ocrRegion: regions.first,
        ocrRegions: regions,
        ocrRegionSettings: settings,
        sampleRateHz: settings.first.sampleRateHz,
        ocrCaptureScale: settings.first.ocrCaptureScale,
        holdSeconds: settings.first.holdSeconds,
        autoHideAfterSeconds: settings.first.autoHideAfterSeconds,
        ocrPreprocessingMode: settings.first.ocrPreprocessingMode,
        ocrDialogueFilter: settings.first.ocrDialogueFilter,
        ocrPreprocessingModes: modes,
        ocrDialogueFilters: dialogueFilters,
        subtitleBounds: subtitleRegions.first,
        subtitleRegions: subtitleRegions,
        subtitleStyles: styles,
      ),
    );
  }

  /// Every OCR area back where the game starts with it, with a way back.
  Future<void> _restoreGameOcrAreas() async {
    final before = _subtitleSettings;
    _showOcrAreas(before.withGameOcrAreas());
    if (!await _persistSubtitleSettings() || !mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        persist: false,
        content: Text(context.tr("Oyunun hazır OCR alanları yerleştirildi.")),
        action: SnackBarAction(
          label: context.tr("Geri al"),
          onPressed: () {
            if (!mounted) return;
            _showOcrAreas(_subtitleSettings.withOcrAreasOf(before));
          },
        ),
      ),
    );
  }

  void _showOcrAreas(SubtitleSettings settings) {
    _updateSubtitleSettings(settings);
    setState(() {
      _selectedOcrIndex = _selectedOcrIndex.clamp(
        0,
        settings.effectiveOcrRegions.length - 1,
      );
      _selectedSubtitleIndex = _selectedSubtitleIndex.clamp(
        0,
        settings.effectiveSubtitleRegions.length - 1,
      );
    });
  }

  void _addOcrRegion() {
    if (_subtitleSettings.effectiveOcrRegions.length >= 12) return;
    final existing = _subtitleSettings.effectiveOcrRegions;
    final regions = List<NormalizedRect>.of(existing)
      ..add(_subtitleSettings.startingOcrRegion(existing.length));
    // A new OCR area gets its subtitle area in the same place, which follows
    // it until the user moves the subtitle somewhere else.
    final index = regions.length - 1;
    final subtitleRegions = List<NormalizedRect>.of(
      _subtitleSettings.effectiveSubtitleRegions,
    );
    final styles = _subtitleSettings.effectiveSubtitleStyles;
    final createsSubtitle = subtitleRegions.length <= index;
    while (subtitleRegions.length <= index) {
      subtitleRegions.add(regions[subtitleRegions.length]);
      styles.add(styles.first);
    }
    final settings = [
      ..._subtitleSettings.effectiveOcrSettings,
      OcrRegionSettings(
        sampleRateHz: addedOcrRegionSampleRateHz,
        subtitleFollowsOcr: createsSubtitle,
      ),
    ];
    setState(() => _selectedOcrIndex = index);
    _updateSubtitleSettings(
      _subtitleSettings.copyWith(
        ocrRegions: regions,
        ocrRegionSettings: settings,
        ocrPreprocessingModes: settings
            .map((s) => s.ocrPreprocessingMode)
            .toList(),
        ocrDialogueFilters: settings.map((s) => s.ocrDialogueFilter).toList(),
        subtitleBounds: subtitleRegions.first,
        subtitleRegions: subtitleRegions,
        subtitleStyles: styles,
      ),
    );
  }

  Rect _pixelsFor(NormalizedRect rect, Size size) => Rect.fromLTWH(
    rect.left * size.width,
    rect.top * size.height,
    rect.width * size.width,
    rect.height * size.height,
  );

  Widget _buildVideoSurface() => AspectRatio(
    aspectRatio: 16 / 9,
    child: LayoutBuilder(
      builder: (context, constraints) {
        final size = Size(constraints.maxWidth, constraints.maxHeight);
        return Stack(
          fit: StackFit.expand,
          children: [
            if (defaultTargetPlatform == TargetPlatform.iOS)
              const UiKitView(
                viewType: _videoViewType,
                creationParamsCodec: StandardMessageCodec(),
              )
            else
              const AndroidView(
                viewType: _videoViewType,
                creationParamsCodec: StandardMessageCodec(),
              ),
            if (!_remotePlayConnected)
              Positioned.fill(
                child: ColoredBox(
                  color: Colors.black,
                  child: Center(
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(
                          Icons.videocam_off_outlined,
                          size: 34,
                          color: Colors.white54,
                        ),
                        const SizedBox(height: 8),
                        Flexible(
                          child: Text(
                            context.trMessage(
                              _starting ||
                                      _reconnectTimer != null ||
                                      (_remotePlaySessionConnected &&
                                          !_remotePlayVideoReady)
                                  ? _status
                                  : context.tr("Remote Play açık değil"),
                            ),
                            style: TextStyle(color: Colors.white70),
                            textAlign: TextAlign.center,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ),
                        const SizedBox(height: 4),
                        Flexible(
                          child: Text(
                            _starting ||
                                    _reconnectTimer != null ||
                                    (_remotePlaySessionConnected &&
                                        !_remotePlayVideoReady)
                                ? context.tr(
                                    "Remote Play bağlantısı korunuyor; görüntü yüzeyi yenileniyor.",
                                  )
                                : context.tr(
                                    "Canlı oyun görüntüsü bağlantı kurulunca görünür.",
                                  ),
                            style: TextStyle(
                              color: Colors.white54,
                              fontSize: 12,
                            ),
                            textAlign: TextAlign.center,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            if ((_remotePlayConnected && _subtitleText.isNotEmpty) ||
                (_subtitleSettingsVisible && _editingSubtitleBounds))
              for (
                var index = 0;
                index < _subtitleSettings.effectiveSubtitleRegions.length;
                index++
              )
                if (!_coversArea(index))
                  Positioned.fromRect(
                    key: ValueKey('subtitle-output-$index'),
                    rect: _pixelsFor(
                      _subtitleSettings.effectiveSubtitleRegions[index],
                      size,
                    ),
                    child: IgnorePointer(
                      child: _buildSubtitlePreview(index, size),
                    ),
                  ),
            if ((_coverModeActive ||
                    _gtaPhoneGame ||
                    _subtitleSettings.screenTextActive) &&
                _remotePlayConnected)
              for (final cover in _subtitleCovers)
                if (_coversArea(cover.area) ||
                    isGtaPhoneArea(cover.area) ||
                    (isScreenTextArea(cover.area) &&
                        _subtitleSettings.screenTextActive))
                  _buildSubtitleCover(cover, size),
            if (_subtitleSettingsVisible &&
                _subtitleBoxLocked &&
                ((_coversByArea[_selectedSubtitleIndex]?.isEmpty ?? true) ||
                    !_remotePlayConnected))
              _buildSubtitleCover(_sampleCover(_selectedSubtitleIndex), size),
            if (_subtitleSettingsVisible && !_subtitleBoxLocked)
              NormalizedRectEditor(
                value: _editingSubtitleBounds
                    ? _selectedSubtitleBounds
                    : _subtitleSettings.effectiveOcrRegions[_selectedOcrIndex
                          .clamp(
                            0,
                            _subtitleSettings.effectiveOcrRegions.length - 1,
                          )],
                onChanged: (value) {
                  if (_editingSubtitleBounds) {
                    _updateSelectedSubtitleRegion(value);
                  } else {
                    _updateSubtitleSettings(
                      _subtitleSettings.copyWith(
                        ocrRegion: value,
                        ocrRegions: _replaceOcrRegion(value),
                      ),
                    );
                  }
                },
                label: _editingSubtitleBounds
                    ? (_selectedSubtitleSettings.backgroundFitToText
                          ? context.tr("Altyazı alanı")
                          : context.tr("Arka plan alanı"))
                    : context.tr("OCR alanı"),
                fillArea: !_editingSubtitleBounds,
                color: _editingSubtitleBounds
                    ? const Color(0xFF5B97FF)
                    : const Color(0xFFFFC857),
              ),
          ],
        );
      },
    ),
  );

  /// A sample line over OCR area [area] so the look can be tuned without live text.
  SubtitleCover _sampleCover(int area) {
    final regions = _subtitleSettings.effectiveOcrRegions;
    final ocr = regions[area.clamp(0, regions.length - 1)];
    final height = math.min(ocr.height * 0.4, 0.05);
    return SubtitleCover(
      id: -1,
      text: context.tr("Altyazı önizlemesi"),
      rect: NormalizedRect(
        left: ocr.left + ocr.width * 0.25,
        top: ocr.top + (ocr.height - height) / 2,
        width: ocr.width * 0.5,
        height: height,
      ),
      lineHeight: height,
      area: area,
    );
  }

  double _coverFontScaleFor(
    String text,
    double fontSize,
    double maxWidth,
    SubtitleSettings settings,
  ) {
    if (_coverFontBase != settings.fontSize) {
      _coverFontBase = settings.fontSize;
      _coverFontScale = 1;
    }
    if (_coverFontScale < 1 || text.isEmpty || maxWidth <= 0) {
      return _coverFontScale;
    }
    final painter = TextPainter(
      text: TextSpan(
        text: text,
        style: TextStyle(
          fontSize: fontSize,
          height: 1,
          fontWeight: settings.bold ? FontWeight.bold : FontWeight.normal,
        ),
      ),
      textDirection: TextDirection.ltr,
      textScaler: MediaQuery.textScalerOf(context),
    )..layout(maxWidth: maxWidth);
    final lines = painter.computeLineMetrics().length;
    painter.dispose();
    // Shrink once, then keep that size for the rest of the session.
    if (lines > 3) _coverFontScale = 0.8;
    return _coverFontScale;
  }

  /// Draws a translation over the English line it replaces. The box keeps a
  /// margin around the English text and grows with the translation, but stays
  /// centred on the original line.
  Widget _buildSubtitleCover(SubtitleCover cover, Size size) {
    if (isGtaPhoneNoteArea(cover.area)) return _buildPhoneNoteCover(cover, size);
    final settings =
        (isGtaPhoneArea(cover.area)
                ? _gtaPhoneCoverSettings(cover.area)
                // Screen text has the first area's look (subtitle_presentation).
                : _subtitleSettings.drawnSettingsFor(
                    isScreenTextArea(cover.area) ? 0 : cover.area,
                  ))
            // A screen text cover in the game's own colours, as the TV (1.0.9) draws it.
            .copyWith(
              centered: true,
              backgroundColor: cover.background,
              textColor: cover.textColor,
            );
    final tvHeightDp = _tvSubtitleClient.tvDisplayHeightDp;
    final previewScale = tvHeightDp == null || tvHeightDp <= 0
        ? 1.0
        : size.height / tvHeightDp;
    final box = _pixelsFor(cover.rect, size);
    if (cover.fit) {
      return _buildLabelCover(
        cover,
        box,
        settings,
        previewScale,
        // GTA 6 phone bubbles: round corners like the game's, as on the TV.
        radius: isGtaPhoneArea(cover.area)
            ? math.min(
                cover.lineHeight * size.height * gtaPhoneCornerLines,
                math.min(box.width, box.height) / 2,
              )
            : 3,
      );
    }
    final margin = math.max(3.0, cover.lineHeight * size.height * 0.35);
    final minWidth = math.min(size.width, box.width + margin * 2);
    final minHeight = math.min(size.height, box.height + margin * 2);
    final maxWidth = math.min(
      size.width * 0.92,
      math.max(minWidth, math.max(box.width * 1.6, size.width * 0.5)),
    );
    final textPadding =
        _subtitleSettings.backgroundStyle == SubtitleBackgroundStyle.aurora
        ? AuroraSubtitleBox.padding
        : const EdgeInsets.symmetric(horizontal: 4, vertical: 1);
    final baseFont = settings.fontSize * previewScale;
    final fontSize =
        baseFont *
        _coverFontScaleFor(
          cover.text,
          baseFont,
          maxWidth - textPadding.horizontal,
          settings,
        );
    final maxHeight = math.min(
      size.height,
      math.max(minHeight, fontSize * 4.6 + 6),
    );
    var rect = Rect.fromCenter(
      center: box.center,
      width: maxWidth,
      height: maxHeight,
    );
    rect = rect.shift(
      Offset(
        rect.left < 0
            ? -rect.left
            : (rect.right > size.width ? size.width - rect.right : 0),
        rect.top < 0
            ? -rect.top
            : (rect.bottom > size.height ? size.height - rect.bottom : 0),
      ),
    );
    final background = Color(settings.effectiveBackgroundColor);
    final glassOnly = _glassCoverAreas.contains(cover.area);
    final coverText = GameSubtitleText(
      text: cover.text,
      settings: settings,
      fontSize: fontSize,
      icons: cover.icons,
      iconGlyphs: cover.iconGlyphs,
      speakerColors: cover.speakerColors,
    );
    Widget coverBox(Widget child) {
      final style = _subtitleSettings.backgroundStyle;
      if (glassOnly || style != SubtitleBackgroundStyle.flat) {
        return _styledSubtitleBox(
          style,
          color: background,
          // Over the English: a spoken line's empty box always hides it.
          tint: glassOnly
              ? math.max(
                  FrostedSubtitleBox.spokenTint,
                  settings.backgroundOpacity,
                )
              : coverBoxTint(settings.backgroundOpacity),
          child: child,
        );
      }
      return DecoratedBox(
        decoration: BoxDecoration(
          // Always fully opaque: the English text must not show through.
          color: background.withValues(alpha: 1),
          borderRadius: BorderRadius.circular(6),
        ),
        child: child,
      );
    }

    return Positioned.fromRect(
      key: ValueKey('subtitle-cover-${cover.id}'),
      rect: rect,
      child: IgnorePointer(
        child: Center(
          child: ConstrainedBox(
            constraints: BoxConstraints(
              minWidth: math.min(minWidth, maxWidth),
              minHeight: math.min(minHeight, maxHeight),
            ),
            child: coverBox(
              Padding(
                padding: textPadding,
                child: Center(
                  widthFactor: 1,
                  heightFactor: 1,
                  // A spoken line's glass is empty: its text only sizes it.
                  child: glassOnly
                      ? ExcludeSemantics(
                          child: Opacity(opacity: 0, child: coverText),
                        )
                      : coverText,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  /// A GTA 6 phone note beside the phone ("Yeni mesajlar"): faded, centred
  /// text without a box, as the TV app (1.0.9) draws it.
  Widget _buildPhoneNoteCover(SubtitleCover cover, Size size) => Positioned.fromRect(
    key: ValueKey('subtitle-cover-${cover.id}'),
    rect: _pixelsFor(cover.rect, size).inflate(2),
    child: IgnorePointer(
      child: Center(
        child: FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(
            cover.text,
            maxLines: 1,
            style: TextStyle(
              color: const Color(gtaPhoneNoteText),
              fontSize: math.max(6.0, cover.lineHeight * size.height * 0.95),
              height: 1,
              shadows: const [Shadow(blurRadius: 3, offset: Offset(1, 1))],
            ),
          ),
        ),
      ),
    ),
  );

  /// One label of a button-prompt row or a HUD line: written at the English
  /// label's size (never larger than the subtitle font) and shrunk to its
  /// width, so the game's buttons beside it stay visible. Matches the TV.
  Widget _buildLabelCover(
    SubtitleCover cover,
    Rect box,
    SubtitleSettings settings,
    double previewScale, {
    double radius = 3,
  }) {
    final maxFont = settings.fontSize * previewScale;
    final background = Color(settings.effectiveBackgroundColor);
    // Several English lines (a phone message): the translation wraps inside the
    // same block, starting at the English line height; GameSubtitleText shrinks
    // it until it fits there. Matches the TV.
    if (cover.rect.height >= cover.lineHeight * 1.6) {
      final lineHeightPx = box.height * cover.lineHeight / cover.rect.height;
      return Positioned.fromRect(
        key: ValueKey('subtitle-cover-${cover.id}'),
        rect: box.inflate(2),
        child: IgnorePointer(
          child: DecoratedBox(
            decoration: BoxDecoration(
              // Always fully opaque: the English text must not show through.
              color: background.withValues(alpha: 1),
              borderRadius: BorderRadius.circular(radius),
            ),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 2),
              child: Align(
                alignment: Alignment.centerLeft,
                child: GameSubtitleText(
                  text: cover.text,
                  speakerColors: cover.speakerColors,
                  settings: settings.copyWith(centered: false),
                  fontSize: math.max(
                    6.0,
                    math.min(maxFont, lineHeightPx * 0.95),
                  ),
                ),
              ),
            ),
          ),
        ),
      );
    }
    var fontSize = math.max(6.0, math.min(maxFont, box.height * 0.95));
    double measure(double size) {
      final painter = TextPainter(
        text: TextSpan(
          text: cover.text,
          style: TextStyle(
            fontSize: size,
            height: 1,
            fontWeight: settings.bold ? FontWeight.bold : FontWeight.normal,
          ),
        ),
        textDirection: TextDirection.ltr,
        textScaler: MediaQuery.textScalerOf(context),
        maxLines: 1,
      )..layout();
      final width = painter.width;
      painter.dispose();
      return width;
    }

    // Exactly over the English label: the translation shrinks (to half size
    // at most) instead of growing the box over the button beside it.
    final allowed = box.width * 1.05;
    final width = measure(fontSize);
    if (width > allowed && width > 0) {
      fontSize = math.max(fontSize * 0.5, fontSize * allowed / width);
    }
    final textWidth = measure(fontSize) + 4;
    final rect = Rect.fromCenter(
      center: box.center,
      width: math.max(box.width + 2, textWidth),
      height: math.max(box.height + 2, fontSize * 1.1 + 2),
    );
    return Positioned.fromRect(
      key: ValueKey('subtitle-cover-${cover.id}'),
      rect: rect,
      child: IgnorePointer(
        child: DecoratedBox(
          decoration: BoxDecoration(
            // Always fully opaque: the English text must not show through.
            color: background.withValues(alpha: 1),
            borderRadius: BorderRadius.circular(radius),
          ),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 2),
            child: Center(
              child: GameSubtitleText(
                text: cover.text,
                settings: settings,
                fontSize: fontSize,
                speakerColors: cover.speakerColors,
              ),
            ),
          ),
        ),
      ),
    );
  }

  /// The subtitle shown over the English text has no fixed place to edit:
  /// one line says so, and one button gives it its fixed place back.
  Widget _buildCoverModeInfo() => _panelGroup([
    Padding(
      padding: const EdgeInsets.only(top: 4, right: 6),
      child: Row(
        children: [
          const Icon(Icons.layers_outlined, color: Color(0xFF5B97FF), size: 19),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              context.tr("Altyazı {0} İngilizce metnin üstünde", [
                _selectedSubtitleIndex + 1,
              ]),
              style: _panelRowStyle,
            ),
          ),
        ],
      ),
    ),
    Align(
      alignment: AlignmentDirectional.centerStart,
      child: TextButton.icon(
        onPressed: () => _setCoverEnglishSubtitle(_selectedSubtitleIndex, false),
        icon: const Icon(Icons.push_pin_outlined, size: 18),
        label: Text(context.tr("Sabit konuma dön")),
      ),
    ),
  ]);

  Widget _buildSubtitlePreview(int regionIndex, Size videoPreviewSize) {
    final settings = _subtitleSettings.settingsForSubtitle(regionIndex);
    final tvHeightDp = _tvSubtitleClient.tvDisplayHeightDp;
    final previewScale = tvHeightDp == null || tvHeightDp <= 0
        ? 1.0
        : videoPreviewSize.height / tvHeightDp;
    final liveText = regionIndex < _subtitleTexts.length
        ? _subtitleTexts[regionIndex]
        : '';
    final rich = liveText.isNotEmpty ? _subtitleRich[regionIndex] : null;
    // A spoken line covered by an empty frosted box (Dublaj): its text only
    // gives the box its size.
    final coverText = liveText.isEmpty ? _coverOnlyTexts[regionIndex] : null;
    final shownText = GameSubtitleText(
      text:
          coverText ??
          (rich != null
              ? rich.text
              : liveText.isNotEmpty
              ? liveText
              : _subtitleSettingsVisible
              ? context.tr("Altyazı önizlemesi")
              : ''),
      settings: settings,
      fontSize: settings.fontSize * previewScale,
      icons: rich?.icons ?? const <String>[],
      iconGlyphs: rich?.iconGlyphs ?? const <String?>[],
      speakerColors: rich?.speakerColors ?? const <SpeakerColorSpan>[],
    );
    final Widget text = coverText == null
        ? shownText
        : ExcludeSemantics(child: Opacity(opacity: 0, child: shownText));
    final alignment = settings.centered
        ? Alignment.center
        : Alignment.centerLeft;
    Widget box(Widget child) {
      final padded = Padding(
        padding: settings.backgroundStyle == SubtitleBackgroundStyle.aurora
            ? AuroraSubtitleBox.padding
            : const EdgeInsets.symmetric(horizontal: 3, vertical: 1),
        child: child,
      );
      final style = settings.backgroundStyle;
      if (coverText != null || style != SubtitleBackgroundStyle.flat) {
        return _styledSubtitleBox(
          style,
          key: ValueKey('subtitle-background-$regionIndex'),
          color: Color(settings.backgroundColor),
          tint: coverText != null
              ? math.max(
                  FrostedSubtitleBox.spokenTint,
                  settings.backgroundOpacity,
                )
              : FrostedSubtitleBox.tintOf(settings.backgroundOpacity),
          child: padded,
        );
      }
      return DecoratedBox(
        key: ValueKey('subtitle-background-$regionIndex'),
        decoration: BoxDecoration(
          color: Color(settings.effectiveBackgroundColor),
          borderRadius: BorderRadius.circular(8),
        ),
        child: padded,
      );
    }

    if (!settings.backgroundFitToText) {
      return box(Align(alignment: alignment, child: text));
    }
    return Align(alignment: alignment, child: box(text));
  }

  String _samplingRateLabel(double rate) {
    if (rate < 1) return 'Her ${(1 / rate).round()} sn';
    return '${rate.toStringAsFixed(rate == rate.roundToDouble() ? 0 : 1)}/sn';
  }

  static const _ocrPreprocessingLabels = [
    'Ham görüntü',
    'Gri tonlama + kontrast',
    'Adaptif eşikleme',
    'Kenar keskinleştirme',
    'Yerel kontrast (ışık/parlama)',
    'Hassas eşik · açık yazı',
    'Hassas eşik · koyu yazı',
    'Hassas eşik · otomatik yön',
    'Sarı yazı · mavi/soğuk zemin',
    'Otomatik renk kanalı',
  ];
  static const _ocrScaleLabels = [
    (value: 1.0, label: '1× · hızlı'),
    (value: 1.5, label: '1,5× · dengeli'),
    (value: 2.0, label: '2× · küçük yazı'),
  ];

  List<Widget> _selectedOcrLabels(Iterable<String> labels) => [
    for (final label in labels)
      Text(context.tr(label), maxLines: 1, overflow: TextOverflow.ellipsis),
  ];

  Widget _buildSubtitleSettings() {
    final subtitles = _editingSubtitleBounds;
    final showFollow =
        subtitles &&
        !_subtitleBoxLocked &&
        _selectedSubtitleIndex < _subtitleSettings.effectiveOcrRegions.length;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const SizedBox(height: 12),
        // What the panel edits: where the game's text is read (yellow areas)
        // or how and where the translation shows (turquoise areas).
        SegmentedButton<bool>(
          key: const ValueKey('settings-panel-mode'),
          segments: [
            ButtonSegment(
              value: false,
              icon: const Icon(Icons.document_scanner_outlined),
              label: Text(context.tr("OCR alanları")),
            ),
            ButtonSegment(
              value: true,
              icon: const Icon(Icons.subtitles_outlined),
              label: Text(context.tr("Altyazı görünümü")),
            ),
          ],
          selected: {subtitles},
          showSelectedIcon: false,
          style: SegmentedButton.styleFrom(
            selectedBackgroundColor: _panelAccent.withValues(alpha: 0.85),
            selectedForegroundColor: Colors.black,
          ),
          onSelectionChanged: (selection) =>
              setState(() => _editingSubtitleBounds = selection.first),
        ),
        const SizedBox(height: 12),
        _buildAreaChips(),
        if (_subtitleBoxLocked)
          _buildCoverModeInfo()
        else
          KeyedSubtree(
            key: _rectangleControlsKey,
            child: _panelGroup([
              if (showFollow) ...[
                _panelSwitch(
                  title: context.tr("OCR {0} ile birlikte taşı", [
                    _selectedSubtitleIndex + 1,
                  ]),
                  value: _subtitleSettings
                      .effectiveOcrSettings[_selectedSubtitleIndex]
                      .subtitleFollowsOcr,
                  onChanged: (follow) => _updateSubtitleSettings(
                    _subtitleSettings.withSubtitleFollowing({
                      _selectedSubtitleIndex: follow,
                    }),
                  ),
                ),
                const Divider(height: 12, color: _panelDivider),
              ],
              _buildRectangleControls(),
            ]),
          ),
        if (subtitles)
          ..._buildSubtitleLookSettings()
        else
          ..._buildOcrReadingSettings(),
      ],
    );
  }

  /// The areas of the current mode as chips, with add and delete.
  Widget _buildAreaChips() => _panelGroup([
    Row(
      children: [
        Container(
          width: 10,
          height: 10,
          decoration: BoxDecoration(
            color: _panelAccent,
            shape: BoxShape.circle,
          ),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: Text(
            _editingSubtitleBounds
                ? context.tr("Altyazı alanları")
                : context.tr("OCR alanları"),
            style: const TextStyle(fontWeight: FontWeight.w700),
          ),
        ),
        // The OCR tip is the picture card under the chips.
        const SizedBox(height: 40),
      ],
    ),
    Padding(
      padding: const EdgeInsets.only(bottom: 4),
      child: Wrap(
        spacing: 6,
        runSpacing: 4,
        children: _editingSubtitleBounds
            ? [
                for (
                  var index = 0;
                  index < _subtitleSettings.effectiveSubtitleRegions.length;
                  index++
                )
                  ChoiceChip(
                    label: Text(context.tr("Altyazı {0}", [index + 1])),
                    selected: _selectedSubtitleIndex == index,
                    onSelected: (_) =>
                        setState(() => _selectedSubtitleIndex = index),
                  ),
                ActionChip(
                  avatar: const Icon(Icons.add, size: 18),
                  label: Text(context.tr("Altyazı alanı ekle")),
                  onPressed:
                      _subtitleSettings.effectiveSubtitleRegions.length >= 12
                      ? null
                      : _addSubtitleRegion,
                ),
                if (_subtitleSettings.effectiveSubtitleRegions.length > 1)
                  ActionChip(
                    avatar: const Icon(Icons.remove_circle_outline, size: 18),
                    label: Text(context.tr("Seçili alanı sil")),
                    onPressed: _removeSelectedSubtitleRegion,
                  ),
              ]
            : [
                for (
                  var index = 0;
                  index < _subtitleSettings.effectiveOcrRegions.length;
                  index++
                )
                  ChoiceChip(
                    label: Text('OCR ${index + 1}'),
                    selected: _selectedOcrIndex == index,
                    onSelected: (_) =>
                        setState(() => _selectedOcrIndex = index),
                  ),
                ActionChip(
                  avatar: const Icon(Icons.add, size: 18),
                  label: Text(context.tr("OCR alanı ekle")),
                  onPressed: _subtitleSettings.effectiveOcrRegions.length >= 12
                      ? null
                      : _addOcrRegion,
                ),
                if (_subtitleSettings.effectiveOcrRegions.length > 1)
                  ActionChip(
                    avatar: const Icon(Icons.remove_circle_outline, size: 18),
                    label: Text(context.tr("Seçili OCR alanını sil")),
                    onPressed: _removeSelectedOcrRegion,
                  ),
                // Only while there is something to go back to.
                if (_subtitleSettings.hasGameOcrAreas &&
                    !_subtitleSettings.usesGameOcrAreas)
                  ActionChip(
                    key: const ValueKey('game-ocr-areas'),
                    avatar: const Icon(Icons.restart_alt, size: 18),
                    label: Text(context.tr("Oyunun hazır yerleşimine dön")),
                    onPressed: _restoreGameOcrAreas,
                  ),
              ],
      ),
    ),
    if (!_editingSubtitleBounds)
      const Padding(
        padding: EdgeInsetsDirectional.only(end: 8, bottom: 8),
        child: SubtitleBackgroundTipCard(),
      ),
  ]);

  /// The OCR area mode: how the selected area is read, and the fine-tuning
  /// most players never need folded under "Gelişmiş".
  List<Widget> _buildOcrReadingSettings() => [
    _panelSection(context.tr("Okuma")),
    _panelGroup([
      Row(
        children: [
          Expanded(
            child: Text(
              context.tr("OCR {0} tarama sıklığı", [_selectedOcrIndex + 1]),
              style: _panelRowStyle,
            ),
          ),
          const SizedBox(width: 10),
          DropdownButton<double>(
            value: _selectedOcrSettings.sampleRateHz,
            dropdownColor: const Color(0xFF151D33),
            underline: const SizedBox.shrink(),
            borderRadius: BorderRadius.circular(12),
            items: subtitleOcrSamplingRatesHz
                .map(
                  (rate) => DropdownMenuItem<double>(
                    value: rate,
                    child: Text(_samplingRateLabel(rate)),
                  ),
                )
                .toList(),
            onChanged: (value) {
              if (value != null) {
                _updateSelectedOcrSettings(
                  _selectedOcrSettings.copyWith(sampleRateHz: value),
                );
              }
            },
          ),
        ],
      ),
      const Divider(height: 8, color: _panelDivider),
      _panelSwitch(
        title: context.tr("OCR {0} diyalog filtresi", [_selectedOcrIndex + 1]),
        value: _subtitleSettings.ocrDialogueFilterFor(_selectedOcrIndex),
        onChanged: (enabled) => _updateSelectedOcrSettings(
          _selectedOcrSettings.copyWith(ocrDialogueFilter: enabled),
        ),
      ),
      _panelSwitch(
        key: ValueKey('cover-english-$_selectedOcrIndex'),
        title: context.tr("Çeviriyi İngilizce altyazının üstünde göster"),
        value: _coversArea(_selectedOcrIndex),
        onChanged: (enabled) =>
            _setCoverEnglishSubtitle(_selectedOcrIndex, enabled),
      ),
      const SmartTvFeatureNote('covers'),
    ]),
    InkWell(
      key: const ValueKey('ocr-advanced'),
      borderRadius: BorderRadius.circular(12),
      onTap: () => setState(() => _ocrAdvancedOpen = !_ocrAdvancedOpen),
      child: Padding(
        padding: const EdgeInsetsDirectional.fromSTEB(4, 12, 4, 8),
        child: Row(
          children: [
            Expanded(
              child: Text(
                context.tr("Gelişmiş"),
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
            AnimatedRotation(
              turns: _ocrAdvancedOpen ? 0.5 : 0,
              duration: const Duration(milliseconds: 200),
              child: const Icon(Icons.expand_more, color: Color(0xFF9FABC6)),
            ),
          ],
        ),
      ),
    ),
    if (_ocrAdvancedOpen) ...[
      _panelGroup([
        const SizedBox(height: 6),
        Row(
          children: [
            Expanded(
              child: DropdownButtonFormField<int>(
                isExpanded: true,
                itemHeight: null,
                selectedItemBuilder: (_) =>
                    _selectedOcrLabels(_ocrPreprocessingLabels),
                key: ValueKey(
                  'ocr-preprocessing-$_selectedOcrIndex-${_selectedOcrSettings.ocrPreprocessingMode}',
                ),
                initialValue: _subtitleSettings.ocrPreprocessingModeFor(
                  _selectedOcrIndex,
                ),
                decoration: _panelFieldDecoration(
                  context.tr("OCR {0} görüntü ön işlemesi", [
                    _selectedOcrIndex + 1,
                  ]),
                ),
                items: [
                  for (
                    var index = 0;
                    index < _ocrPreprocessingLabels.length;
                    index++
                  )
                    DropdownMenuItem(
                      value: index,
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 12),
                        child: Text(context.tr(_ocrPreprocessingLabels[index])),
                      ),
                    ),
                ],
                onChanged: (value) {
                  if (value != null) {
                    _updateSelectedOcrSettings(
                      _selectedOcrSettings.copyWith(ocrPreprocessingMode: value),
                    );
                  }
                },
              ),
            ),
            _settingInfoButton(
              context.tr("OCR görüntü ön işlemesi"),
              context.tr(
                "Yalnızca seçili OCR kırpımına uygulanır. Otomatik renk kanalı her karede kırpımdaki RGB kanallarının kontrastını ölçüp o sahnede en çok ayrım sağlayanı seçer; farklı yazı ve arka plan renklerine uyum sağlamayı dener. Sarı yazı seçeneği yalnızca sarı yazı/mavi-soğuk zemin içindir.",
              ),
            ),
          ],
        ),
        const SizedBox(height: 10),
        Row(
          children: [
            Expanded(
              child: DropdownButtonFormField<double>(
                isExpanded: true,
                itemHeight: null,
                selectedItemBuilder: (_) => _selectedOcrLabels(
                  _ocrScaleLabels.map((option) => option.label),
                ),
                key: ValueKey(
                  'ocr-scale-$_selectedOcrIndex-${_selectedOcrSettings.ocrCaptureScale}',
                ),
                initialValue: _selectedOcrSettings.ocrCaptureScale,
                decoration: _panelFieldDecoration(
                  context.tr("OCR alanı büyütme"),
                ),
                items: [
                  for (final option in _ocrScaleLabels)
                    DropdownMenuItem(
                      value: option.value,
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 12),
                        child: Text(context.tr(option.label)),
                      ),
                    ),
                ],
                onChanged: (value) {
                  if (value != null) {
                    _updateSelectedOcrSettings(
                      _selectedOcrSettings.copyWith(ocrCaptureScale: value),
                    );
                  }
                },
              ),
            ),
            _settingInfoButton(
              context.tr("OCR alanı büyütme"),
              context.tr(
                "Ölçek uygulamadan seçilir ve yalnızca OCR kırpımına uygulanır; oyun görüntüsü değişmez. 1× en hızlısı, 1,5× genelde dengeli seçim, 2× küçük karakterler içindir. 1600 piksel genişlik sınırı korunur.",
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
      ]),
      _panelGroup([
        _sliderRow(
          label: context.tr("OCR alanı boş kalırsa tut: {0} sn", [
            _selectedOcrSettings.holdSeconds.toStringAsFixed(1),
          ]),
          current: _selectedOcrSettings.holdSeconds,
          min: 0,
          max: 10,
          divisions: 20,
          onChanged: (value) => _updateSelectedOcrSettings(
            _selectedOcrSettings.copyWith(holdSeconds: value),
          ),
        ),
        _sliderRow(
          label: context.tr("Metin yenilenmezse gizle: {0} sn", [
            _selectedOcrSettings.autoHideAfterSeconds.toStringAsFixed(1),
          ]),
          current: _selectedOcrSettings.autoHideAfterSeconds,
          min: 0.5,
          max: 30,
          divisions: 59,
          onChanged: (value) => _updateSelectedOcrSettings(
            _selectedOcrSettings.copyWith(autoHideAfterSeconds: value),
          ),
        ),
      ]),
      _panelGroup([
        if (_ocrDebugText.isNotEmpty) ...[
          const SizedBox(height: 4),
          Text(
            context.tr("Son OCR: {0}\n{1}", [
              _ocrDebugText,
              context.trMessage(_ocrTiming),
            ]),
            style: const TextStyle(color: Color(0xFFB8C1D3), fontSize: 12),
          ),
        ],
        const SizedBox(height: 4),
        Text(
          context.trMessage(_ocrStatus),
          style: const TextStyle(color: Color(0xFFD8E1F0), fontSize: 13),
        ),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton.icon(
            onPressed: _sessionActive ? _testOcrSelectedRegion : null,
            icon: const Icon(Icons.document_scanner_outlined),
            label: Text(context.tr("Ham/filtreli OCR kıyasla")),
          ),
        ),
      ]),
    ],
  ];

  /// The subtitle look mode: the text, then its background.
  List<Widget> _buildSubtitleLookSettings() => [
    _panelSection(context.tr("Yazı")),
    _panelGroup([
      // Written at the English text's own size, the one chosen here is not used.
      if (!_takesEnglishSize)
        _sliderRow(
          label: context.tr("Yazı boyutu: {0}", [
            _selectedSubtitleSettings.fontSize.toStringAsFixed(1),
          ]),
          current: _selectedSubtitleSettings.fontSize,
          min: 4,
          max: 64,
          divisions: 120,
          onChanged: (value) => _updateSelectedSubtitleSettings(
            _selectedSubtitleSettings.copyWith(fontSize: value),
          ),
        ),
      _panelLabel(context.tr("Yazı tipi")),
      Wrap(
        spacing: 8,
        children: [
          ChoiceChip(
            key: const ValueKey('subtitle-font-game'),
            label: Text(context.tr("Oyun fontu")),
            selected: _selectedSubtitleSettings.useGameFont,
            onSelected: (_) => _updateSelectedSubtitleSettings(
              _selectedSubtitleSettings.copyWith(useGameFont: true),
            ),
          ),
          ChoiceChip(
            key: const ValueKey('subtitle-font-system'),
            label: Text(context.tr("Sistem fontu")),
            selected: !_selectedSubtitleSettings.useGameFont,
            onSelected: (_) => _updateSelectedSubtitleSettings(
              _selectedSubtitleSettings.copyWith(useGameFont: false),
            ),
          ),
        ],
      ),
      // In the game's own colours the ones chosen here are not used.
      if (!_takesGameColours) ...[
        _panelLabel(context.tr("Yazı rengi")),
        Wrap(
          spacing: 10,
          runSpacing: 8,
          children: [
            for (final color in const [
              Colors.white,
              Color(0xFFFFEB3B),
              Color(0xFF80DEEA),
              Color(0xFFA5D6A7),
              Color(0xFFFFAB91),
              Color(0xFFCE93D8),
              Color(0xFF212121),
            ])
              _textColorChoice(color),
            _customColorChoice(
              Color(_selectedSubtitleSettings.textColor),
              _chooseTextColor,
            ),
          ],
        ),
      ],
      _panelLabel(context.tr("Hizalama ve kalınlık")),
      Wrap(
        spacing: 8,
        runSpacing: 8,
        children: [
          SegmentedButton<bool>(
            segments: [
              ButtonSegment(
                value: false,
                icon: const Icon(Icons.format_align_left),
                label: Text(context.tr("Sola hizala")),
              ),
              ButtonSegment(
                value: true,
                icon: const Icon(Icons.format_align_center),
                label: Text(context.tr("Ortala")),
              ),
            ],
            selected: {_selectedSubtitleSettings.centered},
            showSelectedIcon: false,
            onSelectionChanged: (selection) => _updateSelectedSubtitleSettings(
              _selectedSubtitleSettings.copyWith(centered: selection.first),
            ),
          ),
          SegmentedButton<bool>(
            segments: [
              ButtonSegment(value: false, label: Text(context.tr("Normal"))),
              ButtonSegment(
                value: true,
                icon: const Icon(Icons.format_bold),
                label: Text(context.tr("Kalın")),
              ),
            ],
            selected: {_selectedSubtitleSettings.bold},
            showSelectedIcon: false,
            onSelectionChanged: (selection) => _updateSelectedSubtitleSettings(
              _selectedSubtitleSettings.copyWith(bold: selection.first),
            ),
          ),
        ],
      ),
      const SizedBox(height: 10),
    ]),
    _panelSection(context.tr("Arka plan")),
    _panelGroup([
      // Subtitles (area 1) keep the player's look; a mission box or a prompt may take the game's.
      if (_selectedSubtitleIndex > 0 && _coversArea(_selectedSubtitleIndex))
        _panelSwitch(
          key: ValueKey('cover-game-colours-$_selectedSubtitleIndex'),
          title: context.tr("Arka plan oyunun renginde olsun"),
          value: _subtitleSettings
              .effectiveOcrSettings[_selectedSubtitleIndex]
              .coverGameColours,
          onChanged: (enabled) => _updateSubtitleSettings(
            _subtitleSettings.withOcrSettings(
              _selectedSubtitleIndex,
              _subtitleSettings.effectiveOcrSettings[_selectedSubtitleIndex]
                  .copyWith(coverGameColours: enabled),
            ),
          ),
        ),
      // Those boxes are always drawn full.
      if (!_takesGameColours)
        _sliderRow(
          label: context.tr("Arka plan saydamlığı: {0}%", [
            ((1 - _selectedSubtitleSettings.backgroundOpacity) * 100).round(),
          ]),
          current: 1 - _selectedSubtitleSettings.backgroundOpacity,
          min: 0,
          max: 1,
          divisions: 100,
          onChanged: (value) => _updateSelectedSubtitleSettings(
            _selectedSubtitleSettings.copyWith(backgroundOpacity: 1 - value),
          ),
        ),
      // A flat box over the English is always drawn full.
      if (!_takesGameColours &&
          _coversArea(_selectedSubtitleIndex) &&
          _subtitleSettings.backgroundStyle == SubtitleBackgroundStyle.flat)
        _panelLabel(
          context.tr(
            "Düz stil İngilizcenin üstünü hep tam kapatır; saydamlık için başka bir stil seç.",
          ),
        ),
      if (!_subtitleBoxLocked) ...[
        _panelLabel(context.tr("Arka plan kutusu")),
        Wrap(
          spacing: 8,
          runSpacing: 4,
          children: [
            ChoiceChip(
              label: Text(context.tr("Yalnızca yazı kadar")),
              selected: _selectedSubtitleSettings.backgroundFitToText,
              onSelected: (_) => _updateSelectedSubtitleSettings(
                _selectedSubtitleSettings.copyWith(backgroundFitToText: true),
              ),
            ),
            ChoiceChip(
              label: Text(context.tr("Seçili alanı doldur")),
              selected: !_selectedSubtitleSettings.backgroundFitToText,
              onSelected: (_) {
                setState(() => _editingSubtitleBounds = true);
                _updateSelectedSubtitleSettings(
                  _selectedSubtitleSettings.copyWith(
                    backgroundFitToText: false,
                  ),
                );
              },
            ),
          ],
        ),
        if (!_selectedSubtitleSettings.backgroundFitToText)
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton.icon(
              onPressed: () {
                setState(() => _editingSubtitleBounds = true);
                final target = _rectangleControlsKey.currentContext;
                if (target != null) {
                  Scrollable.ensureVisible(
                    target,
                    duration: const Duration(milliseconds: 250),
                  );
                }
              },
              icon: const Icon(Icons.crop_free),
              label: Text(context.tr("Arka plan alanını ayarla")),
            ),
          ),
      ],
      // "Parlak kenarlı" is a look of the box, chosen like the colours below,
      // with a preview of each in the chosen colour (Semih, 14 Dec).
      _panelLabel(context.tr("Arka plan stili")),
      // All three beside each other on every phone (Semih, 23 Dec).
      Align(
        alignment: AlignmentDirectional.centerStart,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 360),
          child: Row(
            spacing: 8,
            children: [
              for (final (style, label) in [
                (SubtitleBackgroundStyle.flat, "Düz"),
                (SubtitleBackgroundStyle.glass, "Parlak kenarlı"),
                (SubtitleBackgroundStyle.aurora, "Kutup ışığı"),
              ])
                Expanded(
                  child: _backgroundStyleChoice(style, context.tr(label)),
                ),
            ],
          ),
        ),
      ),
      if (_subtitleSettings.backgroundStyle != SubtitleBackgroundStyle.flat)
        const TvVersionNote(backgroundStyleMinTvVersion),
      if (!_takesGameColours) ...[
        _panelLabel(context.tr("Arka plan rengi")),
        Wrap(
          spacing: 10,
          runSpacing: 8,
          children: [
            for (final color in const [
              Color(0xB3000000),
              Color(0xB3333333),
              Color(0xB31B5E20),
              Color(0xB38E2400),
              Color(0xB31C2647),
              Color(0xB34A148C),
              Color(0xB3AD1457),
              Color(0xB3F9A825),
            ])
              _colorChoice(
                color: color,
                selected:
                    (Color(
                          _selectedSubtitleSettings.backgroundColor,
                        ).toARGB32() &
                        0x00FFFFFF) ==
                    (color.toARGB32() & 0x00FFFFFF),
                onTap: () => _updateSelectedSubtitleSettings(
                  _selectedSubtitleSettings.copyWith(
                    backgroundColor: color.toARGB32(),
                  ),
                ),
              ),
            _customColorChoice(
              Color(_selectedSubtitleSettings.effectiveBackgroundColor),
              _chooseBackgroundColor,
            ),
          ],
        ),
      ],
      const SizedBox(height: 10),
    ]),
  ];

  /// The panel's colour: yellow for the OCR areas, turquoise for the subtitles.
  Color get _panelAccent => _editingSubtitleBounds
      ? const Color(0xFF5B97FF)
      : const Color(0xFFFFC857);

  static const _panelDivider = Color(0xFF202944);

  static const _panelRowStyle = TextStyle(
    color: Color(0xFFD8E1F0),
    fontSize: 13.5,
    fontWeight: FontWeight.w600,
  );

  /// A group's heading in the settings panel ("Okuma", "Yazı").
  Widget _panelSection(String title) => Padding(
    padding: const EdgeInsetsDirectional.fromSTEB(4, 12, 4, 8),
    child: Text(
      title,
      style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w700),
    ),
  );

  /// A small label above a choice inside a group ("Yazı rengi").
  Widget _panelLabel(String text) => Padding(
    padding: const EdgeInsets.only(top: 10, bottom: 6),
    child: Text(
      text,
      style: const TextStyle(color: Color(0xFF9FABC6), fontSize: 12),
    ),
  );

  /// Settings that belong together, on one card.
  Widget _panelGroup(List<Widget> children) => Container(
    margin: const EdgeInsets.only(bottom: 10),
    padding: const EdgeInsets.fromLTRB(14, 4, 6, 4),
    decoration: BoxDecoration(
      color: const Color(0xFF141C34),
      borderRadius: BorderRadius.circular(16),
      border: Border.all(color: const Color(0xFF293353)),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: children,
    ),
  );

  /// A switch row inside a group: the title only, no explanation under it.
  Widget _panelSwitch({
    Key? key,
    required String title,
    required bool value,
    required ValueChanged<bool> onChanged,
  }) => SwitchListTile.adaptive(
    key: key,
    contentPadding: const EdgeInsets.only(right: 4),
    activeThumbColor: Colors.white,
    activeTrackColor: const Color(0xFF2B6BF0),
    title: Text(title, style: _panelRowStyle),
    value: value,
    onChanged: onChanged,
  );

  /// One slider inside a group: its name (and value) on a line, the slider
  /// below. Without [onChanged] the slider is shown disabled.
  Widget _sliderRow({
    required String label,
    String? value,
    IconData? icon,
    Color? color,
    Widget? trailing,
    required double current,
    required double min,
    required double max,
    int? divisions,
    required ValueChanged<double>? onChanged,
  }) {
    final accent = color ?? const Color(0xFF5B97FF);
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              if (icon != null) ...[
                Icon(icon, size: 16, color: accent),
                const SizedBox(width: 8),
              ],
              Expanded(child: Text(label, style: _panelRowStyle)),
              if (value != null)
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 6),
                  child: Text(
                    value,
                    style: TextStyle(
                      color: accent,
                      fontSize: 12.5,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
              ?trailing,
            ],
          ),
          SliderTheme(
            data: SliderTheme.of(context).copyWith(
              activeTrackColor: accent,
              inactiveTrackColor: accent.withValues(alpha: 0.18),
              thumbColor: accent,
              overlayColor: accent.withValues(alpha: 0.12),
              trackHeight: 3,
              thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 7),
              overlayShape: const RoundSliderOverlayShape(overlayRadius: 14),
            ),
            child: Slider(
              value: current.clamp(min, max).toDouble(),
              min: min,
              max: max,
              divisions: divisions,
              onChanged: onChanged,
            ),
          ),
        ],
      ),
    );
  }

  InputDecoration _panelFieldDecoration(String label) => InputDecoration(
    labelText: label,
    filled: true,
    fillColor: const Color(0xFF0F1425),
    border: OutlineInputBorder(
      borderRadius: BorderRadius.circular(12),
      borderSide: const BorderSide(color: Color(0xFF293353)),
    ),
    enabledBorder: OutlineInputBorder(
      borderRadius: BorderRadius.circular(12),
      borderSide: const BorderSide(color: Color(0xFF293353)),
    ),
  );

  /// The last swatch of a colour row: a colour wheel that opens the picker,
  /// ringed in the current colour.
  Widget _customColorChoice(Color current, VoidCallback onTap) => Tooltip(
    message: context.tr("Renk seç · #{0}", [
      current.toARGB32().toRadixString(16).padLeft(8, '0').substring(2).toUpperCase(),
    ]),
    child: InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(20),
      child: Container(
        width: 36,
        height: 36,
        padding: const EdgeInsets.all(3),
        decoration: BoxDecoration(
          shape: BoxShape.circle,
          border: Border.all(color: current.withValues(alpha: 1), width: 2),
        ),
        child: const DecoratedBox(
          decoration: BoxDecoration(
            shape: BoxShape.circle,
            gradient: SweepGradient(
              colors: [
                Color(0xFFFF5252),
                Color(0xFFFFEB3B),
                Color(0xFF69F0AE),
                Color(0xFF40C4FF),
                Color(0xFF7C4DFF),
                Color(0xFFFF4081),
                Color(0xFFFF5252),
              ],
            ),
          ),
          child: Icon(Icons.add, size: 16, color: Colors.white),
        ),
      ),
    ),
  );

  /// The look of a GTA 6 phone bubble's cover: the game's bubble colours, a
  /// plain font. Matches the styles sent to the TV (subtitle_presentation).
  SubtitleSettings _gtaPhoneCoverSettings(int area) =>
      _subtitleSettings.settingsForSubtitle(0).copyWith(
        backgroundColor: area == gtaPhoneOutgoingArea
            ? gtaPhoneOutgoingBackground
            : gtaPhoneIncomingBackground,
        backgroundOpacity: 1,
        textColor: gtaPhoneBubbleText,
        useGameFont: false,
        bold: false,
        fontSize: 40,
      );

  Widget _textColorChoice(Color color) {
    final selected =
        (Color(_selectedSubtitleSettings.textColor).toARGB32() & 0x00FFFFFF) ==
        (color.toARGB32() & 0x00FFFFFF);
    return InkWell(
      onTap: () => _updateSelectedSubtitleSettings(
        _selectedSubtitleSettings.copyWith(textColor: color.toARGB32()),
      ),
      borderRadius: BorderRadius.circular(24),
      child: Tooltip(
        message:
            '#${color.toARGB32().toRadixString(16).padLeft(8, '0').substring(2).toUpperCase()}',
        child: Container(
          width: 36,
          height: 36,
          decoration: BoxDecoration(
            color: color,
            shape: BoxShape.circle,
            border: Border.all(
              color: selected ? Colors.white : Colors.white38,
              width: selected ? 3 : 1,
            ),
          ),
          child: selected
              ? Icon(
                  Icons.check,
                  color: color.computeLuminance() > 0.5
                      ? Colors.black
                      : Colors.white,
                  size: 18,
                )
              : null,
        ),
      ),
    );
  }

  Future<void> _chooseTextColor() async {
    final color = await _pickSubtitleColor(
      Color(_selectedSubtitleSettings.textColor),
    );
    if (color == null || !mounted) return;
    _updateSelectedSubtitleSettings(
      _selectedSubtitleSettings.copyWith(textColor: color.toARGB32()),
    );
  }

  Future<void> _chooseBackgroundColor() async {
    final current = Color(_selectedSubtitleSettings.effectiveBackgroundColor);
    final color = await _pickSubtitleColor(current);
    if (color == null || !mounted) return;
    _updateSelectedSubtitleSettings(
      _selectedSubtitleSettings.copyWith(backgroundColor: color.toARGB32()),
    );
  }

  Future<Color?> _pickSubtitleColor(Color initial) =>
      showSubtitleColorPicker(context, initial);

  Widget _colorChoice({
    required Color color,
    required bool selected,
    required VoidCallback onTap,
  }) => InkWell(
    onTap: onTap,
    borderRadius: BorderRadius.circular(20),
    child: Container(
      width: 36,
      height: 36,
      decoration: BoxDecoration(
        color: color.withValues(
          alpha: _selectedSubtitleSettings.backgroundOpacity,
        ),
        shape: BoxShape.circle,
        border: Border.all(
          color: selected ? Colors.white : Colors.white54,
          width: selected ? 3 : 1,
        ),
      ),
      child: selected ? const Icon(Icons.check, size: 18) : null,
    ),
  );

  /// The box of a [style] with an edge of light; a spoken line's empty box is
  /// glossy in the flat style too.
  Widget _styledSubtitleBox(
    SubtitleBackgroundStyle style, {
    Key? key,
    required Color color,
    required double tint,
    required Widget child,
  }) => style == SubtitleBackgroundStyle.aurora
      ? AuroraSubtitleBox(key: key, color: color, tint: tint, child: child)
      : FrostedSubtitleBox(key: key, color: color, tint: tint, child: child);

  /// A small preview of the subtitle box in one [style], in the chosen colours.
  Widget _backgroundStyleChoice(SubtitleBackgroundStyle style, String label) {
    final selected = _subtitleSettings.backgroundStyle == style;
    final settings = _selectedSubtitleSettings;
    final color = Color(settings.effectiveBackgroundColor);
    final sample = Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
      child: Text(
        'Aa',
        style: TextStyle(
          color: Color(settings.textColor),
          fontSize: 15,
          fontWeight: FontWeight.w700,
        ),
      ),
    );
    return InkWell(
      key: ValueKey('subtitle-background-${style.name}'),
      onTap: () => _updateSubtitleSettings(
        _subtitleSettings.copyWith(backgroundStyle: style),
      ),
      borderRadius: BorderRadius.circular(12),
      child: Container(
        padding: const EdgeInsets.fromLTRB(7, 11, 7, 7),
        decoration: BoxDecoration(
          // A scene-like backdrop, so the glossy edge shows as it would.
          gradient: const LinearGradient(
            colors: [Color(0xFF3C5A78), Color(0xFF7A5A3C)],
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
          ),
          borderRadius: BorderRadius.circular(12),
        ),
        // Drawn over the box: the thicker one makes it no bigger.
        foregroundDecoration: BoxDecoration(
          borderRadius: BorderRadius.circular(12),
          border: Border.all(
            color: selected ? Colors.white : Colors.white24,
            width: selected ? 3 : 1,
          ),
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Center(
              child: style != SubtitleBackgroundStyle.flat
                  ? _styledSubtitleBox(
                      style,
                      color: color,
                      // What the slider does shows here too.
                      tint: _coversArea(_selectedSubtitleIndex)
                          ? coverBoxTint(settings.backgroundOpacity)
                          : FrostedSubtitleBox.tintOf(
                              settings.backgroundOpacity,
                            ),
                      child: sample,
                    )
                  : DecoratedBox(
                      decoration: BoxDecoration(
                        color: color.withValues(
                          alpha: settings.backgroundOpacity,
                        ),
                        borderRadius: BorderRadius.circular(6),
                      ),
                      child: sample,
                    ),
            ),
            const SizedBox(height: 6),
            // One line in every language, so the three stay equally high.
            SizedBox(
              height: MediaQuery.textScalerOf(context).scale(11.5) * 1.5,
              child: FittedBox(
                fit: BoxFit.scaleDown,
                child: Text(
                  label,
                  maxLines: 1,
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 11.5,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _settingInfoButton(String title, String message) => IconButton(
    tooltip: 'Bilgi: $title',
    visualDensity: VisualDensity.compact,
    icon: const Icon(Icons.info_outline, size: 20),
    onPressed: () => showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(title),
        content: Text(message),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: Text(context.tr("Anladım")),
          ),
        ],
      ),
    ),
  );

  Future<void> _connect() async {
    if (_starting || _stopping || _reconnectTimer != null) return;
    _manualDisconnectRequested = false;
    // The native Chiaki session outlives this Flutter route. Reuse it when
    // the user returns instead of trying to create a second session.
    try {
      final state = await _ps5Channel.invokeMapMethod<String, dynamic>(
        'getSessionState',
      );
      if (!mounted) return;
      if (state?['active'] == true) {
        final sessionConnected = state?['connected'] == true;
        final videoReady = state?['videoReady'] == true;
        final connected = sessionConnected && videoReady;
        setState(() {
          _sessionActive = true;
          _remotePlaySessionConnected = sessionConnected;
          _remotePlayVideoReady = videoReady;
          _remotePlayConnected = connected;
          _starting = !sessionConnected;
          _status = connected
              ? "Bağlandı"
              : sessionConnected
              ? "Görüntü yenileniyor…"
              : _connectingText;
          _error = null;
        });
        if (sessionConnected) _hasConnectedThisScreen = true;
        if (connected) _returnHomeAfterTranslationStarts();
        return;
      }
    } on PlatformException {
      // Older native builds can still fall through to startSession.
    }
    _usage.connecting();
    setState(() {
      _starting = true;
      _status = "Görüntü alanı hazırlanıyor…";
      _error = null;
    });
    try {
      final surfaceReady = await _waitForVideoSurface();
      if (!mounted) return;
      if (!surfaceReady) {
        _usage.failed('no_surface');
        setState(() {
          _starting = false;
          _hidePreviewDuringAutoStart = false;
          _status = "Görüntü alanı hazır değil";
          _error =
              "Remote Play görüntüsü oluşturulamadı. Ekranı yenileyip tekrar dene.";
        });
        return;
      }
      // Stopped while this attempt was being prepared.
      if (_manualDisconnectRequested) {
        setState(() => _starting = false);
        return;
      }
      setState(() => _status = _connectingText);
      await _ps5Channel.invokeMethod<bool>('startSession');
    } on PlatformException catch (error) {
      if (!mounted) return;
      if (error.code == 'XBOX_NOT_READY') {
        // Signed out or no console: trying again changes nothing.
        final problem = XboxProblem(error.message ?? '');
        _usage.failed(problem.reportLabel);
        setState(() {
          _manualDisconnectRequested = true;
          _starting = false;
          _hidePreviewDuringAutoStart = false;
          _status = "Bağlantı başlatılamadı";
          _error = problem.text;
          _reportLabel = problem.reportLabel;
        });
        return;
      }
      final shouldRetry =
          (_hasConnectedThisScreen || _starting) &&
          !_manualDisconnectRequested &&
          _reconnectAttempt < 4;
      if (!shouldRetry) _usage.failed(error.code);
      setState(() {
        _starting = false;
        _hidePreviewDuringAutoStart = false;
        _status = "Bağlantı başlatılamadı";
        _error = error.message ?? error.code;
      });
      if (shouldRetry) {
        _scheduleReconnect(initialFailure: !_hasConnectedThisScreen);
      }
    }
  }

  /// The PS5 keeps closing the connection: say why, here, on the home page and
  /// on the TV, where the player looks.
  void _checkAccountHint(String reason) {
    final hint = Ps5AccountHint.instance;
    final known = hint.value;
    hint.closed(reason);
    if (!hint.value) return;
    setState(() => _error = Ps5AccountHint.text);
    if (!known) {
      _showTvNotice(
        context.tr('PS5 bağlantıyı kapattı. Oyunu PS5’te ana hesabınla oyna.'),
      );
    }
  }

  Future<bool> _waitForVideoSurface() async {
    for (var attempt = 0; attempt < 60; attempt++) {
      if (!mounted) return false;
      try {
        if (await _ps5Channel.invokeMethod<bool>('isVideoSurfaceReady') ==
            true) {
          return true;
        }
      } on PlatformException {
        return false;
      }
      await Future<void>.delayed(const Duration(milliseconds: 50));
    }
    return false;
  }

  void _scheduleReconnect({bool initialFailure = false, int? minimumSeconds}) {
    if (_reconnectTimer != null || _manualDisconnectRequested || !mounted) {
      return;
    }
    final attempt = ++_reconnectAttempt;
    var seconds = initialFailure ? attempt * 20 : attempt * 4;
    if (minimumSeconds != null && seconds < minimumSeconds) {
      seconds = minimumSeconds;
    }
    setState(() {
      _status =
          "Remote Play yeniden bağlanıyor… $seconds sn. Lütfen bekleyin ($attempt/4)";
    });
    _reconnectTimer = Timer(Duration(seconds: seconds), () {
      _reconnectTimer = null;
      if (mounted && !_manualDisconnectRequested && !_sessionActive) {
        _connect();
      }
    });
  }

  Future<bool> _disconnect() {
    final existing = _disconnectFuture;
    if (existing != null) return existing;
    final operation = _performDisconnect();
    _disconnectFuture = operation;
    return operation.whenComplete(() {
      if (identical(_disconnectFuture, operation)) _disconnectFuture = null;
    });
  }

  Future<bool> _performDisconnect() async {
    _manualDisconnectRequested = true;
    Ps5AccountHint.instance.clear();
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    setState(() {
      _stopping = true;
      _status = _xbox
          ? 'Xbox bağlantısı kapatılıyor…'
          : "PS5 bağlantısı kapatılıyor…";
      _error = null;
    });
    try {
      await _persistSubtitleSettings();
      await _ps5Channel.invokeMethod<bool>('stopSession');
      _usage.ended('user');
      if (!mounted) return true;
      setState(() {
        _sessionActive = false;
        _remotePlaySessionConnected = false;
        _remotePlayVideoReady = false;
        _remotePlayConnected = false;
        _starting = false;
        _stopping = false;
        _status = "Bağlantı kesildi";
      });
      return true;
    } on PlatformException catch (error) {
      if (mounted) {
        setState(() {
          _stopping = false;
          _error = error.message ?? error.code;
        });
      }
      return false;
    }
  }

  Future<void> _stopTranslationAndExit() async {
    final stopped = await _disconnect();
    if (!stopped || !mounted) return;
    StoreReview.instance.userStopped();
    _tvSubtitleClient.updateSubtitle('', _subtitleSettings);
    setState(() {
      _subtitleTexts = <String>[];
      _clearCovers();
      _subtitleRich = <int, SubtitleRichText>{};
      _coverOnlyTexts = <int, String>{};
    });
    _allowExitAfterTranslationStop = true;
    Navigator.of(context).pop(true);
  }

  Future<void> _disconnectAndForgetConsole() async {
    _manualDisconnectRequested = true;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    setState(() {
      _forgettingConsole = true;
      _error = null;
    });
    try {
      await _ps5Channel.invokeMethod<bool>('deleteSavedConsole');
      if (mounted) Navigator.of(context).pop();
    } on PlatformException catch (error) {
      if (mounted) {
        setState(() {
          _forgettingConsole = false;
          _error = error.message ?? error.code;
        });
      }
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    SubtitleSettingsHub.instance.external.removeListener(
      _adoptExternalSettings,
    );
    SubtitleSettingsHub.instance.live = null;
    _reconnectTimer?.cancel();
    _runtimeSettingsTimer?.cancel();
    _clearTvNotice();
    // Flush before leaving even if the slider's debounce has not elapsed.
    unawaited(_persistSubtitleSettings());
    _eventsSubscription?.cancel();
    _tvStateSubscription?.cancel();
    // Leaving the stream: the voice is the device's again.
    unawaited(
      _ps5Channel
          .invokeMethod<void>('setVoiceOutput', {
            'tv': false,
            'volume': _subtitleSettings.dubbingVolume,
          })
          .catchError((Object _) {}),
    );
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return PopScope<void>(
      canPop:
          !widget.activateSubtitlesOnStart ||
          !_sessionActive ||
          _allowExitAfterTranslationStop,
      onPopInvokedWithResult: (didPop, result) {
        if (!didPop &&
            widget.activateSubtitlesOnStart &&
            _sessionActive &&
            !_allowExitAfterTranslationStop) {
          unawaited(_showHomeForTranslation());
        }
      },
      child: Scaffold(
        backgroundColor: const Color(0xFF0A0F1E),
        appBar: _pictureInPictureMode || _hidePreviewDuringAutoStart
            ? null
            : AppBar(
                title: _subtitleSettingsVisible
                    ? null
                    : Text(context.tr(_xbox ? 'Xbox (Beta)' : "PS5 Remote Play")),
                actions: [
                  if (_subtitleSettingsVisible)
                    Padding(
                      padding: const EdgeInsetsDirectional.only(end: 8),
                      child: TextButton.icon(
                        onPressed: _settingsLoaded
                            ? () => _saveSubtitleSettings(closePanel: false)
                            : null,
                        icon: const Icon(Icons.save_outlined, size: 19),
                        label: Text(context.tr("Kaydet")),
                      ),
                    ),
                ],
              ),
        body: Stack(
          fit: StackFit.expand,
          children: [
            _pictureInPictureMode
                ? ColoredBox(
                    color: Colors.black,
                    child: SizedBox.expand(child: _buildVideoSurface()),
                  )
                : SafeArea(
                    child: LayoutBuilder(
                      builder: (context, constraints) {
                        final previewHeight = (constraints.maxHeight * 0.34)
                            .clamp(170.0, 260.0)
                            .toDouble();
                        return Column(
                          children: [
                            SizedBox(
                              width: double.infinity,
                              height: previewHeight,
                              child: Stack(
                                fit: StackFit.expand,
                                children: [
                                  ColoredBox(
                                    color: Colors.black,
                                    child: Center(child: _buildVideoSurface()),
                                  ),
                                  if (_mobilePreviewHidden)
                                    ColoredBox(
                                      color: Colors.black,
                                      child: Center(
                                        child: Column(
                                          mainAxisSize: MainAxisSize.min,
                                          children: [
                                            const Icon(
                                              Icons.closed_caption,
                                              color: Colors.white54,
                                              size: 28,
                                            ),
                                            const SizedBox(height: 6),
                                            Text(
                                              context.tr(
                                                "Görüntü gizli • Remote Play ve OCR çalışıyor",
                                              ),
                                              textAlign: TextAlign.center,
                                              style: TextStyle(
                                                color: Colors.white70,
                                              ),
                                            ),
                                            TextButton.icon(
                                              onPressed: () => setState(
                                                () => _mobilePreviewHidden =
                                                    false,
                                              ),
                                              icon: const Icon(
                                                Icons.visibility,
                                              ),
                                              label: Text(
                                                context.tr("Görüntüyü göster"),
                                              ),
                                            ),
                                          ],
                                        ),
                                      ),
                                    )
                                  else if (widget.activateSubtitlesOnStart)
                                    Positioned(
                                      top: 6,
                                      right: 6,
                                      child: Material(
                                        color: Colors.black54,
                                        borderRadius: BorderRadius.circular(18),
                                        child: IconButton(
                                          tooltip: context.tr(
                                            "Mobil görüntüyü gizle",
                                          ),
                                          visualDensity: VisualDensity.compact,
                                          onPressed: () => setState(
                                            () => _mobilePreviewHidden = true,
                                          ),
                                          icon: const Icon(
                                            Icons.visibility_off,
                                            color: Colors.white,
                                          ),
                                        ),
                                      ),
                                    ),
                                ],
                              ),
                            ),
                            if (_subtitleSettingsVisible)
                              Expanded(
                                child: Material(
                                  color: const Color(0xF012182C),
                                  child: SingleChildScrollView(
                                    padding: const EdgeInsets.fromLTRB(
                                      16,
                                      0,
                                      16,
                                      18,
                                    ),
                                    child: _buildSubtitleSettings(),
                                  ),
                                ),
                              )
                            else
                              Expanded(child: _buildConnectionControls()),
                          ],
                        );
                      },
                    ),
                  ),
            if (_hidePreviewDuringAutoStart && !_pictureInPictureMode)
              ColoredBox(
                color: Color(0xFF0A0F1E),
                child: SafeArea(
                  child: Center(
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        SizedBox(
                          width: 36,
                          height: 36,
                          child: CircularProgressIndicator(strokeWidth: 3),
                        ),
                        SizedBox(height: 18),
                        Text(
                          context.tr(
                            _xbox ? 'Xbox’a bağlanılıyor' : "PS5’e bağlanılıyor",
                          ),
                          style: TextStyle(
                            fontSize: 18,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        SizedBox(height: 6),
                        Text(
                          context.tr("Çeviri hazırlanıyor…"),
                          style: TextStyle(color: Colors.white70),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            Positioned(
              top: 8,
              left: 8,
              child: SafeArea(
                child: AnimatedBuilder(
                  animation: AccessService.instance,
                  builder: (context, child) {
                    final access = AccessService.instance.status;
                    if (access.source != 'free_trial' ||
                        !const ['trial', 'expired'].contains(access.state)) {
                      return const SizedBox.shrink();
                    }
                    return IgnorePointer(
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          color: Colors.black87,
                          borderRadius: BorderRadius.circular(8),
                        ),
                        child: Padding(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 10,
                            vertical: 6,
                          ),
                          child: Text(
                            access.state == 'expired'
                                ? context.tr("Deneme bitti")
                                : 'Deneme ${access.remainingLabel}',
                            style: const TextStyle(
                              color: Colors.white,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                      ),
                    );
                  },
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildConnectionControls() => SingleChildScrollView(
    padding: const EdgeInsets.all(20),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Card(
          color: const Color(0xFF191F34),
          child: Padding(
            padding: EdgeInsets.all(12),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(Icons.info_outline, color: Color(0xFF8AB6FF)),
                SizedBox(width: 10),
                Expanded(
                  child: Text(
                    context.tr(
                      _xbox
                          ? 'Xbox, uzaktan oynatma açıkken TV’nin sesini kesip oyun sesini telefona gönderir. Oyunu Xbox’ta kendi kumandanla oynamaya devam et.'
                          : "Ana kullanıcıda oynamak için Remote Play oturumunu açık tut. PS5’e bağlı kumandada PS tuşuna basıp ana kullanıcıyı seç; Remote Play hesabından çıkma veya bağlantıyı kesme.",
                    ),
                    style: TextStyle(fontSize: 12, height: 1.35),
                  ),
                ),
              ],
            ),
          ),
        ),
        const SizedBox(height: 8),
        Text(
          context.trMessage(_status),
          textAlign: TextAlign.center,
          style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
        ),
        if (_error != null) ...[
          const SizedBox(height: 8),
          Text(
            context.trMessage(_error!),
            textAlign: TextAlign.center,
            style: const TextStyle(color: Colors.orangeAccent),
          ),
          if (ProblemReportButton.supported && !_starting)
            Center(
              child: ProblemReportButton(problem: _reportLabel ?? _error!),
            ),
        ],
        OutlinedButton.icon(
          onPressed: _openSubtitleSettings,
          icon: const Icon(Icons.closed_caption),
          label: Text(context.tr("Altyazı alanlarını ve ayarlarını aç")),
        ),
        const SizedBox(height: 14),
        FilledButton.icon(
          onPressed: _stopping || _forgettingConsole || _reconnectTimer != null
              ? null
              : (_starting || _sessionActive
                    ? (widget.activateSubtitlesOnStart
                          ? _stopTranslationAndExit
                          : _disconnect)
                    : _connect),
          icon: _starting || _stopping || _reconnectTimer != null
              ? const SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : Icon(_sessionActive ? Icons.link_off : Icons.play_arrow),
          label: Text(
            _stopping
                ? context.tr("Bağlantı kesiliyor…")
                : _starting
                ? context.tr("Bağlantıyı iptal et")
                : _reconnectTimer != null
                ? context.tr("PS5 yeniden denenecek…")
                : (_sessionActive
                      ? (widget.activateSubtitlesOnStart
                            ? context.tr("Çeviriyi durdur")
                            : context.tr("Bağlantıyı kes"))
                      : context.tr(_xbox ? 'Xbox’a bağlan' : "PS5’e bağlan")),
          ),
        ),
        // The Xbox is changed on its own page; this deletes the PS5's record.
        if (!_xbox) ...[
          const SizedBox(height: 10),
          OutlinedButton.icon(
            onPressed: _forgettingConsole ? null : _disconnectAndForgetConsole,
            icon: _forgettingConsole
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.delete_outline),
            label: Text(
              _forgettingConsole
                  ? context.tr("PS5 kaydı siliniyor…")
                  : context.tr("Bağlantıyı kes, kayıtları sil ve çık"),
            ),
          ),
        ],
      ],
    ),
  );
}

/// "Buzlu cam", in the style of Apple's glass: a strong blur that lifts the
/// colours behind it, a light translucent surface tinted by the subtitle
/// background colour, a bright rim lit from the top left and a soft shadow.
/// The subtitle background opacity sets the [tint] over its full range:
/// "Arka plan saydamlığı" 0 % is an opaque box with the glossy rim, 100 % the
/// lightest glass (Semih, 14 Dec). Where a platform cannot blur the video
/// behind it, the lightest glass is darker ([tintOf]).
class FrostedSubtitleBox extends StatelessWidget {
  const FrostedSubtitleBox({
    super.key,
    required this.color,
    required this.tint,
    required this.child,
  });

  /// A spoken line's empty box: at least this full, so the English under it
  /// never shows through.
  static const spokenTint = 0.86;

  final Color color;

  /// How full the colour is (0..1): 1 is opaque.
  final double tint;
  final Widget child;

  /// iOS blurs the video behind the box; elsewhere the tint must hide more.
  static bool get _blursVideo => defaultTargetPlatform == TargetPlatform.iOS;

  /// The tint for the background [opacity] of a subtitle in its own box: at
  /// full transparency light and see-through where the blur works, darker where
  /// it may not.
  static double tintOf(double opacity) => _blursVideo
      ? 0.16 + 0.84 * opacity.clamp(0.0, 1.0)
      : subtitleBoxTint(opacity);

  static final _lift = ColorFilter.matrix(<double>[
    // Saturation 1.5 and a little brightness: the glass "glows" with the scene.
    1.31, -0.25, -0.03, 0, 6, //
    -0.08, 1.48, -0.03, 0, 6, //
    -0.08, -0.25, 1.70, 0, 6, //
    0, 0, 0, 1, 0, //
  ]);

  @override
  Widget build(BuildContext context) {
    final base = Color.alphaBlend(
      color.withValues(alpha: tint),
      Colors.white.withValues(alpha: _blursVideo ? 0.06 : 0.02),
    );
    final radius = BorderRadius.circular(18);
    return DecoratedBox(
      decoration: BoxDecoration(
        borderRadius: radius,
        boxShadow: [
          BoxShadow(
            color: Colors.black.withValues(alpha: 0.22),
            blurRadius: 18,
            offset: const Offset(0, 6),
          ),
        ],
      ),
      child: ClipRRect(
        borderRadius: radius,
        child: BackdropFilter(
          filter: ImageFilter.compose(
            outer: ImageFilter.blur(
              sigmaX: 26,
              sigmaY: 26,
              tileMode: TileMode.mirror,
            ),
            inner: _lift,
          ),
          child: CustomPaint(
            foregroundPainter: _GlassRimPainter(radius: 18),
            child: DecoratedBox(
              decoration: BoxDecoration(
                borderRadius: radius,
                gradient: LinearGradient(
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                  colors: [
                    Color.alphaBlend(
                      Colors.white.withValues(alpha: 0.18),
                      base,
                    ),
                    base,
                    Color.alphaBlend(
                      Colors.white.withValues(alpha: 0.07),
                      base,
                    ),
                  ],
                  stops: const [0, 0.55, 1],
                ),
              ),
              child: child,
            ),
          ),
        ),
      ),
    );
  }
}

/// The glass edge: a thin rim, bright where the light falls (top left), faint
/// at the sides, a soft glow again at the bottom right; and a sheen along the
/// top inside.
class _GlassRimPainter extends CustomPainter {
  const _GlassRimPainter({required this.radius});

  final double radius;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final rect = Offset.zero & size;
    final r = math.min(radius, size.height / 2);
    final rrect = RRect.fromRectAndRadius(rect.deflate(0.75), Radius.circular(r));
    // A thin rim all around.
    canvas.drawRRect(
      rrect,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1
        ..color = Colors.white.withValues(alpha: 0.16),
    );
    // The specular edge: crisp and bright along the top, fading at the ends.
    canvas.save();
    canvas.clipRect(Rect.fromLTWH(0, 0, size.width, size.height * 0.42));
    canvas.drawRRect(
      rrect,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5
        ..shader = LinearGradient(
          colors: [
            Colors.white.withValues(alpha: 0.25),
            Colors.white.withValues(alpha: 0.88),
            Colors.white.withValues(alpha: 0.6),
            Colors.white.withValues(alpha: 0.15),
          ],
          stops: const [0, 0.3, 0.7, 1],
        ).createShader(rect),
    );
    canvas.restore();
    // Bounce light along the bottom edge.
    canvas.save();
    canvas.clipRect(
      Rect.fromLTWH(0, size.height * 0.7, size.width, size.height * 0.3),
    );
    canvas.drawRRect(
      rrect,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1
        ..color = Colors.white.withValues(alpha: 0.2),
    );
    canvas.restore();
    // A sheen along the top inside.
    final sheenHeight = math.min(size.height * 0.45, 22.0);
    canvas.save();
    canvas.clipRRect(RRect.fromRectAndRadius(rect, Radius.circular(r)));
    canvas.drawRect(
      Rect.fromLTWH(0, 0, size.width, sheenHeight),
      Paint()
        ..shader = LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [
            Colors.white.withValues(alpha: 0.16),
            Colors.white.withValues(alpha: 0),
          ],
        ).createShader(Rect.fromLTWH(0, 0, size.width, sheenHeight)),
    );
    canvas.restore();
  }

  @override
  bool shouldRepaint(_GlassRimPainter oldDelegate) =>
      oldDelegate.radius != radius;
}
