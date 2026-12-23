#!/usr/bin/env python3
"""Keeps one issue about the open platforms: opened when a resolver fails, updated when others fail, closed when all
work again. Reads the results of LivePlatformsTest. With --dry-run it only prints what it would do."""

import argparse
import json
import os
import pathlib
import subprocess
import sys
import xml.etree.ElementTree as ElementTree

TITLE = "An open platform has changed"
MAX_MESSAGE = 600


def read(folder):
    """The failures by the name of the test, and how many tests there were."""
    failures, count = {}, 0
    for file in sorted(pathlib.Path(folder).glob("*LivePlatformsTest.xml")):
        for case in ElementTree.parse(file).getroot().iter("testcase"):
            count += 1
            failure = case.find("failure")
            if failure is None:
                failure = case.find("error")
            if failure is not None:
                message = failure.get("message") or failure.text or "No message"
                failures[case.get("name")] = message[:MAX_MESSAGE]
    return failures, count


def describe(failures, run):
    lines = ["The weekly check could not read a public item of these platforms:", ""]
    for name, message in sorted(failures.items()):
        # As a block, so that nothing a platform has sent can format the text or notify anyone.
        lines += [f"**{name}**", "", *("    " + line for line in message.splitlines()), ""]
    lines += [
        "What to do: compare the answer of the platform with its documentation, and repair the resolver in "
        "`source/open`. Until then, write `off` as its route in `source/api/src/main/assets/platforms.json`.",
        "",
        f"Run: {run}",
        marker(failures),
    ]
    return "\n".join(lines)


def marker(failures):
    return f"<!-- failing: {', '.join(sorted(failures))} -->"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results")
    parser.add_argument("--dry-run", action="store_true")
    options = parser.parse_args()

    def gh(*arguments):
        if options.dry_run:
            print("gh", *arguments)
            return "[]"
        return subprocess.run(["gh", *arguments], check=True, capture_output=True, text=True).stdout

    failures, count = read(options.results)
    if count == 0:
        # The build itself is broken. The run is red already, and the platforms are not to blame.
        print("There are no results")
        return 0
    run = os.environ.get("RUN", "not on GitHub")
    found = json.loads(gh("issue", "list", "--state", "open", "--limit", "200", "--json", "number,title,body"))
    known = next((issue for issue in found if issue["title"] == TITLE), None)
    if failures and known is None:
        gh("issue", "create", "--title", TITLE, "--body", describe(failures, run))
    elif failures and marker(failures) not in known["body"]:
        gh("issue", "edit", str(known["number"]), "--body", describe(failures, run))
        gh("issue", "comment", str(known["number"]), "--body", f"Now failing: {', '.join(sorted(failures))}. {run}")
    elif not failures and known is not None:
        gh("issue", "close", str(known["number"]), "--comment", f"All {count} platforms answer as expected again. {run}")
    print(f"{len(failures)} of {count} platforms failed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
