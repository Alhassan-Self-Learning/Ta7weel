#!/usr/bin/env python3
"""The six failure drills of the blueprint, with the real app on the emulator that is connected, and one more.

Each drill starts jobs that only count, breaks something, and then checks three things: the job is in the right
state, the finished file has every line exactly once, and nothing half written is left. The drills whose name begins
with "video" break the same things during real conversions, and "engine" crashes FFmpeg. Needs the debug app, or
with TA7WEEL_APP=com.ta7weel.app.rehearsal the release build with the same tools, which needs `adb root`.

Run all of them with `job_drills.py`, or some with `job_drills.py kill network`.
"""

import contextlib
import itertools
import json
import os
import pathlib
import re
import sqlite3
import subprocess
import sys
import tempfile
import time

APP = os.environ.get("TA7WEEL_APP", "com.ta7weel.app.debug")
# Android opens the private folder of a debug app to adb. Any other takes the rights of root.
IS_DEBUG = APP.endswith(".debug")
TEST_JOBS = f"{APP}/com.ta7weel.app.TestJobsActivity"
MAIN = f"{APP}/com.ta7weel.app.MainActivity"
SAVED = "/sdcard/Download/Ta7weel"
SAVED_VIDEOS = "/sdcard/Movies/Ta7weel"
SAVED_PICTURES = "/sdcard/Pictures/Ta7weel"
ENGINE = f"{APP}:engine"
LONG_VIDEO = pathlib.Path(__file__).parents[2] / "testing/src/main/assets/samples/clip-long.mp4"
LONG_VIDEO_MS = 30_000
LINE_BYTES = 9
LINES_PER_SECOND = 10
TRANSFER_JOB = 7001
rounds = itertools.count(1)


class DrillFailed(Exception):
    pass


def adb(*arguments, check=True, timeout=120):
    result = subprocess.run(["adb", *arguments], capture_output=True, timeout=timeout)
    if check and result.returncode != 0:
        raise DrillFailed(f"adb {' '.join(arguments)}: {result.stderr.decode(errors='replace').strip()}")
    return result.stdout


def shell(command, check=True):
    return adb("shell", command, check=check).decode(errors="replace").strip()


def inside(command):
    """[command] in the private folder of the app."""
    return f"run-as {APP} {command}" if IS_DEBUG else f"cd /data/data/{APP} && {command}"


def as_app(command, check=False):
    return shell(inside(command), check=check)


def give_to_app():
    """What root has written belongs to root. The app may only open what has its own name and its own label."""
    if not IS_DEBUG:
        # `stat -c %C` would be shorter, but Android 10 gives a label with it that does not exist.
        label = "$(ls -Zd . | grep -o 'u:object_r:[^ ]*')"
        as_app(f"chown -R $(stat -c %u:%g .) files && chcon -R {label} files", check=True)


def become_root():
    if IS_DEBUG:
        return

    def is_root():
        # The connection ends when the rights change, and once also by itself right after the start of an emulator.
        adb("wait-for-device", timeout=60)
        adb("root", check=False)
        adb("wait-for-device", timeout=60)
        return shell("id -u", check=False) == "0"

    wait("the rights of root", is_root, 60)


def query(sql, name="history.db"):
    """Copies the database out, because the emulators have no sqlite3. A copy taken during a write is tried again."""
    for _ in range(10):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, name)
            for ending in ("-wal", ""):
                data = adb("exec-out", inside(f"cat databases/{name}{ending} 2>/dev/null"), check=False)
                with open(path + ending, "wb") as file:
                    file.write(data)
            try:
                with sqlite3.connect(path) as database:
                    database.row_factory = sqlite3.Row
                    return [dict(row) for row in database.execute(sql)]
            except sqlite3.DatabaseError as problem:
                if "no such table" in str(problem):
                    return []
                time.sleep(0.3)
    raise DrillFailed("The database could not be read")


def jobs():
    return query("SELECT id, kind, state, error_code, interruptions FROM job ORDER BY created_at")


def wait(what, condition, seconds):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        value = condition()
        if value:
            return value
        time.sleep(0.2)
    raise DrillFailed(f"Not within {seconds} s: {what}. Jobs: {jobs()}")


def expect(condition, message):
    if not condition:
        raise DrillFailed(f"{message}. Jobs: {jobs()}")


def wait_for_states(expected, seconds):
    return wait(f"states {expected}", lambda: [job["state"] for job in jobs()] == expected, seconds)


