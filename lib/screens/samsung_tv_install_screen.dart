import 'dart:async';

import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/app_links.dart';
import '../services/lan_tv_address.dart';
import '../services/samsung_tv_install.dart';
import '../services/usage_statistics.dart';
import '../widgets/problem_report.dart';

const _background = Color(0xFF0A0F1E);
const _panel = Color(0xFF151D33);
const _cyan = Color(0xFF8AB6FF);
const _muted = Color(0xFF9FABC6);
const _warning = Color(0xFFFFC46B);
const _danger = Color(0xFFFF7A7A);

/// "Samsung TV’ye telefondan kur (Beta)": puts our TV app on a Samsung TV
/// without a computer. The TV needs developer mode with this phone's address;
/// the computer setup stays as the other way.
class SamsungTvInstallScreen extends StatefulWidget {
  const SamsungTvInstallScreen({super.key, this.host = ''});

  /// The TV that is already known, when there is one.
  final String host;

  @override
  State<SamsungTvInstallScreen> createState() => _SamsungTvInstallScreenState();
}

class _SamsungTvInstallScreenState extends State<SamsungTvInstallScreen> {
  late final _address = TextEditingController(text: widget.host);
  Map<String, Object?> _status = const {'step': 'idle', 'running': false};
  Timer? _poll;
  List<String> _phone = const [];
  // Null before the first search.
  List<SamsungTvInfo>? _found;
  bool _searching = false;
  double _searchProgress = 0;
  // The address field is for a TV that is not found.
  bool _manual = false;
  SamsungTvRefusal? _refusal;
  SamsungTvInfo? _refusedTv;

  bool get _running => _status['running'] == true;
  String get _step => _status['step']?.toString() ?? 'idle';
  String get _error => _status['error']?.toString() ?? '';
  String get _host => _address.text.trim();
  String? get _phoneAddress => SamsungTvInstall.phoneAddressFor(_host, _phone);

  /// The TV keeps an app under our name that this install may not overwrite.
  bool get _needsReplace =>
      _step == 'failed' && const {'old_copy', 'foreign_app'}.contains(_error);

  @override
  void initState() {
    super.initState();
    unawaited(_open());
  }

  @override
  void dispose() {
    _poll?.cancel();
    _address.dispose();
    super.dispose();
  }

  Future<void> _open() async {
    await _readPhoneAddress();
    // An install started earlier may still be running.
    await _readStatus();
    if (!mounted) return;
    if (_running) {
      _startPolling();
    } else {
      // The outcome of an earlier visit is not news any more.
      setState(() => _status = const {'step': 'idle', 'running': false});
      unawaited(_findTvs());
    }
  }

  Future<void> _readPhoneAddress() async {
    final phone = await SamsungTvInstall.localAddresses();
    if (mounted) setState(() => _phone = phone);
  }

