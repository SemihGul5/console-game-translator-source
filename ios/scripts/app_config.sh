#!/bin/sh
# Xcode build phase. Copies the git-ignored GoogleService-Info.plist into the app,
# registers its REVERSED_CLIENT_ID as the Google Sign-In URL scheme and checks the
# RevenueCat key from Runner/Secrets.xcconfig (iOS counterpart of android/access.properties).
set -eu
PB=/usr/libexec/PlistBuddy
SRC="${SRCROOT}/Runner/GoogleService-Info.plist"
if [ ! -f "$SRC" ]; then
  echo "error: ios/Runner/GoogleService-Info.plist yok. Firebase konsolundan iOS uygulamasının dosyasını indirip buraya koy (docs/ios/asama-1-hazirlik.md, C)."
  exit 1
fi
BUNDLE_ID=$($PB -c "Print :BUNDLE_ID" "$SRC" 2>/dev/null || true)
if [ "$BUNDLE_ID" != "$PRODUCT_BUNDLE_IDENTIFIER" ]; then
  echo "error: GoogleService-Info.plist başka bir uygulamaya ait (BUNDLE_ID=$BUNDLE_ID, beklenen $PRODUCT_BUNDLE_IDENTIFIER)."
  exit 1
fi
REVERSED=$($PB -c "Print :REVERSED_CLIENT_ID" "$SRC" 2>/dev/null || true)
if [ -z "$REVERSED" ]; then
  echo "error: GoogleService-Info.plist içinde REVERSED_CLIENT_ID yok. Firebase'de Google girişini açıp dosyayı yeniden indir."
  exit 1
fi
case "${REVENUECAT_PUBLIC_KEY:-}" in
  appl_*REPLACE*|"") MISSING_KEY=1 ;;
  appl_*) MISSING_KEY=0 ;;
  *) MISSING_KEY=1 ;;
esac
if [ "$MISSING_KEY" = 1 ]; then
  if [ "$CONFIGURATION" = "Release" ]; then
    echo "error: ios/Runner/Secrets.xcconfig içinde REVENUECAT_PUBLIC_KEY (appl_…) yok."
    exit 1
  fi
  echo "warning: REVENUECAT_PUBLIC_KEY ayarlı değil; satın alma ekranı açılmaz."
fi

cp "$SRC" "${TARGET_BUILD_DIR}/${UNLOCALIZED_RESOURCES_FOLDER_PATH}/GoogleService-Info.plist"
PLIST="${TARGET_BUILD_DIR}/${INFOPLIST_PATH}"
# Runner/Info.plist declares no URL types of its own; this is the only one.
$PB -c "Delete :CFBundleURLTypes" "$PLIST" >/dev/null 2>&1 || true
$PB -c "Add :CFBundleURLTypes array" \
    -c "Add :CFBundleURLTypes:0 dict" \
    -c "Add :CFBundleURLTypes:0:CFBundleTypeRole string Editor" \
    -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes array" \
    -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes:0 string $REVERSED" "$PLIST"
