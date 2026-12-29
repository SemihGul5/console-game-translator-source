import 'dart:async';

import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/lan_tv_address.dart';
import '../services/lg_tv_install.dart';

const _cyan = Color(0xFF8AB6FF);
const _muted = Color(0xFF9FABC6);
const _warning = Color(0xFFFFC46B);

/// Looks for the LG TV on the network and fills [address]: by itself when one
/// device answers, by a tap when there are more. Typing the address stays.
class LgTvFinder extends StatefulWidget {
  const LgTvFinder({
    super.key,
    required this.address,
    required this.enabled,
    this.onChosen,
  });

  final TextEditingController address;
  final bool enabled;

  /// The address was filled in from here.
  final VoidCallback? onChosen;

  @override
  State<LgTvFinder> createState() => _LgTvFinderState();
}

class _LgTvFinderState extends State<LgTvFinder> {
  // Null before the first search.
  List<String>? _found;
  bool _searching = false;
  double _progress = 0;

  @override
  void initState() {
    super.initState();
    widget.address.addListener(_changed);
    unawaited(_search());
  }

  @override
  void dispose() {
    widget.address.removeListener(_changed);
    super.dispose();
  }

  void _changed() {
    if (mounted) setState(() {});
  }

  String get _host => widget.address.text.trim();

  Future<void> _search() async {
    if (_searching) return;
    setState(() {
      _searching = true;
      _progress = 0;
    });
    final found = await LgTvInstall.findTvs(
      progress: (value) {
        // The bar needs no more than a few steps a second.
        if (mounted && value - _progress >= 0.02) {
          setState(() => _progress = value);
        }
      },
    );
    if (!mounted) return;
    setState(() {
      _searching = false;
      _found = found;
    });
    // Not over an address the user has typed or a saved one.
    if (found.length == 1 && !LanTvAddress.isPrivateIpv4(_host)) {
      _choose(found.single);
    }
  }

  void _choose(String host) {
    widget.address.text = host;
    widget.onChosen?.call();
  }

  @override
  Widget build(BuildContext context) {
    final found = _found;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        OutlinedButton.icon(
          onPressed: _searching || !widget.enabled ? null : _search,
          icon: const Icon(Icons.travel_explore_rounded),
          label: Text(
            context.tr(_searching ? "Ağ taranıyor…" : "TV’yi ağda bul"),
          ),
          style: OutlinedButton.styleFrom(
            foregroundColor: _cyan,
            minimumSize: const Size.fromHeight(44),
          ),
        ),
        if (_searching) ...[
          const SizedBox(height: 8),
          LinearProgressIndicator(value: _progress, color: _cyan),
        ] else if (found != null && found.isEmpty) ...[
          const SizedBox(height: 8),
          Text(
            context.tr(
              'TV bulunamadı. TV açık ve aynı Wi-Fi’da mı? Adresini aşağıya elle de yazabilirsin.',
            ),
            style: const TextStyle(color: _warning, fontSize: 12, height: 1.4),
          ),
        ] else if (found != null) ...[
          if (found.length > 1) ...[
            const SizedBox(height: 8),
            Text(
              context.tr(
                'TV olabilecek birden çok cihaz bulundu. TV’nin adresini seç; TV’de Ayarlar > Ağ bölümünde yazar.',
              ),
              style: const TextStyle(color: _muted, fontSize: 12, height: 1.4),
            ),
          ],
          for (final host in found)
            ListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              enabled: widget.enabled,
              onTap: () => _choose(host),
              leading: Icon(
                _host == host ? Icons.check_circle_rounded : Icons.tv_rounded,
                color: _host == host ? _cyan : _muted,
              ),
              title: Align(
                alignment: AlignmentDirectional.centerStart,
                child: Text(
                  host,
                  textDirection: TextDirection.ltr,
                  style: const TextStyle(fontSize: 14),
                ),
              ),
            ),
        ],
      ],
    );
  }
}
