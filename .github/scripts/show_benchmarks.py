#!/usr/bin/env python3
"""Prints the results of :benchmark as a table, from the files that Macrobenchmark writes."""

import json
import pathlib
import re

for file in sorted(pathlib.Path("benchmark/build/outputs").rglob("*benchmarkData.json")):
    for benchmark in json.loads(file.read_text())["benchmarks"]:
        print(f"\n{benchmark['name']}")
        for name, values in benchmark["metrics"].items():
            print(f"  {name}: median {values['median']:.0f}, from {values['minimum']:.0f} to {values['maximum']:.0f}")
        for name, values in benchmark["sampledMetrics"].items():
            points = ", ".join(f"{point} {values[point]:.1f}" for point in ("P50", "P90", "P95", "P99"))
            count = sum(len(run) for run in values["runs"])
            late = sum(value > 0 for run in values["runs"] for value in run)
            share = f", late {late} of {count}" if name == "frameOverrunMs" else f", {count} frames"
            print(f"  {name}: {points}{share}")

for file in pathlib.Path("benchmark/build/outputs").rglob("TEST-*.xml"):
    for failure in re.findall(r"<testcase[^>]*>\s*<failure>(.{0,1500})", file.read_text(), re.S):
        print(f"\nFailed: {failure}")
