import 'package:flutter/foundation.dart'
    show TargetPlatform, defaultTargetPlatform;
import 'package:flutter/material.dart';

import '../l10n/app_language.dart';
import '../l10n/app_localizations.dart';
import '../screens/translation_cache_screen.dart';
import '../services/new_game_notices.dart';
import '../services/usage_statistics.dart';
import 'settings_section.dart';

/// Ayarlar → Uygulama: the interface language, chosen in a dialog. Moved here
/// from the profile tab (Semih, 18 Dec: it is a setting).
class AppLanguageEntry extends StatelessWidget {
  const AppLanguageEntry({super.key, required this.onChangeLanguage});

  /// Null while a change runs or the preferences load: the row is disabled.
  final Future<void> Function(String)? onChangeLanguage;

  @override
  Widget build(BuildContext context) {
    final language = AppLanguageScope.maybeOf(context);
    if (language == null) return const SizedBox.shrink();
    return SettingsEntry(
      icon: Icons.language_rounded,
      title: context.tr('Uygulama dili'),
      subtitle: language.preference == 'system'
          ? context.tr('Sistem dili')
          : AppLanguage.nativeName(language.preference),
      onTap: language.changing || !language.ready || onChangeLanguage == null
          ? null
          : () => _select(context),
    );
  }

  Future<void> _select(BuildContext context) async {
    final scope = AppLanguageScope.maybeOf(context);
    final selected = await showDialog<String>(
      context: context,
      builder: (context) => SimpleDialog(
        title: Text(context.tr('Uygulama dili')),
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(24, 0, 24, 12),
            child: Text(
              context.tr(
                defaultTargetPlatform == TargetPlatform.iOS
                    ? 'Uygulama dili Yerel - Hızlı’nın hedef dilini otomatik ayarlar.'
                    : 'Uygulama dili Model B’nin hedef dilini otomatik ayarlar.',
              ),
            ),
          ),
          for (final preference in AppLanguage.preferences)
            ListTile(
              key: ValueKey('app-language-choice-$preference'),
              title: Text(
                preference == 'system'
                    ? context.tr('Sistem dili')
                    : AppLanguage.nativeName(preference),
              ),
              selected: (scope?.preference ?? 'system') == preference,
              trailing: (scope?.preference ?? 'system') == preference
                  ? const Icon(Icons.check_rounded)
                  : null,
              onTap: () => Navigator.pop(context, preference),
            ),
        ],
      ),
    );
    final change = onChangeLanguage;
    if (selected != null && context.mounted && change != null) {
      await change(selected);
    }
  }
}

/// Ayarlar → Uygulama: the translation cache's limits, backup and clearing.
class TranslationCacheEntry extends StatelessWidget {
  const TranslationCacheEntry({super.key});

  @override
  Widget build(BuildContext context) => SettingsEntry(
    icon: Icons.storage_rounded,
    title: context.tr('Çeviri önbelleği'),
    subtitle: context.tr('Saklama sınırları, yedekleme ve temizleme'),
    onTap: () => Navigator.of(context).push(
      MaterialPageRoute<void>(builder: (_) => const TranslationCacheScreen()),
    ),
  );
}

/// "Yeni oyun bildirimleri"; shown on Android only.
class NewGameNoticesEntry extends StatefulWidget {
  const NewGameNoticesEntry({super.key});

  @override
  State<NewGameNoticesEntry> createState() => _NewGameNoticesEntryState();
}

class _NewGameNoticesEntryState extends State<NewGameNoticesEntry>
    with WidgetsBindingObserver {
  final _notices = NewGameNotices.instance;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _notices.load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Back from the phone's settings.
    if (state == AppLifecycleState.resumed) _notices.load();
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: _notices,
    builder: (context, _) => SettingsToggleEntry(
      switchKey: const ValueKey('new-game-notices'),
      icon: Icons.notifications_none_rounded,
      color: const Color(0xFFFFC857),
      title: context.tr('Yeni oyun bildirimleri'),
      subtitle: context.tr(
        _notices.loaded && !_notices.allowed
            ? 'Telefonda bildirim izni kapalı, açmak için dokun'
            : 'Dilinde yeni oyunlar eklenince sessizce haber verir',
      ),
      value: _notices.on,
      onChanged: _notices.loaded ? _notices.setEnabled : null,
    ),
  );
}

/// The answer of [UsageConsentDialog], changed at any time. Hidden where
/// nothing can be sent (iPhone, builds without Firebase).
class UsageStatisticsEntry extends StatefulWidget {
  const UsageStatisticsEntry({super.key});

  @override
  State<UsageStatisticsEntry> createState() => _UsageStatisticsEntryState();
}

class _UsageStatisticsEntryState extends State<UsageStatisticsEntry> {
  final _usage = UsageStatistics.instance;

  @override
  void initState() {
    super.initState();
    _usage.load();
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: _usage,
    builder: (context, _) => !_usage.available
        ? const SizedBox.shrink()
        : SettingsToggleEntry(
            switchKey: const ValueKey('usage-statistics'),
            icon: Icons.insights_rounded,
            title: context.tr('Kullanım istatistiği ve çökme raporu'),
            subtitle: context.tr('Adın ve oyundaki yazılar olmadan gönderilir'),
            value: _usage.allowed == true,
            onChanged: _usage.setAllowed,
          ),
  );
}
