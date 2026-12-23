#!/usr/bin/env bash
timeout 1200 ./gradlew -Dorg.gradle.jvmargs=-Xmx1536m :engine:media:connectedDebugAndroidTest
code=$?
grep -rhE -A3 '<testcase|<failure' engine/media/build/outputs/androidTest-results --include='*.xml' | cut -c1-300
adb logcat -d | grep -aE 'Ta7weel(Timing|Media)|F DEBUG +: (Abort|signal|Cmdline| +#[01])| [EF] .*(Codec|C2|mapper|gralloc)' | cut -c1-300 | awk '!s[substr($0,32)]++' | tail -200
exit $code
