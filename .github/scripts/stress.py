#!/usr/bin/env python3
"""Keeps the app busy for an hour with every kind of job, and looks for memory that it never gives back.

Each round converts videos, pictures, sounds and documents, loads a file, turns the phone and opens the share sheet.
Afterwards the app has to give back what it can, and is measured. The first rounds fill caches, so the rounds after
them are compared with the last ones. Needs the debug app and an emulator that allows `adb root`.

`stress.py 60` runs for 60 minutes. `stress.py each` repeats every kind of job alone, and shows which one keeps memory,
files or connections. `stress.py once` does every kind of job one time and measures nothing.
"""

import collections
import pathlib
import re
import shutil
import statistics
import sys
import time

import download_drills as downloads
import job_drills as phone
from job_drills import APP, ENGINE, DrillFailed, adb, as_app, expect, shell, wait

SAMPLES = pathlib.Path(__file__).parents[2] / "testing/src/main/assets"
CONVERSIONS = [
    ("samples/clip-long.mp4", "Mp4"),
    ("samples/clip-uneven.mp4", "WebP"),
    ("samples/old.wmv", "Mp4"),
    ("samples/sound.flac", "Mp3"),
    ("samples/sound.wma", "M4a"),
    ("samples/turned-6.jpg", "WebP"),
    ("samples/photo.heic", "Jpeg"),
    ("samples/photo.tiff", "Png"),
    ("samples/drawing.svg", "Png"),
    ("samples/cut-off.mp4", "Mp4"),
    ("documents/five-pages.pdf", "Jpeg"),
    ("documents/scanned.pdf", "Txt"),
    ("documents/page.html", "Pdf"),
    ("documents/mixed.txt", "Pdf"),
    ("office/report.docx", "Txt"),
    ("office/slides.pptx", "Html"),
    ("office/table.xlsx", "Csv"),
    ("office/report.docx", "Pdf"),
    ("office/table.ods", "Pdf"),
    ("office/old.ppt", "Pdf"),
]
# A damaged file and a document without any text belong to a normal day too.
EXPECTED_FAILURES = 2
WARM_UP = 4
# How much more the last rounds may hold than the first ones.
MOST_MB = 25
MOST_HANDLES = 25
# The connections of an emulator's graphics to its host. One stays for each thread that has used them, without Ta7weel
# too: see aVideoLeavesNothingOpenThatAndroidWouldNot in MediaFormatsTest. A phone has no such thing.
OF_THE_EMULATOR = "/dev/goldfish_pipe"
AGAIN = 16
SETTINGS = "com.android.settings"
SAVED = "/sdcard/Movies/Ta7weel /sdcard/Pictures/Ta7weel /sdcard/Music/Ta7weel /sdcard/Download/Ta7weel " \
    "/sdcard/Documents/Ta7weel"


def number(pattern, text):
    found = re.search(pattern, text, re.M)
    return int(found.group(1)) if found else 0


def measure():
    """After the garbage is collected. Everything in MB, except for what is counted."""
    process = shell(f"pidof {APP}")
    for _ in range(3):
        # Android's runtime collects its garbage when it gets this signal.
        shell(f"kill -10 {process}")
        time.sleep(2)
    memory = shell(f"dumpsys meminfo {process}")
    return {
        "process": int(process),
        "java": number(r"^\s*Java Heap:\s+(\d+)", memory) / 1000,
        "native": number(r"^\s*Native Heap:\s+(\d+)", memory) / 1000,
        "total": number(r"TOTAL PSS:\s+(\d+)", memory) / 1000 or number(r"^\s*TOTAL:?\s+(\d+)", memory) / 1000,
        "activities": number(r"Activities:\s+(\d+)", memory),
        "views": number(r"Views:\s+(\d+)", memory),
        "handles": sum(count for kind, count in open_handles().items() if not kind.startswith(OF_THE_EMULATOR)),
        "threads": int(shell(f"ls /proc/{process}/task | wc -l")),
        "engine": number(r"TOTAL PSS:\s+(\d+)", shell(f"dumpsys meminfo {ENGINE}", check=False)) / 1000,
    }


