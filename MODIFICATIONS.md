# Modifications and provenance

The imported Chiaki core identifies itself as 1.10.0. This is a modified source
tree, not a claim that every file is pristine upstream v1.10.0. The upstream
license copy matches `chiaki-ng/v1.10.0/COPYING`, SHA-256
`fff3acb5eddbde97746cc1ad2082a1e95f50c2315a8748b26b8a81a499d8d216`.
Original file headers and third-party notices remain in place.

Application integration/modifications present in the snapshot include:

- Android CMake integration and JNI bindings for Remote Play, audio and video.
- iOS build of the same chiaki core as a static XCFramework (`ios/scripts/build-chiaki-ios.sh`),
  with chiaki's nanopb symbols prefixed so they do not clash with Firebase's nanopb.
- Swift Remote Play bridge, VideoToolbox decoding, Apple Vision OCR, Picture in
  Picture background mode and TV app installation over ADB on iOS.
- A Kotlin Multiplatform module (`shared/`) holding the OCR decision, game memory and
  cloud translation code used by both Android and iOS.
- Windows OpenSSL path detection/install patches, a host-aware PATH separator and
  Android 16 KB page-size linking.
- Kotlin console discovery, registration, session control, credentials storage and lifecycle.
- Frame capture, on-device OCR/translation and subtitle rendering/TV delivery.
- Flutter screens, preferences, account/access integration and game dictionary loading.
- Safe sentence alignment, OCR matching indexes and bounded prepared-game caching.
- SentencePiece/CTranslate2 JNI integration and pinned downloadable model metadata (Android).
- Xbox home streaming (Beta) over libwebrtc and Samsung TV installation from the phone
  (Beta) on Android, adapted from CouchSubs; see THIRD_PARTY_NOTICES.md.
- An LG webOS TV app (Beta, `lg_tv/`) that shows the console's HDMI input with the subtitles
  on it, its installation from the Android phone, and Samsung/LG TV apps that find the
  phone and are reopened by it; partly adapted from CouchSubs.
- An Android-specific CTranslate2 thread-pool guard excluding `pthread_setaffinity_np`.

These are changes by the application project, not endorsements by upstream authors.

## Changes made only in this public copy

1. Add source-publication documentation, license copies, notices and integrity tools.
2. Supply OpenSSL's original, hash-verified source archive, the libevent 2.1.12
   archive used by the iOS build, and source snapshots of SentencePiece, CTranslate2
   (with the enabled Ruy/spdlog submodules), json-c and MiniUPnPc.
   The existing Android thread-pool guard is reapplied by CMake when configuring;
   the bundled CTranslate2 file is retained in its copied pre-configuration form.
3. Select those bundled native snapshots in the copied CMake configuration. The
   OpenSSL archive hash and the existing patch/build steps are retained.
4. Replace the publisher's service addresses with placeholders: the PSN broker in
   `android/gradle.properties` and `ios/Runner/PsnAccount.swift`, and the default game
   catalog address in `lib/services/game_translation_catalog.dart` (BUILDING.md).
5. Add ignore rules and configuration examples. Production configuration and
   credentials are excluded, rather than replaced in the private working app.

Other application Dart/Kotlin/Java/Swift/C/C++ sources and packaged app assets are
copied without edits. `release/snapshot-files.json` records the copied file hashes.
`release/public-copy-changes.json` records each public-copy-only file change with
its original and public hashes. `release/SHA256SUMS` inventories the prepared
public files, excluding its own generated inventory and validation reports.

No private Git history is included. No private development file is modified by
this preparation. A source tag for a real store release must be updated to match
that release's exact code; this working-tree snapshot does not retroactively
describe previously built binaries.


Manual source refresh: 2026-12-30, version 1.5.3+43.
See release/source-sync.json for the changes relative to the reviewed seed.

Current Turkish display name: Oyun Çevirmeni.
Google Play: https://play.google.com/store/apps/details?id=com.abrebostudio.consolegametranslator
