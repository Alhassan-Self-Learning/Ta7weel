#!/usr/bin/env bash
# Builds the Python and the QuickJS of the app from source. See README.md.
# Usage: build.sh <work folder>
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
. "$here/versions.env"

work=$(mkdir -p "${1:?folder missing}" && cd "$1" && pwd)
export ANDROID_HOME=${ANDROID_HOME:?ANDROID_HOME must name the Android SDK}
tools="$ANDROID_HOME/ndk/$ANDROID_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -d "$tools" ] || { echo "NDK $ANDROID_NDK_VERSION is missing" >&2; exit 2; }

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
fetch "$work/python" "$PYTHON_SOURCE" "$PYTHON_COMMIT" "$PYTHON_TAG"
fetch "$work/quickjs" "$QUICKJS_SOURCE" "$QUICKJS_COMMIT" "$QUICKJS_TAG"
parts="$work/parts"
mkdir -p "$parts"
while read -r part host sum; do
  [ -n "$part" ] || continue
  file="$parts/$part-$host.tar.gz"
  [ -f "$file" ] || curl -sfL --retry 5 --retry-all-errors -o "$file" "$PARTS_SOURCE/$part/$part-$host.tar.gz"
  echo "$sum  $file" | sha256sum --check --strict --quiet
done <<< "$PARTS"

# Every part of Python that is written in C goes into the one library, because Android would not find them as files.
# Neither the app nor yt-dlp needs the four that are left out.
options=(MODULE_BUILDTYPE=static --disable-test-modules
  py_cv_module__{sqlite3,ctypes,curses,interpreters}=n/a)

cd "$work/python"
if [ ! -x cross-build/build/python ]; then
  echo "Building the Python that builds the others"
  { python3 Android/android.py configure-build && python3 Android/android.py make-build; } > "$work/build.log" 2>&1 ||
    { tail -n 60 "$work/build.log"; exit 1; }
fi
for host in aarch64-linux-android x86_64-linux-android; do
  echo "Building Python for $host"
  { python3 Android/android.py configure-host --cache-dir "$parts" "$host" -- "${options[@]}" &&
    python3 Android/android.py make-host "$host"; } > "$work/$host.log" 2>&1 ||
    { tail -n 60 "$work/$host.log"; exit 1; }
done
# android.py fetches what it does not find. Everything it used has to be from the list above.
[ "$(find "$parts" -name '*.tar.gz' | wc -l)" = "$(grep -c linux-android <<< "$PARTS")" ] ||
  { echo "Python wanted a library that is not in versions.env" >&2; exit 1; }

quickjs="$work/quickjs"
for host in aarch64-linux-android x86_64-linux-android; do
  echo "Building the starter and QuickJS for $host"
  prefix="cross-build/$host/prefix"
  programs="$work/programs/$host"
  mkdir -p "$programs"
  common=(-O2 -fPIE -pie -fstack-protector-strong -D_FORTIFY_SOURCE=2 -Wl,-z,max-page-size=16384)
  "$tools/${host}29-clang" "${common[@]}" -Wall -Werror -I"$prefix/include/python$PYTHON_SERIES" \
    -o "$programs/libpythonrun.so" "$here/launcher.c" -L"$prefix/lib" "-lpython$PYTHON_SERIES"
  "$tools/${host}29-clang" "${common[@]}" -D_GNU_SOURCE -DQUICKJS_NG_BUILD -funsigned-char -fwrapv -w -I"$quickjs" \
    -o "$programs/libqjs.so" "$quickjs"/{qjs,quickjs,quickjs-libc,libregexp,libunicode,dtoa}.c \
    "$quickjs"/gen/{repl,standalone}.c -lm -ldl
done

"$here/package.sh" "$work"
