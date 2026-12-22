#!/usr/bin/env bash
# Runs the emulator tests, and fails if none ran.
set -euo pipefail

# The emulator can report that it has booted before it is able to install apps.
timeout 180 adb shell 'until pm path android > /dev/null 2>&1 && settings get global device_name > /dev/null 2>&1; do sleep 2; done'

./gradlew connectedCheck

if ! grep -rqE '<testsuite [^>]*tests="[1-9]' app/build/outputs/androidTest-results/connected --include='*.xml'; then
  echo '::error::The build passed, but no emulator test ran.'
  exit 1
fi
