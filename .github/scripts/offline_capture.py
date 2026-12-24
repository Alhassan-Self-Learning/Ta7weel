#!/usr/bin/env python3
"""Records what the app sends while someone uses everything that needs no internet, with the phone online.

The rule is that nothing leaves the phone. Files that ask for something on a server are part of it, and so is a link
to a restricted platform. At the end a real download shows that the recording would have noticed. Needs the debug app
and an emulator that allows `adb root`.
"""

import pathlib
import re
import subprocess
import sys
import time
import zipfile

import download_drills as downloads
import job_drills as phone
from job_drills import APP, DrillFailed, adb, expect, shell, wait

SAMPLES = pathlib.Path(__file__).parents[2] / "testing/src/main/assets"
CONVERSIONS = [
    ("samples/clip.webm", "Mp4"),
    ("samples/old.avi", "Mp4"),
    ("samples/clip-uneven.mp4", "WebP"),
    ("samples/sound.wma", "Mp3"),
    ("samples/photo.heic", "Jpeg"),
    ("samples/photo.tiff", "Png"),
    ("documents/five-pages.pdf", "Txt"),
    ("documents/mixed.txt", "Pdf"),
    ("office/report.docx", "Txt"),
    ("office/slides.pptx", "Pdf"),
    ("office/old.xls", "Pdf"),
]
# Each of them wants something from a server.
CURIOUS = {
    "curious.html": '<html><head><link rel="stylesheet" href="https://example.com/a.css">'
    '<script src="https://example.com/a.js"></script><meta http-equiv="refresh" content="0;url=https://example.com/b">'
    '</head><body><img src="https://example.com/a.png"><iframe src="https://example.com/"></iframe>'
    '<video src="https://example.com/a.mp4" autoplay></video><p>Text</p></body></html>',
    "curious.svg": '<?xml version="1.0"?><!DOCTYPE svg [<!ENTITY a SYSTEM "https://example.com/a.txt">]>'
    '<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="90" height="90">'
    '<image xlink:href="https://example.com/a.png" width="50" height="50"/><rect width="9" height="9"/></svg>',
    "curious.md": "# Title\n\n![picture](https://example.com/a.png) [link](https://example.com/)\n",
}
CURIOUS_TARGETS = ["Pdf", "Png", "Pdf"]
# A Word file with a picture and a template that are somewhere else.
WORD = "http://schemas.openxmlformats.org"
WORD_LINKS = "".join(
    f'<Relationship Id="r{index}" Type="{WORD}/officeDocument/2006/relationships/{kind}" TargetMode="External" '
    f'Target="https://example.com/{kind}"/>'
    for index, kind in enumerate(("image", "attachedTemplate", "hyperlink"))
)
CURIOUS_WORD = {
    "[Content_Types].xml": f'<Types xmlns="{WORD}/package/2006/content-types"><Default Extension="rels" ContentType='
    '"application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType='
    '"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>',
    "_rels/.rels": f'<Relationships xmlns="{WORD}/package/2006/relationships"><Relationship Id="r1" '
    f'Type="{WORD}/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>',
    "word/_rels/document.xml.rels": f'<Relationships xmlns="{WORD}/package/2006/relationships">{WORD_LINKS}'
    "</Relationships>",
    "word/document.xml": f'<w:document xmlns:w="{WORD}/wordprocessingml/2006/main" '
    f'xmlns:r="{WORD}/officeDocument/2006/relationships" xmlns:v="urn:schemas-microsoft-com:vml"><w:body>'
    '<w:p><w:r><w:pict><v:shape style="width:99pt;height:99pt"><v:imagedata r:id="r0"/></v:shape></w:pict></w:r></w:p>'
    '<w:p><w:hyperlink r:id="r2"><w:r><w:t>Text</w:t></w:r></w:hyperlink></w:p></w:body></w:document>',
}
CHAIN = "ta7weel_check"


def record():
    """Counts every packet of the app itself. Questions for names go through Android, so all of those are noted."""
    user = shell(f"stat -c %u /data/data/{APP}").strip()
    for tool in ("iptables", "ip6tables"):
        shell(f"{tool} -w -N {CHAIN}")
        shell(f"{tool} -w -A {CHAIN} -j RETURN")
        shell(f"{tool} -w -I OUTPUT 1 -m owner --uid-owner {user} ! -o lo -j {CHAIN}")


