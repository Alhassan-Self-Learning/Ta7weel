#!/usr/bin/env bash
# Packs a finished build as a library for the app, with its source, and refuses one that must not be shipped.
# build.sh calls it.
# Usage: package.sh <work folder>
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
. "$here/versions.env"
work=$(cd "${1:?folder missing}" && pwd)
result="$work/result"
unpacked="$work/unpacked"
name="python-$PACKAGE_VERSION"
tools="${ANDROID_HOME:?}/ndk/$ANDROID_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin"
python="$work/python/cross-build/build/python"
most_megabytes=30

refuse() { echo "Refused: $1" >&2; exit 1; }

# Starts empty, so nothing of an earlier build can be taken for this one.
rm -rf "$result" "$unpacked" "$work/library" "$work/source"
mkdir -p "$result" "$unpacked"

{
  echo "# $name"
  echo
  echo "Python $PYTHON_TAG and QuickJS-ng $QUICKJS_TAG"
  echo
  while read -r abi host; do
    prefix="$work/python/cross-build/$host/prefix/lib"
    libraries="$unpacked/jni/$abi"
    mkdir -p "$libraries"
    for library in "libpython$PYTHON_SERIES.so" libssl_python.so libcrypto_python.so; do
      "$tools/llvm-strip" --strip-unneeded -o "$libraries/$library" "$prefix/$library"
    done
    for program in libpythonrun.so libqjs.so; do
      "$tools/llvm-strip" --strip-all -o "$libraries/$program" "$work/programs/$host/$program"
    done

    # The standard library without tests, windows, and what only developers use. It is compiled already, because a
    # phone would do that again at every start. Packed without compression, since the app is compressed anyway.
    library="$work/library/$abi"
    mkdir -p "$library"
    cp -r "$prefix/python$PYTHON_SERIES/." "$library"
    (cd "$library" && rm -rf test idlelib tkinter turtledemo turtle.py ensurepip venv pydoc_data pydoc.py lib-dynload \
      site-packages config-* sqlite3 ctypes curses dbm _pyrepl unittest doctest.py pdb.py profiling LICENSE.txt \
      build-details.json)
    find "$library" \( -name __pycache__ -o -name '*.exe' \) -prune -exec rm -rf {} +
    "$python" -I -m compileall -q -b -j 0 --invalidation-mode unchecked-hash -s "$library" "$library"
    find "$library" -name '*.py' -delete
    find "$library" -exec touch -h -d '2026-01-01T00:00:00Z' {} +
    (cd "$library" && find . -type f | LC_ALL=C sort | TZ=UTC zip -q -X -0 "$libraries/libpythonlib.so.zip" -@)
    mv "$libraries/libpythonlib.so.zip" "$libraries/libpythonlib.so"

    for library in "$libraries"/*.so; do
      [ "$(basename "$library")" != libpythonlib.so ] || continue
      # Phones with memory pages of 16 KB refuse a library that is cut for 4 KB.
      "$tools/llvm-readelf" -lW "$library" | awk '$1 == "LOAD" { print $NF }' | while read -r alignment; do
        [ $((alignment)) -ge 16384 ] || refuse "$library is not aligned to 16 KB"
      done
      # Everything it asks for must be a part of Android or lie beside it.
      "$tools/llvm-readelf" -dW "$library" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | while read -r needed; do
        case "$needed" in
          libc.so | libm.so | libdl.so | liblog.so | libz.so) ;;
          *) [ -f "$libraries/$needed" ] || refuse "$library needs $needed" ;;
        esac
      done
    done

    size=$(cat "$libraries"/*.so | wc -c)
    packed=$(cat "$libraries"/*.so | gzip -9 | wc -c)
    [ "$size" -le $((most_megabytes * 1000000)) ] || refuse "$abi has $size bytes, more than $most_megabytes MB"
    echo "## $abi"
    echo
    echo "- Size: $((size / 1000)) KB, $((packed / 1000)) KB to download. At most $most_megabytes MB."
    echo "- Every library is aligned to 16 KB and needs nothing that is not in Android or here."
    echo
    (cd "$libraries" && stat -c '    %8s  %n' ./*.so)
    echo
  done <<< $'arm64-v8a aarch64-linux-android\nx86_64 x86_64-linux-android'
} > "$result/report.md"
cat "$result/report.md"

echo "Packing the library"
cat > "$unpacked/AndroidManifest.xml" <<'END'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.ta7weel.python">
    <uses-sdk android:minSdkVersion="29" />
</manifest>
END
"$python" -I - "$unpacked/classes.jar" <<'END'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], 'w') as jar:
    jar.writestr(zipfile.ZipInfo('META-INF/MANIFEST.MF', (2026, 1, 1, 0, 0, 0)), 'Manifest-Version: 1.0\n')
END
: > "$unpacked/R.txt"
find "$unpacked" -exec touch -h -d '2026-01-01T00:00:00Z' {} +
(cd "$unpacked" && find . -type f | LC_ALL=C sort | TZ=UTC zip -q -X -9 "$result/$name.aar" -@)

echo "Packing the source"
source="$work/source/$name-source"
mkdir -p "$source/python" "$source/quickjs"
git -C "$work/python" archive HEAD | tar -x -C "$source/python"
git -C "$work/quickjs" archive HEAD | tar -x -C "$source/quickjs"
cp -r "$here" "$source/ta7weel"
tar -C "$work/source" -cJf "$result/$name-source.tar.xz" "$name-source"

# Tells Gradle that the library needs no others.
cat > "$result/$name.ivy.xml" <<END
<?xml version="1.0" encoding="UTF-8"?>
<ivy-module version="2.0">
  <info organisation="com.ta7weel" module="python" revision="$PACKAGE_VERSION">
    <license name="PSF-2.0" url="https://docs.python.org/3/license.html"/>
  </info>
  <configurations>
    <conf name="default"/>
  </configurations>
  <publications>
    <artifact name="python" type="aar" ext="aar" conf="default"/>
  </publications>
</ivy-module>
END

# The app's checksum list holds the same values, so nobody can swap a file later.
(cd "$result" && sha256sum "$name.aar" "$name.ivy.xml" "$name-source.tar.xz" | tee "$name.sha256")
