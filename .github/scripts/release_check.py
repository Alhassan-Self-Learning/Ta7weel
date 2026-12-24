#!/usr/bin/env python3
"""Tests the real release app on the emulator that is connected, from outside, the way a person uses it.

Nothing is added to the app for this. Another app shares files with it, and the script reads the screen and taps. It
checks a new installation, the update from the release before, an update in the middle of a conversion, and the report
after a crash. Needs `adb root`, to compare what the app has stored.

`release_check.py <new.apk> <previous.apk> <sharing.apk> [step...]`. The last APK is the one of the emulator tests, which
has the app that shares. All of them are signed with the same test key.
"""

import hashlib
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree

os.environ["TA7WEEL_APP"] = "com.ta7weel.app"

import job_drills as phone  # noqa: E402 - it reads the name of the app when it is loaded
from job_drills import APP, DrillFailed, adb, as_app, expect, query, shell, wait  # noqa: E402

SENDER = "com.ta7weel.app.debug.test/org.example.sharing.SendActivity"
SAMPLES = pathlib.Path(__file__).parents[2] / "testing/src/main/assets"
OPEN_LINK = "https://raw.githubusercontent.com/Alhassan-Self-Learning/Ta7weel/main/testing/src/main/assets/samples/clip.mkv"
FOLDERS = [f"/sdcard/{name}/Ta7weel" for name in ("Pictures", "Movies", "Music", "Download", "Documents")]
WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
# What is shared, its type, the format to choose, and how the result begins (from the given byte on).
CONVERSIONS = [
    ("holiday.jpg", "image/jpeg", "PNG", 0, b"\x89PNG"),
    ("three-pages.pdf", "application/pdf", "JPEG", 0, b"\xff\xd8\xff"),
    ("report.docx", WORD, "PDF", 0, b"%PDF"),
    ("sound.flac", "audio/flac", "MP3", 0, b"ID3"),
    ("clip-long.mp4", "video/mp4", "GIF", 0, b"GIF8"),
]
PRESET = "Myphotos"


# The screen


def screen():
    """Everything that TalkBack could read, with its place."""
    for _ in range(15):
        # It refuses while something moves.
        said = shell("rm -f /data/local/tmp/screen.xml; uiautomator dump /data/local/tmp/screen.xml 2>&1", check=False)
        if "dumped to" in said:
            text = adb("exec-out", "cat /data/local/tmp/screen.xml").decode(errors="replace")
            return list(ElementTree.fromstring(text).iter("node"))
        time.sleep(0.5)
    raise DrillFailed(f"The screen could not be read: {said}")


def texts():
    return [text for node in screen() for text in (node.get("text"), node.get("content-desc")) if text]


