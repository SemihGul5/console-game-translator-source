#!/bin/zsh
# Builds the App Store IPA and uploads it to App Store Connect / TestFlight (stage 6d, docs/ios/durum.md).
# Needs the App Store Connect API key on this Mac (never in the repo):
#   ~/.appstoreconnect/private_keys/AuthKey_<KEY_ID>.p8
#   ~/.appstoreconnect/upload.env with ASC_KEY_ID and ASC_ISSUER_ID
# The build number comes from pubspec.yaml (version: x.y.z+BUILD); raise it before each upload.
set -euo pipefail
cd "$(dirname "$0")/../.."
source ~/.appstoreconnect/upload.env
rm -rf build/ios/archive build/ios/ipa
flutter build ipa --release
git checkout -- pubspec.lock 2>/dev/null || true
ipa=(build/ios/ipa/*.ipa)
xcrun altool --upload-app --type ios -f "${ipa[1]}" --apiKey "$ASC_KEY_ID" --apiIssuer "$ASC_ISSUER_ID" --output-format normal
