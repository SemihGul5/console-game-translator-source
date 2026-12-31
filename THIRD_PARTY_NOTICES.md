# Third-party notices

## Chiaki / chiaki-ng

Remote Play code and the Android JNI bindings are derived from
<https://github.com/chiaki-ng/chiaki-ng>; the iOS Swift bridge (`ios/Runner/ChiakiBridge.swift`)
links the same modified core. Copyright remains with the authors and
contributors named in the preserved source-file notices. Imported SPDX identifier:
`LicenseRef-AGPL-3.0-only-OpenSSL`. The full license and OpenSSL additional
permission are in [LICENSE](LICENSE) and `chiaki-native/COPYING`.

The application-specific covered source is offered under those terms. Original
third-party components retain their licenses. The upstream projects are not the
provider of this application's paid services or support. There is no warranty
except as required by applicable law or separately agreed.

## CouchSubs

Some files contain material adapted from CouchSubs
(<https://github.com/yorulmazsinan/couchsubs>, GNU Affero General Public License
v3.0 only, `AGPL-3.0-only`, the same license family as the Chiaki code above):

| File in this repository | CouchSubs source (commit `8e57aa8` unless noted) | Use |
| --- | --- | --- |
| `ios/scripts/build-chiaki-ios.sh` | `scripts/build-chiaki-ios.sh`, `scripts/make-cchiaki-xcframework.sh` | iOS cross-compilation method, adapted |
| `ios/ThirdParty/chiaki-nanopb-prefix.h` | `third-party/patches/chiaki-nanopb-prefix.h` | copied |
| `ios/Runner/VideoOutput.swift` (`AnnexB`, `H264Decoder`) | `remoteplay/Sources/RemotePlay/H264FrameDecoder.swift` | based on, modified |
| `shared/src/commonMain/kotlin/com/abrebostudio/consolegametranslator/ScreenScan.kt` (menu backdrop, tile groups) | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/core/ScreenTextDetector.kt` (commit `545fbbf`) | adapted |
| `shared/src/commonMain/kotlin/com/abrebostudio/consolegametranslator/ScreenMapPanel.kt` | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/core/ScreenTextDetector.kt` (commit `b077ade`) | adapted |
| `android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/xbox/` (all files except `XboxStore.kt` and `XboxRemotePlay.kt`) | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/xbox/` (commit `b077ade`) | Xbox (Beta): copied; `XboxStreamSession.kt`, `XboxTokens.kt`, `XboxFrameAcks.kt` and `XboxSessionHealth.kt` modified |
| `android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/samsungtv/` (all files except `SamsungReceiverPackage.kt`) | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/tv/samsung/`, `couchsubs-android/app/src/main/java/com/couchsubs/mobile/tv/TvStall.kt` (commit `b077ade`) | "Install on Samsung TV from the phone (Beta)": copied, modified |
| `android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/PsnSignInDialog.kt` | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/ui/PsnLoginScreen.kt`, `remoteplay/PsnAccount.kt` (commit `b077ade`) | adapted |
| `android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/SamsungSignInDialog.kt`; texts in `lib/screens/samsung_tv_install_screen.dart` | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/ui/TvInstallScreen.kt` (`SamsungSignIn`), `strings.xml` (`tvinstall_*`) (commit `b077ade`) | adapted |
| `android/app/src/test/kotlin/com/abrebostudio/consolegametranslator/xbox/`, `android/app/src/test/kotlin/com/abrebostudio/consolegametranslator/samsungtv/` (except `SamsungInstallFlowTest.kt`), `android/app/src/test/resources/fixtures/xbox-idle-guard.json` | the tests of the same two folders (commit `b077ade`) | copied, modified |
| `android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/xbox/DeviceNetwork.kt`; waiting for the phone's own network in `XboxSessionMachine.kt`, `XboxStreamSession.kt`, `XboxTokens.kt` and `XboxSessionHealth.kt` | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/core/DeviceNetwork.kt`, `couchsubs-android/app/src/main/java/com/couchsubs/mobile/tv/SenderAddressWatcher.kt` (`homeAddresses`) and the same files in `couchsubs-android/app/src/main/java/com/couchsubs/mobile/xbox/` (commit `926e9911`) | adapted; the PlayStation part was not taken |
| `android/app/src/test/kotlin/com/abrebostudio/consolegametranslator/xbox/DeviceNetworkTest.kt`, `android/app/src/test/resources/fixtures/device-network.json`, `android/app/src/test/kotlin/com/abrebostudio/consolegametranslator/xbox/XboxAccountTest.kt` (two tests) | `DeviceNetworkTest.kt` and its fixture (commit `926e9911`); `XboxFramePipeTest.kt`, `XboxNoPictureAdviceTest.kt` (commit `556cb4d`) | adapted |
| `samsung_tv/receiver.test.cjs` (`TV_PRIVILEGES`) | `scripts/tv-tizen.test.js` (commit `5031881`) | table copied, extended |
| `lg_tv/platform.js`, `lg_tv/viewport.js` | `tv-webos/platform.js` and the viewport script in `tv-webos/index.html` (commit `556cb4d`) | copied, modified |
| `lg_tv/platform.hdmi.test.cjs`, `lg_tv/platform.screensaver.test.cjs`, `lg_tv/platform.stale-reload.test.cjs`, parts of `lg_tv/app.test.cjs` and `lg_tv/browser.test.cjs` | `scripts/tv-webos-hdmi.test.js`, `tv-webos-screensaver.test.js`, `tv-webos-stale-reload.test.js`, `tv-discovery.test.js`, `tv-webos-zoom.test.js`, `test_normalize_ipk.py` (commit `556cb4d`) | copied, modified |
| `android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/lgtv/`, `android/app/src/test/kotlin/com/abrebostudio/consolegametranslator/lgtv/`, `android/app/src/test/resources/lgtv/lg-hd-package.json` | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/tv/lg/`, its tests and `lg-hd-package.json` (commit `556cb4d`) | copied, modified |
| `tool/package_lg_receiver.py` (time stamps) | `scripts/normalize-ipk.py` (commit `556cb4d`) | adapted |
| `lib/screens/lg_tv_install_screen.dart`, `lib/services/lg_tv_install.dart` (steps and error texts) | `couchsubs-android/app/src/main/res/values/strings.xml` (commit `556cb4d`) | based on, rewritten |
| `lib/services/lg_app_keeper.dart`, `test/lg_app_keeper_test.dart` | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/tv/LgKeeper.kt` and its tests (commit `556cb4d`) | ported to Dart, modified |
| `samsung_tv/platform.js`, `samsung_tv/app.js` (finding the phone, noticing the console's input; also in the LG app) and their tests | `tv-tizen/platform.js`, `tv-webos/app.js`, `scripts/tv-tizen.test.js`, `scripts/tv-discovery.test.js`, `scripts/tv-webos-zoom.test.js` (commit `556cb4d`) | adapted |
| `lib/services/samsung_app_keeper.dart`, `lib/services/samsung_remote.dart`, `lib/services/samsung_paired_tv.dart` | `SamsungOpenRule`, `SamsungRemoteRule`, `SamsungSourceSwitch`, `SamsungTvFollow`, `TvSessionLauncher.kt` in `couchsubs-android/app/src/main/java/com/couchsubs/mobile/tv/` (commit `556cb4d`) | ported to Dart, modified |
| `test/fixtures/couchsubs/` | test data of those rules (commit `556cb4d`) | copied |
| `android/app/src/main/kotlin/com/abrebostudio/consolegametranslator/samsungtv/WideScreenPackage.kt`, opening and restarting the TV app in `SamsungInstaller.kt` and `Sdb.kt`, and their tests | `couchsubs-android/app/src/main/java/com/couchsubs/mobile/tv/samsung/` (commit `556cb4d`) | copied, modified |

Copyright in that material remains with the CouchSubs authors. Comments elsewhere
that mention CouchSubs describe ideas only; no code was taken there.

### Projects behind the Xbox and Samsung code

CouchSubs ported parts of these projects, so their notices apply here as well:

| Project | License/notice | Used for |
| --- | --- | --- |
| [xal-node](https://github.com/unknownskl/xal-node), [xbox-webapi](https://github.com/unknownskl/xbox-webapi), [xbox-xcloud-player](https://github.com/unknownskl/xbox-xcloud-player), [Greenlight](https://github.com/unknownskl/greenlight) | MIT, UnknownSKL (Jim Kroon); `LICENSES/existing-notices/Xbox-protocol-projects-MIT.txt` | Microsoft sign-in, console list and home streaming protocol |
| [TizenSdb.Core](https://github.com/PatrickSt1991/tizen-sdb) | MIT, Patrick Stel; `LICENSES/existing-notices/Samsung-install-projects-MIT.txt` | Samsung TV connection (sdb) and package signing |
| [Apps2Samsung](https://github.com/Apps2Samsung/Apps2Samsung) | MIT, Copyright (c) 2025 Patrick Stel (upstream is GPL-3.0-only since 11 November 2026); same file | Samsung sign-in and certificate request flow |

The four Samsung developer CA certificates in `android/app/src/main/resources/samsung-ca/`
come unmodified from Tizen Studio, solely so that the TV app can be signed for the
user's own Samsung TV. They are the property of Samsung Electronics Co., Ltd. and
are not covered by this repository's license.

## Native libraries

| Component | License/notice | Source location |
| --- | --- | --- |
| OpenSSL 1.1.1w | OpenSSL and SSLeay; `LICENSES/existing-notices/OpenSSL.txt` | `third_party/archives/openssl-1.1.1w.tar.gz`; patch/build scripts in `chiaki-native/cmake/` and `ios/scripts/` |
| curl | curl license; `chiaki-native/third-party/curl/COPYING` | `chiaki-native/third-party/curl/` |
| nanopb | zlib; `chiaki-native/third-party/nanopb/LICENSE.txt` | `chiaki-native/third-party/nanopb/` |
| Jerasure / GF-Complete | BSD notices in each `COPYING` | `chiaki-native/third-party/` |
| json-c / MiniUPnPc | MIT / BSD notices in their source | `third_party/native/json-c/`, `third_party/native/miniupnpc/` |
| libevent 2.1.12 (iOS only) | BSD-3-Clause; `LICENSE` in the archive | `third_party/archives/libevent-release-2.1.12-stable.tar.gz` |
| SentencePiece 0.2.0 (Android) | Apache-2.0; source `LICENSE` | `third_party/native/sentencepiece/` |
| CTranslate2 (Android) | MIT; source `LICENSE` | `third_party/native/ctranslate2/` |
| Ruy / spdlog (Android) | Their preserved upstream licenses | CTranslate2 `third_party/ruy/` and `third_party/spdlog/` |
| Oboe 1.10.0 (Android) | Apache-2.0 | <https://github.com/google/oboe/tree/1.10.0> |
| libwebrtc M144, `io.github.webrtc-sdk:android:144.7559.15` (Android, Xbox Beta) | BSD-3-Clause and patent grant; `LICENSES/existing-notices/WebRTC-LICENSE.txt`, `WebRTC-PATENTS.txt`; components in the binary: `WebRTC-third-party.md` | <https://github.com/webrtc-sdk/webrtc/tree/30d5e63ae91da483e06577b5c35ee91cc5e5c3db>, packaging <https://github.com/webrtc-sdk/android/tree/v144.7559.15> |
| LiteRT 1.4.2 (Android) | Apache-2.0 and bundled notices | <https://github.com/google-ai-edge/LiteRT> |
| Android NDK libc++ | LLVM notice | `LICENSES/existing-notices/LLVM-libcxx.txt` |
| Kotlin standard library / Kotlin/Native runtime | Apache-2.0 | <https://github.com/JetBrains/kotlin> |

The native revision inventory is in `release/native-dependencies.json`. SDK and
Maven dependencies remain declared in Gradle; their distribution terms must also
be honored. Presence in this table does not override any component's license.

## Flutter and packages

Flutter is BSD-3-Clause licensed; see `LICENSES/Flutter-LICENSE.txt`. Exact Pub
versions are in `pubspec.lock`. License/notice copies for resolved packages are in
`LICENSES/pub/`, indexed in `release/pub-dependencies.json`. RevenueCat notices
are also retained in `LICENSES/existing-notices/`.

Resolved Pub package sources are bundled in `third_party/pub/`; available exact
Maven source JARs are in `third_party/maven-sources/`. The resolved Maven license
inventory is `release/maven-dependencies.json`; extracted artifact notices are in
`LICENSES/maven/`. Some Google Play/Billing/identity/Firebase dependencies also
declare restricted Google/Android SDK terms. They require review alongside ML
Kit; see `release/SDK-REVIEW.tr.md`. Unknown/missing POM metadata is not a license grant.

Added since that inventory was reviewed (app 1.4.4), not in `third_party/maven-sources/`:

- libwebrtc, see "Native libraries".
- `com.google.firebase:firebase-messaging:26.0.1` for new game notifications, with
  `firebase-installations`, `firebase-datatransport` and the
  `com.google.android.datatransport` 5.0.0 modules: Apache-2.0,
  <https://github.com/firebase/firebase-android-sdk>. The small
  `firebase-iid-interop` and `firebase-measurement-connector` interfaces and Google Play
  services (`play-services-cloud-messaging`, `play-services-stats`) are under the
  Android SDK license.
- `androidx.documentfile`, `androidx.legacy:legacy-support-core-utils` and
  `androidx.print` 1.0.0: Apache-2.0, <https://android.googlesource.com/platform/frameworks/support>.
- `com.google.android.play:review:2.0.2` with `core-common:2.0.4` (app 1.5.0, the store
  rating window): closed-source, no source JAR is published;
  [Play Core SDK terms](https://developer.android.com/guide/playcore/license). It also
  uses Google Play services (`play-services-basement`, `play-services-tasks`).
- `com.github.mwiede:jsch:0.2.25` (app 1.5.2, SSH for installing the LG TV app), with the
  JZlib and jBCrypt code it contains: BSD and ISC licenses in
  `LICENSES/existing-notices/JSch-LICENSES.txt`; source <https://github.com/mwiede/jsch/tree/jsch-0.2.25>.
- Usage statistics and crash reports (app 1.5.5, Android only, off until the user allows them):
  `com.google.firebase:firebase-crashlytics:21.0.1`, `firebase-crashlytics-ndk:21.0.1`,
  `firebase-sessions:4.0.1`, `firebase-config-interop:17.0.0`, `firebase-installations-interop:18.0.0`
  and the build plugin `firebase-crashlytics-gradle:3.0.8`: Apache-2.0,
  <https://github.com/firebase/firebase-android-sdk>. Notices for the code inside them (Crashpad, Tape, Dagger) are in
  `LICENSES/existing-notices/Firebase-Crashlytics-third-party.txt`.
  `com.google.firebase:firebase-analytics:24.0.0` and the `play-services-measurement` 24.0.0 modules
  are closed-source, under the Android SDK license; no source JAR is published.
  `androidx.privacysandbox.ads:ads-adservices` and `ads-adservices-java` 1.1.0-beta11: Apache-2.0,
  <https://android.googlesource.com/platform/frameworks/support>.
- Tests only, not in the app: Bouncy Castle `bcpkix-jdk18on` 1.78.1 (MIT), Apache
  Santuario `xmlsec` 3.0.4 (Apache-2.0) and Apache MINA SSHD `sshd-core` 2.14.0 (Apache-2.0).

## LG Connect SDK registration manifest

`lib/services/lg_connect_manifest.dart` contains LG's public test manifest (signed
block and signature) from the [Connect SDK](https://github.com/ConnectSDK/Connect-SDK-Android-Core),
Apache-2.0, used only when an LG TV refuses the unsigned pairing request.

## iOS pods

The iOS build uses the CocoaPods versions pinned in `ios/Podfile.lock`, listed in
`release/cocoapods-dependencies.json`. Open-source pods (Firebase iOS SDK, gRPC,
BoringSSL-GRPC, abseil, leveldb, nanopb, GoogleSignIn, AppAuth, GTMAppAuth,
GTMSessionFetcher, GoogleUtilities, GoogleDataTransport, Promises, RevenueCat,
PurchasesHybridCommon, SSZipArchive) are available from their upstream repositories
at those versions under their own licenses (mostly Apache-2.0, BSD or MIT). The
Flutter plugin pods are built from the Pub sources in `third_party/pub/`.

## Google ML Kit — unresolved combined-distribution permission

The Android build includes `com.google.mlkit:text-recognition:16.0.1` and
`com.google.mlkit:translate:17.0.3`; the iOS build includes the `GoogleMLKit/Translate`
9.0.0 pods (`MLKitTranslate`, `MLKitNaturalLanguage`, `MLKitCommon`). These are
closed-source binaries whose APIs/related software are subject to
[ML Kit terms](https://developers.google.com/ml-kit/terms) and
[Google API terms](https://developers.google.com/terms), not an AGPL permission
created by this repository. Public sample-code licenses do not establish the
license of the binary SDKs or models. The Chiaki license grants an OpenSSL
additional permission; no ML Kit-specific permission has been verified.

This is an outstanding compatibility/redistribution question for the combined
binary. Source publication alone is not a resolution. Before binary distribution,
establish an applicable permission/license basis with the relevant rightsholders,
or use a compatible implementation in a separately reviewed release. On iOS, text
is read with Apple's Vision framework (part of the operating system).

## Models, font and data

The downloadable HPLT English-to-Turkish model (Android only) is derived from
[HPLT/translate-en-tr-v2.0-hplt_opus](https://huggingface.co/HPLT/translate-en-tr-v2.0-hplt_opus)
and [WindyTranslate/translate-windy-hplt-en-tr](https://huggingface.co/WindyTranslate/translate-windy-hplt-en-tr).
It is quantized to INT8 and repackaged for CTranslate2. Attribution is to HPLT for
the original model and WindyTranslate for conversion; license CC-BY-4.0, copied in
`LICENSES/existing-notices/CC-BY-4.0.txt`. Pinned revision/hashes are recorded in
`HpltModelCatalog.kt`. Other downloadable model metadata is in the corresponding
catalog code and `LICENSES/existing-notices/opus-models.json`.

Inter font is by the Inter Project authors and licensed under SIL Open Font
License 1.1; see `LICENSES/Inter-OFL.txt`. Test font/profile fixtures contain no
game translations. Separately downloaded dictionaries, game artwork and other
third-party content require their own applicable permissions/attribution and are
not part of this repository.
