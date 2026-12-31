import 'dart:async';

import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/lan_tv_address.dart';
import '../services/lg_tv_install.dart';
import '../services/usage_statistics.dart';
import '../widgets/lg_tv_finder.dart';
import '../widgets/problem_report.dart';

const _background = Color(0xFF0A0F1E);
const _panel = Color(0xFF151D33);
const _cyan = Color(0xFF8AB6FF);
const _muted = Color(0xFF9FABC6);
const _danger = Color(0xFFFF7A7A);

/// "LG TV’ye telefondan kur (Beta)": puts our TV app on an LG TV with LG's
/// Developer Mode, without a computer. Pops true when the app is on the TV.
class LgTvInstallScreen extends StatefulWidget {
  const LgTvInstallScreen({super.key, this.host});

  /// The TV chosen before, if any.
  final String? host;

  @override
  State<LgTvInstallScreen> createState() => _LgTvInstallScreenState();
}

class _LgTvInstallScreenState extends State<LgTvInstallScreen> {
  late final _address = TextEditingController(text: widget.host);
  final _passphrase = TextEditingController();
  Map<String, Object?> _status = const {'step': 'idle', 'running': false};
  Timer? _poll;

  bool get _running => _status['running'] == true;
  String get _step => _status['step']?.toString() ?? 'idle';
  String get _error => _status['error']?.toString() ?? '';

  @override
  void initState() {
    super.initState();
    unawaited(LanTvAddress.prefill(_address));
    unawaited(_open());
  }

  @override
  void dispose() {
    _poll?.cancel();
    _address.dispose();
    _passphrase.dispose();
    super.dispose();
  }

  /// An install started before this page was left may still be running.
  Future<void> _open() async {
    await _readStatus();
    if (!mounted) return;
    if (_running) {
      _startPolling();
    } else {
      setState(() => _status = const {'step': 'idle', 'running': false});
    }
  }

  Future<void> _readStatus() async {
    try {
      final status = await LgTvInstall.status();
      if (mounted) setState(() => _status = status);
    } on Exception {
      // Read again on the next tick or start.
    }
  }

  void _startPolling() {
    _poll ??= Timer.periodic(const Duration(milliseconds: 400), (_) async {
      await _readStatus();
      if (!mounted || _running) return;
      _poll?.cancel();
      _poll = null;
      UsageStatistics.instance.tvInstall(
        'lg',
        _step == 'failed' ? _error : _step,
      );
    });
  }

  void _fail(String error, [String detail = '']) => setState(
    () => _status = {
      'step': 'failed',
      'running': false,
      'error': error,
      'detail': detail,
    },
  );

