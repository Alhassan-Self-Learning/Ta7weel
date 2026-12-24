#!/usr/bin/env bash
# Builds everything that belongs to a release into one folder, without a signature. sign_release.sh does the rest.
# Usage: make_release.sh <folder>
set -euo pipefail

folder=$1
mkdir -p "$folder"
version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
ffmpeg=$(sed -n 's/^ffmpeg = "\(.*\)"/\1/p' gradle/libs.versions.toml)
name=$folder/Ta7weel-$version

./gradlew :app:assembleRelease :app:bundleRelease
cp app/build/outputs/apk/release/app-release-unsigned.apk "$name.apk"
cp app/build/outputs/bundle/release/app-release.aab "$name.aab"
# Turns the short names in a crash report back into the real ones. See docs/release/README.md.
gzip -9nc app/build/outputs/mapping/release/mapping.txt > "$name-mapping.txt.gz"

# The licences, as the app shows them.
licences=feature/settings/src/main/assets/licenses
{
  echo "Ta7weel $version is under the GNU GPL 3.0. This is everything by others in it, with the licences."
  echo
  grep -v '^#' "$licences/libraries.txt" | cut -d '|' -f 1,2
  for text in "$licences"/*.txt; do
    [ "$(basename "$text")" = libraries.txt ] && continue
    printf '\n\n======== %s ========\n\n' "$(basename "$text" .txt)"
    cat "$text"
  done
} > "$name-licences.txt"

# The LGPL asks for the source of FFmpeg beside the app. It is the one that the library was built from.
source=ffmpeg-$ffmpeg-source.tar.xz
releases=https://github.com/Alhassan-Self-Learning/Ta7weel/releases/download/ffmpeg-$ffmpeg
curl -fsSL --retry 5 -o "$folder/$source" "$releases/$source"
curl -fsSL --retry 5 "$releases/ffmpeg-$ffmpeg.sha256" | grep -F " $source" > "$folder/source.sha256"
(cd "$folder" && sha256sum --check --strict source.sha256 && rm source.sha256)
ls -l "$folder"
