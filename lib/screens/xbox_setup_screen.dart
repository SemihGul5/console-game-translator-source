import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';

import '../l10n/app_localizations.dart';
import '../services/xbox_service.dart';
import '../widgets/console_tabs.dart';
import '../widgets/problem_report.dart';

/// Xbox (Beta): sign in with Microsoft, choose the console, change it later.
class XboxSetupScreen extends StatefulWidget {
  const XboxSetupScreen({super.key});

  @override
  State<XboxSetupScreen> createState() => _XboxSetupScreenState();
}

class _XboxSetupScreenState extends State<XboxSetupScreen> {
  static const _panel = Color(0xFF151D33);
  static const _muted = Color(0xFF9FABC6);
  static const _green = ConsoleTabs.xboxGreen;

  final _xbox = XboxService.instance;
  bool _busy = false;
  ({String code, Uri page})? _signIn;
  List<XboxConsole>? _consoles;
  XboxProblem? _error;

  @override
  void initState() {
    super.initState();
    _xbox.addListener(_changed);
    _xbox.onSignInFinished = _signInFinished;
    if (_xbox.signedIn) unawaited(_search());
  }

  @override
  void dispose() {
    _xbox.removeListener(_changed);
    _xbox.onSignInFinished = null;
    if (_signIn != null) unawaited(_xbox.cancelSignIn());
    super.dispose();
  }

  void _changed() {
    if (mounted) setState(() {});
  }

