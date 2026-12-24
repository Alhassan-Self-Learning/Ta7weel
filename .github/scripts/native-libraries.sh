#!/usr/bin/env bash
# Phones with memory pages of 16 KB refuse a library that is cut for 4 KB. Looks at every library in the APKs.
# Usage: native-libraries.sh <apk>...
set -euo pipefail

tools=$(find "${ANDROID_HOME:?}/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

for apk in "$@"; do
  "$tools/zipalign" -c -P 16 4 "$apk" || { echo "$apk: a library does not start at a multiple of 16 KB" >&2; exit 1; }
  rm -rf "$work/lib"
  unzip -q "$apk" 'lib/*' -d "$work"
  # Phones with 32 bits only have pages of 4 KB.
  for library in "$work"/lib/{arm64-v8a,x86_64}/*.so; do
    for alignment in $(readelf -lW "$library" | awk '$1 == "LOAD" { print $NF }'); do
      [ $((alignment)) -ge 16384 ] || { echo "$apk: ${library#"$work"/} is cut for $alignment" >&2; exit 1; }
    done
  done
  for folder in "$work"/lib/*; do
    echo "$(basename "$apk") for ${folder##*/}: $(find "$folder" -name '*.so' | wc -l) libraries," \
      "$(($(cat "$folder"/*.so | wc -c) / 1000)) KB, aligned to 16 KB"
  done
done