def start(kind, seconds, count=1, extra=""):
    # Android 10 keeps the name of a file that was deleted without telling it, and then refuses that name.
    name = f"test{next(rounds)}"
    values = f"--es kind {kind} --ei seconds {seconds} --ei count {count} --es name {name}"
    shell(f"am start -W -n {TEST_JOBS} {values} {extra}")
    wait("the jobs to exist", lambda: len(jobs()) == count, 30)


def open_app():
    shell(f"am start -W -n {MAIN}")


def go_home():
    shell("input keyevent KEYCODE_HOME")


def staged_bytes(job):
    size = as_app(f"stat -c %s files/staging/{job}/count.txt 2>/dev/null")
    return int(size) if size.isdigit() else 0


def wait_for_percent(job, percent, seconds):
    size = seconds * LINES_PER_SECOND * LINE_BYTES * percent // 100
    wait(f"{percent}% of {job}", lambda: staged_bytes(job) >= size, seconds * 2 + 60)


def visible_files(folder=SAVED):
    """What the user could see. Android hides names that begin with a dot, and so does its own media provider."""
    names = shell(f"ls {folder} 2>/dev/null", check=False).splitlines()
    return [name for name in names if name.startswith("test")]


def expect_complete(seconds, count=1):
    lines = seconds * LINES_PER_SECOND
    expected = "".join(f"{number:0{LINE_BYTES - 1}d}\n" for number in range(1, lines + 1))
    names = visible_files()
    expect(len(names) == count, f"Expected {count} files, found {names}")
    for name in names:
        text = adb("exec-out", f"cat '{SAVED}/{name}'").decode(errors="replace")
        expect(text == expected, f"{name} has {len(text)} of {len(expected)} characters, or not the right ones")
    expect_empty_staging()


def expect_empty_staging():
    wait("an empty staging folder", lambda: not as_app("ls files/staging 2>/dev/null"), 10)


def kill_app():
    process = shell(f"pidof {APP}", check=False)
    expect(process, "The app does not run")
    # Android allows this signal here but not -9. No app handles it, so the process ends at once all the same.
    as_app(f"kill -TERM {process}", check=True)
    wait("the end of the process", lambda: process not in shell(f"pidof {APP}", check=False).split(), 10)


# 1. Kill the app at 10%, 50% and 99% of a job.


def drill_kill():
    for kind, percent in (("Conversion", 10), ("Conversion", 50), ("Conversion", 99), ("Download", 50)):
        fresh()
        start(kind, 30)
        go_home()
        job = jobs()[0]["id"]
        wait_for_percent(job, percent, 30)
        kill_app()
        expect(not visible_files() or percent == 99, "A file was visible before the job was done")
        open_app()
        wait_for_states(["Done"], 90)
        expect_complete(30)
        print(f"  {kind} killed at {percent}%: continued and finished")


# 2. Switch from Wi-Fi to mobile data, then turn on flight mode.


def flight_mode(on):
    if sdk() >= 30:
        shell(f"cmd connectivity airplane-mode {'enable' if on else 'disable'}")
    else:
        # Older versions let nobody but the user do this. No Wi-Fi and no mobile data are the same for the app.
        shell(f"svc data {'disable' if on else 'enable'}")
        if not on:
            shell("svc wifi enable")


def mobile_data():
    """2 is connected, 0 is not, and -1 means that the phone part of Android has said nothing yet."""
    return shell("dumpsys telephony.registry | grep -m1 mDataConnectionState", check=False).strip()


def connection():
    """What Android itself says about the network, to tell a fault of the emulator from one of the app."""
    network = shell("dumpsys connectivity | grep -m1 'Active default network'", check=False)
    return f"{network}. Mobile: {mobile_data()}"


def waiting_reasons():
    """What Android still waits for before it runs the app's jobs, and what it did with them lately."""
    lines = shell(f"dumpsys jobscheduler {APP}", check=False).splitlines()
    return "\n".join([line[:300] for line in lines if APP in line or re.search(
        r"onstraint|Ready|satisfied|Network|network|Signal|signal|Standby|Enqueue|Run time|backoff|failures|Stop|"
        r"User-initiated|Pending|START|STOP", line)][:200])


