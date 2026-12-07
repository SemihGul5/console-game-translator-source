#!/bin/zsh
# Builds our chiaki-native (the same source the Android app compiles) as a static library for iPhone/iPad
# (iphoneos arm64) and packs it as ios/ThirdParty/CChiaki.xcframework, importable from Swift as `CChiaki`.
#
# Method from CouchSubs scripts/build-chiaki-ios.sh and make-cchiaki-xcframework.sh (commit 8e57aa8), adapted:
# source is our chiaki-native/ (copied to a work folder, never modified, no patches), options and dependency
# versions follow android/app/build.gradle.kts and chiaki-native/cmake/*ExternalProject.cmake. See
# docs/couchsubs-alinanlar.md.
#
# Needs: Xcode, Homebrew cmake ninja protobuf pkg-config, internet (source archives, pip protobuf).
# Settings: JOBS (parallel jobs, default 4).
set -e
cd "${0:A:h}/.."

IOS="$PWD"
ROOT="${IOS:h}"
SRC="$ROOT/chiaki-native"
OUT="$IOS/ThirdParty"
WORK="$OUT/build"
VENV="$WORK/venv"
JOBS="${JOBS:-4}"
SDK=iphoneos
# chiaki-native forces CMAKE_OSX_DEPLOYMENT_TARGET for APPLE; dependencies use the same floor.
MIN="12.0"
# Same versions as Android (chiaki-native/cmake/*ExternalProject.cmake). libevent is only needed off Android.
OPENSSL_VERSION="1.1.1w"
OPENSSL_SHA256="cf3098950cb4d853ad95c0841f1f9c6d3dc102dccfcacd521d93925208b76ac8"
JSONC_TAG="json-c-0.17-20230812"
MINIUPNPC_TAG="miniupnpc_2_2_8"
LIBEVENT_TAG="release-2.1.12-stable"
# chiaki's nanopb symbols get a chiaki_nanopb_ prefix so they don't clash with Firebase's nanopb 0.3.
NANOPB_PREFIX="$OUT/chiaki-nanopb-prefix.h"

export DEVELOPER_DIR="${DEVELOPER_DIR:-$(xcode-select -p)}"
PROTOC="${PROTOC:-$(command -v protoc)}"
for tool in cmake ninja pkg-config; do
  command -v $tool >/dev/null || { echo "error: $tool not found (brew install cmake ninja protobuf pkg-config)" >&2; exit 1; }
done
[[ -x "$PROTOC" ]] || { echo "error: protoc not found (brew install protobuf)" >&2; exit 1; }
[[ -f "$SRC/lib/CMakeLists.txt" ]] || { echo "error: chiaki-native not found at $SRC" >&2; exit 1; }

# nanopb's generator needs the Python protobuf package; keep it out of the system Python. grpcio-tools brings a
# protoc matching that package: Homebrew's newer protoc writes code the macOS Python 3.9 protobuf cannot load.
if [[ ! -x "$VENV/bin/python3" ]] || ! "$VENV/bin/python3" -c "import grpc_tools.protoc" 2>/dev/null; then
  python3 -m venv "$VENV"
  "$VENV/bin/pip" install --quiet --disable-pip-version-check protobuf grpcio-tools
fi

mkdir -p "$WORK/archives"
fetch() {
  local name=$1 url=$2 dir=$3 sha=$4
  [[ -d "$WORK/archives/$name" ]] && return
  local file="$WORK/archives/$name.tar.gz"
  curl -fsSL --retry 3 -o "$file" "$url"
  if [[ -n "$sha" ]]; then
    echo "$sha  $file" | shasum -a 256 -c - >/dev/null || { echo "error: $name checksum mismatch" >&2; rm -f "$file"; exit 1; }
  fi
  tar -xzf "$file" -C "$WORK/archives"
  mv "$WORK/archives/$dir" "$WORK/archives/$name"
  rm -f "$file"
}
fetch openssl "https://www.openssl.org/source/openssl-$OPENSSL_VERSION.tar.gz" "openssl-$OPENSSL_VERSION" "$OPENSSL_SHA256"
fetch json-c "https://codeload.github.com/json-c/json-c/tar.gz/refs/tags/$JSONC_TAG" "json-c-$JSONC_TAG"
fetch miniupnp "https://codeload.github.com/miniupnp/miniupnp/tar.gz/refs/tags/$MINIUPNPC_TAG" "miniupnp-$MINIUPNPC_TAG"
fetch libevent "https://codeload.github.com/libevent/libevent/tar.gz/refs/tags/$LIBEVENT_TAG" "libevent-$LIBEVENT_TAG"

