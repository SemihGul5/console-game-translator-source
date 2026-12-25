import 'dart:async';

import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/app_links.dart';
import '../services/lan_tv_address.dart';
import '../services/tv_app_update.dart';
import '../services/tv_output_service.dart';

const _background = Color(0xFF090D18);
const _panel = Color(0xFF131A2B);
const _cyan = Color(0xFF4DE2D0);
const _muted = Color(0xFF929DB4);
const _warning = Color(0xFFFFC46B);
const _danger = Color(0xFFFF7A7A);

/// "TV uygulamasını güncelle": explains the one-time developer setting on the
/// TV, then installs the website's newest TV app over the old one through the
/// TV's network debugging port. With [install] ("Uzaktan kur", first pairing)
/// the TV has no app yet: the user also finds the TV's IP address.
class TvAppUpdateScreen extends StatefulWidget {
  const TvAppUpdateScreen({super.key, this.install = false});

  final bool install;

  @override
  State<TvAppUpdateScreen> createState() => _TvAppUpdateScreenState();
}

class _TvAppUpdateScreenState extends State<TvAppUpdateScreen> {
  late final TextEditingController _address = TextEditingController(
    text: TvOutputService.instance.androidTvHost ?? '',
  );
  Map<String, Object?> _status = const {'step': 'idle', 'running': false};
  Timer? _poll;
  // "TV’yi ağda bul": null before the first search.
  List<String>? _found;
  bool _searching = false;
  double _searchProgress = 0;

  bool get _running => _status['running'] == true;
  String get _step => _status['step']?.toString() ?? 'idle';

  @override
  void initState() {
    super.initState();
    unawaited(LanTvAddress.prefill(_address));
    unawaited(TvAppUpdates.instance.refresh());
    // An update started earlier may still be running.
    unawaited(_readStatus());
  }

  @override
  void dispose() {
    _poll?.cancel();
    _address.dispose();
    super.dispose();
  }

  Future<void> _readStatus() async {
    try {
      final status = await TvAppUpdates.instance.installStatus();
      if (!mounted) return;
      setState(() => _status = status);
      if (status['running'] == true) _startPolling();
    } on Exception {
      // The status is read again on the next tick or start.
    }
  }

  void _startPolling() {
    _poll ??= Timer.periodic(const Duration(milliseconds: 400), (_) async {
      await _readStatus();
      if (!_running) {
        _poll?.cancel();
        _poll = null;
        if (_step == 'done') unawaited(TvAppUpdates.instance.refresh(force: true));
      }
    });
  }

  Future<void> _findTvs() async {
    FocusScope.of(context).unfocus();
    setState(() {
      _searching = true;
      _searchProgress = 0;
    });
    final found = await TvAppUpdates.findDebuggableTvs(
      progress: (value) {
        if (mounted) setState(() => _searchProgress = value);
      },
    );
    if (!mounted) return;
    setState(() {
      _searching = false;
      _found = found;
      if (found.length == 1) _address.text = found.single;
    });
  }