def places(text, nodes):
    found = []
    for node in nodes:
        if text in (node.get("text"), node.get("content-desc")):
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
            if right > left and bottom > top:
                found.append(((left + right) // 2, (top + bottom) // 2))
    return found


def see(text, seconds=40):
    try:
        return wait(f'"{text}" on the screen', lambda: places(text, screen()), seconds)
    except DrillFailed as problem:
        raise DrillFailed(f"{problem}. On the screen: {texts()}") from None


def see_part(text, seconds=40):
    return wait(f'"{text}" somewhere on the screen', lambda: any(text in one for one in texts()), seconds)


def tap(text, seconds=40, last=False):
    x, y = see(text, seconds)[-1 if last else 0]
    shell(f"input tap {x} {y}")


def scroll_to(text):
    """Scrolls down until it is there, and returns its place."""
    width, height = map(int, re.findall(r"\d+", shell("wm size").splitlines()[-1])[-2:])
    for _ in range(12):
        found = places(text, screen())
        # Not under the bar at the bottom, where a tap would hit something else.
        if found and found[0][1] < height * 0.85:
            return found[0]
        shell(f"input swipe {width // 2} {height * 7 // 10} {width // 2} {height * 4 // 10} 400")
        time.sleep(0.7)
    raise DrillFailed(f'"{text}" is not on this page: {texts()}')


def tap_below(text):
    x, y = scroll_to(text)
    shell(f"input tap {x} {y}")


def back():
    shell("input keyevent KEYCODE_BACK")


# The app


def install(apk, *options):
    adb("install", *options, apk, timeout=300)


def version():
    package = shell(f"dumpsys package {APP}")
    return re.search(r"versionName=(\S+)", package).group(1), int(re.search(r"versionCode=(\d+)", package).group(1))


def remove():
    adb("uninstall", APP, check=False)
    # Android does not notice when root deletes a file, and would keep its name for the app of before.
    shell("content delete --uri content://media/external/file --where \"_data LIKE '%/Ta7weel/%'\"", check=False)
    shell(f"rm -rf {' '.join(FOLDERS)}", check=False)


def share(name, kind):
    shell(f"am start -W -n {SENDER} --es receiver {APP} --es type '{kind}' --esa files {name}")


def share_link(link):
    shell(f"am start -W -n {SENDER} --es receiver {APP} --es type text/plain --es text '{link}'")


def convert(name, kind, target, before_start=lambda: None):
    """Returns when the job exists."""
    count = len(phone.jobs())
    share(name, kind)
    see("Convert to")
    tap(target)
    before_start()
    tap("Convert")
    wait("the new job", lambda: len(phone.jobs()) == count + 1, 60)


def expect_all_done(seconds):
    states = lambda: [job["state"] for job in phone.jobs()]  # noqa: E731
    wait("the end of all jobs", lambda: all(state in ("Done", "Failed", "Paused") for state in states()), seconds)
    expect(set(states()) == {"Done"}, "Not every job is done")
    phone.expect_empty_staging()


def saved_files():
    """Every finished file with its checksum."""
    lines = shell(f"sha256sum {' '.join(folder + '/*' for folder in FOLDERS)} 2>/dev/null", check=False).splitlines()
    return dict(reversed(line.split(maxsplit=1)) for line in lines)


def content(path, count):
    return adb("exec-out", f"head -c {count} '{path}'")


def expect_result(name, offset, beginning):
    """The file made from [name] is there, as large as the library says, and begins as its format does."""
    stem = pathlib.Path(name).stem
    rows = [row for row in query("SELECT name, size FROM output") if row["name"].startswith(stem)]
    expect(rows, f"The library has nothing made from {name}")
    for row in rows:
        paths = [path for path in saved_files() if path.endswith(f"/{row['name']}")]
        expect(len(paths) == 1, f"{row['name']} is in {paths}")
        size = int(shell(f"stat -c %s '{paths[0]}'"))
        expect(size == row["size"] > 0, f"{row['name']} has {size} bytes, and the library says {row['size']}")
        found = content(paths[0], 16)
        expect(found[offset:].startswith(beginning), f"{row['name']} begins with {found}")


def stored():
    """What an update must not lose."""
    return {
        "jobs": query("SELECT * FROM job ORDER BY created_at, id"),
        "batches": query("SELECT * FROM batch ORDER BY created_at, id"),
        "library": query("SELECT * FROM output ORDER BY created_at, id"),
        "presets": query("SELECT * FROM preset ORDER BY id", "presets.db"),
        "settings": as_app("cat files/datastore/settings.json"),
        "look": as_app("cat shared_prefs/appearance.xml"),
        "files": saved_files(),
    }


def expect_same(before, after):
    for name, old in before.items():
        new = after[name]
        if isinstance(old, list):
            # A newer version may add columns.
            new = [{column: row.get(column) for column in old[0]} for row in new] if old else new
        expect(old and old == new, f"The {name} changed from {old} to {new}")
    print(f"  Kept: {', '.join(f'{len(value)} {name}' for name, value in before.items() if not isinstance(value, str))}, "
          "the settings and the look")


def fill():
    """What someone has after a while: other settings, a preset, tasks and files."""
    phone.open_app()
    tap("Settings")
    tap_below("Dark")
    tap_below("Keep the location in photos")
    wait("the setting", lambda: '"keep_location":true' in as_app("cat files/datastore/settings.json").replace(" ", ""), 20)
    back()

    def save_preset():
        tap_below("Save as preset")
        see("Name")
        shell(f"input text {PRESET}")
        tap("Save")
        wait("the preset", lambda: query(f"SELECT * FROM preset WHERE name = '{PRESET}'", "presets.db"), 20)

    convert("holiday.jpg", "image/jpeg", "WebP", save_preset)
    convert("three-pages.pdf", "application/pdf", "TXT")
    expect_all_done(180)


def expect_shown():
    """The same again, as the user sees it."""
    shell(f"am force-stop {APP}")
    phone.open_app()
    scroll_to(PRESET)
    tap("Library")
    scroll_to("three-pages.txt")
    scroll_to("holiday.webp")
    tap("Activity")
    see("holiday.jpg")


# The steps


def check_new(new, _):
    remove()
    install(new)
    name, code = version()
    expect("DEBUGGABLE" not in shell(f"dumpsys package {APP} | grep -i flags"), "It is a debug app")
    phone.open_app()
    tap("Settings")
    scroll_to(f"Ta7weel {name}")
    print(f"  Installed and open: {name} ({code})")
    phone.go_home()
    for file, kind, target, _, _ in CONVERSIONS:
        convert(file, kind, target)
    expect_all_done(600)
    for file, _, target, offset, beginning in CONVERSIONS:
        expect_result(file, offset, beginning)
        print(f"  {file} became {target}")


def check_download(new, _):
    """A real file over an encrypted connection, because the emulator tests use a server without one."""
    remove()
    install(new)
    phone.open_app()
    share_link(OPEN_LINK)
    tap("Download")
    wait("the job", phone.jobs, 60)
    expect_all_done(240)
    original = hashlib.sha256((SAMPLES / "samples/clip.mkv").read_bytes()).hexdigest()
    expect(list(saved_files().values()) == [original], f"The file differs: {saved_files()}")
    print("  Downloaded, and equal to the original")


def check_update(new, previous):
    remove()
    install(previous)
    old = version()
    fill()
    expect_shown()
    before = stored()
    install(new, "-r")
    now = version()
    expect(now[1] > old[1], f"{now} is not newer than {old}")
    phone.open_app()
    expect_shown()
    expect_same(before, stored())
    convert("three-pages.pdf", "application/pdf", "JPEG")
    expect_all_done(180)
    print(f"  Updated from {old[0]} ({old[1]}) to {now[0]} ({now[1]}), and it still converts")


def check_busy_update(new, previous):
    """Android ends the app for an update. The conversion has to begin again in the new version."""
    remove()
    install(previous)
    phone.open_app()
    convert("clip-long.mp4", "video/mp4", "GIF")
    wait("the conversion", lambda: phone.jobs()[0]["state"] == "Running", 60)
    install(new, "-r")
    state = phone.jobs()[0]["state"]
    expect(state == "Running", f"The update came too late, the job is {state}")
    phone.open_app()
    expect_all_done(300)
    expect_result("clip-long.mp4", 0, b"GIF8")
    print("  A conversion that the update cut off was finished by the new version")


def check_crash(new, _):
    remove()
    install(new)
    shell("settings put global hide_error_dialogs 1")
    phone.open_app()
    see("Choose files")
    expect(not as_app("ls files | grep crash"), "There is a report before any crash")
    # By its number, because the engine has a process of the same app.
    shell(f"am crash $(pidof {APP})")
    wait("the end of the app", lambda: not shell(f"pidof {APP}", check=False), 20)
    report = as_app("cat files/crash-report.txt")
    expect(re.search(r"^android\.app\.RemoteServiceException\S*\n\tat ", report, re.M), f"The report says: {report}")
    phone.open_app()
    see("Ta7weel stopped last time")
    tap("Read the report")
    see_part("RemoteServiceException")
    tap("Delete")
    see("No crash report")
    expect(not as_app("ls files | grep crash"), "The report is still there")
    print("  The crash left a report, the app showed it, and deleted it")


STEPS = {
    "new": check_new,
    "download": check_download,
    "update": check_update,
    "busy-update": check_busy_update,
    "crash": check_crash,
}


def main():
    new, previous, sharing, *names = sys.argv[1:]
    phone.become_root()
    # Moving parts only make the screen harder to read.
    for scale in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        shell(f"settings put global {scale} 0")
    install(sharing, "-r", "-t")
    failed = []
    for name in names or STEPS:
        print(f"Release: {name}", flush=True)
        began = time.monotonic()
        try:
            STEPS[name](new, previous)
            print(f"  PASSED in {time.monotonic() - began:.0f} s", flush=True)
        except (DrillFailed, subprocess.TimeoutExpired, IndexError, ValueError, AttributeError) as problem:
            failed.append(name)
            print(f"::error::Release check {name} failed: {problem}", flush=True)
            phone.explain()
    remove()
    if failed:
        sys.exit(1)
    print(f"The release app passed on API {phone.sdk()}.")


if __name__ == "__main__":
    main()
