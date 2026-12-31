import 'dart:async';
import 'package:firebase_auth/firebase_auth.dart';
import 'package:firebase_core/firebase_core.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:purchases_flutter/purchases_flutter.dart';
import 'package:google_sign_in/google_sign_in.dart';
import 'access_action_guard.dart';
import 'store_platform.dart';
import 'usage_statistics.dart';

/// Sign-in providers. Apple is offered on iPhone (App Store guideline 4.8).
enum AccountProvider { google, apple }

class AccessStatus {
  // Defensive display bound, matching Firestore validation; the actual offer
  // comes from appConfig/freeTrial and is never capped at the old 60 minutes.
  static const maxFreeTrialDuration = Duration(days: 1);
  const AccessStatus(
    this.state, {
    this.expiresAt,
    this.willRenew = false,
    this.source = 'store',
    this.trialRemaining = Duration.zero,
    this.freeTrialMinutes,
    this.trialUsedElsewhere = false,
  });
  factory AccessStatus.fromMap(Map<String, dynamic> map) => AccessStatus(
    map['state'] as String? ?? 'inactive',
    expiresAt: (map['expiresAtMs'] as num? ?? 0) > 0
        ? DateTime.fromMillisecondsSinceEpoch(
            (map['expiresAtMs'] as num).toInt(),
          )
        : null,
    willRenew: map['willRenew'] == true,
    source: map['source'] as String? ?? 'store',
    freeTrialMinutes: switch (map['freeTrialMinutes']) {
      final int minutes when minutes >= 1 && minutes <= 1440 => minutes,
      _ => null,
    },
    trialRemaining: Duration(
      milliseconds: ((map['trialRemainingMs'] as num?)?.toInt() ?? 0)
          .clamp(0, maxFreeTrialDuration.inMilliseconds)
          .toInt(),
    ),
    trialUsedElsewhere: map['trialUsedElsewhere'] == true,
  );
  final String state;
  final DateTime? expiresAt;
  final bool willRenew;
  final String source;
  final Duration trialRemaining;
  final int? freeTrialMinutes;

  /// This PSN account, phone or PS5 already had a free trial on another Google account.
  final bool trialUsedElsewhere;
  bool get premium =>
      state == 'premium' ||
      state == 'lifetime' ||
      (state == 'trial' && source == 'store');
  bool get canStart =>
      premium ||
      (state == 'trial' &&
          source == 'free_trial' &&
          trialRemaining > Duration.zero);
  bool get canPrepareTranslation =>
      canStart ||
      (state == 'available' &&
          source == 'free_trial' &&
          freeTrialMinutes != null);
  String get remainingLabel {
    final seconds = (trialRemaining.inMilliseconds / 1000).ceil();
    return '${(seconds ~/ 60).toString().padLeft(2, '0')}:${(seconds % 60).toString().padLeft(2, '0')}';
  }
}

/// One calendar trial in Firestore; RevenueCat owns store purchases.
class AccessService extends ChangeNotifier {
  AccessService._() {
    actions.addListener(notifyListeners);
  }
  static final instance = AccessService._();

  /// The user tapped the free trial's notification: whoever listens asks
  /// [takePlansRequest] and opens the plans.
  final plansRequests = ValueNotifier<int>(0);

