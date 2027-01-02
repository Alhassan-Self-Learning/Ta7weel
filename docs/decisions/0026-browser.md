# 0026: A browser inside Ta7weel, for finding videos

**Asked for by the project owner on 2027-01-01,** together with DuckDuckGo as the search engine. The blueprint had "a built-in browser" on the list of what is not in version 1.0. This replaces that line.

"Browse for videos" on the first screen opens it. Words are searched for with DuckDuckGo, and an address is opened. When the page has a video, the button at the bottom becomes "Download video" and leads to the same kind of sheet as a pasted link. After that the page stays open.

## How it works

It is Android's own WebView, in `:feature:intake`. It needed no new module, library or permission. The code is in the package `browser`.

**How a video is found.** `PageWatcher` only looks at what the page asks for and shows by itself, and sends nothing:

| What it sees | What it means |
| --- | --- |
| An address of a stream, HLS or DASH | A stream. When one list names the others, only that one is offered (`FindCheck`, `StreamLists`) |
| A request for everything from the first byte on | A video element asks like this. A player that loads parts by itself never does |
| The video elements of the page, and what it names for search engines | The same videos with their size, so that the largest comes first |

**What is offered.** After "Download video", `FindCheck` asks for the first 8 KB of each find, the same way as the download does later, and for the lists of streams. Only what really begins like a video or a stream is offered. When nothing is left, the sheet says so, and no task is made. Videos on an unencrypted line are not asked for, because the warning about that comes first.

This came with 1.5.1. On 2027-01-02 the owner reported that "Download video" took the link of the website, and that the task got stuck in Activity. A player that has no video yet often has an empty address, and the WebView completes an empty address to the one of the page. So the page itself was offered as a video. Now the page never counts as its own video, unless it is nothing but a video. Why the task looked stuck was not seen: in the code a web page ends with "This link opens a web page and not a file", and a server that is silent or too busy is asked again for minutes or hours. Both are now noticed before there is a task.

On the same day, 24 public addresses were asked from the owner's computer, with an unknown name and with the one of a browser. No video file was refused because of the name, and no server was silent. A few sites refused pages to the unknown name. So Ta7weel keeps its own name.

**How it is downloaded.** With the engine for direct links, as if the link had been pasted: new connection, all checks of `:core:network`, no cookie of the page. So a video that needs a sign-in is not downloaded. One thing is new: the request says on which site the video was found (`Referer`, the site without the page), because many servers refuse otherwise. Every browser says the same.

**DuckDuckGo** is opened as its normal website and not changed: its name and its advertisements stay. Its terms do not allow its results inside a page or service of someone else, and this is neither. Ta7weel is no partner of DuckDuckGo, and no code of its app is used.

## What the browser may open

`PageRules` asks the same list as for links, before every request.

- **YouTube, TikTok, Instagram, X and SoundCloud** can be looked at. Nothing is taken from their pages. The button hands the address of the post to `:source:social`, as in [0022](0022-link-downloads.md) and [0023](0023-soundcloud.md).
- **Facebook, Snapchat, Reddit, Threads, Telegram and WhatsApp** are not opened, and pictures, scripts and frames from there are not loaded either. A link to them shows the guide.
- **Addresses in the user's own network** and in the phone are refused.
- Links that open other apps do nothing. Files of the phone, the location, windows that open by themselves (see [0027](0027-better-browser.md)) and cookies of third parties are off. So are service workers, which would ask behind the page.

**What cannot be checked.** This is a second way to the internet beside `:core:network`, and WebView tells an app less than OkHttp does. It does not say where a picture or script is redirected to, which computer a name stands for, or what goes through a WebSocket. So a page on an unknown site could still lead a picture to one of the six platforms or into the user's network. The page itself cannot, because its redirects are asked about. No other browser on the phone stops this either, and the downloads themselves keep every check.

## What stays on the phone

Nothing, apart from the bookmarks and the list that [0027](0027-better-browser.md) added. Closing the browser removes its pages, cookies, stores and cache. If Android ends the app before that, the next start does it. The pages that were open are not written down anywhere. A download from a page is listed like any other, and "Private download" is there too.

The WebView sends no usage data to Google (`MetricsOptOut`). Its check for dangerous sites stays on, because this browser opens pages nobody has chosen. It names itself as the WebView of an app, and the app does not pretend to be another browser. Some sites, such as the sign-in of Google, refuse that.

## What was tested where

| | Unit tests | Emulators, API 29, 33, 34, 35 and 37 | Real phone |
| --- | --- | --- | --- |
| Which requests are videos, which are not | Yes | Yes, `BrowserOnDeviceTest` | |
| An empty player is not the page itself | Yes | Yes | |
| Pages, refusals and silent servers are not offered | Yes | | |
| A video element and a stream, from the page to the saved file that plays | | Yes | |
| No request to the six platforms, from links, redirects of the page, pictures, scripts and frames | | Yes, seen by a proxy | |
| Cookies and stores are gone after closing | | Yes | |
| Every screen in English and Arabic, dark, large, with TalkBack names | Yes | | |
| DuckDuckGo and real sites | | | Waiting for the owner |
| Service workers, which only encrypted pages can have | | | Not tested |

Protected videos (DRM), live streams and encrypted streams are refused by the engine, as before. Players that put the video together from parts with names of their own are not found. Nothing here has run on a Samsung phone.