def prepare_mobile_data():
    """The emulator's modem sometimes does not connect. Turning flight mode on and off starts it again."""
    shell("svc data enable")
    if mobile_data().endswith("=2"):
        return
    print(f"  No mobile data before the drill. {connection()}")
    print(shell("ps -A -o PID,ETIME,NAME | grep -E 'phone|radio|ril'", check=False))
    log = adb("logcat", "-d", "-b", "events,main,system,crash", check=False).decode(errors="replace").splitlines()
    ends = re.compile(r"(am_proc_died|am_kill|lowmemorykiller|has died|Fatal signal).*(phone|radio|ril)", re.I)
    print("\n".join([line[:200] for line in log if ends.search(line)][-20:]))
    flight_mode(True)
    time.sleep(3)
    flight_mode(False)
    try:
        wait("mobile data", lambda: mobile_data().endswith("=2"), 60)
    except DrillFailed:
        # Not every version says it in this way. The drill finds out.
        pass
    print(f"  After restarting the modem. {connection()}")


def drill_network():
    prepare_mobile_data()
    start("Download", 60)
    job = jobs()[0]["id"]
    wait_for_percent(job, 10, 60)
    try:
        shell("svc wifi disable")
        time.sleep(8)
        state = jobs()[0]
        expect(state["state"] in ("Running", "Waiting", "Queued"), "Mobile data ended the job")
        print(f"  On mobile data after 8 s: {state['state']}")
        wait_for_percent(job, 30, 60)
        flight_mode(True)
        wait_for_states(["Waiting"], 30)
        expect(jobs()[0]["error_code"] == "NoConnection", "The wrong reason")
        expect(not visible_files(), "A file was visible before the job was done")
        go_home()
        before = staged_bytes(job)
        expect(before > 0, "The first part is lost")
    except DrillFailed:
        print(f"  {connection()}")
        print(waiting_reasons())
        raise
    finally:
        # The drills after this one need the network too.
        flight_mode(False)
        shell("svc wifi enable")
    try:
        # Nobody opens the app. Android has to start the download again by itself.
        wait_for_states(["Done"], 240)
        print("  Continued by itself when the connection was back")
    finally:
        if jobs()[0]["state"] != "Done":
            print(f"  {connection()}")
            print(waiting_reasons())
    expect_complete(60)


# 3. Fill the storage during a job.


@contextlib.contextmanager
def full_storage():
    fill = "/data/local/tmp/fill"
    try:
        blocks, size = shell("stat -f -c '%a %S' /data").split()
        shell(f"fallocate -l {int(blocks) * int(size) - 120 * 1024 * 1024} {fill}")
        yield
    finally:
        shell(f"rm -f {fill}")


def drill_storage():
    start("Conversion", 60)
    job = jobs()[0]["id"]
    wait_for_percent(job, 10, 60)
    with full_storage():
        wait_for_states(["Failed"], 30)
        expect(jobs()[0]["error_code"] == "NotEnoughSpace", "The wrong reason")
        expect(not visible_files(), "An incomplete file is visible")
        expect_empty_staging()
    print("  Failed with the right reason, and left nothing behind")


# 4. Restart the phone with jobs in the queue.


def restart_phone():
    adb("reboot")
    time.sleep(10)
    adb("wait-for-device", timeout=300)
    wait("the restart", lambda: shell("getprop sys.boot_completed", check=False) == "1", 300)
    become_root()
    wait("the storage", lambda: shell(f"ls -d {SAVED[:7]}", check=False) and as_app("ls databases"), 120)


def drill_restart():
    start("Conversion", 20, count=3)
    job = jobs()[0]["id"]
    wait_for_percent(job, 50, 20)
    restart_phone()
    print(f"  After the restart: {[job['state'] for job in jobs()]}")
    try:
        wait_for_states(["Done"] * 3, 90)
        print("  Finished without anyone opening the app")
    except DrillFailed:
        print(f"  Android gave no time in 90 s: {[job['state'] for job in jobs()]}. Opening the app")
        open_app()
        wait_for_states(["Done"] * 3, 120)
    expect_complete(20, count=3)


# 5. Remove access to the chosen folder, or delete the input, during a job.