  Future<void> _guard(Future<void> Function() work) async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await work();
    } on XboxProblem catch (problem) {
      if (mounted) setState(() => _error = problem);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _startSignIn() => _guard(() async {
    final signIn = await _xbox.signIn();
    if (!mounted) return;
    setState(() => _signIn = signIn);
    await _copyCode();
    await _openPage();
  });

  Future<void> _copyCode() async {
    final code = _signIn?.code;
    if (code == null) return;
    await Clipboard.setData(ClipboardData(text: code));
    if (!mounted) return;
    ScaffoldMessenger.of(
      context,
    ).showSnackBar(SnackBar(content: Text(context.tr('Kod kopyalandı'))));
  }

  Future<void> _openPage() async {
    final page = _signIn?.page;
    if (page == null) return;
    try {
      await launchUrl(page, mode: LaunchMode.externalApplication);
    } catch (_) {
      // The address stands on the screen; another device works too.
    }
  }

  void _signInFinished(XboxProblem? error) {
    if (!mounted) return;
    setState(() {
      _signIn = null;
      _error = error;
    });
    if (error == null) unawaited(_search());
  }

  Future<void> _search() => _guard(() async {
    setState(() => _consoles = null);
    final found = await _xbox.consoles();
    if (!mounted) return;
    setState(() => _consoles = found);
    // The only console needs no choosing.
    if (_xbox.console == null && found.length == 1) {
      await _xbox.choose(found.single);
    }
  });

  Future<void> _signOut() => _guard(() async {
    await _xbox.signOut();
    if (mounted) setState(() => _consoles = null);
  });

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: const Color(0xFF0A0F1E),
    appBar: AppBar(
      backgroundColor: const Color(0xFF0A0F1E),
      title: Text(context.tr('Xbox bağlantısı (Beta)')),
    ),
    body: SafeArea(
      child: ListView(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 28),
        children: [
          _note(
            Icons.science_outlined,
            context.tr('Xbox desteği yeni. Sorun yaşarsan bize bildir.'),
          ),
          const SizedBox(height: 16),
          if (_xbox.signedIn) ..._consoleStep() else ..._signInStep(),
          if (_error != null) ...[
            const SizedBox(height: 16),
            _problem(_error!),
          ],
        ],
      ),
    ),
  );

  List<Widget> _signInStep() {
    final signIn = _signIn;
    if (signIn == null) {
      return [
        _card([
          _title(context.tr('Microsoft hesabınla giriş yap')),
          _body(
            context.tr(
              'Xbox’ta oyun oynadığın hesabı kullan; ikinci bir hesap gerekmez. Giriş, Microsoft’un kendi sayfasında yapılır, şifreni uygulama görmez.',
            ),
          ),
          const SizedBox(height: 16),
          _mainButton(
            context.tr('Microsoft ile giriş yap'),
            Icons.login_rounded,
            _startSignIn,
          ),
        ]),
      ];
    }
    return [
      _card([
        _title(context.tr('Microsoft sayfasına bu kodu yaz')),
        const SizedBox(height: 14),
        Center(
          child: SelectableText(
            signIn.code,
            key: const ValueKey('xbox-sign-in-code'),
            style: const TextStyle(
              fontSize: 34,
              fontWeight: FontWeight.w800,
              letterSpacing: 5,
            ),
          ),
        ),
        Center(
          child: TextButton.icon(
            onPressed: _copyCode,
            icon: const Icon(Icons.copy_rounded, size: 18),
            label: Text(context.tr('Kodu kopyala')),
          ),
        ),
        _body(
          context.tr(
            'Sayfa: {0}\nGirişi bitirince buraya dön, gerisi kendiliğinden tamamlanır.',
            [signIn.page.toString().replaceFirst('https://', '')],
          ),
        ),
        const SizedBox(height: 16),
        _mainButton(
          context.tr('Microsoft sayfasını aç'),
          Icons.open_in_new_rounded,
          _openPage,
        ),
        const SizedBox(height: 16),
        _progress(context.tr('Girişin tamamlanması bekleniyor…')),
      ]),
    ];
  }

  List<Widget> _consoleStep() {
    final consoles = _consoles;
    return [
      _card([
        _title(context.tr('Xbox’ını seç')),
        _body(
          context.tr(
            'Xbox’ta Ayarlar › Cihazlar ve bağlantılar › Uzak özellikler’i aç ve uzaktan oynatmayı etkinleştir. Xbox ile telefon aynı ağda olsun.',
          ),
        ),
        const SizedBox(height: 14),
        if (consoles == null && _busy)
          _progress(context.tr('Xbox’lar aranıyor…'))
        else if (consoles != null && consoles.isEmpty)
          _body(
            context.tr(
              'Bu hesapta Xbox bulunamadı. Xbox’ta aynı hesapla oturum açıp yeniden ara.',
            ),
          )
        else
          for (final console in consoles ?? const <XboxConsole>[])
            _consoleTile(console),
        const SizedBox(height: 6),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton.icon(
            onPressed: _busy ? null : _search,
            icon: const Icon(Icons.refresh_rounded, size: 18),
            label: Text(context.tr('Yeniden ara')),
          ),
        ),
      ]),
      const SizedBox(height: 12),
      _card([
        SwitchListTile(
          contentPadding: EdgeInsets.zero,
          value: _xbox.playAudio,
          activeThumbColor: _green,
          onChanged: _xbox.setPlayAudio,
          title: Text(
            context.tr('Oyun sesini telefonda çal'),
            style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w700),
          ),
          subtitle: Text(
            context.tr(
              'Xbox, uzaktan oynatma açıkken TV’nin sesini kesip oyun sesini telefona gönderir. Sesi daha iyi duymak için telefona kulaklık ya da hoparlör bağlayabilirsin.',
            ),
            style: const TextStyle(color: _muted, fontSize: 12, height: 1.45),
          ),
        ),
      ]),
      const SizedBox(height: 18),
      if (_xbox.console != null)
        _mainButton(
          context.tr('Tamam'),
          Icons.check_rounded,
          () async => Navigator.of(context).pop(),
        ),
      const SizedBox(height: 6),
      Center(
        child: TextButton(
          onPressed: _busy ? null : _signOut,
          child: Text(context.tr('Microsoft hesabından çık')),
        ),
      ),
    ];
  }

  Widget _consoleTile(XboxConsole console) {
    final chosen = _xbox.console?.id == console.id;
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Material(
        color: chosen
            ? _green.withValues(alpha: 0.12)
            : const Color(0xFF1C2742),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(14),
          side: BorderSide(color: chosen ? _green : const Color(0xFF2A3654)),
        ),
        clipBehavior: Clip.antiAlias,
        child: ListTile(
          onTap: () => _xbox.choose(console),
          leading: Icon(
            chosen ? Icons.check_circle_rounded : Icons.circle_outlined,
            color: chosen ? _green : _muted,
          ),
          title: Text(console.name.isEmpty ? 'Xbox' : console.name),
          subtitle: Text(
            [
              if (console.modelLabel.isNotEmpty) console.modelLabel,
              console.ready
                  ? context.tr('Uzaktan oynatma açık')
                  : context.tr('Uzaktan oynatma kapalı'),
            ].join(' • '),
            style: TextStyle(
              color: console.ready ? _muted : Colors.orangeAccent,
              fontSize: 12,
            ),
          ),
        ),
      ),
    );
  }

  Widget _problem(XboxProblem problem) => _card([
    Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Icon(Icons.error_outline_rounded, color: Colors.orangeAccent),
        const SizedBox(width: 10),
        Expanded(
          child: Text(
            context.tr(problem.text),
            style: const TextStyle(height: 1.45),
          ),
        ),
      ],
    ),
    Align(
      alignment: AlignmentDirectional.centerEnd,
      child: ProblemReportButton(problem: problem.reportLabel),
    ),
  ]);

  Widget _note(IconData icon, String text) => Row(
    children: [
      Icon(icon, color: _green, size: 20),
      const SizedBox(width: 10),
      Expanded(
        child: Text(text, style: const TextStyle(color: _muted, height: 1.4)),
      ),
    ],
  );

  Widget _card(List<Widget> children) => Container(
    padding: const EdgeInsets.all(17),
    decoration: BoxDecoration(
      color: _panel,
      borderRadius: BorderRadius.circular(22),
      border: Border.all(color: const Color(0xFF2A3654)),
    ),
    child: Material(
      type: MaterialType.transparency,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: children,
      ),
    ),
  );

  Widget _title(String text) => Text(
    text,
    style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w800),
  );

  Widget _body(String text) => Padding(
    padding: const EdgeInsets.only(top: 8),
    child: Text(text, style: const TextStyle(color: _muted, height: 1.5)),
  );

  Widget _progress(String text) => Row(
    children: [
      const SizedBox(
        width: 18,
        height: 18,
        child: CircularProgressIndicator(strokeWidth: 2, color: _green),
      ),
      const SizedBox(width: 12),
      Expanded(
        child: Text(text, style: const TextStyle(color: _muted)),
      ),
    ],
  );

  Widget _mainButton(
    String text,
    IconData icon,
    Future<void> Function() onPressed,
  ) => FilledButton.icon(
    onPressed: _busy ? null : onPressed,
    style: FilledButton.styleFrom(
      backgroundColor: const Color(0xFF107C10),
      foregroundColor: Colors.white,
      minimumSize: const Size.fromHeight(52),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(15)),
    ),
    icon: Icon(icon),
    label: Text(text),
  );
}
