#!/usr/bin/env python3
"""Makes the list of sites that the browser of Ta7weel does not load: advertisements and trackers.

It is taken from EasyList and EasyPrivacy, https://easylist.to, which may be used under the GPL 3.0 or later. Only the
rules for whole sites are used, because those are quick to check and seldom break a page.

    python3 feature/intake/blocklist/make_list.py

asks GitHub for the newest lists and writes `src/main/assets/blocked-sites.txt`. Look at the numbers it prints, and run
the unit tests of :feature:intake before committing.
"""
import re
import sys
import urllib.request
from datetime import date
from pathlib import Path

SOURCE = 'https://raw.githubusercontent.com/easylist/easylist/master/'
BLOCK = [
    'easylist/easylist_adservers', 'easylist/easylist_adservers_popup', 'easylist/easylist_thirdparty',
    'easylist_adult/adult_adservers', 'easylist_adult/adult_adservers_popup',
    'easyprivacy/easyprivacy_trackingservers', 'easyprivacy/easyprivacy_trackingservers_thirdparty',
    'easyprivacy/easyprivacy_thirdparty',
]
ALLOW = [
    'easylist/easylist_allowlist', 'easylist/easylist_allowlist_popup', 'easylist_adult/adult_allowlist',
    'easyprivacy/easyprivacy_allowlist',
]
TARGET = Path(__file__).resolve().parents[1] / 'src/main/assets/blocked-sites.txt'
# Exceptions for something else: pop-ups, own pages of the site, and hiding parts of a page.
LEFT_OUT = {'popup', '~third-party', 'generichide', 'elemhide', 'document'}
HOST = r'[a-z0-9_-]+(?:\.[a-z0-9_-]+)+'
WHOLE_SITE = re.compile(rf'\|\|({HOST})\^(?:\$(?:third-party|popup|third-party,popup|popup,third-party))?')
EXCEPTION = re.compile(rf'@@\|\|({HOST})([^$]*)(?:\$(.*))?')


def load(name):
    with urllib.request.urlopen(f'{SOURCE}{name}.txt', timeout=60) as answer:
        return answer.read().decode('utf-8').splitlines()


def above(host):
    """`a.b.org`, then `b.org`."""
    while '.' in host:
        yield host
        host = host.split('.', 1)[1]


def main():
    blocked = set()
    for name in BLOCK:
        for line in load(name):
            rule = WHOLE_SITE.fullmatch(line.strip())
            if rule and not re.fullmatch(r'[0-9.]+', rule[1]):
                blocked.add(rule[1])
    everywhere, somewhere = set(), {}
    for name in ALLOW:
        for line in load(name):
            rule = EXCEPTION.fullmatch(line.strip())
            listed = rule and next((host for host in above(rule[1]) if host in blocked), None)
            if not listed:
                continue
            options = (rule[3] or '').split(',')
            pages = next((o[len('domain='):].split('|') for o in options if o.startswith('domain=')), None)
            pages = [page for page in pages or [] if re.fullmatch(HOST, page)]
            if pages:
                somewhere.setdefault(rule[1], set()).update(pages)
            elif not any(o.startswith('domain=') or o in LEFT_OUT for o in options):
                # Needed on many pages, so it is loaded on all of them. With a path, only what begins like it.
                path = rule[2].rstrip('^|')
                if '*' not in path and '^' not in path and '//' not in path:
                    everywhere.add(rule[1] + path)
    # A name below one that is blocked already says nothing new.
    short = {host for host in blocked if not any(up in blocked for up in list(above(host))[1:])}
    lines = [
        f'# Sites of advertisements and trackers. Made by blocklist/make_list.py on {date.today()}.',
        '# From EasyList and EasyPrivacy by the EasyList authors, https://easylist.to, GPL 3.0 or later.',
        '# "+ site" or "+ site/path" is loaded all the same, and "+ site page page" only on those pages.',
    ]
    lines += [f'+ {host}' for host in sorted(everywhere)]
    lines += [f'+ {host} {" ".join(sorted(pages))}' for host, pages in sorted(somewhere.items()) if host not in everywhere]
    lines += sorted(short)
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text('\n'.join(lines) + '\n')
    print(f'{len(short)} sites, {len(everywhere)} needed everywhere, {len(somewhere)} on some pages')
    return 0 if len(short) > 10_000 else 1


if __name__ == '__main__':
    sys.exit(main())
