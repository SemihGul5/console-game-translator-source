import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../l10n/app_localizations.dart';

/// iPhone only, while translation runs: "Arka planda sürdür (Resim içinde
/// resim)". iOS has no foreground service; leaving the app while this card's
/// live preview is on screen moves the game picture and the subtitle into the
/// system's Picture in Picture window, and translation keeps going while the
/// window is open (ios/Runner/BackgroundPiP.swift). Also "Ekranı karart":
/// iOS stops the app when the screen locks, a dimmed screen keeps it running.
class BackgroundPipCard extends StatefulWidget {
  const BackgroundPipCard({super.key});

  @override
  State<BackgroundPipCard> createState() => _BackgroundPipCardState();
}

class _BackgroundPipCardState extends State<BackgroundPipCard> {
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );
  static const _events = EventChannel(
    'com.abrebostudio.consolegametranslator/pip_events',
  );
  static const _previewType =
      'com.abrebostudio.consolegametranslator/pip_preview';

  StreamSubscription<dynamic>? _subscription;
  Map<Object?, Object?> _state = const {};
  bool _textsSent = false;

  bool get _supported => _state['supported'] == true;
  bool get _enabled => _state['enabled'] != false;
  bool get _possible => _state['possible'] == true;
  bool get _active => _state['active'] == true;
  bool get _pausedWhileAway => _state['pausedWhileAway'] == true;

  @override
  void initState() {
    super.initState();
    _subscription = _events.receiveBroadcastStream().listen((event) {
      if (event is Map && mounted) setState(() => _state = event);
    }, onError: (Object _) {});
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_textsSent) return;
    _textsSent = true;
    unawaited(
      _channel
          .invokeMethod<void>('setBackgroundPipTexts', {
            'waiting': context.tr('Remote Play karesi bekleniyor'),
            'stale': context.tr('Çeviri beklemede'),
            'wake': context.tr('Ekranı açmak için dokun'),
          })
          .catchError((Object _) {}),
    );
  }

  @override
  void dispose() {
    unawaited(_subscription?.cancel());
    super.dispose();
  }

  Future<void> _call(String method, [Object? arguments]) async {
    try {
      final result = await _channel.invokeMethod<Object?>(method, arguments);
      if (result is Map && mounted) setState(() => _state = result);
    } on PlatformException {
      // The card shows the last state; nothing else depends on it.
    } on MissingPluginException {
      // Not on iPhone.
    }
  }

  @override
  Widget build(BuildContext context) {
    final caption = const TextStyle(
      color: Color(0xFFB6C0D0),
      fontSize: 12.5,
      height: 1.45,
    );
    return Container(
      key: const ValueKey('home-background-pip'),
      padding: const EdgeInsets.fromLTRB(14, 8, 14, 12),
      decoration: BoxDecoration(
        color: const Color(0xFF151E2D),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: const Color(0xFF303C51)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (_pausedWhileAway) ...[
            const SizedBox(height: 4),
            _note(context),
            const SizedBox(height: 6),
          ],
          SwitchListTile.adaptive(
            contentPadding: EdgeInsets.zero,
            value: _enabled,
            onChanged: _state.isEmpty || !_supported
                ? null
                : (value) => _call('setBackgroundPipEnabled', value),
            title: Text(
              context.tr('Arka planda sürdür (Resim içinde resim)'),
              style: const TextStyle(
                color: Colors.white,
                fontSize: 15,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
          if (_state.isNotEmpty && !_supported)
            Text(
              context.tr(
                'Bu cihaz Resim içinde resmi desteklemiyor. Oyun oynarken uygulamayı ekranda açık tut.',
              ),
              style: caption,
            )
          else if (_enabled) ...[
            ClipRRect(
              borderRadius: BorderRadius.circular(10),
              child: const AspectRatio(
                aspectRatio: 16 / 9,
                child: UiKitView(viewType: _previewType),
              ),
            ),
            const SizedBox(height: 8),
            Text(
              context.tr(
                'Uygulamadan çıkınca bu görüntü ve canlı altyazı küçük bir pencerede sürer, çeviri ve TV’ye gönderim devam eder. Küçük pencereyi kapatırsan iOS uygulamayı duraklatır.',
              ),
              style: caption,
            ),
          ] else
            Text(
              context.tr(
                'Oyun oynarken uygulamayı ekranda açık tut ya da bu ayarı aç. iOS, uygulama arka plana geçince bağlantıyı durdurur.',
              ),
              style: caption,
            ),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 4,
            children: [
              if (_enabled && _possible && !_active)
                OutlinedButton.icon(
                  onPressed: () => _call('startPictureInPicture'),
                  icon: const Icon(
                    Icons.picture_in_picture_alt_rounded,
                    size: 18,
                  ),
                  label: Text(context.tr('Küçük pencereyi aç')),
                ),
              OutlinedButton.icon(
                onPressed: () => _call('dimScreen'),
                icon: const Icon(Icons.brightness_2_outlined, size: 18),
                label: Text(context.tr('Ekranı karart')),
              ),
            ],
          ),
          Text(
            context.tr(
              'Ekran kilitlenirse iOS çeviriyi durdurur. Ekranı karartınca çeviri sürer; dokununca ekran açılır.',
            ),
            style: caption.copyWith(
              fontSize: 11.5,
              color: const Color(0xFF8C97AB),
            ),
          ),
        ],
      ),
    );
  }

  Widget _note(BuildContext context) => Container(
    padding: const EdgeInsets.fromLTRB(10, 8, 4, 4),
    decoration: BoxDecoration(
      color: const Color(0x33FFC46B),
      borderRadius: BorderRadius.circular(10),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          context.tr(
            'Uygulama arka plandayken ya da ekran kilitliyken iOS çeviriyi durdurdu. Remote Play yeniden bağlanıyor.',
          ),
          style: const TextStyle(
            color: Color(0xFFFFC46B),
            fontSize: 12.5,
            height: 1.4,
          ),
        ),
        Align(
          alignment: AlignmentDirectional.centerEnd,
          child: TextButton(
            onPressed: () => _call('dismissBackgroundPipNote'),
            child: Text(context.tr('Tamam')),
          ),
        ),
      ],
    ),
  );
}