def drill_files():
    name = "drill-input.txt"
    start("Conversion", 15, count=2, extra=f"--es input {name}")
    job = jobs()[0]["id"]
    wait_for_percent(job, 20, 15)
    shell(f"rm /sdcard/Download/{name}")
    wait_for_states(["Done", "Paused"], 60)
    expect(jobs()[1]["error_code"] == "InputUnreadable", "The wrong reason")
    expect_complete(15)
    print("  Without its input the next job is paused, and says why")

    fresh()
    # A folder that Ta7weel may not use, as after the user took the permission back.
    folder = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
    settings = json.dumps({"save_folder": folder}).replace('"', '\\"')
    as_app("mkdir -p files/datastore", check=True)
    as_app(f"sh -c 'echo \"{settings}\" > files/datastore/settings.json'")
    give_to_app()
    start("Conversion", 5)
    wait_for_states(["Done"], 60)
    problem = query("SELECT folder_problem FROM output")[0]["folder_problem"]
    expect(problem == "AccessLost", f"The user is told {problem}")
    expect_complete(5)
    print("  Without its folder the file is in the shared one, and the history says why")


# 6. Reach the background limit of Android, shortened from six hours to some seconds.


@contextlib.contextmanager
def short_limit():
    limit = "activity_manager media_processing_fgs_timeout_duration"
    shell(f"device_config put {limit} 10000")
    try:
        yield
    finally:
        shell(f"device_config delete {limit}", check=False)


def drill_limit():
    if sdk() >= 34:
        start("Download", 40)
        go_home()
        wait_for_percent(jobs()[0]["id"], 20, 40)
        print("  " + shell(f"cmd jobscheduler timeout {APP} {TRANSFER_JOB}", check=False))
        wait_for_states(["Queued"], 20)
        # Android's own back-off can take long, and the drill has no time for it.
        shell(f"cmd jobscheduler run -f {APP} {TRANSFER_JOB}", check=False)
        try:
            wait_for_states(["Done"], 90)
        except DrillFailed:
            print("  Android did not start it again. Opening the app")
            open_app()
            wait_for_states(["Done"], 90)
        expect_complete(40)
        print("  A download that Android stopped went on")
        fresh()
    if sdk() < 35:
        print("  This version of Android has no limit for conversions")
        return
    with short_limit():
        start("Conversion", 60)
        go_home()
        wait_for_states(["Paused"], 60)
        expect(jobs()[0]["error_code"] == "TimeLimit", "The wrong reason")
        expect(not visible_files(), "An incomplete file is visible")
        time.sleep(8)
        expect(shell(f"pidof {APP}", check=False), "Android ended the app, because the service was still there")
        expect(jobs()[0]["state"] == "Paused", "It started again by itself")
    open_app()
    wait_for_states(["Done"], 120)
    expect_complete(60)
    print("  The limit paused the conversion, and opening the app continued it")


# 7. The same with real videos. The network is the business of download_drills.py.


def unfinished_videos(job):
    """What a run has written so far, and not the copy of the input."""
    names = as_app(f"ls files/staging/{job} 2>/dev/null").splitlines()
    return [name for name in names if not name.startswith("input.")]


def percent_of(job):
    found = query(f"SELECT percent FROM job_progress WHERE job_id = '{job}'")
    return (found[0]["percent"] or 0) if found else 0


def start_files(files, targets):
    """One conversion for each of [files], a list of paths on this machine, all in one batch."""
    names = [pathlib.Path(file).name for file in files]
    shell("rm -rf /data/local/tmp/files && mkdir /data/local/tmp/files")
    adb("push", *map(str, files), "/data/local/tmp/files/")
    shell("chmod -R a+rX /data/local/tmp/files")
    as_app("mkdir -p files", check=True)
    for name in names:
        as_app(f"cp /data/local/tmp/files/{name} files/{name}", check=True)
    give_to_app()
    before = len(jobs())
    lists = f"--es video {','.join(names)} --es target {','.join(targets)}"
    shell(f"am start -W -n {TEST_JOBS} {lists} --es name test{next(rounds)}")
    wait("the jobs to exist", lambda: len(jobs()) == before + len(names), 30)


def start_video(extra=""):
    adb("push", str(LONG_VIDEO), "/data/local/tmp/drill.mp4")
    as_app("mkdir -p files", check=True)
    as_app("cp /data/local/tmp/drill.mp4 files/drill.mp4", check=True)
    give_to_app()
    shell(f"am start -W -n {TEST_JOBS} --es video drill.mp4 --es name test{next(rounds)} {extra}")
    return wait("the job to exist", jobs, 30)[0]["id"]


def wait_for_video(job, percent):
    ended = ("Done", "Failed", "Paused")
    wait(f"{percent}% of the video", lambda: percent_of(job) >= percent or jobs()[0]["state"] in ended, 240)