def open_handles():
    """What the app has open, by kind: files, connections, memory that it shares with Android."""
    lines = shell(f"ls -l /proc/$(pidof {APP})/fd").splitlines()
    return collections.Counter(re.sub(r"\d+", "#", line.split(" -> ", 1)[1]) for line in lines if " -> " in line)


def memory_by_kind():
    """What Android counts as the app's own, in kB: its heaps, libraries, graphics and so on."""
    table = shell(f"dumpsys meminfo $(pidof {APP})").split("App Summary")[0]
    return collections.Counter({
        name.strip(): int(size) for name, size in re.findall(r"^\s*([A-Za-z.][A-Za-z. ]*?)\s+(\d+)\s+\d+", table, re.M)
    })


def show_kinds(before):
    grown = {name: size - before[name] for name, size in memory_by_kind().items() if abs(size - before[name]) >= 100}
    print(f"  Memory in kB by kind: {dict(sorted(grown.items(), key=lambda one: -one[1]))}")


def show_growth(name, before):
    grown = open_handles() - before
    print(f"{name}: {dict(grown.most_common(12)) or 'nothing more is open'}", flush=True)


def turn(times):
    shell("settings put system accelerometer_rotation 0")
    for index in range(times * 2):
        shell(f"settings put system user_rotation {1 - index % 2}")
        time.sleep(1)


def share():
    shell(
        f"am start -W -a android.intent.action.SEND -t text/plain -n {APP}/com.ta7weel.app.ShareActivity "
        "--es android.intent.extra.TEXT https://www.facebook.com/share/v/1234567890123456789/"
    )
    time.sleep(1)
    shell("input keyevent KEYCODE_BACK")


def ended():
    states = [job["state"] for job in phone.jobs()]
    return states if all(state in ("Done", "Failed", "Cancelled", "Paused") for state in states) else None


def play_round(index, port):
    files = [SAMPLES / file for file, _ in CONVERSIONS]
    phone.start_files(files, [target for _, target in CONVERSIONS])
    downloads.submit(port)
    count = len(CONVERSIONS) + 1
    wait("the download to exist", lambda: len(phone.jobs()) == count, 30)
    turn(2)
    share()
    phone.go_home()
    phone.open_app()
    states = wait(f"the end of round {index}", ended, 600)
    failed = [job for job in phone.jobs() if job["state"] != "Done"]
    if len(failed) > EXPECTED_FAILURES or "Paused" in states or "Cancelled" in states:
        raise DrillFailed(f"Round {index} had other failures than usual: {failed}")
    phone.expect_empty_staging()
    expect(not shell(f"pidof {APP}:office", check=False), "LibreOffice is still there")


def tidy_up():
    """The next round begins without the jobs of this one, as when the user clears the list."""
    shell(f"rm -rf {SAVED} /sdcard/Download/drill-input*", check=False)
    as_app("rm -f files/*.*")
    shell(f"am start -W -n {phone.TEST_JOBS} --ez clear true")
    wait("an empty list", lambda: not phone.jobs(), 30)


def try_each(port):
    """Which kind of job keeps something. Each is done [AGAIN] times to fill the caches, and as often to measure."""
    play_round(0, port)
    tidy_up()
    for file, target in [*CONVERSIONS, ("Downloads", None), ("Turning and sharing", None)]:
        name = f"{file} to {target}" if target else file
        repeat(file, target, port)
        before, held, handles = measure(), memory_by_kind(), open_handles()
        repeat(file, target, port)
        after = measure()
        native, total = (after[kind] - before[kind] for kind in ("native", "total"))
        print(f"{name}: native {native:+.2f} MB, total {total:+.2f} MB")
        show_kinds(held)
        show_growth(name, handles)


