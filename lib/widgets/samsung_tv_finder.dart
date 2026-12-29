import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/lan_tv_address.dart';
import '../services/samsung_tv_install.dart';

const _cyan = Color(0xFF8AB6FF);
const _muted = Color(0xFF9FABC6);
const _warning = Color(0xFFFFC46B);

/// Looks for Samsung TVs on the network and fills [address]: by itself when
/// one answers, by a tap when there are more. A TV that is not found is typed.
class SamsungTvFinder extends StatefulWidget {
  const SamsungTvFinder({
    super.key,
    required this.address,
    required this.enabled,
  });

  final TextEditingController address;
  final bool enabled;

  @override
  State<SamsungTvFinder> createState() => _SamsungTvFinderState();
}

class _SamsungTvFinderState extends State<SamsungTvFinder> {
  // Null before the first search.
  List<SamsungTvInfo>? _found;
  bool _searching = false;
  bool _manual = false;
  double _progress = 0;

  @override
  void initState() {
    super.initState();
    widget.address.addListener(_changed);
    // The TV that is set up needs no search.
    if (_host.isEmpty) unawaited(_search());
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
    List<SamsungTvInfo> found;
    try {
      found = await SamsungTvInstall.findTvs(
        progress: (value) {
          if (mounted && value - _progress >= 0.02) {
            setState(() => _progress = value);
          }
        },
      );
    } on Exception {
      found = const [];
    }
    if (!mounted) return;
    setState(() {
      _searching = false;
      _found = found;
    });
    // Not over an address that is typed or saved.
    if (found.length == 1 && !LanTvAddress.isPrivateIpv4(_host)) {
      widget.address.text = found.single.host;
    }
  }

  @override
  Widget build(BuildContext context) {
    final found = _found;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (found == null && !_searching && _host.isNotEmpty)
          _tile('Samsung TV', _host),
        if (_searching) ...[
          Text(
            context.tr("Ağ taranıyor…"),
            style: const TextStyle(color: _muted, fontSize: 13),
          ),
          const SizedBox(height: 8),
          LinearProgressIndicator(value: _progress, color: _cyan),
        ] else if (found != null && found.isEmpty)
          Text(
            context.tr(
              'Samsung TV bulunamadı. TV açık ve aynı Wi-Fi’da mı? IP adresini aşağıya elle de yazabilirsin.',
            ),
            style: const TextStyle(color: _warning, fontSize: 12, height: 1.4),
          )
        else if (found != null)
          for (final tv in found)
            _tile(
              tv.name.isEmpty && tv.model.isEmpty
                  ? 'Samsung TV'
                  : [
                      tv.name,
                      tv.model,
                    ].where((text) => text.isNotEmpty).join(' • '),
              tv.host,
            ),
        if (_manual || (found != null && found.isEmpty)) ...[
          const SizedBox(height: 10),
          TextField(
            controller: widget.address,
            enabled: widget.enabled,
            textDirection: TextDirection.ltr,
            keyboardType: defaultTargetPlatform == TargetPlatform.iOS
                ? LanTvAddress.ipv4Keyboard
                : const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(
              labelText: context.tr("TV adresi"),
              hintText: '192.168.1.40',
              border: const OutlineInputBorder(),
            ),
          ),
        ],
        if (!_searching)
          Wrap(
            children: [
              TextButton.icon(
                onPressed: widget.enabled ? _search : null,
                icon: const Icon(Icons.travel_explore_rounded, size: 18),
                label: Text(context.tr("TV’yi ağda bul")),
              ),
              if (!_manual && !(found != null && found.isEmpty))
                TextButton(
                  onPressed: widget.enabled
                      ? () => setState(() => _manual = true)
                      : null,
                  child: Text(context.tr('TV’m listede yok')),
                ),
            ],
          ),
      ],
    );
  }

  Widget _tile(String name, String host) => ListTile(
    dense: true,
    contentPadding: EdgeInsets.zero,
    enabled: widget.enabled,
    onTap: () => widget.address.text = host,
    leading: Icon(
      _host == host ? Icons.check_circle_rounded : Icons.tv_rounded,
      color: _host == host ? _cyan : _muted,
    ),
    title: Text(name, style: const TextStyle(fontSize: 14)),
    subtitle: Align(
      alignment: AlignmentDirectional.centerStart,
      child: Text(
        host,
        textDirection: TextDirection.ltr,
        style: const TextStyle(color: _muted, fontSize: 12),
      ),
    ),
  );
}
