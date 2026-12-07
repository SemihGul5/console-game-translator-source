#!/bin/zsh
# Builds the Kotlin Multiplatform engine module (shared/) as ios/ThirdParty/Shared.xcframework for Swift
# (`import Shared`). Release slices for iPhone/iPad (arm64) and the Intel simulator (x86_64).
#
# Needs: JDK 17 and the Android SDK (Gradle configures the module's Android target too). Defaults to the
# JDK under ~/Library/Java and the SDK under ~/Library/Android/sdk; set JAVA_HOME/ANDROID_HOME to override.
set -e
cd "${0:A:h}/.."
IOS="$PWD"
ROOT="${IOS:h}"

if [[ -z "$JAVA_HOME" ]]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 17 2>/dev/null || true)
  [[ -n "$JAVA_HOME" ]] || JAVA_HOME=$(ls -d ~/Library/Java/JavaVirtualMachines/*17*/Contents/Home 2>/dev/null | head -1)
fi
[[ -x "$JAVA_HOME/bin/java" ]] || { echo "error: JDK 17 not found (set JAVA_HOME)" >&2; exit 1; }
export JAVA_HOME
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"

(cd "$ROOT/android" && ./gradlew :shared:assembleSharedReleaseXCFramework --console=plain -q)

SRC="$ROOT/build/shared/XCFrameworks/release/Shared.xcframework"
[[ -d "$SRC" ]] || { echo "error: $SRC was not produced" >&2; exit 1; }
rm -rf "$IOS/ThirdParty/Shared.xcframework"
cp -R "$SRC" "$IOS/ThirdParty/Shared.xcframework"
echo "Ready: $IOS/ThirdParty/Shared.xcframework"
