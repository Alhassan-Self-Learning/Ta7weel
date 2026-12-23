#!/usr/bin/env python3
"""Says in the log which screenshots differ and by how much, because the pictures themselves are a download."""

import json
import os
from pathlib import Path


def size(path):
    return f"{os.path.getsize(path)} bytes" if path and os.path.exists(path) else "no file"


for summary in sorted(Path(".").glob("**/build/test-results/roborazzi/*/results-summary.json")):
    for result in json.loads(summary.read_text())["results"]:
        if result["type"] in ("unchanged", "recorded"):
            continue
        approved, now = result.get("golden_file_path"), result.get("actual_file_path")
        share = result.get("diff_percentage")
        print(f"{Path(approved).name}: {result['type']}, {share} of it differs")
        # An empty picture is much smaller than the approved one.
        print(f"  Approved: {size(approved)}. Now: {size(now)}")
