#!/usr/bin/env bash
# Temporary, see emulator.yml.
set -uo pipefail
if [ "${NAV:-}" = three ]; then
  adb shell cmd overlay enable com.android.internal.systemui.navbar.threebutton
fi
for f in app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk; do
  for _ in 1 2 3 4 5 6; do timeout 120 adb install -r "$f" && break; sleep 10; done
done
passed=0
for _ in 1 2 3 4 5 6; do
  out=$(timeout 120 adb shell am instrument -w com.ta7weel.app.debug.test/androidx.test.runner.AndroidJUnitRunner 2>&1)
  echo "$out" | tail -4
  echo "$out" | grep -q '^OK (' && passed=$((passed + 1))
  sleep 20
done
echo "TRIAL passed=$passed/6 crashes=$(adb logcat -d -b crash | grep -c 'Fatal signal\|>>> /system/bin/surfaceflinger')"
adb logcat -d -b crash,main | grep -aE 'Abort message|RegionSampling' | sort -u -k6 | tail -8
[ "$passed" -eq 6 ]
