#!/usr/bin/env bash
# Signs the app in a folder of make_release.sh, checks it and writes the checksums. Publishes nothing. It runs only the
# tools of Android and Java, and nothing of the build, because it is the one place that sees the key.
#
# `sign_release.sh <folder>`, with the key in the environment: TA7WEEL_KEYSTORE (its file), TA7WEEL_KEYSTORE_PASSWORD
# and TA7WEEL_KEY_ALIAS. The key has the password of its file, as keytool makes it.
# `sign_release.sh <folder> --test-key` takes the public test key, to try this. Nobody may ever get such an app.
set -euo pipefail

folder=$1
test_store=$(dirname "$0")/../../app/debug.keystore
if [ "${2:-}" = --test-key ]; then
  TA7WEEL_KEYSTORE=$test_store TA7WEEL_KEYSTORE_PASSWORD=android TA7WEEL_KEY_ALIAS=androiddebugkey
fi
: "${TA7WEEL_KEYSTORE:?Name the file with the key, or ask for --test-key}"
export TA7WEEL_KEYSTORE_PASSWORD
apk=$(ls "$folder"/Ta7weel-*.apk)
bundle=$(ls "$folder"/Ta7weel-*.aab)
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)

fingerprint() {
  keytool -list -v -keystore "$1" -storepass:env "$2" -alias "$3" 2> /dev/null |
    sed -n 's/^.*SHA256: //p' | head -n 1 | tr -d ':' | tr 'A-F' 'a-f'
}
key=$(fingerprint "$TA7WEEL_KEYSTORE" TA7WEEL_KEYSTORE_PASSWORD "$TA7WEEL_KEY_ALIAS")
[ -n "$key" ] || { echo '::error::The key cannot be opened. Is the password or the name wrong?'; exit 1; }
test_key=$(TEST=android fingerprint "$test_store" TEST androiddebugkey)
if [ "${2:-}" != --test-key ] && [ "$key" = "$test_key" ]; then
  echo '::error::This is the public test key.'
  exit 1
fi

"$tools/apksigner" sign --ks "$TA7WEEL_KEYSTORE" --ks-pass env:TA7WEEL_KEYSTORE_PASSWORD \
  --ks-key-alias "$TA7WEEL_KEY_ALIAS" --alignment-preserved --v4-signing-enabled false "$apk"
jarsigner -keystore "$TA7WEEL_KEYSTORE" -storepass:env TA7WEEL_KEYSTORE_PASSWORD "$bundle" "$TA7WEEL_KEY_ALIAS" \
  > /dev/null

# What a phone or a store would refuse, or what must not leave the house.
"$tools/apksigner" verify --min-sdk-version 29 --print-certs "$apk" | grep -F "$key"
jarsigner -verify "$bundle" | grep -F 'jar verified'
badging=$("$tools/aapt2" dump badging "$apk")
sed -n '1p' <<< "$badging"
version=$(basename "$apk" .apk)
grep -qF "package: name='com.ta7weel.app' " <<< "$badging"
grep -qF " versionName='${version#Ta7weel-}'" <<< "$badging"
if grep -F application-debuggable <<< "$badging"; then
  echo '::error::This is a debug app.'
  exit 1
fi
"$(dirname "$0")/native-libraries.sh" "$apk"

(
  cd "$folder"
  find . -maxdepth 1 -type f ! -name SHA256SUMS -printf '%f\n' | sort | xargs -d '\n' sha256sum > SHA256SUMS
  cat SHA256SUMS
)