def drill_video():
    began = time.monotonic()
    job = start_video()
    go_home()
    wait_for_video(job, 15)
    reached = percent_of(job)
    kill_app()
    expect(jobs()[0]["state"] == "Running", "The drill came too late. It needs a longer video")
    expect(not visible_files(SAVED_VIDEOS), "A file was visible before the job was done")
    first = unfinished_videos(job)
    expect(len(first) == 1, f"Expected one unfinished file, found {first}")
    print(f"  Killed at {reached}%, {time.monotonic() - began:.0f} s after the start")
    open_app()
    wait("the second run", lambda: jobs()[0]["interruptions"] == 1, 30)
    # Nothing of the first run may stay, whether the second one is still at it or already done.
    wait("the end of the unfinished file", lambda: first[0] not in unfinished_videos(job), 30)
    wait_for_states(["Done"], 300)
    output = expect_whole_videos(1)
    print(f"  Back in the queue, and done again from the start: {output[0]}")


def expect_whole_videos(count):
    """As many as expected, each with its index, its size and its length, and nothing beside them."""
    output = query("SELECT name, size, height, duration_ms FROM output")
    names = visible_files(SAVED_VIDEOS)
    expected = sorted(video["name"] for video in output)
    expect(len(output) == count and sorted(names) == expected, f"Expected {count} files, found {names} and {output}")
    for video in output:
        data = adb("exec-out", f"cat '{SAVED_VIDEOS}/{video['name']}'")
        expect(len(data) == video["size"] and b"moov" in data, f"The file has {len(data)} bytes, or no index")
        expect(video["height"] == 480, f"The wrong size: {video}")
        expect(abs(video["duration_ms"] - LONG_VIDEO_MS) <= 500, f"The wrong length: {video}")
    expect_empty_staging()
    return output


def drill_video_storage():
    job = start_video()
    wait_for_video(job, 10)
    with full_storage():
        wait_for_states(["Failed"], 60)
        expect(jobs()[0]["error_code"] == "NotEnoughSpace", "The wrong reason")
        expect(not visible_files(SAVED_VIDEOS), "An incomplete file is visible")
        expect_empty_staging()
    print("  Failed with the right reason, and left nothing behind")


def drill_video_files():
    job = start_video("--ei count 2")
    wait_for_video(job, 10)
    shell("rm /sdcard/Download/drill-input-*")
    wait_for_states(["Done", "Paused"], 300)
    expect(jobs()[1]["error_code"] == "InputUnreadable", "The wrong reason")
    expect_whole_videos(1)
    print("  The first had its input open and finished. The next one is paused, and says why")


def drill_video_limit():
    if sdk() < 35:
        print("  This version of Android has no limit for conversions")
        return
    with short_limit():
        start_video("--ei count 2")
        go_home()
        wait("the pause", lambda: jobs()[0]["state"] == "Paused", 90)
        expect(jobs()[0]["error_code"] == "TimeLimit", "The wrong reason")
        expect(jobs()[1]["state"] in ("Paused", "Queued"), "The next one runs without any time left")
        expect(not visible_files(SAVED_VIDEOS), "An incomplete file is visible")
        time.sleep(8)
        expect(shell(f"pidof {APP}", check=False), "Android ended the app, because the service was still there")
    open_app()
    wait_for_states(["Done", "Done"], 400)
    expect_whole_videos(2)
    print("  The limit paused both, and opening the app continued them")


def drill_video_restart():
    job = start_video("--ei count 2")
    wait_for_video(job, 30)
    restart_phone()
    print(f"  After the restart: {[job['state'] for job in jobs()]}")
    try:
        wait_for_states(["Done"] * 2, 120)
        print("  Finished without anyone opening the app")
    except DrillFailed:
        print(f"  Android gave no time in 120 s: {[job['state'] for job in jobs()]}. Opening the app")
        open_app()
        wait_for_states(["Done"] * 2, 300)
    expect_whole_videos(2)


# 8. Crash FFmpeg in the middle of a conversion, with another one behind it.


def freeze_ffmpeg():
    """
    Stops FFmpeg as soon as it has noted its first picture. The emulator does it by itself, because a fast one is
    done with the whole video before adb has asked twice.
    """
    loop = (
        "for i in $(seq 2400); do for steps in files/staging/*/*steps*; do if [ -s $steps ]; "
        f"then kill -STOP $(pidof {ENGINE}); exit; fi; done; sleep 0.05; done; exit 1"
    )
    return subprocess.Popen(["adb", "shell", inside(f"sh -c '{loop}'")], stdout=subprocess.DEVNULL)


