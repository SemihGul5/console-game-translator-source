import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../l10n/app_localizations.dart';
import '../screens/lg_tv_install_screen.dart';
import '../screens/samsung_tv_install_screen.dart';
import '../services/app_links.dart';
import '../services/lan_tv_address.dart';
import '../services/lg_tv_install.dart';
import '../services/lg_webos_client.dart';
import '../services/samsung_tv_install.dart';
import '../services/tv_output_service.dart';
import 'lg_tv_finder.dart';
import 'problem_report.dart';
import 'samsung_tv_finder.dart';
import 'tv_feature_summary.dart';
import 'tv_platform_selector.dart';
import 'tv_setup_frame.dart';

const _accent = Color(0xFF8AB6FF);
const _muted = Color(0xFF9FABC6);
const _choice = Color(0xFF1C2742);

class SmartTvSetupDialog extends StatefulWidget {
  /// What the user last said about our Samsung TV app, while the app runs.
  static bool? lastSamsungInstalled;

  /// The LG way the user last chose, while the app runs: our TV app (true) or
  /// notifications (false).
  static bool? lastLgApp;

  const SmartTvSetupDialog({
    super.key,
    required this.kind,
    this.onKindSelected,
    this.offersDubbing = false,
  });
  final TvOutputKind kind;

  /// Dublaj is offered in one of the user's languages.
  final bool offersDubbing;
  final ValueChanged<TvOutputKind>? onKindSelected;

  @override
  State<SmartTvSetupDialog> createState() => _SmartTvSetupDialogState();
}

class _SmartTvSetupDialogState extends State<SmartTvSetupDialog> {
  final _ip = TextEditingController();
  final _lg = LgWebOsClient();
  final _output = TvOutputService.instance;
  StreamSubscription<void>? _samsungChanges;
  StreamSubscription<void>? _outputChanges;
  StreamSubscription<void>? _lgAppChanges;
  bool _encrypted = true;
  bool _busy = false;
  bool _tested = false;
  bool _accepted = false;
  bool _startedSamsung = false;
  bool _guideCopied = false;

  /// The Samsung TV to open our app on.
  late final _samsungAddress = TextEditingController(
    text: _output.samsungHost ?? '',
  );
  bool _openingSamsung = false;

  /// What happened belongs to this error text, for its values.
  List<Object?> _errorValues = const [];

  /// LG through our own TV app (Beta) instead of TV notifications.
  late bool _lgApp =
      LgTvInstall.supported &&
      (widget.kind == TvOutputKind.lgApp ||
          (SmartTvSetupDialog.lastLgApp ?? false));

  /// The TV our LG app is on, while this phone still has its key.
  String? _lgAppHost;
  bool _openingLgApp = false;
  bool _startedLgApp = false;

  bool get _isLg => widget.kind.brand == TvOutputKind.lg;

  /// "Kurulu" or "Kurulu değil" for our Samsung TV app; null until the user
  /// says which.
  late bool? _samsungInstalled =
      _output.samsung.isRunning || _output.samsungHost != null
      ? true
      : SmartTvSetupDialog.lastSamsungInstalled;
  String? _error;
  String? _errorCode;

  @override
  void initState() {
    super.initState();
    unawaited(LanTvAddress.prefill(_ip));
    _samsungChanges = _output.samsung.changes.listen((_) {
      if (mounted) setState(() {});
    });
    _outputChanges = _output.connectionStateChanges.listen((_) {
      if (mounted && _openingSamsung) setState(() {});
    });
    if (_isLg && LgTvInstall.supported) {
      _lgAppChanges = _output.lgApp.changes.listen((_) {
        if (mounted) setState(() {});
      });
      unawaited(_readLgAppHost(first: true));
    }
  }

  /// A TV that already has our app opens on that choice, unless the user chose
  /// or uses notifications.
  Future<void> _readLgAppHost({bool first = false}) async {
    final host = await LgTvInstall.savedHost();
    if (!mounted) return;
    setState(() {
      _lgAppHost = host;
      if (first &&
          host != null &&
          SmartTvSetupDialog.lastLgApp == null &&
          !_busy &&
          _output.sessionToken == null) {
        _lgApp = true;
      }
    });
  }

