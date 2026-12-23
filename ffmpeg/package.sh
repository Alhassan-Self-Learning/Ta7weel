#!/usr/bin/env bash
# Packs a finished build as a library for the app, with its source, and refuses one that must not be shipped.
# build.sh calls it.
# Usage: package.sh <work folder>
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
. "$here/versions.env"
work=$(cd "${1:?folder missing}" && pwd)
kit="$work/kit"
result="$work/result"
name="ffmpeg-$PACKAGE_VERSION"
tools="${ANDROID_HOME:?}/ndk/$ANDROID_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin"
most_megabytes=20

refuse() { echo "Refused: $1" >&2; exit 1; }

# Starts empty, so nothing of an earlier build can be taken for this one.
rm -rf "$result" "$work/unpacked"
mkdir -p "$result" "$work/unpacked"

echo "Packing the library"
for try in 1 2 3; do
  (cd "$kit/android" && ./gradlew -q --no-daemon --init-script "$here/mirror.init.gradle" \
    ffmpeg-kit-next-android-lib:assembleRelease) && break
  [ "$try" -lt 3 ] || refuse "the library could not be packed"
  sleep 60 # What it needs is downloaded, and a server may be busy.
done
cp "$kit/android/ffmpeg-kit-next-android-lib/build/outputs/aar/ffmpeg-kit-next-release.aar" "$result/$name.aar"
unzip -q "$result/$name.aar" -d "$work/unpacked"

{
  echo "# $name"
  echo
  for abi in arm64-v8a x86_64; do
    libraries="$work/unpacked/jni/$abi"
    [ -f "$libraries/libffmpegkit.so" ] || refuse "nothing for $abi"

    # The library itself says which licence and options it was built with.
    texts=$(strings "$libraries/libavutil.so")
    license=$(grep -m1 'GPL version' <<< "$texts") || refuse "$abi names no licence"
    [[ "$license" == *"LGPL version 3 or later"* ]] || refuse "$abi is under: $license"
    options=$(grep -m1 -e '--enable-version3' <<< "$texts") || refuse "$abi names no options"
    for option in gpl nonfree; do
      if grep -q -e "--enable-$option\b" <<< "$options"; then refuse "$abi was built with $option"; fi
    done
    # Whatever the options say, there must be no code that opens a connection.
    for library in "$libraries"/*.so; do
      symbols=$("$tools/llvm-readelf" --dyn-syms -W "$library")
      if grep -Eq ' UND +(connect|getaddrinfo|socket)(@| |$)' <<< "$symbols"; then
        refuse "$library can open a connection"
      fi
      # Phones with memory pages of 16 KB refuse a library that is cut for 4 KB.
      "$tools/llvm-readelf" -lW "$library" | awk '$1 == "LOAD" { print $NF }' | while read -r alignment; do
        [ $((alignment)) -ge 16384 ] || refuse "$library is not aligned to 16 KB"
      done
    done

    size=$(cat "$libraries"/*.so | wc -c)
    packed=$(cat "$libraries"/*.so | gzip -9 | wc -c)
    [ "$size" -le $((most_megabytes * 1000000)) ] || refuse "$abi has $size bytes, more than $most_megabytes MB"
    echo "## $abi"
    echo
    echo "- Licence in the library: $license"
    echo "- Size: $((size / 1000)) KB, $((packed / 1000)) KB to download. At most $most_megabytes MB."
    echo "- Every library is aligned to 16 KB and none can open a connection."
    echo
    (cd "$libraries" && stat -c '    %8s  %n' ./*.so)
    echo
  done
  echo "Options: \`$options\`"
} > "$result/report.md"
cat "$result/report.md"

echo "Packing the source"
source="$work/source/$name-source"
rm -rf "$work/source"
mkdir -p "$source/src"
git -C "$kit" archive HEAD | tar -x -C "$source"
cp -r "$here" "$source/ta7weel"
while read -r folder repository tag commit; do
  [ -n "$folder" ] || continue
  mkdir -p "$source/$folder"
  git -C "$kit/$folder" archive HEAD | tar -x -C "$source/$folder"
done <<< "$LIBRARIES"
tar -C "$work/source" -cJf "$result/$name-source.tar.xz" "$name-source"

# Tells Gradle that the library needs no others.
cat > "$result/$name.ivy.xml" <<END
<?xml version="1.0" encoding="UTF-8"?>
<ivy-module version="2.0">
  <info organisation="com.ta7weel" module="ffmpeg" revision="$PACKAGE_VERSION">
    <license name="LGPL-3.0" url="https://www.gnu.org/licenses/lgpl-3.0.html"/>
  </info>
  <configurations>
    <conf name="default"/>
  </configurations>
  <publications>
    <artifact name="ffmpeg" type="aar" ext="aar" conf="default"/>
  </publications>
</ivy-module>
END

# The app's checksum list holds the same values, so nobody can swap a file later.
(cd "$result" && sha256sum "$name.aar" "$name.ivy.xml" "$name-source.tar.xz" | tee "$name.sha256")
