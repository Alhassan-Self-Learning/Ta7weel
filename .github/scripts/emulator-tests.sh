#!/usr/bin/env bash
# Runs the emulator tests, and fails if none ran.
set -euo pipefail

app=app/build/outputs/apk/debug/app-debug.apk

save_device_log() {
  mkdir -p build/reports/androidTests
  free -m > build/reports/androidTests/memory.txt
  timeout 60 adb logcat -d -b all > build/reports/androidTests/logcat.txt || true
}
trap 'status=$?; [ "$status" -eq 0 ] || save_device_log' EXIT

# The emulator reports that it has booted before it can reliably install apps. Gradle does not
# fail when that install breaks, so wait here until one succeeds.
installed=false
for attempt in 1 2 3 4 5 6; do
  if timeout 120 adb install -r "$app"; then
    installed=true
    break
  fi
  echo "The emulator is not ready to install apps yet (attempt $attempt)."
  sleep 20
done
if [ "$installed" = false ]; then
  echo '::error::The emulator never became ready to install the app.'
  exit 1
fi

# Everything is already compiled. A small heap leaves the memory to the emulator.
./gradlew -Dorg.gradle.jvmargs=-Xmx1536m connectedCheck

if ! grep -rqE '<testsuite [^>]*tests="[1-9]' app/build/outputs/androidTest-results/connected --include='*.xml'; then
  echo '::error::The build passed, but no emulator test ran.'
  exit 1
fi