# A copy of the source tree; builds never write into chiaki-native/.
rsync -a --delete --exclude .git --exclude /android --exclude /gui --exclude /switch "$SRC/" "$WORK/chiaki-src/"

B="$WORK/$SDK"
PREFIX="$B/prefix"
SYSROOT="$(xcrun --sdk $SDK --show-sdk-path)"
rm -rf "$B/chiaki" "$B"/build-*(N)
mkdir -p "$B/openssl" "$PREFIX"

# OpenSSL: libraries only (libcrypto is what chiaki uses), no shared library, no tests.
if [[ ! -f "$B/openssl/.done-$OPENSSL_VERSION" ]]; then
  (cd "$B/openssl" && "$WORK/archives/openssl/Configure" ios64-xcrun no-shared no-tests no-async \
     --prefix="$PREFIX" --libdir=lib "-mios-version-min=$MIN" >/dev/null \
   && make -s -j"$JOBS" build_libs >/dev/null && make -s install_dev >/dev/null && touch ".done-$OPENSSL_VERSION")
fi

# Only this prefix and the iOS SDK are searched, never Homebrew's macOS libraries.
common=(-G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_SYSTEM_NAME=iOS -DCMAKE_OSX_SYSROOT="$SYSROOT"
        -DCMAKE_OSX_ARCHITECTURES=arm64 -DCMAKE_OSX_DEPLOYMENT_TARGET=$MIN -DCMAKE_INSTALL_PREFIX="$PREFIX"
        -DCMAKE_PREFIX_PATH="$PREFIX" -DCMAKE_FIND_ROOT_PATH="$PREFIX;$SYSROOT"
        -DCMAKE_FIND_ROOT_PATH_MODE_PROGRAM=NEVER -DCMAKE_FIND_ROOT_PATH_MODE_LIBRARY=BOTH
        -DCMAKE_FIND_ROOT_PATH_MODE_INCLUDE=BOTH -DCMAKE_FIND_ROOT_PATH_MODE_PACKAGE=BOTH
        -DCMAKE_IGNORE_PREFIX_PATH="/opt/homebrew;/usr/local" -DCMAKE_POLICY_VERSION_MINIMUM=3.5
        -DBUILD_SHARED_LIBS=OFF)
dep() {
  local name=$1 src=$2; shift 2
  cmake -S "$src" -B "$B/build-$name" "${common[@]}" "$@" >/dev/null
  cmake --build "$B/build-$name" --target install --parallel "$JOBS" >/dev/null
}
dep json-c "$WORK/archives/json-c" -DBUILD_TESTING=OFF -DBUILD_APPS=OFF -DDISABLE_EXTRA_LIBS=ON -DBUILD_STATIC_LIBS=ON
dep miniupnpc "$WORK/archives/miniupnp/miniupnpc" -DUPNPC_BUILD_STATIC=ON -DUPNPC_BUILD_SHARED=OFF \
  -DUPNPC_BUILD_TESTS=OFF -DUPNPC_BUILD_SAMPLE=OFF
# pipe2 is visible in the SDK but missing at runtime on older iOS; use pipe().
dep libevent "$WORK/archives/libevent" -DEVENT__LIBRARY_TYPE=STATIC -DEVENT__DISABLE_OPENSSL=ON \
  -DEVENT__DISABLE_MBEDTLS=ON -DEVENT__DISABLE_TESTS=ON -DEVENT__DISABLE_SAMPLES=ON \
  -DEVENT__DISABLE_BENCHMARK=ON -DEVENT__DISABLE_REGRESS=ON -DEVENT__HAVE_PIPE2=0

export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_PATH=""

