#!/usr/bin/env python3
"""Checks the texts and pictures for the stores in fastlane/, in both languages.

Compares them with the limits of Google Play, and looks for names of the sites that Ta7weel does not download from.
`store_check.py --flatten` first takes the transparency out of new pictures. Only that needs Pillow.
"""

import re
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
STORE = ROOT / "fastlane/metadata/android"
LANGUAGES = ("en-US", "ar")
LONGEST = {"title.txt": 30, "short_description.txt": 80, "full_description.txt": 4000}
CHANGES = 500
SIZES = {"icon.png": (512, 512), "featureGraphic.png": (1024, 500)}
MEGABYTE = 1024 * 1024
# A store page may not name them at all, so that nobody reads it as a promise.
RESTRICTED = (
    r"you ?tube|tik ?tok|instagram|facebook|snapchat|twitter|reddit|threads|whats ?app|sound ?cloud|spotify|\bx\.com|\bmeta\b|"
    r"يوتيوب|تيك ?توك|إنستغرام|انستغرام|إنستجرام|انستقرام|فيسبوك|فيس بوك|سناب|تويتر|ريديت|واتساب|ثريدز|ساوند ?كلاود|سبوتيفاي"
)
PROMISES = r"any (video|site|website|link|platform)|all (sites|websites|platforms)|أي (فيديو|موقع|رابط|منصة)|(كل|جميع) المواقع"

problems = []


def png(path):
    """Width, height and whether it could be transparent."""
    head = path.read_bytes()[:26]
    if head[:8] != b"\x89PNG\r\n\x1a\n":
        problems.append(f"{path} is not a PNG")
        return 0, 0, False
    width, height = struct.unpack(">II", head[16:24])
    return width, height, head[25] != 2


def flatten():
    from PIL import Image

    for path in STORE.glob("*/images/**/*.png"):
        if png(path)[2]:
            Image.open(path).convert("RGB").save(path, optimize=True)


def check_text(path, longest):
    name = path.relative_to(STORE)
    if not path.exists():
        problems.append(f"{name} is missing")
        return
    text = path.read_text().strip()
    # Google counts characters, the marks above Arabic letters among them.
    print(f"{name}: {len(text)} of {longest} characters")
    if not 0 < len(text) <= longest:
        problems.append(f"{name} has {len(text)} characters, allowed are 1 to {longest}")
    for pattern, reason in ((RESTRICTED, "names"), (PROMISES, "promises")):
        for found in re.finditer(pattern, text, re.IGNORECASE):
            problems.append(f"{name} {reason} '{found[0]}'")


def check_picture(path, size=None):
    name = path.relative_to(STORE)
    if not path.exists():
        problems.append(f"{name} is missing")
        return
    width, height, transparent = png(path)
    limit = MEGABYTE if path.name == "icon.png" else 8 * MEGABYTE
    if size and (width, height) != size:
        problems.append(f"{name} is {width} by {height} and not {size[0]} by {size[1]}")
    if not size and not (320 <= min(width, height) and max(width, height) <= min(3840, 2 * min(width, height))):
        problems.append(f"{name} is {width} by {height}, which Google Play refuses")
    if transparent:
        problems.append(f"{name} could be transparent. Run store_check.py --flatten")
    if path.stat().st_size > limit:
        problems.append(f"{name} is too large")


def main():
    if "--flatten" in sys.argv:
        flatten()
    code = re.search(r"versionCode = (\d+)", (ROOT / "app/build.gradle.kts").read_text())[1]
    screens = {}
    for language in LANGUAGES:
        folder = STORE / language
        for file, longest in LONGEST.items():
            check_text(folder / file, longest)
        check_text(folder / f"changelogs/{code}.txt", CHANGES)
        for file, size in SIZES.items():
            check_picture(folder / "images" / file, size)
        pictures = sorted((folder / "images/phoneScreenshots").glob("*.png"))
        for picture in pictures:
            check_picture(picture)
        screens[language] = [picture.name for picture in pictures]
        if not 2 <= len(pictures) <= 8:
            problems.append(f"{language} has {len(pictures)} pictures of the app, allowed are 2 to 8")
    if len(set(map(tuple, screens.values()))) != 1:
        problems.append(f"The languages show different pictures: {screens}")
    for problem in problems:
        print(f"::error::{problem}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
