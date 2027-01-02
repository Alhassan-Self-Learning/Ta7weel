# 0027: Tabs, full screen and no advertisements in the browser

**Asked for by the project owner on 2027-01-02:** the browser of [0026](0026-browser.md) should become better to use, as the first of eight features that a download manager such as 1DM+ has. It needed no new module, library, permission or network host.

| New | How |
| --- | --- |
| Pop-ups stay closed | A page that wants a new window gets an invisible one that sends nothing. `PopUps` decides what happens with the address |
| Advertisements and trackers are not loaded | `BlockedSites`, with a list inside the app |
| Full-screen video | `FullScreen`. The screen turns when the video is wide, and back ends it |
| Up to ten tabs | `BrowserViewModel`. Only the front one works, the others rest |
| Bookmarks, and visited pages on request | `PlaceStore` in `:core:settings` |
| Music, and the pictures of a page | `PageWatcher`. Pictures are on every page, so they wait in the menu and do not light the button |
| Holding a link or a picture | Download it, open it in a new tab, copy its address |
| Choosing the quality of a stream | `FindCheck` reads the sizes from the list, and the job keeps the choice. Without one it stays the best up to 1080p |

## New windows

Before, a window that a page opened took the place of the page, because the WebView was told to have only one. That is how advertisements took over after a tap on "play". Now:

- The link under the finger, and the same site, open in a new tab. Back at its beginning closes it.
- A site on the list stays closed.
- Anything else shows a line with the name of the site, with "Open" and "Stay here".
- What nobody touched is refused by the WebView itself.

The new tab has no connection to the page that wanted it. Sign-in windows that report back to their page therefore do not work.

## The list of advertisements

It is made from EasyList and EasyPrivacy by `feature/intake/blocklist/make_list.py`, and comes with the app. **Ta7weel never asks for a newer one.** So it gets older between two versions, and nobody on the internet learns that the browser is used. Asking GitHub once a week would be possible, and is a decision for the owner, because it is a new reason to connect. Run the script before a release.

Only whole sites are blocked, about 60,000. Advertisements that come from the site itself stay, and so do empty places on the page. Rules for parts of addresses and for hiding would need a much larger engine and break more pages. A site may always load its own parts. "Block advertisements" in the menu switches everything off when a page does not work.

EasyList may be used under the GPL 3.0 or later, which is the licence of Ta7weel. It is named on the licences screen.

## What stays on the phone

Bookmarks stay until they are removed. Visited pages are only written down after the user has switched that on, and switching it off deletes them. Neither is part of a backup. Cookies and everything else of a page still go when the browser is closed.

## What was tested where

| | Unit tests | Emulators | Real phone |
| --- | --- | --- | --- |
| Tabs, bookmarks, visited pages, who gets a new window | Yes | | |
| A pop-up sends nothing before it is wanted, a link opens a tab, a site on the list is not asked | | Yes, seen by a proxy | |
| Full screen, turning, back | Partly | Yes | |
| A held picture is saved | | Yes | |
| The chosen quality is loaded | Yes | | |
| Real video sites with their players and advertisements | | | Waiting for the owner |

Nothing here has run on a Samsung phone.