# Options as android/app/build.gradle.kts: no GUI, CLI, tests, FFmpeg, Opus, Setsu, Steam parts.
cmake -S "$WORK/chiaki-src" -B "$B/chiaki" "${common[@]}" \
  -DOPENSSL_ROOT_DIR="$PREFIX" -DOPENSSL_USE_STATIC_LIBS=ON -DPROTOC="$PROTOC" \
  -DPython3_EXECUTABLE="$VENV/bin/python3" -DPYTHON_EXECUTABLE="$VENV/bin/python3" \
  -DCHIAKI_ENABLE_TESTS=OFF -DCHIAKI_ENABLE_CLI=OFF -DCHIAKI_ENABLE_GUI=OFF -DCHIAKI_ENABLE_SETSU=OFF \
  -DCHIAKI_ENABLE_FFMPEG_DECODER=OFF -DCHIAKI_ENABLE_PI_DECODER=OFF -DCHIAKI_LIB_ENABLE_OPUS=OFF \
  -DCHIAKI_ENABLE_SPEEX=OFF -DCHIAKI_ENABLE_STEAM_SHORTCUT=OFF -DCHIAKI_ENABLE_STEAMDECK_NATIVE=OFF \
  -DCHIAKI_ENABLE_BOREALIS=OFF \
  -DUSE_NGHTTP2=OFF -DUSE_LIBIDN2=OFF -DCURL_ZSTD=OFF -DCURL_BROTLI=OFF -DCURL_USE_LIBPSL=OFF \
  -DCURL_USE_LIBSSH2=OFF -DUSE_LIBRTMP=OFF -DCURL_DISABLE_LDAP=ON -DCURL_USE_OPENSSL=ON \
  -DCMAKE_C_FLAGS="-include $NANOPB_PREFIX" >/dev/null
cmake --build "$B/chiaki" --target chiaki-lib --parallel "$JOBS" >/dev/null

SLICE="$B/slice"
rm -rf "$SLICE"
mkdir -p "$SLICE/include" "$SLICE/lib"
cp -R "$WORK/chiaki-src/lib/include/chiaki" "$SLICE/include/"
cp -R "$B/chiaki/lib/include/chiaki/"* "$SLICE/include/chiaki/" 2>/dev/null || true
find "$B/chiaki" -name "*.a" -exec cp {} "$SLICE/lib/" \;
cp "$PREFIX"/lib/{libcrypto,libssl,libjson-c,libevent,libminiupnpc}.a "$SLICE/lib/"

# No unprefixed nanopb symbol may remain, or Firebase's nanopb would be linked in its place.
for lib in "$SLICE/lib/libprotobuf-nanopb.a" "$SLICE/lib/libchiaki.a"; do
  left=$(nm -g "$lib" 2>/dev/null | grep -E ' _pb_[a-z0-9_]+$' | sort -u || true)
  [[ -z "$left" ]] || { echo "error: ${lib:t} has unprefixed nanopb symbols (update chiaki-nanopb-prefix.h):\n$left" >&2; exit 1; }
done
nm -g "$SLICE/lib/libchiaki.a" | grep -q ' _chiaki_nanopb_encode$' || { echo "error: _chiaki_nanopb_encode missing" >&2; exit 1; }
# Every archive must be built for iOS devices (LC_BUILD_VERSION platform 2).
for lib in "$SLICE"/lib/*.a; do
  platforms=$(otool -l "$lib" | awk '/platform/ {print $2}' | sort -u | tr '\n' ' ')
  [[ "$platforms" == "2 " ]] || { echo "error: ${lib:t} built for platform '$platforms', expected 2 (iOS)" >&2; exit 1; }
done

# One static library + headers + module map, so Swift can `import CChiaki`.
STAGE="$WORK/xcframework-stage"
rm -rf "$STAGE"
mkdir -p "$STAGE/include"
libtool -static -o "$STAGE/libCChiaki.a" "$SLICE"/lib/*.a 2>/dev/null
cp -R "$SLICE/include/chiaki" "$STAGE/include/"
{
  echo '#include <stdbool.h>'
  for h in common log session regist discovery discoveryservice controller video; do echo "#include \"chiaki/$h.h\""; done
} > "$STAGE/include/CChiaki.h"
cat > "$STAGE/include/module.modulemap" <<'MAP'
module CChiaki {
  umbrella header "CChiaki.h"
  export *
}
MAP
rm -rf "$OUT/CChiaki.xcframework"
xcodebuild -create-xcframework -library "$STAGE/libCChiaki.a" -headers "$STAGE/include" \
  -output "$OUT/CChiaki.xcframework" >/dev/null
rm -rf "$STAGE"
echo "Ready: $OUT/CChiaki.xcframework"