  /// Whether the plans should open now; true once per tap. Also right after the
  /// app started, when the tap came before Dart was listening.
  Future<bool> takePlansRequest() async {
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'plansRequested') plansRequests.value++;
    });
    try {
      return await _channel.invokeMethod<Object?>('takePlansRequest') == true;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }
  static const _channel = MethodChannel(
    'com.abrebostudio.consolegametranslator/access',
  );
  Future<void>? _initializing;
  Future<AccessStatus>? _refreshing;
  Future<void>? _syncingIdentity;
  String? _revenueCatUid;
  bool _identitySynced = false;
  bool _signingOut = false;
  int _sessionVersion = 0;
  final actions = AccessActionGuard();
  final _refreshClock = Stopwatch()..start();
  Duration? _lastRefresh;
  bool _initialized = false;
  Timer? _countdown;
  bool _readingStatus = false;
  List<String> _premiumEntitlementIds = const ['premium'];
  String _dubbingEntitlementId = 'dubbing';
  bool get configured => _initialized;

  /// Dublaj: the store says this account has the dubbing entitlement, given in
  /// RevenueCat to the monthly, annual and lifetime plans and not the weekly
  /// one (the voices cost too much to generate for a week). Null until read.
  /// Display only: the voice pack key server (server/game-catalog /keys) checks
  /// the same entitlement itself.
  bool? _dubbingEntitled;

  /// The Premium product a plan upgrade replaces on Google Play.
  String? _premiumProduct;

  /// The account may have Dublaj (Premium on a monthly or longer plan).
  bool get dubbingPlan => status.premium && _dubbingEntitled == true;

  /// The dubbing entitlement was read from the store this run.
  bool get dubbingPlanKnown => _dubbingEntitled != null;

  /// Premium on the weekly plan: Dublaj needs an upgrade.
  bool get needsDubbingUpgrade =>
      status.premium &&
      status.state != 'lifetime' &&
      _dubbingEntitled == false;

  /// The status came from the store or server at least once this run (not the
  /// "inactive" placeholder): Dublaj deletes its packs only on such a status.
  bool get statusConfirmed => _lastRefresh != null;
  String privacyUrl = '';
  String termsUrl = '';
  AccessStatus status = const AccessStatus('inactive');
  List<Package> packages = const [];
  User? get user => _initialized ? FirebaseAuth.instance.currentUser : null;

  Future<void> initialize() async {
    if (_initialized) return;
    final pending = _initializing;
    if (pending != null) return pending;
    _initializing = _initialize();
    try {
      await _initializing;
    } finally {
      _initializing = null;
    }
  }

  Future<void> _initialize() async {
    if (defaultTargetPlatform != TargetPlatform.android &&
        defaultTargetPlatform != TargetPlatform.iOS) {
      throw StateError('Satın alma sistemi bu cihazda kullanılamıyor.');
    }
    final config = await _channel.invokeMapMethod<String, dynamic>(
      'configuration',
    );
    if (config?['configured'] != true) {
      throw StateError('Satın alma hizmeti henüz kullanıma hazır değil.');
    }
    if (Firebase.apps.isEmpty) await Firebase.initializeApp();
    // iOS reads its client ID from GoogleService-Info.plist and sends none.
    final webClientId = config!['googleWebClientId'] as String?;
    await GoogleSignIn.instance.initialize(
      serverClientId: webClientId == null || webClientId.isEmpty
          ? null
          : webClientId,
    );
    if (!await Purchases.isConfigured) {
      await Purchases.configure(
        PurchasesConfiguration(config['revenueCatKey'] as String)
          ..appUserID = FirebaseAuth.instance.currentUser?.uid
          ..entitlementVerificationMode =
              EntitlementVerificationMode.informational,
      );
    }
    privacyUrl = config['privacyUrl'] as String? ?? '';
    termsUrl = config['termsUrl'] as String? ?? '';
    _premiumEntitlementIds =
        (config['premiumEntitlementIds'] as List?)?.cast<String>() ??
        const ['premium'];
    _dubbingEntitlementId =
        config['dubbingEntitlementId'] as String? ?? 'dubbing';
    await _syncIdentity();
    _initialized = true;
    Purchases.addCustomerInfoUpdateListener(_customerInfoUpdated);
  }

  void _customerInfoUpdated(CustomerInfo info) {
    _readPlan(info);
    _lastRefresh = null;
    if (_syncingIdentity != null || _signingOut) return;
    unawaited(_refreshCustomerInfo());
  }

  PlatformException _accountChanged() =>
      PlatformException(code: 'ACCESS_CHANGED', message: 'Hesap değişti.');

  /// The dubbing entitlement and the Premium product, from the store's answer.
  void _readPlan(CustomerInfo info) {
    final dubbing = info.entitlements.active[_dubbingEntitlementId];
    final entitled =
        dubbing != null && dubbing.verification != VerificationResult.failed;
    final premium = _premiumEntitlementIds
        .map((id) => info.entitlements.active[id])
        .whereType<EntitlementInfo>()
        .firstOrNull;
    final product = premium?.store == Store.playStore
        ? premium?.productIdentifier.split(':').first
        : null;
    if (entitled == _dubbingEntitled && product == _premiumProduct) return;
    _dubbingEntitled = entitled;
    _premiumProduct = product;
    notifyListeners();
  }

  /// The phone's anonymous RevenueCat customer while no account is signed
  /// in: a plan bought without signing in is there, and the key server takes
  /// it for Dublaj (only this "$RCAnonymousID:<32 hex>" form). Null when an
  /// account is signed in or the store is not ready.
  Future<String?> anonymousCustomerId() async {
    try {
      await initialize();
      if (FirebaseAuth.instance.currentUser != null) return null;
      if (!await Purchases.isAnonymous) return null;
      final id = await Purchases.appUserID;
      return _anonymousCustomer.hasMatch(id) ? id : null;
    } catch (_) {
      return null;
    }
  }

  static final _anonymousCustomer = RegExp(r'^\$RCAnonymousID:[0-9a-f]{32}$');

  Future<void> _readPlanFromStore() async {
    try {
      _readPlan(await Purchases.getCustomerInfo());
    } catch (_) {
      // Unknown stays unknown: Dublaj then keeps what it has.
    }
  }

  void _clearLocalAccess() {
    _sessionVersion++;
    _dubbingEntitled = null;
    _premiumProduct = null;
    _lastRefresh = null;
    _countdown?.cancel();
    _countdown = null;
    status = const AccessStatus('inactive');
    packages = const [];
    notifyListeners();
  }

  /// Use the same unguessable account ID on every device. Anonymous purchases
  /// made by older versions may merge through RevenueCat's normal login behavior.
  Future<void> _syncIdentity() async {
    if (_signingOut) throw _accountChanged();
    final pending = _syncingIdentity;
    if (pending != null) {
      await pending;
      return _syncIdentity();
    }
    final uid = FirebaseAuth.instance.currentUser?.uid;
    if (_identitySynced && _revenueCatUid == uid) return;
    final request = _setRevenueCatIdentity(uid);
    _syncingIdentity = request;
    try {
      await request;
    } finally {
      _syncingIdentity = null;
    }
    if (FirebaseAuth.instance.currentUser?.uid != uid) await _syncIdentity();
  }

  Future<void> _setRevenueCatIdentity(String? uid) async {
    final mustChange = uid == null
        ? !await Purchases.isAnonymous
        : await Purchases.appUserID != uid;
    if (mustChange) {
      _identitySynced = false;
      _clearLocalAccess();
      // Disarm native translation and invalidate requests for the old customer
      // before switching the SDK's shared customer identity.
      await _channel.invokeMethod<void>('clear');
      if (_signingOut || FirebaseAuth.instance.currentUser?.uid != uid) {
        throw _accountChanged();
      }
      if (uid == null) {
        await Purchases.logOut();
      } else {
        await Purchases.logIn(uid);
      }
    }
    if (_signingOut || FirebaseAuth.instance.currentUser?.uid != uid) {
      throw _accountChanged();
    }
    _revenueCatUid = uid;
    _identitySynced = true;
  }

  Future<void> _refreshCustomerInfo() async {
    try {
      await refresh();
    } catch (_) {
      // Background updates are best effort; user actions report failures.
    }
  }

  Future<AccessStatus> refresh({bool force = false}) async {
    await initialize();
    await _syncIdentity();
    final pending = _refreshing;
    if (pending != null) {
      if (!force) return pending;
      try {
        await pending;
      } catch (_) {
        // A purchase or translation check must get its own fresh result.
      }
      return refresh(force: true);
    }
    if (!force &&
        _lastRefresh != null &&
        _refreshClock.elapsed - _lastRefresh! < const Duration(seconds: 30)) {
      await readNativeStatus();
      return status;
    }
    final request = _refresh(force: force);
    _refreshing = request;
    try {
      return await request;
    } finally {
      _refreshing = null;
    }
  }

  Future<AccessStatus> _refresh({required bool force}) async {
    final version = _sessionVersion;
    final map = await _channel.invokeMapMethod<String, dynamic>('prepare', {
      'force': force,
    });
    if (version != _sessionVersion || _signingOut) throw _accountChanged();
    if (map == null) throw StateError('Satın alma durumu alınamadı.');
    _setStatus(map);
    _lastRefresh = _refreshClock.elapsed;
    await _readPlanFromStore();
    if (version != _sessionVersion || _signingOut) throw _accountChanged();
    return status;
  }

  Future<void> refreshManually({bool loadProducts = false}) =>
      actions.run(AccessAction.refresh, () async {
        await refresh(force: true);
        if (loadProducts && !status.premium) await loadPackages();
      });

  Future<void> readNativeStatus() async {
    if (_readingStatus || _signingOut || _syncingIdentity != null) return;
    _readingStatus = true;
    final version = _sessionVersion;
    try {
      final map = await _channel.invokeMapMethod<String, dynamic>('status');
      if (map == null || version != _sessionVersion) return;
      _setStatus(map);
    } on MissingPluginException {
      // Display only; the native controller still enforces access.
    } on PlatformException {
      // A display refresh never grants access.
    } finally {
      _readingStatus = false;
    }
  }

  void _setStatus(Map<String, dynamic> map) {
    final before = status;
    status = AccessStatus.fromMap(map);
    _countTrial(before, status);
    if (status.source == 'free_trial' && status.state == 'trial') {
      _countdown ??= Timer.periodic(
        const Duration(seconds: 1),
        (_) => unawaited(readNativeStatus()),
      );
    } else {
      _countdown?.cancel();
      _countdown = null;
    }
    notifyListeners();
  }

  /// Only a change seen while the app runs counts: the state is read again at
  /// every start.
  static void _countTrial(AccessStatus before, AccessStatus after) {
    bool free(AccessStatus status) =>
        status.source == 'free_trial' && status.state == 'trial';
    if (before.state == 'available' && free(after)) {
      UsageStatistics.instance.trialStarted();
    } else if (free(before) && after.state == 'expired') {
      UsageStatistics.instance.trialEnded();
    }
  }

  /// Sign in with Apple is offered only on iPhone.
  static bool get appleSignInAvailable => StorePlatform.apple;

  static AppleAuthProvider _appleProvider() =>
      AppleAuthProvider()..addScope('email');

  Future<void> signIn([
    AccountProvider provider = AccountProvider.google,
  ]) async {
    await initialize();
    final signedOut = user == null;
    if (signedOut) {
      if (provider == AccountProvider.apple) {
        await FirebaseAuth.instance.signInWithProvider(_appleProvider());
      } else {
        final account = await GoogleSignIn.instance.authenticate();
        final token = account.authentication.idToken;
        if (token == null) throw StateError('Google hesabı doğrulanamadı.');
        final credential = GoogleAuthProvider.credential(idToken: token);
        await FirebaseAuth.instance.signInWithCredential(credential);
      }
    }
    await _syncIdentity();
    _lastRefresh = null;
    if (signedOut) await _askStoreForPurchase();
    // Signing out later must not start the search of [findPurchaseOnFirstStart].
    unawaited(_purchaseSearchDone().catchError((Object _) {}));
    notifyListeners();
  }

  bool _purchaseSearched = false;
  bool _searchingPurchase = false;

  /// As if the app was started again.
  @visibleForTesting
  void forgetPurchaseSearch() => _purchaseSearched = false;

  /// After a reinstall nobody is signed in and the phone has a new anonymous
  /// customer: Google Play is asked once per installation for a plan bought
  /// earlier. Only once, and never after an account was signed in: a plan
  /// belongs to one customer, and finding it here takes it from that account.
  /// Without an answer (offline) the next start asks again.
  Future<void> findPurchaseOnFirstStart() async {
    if (StorePlatform.apple || _purchaseSearched || _searchingPurchase) return;
    _searchingPurchase = true;
    try {
      await initialize();
      if (await _channel.invokeMethod<bool>('purchaseSearched') ?? true) {
        _purchaseSearched = true;
        return;
      }
      if (user == null && !await _askStoreForPurchase()) return;
      await _purchaseSearchDone();
    } catch (_) {
      // Best effort, like the search after signing in.
    } finally {
      _searchingPurchase = false;
    }
  }

  Future<void> _purchaseSearchDone() async {
    if (StorePlatform.apple || _purchaseSearched) return;
    await _channel.invokeMethod<void>('purchaseSearchDone');
    _purchaseSearched = true;
  }

  /// A plan bought without signing in belongs to the phone's anonymous
  /// customer, which a reinstall loses: signing in alone does not bring it
  /// back. Ask Google Play once per sign-in when the account has no Premium.
  /// Not on iPhone, where a restore may open the Apple password prompt.
  /// Best effort: "Satın alımları geri yükle" stays for everything else.
  /// True when the store answered, with or without a plan.
  Future<bool> _askStoreForPurchase() async {
    if (StorePlatform.apple) return false;
    final version = _sessionVersion;
    bool changed() => version != _sessionVersion || _signingOut;
    try {
      final premium = (await refresh(force: true)).premium;
      if (changed()) return false;
      if (premium) return true;
      final info = await Purchases.restorePurchases().timeout(
        const Duration(seconds: 15),
      );
      if (changed()) return false;
      // Nothing found is the usual case for a new account: no retries then.
      if (!_premiumEntitlementIds.any(info.entitlements.active.containsKey)) {
        return true;
      }
      await _refreshAfterPurchase(info);
      return true;
    } catch (_) {
      // Signing in succeeded; a failed search must not look like a failure.
      return false;
    }
  }

  Future<AccessStatus> prepareTranslation() async {
    await initialize();
    await _syncIdentity();
    // Eligibility only. Native code commits the trial once Remote Play connects,
    // before OCR starts; Google sign-in and setup do not consume trial time.
    final prepared = await refresh(force: true);
    if (prepared.canPrepareTranslation) return prepared;
    throw StateError(
      'Deneme henüz hazır değil. İnternet bağlantını kontrol edip tekrar dene.',
    );
  }

  Future<void> signOut() async {
    _signingOut = true;
    _clearLocalAccess();
    Object? firstError;
    StackTrace? firstStack;
    // Each layer must be cleared even if another layer's cleanup fails.
    for (final cleanup in <Future<void> Function()>[
      () async {
        await _channel.invokeMethod<void>('clear');
      },
      FirebaseAuth.instance.signOut,
      GoogleSignIn.instance.signOut,
      () async {
        final pending = _syncingIdentity;
        if (pending != null) {
          try {
            await pending;
          } catch (_) {
            // Still remove the SDK identity if a login failed or was canceled.
          }
        }
        if (await Purchases.isConfigured && !await Purchases.isAnonymous) {
          await Purchases.logOut();
        }
      },
    ]) {
      try {
        await cleanup();
      } catch (error, stack) {
        firstError ??= error;
        firstStack ??= stack;
      }
    }
    _identitySynced = false;
    _revenueCatUid = null;
    _signingOut = false;
    status = const AccessStatus('signed_out');
    notifyListeners();
    if (firstError != null) Error.throwWithStackTrace(firstError, firstStack!);
  }

  Future<void> deleteAccount() async {
    await initialize();
    final account = user;
    if (account == null) {
      throw StateError('Hesabını silmek için önce giriş yap.');
    }
    if (_isAppleAccount(account)) {
      // App Store guideline 5.1.1(v): revoke the Apple tokens on deletion.
      // Revocation needs a fresh authorization code, so Apple asks once more.
      final credential = await account.reauthenticateWithProvider(
        _appleProvider(),
      );
      if (user?.uid != account.uid) {
        throw StateError(
          'Oturumun değişti. Hesap silme işlemini yeniden başlat.',
        );
      }
      final code = credential.additionalUserInfo?.authorizationCode;
      if (code == null || code.isEmpty) {
        throw StateError('Apple hesabı doğrulanamadı. Hesabın silinmedi.');
      }
      await FirebaseAuth.instance.revokeTokenWithAuthorizationCode(code);
      await account.delete();
    } else {
      try {
        await account.delete();
      } on FirebaseAuthException catch (error) {
        if (error.code != 'requires-recent-login') rethrow;
        await _reauthenticateForDeletion(account);
        await account.delete();
      }
    }
    try {
      await signOut();
    } catch (_) {
      throw StateError(
        'Uygulamadaki hesabın silindi. Oturum temizliği tamamlanamadı; uygulamayı kapatıp yeniden aç.',
      );
    }
  }

  static bool _isAppleAccount(User account) => account.providerData.any(
    (provider) => provider.providerId == 'apple.com',
  );

  Future<void> _reauthenticateForDeletion(User account) async {
    final googleAccount = await GoogleSignIn.instance.authenticate();
    if (user?.uid != account.uid) {
      throw StateError(
        'Oturumun değişti. Hesap silme işlemini yeniden başlat.',
      );
    }
    for (final provider in account.providerData) {
      if (provider.providerId == 'google.com' &&
          provider.uid != null &&
          provider.uid != googleAccount.id) {
        throw FirebaseAuthException(code: 'user-mismatch');
      }
    }
    final token = googleAccount.authentication.idToken;
    if (token == null) {
      throw StateError('Google hesabı doğrulanamadı. Hesabın silinmedi.');
    }
    await account.reauthenticateWithCredential(
      GoogleAuthProvider.credential(idToken: token),
    );
  }

  Future<void> loadPackages() async {
    await initialize();
    await _syncIdentity();
    final offering = (await Purchases.getOfferings()).current;
    const order = [
      PackageType.weekly,
      PackageType.monthly,
      PackageType.annual,
      PackageType.lifetime,
    ];
    packages =
        (offering?.availablePackages ?? [])
            .where((p) => order.contains(p.packageType))
            .toList()
          ..sort(
            (a, b) => order
                .indexOf(a.packageType)
                .compareTo(order.indexOf(b.packageType)),
          );
    notifyListeners();
  }

  Future<void> purchase(Package package) async {
    final plan = package.packageType.name;
    try {
      await _purchase(package);
      UsageStatistics.instance.planPurchase(plan, 'done');
    } catch (error) {
      final cancelled =
          error is PlatformException &&
          _purchaseErrorCode(error) ==
              PurchasesErrorCode.purchaseCancelledError;
      UsageStatistics.instance.planPurchase(
        plan,
        cancelled ? 'cancelled' : 'failed',
      );
      rethrow;
    }
  }

  Future<void> _purchase(Package package) async {
    await initialize();
    await _syncIdentity();
    final version = _sessionVersion;
    // The app's server-configured trial is separate from store billing. Purchase
    // the base plan explicitly instead of automatically selecting a Play trial.
    // App Store products have no subscription options; the iOS products carry
    // no introductory offer, so the package is bought as is.
    final basePlans =
        package.storeProduct.subscriptionOptions
            ?.where((option) => option.isBasePlan)
            .toList() ??
        <SubscriptionOption>[];
    final lifetime = package.packageType == PackageType.lifetime;
    if (!lifetime && !StorePlatform.apple && basePlans.isEmpty) {
      throw StateError(
        'Abonelik planı yüklenemedi. Paketleri yenileyip tekrar dene.',
      );
    }
    final PurchaseResult result;
    try {
      result = await Purchases.purchase(
        lifetime || StorePlatform.apple
            ? PurchaseParams.package(package)
            : PurchaseParams.subscriptionOption(
                basePlans.first,
                // Weekly to a longer plan (for Dublaj): Google Play replaces the
                // subscription and credits what is left of the week. On the App
                // Store the plans share a group, which upgrades by itself.
                productChangeInfo: status.premium && _premiumProduct != null
                    ? StoreProductChangeInfo(
                        _premiumProduct!,
                        replacementMode: StoreReplacementMode.withTimeProration,
                      )
                    : null,
              ),
      );
    } on PlatformException catch (error) {
      if (version != _sessionVersion || _signingOut) throw _accountChanged();
      if (_purchaseErrorCode(error) !=
          PurchasesErrorCode.productAlreadyPurchasedError) {
        rethrow;
      }
      // The store already owns the product. Reconcile that purchase instead of
      // leaving the user on the paywall with a raw SDK error.
      await _restore();
      return;
    }
    if (version != _sessionVersion || _signingOut) throw _accountChanged();
    _readPlan(result.customerInfo);
    await _refreshAfterPurchase(result.customerInfo);
  }

  void _verifyCustomerInfo(CustomerInfo info) {
    if (info.entitlements.verification == VerificationResult.failed ||
        _premiumEntitlementIds.any(
          (id) =>
              info.entitlements.active[id]?.verification ==
              VerificationResult.failed,
        )) {
      throw StateError(
        'Satın alma yanıtı doğrulanamadı. Satın alımları geri yüklemeyi dene.',
      );
    }
  }

  Future<void> restore() => actions.run(AccessAction.restore, _restore);

  Future<void> _restore() async {
    await initialize();
    await _syncIdentity();
    final version = _sessionVersion;
    final info = await Purchases.restorePurchases();
    if (version != _sessionVersion || _signingOut) throw _accountChanged();
    await _refreshAfterPurchase(info);
  }

  Future<void> _refreshAfterPurchase(CustomerInfo info) async {
    _verifyCustomerInfo(info);
    for (var attempt = 0; attempt < 3; attempt++) {
      if (attempt > 0) await Future<void>.delayed(Duration(seconds: attempt));
      if ((await refresh(force: true)).premium) return;
    }
    if (info.activeSubscriptions.isNotEmpty ||
        info.nonSubscriptionTransactions.isNotEmpty) {
      throw StateError(
        StorePlatform.text(
          'Google Play satın alımın bulundu ancak Premium erişimin doğrulanamadı. '
              'Yeniden ödeme yapma. Satın alımları geri yükle veya destekle iletişime geç.',
          'App Store satın alımın bulundu ancak Premium erişimin doğrulanamadı. '
              'Yeniden ödeme yapma. Satın alımları geri yükle veya destekle iletişime geç.',
        ),
      );
    }
    throw StateError(
      'Aktif satın alma bulunamadı. Ödeme bekliyorsa tamamlandıktan sonra tekrar dene.',
    );
  }

  static PurchasesErrorCode? _purchaseErrorCode(PlatformException error) {
    // The same channel also returns named native errors (ACCESS_*, TRIAL_*).
    // PurchasesErrorHelper assumes a numeric code and throws for those errors.
    final code = int.tryParse(error.code);
    if (code == null || code < 0 || code >= PurchasesErrorCode.values.length) {
      return null;
    }
    return PurchasesErrorCode.values[code];
  }

  static String errorMessage(Object error) {
    if (error is GoogleSignInException) {
      // Credential Manager can report configuration failures as cancellation
      // after account selection, so this must not silently dismiss the action.
      return switch (error.code) {
        GoogleSignInExceptionCode.canceled =>
          'Google girişi tamamlanmadı. İptal etmediysen tekrar dene; '
              'sorun sürerse destekle iletişime geç.',
        GoogleSignInExceptionCode.clientConfigurationError ||
        GoogleSignInExceptionCode.providerConfigurationError =>
          'Google girişi bu sürümde kullanılamıyor. Destekle iletişime geç.',
        _ => 'Google hesabına giriş yapılamadı. Tekrar dene.',
      };
    }
    if (error is FirebaseAuthException) {
      if (const {
        'canceled',
        'web-context-canceled',
        'web-context-cancelled',
      }.contains(error.code)) {
        return '';
      }
      return switch (error.code) {
        'network-request-failed' =>
          'Google hesabı doğrulanamadı. İnternet bağlantını kontrol edip tekrar dene.',
        'user-mismatch' => StorePlatform.text(
          'Uygulamada giriş yaptığın Google hesabını seçerek tekrar dene.',
          'Uygulamada giriş yaptığın hesabı seçerek tekrar dene.',
        ),
        'requires-recent-login' =>
          'Hesabını silmek için yeniden giriş yapıp tekrar dene.',
        // On iPhone the Firebase code is appended for support; the localized
        // text still matches through AppLocalizations.message's "(…)" suffix rule.
        _ => StorePlatform.text(
          'Google hesabı doğrulanamadı. Tekrar giriş yapmayı dene.',
          'Hesabın doğrulanamadı. Tekrar giriş yapmayı dene. (${error.code})',
        ),
      };
    }
    if (error is PlatformException) {
      if (error.code.startsWith('ACCESS_') || error.code.startsWith('TRIAL_')) {
        return error.message ?? 'Erişim durumu alınamadı. Tekrar dene.';
      }
      return switch (_purchaseErrorCode(error)) {
        PurchasesErrorCode.purchaseCancelledError => '',
        PurchasesErrorCode.productAlreadyPurchasedError => StorePlatform.text(
          'Bu satın alım Google Play hesabında zaten aktif. Satın alımları geri yükle.',
          'Bu satın alım App Store hesabında zaten aktif. Satın alımları geri yükle.',
        ),
        PurchasesErrorCode.paymentPendingError => StorePlatform.text(
          'Ödemen Google Play onayı bekliyor. Tamamlandığında erişim durumunu yenile.',
          'Ödemen App Store onayı bekliyor. Tamamlandığında erişim durumunu yenile.',
        ),
        PurchasesErrorCode.networkError ||
        PurchasesErrorCode.offlineConnectionError ||
        PurchasesErrorCode.apiEndpointBlocked =>
          'Satın alma hizmetine bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.',
        PurchasesErrorCode.receiptAlreadyInUseError ||
        PurchasesErrorCode
            .receiptInUseByOtherSubscriberError => StorePlatform.text(
          'Satın alım başka bir hesaba bağlı görünüyor. Satın aldığın Google Play hesabını kontrol et veya destekle iletişime geç.',
          'Satın alım başka bir hesaba bağlı görünüyor. Satın aldığın Apple hesabını kontrol et veya destekle iletişime geç.',
        ),
        PurchasesErrorCode.purchaseNotAllowedError => StorePlatform.text(
          'Google Play bu hesapta satın almaya izin vermiyor. Mağaza hesabını kontrol et.',
          'App Store bu hesapta satın almaya izin vermiyor. Ekran Süresi kısıtlamalarını ve mağaza hesabını kontrol et.',
        ),
        PurchasesErrorCode.configurationError ||
        PurchasesErrorCode.invalidCredentialsError =>
          'Satın alma hizmeti şu anda kullanılamıyor. Destekle iletişime geç.',
        PurchasesErrorCode.signatureVerificationFailed =>
          'Satın alma yanıtı doğrulanamadı. Satın alımları geri yüklemeyi dene.',
        _ => 'İşlem tamamlanamadı. Biraz sonra tekrar dene.',
      };
    }
    if (error is StateError) return error.message.toString();
    return 'Hizmete bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.';
  }
}
