#!/usr/bin/env python3
"""How large the app is for one type of processor, from an APK that holds all of them.

A store or a split build gives each phone only the native libraries that it can run. This leaves out the others. The
goal of the blueprint is less than 40 MB without LibreOffice, whose files the build has unpacked beside its module.
Example: `apk_size.py app/build/outputs/apk/release/*.apk`
"""

import collections
import os
import pathlib
import sys
import zipfile

GOAL = 40_000_000
LIBREOFFICE = pathlib.Path(__file__).parents[2] / "engine/office/build/libreoffice"


def names_of_libreoffice():
    names = set()
    for folder, place in (("jni", "lib"), ("assets", "assets")):
        root = LIBREOFFICE / folder
        names |= {f"{place}/{file.relative_to(root)}" for file in root.rglob("*") if file.is_file()}
    return names


def main():
    libreoffice = names_of_libreoffice()
    if not libreoffice:
        sys.exit("::error::Build the app first, so that the files of LibreOffice are known")
    for path in sys.argv[1:]:
        parts = collections.Counter()
        office = 0
        with zipfile.ZipFile(path) as apk:
            for entry in apk.infolist():
                folder = entry.filename.split("/")
                if entry.filename in libreoffice:
                    office += entry.compress_size
                else:
                    parts[folder[1] if folder[0] == "lib" else ""] += entry.compress_size
        whole = os.path.getsize(path)
        processors = [part for part in parts if part]
        print(f"{path}: {whole / 1e6:.1f} MB with {len(processors)} types of processor")
        print(f"  LibreOffice: {office / 1e6:.1f} MB")
        for processor in processors:
            size = whole - office - sum(parts[other] for other in processors if other != processor)
            print(f"  {processor}: {size / 1e6:.1f} MB, of which {parts[processor] / 1e6:.1f} MB native code")
            if size > GOAL:
                sys.exit(f"::error::Without LibreOffice, the app for {processor} is larger than {GOAL / 1e6:.0f} MB")


if __name__ == "__main__":
    main()