  Future<void> _start() async {
    final text = _address.text.trim();
    final match = RegExp(r'^([A-Za-z0-9.\-]+)(?::(\d{1,5}))?$').firstMatch(text);
    // The filled-in start alone ("192.168.1.") is not an address yet.
    if (match == null || match.group(1)!.endsWith('.')) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(context.tr("TV adresini kontrol et."))),
      );
      return;
    }
    final port = int.tryParse(match.group(2) ?? '') ?? 5555;
    FocusScope.of(context).unfocus();
    setState(() => _status = const {'step': 'connecting', 'running': true});
    try {
      if (TvAppUpdates.instance.latest == null) {
        await TvAppUpdates.instance.refresh(force: true);
      }
      final started = await TvAppUpdates.instance.startInstall(
        match.group(1)!,
        port: port,
      );
      if (!started && TvAppUpdates.instance.latest == null && mounted) {
        setState(
          () => _status = const {
            'step': 'failed',
            'error': 'download_failed',
            'running': false,
          },
        );
        return;
      }
    } on Exception {
      if (mounted) {
        setState(
          () => _status = const {
            'step': 'failed',
            'error': 'connection_lost',
            'running': false,
          },
        );
      }
      return;
    }
    _startPolling();
  }

  String _stepText(BuildContext context) => switch (_step) {
    'connecting' => context.tr("TV’ye bağlanılıyor…"),
    'approval' => context.tr(
      "TV’de izin bekleniyor: “USB hata ayıklamaya izin verilsin mi?” penceresinde “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.",
    ),
    'downloading' => context.tr("Yeni TV uygulaması indiriliyor…"),
    'uploading' => context.tr("TV’ye gönderiliyor…"),
    'installing' => context.tr("TV’ye kuruluyor…"),
    'starting' => context.tr("TV uygulaması açılıyor…"),
    'done' => widget.install
        ? context.tr(
            "TV uygulaması kuruldu ve TV’de açıldı. Şimdi TV’deki eşleştirme kodunu gir.",
          )
        : context.tr(
            "TV uygulaması güncellendi. Telefon birkaç saniye içinde TV’ye yeniden bağlanır.",
          ),
    _ => '',
  };

  String _errorText(BuildContext context) {
    final detail = _status['detail']?.toString() ?? '';
    return switch (_status['error']?.toString()) {
      'unreachable' => context.tr(
        "TV’ye ulaşılamadı. TV’de Geliştirici seçenekleri → USB hata ayıklama açık mı, TV adresi doğru mu ve telefonla TV aynı ağda mı kontrol et.",
      ),
      'rejected' => context.tr(
        "TV izin vermedi. Tekrar dene ve TV’de çıkan pencerede İzin ver’e bas.",
      ),
      'approval_timeout' => context.tr(
        "TV’deki izin penceresine yanıt verilmedi. Tekrar dene; pencere çıkınca İzin ver’e bas.",
      ),
      'tls_required' => context.tr(
        "Bu TV yalnız kablosuz hata ayıklama eşleştirmesiyle bağlanıyor; bu yöntem henüz desteklenmiyor. TV uygulamasını siteden indirip kurabilirsin.",
      ),
      'download_failed' => context.tr(
        "Yeni TV uygulaması indirilemedi. İnternet bağlantını kontrol edip tekrar dene.",
      ),
      'checksum' => context.tr("İndirilen dosya doğrulanamadı. Tekrar dene."),
      'upload_failed' => context.tr(
        "Dosya TV’ye gönderilemedi. TV’de yeterli boş yer olduğundan emin olup tekrar dene.",
      ),
      'install_failed' when detail.contains('UPDATE_INCOMPATIBLE') => context.tr(
        "TV’deki uygulama başka bir imzayla kurulmuş (eski bir site sürümü olabilir). TV’den Oyun Çevirmeni TV’yi bir kez kaldırıp tekrar dene.",
      ),
      'install_failed' when detail.contains('VERSION_DOWNGRADE') => context.tr(
        "TV’de bu sürümden daha yeni bir TV uygulaması kurulu.",
      ),
      'install_failed' when detail.contains('INSUFFICIENT_STORAGE') =>
        context.tr("TV’de yeterli boş yer yok."),
      'install_failed' => context.tr("TV uygulaması kurulamadı ({0}).", [
        detail,
      ]),
      'abi_unsupported' => context.tr(
        "Bu TV’nin işlemcisine uygun TV uygulaması yok ({0}).",
        [detail],
      ),
      'cancelled' => context.tr("Güncelleme iptal edildi."),
      _ => context.tr("TV ile bağlantı koptu. Tekrar dene."),
    };
  }

  @override
  Widget build(BuildContext context) {
    final updates = TvAppUpdates.instance;
    final latest = updates.latest;
    final progress = _status['progress'];
    final install = widget.install;
    final actionLabel = install ? context.tr("Kur") : context.tr("Güncelle");
    final steps = [
      if (install)
        context.tr("TV ile telefon aynı Wi-Fi ağında olsun."),
      context.tr(
        "TV’de Ayarlar → Sistem → Hakkında’ya gir (bazı TV’lerde Ayarlar → Cihaz Tercihleri → Hakkında).",
      ),
      context.tr(
        "“Android TV OS derlemesi” (ya da “Derleme”) satırına art arda 7 kez bas. “Artık geliştiricisiniz” yazısı çıkar.",
      ),
      context.tr(
        "Geri dön, Sistem (ya da Cihaz Tercihleri) → Geliştirici seçenekleri’ni aç ve “USB hata ayıklama”yı aç. Listede “Ağ üzerinden hata ayıklama” varsa onu da aç.",
      ),
      install
          ? context.tr(
              "Aşağıda TV’yi ağda bul’a bas ve TV’ni seç (bulunamazsa IP adresini elle yaz), sonra Kur’a bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.",
            )
          : context.tr(
              "Aşağıdaki Güncelle’ye bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.",
            ),
    ];
    return Scaffold(
      backgroundColor: _background,
      appBar: AppBar(
        title: Text(
          install
              ? context.tr("TV uygulamasını uzaktan kur")
              : context.tr("TV uygulamasını güncelle"),
        ),
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 30),
        children: [
          if (latest != null && !install)
            Text(
              updates.tvVersionName == null
                  ? context.tr(
                      "Yeni sürüm: {0}. TV’deki sürüm 1.0.7 veya daha eski.",
                      [latest.version],
                    )
                  : context.tr("Yeni sürüm: {0}. TV’deki sürüm: {1}.", [
                      latest.version,
                      updates.tvVersionName!,
                    ]),
              style: const TextStyle(fontSize: 14, height: 1.4),
            ),
          const SizedBox(height: 12),
          _card(
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  context.tr("TV’de bir kez yapılacaklar"),
                  style: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(height: 10),
                for (final (index, step) in steps.indexed)
                  _stepRow(index + 1, step),
                const SizedBox(height: 4),
                Text(
                  install
                      ? context.tr(
                          "Kurulumdan sonra TV uygulaması açılır ve eşleştirme kodunu gösterir. USB hata ayıklamayı açık bırakırsan güncellemeler de telefondan tek dokunuşla olur.",
                        )
                      : context.tr(
                          "Ayarların, eşleştirmen ve dil seçimin korunur. USB hata ayıklamayı açık bırakırsan sonraki güncellemeler tek dokunuşla olur.",
                        ),
                  style: const TextStyle(
                    color: _muted,
                    fontSize: 12,
                    height: 1.4,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
          if (install) ...[
            _buildFinder(context),
            const SizedBox(height: 12),
          ],
          TextField(
            controller: _address,
            enabled: !_running,
            keyboardType: TextInputType.url,
            decoration: InputDecoration(
              labelText: context.tr("TV adresi"),
              hintText: install ? '192.168.1.40' : null,
              helperText: install
                  ? context.tr(
                      "TV bulunamazsa TV’de Ayarlar → Ağ ve İnternet → bağlı olduğun Wi-Fi ağında yazan IP adresini gir.",
                    )
                  : context.tr(
                      "Eşleşmiş TV’nin adresi otomatik yazılır. Gerekirse TV’de Ayarlar → Ağ’daki IP adresini gir.",
                    ),
              helperMaxLines: 3,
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
                            : _step == 'approval'
                            ? Icons.tv_rounded
                            : Icons.downloading_rounded,
                        color: _step == 'failed'
                            ? _danger
                            : _step == 'approval'
                            ? _warning
                            : _cyan,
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
                    LinearProgressIndicator(
                      value: progress is num ? progress.toDouble() : null,
                      color: _cyan,
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(height: 14),
          ],
          if (_running)
            OutlinedButton.icon(
              onPressed: () => TvAppUpdates.instance.cancelInstall(),
              icon: const Icon(Icons.close_rounded),
              label: Text(context.tr("İptal")),
            )
          else if (_step == 'done')
            FilledButton.icon(
              onPressed: () => Navigator.of(context).maybePop(),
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
                _step == 'failed' ? context.tr("Tekrar dene") : actionLabel,
              ),
            ),
          const SizedBox(height: 10),
          TextButton.icon(
            onPressed: () => AppLinks.openTvSetup(context, 'android'),
            icon: const Icon(Icons.download_rounded, size: 18),
            label: Text(context.tr("Olmazsa: siteden indirip kendin kur")),
          ),
        ],
      ),
    );
  }

  /// "TV’yi ağda bul": the devices with network debugging on; tap to choose.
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
                "TV bulunamadı. USB hata ayıklamanın açık olduğundan emin olup tekrar dene ya da TV’nin IP adresini aşağıya elle yaz.",
              ),
              style: const TextStyle(color: _warning, fontSize: 12, height: 1.4),
            ),
          ] else if (found != null) ...[
            const SizedBox(height: 10),
            Text(
              context.tr("Bulunan cihazlar, seçmek için dokun:"),
              style: const TextStyle(color: _muted, fontSize: 12),
            ),
            const SizedBox(height: 6),
            Wrap(
              spacing: 8,
              runSpacing: 6,
              children: [
                for (final host in found)
                  ChoiceChip(
                    avatar: const Icon(Icons.tv_rounded, size: 16),
                    label: Text(host),
                    selected: _address.text.trim() == host,
                    onSelected: _running
                        ? null
                        : (_) => setState(() => _address.text = host),
                  ),
              ],
            ),
          ],
        ],
      ),
    );
  }

  Widget _card(Widget child) => Container(
    padding: const EdgeInsets.all(14),
    decoration: BoxDecoration(
      color: _panel,
      borderRadius: BorderRadius.circular(15),
      border: Border.all(color: const Color(0xFF293249)),
    ),
    child: child,
  );

  Widget _stepRow(int number, String text) => Padding(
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
          child: Text(text, style: const TextStyle(fontSize: 13, height: 1.4)),
        ),
      ],
    ),
  );
}
