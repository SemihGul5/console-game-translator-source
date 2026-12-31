import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../l10n/app_localizations.dart';
import '../services/lg_tv_install.dart';
import '../services/samsung_tv_install.dart';
import '../services/psn_sign_in.dart';
import '../services/setup_progress.dart';
import '../services/tv_output_service.dart';
import '../services/usage_statistics.dart';
import '../services/xbox_service.dart';
import '../widgets/lg_mode_switch.dart';
import '../widgets/setup_guide_parts.dart';
import '../widgets/smart_tv_setup_dialog.dart';
import 'help_screen.dart';
import 'psn_login_screen.dart';
import 'tv_app_update_screen.dart';

/// What the user chose on the guide's last page.
enum SetupGuideExit { chooseGame, startTranslation }

/// The home page's side of the guide: everything that must also change there.
class SetupGuideActions {
  const SetupGuideActions({
    required this.selectConsole,
    required this.setUpXbox,
    required this.forgetPs5,
    required this.findAndroidTvs,
    required this.connectAndroidTv,
    required this.setUpSmartTv,
    required this.prepareLanguages,
    required this.needsSignIn,
    required this.signIn,
  });

  /// PS5 (false) or Xbox (true); false when a session is running.
  final Future<bool> Function(bool xbox) selectConsole;

  /// Opens the Xbox page; true when an Xbox is ready.
  final Future<bool> Function() setUpXbox;

  /// Removes the saved PS5 and its account after asking.
  final Future<bool> Function() forgetPs5;

  /// Addresses of the TVs on the network with our app open.
  final Future<List<String>> Function() findAndroidTvs;

  /// Pairs with the Android TV app and saves it; throws when it fails.
  final Future<void> Function(BuildContext context, String address, String code)
  connectAndroidTv;

  /// Opens the LG or Samsung pairing; true when it is connected.
  final Future<bool> Function(TvOutputKind kind) setUpSmartTv;

  /// Downloads the missing language packs; true when they are ready.
  final Future<bool> Function() prepareLanguages;

  /// Game packs need an account (free trial) unless this phone has Premium.
  final bool Function() needsSignIn;

  /// Signs in to the app; null when it worked, else what to tell ('' for
  /// cancelled).
  final Future<String?> Function(BuildContext context) signIn;
}

/// First setup, one job per page. It opens at the first job still to do.
class SetupGuideScreen extends StatefulWidget {
  const SetupGuideScreen({
    super.key,
    required this.ps5Ready,
    required this.tvReady,
    this.languagesReady = false,
    required this.languages,
    this.gameTitle,
    this.openAccount = false,
    required this.actions,
  });

  final bool ps5Ready;
  final bool tvReady;
  final bool languagesReady;

  /// "English → Türkçe".
  final String languages;
  final String? gameTitle;

  /// Opens at the PSN account, to link another one.
  final bool openAccount;
  final SetupGuideActions actions;

  @override
  State<SetupGuideScreen> createState() => _SetupGuideScreenState();
}

enum _Languages { waiting, downloading, ready, failed }