def packets_of_app():
    count = 0
    for tool in ("iptables", "ip6tables"):
        rules = shell(f"{tool} -w -nvxL {CHAIN}")
        count += int(re.search(r"^\s*(\d+)\s+\d+\s+RETURN", rules, re.M).group(1))
    return count


def names_asked():
    """What anything on the phone asked for. Android itself looks up names of Google and of its clock."""
    log = shell("cat /data/local/tmp/names.txt 2>/dev/null", check=False)
    return sorted(set(re.findall(r"(?:A|AAAA|HTTPS|Type65)\?\s+([\w.-]+)\.\s", log)))


def convert(files, targets):
    before = len(phone.jobs())
    phone.start_files(files, targets)
    ended = ("Done", "Failed", "Paused", "Cancelled")
    wait("the end of the jobs", lambda: all(job["state"] in ended for job in phone.jobs()), 600)
    return [job["state"] for job in phone.jobs()[before:]]


def tap_through():
    """Every place of the app, by its words on the screen."""
    phone.open_app()
    for word in ("Library", "Activity", "Convert", "Settings", "Licenses"):
        find_and_tap(word)
        time.sleep(1)
    shell("input keyevent KEYCODE_BACK")
    shell("input keyevent KEYCODE_BACK")


def find_and_tap(word):
    before = None
    for _ in range(20):
        shell("uiautomator dump /data/local/tmp/screen.xml")
        screen = shell("cat /data/local/tmp/screen.xml")
        found = re.search(rf'(?:text|content-desc)="{word}[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', screen)
        if found:
            left, top, right, bottom = map(int, found.groups())
            shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
            return
        if screen == before:
            # The end of the list.
            break
        before = screen
        size = [int(part) for part in re.search(r"(\d+)x(\d+)", shell("wm size")).groups()]
        shell(f"input swipe {size[0] // 2} {size[1] * 3 // 4} {size[0] // 2} {size[1] // 4} 300")
    raise DrillFailed(f"{word} is not on the screen")


def main():
    adb("root")
    adb("wait-for-device")
    phone.fresh()
    record()
    names = subprocess.Popen(
        ["adb", "shell", "tcpdump -l -n -i any 'port 53' > /data/local/tmp/names.txt 2>/dev/null"]
    )
    try:
        # A phone that has just started takes a moment to find its network.
        wait("the network", lambda: re.search(r"Active default network: \d+", shell("dumpsys connectivity")), 120)
        tap_through()
        states = convert([SAMPLES / file for file, _ in CONVERSIONS], [target for _, target in CONVERSIONS])
        expect(states == ["Done"] * len(CONVERSIONS), f"A conversion failed: {states}")
        folder = pathlib.Path("/tmp/curious")
        folder.mkdir(exist_ok=True)
        for name, content in CURIOUS.items():
            (folder / name).write_text(content)
        with zipfile.ZipFile(folder / "curious.docx", "w") as word:
            for name, content in CURIOUS_WORD.items():
                word.writestr(name, content)
        files = [folder / name for name in (*CURIOUS, "curious.docx")]
        states = convert(files, [*CURIOUS_TARGETS, "Pdf"])
        expect(states == ["Done"] * len(files), f"A conversion failed: {states}")
        shell(
            f"am start -W -a android.intent.action.SEND -t text/plain -n {APP}/com.ta7weel.app.ShareActivity "
            "--es android.intent.extra.TEXT https://www.facebook.com/share/v/abcdefghijk/"
        )
        time.sleep(10)
        shell("input keyevent KEYCODE_BACK")
        time.sleep(20)
        sent = packets_of_app()
        asked = names_asked()
        print(f"Packets that the app sent: {sent}")
        print(f"Names that anything on the phone looked up: {asked}")
        expect(sent == 0, f"The app sent {sent} packets")
        curious = [name for name in asked if "example" in name or "facebook" in name or "fbcdn" in name]
        expect(not curious, f"Someone looked up {curious}")

        # The same recording has to see a download, or its silence means nothing.
        downloads.submit(downloads.serve())
        wait("the download", lambda: ("Download", "Done") in [(job["kind"], job["state"]) for job in phone.jobs()], 120)
        seen = packets_of_app()
        print(f"Packets during one download: {seen}")
        expect(seen > 100, "The recording does not see the app")
    finally:
        names.terminate()
    print("Nothing left the phone during offline use.")


if __name__ == "__main__":
    try:
        main()
    except DrillFailed as problem:
        print(f"::error::{problem}")
        phone.explain()
        sys.exit(1)
