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

Copyright in that material remains with the CouchSubs authors. Comments elsewhere
that mention CouchSubs describe ideas only; no code was taken there.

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