class _SetupGuideScreenState extends State<SetupGuideScreen> {
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/ps5_registration',
  );

  final _xbox = XboxService.instance;
  bool _loading = true;
  bool _busy = false;
  bool _accountLinked = false;
  late bool _ps5Ready = widget.ps5Ready;
  late bool _tvReady = widget.tvReady;
  late _Languages _languages = widget.languagesReady
      ? _Languages.ready
      : _Languages.waiting;
  SetupProgress _progress = const SetupProgress();

  /// The page on screen; null is the first page with the two questions.
  SetupStep? _step;
  late bool _chosenXbox = _xbox.selected;
  late TvOutputKind _chosenTv = TvOutputService.instance.kind.brand;

  /// LG through our TV app (Beta) instead of notifications.
  late bool _lgApp =
      LgTvInstall.supported &&
      (SmartTvSetupDialog.lastLgApp ??
          TvOutputService.instance.kind == TvOutputKind.lgApp);
  String? _error;
  bool _signedIn = false;

  // PSN
  PsnSignIn? _signIn;
  bool _verifying = false;

  // PS5 on the network
  StreamSubscription<dynamic>? _events;
  Timer? _searchTimer;
  int _searches = 0;
  bool _discoveryOn = false;
  List<SetupDevice> _ps5s = const [];
  String? _ps5Address;
  final _ps5Manual = TextEditingController();
  final _ps5Code = TextEditingController();

  // Android TV on the network
  List<SetupDevice> _tvs = const [];
  String? _tvAddress;
  final _tvManual = TextEditingController();
  final _tvCode = TextEditingController();

  SetupState get _state => SetupState(
    xbox: _xbox.selected,
    accountLinked: _accountLinked,
    consoleReady: _xbox.selected ? _xbox.ready : _ps5Ready,
    tvReady: _tvReady,
    languagesReady: _languages == _Languages.ready,
    progress: _progress,
  );

  @override
  void initState() {
    super.initState();
    _events = const EventChannel(
      'com.abrebostudio.consolegametranslator/ps5_events',
    ).receiveBroadcastStream().listen(_onNativeEvent, onError: (Object _) {});
    unawaited(_load());
  }

  @override
  void dispose() {
    _stopSearch();
    _events?.cancel();
    for (final field in [_ps5Manual, _ps5Code, _tvManual, _tvCode]) {
      field.dispose();
    }
    super.dispose();
  }

  Future<void> _load() async {
    final progress = await SetupProgress.load();
    final linked = await PsnSignIn.accountLinked();
    if (!mounted) return;
    setState(() {
      _progress = progress;
      _accountLinked = linked;
      _chosenTv = progress.tv ?? _chosenTv;
      _loading = false;
    });
    // The questions come first, unless something is already set up.
    if (widget.openAccount && !_xbox.selected) {
      _open(SetupStep.account);
    } else if (progress.tv != null || _state.consoleReady || _tvReady) {
      _open(_state.next);
    } else {
      _countStep(null);
    }
  }

  void _countStep(SetupStep? step) => UsageStatistics.instance.setupStep(
    step?.name ?? 'start',
    console: _xbox.selected ? 'xbox' : 'ps5',
  );

  void _open(SetupStep? step) {
    _stopSearch();
    FocusManager.instance.primaryFocus?.unfocus();
    _countStep(step);
    setState(() {
      _step = step;
      _error = null;
    });
    if (step == null) return;
    // Ready by the time the last page is reached.
    if (_languages == _Languages.waiting) unawaited(_prepareLanguages());
    if (_searchesNow) _search();
  }

  bool get _searchesNow => switch (_step) {
    SetupStep.code => !_ps5Ready,
    SetupStep.tv => !_tvReady && _tvKind == TvOutputKind.android,
    _ => false,
  };

  TvOutputKind get _tvKind =>
      _tvReady ? TvOutputService.instance.kind : _progress.tv ?? _chosenTv;

  void _saveProgress(SetupProgress progress) {
    setState(() => _progress = progress);
    unawaited(progress.save());
  }

  /// To the page after [step].
  void _next(SetupStep step) {
    final steps = _state.steps;
    final index = steps.indexOf(step);
    _open(steps[(index + 1).clamp(0, steps.length - 1)]);
  }

  void _back() {
    final steps = _state.steps;
    final index = steps.indexOf(_step!);
    _open(index <= 0 ? null : steps[index - 1]);
  }

  Future<void> _run(Future<void> Function() job) async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await job();
    } on PlatformException catch (error) {
      if (mounted) {
        setState(
          () => _error = '${context.trMessage(error.message ?? '')} (${error.code})'
              .trim(),
        );
      }
    } finally {
      if (mounted) {
        setState(() {
          _busy = false;
          _verifying = false;
        });
      }
    }
  }

  // ---- First page

  Future<void> _begin() => _run(() async {
    if (_xbox.enabled && _chosenXbox != _xbox.selected) {
      if (!await widget.actions.selectConsole(_chosenXbox)) return;
      if (!mounted) return;
    }
    // Looked at again by someone whose setup works: it stays finished.
    final finished = _state.complete;
    // Another TV than the paired one: that step is open again.
    if (_tvReady && _chosenTv != TvOutputService.instance.kind.brand) {
      _tvReady = false;
    }
    _saveProgress(
      _progress.copyWith(
        tv: _chosenTv,
        finished: finished || _progress.finished,
      ),
    );
    _open(_state.next);
  });

  // ---- PSN account

  Future<void> _signInToSony({bool inBrowser = false}) => _run(() async {
    final signIn = _signIn ??= PsnSignIn(
      AppLocalizations.of(context).locale.languageCode,
    );
    var result = inBrowser
        ? PsnSignInResult.browser
        : await signIn.openInApp(
            onVerifying: () {
              if (mounted) setState(() => _verifying = true);
            },
          );
    if (!mounted) return;
    if (result == PsnSignInResult.browser || result == PsnSignInResult.google) {
      final linked = await Navigator.of(context).push<bool>(
        MaterialPageRoute<bool>(
          builder: (_) =>
              PsnLoginScreen(forGoogle: result == PsnSignInResult.google),
        ),
      );
      if (linked == true) result = PsnSignInResult.signedIn;
    }
    if (!mounted || result != PsnSignInResult.signedIn) return;
    _accountLinked = true;
    _saveProgress(_progress.copyWith(addedToPs5: false));
    _open(SetupStep.addToPs5);
  });

  /// The PS5 is registered for one account, so a new one starts over.
  Future<void> _changeAccount() async {
    if (_ps5Ready) {
      if (!await widget.actions.forgetPs5() || !mounted) return;
      setState(() {
        _ps5Ready = false;
        _accountLinked = false;
      });
    }
    await _signInToSony();
  }

  // ---- PS5 and TV search

  void _search() {
    _searches++;
    if (_step == SetupStep.code) {
      _discoveryOn = true;
      unawaited(
        _channel
            .invokeMethod<bool>('startDiscovery')
            .then<void>((_) {})
            .catchError((Object _) {}),
      );
      _searchTimer = Timer(const Duration(seconds: 8), _searchAgain);
    } else {
      unawaited(_searchTv());
    }
  }

  void _searchAgain() {
    _stopDiscovery();
    if (!mounted || !_searchesNow) return;
    setState(() {});
    _searchTimer = Timer(const Duration(seconds: 2), _search);
  }

  Future<void> _searchTv() async {
    List<String> found = const [];
    try {
      found = await widget.actions.findAndroidTvs();
    } catch (_) {
      // Looked for again below; the address can also be typed.
    }
    if (!mounted || !_searchesNow || _step != SetupStep.tv) return;
    if (found.isNotEmpty) {
      setState(() {
        _tvs = [
          for (final address in found)
            SetupDevice(address: address, name: _hostOf(address)),
        ];
        _tvAddress = found.length == 1
            ? found.single
            : (found.contains(_tvAddress) ? _tvAddress : null);
      });
    } else {
      setState(() {});
    }
    _searchTimer?.cancel();
    _searchTimer = Timer(const Duration(seconds: 6), _search);
  }

  static String _hostOf(String address) {
    final host = Uri.tryParse(address)?.host ?? '';
    return host.isEmpty ? address : host;
  }

  void _stopDiscovery() {
    if (!_discoveryOn) return;
    _discoveryOn = false;
    unawaited(
      _channel
          .invokeMethod<void>('stopDiscovery')
          .catchError((Object _) {}),
    );
  }

  void _stopSearch() {
    _searchTimer?.cancel();
    _searchTimer = null;
    _searches = 0;
    _stopDiscovery();
  }

  void _onNativeEvent(dynamic event) {
    if (!mounted || event is! Map || event['type'] != 'discovery') return;
    if (_step != SetupStep.code) return;
    final hosts = [
      for (final host in (event['hosts'] as List? ?? const []).whereType<Map>())
        if ((host['host'] as String?)?.isNotEmpty == true)
          SetupDevice(
            address: host['host'] as String,
            name: host['nickname']?.toString().isNotEmpty == true
                ? host['nickname'].toString()
                : 'PlayStation 5',
            asleep: host['state'] == 'STANDBY',
          ),
    ];
    if (hosts.isEmpty) return;
    setState(() {
      _ps5s = hosts;
      _ps5Address = hosts.length == 1
          ? hosts.single.address
          : (hosts.any((one) => one.address == _ps5Address)
                ? _ps5Address
                : null);
    });
  }

  // ---- Pairing

  String? get _ps5Target {
    final typed = _ps5Manual.text.trim();
    return _isIpv4(typed) ? typed : _ps5Address;
  }

  static bool _isIpv4(String value) => RegExp(
    r'^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)(?:\.(?!$)|$)){4}$',
  ).hasMatch(value);

  Future<void> _registerPs5() => _run(() async {
    final answer = await _channel.invokeMapMethod<String, dynamic>(
      'registerPs5',
      {'host': _ps5Target, 'pin': _ps5Code.text.trim()},
    );
    if (!mounted) return;
    if (answer?['status'] != 'success') {
      throw PlatformException(
        code: 'NO_ANSWER',
        message: 'Kayıt sonucu alınamadı.',
      );
    }
    _ps5Ready = true;
    _ps5Code.clear();
    _next(SetupStep.code);
  });

  String? get _tvTarget {
    final typed = _tvManual.text.trim();
    return typed.isEmpty || typed.endsWith('.') ? _tvAddress : typed;
  }

  Future<void> _connectTv() => _run(() async {
    if (_tvKind == TvOutputKind.android) {
      try {
        await widget.actions.connectAndroidTv(
          context,
          _tvTarget!,
          _tvCode.text.trim(),
        );
      } catch (_) {
        if (mounted) {
          _error = context.tr(
            'TV’ye bağlanılamadı. TV’deki uygulama açık mı ve kod doğru mu bak, sonra tekrar dene.',
          );
        }
        return;
      }
    } else if (!await widget.actions.setUpSmartTv(
      _tvKind.brand != TvOutputKind.lg
          ? _tvKind
          : _lgApp
          ? TvOutputKind.lgApp
          : TvOutputKind.lg,
    )) {
      return;
    }
    if (!mounted) return;
    _tvReady = true;
    _tvCode.clear();
    _next(SetupStep.tv);
  });

  Future<void> _setUpXbox() => _run(() async {
    final ready = await widget.actions.setUpXbox();
    if (mounted && ready) _next(SetupStep.xbox);
  });

  // ---- Last page

  Future<void> _prepareLanguages() async {
    setState(() => _languages = _Languages.downloading);
    final ready = await widget.actions.prepareLanguages().catchError(
      (Object _) => false,
    );
    if (mounted) {
      setState(() => _languages = ready ? _Languages.ready : _Languages.failed);
    }
  }

  void _leave(SetupGuideExit exit) => Navigator.of(context).pop(exit);

  Future<void> _signInToApp() => _run(() async {
    final problem = await widget.actions.signIn(context);
    if (!mounted) return;
    if (problem == null) {
      _signedIn = true;
    } else if (problem.isNotEmpty) {
      _error = context.trMessage(problem);
    }
  });

  /// A game's translations cannot be downloaded before signing in.
  Future<void> _chooseGame() async {
    if (widget.actions.needsSignIn()) await _signInToApp();
    if (!mounted || widget.actions.needsSignIn()) return;
    _leave(SetupGuideExit.chooseGame);
  }

  // ---- Help

  Future<void> _showHelp() async {
    final step = _step!;
    final console = _state.xbox ? 'Xbox' : 'PS5';
    final lines = <String>[
      ...switch (step) {
        SetupStep.account => [
          context.tr(
            'Sony’nin sayfası açılmıyorsa internetini kontrol et ya da tarayıcıda giriş yap.',
          ),
          context.tr(
            'Google hesabınla giriş yapıyorsan giriş tarayıcıda açılır.',
          ),
        ],
        SetupStep.addToPs5 => [
          context.tr(
            'Hesap PS5’te zaten varsa yeniden ekleme, yalnız o kullanıcıya geç.',
          ),
        ],
        SetupStep.code => [
          context.tr(
            'PS5’te ikinci hesabın açık olmalı. Ana hesabın açıksa eşleştirme olmaz.',
          ),
          context.tr(
            'Kod birkaç dakika geçerlidir. Süresi dolduysa “Cihazı Eşleştir”i yeniden aç.',
          ),
          context.tr(
            'PS5 bulunmadıysa adresini elle yaz. Adres, PS5’te Ayarlar › Ağ › Bağlantı Durumu’nda yazar.',
          ),
        ],
        SetupStep.tv when _tvKind == TvOutputKind.android => [
          context.tr(
            'TV’deki uygulamamız açık olmalı. İzin isterse ver; altyazı bu izinle oyunun üstünde görünür.',
          ),
          context.tr('TV bulunmadıysa TV ekranındaki adresi elle yaz.'),
        ],
        SetupStep.finish => [
          context.tr(
            'Dil paketi inmediyse Wi-Fi bağlantını kontrol edip tekrar dene.',
          ),
        ],
        _ => const <String>[],
      },
      context.tr(
        'Telefon, {0} ve TV evde aynı ağa bağlı olsun. Misafir ağı kullanma.',
        [console],
      ),
    ];
    final chosen = await showModalBottomSheet<VoidCallback>(
      context: context,
      backgroundColor: SetupColors.panel,
      isScrollControlled: true,
      useSafeArea: true,
      showDragHandle: true,
      builder: (sheet) => SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(20, 0, 20, 24),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final line in lines) SetupBullet(line),
            const SizedBox(height: 8),
            if (step == SetupStep.account)
              SetupSheetButton(
                icon: Icons.open_in_browser_rounded,
                label: context.tr('Tarayıcıda giriş yap'),
                onTap: () =>
                    Navigator.pop(sheet, () => _signInToSony(inBrowser: true)),
              ),
            SetupSheetButton(
              icon: Icons.swap_horiz_rounded,
              label: context.tr('Konsolu veya TV’yi değiştir'),
              onTap: () => Navigator.pop(sheet, () => _open(null)),
            ),
            SetupSheetButton(
              icon: Icons.help_outline_rounded,
              label: context.tr('Sık sorulan sorular'),
              onTap: () => Navigator.pop(
                sheet,
                () => Navigator.of(context).push<void>(
                  MaterialPageRoute<void>(builder: (_) => const HelpScreen()),
                ),
              ),
            ),
          ],
        ),
      ),
    );
    if (mounted) chosen?.call();
  }

  Future<void> _showNewAccount() async {
    final open = await showModalBottomSheet<bool>(
      context: context,
      backgroundColor: SetupColors.panel,
      isScrollControlled: true,
      useSafeArea: true,
      showDragHandle: true,
      builder: (sheet) => SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(20, 0, 20, 24),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              context.tr('İkinci hesap aç'),
              style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w800),
            ),
            const SizedBox(height: 14),
            SetupNumbered([
              context.tr('Sony’nin sayfasında yeni hesap oluşturmayı seç.'),
              context.tr(
                'Ana hesabındakinden farklı bir e-posta adresi yaz.',
              ),
              context.tr('Hesap açılınca aynı sayfada giriş yap.'),
            ]),
            const SizedBox(height: 4),
            Text(
              context.tr('Hesap ücretsizdir, PS Plus gerekmez.'),
              style: const TextStyle(color: SetupColors.muted, height: 1.45),
            ),
            const SizedBox(height: 18),
            SetupPrimaryButton(
              label: context.tr('Sony sayfasını aç'),
              onPressed: () => Navigator.pop(sheet, true),
            ),
          ],
        ),
      ),
    );
    if (open == true && mounted) await _signInToSony();
  }

  // ---- Pages

  @override
  Widget build(BuildContext context) {
    final step = _step;
    return Scaffold(
      backgroundColor: SetupColors.background,
      appBar: AppBar(
        backgroundColor: SetupColors.background,
        title: Text(context.tr("Kurulum rehberi")),
      ),
      body: SafeArea(
        child: _loading
            ? const Center(child: CircularProgressIndicator())
            : CustomScrollView(
                key: ValueKey(step),
                slivers: [
                  SliverFillRemaining(
                    // Buttons stay at the bottom, or below the text when the
                    // phone is small or its letters are large.
                    hasScrollBody: false,
                    child: Padding(
                      padding: const EdgeInsets.fromLTRB(20, 4, 20, 16),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: step == null
                            ? _questions()
                            : [
                                SetupStepBar(
                                  index: _state.steps.indexOf(step),
                                  done: [
                                    for (final one in _state.steps)
                                      _state.isDone(one),
                                  ],
                                ),
                                const SizedBox(height: 22),
                                ..._page(step),
                                if (_error != null) SetupError(_error!),
                                const Spacer(),
                                const SizedBox(height: 20),
                                _primary(step),
                                const SizedBox(height: 4),
                                Row(
                                  mainAxisAlignment:
                                      MainAxisAlignment.spaceBetween,
                                  children: [
                                    Flexible(
                                      child: TextButton(
                                        onPressed: _busy ? null : _back,
                                        child: Text(context.tr('Geri')),
                                      ),
                                    ),
                                    Flexible(
                                      child: TextButton(
                                        key: const ValueKey('setup-guide-help'),
                                        onPressed: _busy ? null : _showHelp,
                                        child: Text(
                                          context.tr('Takıldın mı?'),
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                              ],
                      ),
                    ),
                  ),
                ],
              ),
      ),
    );
  }

  List<Widget> _questions() => [
    SetupTitle(
      context.tr('Cihazlarını seç'),
      context.tr(
        'Yalnız sana gereken adımları göstereceğiz. Birkaç dakika sürer, yarıda bırakırsan kaldığın yerden devam edersin.',
      ),
    ),
    SetupHeading(context.tr('Oyun konsolun')),
    SetupChoice(
      key: const ValueKey('setup-ps5'),
      title: 'PlayStation 5',
      selected: !_chosenXbox,
      onTap: () => setState(() => _chosenXbox = false),
    ),
    if (_xbox.enabled)
      SetupChoice(
        key: const ValueKey('setup-xbox'),
        title: 'Xbox',
        beta: true,
        selected: _chosenXbox,
        onTap: () => setState(() => _chosenXbox = true),
      ),
    const SizedBox(height: 10),
    SetupHeading(context.tr('Televizyonun')),
    SetupChoice(
      key: const ValueKey('setup-tv-android'),
      title: 'Android TV / Google TV',
      detail: context.tr('Sony, Philips, TCL, Xiaomi ve benzerleri'),
      selected: _chosenTv == TvOutputKind.android,
      onTap: () => setState(() => _chosenTv = TvOutputKind.android),
    ),
    SetupChoice(
      key: const ValueKey('setup-tv-samsung'),
      title: 'Samsung',
      beta: true,
      selected: _chosenTv == TvOutputKind.samsung,
      onTap: () => setState(() => _chosenTv = TvOutputKind.samsung),
    ),
    SetupChoice(
      key: const ValueKey('setup-tv-lg'),
      title: 'LG',
      beta: true,
      selected: _chosenTv == TvOutputKind.lg,
      onTap: () => setState(() => _chosenTv = TvOutputKind.lg),
    ),
    const SizedBox(height: 6),
    SetupHint(
      Icons.wifi_rounded,
      context.tr('Telefon, konsol ve TV açık ve evde aynı ağa bağlı olsun.'),
    ),
    if (_error != null) SetupError(_error!),
    const Spacer(),
    const SizedBox(height: 20),
    SetupPrimaryButton(
      label: context.tr('Başla'),
      onPressed: _busy ? null : _begin,
    ),
  ];

  List<Widget> _page(SetupStep step) => switch (step) {
    SetupStep.account => _accountPage(),
    SetupStep.addToPs5 => [
      SetupTitle(
        context.tr('Bu hesabı PS5’e ekle'),
        context.tr('Telefonda girdiğin hesap PS5’te de kullanıcı olmalı.'),
      ),
      SetupNumbered([
        context.tr('PS5’in ana ekranında sağ üstteki profil resmini seç.'),
        context.tr('Kullanıcı Değiştir › Kullanıcı Ekle’yi seç.'),
        context.tr('Telefonda girdiğin ikinci hesapla oturum aç.'),
      ]),
      SetupHint(
        Icons.info_outline_rounded,
        context.tr('Hesap PS5’te zaten varsa yalnız o kullanıcıya geç.'),
      ),
    ],
    SetupStep.code => _codePage(),
    SetupStep.xbox => [
      SetupTitle(
        context.tr('Xbox’ını bağla'),
        context.tr(
          'Xbox’ta kullandığın Microsoft hesabıyla giriş yap ve evdeki Xbox’ını seç.',
        ),
      ),
      if (_xbox.ready) SetupDone(context.tr('Xbox bağlandı')),
    ],
    SetupStep.tv => _tvPage(),
    SetupStep.finish => _finishPage(),
  };

  List<Widget> _accountPage() => [
    SetupTitle(
      context.tr('İkinci PSN hesabınla giriş yap'),
      context.tr(
        'Telefon oyunu bu hesapla görür. Sen ana hesabınla oynamaya devam edersin.',
      ),
    ),
    SetupWarning(
      context.tr(
        'Ana hesabını bağlama. Bağlarsan oyun sırasında bağlantı kopar.',
      ),
    ),
    const SizedBox(height: 14),
    if (_state.isDone(SetupStep.account)) ...[
      SetupDone(context.tr('Hesap bağlandı')),
      SetupLink(
        label: context.tr('Başka hesap bağla'),
        onTap: _busy ? null : _changeAccount,
      ),
    ] else ...[
      SetupHint(
        Icons.lock_outline_rounded,
        context.tr('Şifreni yalnız Sony görür.'),
      ),
      SetupLink(
        label: context.tr('İkinci hesabım yok'),
        onTap: _busy ? null : _showNewAccount,
      ),
    ],
  ];

  List<Widget> _codePage() => [
    SetupTitle(context.tr('PS5’teki kodu yaz'), null),
    if (_ps5Ready)
      SetupDone(context.tr('PS5 eşleştirildi'))
    else ...[
      SetupNumbered([
        context.tr('PS5’te ikinci hesabın açık olsun.'),
        context.tr(
          'Ayarlar › Sistem › Uzaktan Oynama’ya gir ve Uzaktan Oynama’yı Etkinleştir’i aç.',
        ),
        context.tr('Cihazı Eşleştir’i seç. Ekranda 8 haneli bir kod çıkar.'),
      ]),
      SetupDeviceFinder(
        searching: context.tr('PS5 aranıyor…'),
        notFound: context.tr(
          'PS5 henüz bulunamadı. PS5 açık mı ve telefonla aynı ağda mı bak.',
        ),
        slow: _searches > 1,
        devices: _ps5s,
        selected: _ps5Address,
        asleep: context.tr('Uyku modunda, PS5’i aç'),
        onSelect: (address) => setState(() => _ps5Address = address),
        manualLabel: context.tr('PS5 adresini elle yaz'),
        manualHint: '192.168.1.100',
        manual: _ps5Manual,
        onManualChanged: () => setState(() {}),
      ),
      SetupCodeField(
        key: const ValueKey('setup-ps5-code'),
        controller: _ps5Code,
        length: 8,
        label: context.tr('PS5 ekranındaki 8 haneli kod'),
        onChanged: () => setState(() {}),
      ),
    ],
  ];

  List<Widget> _tvPage() {
    if (_tvReady) {
      return [
        SetupTitle(context.tr('TV’ni bağla'), null),
        SetupDone(context.tr('TV bağlandı')),
        if (LgModeSwitch.available) ...[
          const SizedBox(height: 14),
          LgModeSwitch(
            onSetUp: (kind) => unawaited(widget.actions.setUpSmartTv(kind)),
          ),
          const SizedBox(height: 6),
          SetupHint(
            Icons.swap_horiz_rounded,
            context.tr(
              'Bu iki mod arasında istediğin zaman geçebilirsin; ana sayfadaki TV kartında da durur.',
            ),
          ),
        ],
        SetupLink(
          label: context.tr('Başka TV bağla'),
          onTap: _busy
              ? null
              : () {
                  _tvReady = false;
                  _open(null);
                },
        ),
      ];
    }
    return switch (_tvKind) {
      TvOutputKind.lg || TvOutputKind.lgApp => [
        SetupTitle(
          context.tr('TV’ni bağla'),
          context.tr(
            LgTvInstall.supported
                ? 'LG’de iki yol var. Birini seç; sonra ikisini de kurup istediğin zaman geçiş yapabilirsin.'
                : 'LG TV’ye uygulama kurman gerekmez. TV’nin adresini yazarsın, TV’de çıkan isteği kumandayla onaylarsın.',
          ),
        ),
        if (LgTvInstall.supported) ...[
          SetupChoice(
            key: const ValueKey('setup-lg-notifications'),
            title: context.tr('Bildirim modu'),
            detail: context.tr(
              'En kolayı. TV’ye uygulama kurulmaz; altyazı TV bildirimi olarak çıkar, yerini TV belirler.',
            ),
            selected: !_lgApp,
            onTap: () => setState(() => _lgApp = false),
          ),
          SetupChoice(
            key: const ValueKey('setup-lg-app'),
            title: context.tr('TV uygulaması'),
            beta: true,
            detail: context.tr(
              'Altyazının yerini sen seçersin, menü ve ekran yazıları da çevrilir. Uygulamamızı bu telefondan TV’ye kurarız, yaklaşık 10 dakika.',
            ),
            selected: _lgApp,
            onTap: () => setState(() => _lgApp = true),
          ),
        ],
      ],
      TvOutputKind.samsung => [
        SetupTitle(
          context.tr('TV’ni bağla'),
          context.tr(
            SamsungTvInstall.supported
                ? 'Uygulamamızı bu telefondan Samsung TV’ne kurarız; bilgisayar gerekmez. Sonra TV telefonu kendisi bulur ve bağlanır.'
                : 'Uygulamamız Samsung TV’ne bir kez bilgisayardan kurulur. Sonra TV telefonu kendisi bulur ve bağlanır.',
          ),
        ),
      ],
      TvOutputKind.android => [
        SetupTitle(context.tr('TV’ni bağla'), null),
        SetupNumbered([
          context.tr('Uygulamamızı TV’ye kur. Kuruluysa bu adımı geç.'),
        ]),
        SetupOutlinedButton(
          key: const ValueKey('tv-app-remote-install'),
          icon: Icons.install_mobile_rounded,
          label: context.tr('TV’ye telefondan kur'),
          onPressed: () => Navigator.of(context).push<void>(
            MaterialPageRoute<void>(
              builder: (_) => const TvAppUpdateScreen(install: true),
            ),
          ),
        ),
        const SizedBox(height: 14),
        SetupNumbered([
          context.tr('TV’de uygulamamızı aç.'),
          context.tr('TV’de çıkan 6 haneli kodu buraya yaz.'),
        ], first: 2),
        SetupDeviceFinder(
          searching: context.tr("TV aranıyor…"),
          notFound: context.tr(
            'TV henüz bulunamadı. TV’de uygulamamız açık mı bak.',
          ),
          slow: _searches > 1,
          devices: _tvs,
          selected: _tvAddress,
          onSelect: (address) => setState(() => _tvAddress = address),
          manualLabel: context.tr('TV adresini elle yaz'),
          manualHint: 'wss://192.168.1.25:43823',
          manual: _tvManual,
          url: true,
          onManualChanged: () => setState(() {}),
        ),
        SetupCodeField(
          key: const ValueKey('setup-tv-code'),
          controller: _tvCode,
          length: 6,
          label: context.tr("TV ekranındaki 6 haneli kod"),
          onChanged: () => setState(() {}),
        ),
      ],
    };
  }

  List<Widget> _finishPage() => [
    SetupTitle(context.tr('Oyununu seç ve başla'), null),
    SetupNumbered([
      _state.xbox
          ? context.tr('Xbox’ta oyununu aç.')
          : context.tr('PS5’te ana hesabına geç ve oyununu aç.'),
      context.tr('Aşağıdan oyununu seç, çeviriler daha hızlı ve doğru olur.'),
    ]),
    if (!_state.xbox) ...[
      SetupWarning(
        context.tr(
          'Kolu açınca PS5’te ana hesabını seç. İkinci hesapla oynarsan bağlantı kopar.',
        ),
      ),
      const SizedBox(height: 14),
    ],
    if (_signedIn || widget.actions.needsSignIn())
      SetupTile(
        key: const ValueKey('setup-sign-in'),
        icon: Icons.person_outline_rounded,
        title: context.tr('Hesabınla giriş yap'),
        detail: _signedIn
            ? context.tr('Giriş yapıldı')
            : context.tr('Oyun çevirileri ve ücretsiz deneme için gerekli.'),
        done: _signedIn,
        onTap: _signedIn || _busy ? null : _signInToApp,
      ),
    SetupTile(
      key: const ValueKey('setup-choose-game'),
      icon: Icons.videogame_asset_outlined,
      title: context.tr('Oyununu seç'),
      detail: widget.gameTitle ?? context.tr('Henüz seçilmedi'),
      done: widget.gameTitle != null,
      onTap: _busy ? null : _chooseGame,
    ),
    SetupTile(
      icon: Icons.translate_rounded,
      title: widget.languages,
      detail: switch (_languages) {
        _Languages.waiting || _Languages.downloading => context.tr(
          'Dil paketi indiriliyor…',
        ),
        _Languages.ready => context.tr('Dil paketi hazır'),
        _Languages.failed => context.tr(
          'Dil paketi indirilemedi. Tekrar denemek için dokun.',
        ),
      },
      busy: _languages == _Languages.downloading,
      done: _languages == _Languages.ready,
      onTap: _languages == _Languages.failed ? _prepareLanguages : null,
    ),
  ];

  Widget _primary(SetupStep step) {
    if (step != SetupStep.finish && _state.isDone(step)) {
      return SetupPrimaryButton(
        label: context.tr('Devam et'),
        onPressed: _busy ? null : () => _next(step),
      );
    }
    final (String label, VoidCallback? action) = switch (step) {
      SetupStep.account => (
        _verifying
            ? context.tr('Hesap doğrulanıyor…')
            : context.tr('Sony ile giriş yap'),
        _signInToSony,
      ),
      SetupStep.addToPs5 => (
        context.tr('Ekledim'),
        () {
          _saveProgress(_progress.copyWith(addedToPs5: true));
          _next(step);
        },
      ),
      SetupStep.code => (
        context.tr('Eşleştir'),
        _ps5Target != null && _ps5Code.text.length == 8 ? _registerPs5 : null,
      ),
      SetupStep.xbox => (context.tr('Xbox’ı bağla'), _setUpXbox),
      SetupStep.tv => (
        context.tr('TV’yi bağla'),
        _tvKind != TvOutputKind.android ||
                (_tvTarget != null && _tvCode.text.length == 6)
            ? _connectTv
            : null,
      ),
      SetupStep.finish => (
        context.tr('Çeviriyi başlat'),
        _state.consoleReady && _state.tvReady
            ? () => _leave(SetupGuideExit.startTranslation)
            : null,
      ),
    };
    return SetupPrimaryButton(
      key: const ValueKey('setup-primary'),
      label: label,
      busy: _busy,
      onPressed: _busy ? null : action,
    );
  }
}
