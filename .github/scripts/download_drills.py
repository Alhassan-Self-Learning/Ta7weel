#!/usr/bin/env python3
"""Failure drills for downloads, with the real app and a server on this machine.

The app loads one file slowly. Each drill disturbs that, and then compares the checksum of the saved file with
the one on the server. It also reads what the app asked for, because starting again would give the same checksum.

Run all of them with `download_drills.py`, or some with `download_drills.py network`.
"""

import contextlib
import hashlib
import random
import re
import shlex
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import job_drills as phone
from job_drills import APP, DrillFailed, adb, as_app, expect, query, shell, wait, wait_for_states

MOVIES = "/sdcard/Movies/Ta7weel"
MUSIC = "/sdcard/Music/Ta7weel"
SIZE = 40_000_000
BYTES_PER_SECOND = 2_000_000


def film(seed):
    """Begins like an MP4 file, and is noise after that."""
    return b"\x00\x00\x00\x10ftypisom\x00\x00\x00\x00" + random.Random(seed).randbytes(SIZE - 16)


class Server(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    content = b""
    e_tag = ""
    requests = []
    speed = BYTES_PER_SECOND
    # How much one connection brings before it breaks. None is everything.
    cut_after = None
    is_away = False

    @classmethod
    def put(cls, content, e_tag):
        """A server without any trouble, with [content]."""
        cls.content, cls.e_tag = content, e_tag
        cls.speed, cls.cut_after, cls.is_away = BYTES_PER_SECOND, None, False
        cls.requests.clear()

    def do_HEAD(self):
        self.answer(with_body=False)

    def do_GET(self):
        self.answer(with_body=True)

    def answer(self, with_body):
        if Server.is_away:
            self.close_connection = True
            return
        content, e_tag = Server.content, Server.e_tag
        asked = re.fullmatch(r"bytes=(\d+)-", self.headers.get("Range", ""))
        first = int(asked.group(1)) if asked and self.headers.get("If-Range", e_tag) == e_tag else 0
        if with_body:
            Server.requests.append((self.headers.get("Range"), first))
        if first >= len(content):
            self.send_response(416)
            self.send_header("Content-Range", f"bytes */{len(content)}")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send_response(206 if first else 200)
        if first:
            self.send_header("Content-Range", f"bytes {first}-{len(content) - 1}/{len(content)}")
        self.send_header("Content-Length", str(len(content) - first))
        self.send_header("Content-Type", "video/mp4")
        self.send_header("ETag", e_tag)
        self.end_headers()
        if not with_body:
            return
        step = Server.speed // 20
        end = first + (Server.cut_after or len(content))
        try:
            for start in range(first, len(content), step):
                if Server.is_away or start >= end:
                    self.close_connection = True
                    return
                self.wfile.write(content[start:start + step])
                time.sleep(1 / 20)
        except OSError:
            # The app or the network ended the connection, which is what the drills are for.
            self.close_connection = True

    def log_message(self, *_):
        pass


def put(seed):
    # The requests stay, because a drill can change the file in the middle.
    content = film(seed)
    Server.content, Server.e_tag = content, f'"{seed}"'


def connect(port):
    """Returns the address of this machine for the app.

    From Android 17 on, an app needs a permission for addresses in the home network, and the emulator's host has
    one of those. There the port goes through adb, which does not depend on the network of the emulator.
    """
    if phone.sdk() < 37:
        return "10.0.2.2"
    adb("reverse", f"tcp:{port}", f"tcp:{port}")
    return "127.0.0.1"


def ask_app(port, extra=""):
    """Gives the app a link to what the server has, and returns the name of the file."""
    name = f"drill{next(phone.rounds)}.mp4"
    link = f"http://files.ta7weel.test:{port}/{name}"
    shell(f"am start -W -n {phone.TEST_JOBS} --es link {shlex.quote(link)} --es server {connect(port)} {extra}")
    return name


def submit(port, cut_after=None):
    """Asks the app for a new file on a new server, and returns its name."""
    Server.put(film(1), '"1"')
    Server.cut_after = cut_after
    return ask_app(port)


def start(port, cut_after=None):
    submit(port, cut_after)
    wait("the job to exist", lambda: len(phone.jobs()) == 1, 30)
    return phone.jobs()[0]["id"]


def staged(job):
    size = as_app(f"stat -c %s files/staging/{job}/download.part 2>/dev/null")
    return int(size) if size.isdigit() else 0


def wait_for_part(job, percent):
    wait(f"{percent}% of the file", lambda: staged(job) >= len(Server.content) * percent // 100, 120)


def saved():
    names = shell(f"ls {MOVIES} 2>/dev/null", check=False).splitlines()
    return [name for name in names if name.startswith("drill")]


def expect_same_file():
    names = saved()
    expect(len(names) == 1, f"Expected one file, found {names}")
    there = shell(f"sha256sum '{MOVIES}/{names[0]}'").split()[0]
    expect(there == hashlib.sha256(Server.content).hexdigest(), "The checksum differs")
    phone.expect_empty_staging()


def expect_continued(percent):
    """The last request asked for the rest, and got only that."""
    print(f"  The app asked for: {Server.requests}")
    expect(Server.requests[-1][1] >= SIZE * percent // 100, "It loaded again what it had")


def expect_little_repeated(before):
    """The blueprint allows one megabyte. [before] is what was on the phone when the app ended."""
    repeated = before - Server.requests[-1][1]
    print(f"  Loaded again after the crash: {repeated} of {before} bytes")
    expect(repeated <= 1_000_000, f"It loaded {repeated} bytes again")


def restarted():
    return query("SELECT restarted FROM job")[0]["restarted"] == 1


def drill_crash(port):
    job = start(port)
    phone.go_home()
    wait_for_part(job, 50)
    phone.kill_app()
    before = staged(job)
    expect(not saved(), "A file was visible before the download was done")
    phone.open_app()
    wait_for_states(["Done"], 120)
    expect_same_file()
    expect_continued(50)
    expect_little_repeated(before)
    expect(not restarted(), "It says that the file has changed")


def drill_kills(port):
    """Some phones end every app that is not on the screen. Each time it got further, so it must not give up."""
    job = start(port)
    for percent in (10, 25, 40, 55, 70):
        wait_for_part(job, percent)
        phone.kill_app()
        phone.open_app()
    wait_for_states(["Done"], 120)
    expect_same_file()
    expect_continued(70)


def drill_stopped(port):
    """What the cleaner of a phone does. Nobody has paused anything, so opening the app is all it takes."""
    job = start(port)
    for percent in (15, 40):
        wait_for_part(job, percent)
        phone.go_home()
        shell(f"am force-stop {APP}")
        wait("the end of the app", lambda: not shell(f"pidof {APP}", check=False), 20)
        state = phone.jobs()[0]
        expect(state["state"] != "Paused", "It says that somebody has paused it")
        phone.open_app()
    if phone.sdk() >= 34:
        wait_for_part(job, 60)
        phone.go_home()
        # Only the work is taken away, and the app stays. Android gives the same reason for it.
        print("  " + shell(f"cmd jobscheduler cancel {APP} {phone.TRANSFER_JOB}", check=False))
        time.sleep(3)
        expect(phone.jobs()[0]["state"] != "Paused", "It says that somebody has paused it")
        print(f"  Without its work: {phone.jobs()[0]['state']}. Nobody opens the app")
    try:
        wait_for_states(["Done"], 120)
    except DrillFailed:
        print(phone.waiting_reasons())
        raise
    expect_same_file()
    expect_continued(40)


def drill_cuts(port):
    """A server, or a network, that ends every connection after a few seconds."""
    job = start(port, cut_after=3_000_000)
    wait_for_part(job, 10)
    phone.go_home()
    began = time.monotonic()
    wait_for_states(["Done"], 150)
    print(f"  {len(Server.requests)} connections, {time.monotonic() - began:.0f} s without the app on the screen")
    expect(len(Server.requests) >= 10, "The connections did not break")
    expect_same_file()
    firsts = [first for _, first in Server.requests]
    expect(firsts == sorted(firsts), f"It started again: {firsts}")


@contextlib.contextmanager
def sleeping_phone():
    """The deepest sleep of Android, in which it takes the network away from nearly every app."""
    try:
        shell("dumpsys battery unplug")
        shell("input keyevent KEYCODE_SLEEP")
        shell("dumpsys deviceidle enable")
        shell("dumpsys deviceidle force-idle")
        state = shell("dumpsys deviceidle get deep")
        expect(state == "IDLE", f"The phone does not sleep, it says {state}")
        yield
    finally:
        shell("dumpsys deviceidle unforce", check=False)
        shell("dumpsys battery reset", check=False)
        shell("input keyevent KEYCODE_WAKEUP", check=False)
        shell("wm dismiss-keyguard", check=False)


def drill_asleep(port):
    """A song for the night: the screen is off, the server is away for a while, and it has to become an MP3."""
    Server.put(phone.LONG_VIDEO.read_bytes(), '"song"')
    Server.speed = 20_000
    name = ask_app(port, "--es target Mp3")
    wait("the jobs to exist", lambda: len(phone.jobs()) == 2, 30)
    job = next(job["id"] for job in phone.jobs() if job["kind"] == "Download")
    wait_for_part(job, 20)
    phone.go_home()
    try:
        with sleeping_phone():
            wait_for_part(job, 50)
            print("  Goes on while the phone sleeps")
            Server.is_away = True
            time.sleep(100)
            Server.is_away = False
            expect(staged(job) >= len(Server.content) // 2, "The first part is lost")
            wait_for_states(["Done", "Done"], 240)
            print("  Downloaded and converted without anybody touching the phone")
    except DrillFailed:
        print(phone.waiting_reasons())
        raise
    print(f"  The app asked for: {Server.requests}")
    expect(Server.requests[-1][1] >= len(Server.content) // 2, "It loaded again what it had")
    names = shell(f"ls {MUSIC}", check=False).splitlines()
    expect(names == [name.replace(".mp4", ".mp3")], f"Expected one song, found {names}")
    phone.expect_empty_staging()


def drill_changed(port):
    job = start(port)
    wait_for_part(job, 40)
    # Before the end of the app, because Android 17 starts it again at once. The answer that is on its way stays the old
    # file.
    put(seed=2)
    phone.kill_app()
    phone.open_app()
    wait_for_states(["Done"], 120)
    print(f"  The app asked for: {Server.requests}")
    expect_same_file()
    expect(restarted(), "It does not say that the file has changed")


def drill_network(port):
    phone.prepare_mobile_data()
    job = start(port)
    wait_for_part(job, 20)
    try:
        shell("svc wifi disable")
        wait_for_part(job, 40)
        print("  Went on without Wi-Fi")
        phone.flight_mode(True)
        wait_for_states(["Waiting"], 60)
        expect(phone.jobs()[0]["error_code"] == "NoConnection", "The wrong reason")
        expect(staged(job) >= SIZE * 40 // 100, "The first part is lost")
        phone.go_home()
    except DrillFailed:
        print(f"  {phone.connection()}")
        print(phone.waiting_reasons())
        raise
    finally:
        phone.flight_mode(False)
        shell("svc wifi enable")
    # Nobody opens the app. Android has to start the download again by itself.
    wait_for_states(["Done"], 240)
    expect_same_file()
    expect_continued(40)


def drill_restart(port):
    job = start(port)
    wait_for_part(job, 50)
    phone.restart_phone()
    connect(port)
    try:
        wait_for_states(["Done"], 90)
        print("  Finished without anyone opening the app")
    except DrillFailed:
        print(f"  Not done after 90 s: {phone.jobs()}. Opening the app")
        phone.open_app()
        wait_for_states(["Done"], 180)
    expect_same_file()
    expect_continued(50)


DRILLS = {
    "crash": drill_crash,
    "kills": drill_kills,
    "stopped": drill_stopped,
    "cuts": drill_cuts,
    "asleep": drill_asleep,
    "changed": drill_changed,
    "network": drill_network,
    # Last, because an emulator that does not come back would stop the others.
    "restart": drill_restart,
}


def serve():
    """Starts the server on this machine, and returns its port."""
    server = ThreadingHTTPServer(("0.0.0.0", 0), Server)
    server.daemon_threads = True
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server.server_address[1]


def main():
    port = serve()

    def with_port(drill):
        def run():
            phone.delete_saved(f"{MOVIES} {MUSIC}")
            drill(port)
        return run

    phone.DRILLS = {name: with_port(drill) for name, drill in DRILLS.items()}
    print(f"Downloads from this machine to {APP}")
    phone.main()


if __name__ == "__main__":
    main()