  @override
  void dispose() {
    _ip.dispose();
    _samsungAddress.dispose();
    unawaited(_samsungChanges?.cancel());
    unawaited(_outputChanges?.cancel());
    unawaited(_lgAppChanges?.cancel());
    if (!_accepted) {
      if (_startedLgApp) unawaited(_output.lgApp.stop());
      unawaited(_lg.disconnect());
      if (_startedSamsung) unawaited(_output.cancelSamsungSetup());
    }
    super.dispose();
  }

  Future<void> _testLg() async {
    setState(() {
      _busy = true;
      _error = null;
      _errorCode = null;
      _tested = false;
    });
    final ip = _ip.text.trim();
    if (!LanTvAddress.isPrivateIpv4(ip)) {
      setState(() {
        _busy = false;
        _error =
            'Geçerli bir yerel IP adresi gir (ör. 192.168.1.20). TV’de Ayarlar > Ağ bölümünde görünür.';
      });
      return;
    }
    var connected = false;
    try {
      await _lg.connect(ip, encrypted: _encrypted);
      connected = true;
      if (!mounted) return;
      await _lg.testNotification(
        context.tr('Oyun Çevirmeni • TV bağlantı testi'),
      );
      if (mounted) setState(() => _tested = true);
    } catch (error) {
      if (mounted) {
        setState(() {
          if (connected) {
            _error =
                'LG bildirimi gösterilemedi. TV bağlantısını yeniden test et.';
            _errorCode = 'toast ${error.runtimeType}';
          } else {
            _error =
                _lg.lastError ??
                'LG bağlantısı kurulamadı. IP adresini, TV iznini ve bağlantı türünü kontrol et.';
            _errorCode = _lg.lastErrorCode;
          }
        });
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The Samsung setup runs on a computer, so the guide link is copied for
  /// the user to send there rather than only opened on the phone.
  Future<void> _copySamsungGuide() async {
    final language = AppLocalizations.of(context).locale.languageCode;
    final info = await AppInformation.load();
    final uri = AppLinks.tvSetupUri(info, 'samsung', language);
    if (uri == null || !mounted) return;
    await Clipboard.setData(ClipboardData(text: uri.toString()));
    if (mounted) setState(() => _guideCopied = true);
  }

  void _chooseSamsungInstalled(bool installed) => setState(() {
    _samsungInstalled = SmartTvSetupDialog.lastSamsungInstalled = installed;
    _error = null;
    _errorCode = null;
  });

  Future<void> _installFromPhone() async {
    final host = await Navigator.of(context).push<String>(
      MaterialPageRoute(
        builder: (_) =>
            SamsungTvInstallScreen(host: _samsungAddress.text.trim()),
      ),
    );
    if (host == null || !mounted) return;
    _samsungAddress.text = host;
    _chooseSamsungInstalled(true);
    await _openSamsung();
  }

  void _chooseLgApp(bool app) => setState(() {
    _lgApp = SmartTvSetupDialog.lastLgApp = app;
    _error = null;
    _errorCode = null;
  });

  Future<void> _installLgApp() async {
    final installed = await Navigator.of(context).push<bool>(
      MaterialPageRoute(builder: (_) => LgTvInstallScreen(host: _lgAppHost)),
    );
    if (!mounted) return;
    setState(() => _error = _errorCode = null);
    await _readLgAppHost();
    if (installed == true && mounted) await _openLgApp();
  }

  /// Opens our app on the TV with this phone's address and a fresh code, so
  /// nothing has to be typed there. An older TV app is updated on the way.
  Future<void> _openLgApp() async {
    final host = _lgAppHost;
    if (host == null || _openingLgApp) return;
    setState(() {
      _busy = _openingLgApp = _startedLgApp = true;
      _error = _errorCode = null;
    });
    final code = await _output.openLgApp(host);
    if (!mounted) return;
    // A refused key is gone from the phone: the install page asks again. The
    // TV may also have been found at a new address.
    await _readLgAppHost();
    if (!mounted) return;
    setState(() {
      _busy = _openingLgApp = false;
      _error = code == null ? null : LgTvInstall.errorText(code);
      _errorCode = code;
    });
  }

  /// A session with a fresh code, for the TV app the user opens there.
  Future<bool> _startSamsung() async {
    setState(() {
      _busy = true;
      _error = null;
      _errorCode = null;
    });
    try {
      await _output.startSamsung();
      if (!mounted) {
        await _output.cancelSamsungSetup();
        return false;
      }
      _startedSamsung = true;
      return true;
    } catch (_) {
      if (mounted) {
        setState(
          () => _error =
              'Yerel TV oturumu açılamadı. Telefonun Wi-Fi bağlantısını kontrol et.',
        );
      }
      return false;
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// Opens our app on the TV; it finds this phone and connects by itself.
  Future<void> _openSamsung() async {
    final host = _samsungAddress.text.trim();
    if (_openingSamsung) return;
    if (!LanTvAddress.isPrivateIpv4(host)) {
      setState(() {
        _error = 'TV adresini kontrol et.';
        _errorCode = null;
      });
      return;
    }
    FocusScope.of(context).unfocus();
    if (!await _startSamsung() || !mounted) return;
    setState(() => _busy = _openingSamsung = true);
    final code = await _output.openSamsungApp(host);
    if (!mounted) return;
    final moved = _output.samsung.tvHost;
    setState(() {
      _busy = _openingSamsung = false;
      if (code == null && moved != null) _samsungAddress.text = moved;
      if (code == null || code == 'cancelled') return;
      final addresses = _output.samsung.addresses;
      final (text, values) = SamsungTvInstall.openErrorText(
        code,
        host: host,
        phone: addresses.isEmpty ? '?' : addresses.first,
      );
      _error = text;
      _errorValues = values;
      _errorCode = null;
    });
  }

  Future<void> _accept() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      if (_isLg && _lgApp) {
        await _output.activateLgApp(askControl: true);
        // Tested before the user chose the app; dispose keeps what is accepted.
        await _lg.disconnect();
      } else if (_isLg) {
        if (!_lg.isConnected) throw StateError('Disconnected');
        await _output.activateLg(_lg);
      } else {
        await _output.activateSamsung();
      }
      _accepted = true;
      if (mounted) Navigator.pop(context, true);
    } catch (_) {
      if (mounted) {
        setState(() {
          _busy = false;
          _error = 'TV bağlantısı doğrulanamadı. Testi yeniden çalıştır.';
        });
      }
    }
  }

  /// One question first, then only what that answer needs.
  List<Widget> _samsungContent(BuildContext context) => [
    Text(
      context.tr('TV’nde uygulamamız kurulu mu?'),
      style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
    ),
    const SizedBox(height: 10),
    IntrinsicHeight(
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Expanded(
            child: _choiceCard(
              selected: _samsungInstalled == false,
              icon: Icons.install_mobile_rounded,
              onTap: () => _chooseSamsungInstalled(false),
              title: context.tr('Henüz kurulu değil'),
              subtitle: context.tr('İlk kurulum veya güncelleme'),
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: _choiceCard(
              selected: _samsungInstalled == true,
              icon: Icons.connected_tv_rounded,
              onTap: () => _chooseSamsungInstalled(true),
              title: context.tr('Kurulu'),
              subtitle: context.tr('TV’yi telefonla eşleştir'),
            ),
          ),
        ],
      ),
    ),
    ...switch (_samsungInstalled) {
      null => const [],
      false => _samsungInstall(context),
      true => _samsungPairing(context),
    },
  ];

  Widget _choiceCard({
    required bool selected,
    required IconData icon,
    required VoidCallback onTap,
    required String title,
    required String subtitle,
  }) {
    return Semantics(
      button: true,
      selected: selected,
      child: Material(
        color: selected ? _accent.withValues(alpha: 0.14) : _choice,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(14),
          side: BorderSide(
            color: selected ? _accent : const Color(0xFF2A3654),
            width: selected ? 1.5 : 1,
          ),
        ),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: _busy ? null : onTap,
          child: Padding(
            padding: const EdgeInsets.all(12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(icon, color: selected ? _accent : _muted),
                const SizedBox(height: 8),
                Text(
                  title,
                  style: const TextStyle(fontWeight: FontWeight.w700),
                ),
                const SizedBox(height: 2),
                Text(
                  subtitle,
                  style: const TextStyle(color: _muted, fontSize: 12),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _lgChoice(BuildContext context) => IntrinsicHeight(
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Expanded(
          child: _choiceCard(
            selected: !_lgApp,
            icon: Icons.notifications_active_outlined,
            onTap: () => _chooseLgApp(false),
            title: context.tr('Bildirim modu'),
            subtitle: context.tr(
              'Kurulum yok, altyazı TV bildirimi olarak çıkar',
            ),
          ),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: _choiceCard(
            selected: _lgApp,
            icon: Icons.connected_tv_rounded,
            onTap: () => _chooseLgApp(true),
            title: context.tr('TV uygulaması • Beta'),
            subtitle: context.tr('Altyazı yeri, menü ve ekran yazıları'),
          ),
        ),
      ],
    ),
  );

  List<Widget> _lgAppContent(BuildContext context) {
    final session = _output.lgApp;
    final pairing = _startedLgApp ? _output.lgAppPairing : null;
    if (_lgAppHost == null) {
      return [
        Text(
          context.tr(
            'Uygulamamızı bu telefondan LG TV’ne kurarız. Bir kez ücretsiz LG geliştirici hesabı gerekir; yaklaşık 10 dakika sürer.',
          ),
          style: const TextStyle(height: 1.4),
        ),
        const SizedBox(height: 10),
        FilledButton.icon(
          onPressed: _busy ? null : _installLgApp,
          style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(50)),
          icon: const Icon(Icons.install_mobile_rounded),
          label: Text(context.tr('Bu telefondan kur • Beta')),
        ),
        const SizedBox(height: 10),
        ..._lgAppNotes(context),
      ];
    }
    return [
      _samsungStep(
        1,
        context.tr('Uygulamamızı TV’de telefondan aç; kendisi bağlanır.'),
      ),
      FilledButton.icon(
        onPressed: _busy ? null : _openLgApp,
        style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(48)),
        icon: const Icon(Icons.cast_connected_rounded),
        label: Text(
          context.tr(
            _openingLgApp ? "TV uygulaması açılıyor…" : 'TV’de aç ve bağlan',
          ),
        ),
      ),
      if (_openingLgApp) ...[
        const SizedBox(height: 8),
        const LinearProgressIndicator(color: _accent),
      ],
      const SizedBox(height: 10),
      _samsungStep(
        2,
        context.tr(
          'TV’de konsolunun HDMI girişini seç ve örnek altyazıyı onayla.',
        ),
      ),
      if (pairing != null)
        Text(
          context.tr(
            session.isConnected
                ? 'HDMI ve örnek altyazı TV’de onaylandı.'
                : session.hasReceiver
                ? 'TV bağlandı. TV’de HDMI girişini seçip oyun + örnek altyazı testini onayla.'
                : 'TV uygulamasının bağlanması bekleniyor…',
          ),
          style: const TextStyle(color: _accent),
        ),
      if (pairing != null && !session.hasReceiver && !_openingLgApp)
        Padding(
          padding: const EdgeInsets.only(top: 8),
          child: _samsungLabel(
            context.tr(
              'Kendisi bağlanmazsa TV’ye bu adresi ve kodu yaz: {0} • {1}',
              ['\u2066${pairing.address}\u2069', pairing.code],
            ),
          ),
        ),
      if (session.hasReceiver && !_output.hasLgControl(_lgAppHost ?? ''))
        Padding(
          padding: const EdgeInsets.only(top: 8),
          child: _samsungLabel(
            context.tr(
              '“Bağlantıyı kullan”a basınca TV bir izin sorar. Kabul edersen, oyunda PS tuşuna bastığında altyazı ekranı kendiliğinden geri gelir.',
            ),
          ),
        ),
      const SizedBox(height: 8),
      ..._lgAppNotes(context),
      TextButton.icon(
        onPressed: _busy ? null : _installLgApp,
        icon: const Icon(Icons.refresh_rounded),
        label: Text(context.tr('Yeniden kur ya da başka TV seç')),
      ),
    ];
  }

  List<Widget> _lgAppNotes(BuildContext context) => [
    _samsungLabel(
      context.tr(
        'Oyun uygulamamızın içinde görünür; oynarken TV uygulaması açık kalsın. TV başka girişe geçerse buradan yeniden aç. Yazılar ev ağında şifresiz gider.',
      ),
    ),
    const SizedBox(height: 6),
    _samsungLabel(
      context.tr(
        'Bu mod yeni. Olmazsa Bildirim modunu kullan ve “Sorun bildir” ile bize yaz.',
      ),
    ),
    if (ProblemReportButton.supported)
      const ProblemReportButton(),
  ];

  List<Widget> _samsungInstall(BuildContext context) {
    // TODO: Offer the Samsung store instead once the app is published there.
    final computer = [
      Text(
        context.tr(
          'Windows bilgisayar gerekir, ilk kurulum 30–45 dakika sürer. Bütün adımlar rehberde; bağlantıyı bilgisayarına gönder.',
        ),
        style: const TextStyle(height: 1.4),
      ),
      const SizedBox(height: 4),
      Wrap(
        spacing: 8,
        children: [
          TextButton.icon(
            onPressed: _copySamsungGuide,
            icon: Icon(_guideCopied ? Icons.check_rounded : Icons.link_rounded),
            label: Text(
              context.tr(
                _guideCopied ? 'Bağlantı kopyalandı' : 'Bağlantıyı kopyala',
              ),
            ),
          ),
          TextButton.icon(
            onPressed: () => AppLinks.openTvSetup(context, 'samsung'),
            icon: const Icon(Icons.open_in_browser),
            label: Text(context.tr('Rehberi aç')),
          ),
        ],
      ),
    ];
    if (!SamsungTvInstall.supported) {
      return [const SizedBox(height: 14), ...computer];
    }
    return [
      const SizedBox(height: 14),
      FilledButton.icon(
        onPressed: _busy ? null : _installFromPhone,
        style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(50)),
        icon: const Icon(Icons.install_mobile_rounded),
        label: Text(context.tr('Bu telefondan kur • Beta')),
      ),
      const SizedBox(height: 6),
      Text(
        context.tr(
          'Bilgisayar gerekmez. TV’de üç kısa adım var, gerisini telefon yapar.',
        ),
        style: const TextStyle(color: _muted, fontSize: 13, height: 1.4),
      ),
      const SizedBox(height: 4),
      ExpansionTile(
        tilePadding: EdgeInsets.zero,
        childrenPadding: const EdgeInsets.only(bottom: 8),
        expandedCrossAxisAlignment: CrossAxisAlignment.start,
        shape: const Border(),
        title: Text(
          context.tr('Olmazsa: bilgisayardan kur'),
          style: const TextStyle(color: _muted, fontSize: 14),
        ),
        children: computer,
      ),
    ];
  }

  List<Widget> _samsungPairing(BuildContext context) {
    final session = _output.samsung;
    final waiting = _startedSamsung && !session.hasReceiver;
    return [
      const SizedBox(height: 14),
      _samsungStep(
        1,
        context.tr('Uygulamamızı TV’de telefondan aç; kendisi bağlanır.'),
      ),
      SamsungTvFinder(address: _samsungAddress, enabled: !_busy),
      const SizedBox(height: 10),
      FilledButton.icon(
        onPressed: _busy ? null : _openSamsung,
        style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(48)),
        icon: const Icon(Icons.cast_connected_rounded),
        label: Text(
          context.tr(
            _openingSamsung
                ? "TV uygulaması açılıyor…"
                : 'TV’de aç ve bağlan',
          ),
        ),
      ),
      if (_openingSamsung) ...[
        const SizedBox(height: 8),
        const LinearProgressIndicator(color: _accent),
        if (_output.samsungAsksOnTv)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text(
              context.tr(
                'TV izin soruyor. Kumandayla “İzin ver”i seç; bir kez sorulur.',
              ),
              style: const TextStyle(color: _accent, height: 1.4),
            ),
          ),
      ],
      if (!_startedSamsung)
        TextButton(
          onPressed: _busy ? null : _startSamsung,
          child: Text(context.tr('Olmazsa: adres ve kodla bağla')),
        )
      else if (waiting && !_openingSamsung)
        _samsungCode(context),
      const SizedBox(height: 10),
      _samsungStep(
        2,
        context.tr(
          'TV’de konsolunun HDMI girişini seç ve örnek altyazıyı onayla.',
        ),
      ),
      if (_startedSamsung || session.hasReceiver)
        Text(
          context.tr(
            session.isConnected
                ? 'HDMI ve örnek altyazı TV’de onaylandı.'
                : session.hasReceiver
                ? 'TV bağlandı. TV’de HDMI girişini seçip oyun + örnek altyazı testini onayla.'
                : 'TV uygulamasının bağlanması bekleniyor…',
          ),
          style: const TextStyle(color: _accent),
        ),
      if (_output.samsungAppOutdated)
        Padding(
          padding: const EdgeInsets.only(top: 8),
          child: _samsungLabel(
            context.tr(
              'TV’deki uygulamamız eski. “Henüz kurulu değil”e basıp güncelle; TV telefonu kendisi bulur ve kod sormaz.',
            ),
          ),
        ),
      const SizedBox(height: 8),
      _samsungLabel(
        context.tr(
          'Oyun uygulamamızın içinde görünür; oynarken TV uygulaması açık kalsın. TV başka girişe geçerse buradan yeniden aç. Yazılar ev ağında şifresiz gider.',
        ),
      ),
    ];
  }

