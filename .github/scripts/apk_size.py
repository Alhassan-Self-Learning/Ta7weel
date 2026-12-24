#!/usr/bin/env python3
"""How large the app is for one type of processor, from an APK that holds all of them.

A store or a split build gives each phone only the native libraries that it can run. This leaves out the others, and
the goal of the blueprint is less than 40 MB. Example: `apk_size.py app/build/outputs/apk/release/*.apk`
"""

import collections
import os
import sys
import zipfile

GOAL = 40_000_000


def main():
    for path in sys.argv[1:]:
        parts = collections.Counter()
        with zipfile.ZipFile(path) as apk:
            for entry in apk.infolist():
                folder = entry.filename.split("/")
                parts[folder[1] if folder[0] == "lib" else ""] += entry.compress_size
        whole = os.path.getsize(path)
        print(f"{path}: {whole / 1e6:.1f} MB with {len(parts) - 1} types of processor")
        processors = [part for part in parts if part]
        for processor in processors:
            size = whole - sum(parts[other] for other in processors if other != processor)
            print(f"  {processor}: {size / 1e6:.1f} MB, of which {parts[processor] / 1e6:.1f} MB native code")
            if size > GOAL:
                sys.exit(f"::error::The app for {processor} is larger than {GOAL / 1e6:.0f} MB")


if __name__ == "__main__":
    main()
