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


def scroll_and_count(name, package):
    """Android's own count of late pictures while the same fingers scroll."""
    width, height = map(int, re.search(r"(\d+)x(\d+)", shell("wm size")).groups())
    shell(f"dumpsys gfxinfo {package} reset")
    for start, end in [(0.8, 0.25)] * 8 + [(0.3, 0.8)] * 8:
        shell(f"input swipe {width // 2} {int(height * start)} {width // 2} {int(height * end)} 150")
        time.sleep(0.6)
    report = shell(f"dumpsys gfxinfo {package}")
    # An app can have several processes, and only one of them draws.
    counts = re.findall(
        r"Total frames rendered: (\d+).*?Janky frames: ([^\n]*).*?50th percentile: (\S+).*?99th percentile: (\S+)",
        report,
        re.S,
    )
    total, late, half, most = max(counts, key=lambda count: int(count[0]))
    print(f"Scrolling {name}: {late} of {total} late, half need {half}, 99% need {most}")
    # Why they were late: the code of the app, handing over pictures, drawing, or the graphics chip.
    for line in re.findall(r"^(?:Number .*|\d+th gpu percentile.*)$", report, re.M):
        if not re.search(r" 0$", line):
            print(f"  {line}")


def compare_scrolling():
    """How late the emulator itself is: a list that Google made, next to ours."""
    shell("am start -W -a android.settings.SETTINGS")
    time.sleep(3)
    scroll_and_count("the settings of Android", "com.android.settings")
    shell("logcat -c")
    # An open test would not look at what it is asked now.
    shell("am force-stop com.ta7weel.app.benchmark")
    shell(f"am start -W -n {TEST} --es do fill")
    end = time.monotonic() + 300
    while "The library is full" not in shell("logcat -d -s Ta7weelSpeed") and time.monotonic() < end:
        time.sleep(3)
    if time.monotonic() >= end:
        sys.exit("::error::The library was not filled")
    shell("am force-stop com.ta7weel.app.benchmark")
    shell("am start -W -n com.ta7weel.app.benchmark/com.ta7weel.app.MainActivity")
    time.sleep(3)
    shell("uiautomator dump /data/local/tmp/screen.xml")
    screen = shell("cat /data/local/tmp/screen.xml")
    place = re.search(r'(?:text|content-desc)="Library"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', screen)
    left, top, right, bottom = map(int, place.groups())
    shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
    time.sleep(3)
    scroll_and_count("a library with 5,000 files", "com.ta7weel.app.benchmark")
    scroll_and_count("it again, with the pictures loaded", "com.ta7weel.app.benchmark")
    shell(f"am start -W -n {TEST} --es do empty")
    time.sleep(10)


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
    compare_scrolling()


if __name__ == "__main__":
    main()
