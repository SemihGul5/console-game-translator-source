# Building the source snapshot

## Toolchain

The development checkout used Flutter **3.41.1** (framework revision
`582a0e7c5581dc0ca5f7bfd8662bb8db6f59d536`, Dart **3.11.0**), JDK **17**,
Gradle **8.14**, Android Gradle Plugin **8.11.1**, Kotlin **2.4.21** (also the
Kotlin Multiplatform plugin of `shared/`), Android NDK **28.2.13676358** and CMake
**3.22.1**. Install Android SDK platform 36 and the build tools selected by
Gradle/Flutter. The Android manifest requires API 24+.

The iOS app is built on macOS with Xcode (iOS 26 SDK), CocoaPods **1.16.2** and
Homebrew `cmake ninja protobuf pkg-config`; it requires iOS 15.5+.

The native build also needs Python 3, the Python `protobuf` module, `protoc`,
Perl and GNU Make in PATH. On Windows the existing OpenSSL scripts support
Strawberry Perl and GNU Make and select `no-asm`; keep those scripts intact.

The lockfile pins the Dart packages. Gradle resolves Maven artifacts from Google
and Maven Central; CocoaPods resolves the pods pinned in `ios/Podfile.lock`
(listed in `release/cocoapods-dependencies.json`). SDK/package downloads require
internet access. Native sources listed in `release/native-dependencies.json` are
bundled in this snapshot. See [MODIFICATIONS.md](MODIFICATIONS.md) for the
public-copy-only changes.

## Android debug build

From a clone of this repository, with Flutter and Android SDK configured:

```sh
flutter pub get
flutter build apk --debug
```

On Unix, if necessary, first run `chmod +x android/gradlew`.
Flutter generates `android/local.properties` for the local SDK paths. The Android
build includes the `shared/` Kotlin Multiplatform module from the repository root.
The debug APK is written to `build/app/outputs/flutter-apk/app-debug.apk`. Gradle
can compile without a `google-services.json`; this does not configure the account
or catalog services at runtime.

## TV apps inside the phone app

`assets/tv/samsung-receiver.zip` and `assets/tv/lg-receiver.ipk` are already built from
`samsung_tv/` and `lg_tv/`. After changing those sources, rebuild them:

```sh
powershell -File tool/package_samsung_receiver.ps1
npm install -g @webos-tools/cli && python tool/package_lg_receiver.py
```

`python tool/package_lg_receiver.py --check` compares the LG package with its sources.
Tests: `npm install && npm test` in each of the two folders (Node.js).

## iOS build (macOS)

```sh
flutter pub get
ios/scripts/build-chiaki-ios.sh     # chiaki-native -> ios/ThirdParty/CChiaki.xcframework
ios/scripts/build-shared-ios.sh     # shared/ -> ios/ThirdParty/Shared.xcframework
cd ios && pod install && cd ..
flutter build ios --debug --no-codesign
```

`build-chiaki-ios.sh` downloads OpenSSL 1.1.1w (SHA-256 checked), json-c,
MiniUPnPc and libevent; the same sources are in `third_party/`. Copy
`ios/Runner/Secrets.example.xcconfig` to `ios/Runner/Secrets.xcconfig` and fill in
your own RevenueCat public key and policy URLs. Put your own Firebase
`GoogleService-Info.plist` in `ios/Runner/`; the `App Config` build phase
(`ios/scripts/app_config.sh`) reads it. Set your own team and bundle identifier in
Xcode to sign and install. `ios/scripts/upload-testflight.sh` is the publisher's
upload helper and needs your own App Store Connect API key.

## Your own services

To use accounts, Google/Apple sign-in, App Check, purchases and authenticated
services, configure **your own** Firebase/Google, Apple and RevenueCat projects.
Register the application IDs used by your build and your signing certificates.
Enable the required providers, Firestore rules, App Check configuration and your
own entitlement/catalog services. The publisher's service access is not supplied
by the source license.

Copy `android/access.properties.example` to `android/access.properties` and fill in
your public RevenueCat SDK key and your own published policy URLs. Server API
secrets and signing passwords must never be compiled into application source.
For debug App Check use a token from your own Firebase project in a local,
ignored `android/appcheck-debug.properties`, if needed.

The publisher's service addresses are replaced by placeholders in this copy:

- PSN broker: Android takes `PSN_BROKER_URL` (and optionally `PSN_BROKER_FALLBACK_URL`)
  from the environment, or the Gradle properties `psnBrokerUrl` / `psnBrokerFallbackUrl`;
  on iOS set `PsnBrokerClient.configuredOrigin` and `fallbackOrigin` in
  `ios/Runner/PsnAccount.swift` (`https://YOUR_PSN_BROKER_HOST`).
- Game catalog and dubbing (voice pack) catalog: pass your own services at compile time:

```sh
flutter build apk --debug \
  --dart-define=GAME_CATALOG_URL=https://YOUR_CATALOG_HOST/catalog.json \
  --dart-define=VOICE_CATALOG_BASE_URL=https://YOUR_CATALOG_HOST
```

Any other publisher service address appears as `https://YOUR_SERVICE_HOST`.

The client code contains the service interfaces and request/response handling.
Game translation packs and dubbing voice packs are the publisher's separately
licensed content: they are not part of this source, are served only to the
official app (App Check, account/entitlement checks, per-pack keys held by the
server) and are not licensed for redistribution. Separate deployed backend
services and their data are not copied here. For a fork,
operate compatible services or modify the client. Do not send test traffic,
credentials or attestation debug tokens to the publisher's production services.

## Release build with your own signing key

Configure `android/key.properties` locally with `storeFile`, `storePassword`,
`keyAlias` and `keyPassword` pointing to **your own** keystore. Keep both files out
of Git. The existing release checks require Firebase configuration, a valid
RevenueCat public SDK key, HTTPS policy URLs and a valid broker origin.

```sh
flutter build appbundle --release --build-name=YOUR_VERSION --build-number=YOUR_BUILD_NUMBER
```

The build number/name must match the binary/source release being published.
Rebuilding with different Firebase settings or a different signing key does not
reproduce the publisher's signature. No signing key is required to read, modify or
build the source; use your own key or Apple team to install a modified build. A
differently signed build cannot update an existing signed installation in place.

## Validation

```sh
node tool/verify_source_release.mjs
flutter test
cd android
./gradlew testDebugUnitTest :shared:testDebugUnitTest
```

On macOS the shared engine's iOS tests run with `./gradlew :shared:iosX64Test` from `android/`.

The TLS private keys under `test/fixtures/tv_tls/` and upstream dependency test
keys are isolated, non-production test data. They are not signing credentials or
secrets for any service. Never use test keys in a deployed service.

The OPUS-MT and HPLT model weights and game dictionaries are not embedded in this
source release. Download code, pinned model revisions/hashes and attribution
information are included; the model/data licenses apply separately.
