#!/usr/bin/env python3
"""Failure drills for downloads, with the real app and a server on this machine.

The app loads one file slowly. Each drill interrupts that, and then compares the checksum of the saved file with
the one on the server. It also reads what the app asked for, because starting again would give the same checksum.

Run all of them with `download_drills.py`, or some with `download_drills.py network`.
"""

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

    def do_HEAD(self):
        self.answer(with_body=False)

    def do_GET(self):
        self.answer(with_body=True)

    def answer(self, with_body):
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
        step = BYTES_PER_SECOND // 20
        try:
            for start in range(first, len(content), step):
                self.wfile.write(content[start:start + step])
                time.sleep(1 / 20)
        except OSError:
            # The app or the network ended the connection, which is what the drills are for.
            self.close_connection = True

    def log_message(self, *_):
        pass


def put(seed):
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


def submit(port):
    """Asks the app for the file, and returns its name."""
    put(seed=1)
    Server.requests.clear()
    name = f"drill{next(phone.rounds)}.mp4"
    link = f"http://files.ta7weel.test:{port}/{name}"
    shell(f"am start -W -n {phone.TEST_JOBS} --es link {shlex.quote(link)} --es server {connect(port)}")
    return name


def start(port):
    submit(port)
    wait("the job to exist", lambda: len(phone.jobs()) == 1, 30)
    return phone.jobs()[0]["id"]


def staged(job):
    size = as_app(f"stat -c %s files/staging/{job}/download.part 2>/dev/null")
    return int(size) if size.isdigit() else 0


def wait_for_part(job, percent):
    wait(f"{percent}% of the file", lambda: staged(job) >= SIZE * percent // 100, 120)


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
            phone.delete_saved(MOVIES)
            drill(port)
        return run

    phone.DRILLS = {name: with_port(drill) for name, drill in DRILLS.items()}
    print(f"Downloads from this machine to {APP}")
    phone.main()


if __name__ == "__main__":
    main()
