import 'dart:async';

import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/lg_tv_install.dart';
import '../services/tv_output_service.dart';

/// Moves an LG TV between notifications and our TV app (Beta) with one tap.
/// What is not set up yet opens its setup through [onSetUp].
class LgModeSwitch extends StatefulWidget {
  const LgModeSwitch({super.key, required this.onSetUp});

  final void Function(TvOutputKind kind) onSetUp;

  /// An LG TV is in use or saved, and this phone can have both modes.
  static bool get available {
    final output = TvOutputService.instance;
    return LgTvInstall.supported &&
        output.kind.brand == TvOutputKind.lg &&
        (output.isConnected || output.hasSavedPairing);
  }

  @override
  State<LgModeSwitch> createState() => _LgModeSwitchState();
}

class _LgModeSwitchState extends State<LgModeSwitch> {
  final _output = TvOutputService.instance;
  StreamSubscription<Object?>? _changes;
  bool _working = false;

  @override
  void initState() {
    super.initState();
    _changes = _output.connectionStateChanges.listen((_) {
      if (mounted) setState(() {});
    });
  }

  @override
  void dispose() {
    unawaited(_changes?.cancel());
    super.dispose();
  }

  Future<void> _choose(TvOutputKind kind) async {
    if (_working) return;
    if (kind == _output.kind) return _output.keepLgNotifications();
    setState(() => _working = true);
    String? error;
    var setUp = false;
    try {
      if (kind == TvOutputKind.lg) {
        setUp = !_output.hasLgNotifications;
        if (!setUp) await _output.useLgNotifications();
      } else {
        final host = await LgTvInstall.savedHost();
        setUp = host == null;
        if (host != null) error = await _output.useLgApp(host);
        // Only the setup page can ask for the passphrase again.
        if (error == 'key_refused' || error == 'passphrase_needed') {
          setUp = true;
        }
      }
    } catch (_) {
      error = 'install_failed';
    }
    if (!mounted) return;
    setState(() => _working = false);
    if (setUp) return widget.onSetUp(kind);
    if (error != null && error != 'cancelled') {
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(
        SnackBar(content: Text(context.tr(LgTvInstall.errorText(error)))),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    const accent = Color(0xFF8AB6FF);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 8,
          runSpacing: 6,
          children: [
            for (final (kind, label) in const [
              (TvOutputKind.lg, 'Bildirim modu'),
              (TvOutputKind.lgApp, 'TV uygulaması • Beta'),
            ])
              ChoiceChip(
                key: ValueKey('lg-mode-${kind.name}'),
                label: Text(context.tr(label)),
                selected: _output.kind == kind,
                visualDensity: VisualDensity.compact,
                selectedColor: accent,
                checkmarkColor: const Color(0xFF0A0F1E),
                labelStyle: TextStyle(
                  fontSize: 12,
                  color: _output.kind == kind
                      ? const Color(0xFF0A0F1E)
                      : const Color(0xFFC9D3E3),
                ),
                onSelected: _working ? null : (_) => unawaited(_choose(kind)),
              ),
          ],
        ),
        if (_working || _output.lgAppAwaitsTv) ...[
          const SizedBox(height: 8),
          Text(
            context.tr(
              _output.lgAppAwaitsTv
                  ? 'TV bağlandı. TV’de HDMI girişini seçip oyun + örnek altyazı testini onayla.'
                  : 'TV’ye bağlanıyor…',
            ),
            style: const TextStyle(color: accent, fontSize: 12, height: 1.4),
          ),
        ],
      ],
    );
  }
}
