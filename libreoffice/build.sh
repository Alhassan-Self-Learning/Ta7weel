#!/usr/bin/env bash
# Builds LibreOffice for one kind of Android processor. See README.md.
# Usage: build.sh <work folder> <arm64-v8a|x86_64> [seconds it may take]
# Exits with 124 when the time ran out. Run it again to go on.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
. "$here/versions.env"

work=$(mkdir -p "${1:?folder missing}" && cd "$1" && pwd)
abi=${2:?processor missing}
seconds=${3:-0}
started=$(date +%s)

case "$abi" in
  arm64-v8a) distro=LibreOfficeAndroidAarch64 ;;
  x86_64) distro=LibreOfficeAndroidX86_64 ;;
  *) echo "Unknown processor: $abi" >&2; exit 2 ;;
esac

sdk=${ANDROID_HOME:?ANDROID_HOME must name the Android SDK}
ndk="$sdk/ndk/$ANDROID_NDK_VERSION"
[ -d "$ndk" ] || { echo "NDK $ANDROID_NDK_VERSION is missing" >&2; exit 2; }

source="$work/source"
logs="$work/logs"
mkdir -p "$logs" "$work/downloads"
export CCACHE_DIR="$work/ccache" CCACHE_BASEDIR="$work" CCACHE_COMPILERCHECK=content CCACHE_MAXSIZE=2G

run() { # Keeps the output in a file, and shows the end of it when something fails.
  local log="$logs/$1.log"
  shift
  "$@" > "$log" 2>&1 || { local code=$?; tail -n 80 "$log"; return "$code"; }
}

if [ ! -f "$source/.ready" ]; then
  echo "Fetching $LO_TAG"
  rm -rf "$source"
  git init -q "$source"
  git -C "$source" fetch -q --depth 1 "$LO_SOURCE" "$LO_COMMIT"
  git -C "$source" checkout -q --detach "$LO_COMMIT"
  for patch in "$here"/patches/*.patch; do
    git -C "$source" apply "$patch"
  done
  touch "$source/.ready"
fi

cd "$source"
if [ ! -f config_host.mk ]; then
  echo "Configuring"
  {
    grep -v '^#' "$here/configure.options" | grep .
    echo "--with-distro=$distro"
    echo "--with-android-sdk=$sdk"
    echo "--with-android-ndk=$ndk"
    echo "--with-external-tar=$work/downloads"
  } > autogen.input
  run configure ./autogen.sh
fi
# GPL parts would put the whole app under the GPL. Curl would be a way to the internet.
if grep -E '^export (ENABLE_POPPLER|ENABLE_CURL|ENABLE_SCRIPTING)=TRUE' config_host.mk; then
  echo "A part that must stay out is switched on" >&2
  exit 1
fi

echo "Downloading its libraries"
run download make fetch

echo "Building"
code=0
if [ "$seconds" -gt 0 ]; then
  left=$((seconds - ($(date +%s) - started)))
  [ "$left" -gt 60 ] || exit 124
  run build timeout --signal=TERM --kill-after=120 "$left" make build || code=$?
else
  run build make build || code=$?
fi
ccache --show-stats | head -n 12
if [ "$code" -eq 124 ] || [ "$code" -eq 137 ]; then
  echo "Out of time, to be continued"
  exit 124
fi
[ "$code" -eq 0 ] || exit "$code"

"$here/package.sh" "$source" "$ndk" "$abi" "$work/result"
