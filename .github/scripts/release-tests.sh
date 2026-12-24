#!/usr/bin/env bash
# The release app on an emulator. First the real one, from outside. Then the failure drills with the rehearsal, which is
# the same build with the test jobs inside. Usage: release-tests.sh <folder with the four APKs of release-check.yml>
set -uo pipefail

apps=$1
result=0
.github/scripts/app-memory.sh || exit 1
.github/scripts/release_check.py "$apps/new.apk" "$apps/previous.apk" "$apps/sharing.apk" || result=1

export TA7WEEL_APP=com.ta7weel.app.rehearsal
adb install -r "$apps/rehearsal.apk" || exit 1
# All of them always run, so that one fault does not hide another.
.github/scripts/stress.py once || result=1
python3 .github/scripts/job_drills.py || result=1
python3 .github/scripts/download_drills.py || result=1
exit "$result"
