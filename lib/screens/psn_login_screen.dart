import 'dart:async';

import 'package:flutter/foundation.dart'
    show TargetPlatform, defaultTargetPlatform;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';

import '../l10n/app_localizations.dart';
import '../services/psn_sign_in.dart';
import '../widgets/setup_guide_parts.dart';

/// Sony's sign-in in the phone's browser, for phones whose page in the app does
/// not open and for "Google ile giriş". The browser cannot come back to the app
/// by itself, so its last address is copied here. Pops true when linked.
class PsnLoginScreen extends StatefulWidget {
  const PsnLoginScreen({super.key, this.forGoogle = false});

  /// The user chose Google on Sony's page.
  final bool forGoogle;

  @override
  State<PsnLoginScreen> createState() => _PsnLoginScreenState();
}

class _PsnLoginScreenState extends State<PsnLoginScreen> {
  final _address = TextEditingController();
  late final _signIn = PsnSignIn(
    AppLocalizations.of(context).locale.languageCode,
  );
  late final AppLifecycleListener _lifecycle;
  bool _busy = false;
  bool _opened = false;
  String? _message;

  @override
  void initState() {
    super.initState();
    _lifecycle = AppLifecycleListener(onResume: _backFromBrowser);
  }

  @override
  void dispose() {
    _lifecycle.dispose();
    _address.dispose();
    super.dispose();
  }

  Future<void> _openBrowser() async {
    setState(() => _message = null);
    var opened = false;
    try {
      opened = await launchUrl(
        _signIn.newPage(),
        mode: LaunchMode.externalApplication,
      );
    } catch (_) {
      // Told below.
    }
    if (!mounted) return;
    setState(() {
      _opened = opened;
      if (!opened) _message = "Tarayıcı açılamadı. Lütfen tekrar dene.";
    });
  }

  Future<String> _clipboard() async {
    try {
      final data = await Clipboard.getData(Clipboard.kTextPlain);
      return data?.text?.trim() ?? '';
    } on PlatformException {
      return '';
    }
  }

  /// The copied address is taken by itself when the user comes back. iPhone
  /// asks before every such read, so there it is only the button.
  Future<void> _backFromBrowser() async {
    if (!_opened || _busy || defaultTargetPlatform == TargetPlatform.iOS) {
      return;
    }
    final text = await _clipboard();
    if (mounted && !_busy && _signIn.isAnswer(text)) await _finish(text);
  }

  Future<void> _paste() async {
    final text = await _clipboard();
    if (!mounted) return;
    if (text.isEmpty) {
      setState(() => _message = "Panoda yapıştırılacak bir bağlantı yok.");
      return;
    }
    await _finish(text);
  }

  Future<void> _finish(String address) async {
    // The address holds the code: it does not stay in the field.
    _address.clear();
    if (!_signIn.isAnswer(address)) {
      setState(
        () => _message =
            'Bu, girişten sonraki sayfanın adresi değil. Beyaz sayfa açıkken adres çubuğundaki bağlantının tamamını kopyala.',
      );
      return;
    }
    setState(() {
      _busy = true;
      _message = null;
    });
    try {
      await _signIn.finish(address);
      if (mounted) Navigator.of(context).pop(true);
    } on PlatformException catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _opened = false;
        _message =
            '${context.trMessage(error.message ?? "PSN doğrulaması başarısız.")} (${error.code})';
      });
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: SetupColors.background,
    appBar: AppBar(
      backgroundColor: SetupColors.background,
      title: Text(context.tr('Tarayıcıda giriş yap')),
    ),
    body: SafeArea(
      child: ListView(
        padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
        children: [
          if (widget.forGoogle) ...[
            SetupHint(
              Icons.info_outline_rounded,
              context.tr('Google ile giriş yalnız tarayıcıda çalışır.'),
            ),
            const SizedBox(height: 16),
          ],
          SetupWarning(
            context.tr(
              'Ana hesabını bağlama. Bağlarsan oyun sırasında bağlantı kopar.',
            ),
          ),
          const SizedBox(height: 18),
          SetupNumbered([
            context.tr('Sony’nin sayfasını aç ve ikinci hesabınla giriş yap.'),
            context.tr(
              'Giriş bitince beyaz bir sayfa açılır. Adres çubuğundaki bağlantının tamamını kopyala.',
            ),
            context.tr('Uygulamaya dön ve bağlantıyı yapıştır.'),
          ]),
          SetupPrimaryButton(
            label: context.tr('Sony sayfasını aç'),
            onPressed: _busy ? null : _openBrowser,
          ),
          const SizedBox(height: 20),
          TextField(
            controller: _address,
            enabled: !_busy,
            textDirection: TextDirection.ltr,
            keyboardType: TextInputType.url,
            autocorrect: false,
            onSubmitted: _finish,
            decoration: InputDecoration(
              labelText: context.tr('Kopyaladığın bağlantı'),
              hintText: 'https://.../redirect?code=...',
              border: OutlineInputBorder(
                borderRadius: BorderRadius.circular(14),
              ),
            ),
          ),
          const SizedBox(height: 12),
          SetupPrimaryButton(
            key: const ValueKey('psn-paste'),
            label: _busy
                ? context.tr('Hesap doğrulanıyor…')
                : context.tr('Yapıştır ve devam et'),
            busy: _busy,
            onPressed: _busy
                ? null
                : () => _address.text.trim().isEmpty
                      ? _paste()
                      : _finish(_address.text),
          ),
          if (_message != null) SetupError(context.trMessage(_message!)),
        ],
      ),
    ),
  );
}
