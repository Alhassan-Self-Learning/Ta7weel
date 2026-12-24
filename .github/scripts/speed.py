#!/usr/bin/env python3
"""Runs the conversions that the blueprint has a goal for, on the phone or emulator that is connected.

Needs the build with the speed test inside: `./gradlew :app:installBenchmark`. An emulator converts video with its
processor and not with a chip for it, so only a phone says whether a goal is met. Here it is enough that they work.
"""

import re
import subprocess
import sys
import time

TEST = "com.ta7weel.app.benchmark/com.ta7weel.app.SpeedTestActivity"
PATIENCE = 20 * 60


def shell(command):
    return subprocess.run(["adb", "shell", command], capture_output=True, text=True, timeout=120).stdout


def main():
    shell("logcat -c")
    shell(f"am start -W -n {TEST} --es do convert")
    end = time.monotonic() + PATIENCE
    log = ""
    while "All conversions are done" not in log:
        if time.monotonic() > end:
            print(f"::error::The conversions did not end in {PATIENCE} s")
            break
        time.sleep(5)
        log = shell("logcat -d -s Ta7weelSpeed")
    results = re.findall(r"Ta7weelSpeed: (Photo|Video|Container): (.*)", log)
    for name, result in results:
        print(f"{name}: {result}")
    if len(results) != 3 or not all(re.fullmatch(r"\d+ ms", result) for _, result in results):
        print(shell("logcat -d -t 400 '*:W'")[-20_000:])
        print("::error::A conversion of the speed test failed.")
        sys.exit(1)


if __name__ == "__main__":
    main()
