#!/usr/bin/env python3
"""Says in the log which screenshots differ and by how much, because the pictures themselves are a download."""

import json
import os
import struct
import zlib
from pathlib import Path


def size(path):
    return f"{os.path.getsize(path)} bytes" if path and os.path.exists(path) else "no file"


def corner(path):
    """The first pixel as hex. It is black where nothing was drawn, and an empty window has its own colour."""
    if not path or not os.path.exists(path):
        return "none"
    data = Path(path).read_bytes()
    # The length of a pixel in bytes, for gray, RGB, palette, gray with alpha, and RGB with alpha.
    width = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[data[25]]
    packed, at = b"", 8
    while at < len(data):
        length, kind = struct.unpack(">I4s", data[at : at + 8])
        if kind == b"IDAT":
            packed += data[at + 8 : at + 8 + length]
        at += length + 12
    # One byte in front of each row says how it is written, which changes nothing for the first pixel.
    return zlib.decompress(packed)[1 : 1 + width].hex()


for summary in sorted(Path(".").glob("**/build/test-results/roborazzi/*/results-summary.json")):
    for result in json.loads(summary.read_text())["results"]:
        if result["type"] in ("unchanged", "recorded"):
            continue
        approved, now = result.get("golden_file_path"), result.get("actual_file_path")
        share = result.get("diff_percentage")
        print(f"{Path(approved).name}: {result['type']}, {share} of it differs")
        # An empty picture is much smaller than the approved one.
        print(f"  Approved: {size(approved)}. Now: {size(now)}")
        print(f"  First pixel: {corner(approved)}. Now: {corner(now)}")
