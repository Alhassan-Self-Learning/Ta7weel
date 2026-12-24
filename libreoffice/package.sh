#!/usr/bin/env bash
# Collects what the app needs from a finished build, as one ZIP file. build.sh calls it.
# The choice of files follows android/source/build.gradle.kts of LibreOffice, without what only its editor needs.
# Usage: package.sh <source folder> <NDK folder> <processor> <result folder>
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
. "$here/versions.env"
source=$1
ndk=$2
abi=$3
result=$4
version=${LO_TAG#libreoffice-}
built="$source/instdir"
name="libreoffice-$version-$abi"
into="$result/$name"

setting() { sed -n "s/^export $1=//p" "$source/config_host.mk"; }

rm -rf "$into" "$result/$name.zip"
mkdir -p "$into/jni/$abi" "$into/assets/program/services" "$into/assets/share/registry/res" \
  "$into/assets/share/config/soffice.cfg" "$into/assets/unpack/program" "$into/assets/unpack/user/fonts"

cp "$source/android/jniLibs/$abi"/*.so "$into/jni/$abi/"

# Files the library reads straight from the APK.
program="$into/assets/program"
cp "$built/program/services.rdb" "$program/"
cp "$built/program/services/services.rdb" "$program/services/"
cat > "$program/fundamentalrc" <<'RC'
[Bootstrap]
LO_LIB_DIR=file://$APP_DATA_DIR/lib/
BRAND_BASE_DIR=file:///assets
BRAND_SHARE_SUBDIR=share
CONFIGURATION_LAYERS=xcsxcu:${BRAND_BASE_DIR}/share/registry res:${BRAND_BASE_DIR}/share/registry
URE_BIN_DIR=file:///assets/ure/bin/dir/nothing-here/we-can/exec-anyway
RC
cat > "$program/bootstraprc" <<RC
[Bootstrap]
InstallMode=<installmode>
ProductKey=LibreOffice $(setting LIBO_VERSION_MAJOR).$(setting LIBO_VERSION_MINOR)
UserInstallation=file://\$APP_DATA_DIR
RC
cat > "$program/unorc" <<'RC'
[Bootstrap]
URE_INTERNAL_LIB_DIR=file://$APP_DATA_DIR/lib/
UNO_TYPES=file://$APP_DATA_DIR/program/udkapi.rdb file://$APP_DATA_DIR/program/offapi.rdb file://$APP_DATA_DIR/program/oovbaapi.rdb
UNO_SERVICES=file:///assets/program/services.rdb file:///assets/program/services/services.rdb
RC
cat > "$program/versionrc" <<RC
[Version]
AllLanguages=en-US
buildid=$LO_COMMIT
ReferenceOOoMajorMinor=4.1
RC

share="$into/assets/share"
cp -R "$built/share/registry/." "$share/registry/"
cp -R "$built/share/filter" "$share/"
for file in main.xcd res/registry_en-US.xcd; do
  "$source/android/mobile-config.py" "$built/share/registry/$file" "$share/registry/$file"
done
(cd "$built/share/config" && find . -path '*/simpress/*.xml' -exec cp --parents {} "$share/config/" \;)
# Every document gets a window that nobody sees, and that is made from these.
(cd "$built/share/config" && find soffice.cfg/{svt,vcl,sfx,svx} soffice.cfg/modules/{swriter,scalc,simpress,schart,smath} \
  -name '*.ui' -exec cp --parents {} "$share/config/" \;)
touch "$share/config/soffice.cfg/empty"
find "$source/workdir/CustomTarget/i18npool/breakiterator" -maxdepth 1 -name '*.data' -exec cp {} "$share/" \;

# Files that other code reads. The app copies them to its own folder first.
unpack="$into/assets/unpack"
cat > "$unpack/program/sofficerc" <<'RC'
[Bootstrap]
Logo=1
NativeProgress=1
URE_BOOTSTRAP=file:///assets/program/fundamentalrc
HOME=$APP_DATA_DIR/cache
OSL_SOCKET_PATH=$APP_DATA_DIR/cache
RC
types="$built/$(setting LIBO_ETC_FOLDER)/types"
cp "$types/offapi.rdb" "$types/oovbaapi.rdb" "$unpack/program/"
cp "$built/$(setting LIBO_URE_MISC_FOLDER)/types.rdb" "$unpack/program/udkapi.rdb"
fonts="$built/share/fonts/truetype"
cp "$fonts"/Liberation*.ttf "$fonts"/Caladea-*.ttf "$fonts"/Carlito-*.ttf "$fonts"/opens___.ttf "$unpack/user/fonts/"

cp "$built/LICENSE" "$built/NOTICE" "$into/"
{
  echo "LibreOffice $version for $abi, made for Ta7weel"
  echo "Source: $LO_SOURCE at $LO_COMMIT, with the files in libreoffice/patches of Ta7weel"
  echo "Built with Android NDK $ANDROID_NDK_VERSION"
  echo
  (cd "$source/../downloads" && find . -maxdepth 1 -type f ! -name '*.log' -printf '%f\n' | sort | xargs sha256sum)
} > "$into/SOURCE.txt"

# Phones with memory pages of 16 KB refuse a library that is cut for 4 KB.
readelf="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
for library in "$into/jni/$abi"/*.so; do
  "$readelf" -lW "$library" | awk '$1 == "LOAD" { print $NF }' | while read -r alignment; do
    [ $((alignment)) -ge 16384 ] || { echo "$library is not aligned to 16 KB" >&2; exit 1; }
  done
done
if "$readelf" --dyn-syms -W "$into/jni/$abi/liblo-native-code.so" | grep -q ' UND .*curl'; then
  echo "The library asks for curl" >&2
  exit 1
fi

(cd "$into" && zip -q -9 -r -X "../$name.zip" .)
(cd "$result" && sha256sum "$name.zip" | tee "$name.zip.sha256")
du -sh "$into/jni/$abi"/* "$into/assets" "$result/$name.zip"
