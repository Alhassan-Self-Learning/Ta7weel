#!/usr/bin/env bash
# Runs the emulator tests, and fails if none ran.
#
# On a small CI machine, Android 17 can restart its system processes while Gradle is busy. The app
# then cannot be installed, and Gradle passes without running a test. Only that case is tried again.
# A test that runs and fails is never repeated.
set -euo pipefail

app=app/build/outputs/apk/debug/app-debug.apk
results=app/build/outputs/androidTest-results/connected

wait_until_apps_install() {
  for _ in $(seq 1 12); do
    if timeout 120 adb install -r "$app"; then
      return 0
    fi
    sleep 10
  done
  echo '::error::The emulator never became ready to install the app.'
  return 1
}

explain_device() {
  echo '::group::Why the emulator was not ready'
  nproc
  free -m
  timeout 60 adb logcat -d -b main,system,crash,events 2> /dev/null |
    grep -aE 'Watchdog|lowmemorykiller|FATAL|Fatal signal|boot_progress_start|am_watchdog|system_server.*(died|exit|kill)|Zygote.*exit' |
    tail -60 || true
  echo '::endgroup::'
}

for attempt in 1 2 3; do
  wait_until_apps_install
  # Everything is already compiled. A small heap leaves the memory to the emulator.
  ./gradlew -Dorg.gradle.jvmargs=-Xmx1536m connectedCheck
  if grep -rqE '<testsuite [^>]*tests="[1-9]' "$results" --include='*.xml'; then
    echo "Emulator tests ran on attempt $attempt."
    exit 0
  fi
  explain_device
done

echo '::error::The build passed, but no emulator test ran.'
exit 1