  Future<void> _readStatus() async {
    try {
      final status = await SamsungTvInstall.status();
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
        'samsung',
        _step == 'failed' ? _error : _step,
      );
      if (_error == 'cancelled') {
        setState(() => _status = const {'step': 'idle', 'running': false});
      } else if (_error == 'unreachable') {
        await _explainRefusal();
      }
    });
  }

  /// Asks the TV itself what is missing: developer mode, address or restart.
  Future<void> _explainRefusal() async {
    final host = _host;
    await _readPhoneAddress();
    final tv = await SamsungTvInstall.info(host);
    if (!mounted) return;
    setState(() {
      _refusedTv = tv;
      _refusal = SamsungTvInstall.refusal(host, tv, _phone);
    });
  }

  Future<void> _findTvs() async {
    setState(() {
      _searching = true;
      _searchProgress = 0;
    });
    unawaited(_readPhoneAddress());
    List<SamsungTvInfo> found;
    try {
      found = await SamsungTvInstall.findTvs(
        progress: (value) {
          if (mounted) setState(() => _searchProgress = value);
        },
      );
    } on Exception {
      found = const [];
    }
    if (!mounted) return;
    setState(() {
      _searching = false;
      _found = found;
      if (found.length == 1 && _host.isEmpty) {
        _address.text = found.single.host;
      }
    });
  }

  Future<void> _start({bool replace = false}) async {
    final host = _host;
    if (!LanTvAddress.isPrivateIpv4(host) || _phone.contains(host)) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            _phone.contains(host)
                ? context.tr('Bu adres bu telefonun; TV’nin adresini yaz.')
                : context.tr("TV adresini kontrol et."),
          ),
        ),
      );
      return;
    }
    FocusScope.of(context).unfocus();
    UsageStatistics.instance.tvInstall('samsung', 'started');
    setState(() {
      _refusal = null;
      _refusedTv = null;
      _status = const {'step': 'connecting', 'running': true};
    });
    try {
      await SamsungTvInstall.start(host, replace: replace);
    } on Exception catch (error) {
      if (mounted) {
        setState(
          () => _status = {
            'step': 'failed',
            'running': false,
            'error': 'install_failed',
            'detail': '${error.runtimeType}',
          },
        );
      }
      return;
    }
    if (mounted) _startPolling();
  }

  String _stepText(BuildContext context) => switch (_step) {
    'connecting' => context.tr("TV’ye bağlanılıyor…"),
    'reading' => context.tr('TV okunuyor…'),
    'sign_in' => context.tr('Samsung girişi bekleniyor…'),
    'certificate' => context.tr('Samsung’dan TV’ne özel sertifika alınıyor…'),
    'signing' => context.tr('Uygulama imzalanıyor…'),
    'installing' => context.tr(
      'TV’ye kuruluyor… Bir dakika sürebilir, telefonun ekranı kapanmasın.',
    ),
    'uninstalling' => context.tr('TV’deki eski kopya kaldırılıyor…'),
    'launching' => context.tr("TV uygulaması açılıyor…"),
    'done' => context.tr(
      _status['installed'] == true
          ? 'Kuruldu: TV uygulamamız ({0}) TV’de açılıyor. Tamam’a bas; telefon ile TV kendileri bağlanır.'
          : 'TV uygulamamız ({0}) TV’de zaten güncel; açılıyor. Tamam’a bas; telefon ile TV kendileri bağlanır.',
      [_status['version']],
    ),
    _ => '',
  };

  String _errorText(BuildContext context) {
    final phone = _phoneAddress ?? '?';
    return switch (_error) {
      'unreachable' => switch (_refusal) {
        SamsungTvRefusal.otherNetwork => context.tr(
          'TV ({0}) ile bu telefon ({1}) farklı ağlarda. İkisini aynı Wi-Fi’a bağla (misafir ağı değil), sonra adımları yeniden yap.',
          [_host, phone],
        ),
        SamsungTvRefusal.developerModeOff => context.tr(
          'TV’de geliştirici modu kapalı. Yukarıdaki adımlarla aç, Host PC IP’ye {0} yaz ve TV’yi tam yeniden başlat.',
          [phone],
        ),
        SamsungTvRefusal.otherHostIp => context.tr(
          'TV’deki Host PC IP {0}, bu telefonun adresi ise {1}. Host PC IP’yi {1} yap ve TV’yi tam yeniden başlat.',
          [_refusedTv?.developerIp, phone],
        ),
        SamsungTvRefusal.notRestarted => context.tr(
          'TV’deki ayar doğru ama TV henüz tam yeniden başlamadı. Güç tuşunu Samsung logosu görünene kadar (yaklaşık 5 saniye) basılı tut ya da TV’nin fişini 30 saniye çek, sonra tekrar dene.',
        ),
        _ => context.tr(
          'TV bu telefonu kabul etmedi. Host PC IP’nin {0} olduğunu kontrol et ve TV’yi tam yeniden başlat (3. adım).',
          [phone],
        ),
      },
      'too_old' => context.tr(
        'Bu Samsung TV, uygulamamız için çok eski (2016 ve sonraki modeller destekleniyor).',
      ),
      'login_failed' => context.tr(
        'Samsung girişi tamamlanmadı. Tekrar dene ve açılan sayfada girişi bitir.',
      ),
      'certificate_failed' => context.tr(
        'Samsung sertifikayı vermedi. İnternetini kontrol et, birkaç dakika sonra tekrar dene.',
      ),
      'not_enough_space' => context.tr("TV’de yeterli boş yer yok."),
      'certificate_mismatch' => context.tr(
        'TV’deki eski kopya kaldırılamadı. TV’de Uygulamalar’dan “Console Game Translator TV”yi sil ve tekrar dene.',
      ),
      'certificate_rejected' => context.tr(
        'TV sertifikayı kabul etmedi. TV’nin internete bağlı, tarih ve saatinin doğru olduğundan emin ol ve tekrar dene; Samsung hesabınla bir kez daha giriş yaparsın.',
      ),
      'tv_clock_wrong' => context.tr(
        'TV’nin saati geride olduğu için sertifika henüz geçerli değil. TV’nin tarih ve saatini düzelt ya da birkaç dakika bekleyip tekrar dene.',
      ),
      'package_blocked' => context.tr(
        'TV, uygulamamızın eski bir kaydı yüzünden yenisini kabul etmiyor. TV’de Uygulamalar’da “Console Game Translator TV” varsa sil. Yoksa bilgisayardan kurulumu dene ya da bize “Sorun bildir” ile yaz.',
      ),
      'connection_lost' => context.tr("TV ile bağlantı koptu. Tekrar dene."),
      'old_copy' => context.tr(
        'TV yeni uygulamayı kabul etmedi. TV’de uygulamamızın bilgisayardan kurulmuş bir kopyası varsa sebebi budur. Eski kopya kaldırılıp yenisi kurulabilir; bunu yaparsan TV’yi yeniden eşleştirirsin.',
      ),
      'foreign_app' => context.tr(
        'TV’de uygulamamızın kimliğini kullanan başka bir uygulama var. Kaldırılıp bizimki kurulabilir.',
      ),
      _ => context.tr(
        'TV uygulaması kurulamadı. Tekrar dene; yine olmazsa “Sorun bildir” ile bize gönder.',
      ),
    };
  }

  @override
  Widget build(BuildContext context) {
    final detail = _status['detail']?.toString() ?? '';
    return Scaffold(
      backgroundColor: _background,
      appBar: AppBar(title: Text(context.tr('Samsung TV kurulumu'))),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 30),
        children: [
          Text(
            context.tr(
              'Bilgisayar gerekmez. 2016 ve sonrası Samsung TV’ler için.',
            ),
            style: const TextStyle(fontSize: 14, height: 1.4),
          ),
          const SizedBox(height: 12),
          _buildSteps(context),
          const SizedBox(height: 12),
          _buildFinder(context),
          const SizedBox(height: 12),
          if (_manual || (_found?.isEmpty ?? false))
            TextField(
              controller: _address,
              enabled: !_running,
              textDirection: TextDirection.ltr,
              keyboardType: const TextInputType.numberWithOptions(
                decimal: true,
              ),
              onChanged: (_) => setState(() {}),
              decoration: InputDecoration(
                labelText: context.tr("TV adresi"),
                hintText: '192.168.1.40',
                helperText: context.tr(
                  'TV bulunamazsa TV’de Ayarlar → Genel → Ağ → Ağ Durumu’nda yazan IP adresini gir.',
                ),
                helperMaxLines: 3,
                border: const OutlineInputBorder(),
              ),
            )
          else
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(
                onPressed: _running
                    ? null
                    : () => setState(() => _manual = true),
                child: Text(context.tr('TV’m listede yok')),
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
                              ? _errorText(context)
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
                    if (_needsReplace)
                      OutlinedButton.icon(
                        onPressed: () => _start(replace: true),
                        icon: const Icon(Icons.delete_sweep_rounded, size: 18),
                        label: Text(context.tr('Eskisini kaldır ve kur')),
                      ),
                    if (ProblemReportButton.supported)
                      ProblemReportButton(
                        problem: 'Samsung TV kurulumu: $_error • $detail',
                      ),
                  ],
                ],
              ),
            ),
            const SizedBox(height: 14),
          ],
          if (_running)
            OutlinedButton.icon(
              onPressed: SamsungTvInstall.cancel,
              icon: const Icon(Icons.close_rounded),
              label: Text(context.tr("İptal")),
            )
          else if (_step == 'done')
            FilledButton.icon(
              onPressed: () => Navigator.of(context).pop(_host),
              icon: const Icon(Icons.check_rounded),
              label: Text(context.tr("Tamam")),
            )
          else
            FilledButton.icon(
              onPressed: _start,
              style: FilledButton.styleFrom(
                backgroundColor: _cyan,
                foregroundColor: Colors.black,
                minimumSize: const Size.fromHeight(48),
              ),
              icon: const Icon(Icons.system_update_tv_rounded),
              label: Text(
                _step == 'failed'
                    ? context.tr("Tekrar dene")
                    : context.tr("Kur"),
              ),
            ),
          const SizedBox(height: 8),
          Text(
            context.tr(
              'İlk kurulumda Samsung’un kendi sayfasında bir kez giriş yaparsın (ücretsiz hesap). Şifren bize gelmez.',
            ),
            textAlign: TextAlign.center,
            style: const TextStyle(color: _muted, fontSize: 12, height: 1.4),
          ),
          const SizedBox(height: 10),
          TextButton.icon(
            onPressed: () => AppLinks.openTvSetup(context, 'samsung'),
            icon: const Icon(Icons.computer_rounded, size: 18),
            label: Text(context.tr('Olmazsa: bilgisayardan kur')),
          ),
        ],
      ),
    );
  }

  Widget _buildSteps(BuildContext context) {
    final phone = _phoneAddress;
    return _card(
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            context.tr("TV’de bir kez yapılacaklar"),
            style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 10),
          _stepRow(
            1,
            context.tr(
              'TV’de Uygulamalar (Apps) ekranını aç, kumandada 1 2 3 4 5 tuşlarına bas.',
            ),
          ),
          _stepRow(
            2,
            context.tr(
              'Developer Mode’u On yap, Host PC IP’ye şunu yaz ve OK’e bas:',
            ),
            below: phone == null
                ? Text(
                    context.tr(
                      'Telefonun adresi bulunamadı; Wi-Fi’a bağlı mı?',
                    ),
                    style: const TextStyle(color: _warning, fontSize: 13),
                  )
                : SelectableText(
                    phone,
                    textDirection: TextDirection.ltr,
                    style: const TextStyle(
                      color: _cyan,
                      fontSize: 24,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
          ),
          _stepRow(
            3,
            context.tr(
              'Kumandada güç tuşunu Samsung logosu çıkana kadar basılı tut (yaklaşık 5 saniye).',
            ),
          ),
          ExpansionTile(
            tilePadding: EdgeInsets.zero,
            childrenPadding: const EdgeInsets.only(bottom: 8),
            expandedCrossAxisAlignment: CrossAxisAlignment.start,
            shape: const Border(),
            dense: true,
            title: Text(
              context.tr('Takıldın mı?'),
              style: const TextStyle(color: _muted, fontSize: 13),
            ),
            children: [
              for (final hint in const [
                'TV ile telefon aynı Wi-Fi ağında olsun.',
                'Kumandada rakam yoksa ekran klavyesiyle 12345 yaz. Bazı yeni modellerde pencere Uygulamalar → Uygulama Ayarları’nda açılır.',
                'Samsung logosu çıkmazsa TV’nin fişini 30 saniye çek.',
              ])
                Padding(
                  padding: const EdgeInsets.only(bottom: 6),
                  child: Text(
                    '• ${context.tr(hint)}',
                    style: const TextStyle(fontSize: 13, height: 1.4),
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildFinder(BuildContext context) {
    final found = _found;
    return _card(
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          OutlinedButton.icon(
            onPressed: _searching || _running ? null : _findTvs,
            icon: _searching
                ? const SizedBox(
                    width: 16,
                    height: 16,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.travel_explore_rounded),
            label: Text(
              _searching
                  ? context.tr("Ağ taranıyor…")
                  : context.tr("TV’yi ağda bul"),
            ),
            style: OutlinedButton.styleFrom(
              foregroundColor: _cyan,
              side: BorderSide(color: _cyan.withValues(alpha: 0.6)),
              minimumSize: const Size.fromHeight(44),
            ),
          ),
          if (_searching) ...[
            const SizedBox(height: 10),
            LinearProgressIndicator(value: _searchProgress, color: _cyan),
          ] else if (found != null && found.isEmpty) ...[
            const SizedBox(height: 10),
            Text(
              context.tr(
                'Samsung TV bulunamadı. TV açık ve aynı Wi-Fi’da mı? IP adresini aşağıya elle de yazabilirsin.',
              ),
              style: const TextStyle(
                color: _warning,
                fontSize: 12,
                height: 1.4,
              ),
            ),
          ] else if (found != null)
            for (final tv in found) _tvTile(context, tv),
        ],
      ),
    );
  }

  Widget _tvTile(BuildContext context, SamsungTvInfo tv) {
    final selected = _host == tv.host;
    final ready =
        tv.developerMode == true &&
        (tv.developerIp.isEmpty || _phone.contains(tv.developerIp));
    return ListTile(
      contentPadding: EdgeInsets.zero,
      enabled: !_running,
      onTap: () => setState(() => _address.text = tv.host),
      leading: Icon(
        selected ? Icons.check_circle_rounded : Icons.tv_rounded,
        color: selected ? _cyan : _muted,
      ),
      title: Text(
        tv.name.isEmpty && tv.model.isEmpty
            ? 'Samsung TV'
            : [tv.name, tv.model].where((text) => text.isNotEmpty).join(' • '),
        style: const TextStyle(fontSize: 14),
      ),
      subtitle: Text(
        '${tv.host}${switch (tv.developerMode) {
          null => '',
          false => ' • ${context.tr('Geliştirici modu kapalı')}',
          true => ' • ${ready ? context.tr('Geliştirici modu açık') : context.tr('Host PC IP başka bir cihazın: {0}', [tv.developerIp])}',
        }}',
        style: TextStyle(
          color: tv.developerMode == null || ready ? _muted : _warning,
          fontSize: 12,
        ),
      ),
    );
  }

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

  Widget _stepRow(int number, String text, {Widget? below}) => Padding(
    padding: const EdgeInsets.only(bottom: 8),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        CircleAvatar(
          radius: 11,
          backgroundColor: _cyan.withValues(alpha: 0.18),
          child: Text(
            '$number',
            style: const TextStyle(
              color: _cyan,
              fontSize: 12,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(text, style: const TextStyle(fontSize: 13, height: 1.4)),
              ?below,
            ],
          ),
        ),
      ],
    ),
  );
}
