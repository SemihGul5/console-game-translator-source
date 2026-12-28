import 'dart:async';

import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/voice_sample_service.dart';

const _panel = Color(0xFF151D33);
const _border = Color(0xFF2A3654);
const _muted = Color(0xFF9FABC6);
const _dubbingColor = Color(0xFFFFAB91);

/// "Örnek dinle": a dubbed game's short scenes, open to everyone. Without
/// Premium it ends with [premiumLabel], which closes it and calls
/// [onOpenPremium].
Future<void> showDubbingSamples(
  BuildContext context, {
  required String gameName,
  required String languageLabel,
  required List<VoiceSample> samples,
  String? premiumLabel,
  VoidCallback? onOpenPremium,
  VoiceSampleService? service,
}) => showModalBottomSheet<void>(
  context: context,
  isScrollControlled: true,
  useSafeArea: true,
  showDragHandle: true,
  backgroundColor: _panel,
  builder: (context) => _DubbingSamplesSheet(
    gameName: gameName,
    languageLabel: languageLabel,
    samples: samples,
    premiumLabel: premiumLabel,
    onOpenPremium: onOpenPremium,
    service: service ?? VoiceSampleService.instance,
  ),
);

class _DubbingSamplesSheet extends StatefulWidget {
  const _DubbingSamplesSheet({
    required this.gameName,
    required this.languageLabel,
    required this.samples,
    required this.premiumLabel,
    required this.onOpenPremium,
    required this.service,
  });

  final String gameName;
  final String languageLabel;
  final List<VoiceSample> samples;
  final String? premiumLabel;
  final VoidCallback? onOpenPremium;
  final VoiceSampleService service;

  @override
  State<_DubbingSamplesSheet> createState() => _DubbingSamplesSheetState();
}

class _DubbingSamplesSheetState extends State<_DubbingSamplesSheet>
    with WidgetsBindingObserver {
  /// Moves the bar and the highlighted line while a sample plays.
  Timer? _ticker;
  VoiceSample? _failed;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    widget.service.addListener(_changed);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    widget.service.removeListener(_changed);
    _ticker?.cancel();
    unawaited(widget.service.stop());
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused) unawaited(widget.service.stop());
  }

  void _changed() {
    if (!mounted) return;
    final playing = widget.service.current != null && !widget.service.loading;
    if (playing) {
      _ticker ??= Timer.periodic(
        const Duration(milliseconds: 100),
        (_) => setState(() {}),
      );
    } else {
      _ticker?.cancel();
      _ticker = null;
    }
    setState(() {});
  }

  Future<void> _toggle(VoiceSample sample) async {
    setState(() => _failed = null);
    if (identical(widget.service.current, sample)) {
      await widget.service.stop();
      return;
    }
    final played = await widget.service.play(sample);
    if (!played && mounted) setState(() => _failed = sample);
  }

  @override
  Widget build(BuildContext context) {
    final premiumLabel = widget.premiumLabel;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            widget.gameName,
            style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 2),
          Text(
            context.tr('{0} dublajdan kısa sahneler', [widget.languageLabel]),
            style: const TextStyle(color: _muted, fontSize: 13),
          ),
          const SizedBox(height: 12),
          Flexible(
            child: SingleChildScrollView(
              child: Column(
                children: [
                  for (final sample in widget.samples) _scene(context, sample),
                ],
              ),
            ),
          ),
          if (premiumLabel != null) ...[
            const SizedBox(height: 4),
            FilledButton.icon(
              key: const ValueKey('dubbing-samples-premium'),
              onPressed: () {
                Navigator.of(context).pop();
                widget.onOpenPremium?.call();
              },
              icon: const Icon(Icons.workspace_premium_rounded),
              label: Text(premiumLabel),
            ),
          ],
        ],
      ),
    );
  }

  Widget _scene(BuildContext context, VoiceSample sample) {
    final service = widget.service;
    final current = identical(service.current, sample);
    final playing = current && !service.loading;
    final position = playing ? service.position : Duration.zero;
    final said = playing ? sample.lineAt(position) : -1;
    final title = sample.title(Localizations.localeOf(context).languageCode);
    final label = context.tr(current ? 'Durdur' : 'Dinle');
    final rtl = sample.lang == 'ar';
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: current ? _dubbingColor : _border),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          IconButton.filledTonal(
            key: ValueKey('dubbing-sample-${sample.fileName}'),
            tooltip: '$label: $title',
            onPressed: () => unawaited(_toggle(sample)),
            icon: current && service.loading
                ? const SizedBox.square(
                    dimension: 20,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : Icon(current ? Icons.stop_rounded : Icons.play_arrow_rounded),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        title,
                        style: const TextStyle(fontWeight: FontWeight.w700),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Text(
                      context.tr('{0} sn', [
                        (sample.duration.inMilliseconds / 1000).round(),
                      ]),
                      style: const TextStyle(color: _muted, fontSize: 12),
                    ),
                  ],
                ),
                // The dubbing's own words, in its own direction, whatever the
                // interface's language is.
                for (final (index, line) in sample.lines.indexed)
                  Padding(
                    padding: const EdgeInsets.only(top: 4),
                    child: Text.rich(
                      TextSpan(
                        children: [
                          if (line.speaker.isNotEmpty)
                            TextSpan(
                              text: '${line.speaker}: ',
                              style: const TextStyle(
                                color: _dubbingColor,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                          TextSpan(text: line.text),
                        ],
                      ),
                      textDirection: rtl
                          ? TextDirection.rtl
                          : TextDirection.ltr,
                      style: TextStyle(
                        fontSize: 13,
                        height: 1.35,
                        color: index == said ? Colors.white : _muted,
                      ),
                    ),
                  ),
                if (current) ...[
                  const SizedBox(height: 8),
                  LinearProgressIndicator(
                    value: service.loading
                        ? null
                        : (position.inMilliseconds /
                                  sample.duration.inMilliseconds)
                              .clamp(0.0, 1.0),
                    minHeight: 3,
                    color: _dubbingColor,
                  ),
                ],
                if (identical(_failed, sample)) ...[
                  const SizedBox(height: 6),
                  Text(
                    context.tr(
                      'Örnek çalınamadı. İnternet bağlantını kontrol edip yeniden dene.',
                    ),
                    style: const TextStyle(color: _dubbingColor, fontSize: 12),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}
