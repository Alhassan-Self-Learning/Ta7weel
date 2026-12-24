#!/usr/bin/env bash
# Repairs a fault of the emulator image of Android 10. Other versions pass through.
set -euo pipefail

# Android 10's image starts zygote, the parent of all apps, before it sets how much memory an app may use.
# On a slow start zygote is first, and every app then gets 16 MB instead of 512. See docs/decisions/0005.
app_memory_mb() {
  local range
  # An app that is just starting has the name of its parent for a moment. Only init, number 1, started the parent.
  # shellcheck disable=SC2016 # The device expands these.
  range=$(adb shell 'for id in $(pidof zygote64); do
    grep -q "^PPid:[[:space:]]*1$" "/proc/$id/status" && grep -m 1 "dalvik-main space" "/proc/$id/maps"
  done; true' | head -n 1 | cut -d ' ' -f 1)
  # Half of the space is for moving things.
  echo $(((0x${range#*-} - 0x${range%-*}) / 2097152))
}

check_app_memory() {
  [ "$(adb shell getprop ro.build.version.sdk)" = 29 ] || return 0
  adb root
  adb wait-for-device
  local memory
  memory=$(app_memory_mb)
  echo "Each app may use $memory MB."
  if [ "$memory" -lt 64 ]; then
    echo 'Starting Android again, because it did not read its own setting in time.'
    adb shell 'setprop sys.boot_completed 0; stop; start'
    # shellcheck disable=SC2016 # The device expands these.
    timeout 300 adb shell 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 1; done'
    adb shell input keyevent 82
    memory=$(app_memory_mb)
    echo "Each app may use $memory MB now."
    [ "$memory" -ge 64 ]
  fi
  adb unroot
  adb wait-for-device
}

check_app_memory
