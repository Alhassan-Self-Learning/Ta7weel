#!/usr/bin/env bash
# Builds the FFmpeg of the app from source. See README.md.
# Usage: build.sh <work folder>
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
. "$here/versions.env"

work=$(mkdir -p "${1:?folder missing}" && cd "$1" && pwd)
sdk=${ANDROID_HOME:?ANDROID_HOME must name the Android SDK}
ndk="$sdk/ndk/$ANDROID_NDK_VERSION"
[ -d "$ndk" ] || { echo "NDK $ANDROID_NDK_VERSION is missing" >&2; exit 2; }
kit="$work/kit"

fetch() { # Gets exactly one commit, whatever its tag says today.
  local folder=$1 from=$2 commit=$3 tag=$4
  [ "$(git -C "$folder" rev-parse HEAD 2>/dev/null || true)" = "$commit" ] && return
  rm -rf "$folder"
  mkdir -p "$folder"
  git init -q "$folder"
  git -C "$folder" fetch -q --depth 1 "$from" "refs/tags/$tag:refs/tags/$tag"
  git -C "$folder" checkout -q --detach "$tag"
  [ "$(git -C "$folder" rev-parse HEAD)" = "$commit" ] || { echo "$from $tag is not $commit" >&2; exit 1; }
}

echo "Fetching the sources"
fetch "$kit" "$KIT_SOURCE" "$KIT_COMMIT" "$KIT_TAG"
git -C "$kit" checkout -q -- .
git -C "$kit" clean -fdq android
for patch in "$here"/patches/*.patch; do
  git -C "$kit" apply "$patch"
done
while read -r folder repository tag commit; do
  [ -n "$folder" ] || continue
  fetch "$kit/$folder" "$LIBRARIES_SOURCE/$repository" "$commit" "$tag"
  if [ "$folder" = src/ffmpeg ]; then export version_ffmpeg=$tag; fi
done <<< "$LIBRARIES"
git -C "$kit/src/ffmpeg" checkout -q -- .
for patch in "$here"/patches/ffmpeg/*.patch; do
  git -C "$kit/src/ffmpeg" apply "$patch"
done

export ANDROID_SDK_ROOT=$sdk ANDROID_NDK_ROOT=$ndk
TA7WEEL_FFMPEG_OPTIONS=$(grep -v '^#' "$here/configure.options" | tr '\n' ' ')
export TA7WEEL_FFMPEG_OPTIONS

echo "Building"
rm -f "$kit/build.log"
# FFmpegKitNext builds these for the command line tools of LAME and libwebp, which are not in the app.
unused=(--disable-lib-{giflib,jpeg,libiconv,libpng,tiff})
# No --enable-gpl, so the result stays under the LGPL. package.sh asks the finished library.
(cd "$kit" && ./android.sh --api-level=29 --speed --no-archive \
  --disable-arm-v7a --disable-arm-v7a-neon --disable-x86 \
  --enable-android-media-codec --enable-android-zlib \
  --enable-lame --enable-libvorbis --enable-libwebp --enable-opus "${unused[@]}") ||
  { tail -n 120 "$kit/build.log"; exit 1; }

# FFmpegKitNext changes some files of FFmpeg too. Ours must still be there.
for patch in "$here"/patches/ffmpeg/*.patch; do
  git -C "$kit/src/ffmpeg" apply --reverse --check "$patch"
done

"$here/package.sh" "$work"
