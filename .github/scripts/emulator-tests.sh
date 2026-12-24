#!/usr/bin/env bash
# Runs the emulator tests, and then the failure drills of the job system and of downloads. Fails if no test ran.
#
# If Android restarts its system processes, the app cannot be installed for a while, and Gradle then
# passes without running a test. Only that case is tried again.
# A test that runs and fails is never repeated.
set -euo pipefail

app=app/build/outputs/apk/debug/app-debug.apk
results=build/outputs/androidTest-results/connected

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

tests_ran() {
  grep -rqE '<testsuite [^>]*tests="[1-9]' "$1/$results" --include='*.xml'
}

# The report is a download. This puts the reasons in the log as well.
show_failures() {
  echo '::group::Failed tests'
  grep -rhE -A12 '<testcase|<failure' ./*/"$results" ./*/*/"$results" --include='*.xml' 2> /dev/null |
    grep -E -B1 -A10 '<failure' | cut -c1-1500 | head -400 || true
  echo '::endgroup::'
  echo '::group::What the app and the codecs logged'
  grep -rhaE 'Ta7weel(Timing|Images|Media)| [EF] .*(Codec|C2|Hevc|MPEG4|Muxer|Heif|Transformer|GlUtil|FrameProcessor)| F DEBUG +: (Abort|signal|Cmdline| +#[01])' \
    app/build/outputs engine/*/build/outputs --include='*.txt' 2> /dev/null |
    grep -v 'Stop() called but track is not started' | cut -c1-400 | sort -u | tail -300 || true
  echo '::endgroup::'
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
for attempt in 1 2 3; do
  wait_until_apps_install
  # Everything is already compiled. A small heap leaves the memory to the emulator.
  if ! ./gradlew -Dorg.gradle.jvmargs=-Xmx1536m connectedCheck --continue; then
    show_failures
    exit 1
  fi
  if tests_ran app && tests_ran core/files && tests_ran engine/image && tests_ran engine/media &&
    tests_ran engine/document && tests_ran engine/office && tests_ran engine/ffmpeg; then
    echo "Emulator tests ran on attempt $attempt."
    echo 'Tests in each class, and those this version of Android cannot run:'
    grep -rhoE '<testsuite [^>]*|<testcase [^>]*[^/]>' \
      app/"$results" core/files/"$results" engine/*/"$results" --include='*.xml'
    grep -rhoE '(Ta7weel(Timing|Images|Media)|OfficePages).*' app/build/outputs engine/*/build/outputs --include='*.txt' | sort -u || true
    # Gradle removes the app after its tests.
    ./gradlew --stop > /dev/null
    wait_until_apps_install
    # Both always run, so that one fault does not hide another.
    drills=0
    python3 .github/scripts/job_drills.py || drills=1
    python3 .github/scripts/download_drills.py || drills=1
    exit "$drills"
  fi
  explain_device
done

echo '::error::The build passed, but not every module ran its emulator tests.'
exit 1