def drill_engine():
    freezing = freeze_ffmpeg()
    start_video("--es target WebP --ei count 2")
    expect(freezing.wait(timeout=240) == 0, "FFmpeg was never seen at work")
    app = shell(f"pidof {APP}", check=False)
    engine = shell(f"pidof {ENGINE}", check=False)
    expect(app and engine and app != engine, f"One process each was expected, not {app} and {engine}")
    expect(jobs()[0]["state"] == "Running", "The drill came too late")
    # What a fault in the code of FFmpeg looks like to Android. It takes effect when the process goes on.
    as_app(f"kill -SEGV {engine}", check=True)
    as_app(f"kill -CONT {engine}")
    wait_for_states(["Failed", "Done"], 300)
    expect(jobs()[0]["error_code"] == "Unknown", "The wrong reason")
    expect(shell(f"pidof {APP}", check=False) == app, "The app ended together with FFmpeg")
    names = visible_files(SAVED_PICTURES)
    output = query("SELECT name, size, duration_ms FROM output")
    expect(len(output) == 1 and names == [output[0]["name"]], f"Expected one file, found {names} and {output}")
    expect(abs(output[0]["duration_ms"] - LONG_VIDEO_MS) <= 500, f"The wrong length: {output}")
    expect_empty_staging()
    print(f"  One job failed, the app stayed open, and the next job worked: {output[0]}")


DRILLS = {
    "kill": drill_kill,
    "video": drill_video,
    "video-storage": drill_video_storage,
    "video-files": drill_video_files,
    "video-limit": drill_video_limit,
    "engine": drill_engine,
    "network": drill_network,
    "storage": drill_storage,
    "files": drill_files,
    "limit": drill_limit,
    # Last, because an emulator that does not come back would stop the others.
    "video-restart": drill_video_restart,
    "restart": drill_restart,
}


def sdk():
    return int(re.match(r"\d+", shell("getprop ro.build.version.sdk")).group())


def fresh():
    """An app that was just installed. Files it saved earlier are removed too."""
    # Android 10 opens an app again whose data is deleted while it is on the screen. It loses track of that process,
    # because it still clears up the old one, and then ends it with a fault of its own.
    go_home()
    shell(f"pm clear {APP}")
    shell(f"am force-stop {APP}")
    wait("the end of the app", lambda: not shell(f"pidof {APP}", check=False), 20)
    delete_saved(f"{SAVED} {SAVED_VIDEOS} {SAVED_PICTURES} /sdcard/Download/drill-input*")


def delete_saved(paths):
    """Deletes what the app has saved. [paths] are for the shell, with a space between them."""
    if not IS_DEBUG:
        # Android does not notice when root deletes a file, and would keep its name for the app of before.
        for name in ("%/Ta7weel/%", "%/Download/drill-input%"):
            where = f"_data LIKE '{name}'"
            shell(f'content delete --uri content://media/external/file --where "{where}"', check=False)
    shell(f"rm -rf {paths}", check=False)


def explain():
    print("::group::What the app and Android said")
    log = adb("logcat", "-d", "-t", "12000", check=False).decode(errors="replace").splitlines()
    # The commands of the drills themselves would fill the whole report.
    log = [line for line in log if " adbd " not in line]
    interesting = re.compile(r"ta7weel|Ta7weel|JobScheduler|WM-|AndroidRuntime|ForegroundService|FgsTimeout", re.I)
    print("\n".join([line[:300] for line in log if interesting.search(line)][-150:]))
    print("::endgroup::")


def main():
    names = sys.argv[1:] or list(DRILLS)
    become_root()
    failed = []
    for name in names:
        print(f"Drill: {name}", flush=True)
        began = time.monotonic()
        try:
            fresh()
            DRILLS[name]()
            print(f"  PASSED in {time.monotonic() - began:.0f} s", flush=True)
        except (DrillFailed, subprocess.TimeoutExpired, IndexError, ValueError) as problem:
            failed.append(name)
            print(f"::error::Drill {name} failed: {problem}", flush=True)
            explain()
    if failed:
        sys.exit(1)
    print(f"All {len(names)} drills passed on API {sdk()}.")


if __name__ == "__main__":
    main()