def screens(port):
    """What opening and turning screens keeps, over a long time. Android's own settings show what is usual."""
    def turn_settings():
        shell(f"am start -W -n {SETTINGS}/.Settings")
        turn(AGAIN)

    def share_often():
        for _ in range(AGAIN):
            share()

    def download_often():
        repeat("Downloads", None, port)

    for name, app, work in (("Turning Android's settings", SETTINGS, turn_settings), ("Turning", APP, lambda: turn(AGAIN)),
                            ("Sharing", APP, share_often), ("Downloads", APP, download_often)):
        if app == APP:
            phone.open_app()
        for part in range(8):
            work()
            process = shell(f"pidof {app}")
            for _ in range(3):
                shell(f"kill -10 {process}")
                time.sleep(2)
            memory = shell(f"dumpsys meminfo {process}")
            native = number(r"^\s*Native Heap\s+(\d+)", memory)
            total = number(r"TOTAL PSS:\s+(\d+)", memory)
            print(f"{name}, {(part + 1) * AGAIN} times: native {native} kB, total {total} kB", flush=True)


def repeat(name, target, port):
    """One kind of job, [AGAIN] times. The app is open and its list empty afterwards."""
    if target:
        folder = pathlib.Path("/tmp/again")
        shutil.rmtree(folder, ignore_errors=True)
        folder.mkdir()
        file = SAMPLES / name
        copies = [shutil.copy(file, folder / f"again{index}{file.suffix}") for index in range(AGAIN)]
        phone.start_files(copies, [target] * AGAIN)
    for _ in range(AGAIN if not target else 0):
        if name == "Downloads":
            downloads.submit(port)
        else:
            turn(1)
            share()
    phone.open_app()
    if target or name == "Downloads":
        wait("the jobs to exist", lambda: len(phone.jobs()) == AGAIN, 30)
        # This looks at the memory and not at the speed. Slow machines need 42 s for each long video.
        wait(f"the end of {name}", ended, 1200)
    tidy_up()
    phone.open_app()


def compare(rounds):
    begin, end = rounds[WARM_UP:WARM_UP + 5], rounds[-5:]
    problems = []
    for name, most in (("java", MOST_MB), ("native", MOST_MB), ("total", 2 * MOST_MB), ("handles", MOST_HANDLES),
                       ("threads", MOST_HANDLES), ("activities", 0)):
        before = statistics.median(one[name] for one in begin)
        after = statistics.median(one[name] for one in end)
        print(f"{name}: {before:.1f} at first, {after:.1f} in the end")
        if after - before > most:
            problems.append(f"{name} grew from {before:.1f} to {after:.1f}")
    return problems


def main():
    each = sys.argv[1:] == ["each"]
    if sys.argv[1:] == ["once"]:
        adb("root")
        adb("wait-for-device")
        phone.fresh()
        phone.open_app()
        play_round(1, downloads.serve())
        print(f"All {len(CONVERSIONS)} conversions and the download ended as they should.")
        return
    if sys.argv[1:] == ["screens"]:
        adb("root")
        adb("wait-for-device")
        phone.fresh()
        phone.open_app()
        screens(downloads.serve())
        return
    minutes = int(sys.argv[1]) if len(sys.argv) > 1 and not each else 60
    adb("root")
    adb("wait-for-device")
    adb("logcat", "-G", "8M")
    phone.fresh()
    port = downloads.serve()
    phone.open_app()
    if each:
        try_each(port)
        return
    first = shell(f"pidof {APP}")
    rounds = []
    handles = held = None
    end = time.monotonic() + minutes * 60
    while time.monotonic() < end:
        play_round(len(rounds) + 1, port)
        tidy_up()
        phone.open_app()
        now = measure()
        rounds.append(now)
        print(f"Round {len(rounds)}:", ", ".join(f"{name} {value:.0f}" for name, value in now.items()), flush=True)
        expect(now["process"] == int(first), "Android ended the app, or it crashed")
        if len(rounds) == WARM_UP:
            handles, held = open_handles(), memory_by_kind()
    expect(len(rounds) >= WARM_UP + 10, f"Only {len(rounds)} rounds in {minutes} minutes say nothing")
    problems = compare(rounds)
    show_kinds(held)
    show_growth("More than at first is open", handles)
    expect(not problems, f"Memory is not given back: {problems}")
    done = len(rounds) * (len(CONVERSIONS) + 1)
    print(f"{len(rounds)} rounds with {done} jobs in {minutes} minutes, in one process.")


if __name__ == "__main__":
    try:
        main()
    except DrillFailed as problem:
        print(f"::error::{problem}")
        phone.explain()
        sys.exit(1)