  Widget _samsungCode(BuildContext context) {
    final session = _output.samsung;
    final endpoints = session.endpoints;
    return Container(
      margin: const EdgeInsets.only(top: 10),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: _choice,
        borderRadius: BorderRadius.circular(14),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            context.tr(
              'Kendisi bağlanmazsa TV’de “Console Game Translator TV” uygulamasını aç, bu adresi ve kodu yaz:',
            ),
            style: const TextStyle(height: 1.4),
          ),
          const SizedBox(height: 10),
          _samsungLabel(context.tr('Telefonun adresi')),
          for (final endpoint in endpoints)
            SelectableText(
              endpoint,
              textDirection: TextDirection.ltr,
              style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700),
            ),
          if (endpoints.length > 1)
            _samsungLabel(context.tr('TV ile aynı ağdaki adresi kullan.')),
          const SizedBox(height: 10),
          _samsungLabel(context.tr('Eşleştirme kodu')),
          SelectableText(
            session.pairingCode ?? context.tr('Kod kullanıldı'),
            style: const TextStyle(
              color: _accent,
              fontSize: 28,
              fontWeight: FontWeight.w800,
            ),
          ),
          _samsungLabel(context.tr('Kod 10 dakika geçerli.')),
          TextButton(
            onPressed: _busy ? null : _startSamsung,
            child: Text(context.tr('Yeni eşleştirme kodu oluştur')),
          ),
        ],
      ),
    );
  }

  Widget _samsungLabel(String text) => Text(
    text,
    style: const TextStyle(color: _muted, fontSize: 12, height: 1.4),
  );

  Widget _samsungStep(int number, String text) => Padding(
    padding: const EdgeInsets.only(bottom: 10),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        CircleAvatar(
          radius: 11,
          backgroundColor: _accent.withValues(alpha: 0.18),
          child: Text(
            '$number',
            style: const TextStyle(
              color: _accent,
              fontSize: 12,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
        const SizedBox(width: 10),
        Expanded(child: Text(text, style: const TextStyle(height: 1.4))),
      ],
    ),
  );

  @override
  Widget build(BuildContext context) {
    final lgApp = _isLg && _lgApp;
    final lg = _isLg && !lgApp;
    final session = _output.samsung;
    final canAccept = lgApp
        ? _startedLgApp && _output.lgApp.isConnected
        : lg
        ? _tested && _lg.isConnected
        : session.isConnected && !_openingSamsung;
    return TvSetupFrame(
      title: _isLg ? 'LG webOS • Beta' : 'Samsung Tizen • Beta',
      content: [
        TvPlatformSelector(
          selected: widget.kind,
          onSelected: _busy ? null : widget.onKindSelected,
        ),
        const SizedBox(height: 12),
        if (_isLg && LgTvInstall.supported) ...[
          _lgChoice(context),
          const SizedBox(height: 12),
        ],
        if (_isLg || _samsungInstalled == null) ...[
          TvFeatureSummary(
            kind: lgApp
                ? TvOutputKind.lgApp
                : lg
                ? TvOutputKind.lg
                : widget.kind,
            dubbing: widget.offersDubbing,
          ),
          const SizedBox(height: 12),
        ],
        if (lgApp)
          ..._lgAppContent(context)
        else if (lg) ...[
          Text(
            context.tr('Önce TV bağlantısını kontrol edelim.'),
            style: const TextStyle(color: Color(0xFF8AB6FF)),
          ),
          const SizedBox(height: 12),
          Text(
            context.tr(
              'Telefon ve TV aynı yerel ağda olsun. TV ayarlarındaki ağ bölümünden yerel IPv4 adresini bul. Bağlanırken TV’de çıkan izin isteğini kumandayla onayla. TV’ye uygulama yüklemek gerekmez.',
            ),
          ),
          const SizedBox(height: 12),
          LgTvFinder(
            address: _ip,
            enabled: !_busy,
            onChosen: () => setState(() => _tested = false),
          ),
          const SizedBox(height: 12),
          TextField(
            textDirection: TextDirection.ltr,
            controller: _ip,
            enabled: !_busy,
            // Android keeps its decimal keyboard; iPhone gets one with a dot.
            keyboardType: defaultTargetPlatform == TargetPlatform.iOS
                ? LanTvAddress.ipv4Keyboard
                : const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(
              labelText: context.tr('LG TV’nin yerel IPv4 adresi'),
              hintText: '192.168.1.25',
              border: const OutlineInputBorder(),
            ),
            onChanged: (_) => setState(() => _tested = false),
          ),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            value: _encrypted,
            title: Text(context.tr('Şifreli bağlantı (3001)')),
            onChanged: _busy
                ? null
                : (value) => setState(() {
                    _encrypted = value;
                    _tested = false;
                  }),
          ),
          Text(
            context.tr(
              _encrypted
                  ? 'İlk bağlantıda TV sertifikası kaydedilir; sonraki bağlantılarda aynı sertifika aranır. Kimlik ilk kullanımda TV’deki izin onayına dayanır.'
                  : 'Eski TV modu (3000): altyazı ve eşleştirme bilgileri yerel ağda şifresiz taşınır. Yalnızca güvendiğin ev ağında kullan.',
            ),
          ),
          const SizedBox(height: 12),
          Text(
            context.tr(
              'LG bildirim modu: altyazılar TV bildirimi olarak görünür. Konum, yazı tipi ve süreyi TV belirler; çoklu alan metinleri birleştirilir. Durdurduğunda bekleyen metinler iptal edilir, görünen bildirim TV’nin süresi dolunca kapanır.',
            ),
          ),
          const SizedBox(height: 12),
          FilledButton(
            onPressed: _busy ? null : _testLg,
            child: Text(
              context.tr(
                _busy
                    ? 'TV’deki izin isteğini onayla…'
                    : 'Bağlan ve örnek yazı gönder',
              ),
            ),
          ),
          if (_tested)
            Text(
              context.tr(
                'PS5’in HDMI görüntüsü açıkken örnek bildirimi gördüysen aşağıdan onayla. Göremediysen bu modu kullanma.',
              ),
            ),
        ] else
          ..._samsungContent(context),
        const SizedBox(height: 12),
        if (lg) ...[
          Text(
            context.tr(
              'Sorun mu yaşıyorsun? TV modelini, sorunun kısa açıklamasını ve ekran görüntüsünü bize gönder; birlikte çözelim.',
            ),
          ),
          TextButton.icon(
            onPressed: () => AppLinks.openTvSetup(context, 'lg'),
            icon: const Icon(Icons.open_in_browser),
            label: Text(context.tr('TV kurulum rehberini aç')),
          ),
        ],
        TextButton.icon(
          onPressed: () => AppLinks.contactTvSupport(
            context,
            _isLg ? 'LG webOS' : 'Samsung Tizen',
          ),
          icon: const Icon(Icons.support_agent),
          label: Text(context.tr('TV bağlantısı için destek al')),
        ),
        if (_error != null)
          Padding(
            padding: const EdgeInsets.only(top: 12),
            child: Text(
              _errorCode == null
                  ? context.tr(_error!, _errorValues)
                  : '${context.tr(_error!)} [$_errorCode]',
              style: const TextStyle(color: Colors.orangeAccent),
            ),
          ),
      ],
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context, false),
          child: Text(context.tr('İptal')),
        ),
        if (lg ||
            (lgApp && _lgAppHost != null) ||
            (!_isLg && _samsungInstalled == true))
          FilledButton(
            onPressed: _busy || !canAccept ? null : _accept,
            child: Text(
              context.tr(
                lg ? 'TV’de örnek yazıyı gördüm' : 'Bağlantıyı kullan',
              ),
            ),
          ),
      ],
    );
  }
}