  Future<void> _start({bool replace = false}) async {
    final host = _address.text.trim();
    if (!LanTvAddress.isPrivateIpv4(host)) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(context.tr("TV adresini kontrol et."))),
      );
      return;
    }
    FocusScope.of(context).unfocus();
    UsageStatistics.instance.tvInstall('lg', 'started');
    setState(() => _status = const {'step': 'connecting', 'running': true});
    try {
      final started = await LgTvInstall.start(
        host,
        passphrase: _passphrase.text.trim(),
        replace: replace,
      );
      if (!mounted) return;
      if (!started) return _fail('busy');
    } on Exception catch (error) {
      if (mounted) _fail('install_failed', '${error.runtimeType}');
      return;
    }
    _startPolling();
  }

  String _stepText(BuildContext context) => switch (_step) {
    'installing' => context.tr(
      'TV’ye kuruluyor… Bir dakika sürebilir, telefonun ekranı kapanmasın.',
    ),
    'uninstalling' => context.tr('TV’deki eski kopya kaldırılıyor…'),
    'launching' => context.tr("TV uygulaması açılıyor…"),
    'done' => context.tr(
      'TV uygulamamız ({0}) TV’de hazır. Şimdi telefonla bağlayalım.',
      [_status['version']],
    ),
    _ => context.tr("TV’ye bağlanılıyor…"),
  };

  @override
  Widget build(BuildContext context) {
    final detail = _status['detail']?.toString() ?? '';
    return Scaffold(
      backgroundColor: _background,
      appBar: AppBar(title: Text(context.tr('LG TV kurulumu'))),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 30),
        children: [
          Text(
            context.tr(
              'Bilgisayar gerekmez. webOS 4 (2018) ve sonrası LG TV’ler için.',
            ),
            style: const TextStyle(fontSize: 14, height: 1.4),
          ),
          const SizedBox(height: 12),
          _buildSteps(context),
          const SizedBox(height: 12),
          _card(LgTvFinder(address: _address, enabled: !_running)),
          const SizedBox(height: 12),
          TextField(
            key: const ValueKey('lg-tv-address'),
            controller: _address,
            enabled: !_running,
            textDirection: TextDirection.ltr,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(
              labelText: context.tr("TV adresi"),
              hintText: '192.168.1.40',
              border: const OutlineInputBorder(),
            ),
          ),
          const SizedBox(height: 12),
          TextField(
            key: const ValueKey('lg-tv-passphrase'),
            controller: _passphrase,
            enabled: !_running,
            textDirection: TextDirection.ltr,
            autocorrect: false,
            enableSuggestions: false,
            textCapitalization: TextCapitalization.characters,
            decoration: InputDecoration(
              labelText: context.tr('Passphrase'),
              helperText: context.tr('TV ekranında yazan 6 karakter'),
              border: const OutlineInputBorder(),
            ),
          ),
          const SizedBox(height: 14),
          if (_step != 'idle') ...[
            _card(
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(
                        _step == 'failed'
                            ? Icons.error_outline_rounded
                            : _step == 'done'
                            ? Icons.check_circle_rounded
                            : Icons.downloading_rounded,
                        color: _step == 'failed' ? _danger : _cyan,
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Text(
                          _step == 'failed'
                              ? context.tr(LgTvInstall.errorText(_error))
                              : _stepText(context),
                          style: const TextStyle(fontSize: 13, height: 1.4),
                        ),
                      ),
                    ],
                  ),
                  if (_running) ...[
                    const SizedBox(height: 10),
                    const LinearProgressIndicator(color: _cyan),
                  ],
                  if (_step == 'failed') ...[
                    if (detail.isNotEmpty) ...[
                      const SizedBox(height: 8),
                      Text(
                        context.tr('Ayrıntı: {0}', [detail]),
                        maxLines: 4,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(color: _muted, fontSize: 11),
                      ),
                    ],
                    if (_error == 'foreign_app')
                      OutlinedButton.icon(
                        onPressed: () => _start(replace: true),
                        icon: const Icon(Icons.delete_sweep_rounded, size: 18),
                        label: Text(context.tr('Eskisini kaldır ve kur')),
                      ),
                    if (ProblemReportButton.supported)
                      ProblemReportButton(
                        problem: 'LG TV kurulumu: $_error • $detail',
                      ),
                  ],
                ],
              ),
            ),
            const SizedBox(height: 14),
          ],
          if (_step == 'done')
            FilledButton.icon(
              onPressed: () => Navigator.of(context).pop(true),
              icon: const Icon(Icons.cast_connected_rounded),
              label: Text(context.tr('TV’yi bağla')),
            )
          else
            FilledButton.icon(
              onPressed: _running ? null : _start,
              style: FilledButton.styleFrom(
                backgroundColor: _cyan,
                foregroundColor: Colors.black,
                minimumSize: const Size.fromHeight(48),
              ),
              icon: const Icon(Icons.system_update_tv_rounded),
              label: Text(
                context.tr(_step == 'failed' ? "Tekrar dene" : "Kur"),
              ),
            ),
          const SizedBox(height: 10),
          Text(
            context.tr(
              'LG geliştirici modunu 1000 saatle sınırlar; süre dolarsa uygulama TV’den silinir. TV’ye her bağlandığında bu süreyi kendimiz uzatırız.',
            ),
            style: const TextStyle(color: _muted, fontSize: 12, height: 1.4),
          ),
        ],
      ),
    );
  }

  Widget _buildSteps(BuildContext context) => _card(
    Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          context.tr("TV’de bir kez yapılacaklar"),
          style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w700),
        ),
        const SizedBox(height: 10),
        for (final (index, text) in const [
          'webostv.developer.lge.com adresinde ücretsiz LG geliştirici hesabı aç.',
          'TV’de LG Content Store’dan “Developer Mode” uygulamasını kur. Aç, bu hesapla giriş yap ve Dev Mode Status’u aç. TV yeniden başlar.',
          'Developer Mode uygulamasını yeniden aç, Key Server’ı aç ve uygulamayı ekranda bırak.',
          'Sol altta yazan 6 karakterli Passphrase’i aşağıya yaz ve Kur’a bas.',
        ].indexed)
          Padding(
            padding: const EdgeInsets.only(bottom: 8),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                CircleAvatar(
                  radius: 11,
                  backgroundColor: _cyan.withValues(alpha: 0.18),
                  child: Text(
                    '${index + 1}',
                    style: const TextStyle(
                      color: _cyan,
                      fontSize: 12,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(
                    context.tr(text),
                    style: const TextStyle(fontSize: 13, height: 1.4),
                  ),
                ),
              ],
            ),
          ),
      ],
    ),
  );

  Widget _card(Widget child) => Container(
    padding: const EdgeInsets.all(14),
    decoration: BoxDecoration(
      color: _panel,
      borderRadius: BorderRadius.circular(15),
      border: Border.all(color: const Color(0xFF2A3654)),
    ),
    // The list tiles inside draw their touch effect on a Material.
    child: Material(type: MaterialType.transparency, child: child),
  );
}
