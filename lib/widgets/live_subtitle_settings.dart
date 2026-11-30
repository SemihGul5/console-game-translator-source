import 'package:flutter/material.dart';

import '../models/subtitle_settings.dart';
import '../services/subtitle_settings_hub.dart';

/// The subtitle settings for the Ayarlar tab's switches: loaded through
/// [SubtitleSettingsHub], loaded again whenever [revision] changes (the tab is
/// opened, the stream screen's panel is closed), and each change is shown at
/// once and saved in order. [builder] gets null until the first load ends.
class LiveSubtitleSettings extends StatefulWidget {
  const LiveSubtitleSettings({
    super.key,
    required this.revision,
    required this.builder,
  });

  final Object? revision;
  final Widget Function(
    BuildContext context,
    SubtitleSettings? settings,
    ValueChanged<SubtitleSettings> onChanged,
  )
  builder;

  @override
  State<LiveSubtitleSettings> createState() => _LiveSubtitleSettingsState();
}

class _LiveSubtitleSettingsState extends State<LiveSubtitleSettings> {
  SubtitleSettings? _settings;

  /// Saves run one after another, so a quick second tap builds on the first.
  Future<void> _saving = Future.value();

  /// Changes not saved yet: until the last one is, a save finishing does not
  /// show its older result over a newer tap.
  int _pending = 0;

  @override
  void initState() {
    super.initState();
    SubtitleSettingsHub.instance.external.addListener(_adopt);
    _reload();
  }

  @override
  void didUpdateWidget(LiveSubtitleSettings oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.revision != widget.revision) _reload();
  }

  @override
  void dispose() {
    SubtitleSettingsHub.instance.external.removeListener(_adopt);
    super.dispose();
  }

  void _reload() {
    _saving = _saving.then((_) async {
      try {
        final settings = await SubtitleSettingsHub.instance.load();
        if (mounted) setState(() => _settings = settings);
      } catch (error) {
        debugPrint('Subtitle settings load failed: $error');
      }
    });
  }

  void _adopt() {
    final settings = SubtitleSettingsHub.instance.external.value;
    if (settings != null && _pending == 0 && mounted) {
      setState(() => _settings = settings);
    }
  }

  void _changed(SubtitleSettings settings) {
    final before = _settings;
    if (before == null) return;
    setState(() => _settings = settings);
    _pending++;
    _saving = _saving.then((_) async {
      try {
        final saved = await SubtitleSettingsHub.instance.saveChange(
          before,
          settings,
        );
        if (_pending == 1 && mounted) setState(() => _settings = saved);
      } catch (error) {
        debugPrint('Subtitle settings save failed: $error');
      } finally {
        _pending--;
      }
    });
  }

  @override
  Widget build(BuildContext context) =>
      widget.builder(context, _settings, _changed);
}
