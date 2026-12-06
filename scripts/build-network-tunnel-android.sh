#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/pns-network-native"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}"
if [[ -z "$NDK" || ! -x "$NDK/ndk-build" ]]; then
  if [[ -n "${ANDROID_HOME:-}" ]] && compgen -G "$ANDROID_HOME/ndk/*/ndk-build" >/dev/null; then
    NDK="$(dirname "$(find "$ANDROID_HOME/ndk" -mindepth 2 -maxdepth 2 -name ndk-build -type f | sort -V | tail -n1)")"
  else
    command -v sdkmanager >/dev/null || { echo "Android sdkmanager/NDK unavailable" >&2; exit 1; }
    yes | sdkmanager --licenses >/dev/null
    sdkmanager --install "ndk;27.2.12479018"
    NDK="$ANDROID_HOME/ndk/27.2.12479018"
  fi
fi
test -x "$NDK/ndk-build" || { echo "ndk-build not found under $NDK" >&2; exit 1; }

mkdir -p "$WORK"
clone_pinned() {
  local repo="$1" tag="$2" sha="$3" dir="$4"
  if [[ ! -d "$dir/.git" ]]; then
    git clone --recursive --depth 1 --branch "$tag" "https://github.com/heiher/$repo.git" "$dir"
  else
    git -C "$dir" fetch --depth 1 origin "refs/tags/$tag"
    git -C "$dir" checkout --detach "$sha"
    git -C "$dir" submodule update --init --recursive
  fi
  git -C "$dir" checkout --detach "$sha"
  git -C "$dir" submodule update --init --recursive
  test "$(git -C "$dir" rev-parse HEAD)" = "$sha"
}

TUNNEL="$WORK/hev-socks5-tunnel"
SERVER="$WORK/hev-socks5-server"
clone_pinned "hev-socks5-tunnel" "2.20.0" "75dbc1e9ace6c70d3d1b94df7c283efe1de7effc" "$TUNNEL"
clone_pinned "hev-socks5-server" "2.14.0" "c99cc444098608f2b903cb5c450f9d86c5635220" "$SERVER"

# Apply the bounded in-memory packet tap; no PCAP or raw packet file is written.
cp "$ROOT/third_party/network-native/pns-packet-tap.c" "$TUNNEL/src/"
cp "$ROOT/third_party/network-native/pns-packet-tap.h" "$TUNNEL/src/"
python3 "$ROOT/scripts/patch-hev-packet-tap.py" "$TUNNEL"

"$NDK/ndk-build" -C "$TUNNEL" NDK_PROJECT_PATH="$TUNNEL" APP_BUILD_SCRIPT="$TUNNEL/Android.mk" NDK_APPLICATION_MK="$TUNNEL/Application.mk" APP_ABI=arm64-v8a APP_PLATFORM=android-29 NDK_LIBS_OUT="$WORK/tunnel-libs" NDK_OUT="$WORK/tunnel-obj" V=1
"$NDK/ndk-build" -C "$SERVER" NDK_PROJECT_PATH="$SERVER" APP_BUILD_SCRIPT="$SERVER/Android.mk" NDK_APPLICATION_MK="$SERVER/Application.mk" APP_ABI=arm64-v8a APP_PLATFORM=android-29 NDK_LIBS_OUT="$WORK/server-libs" NDK_OUT="$WORK/server-obj" APP_CFLAGS="-O3 -DPKGNAME=com/psurvival/worker/nativebridge -DCLSNAME=PnsSocks5Server" V=1

DEST="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$DEST"
cp "$WORK/tunnel-libs/arm64-v8a/libhev-socks5-tunnel.so" "$DEST/"
cp "$WORK/server-libs/arm64-v8a/libhev-socks5-server.so" "$DEST/"
for lib in "$DEST/libhev-socks5-tunnel.so" "$DEST/libhev-socks5-server.so"; do
  test -s "$lib"
  file "$lib"
done
echo "Pinned native tunnel and local SOCKS5 server built for arm64-v8a."
