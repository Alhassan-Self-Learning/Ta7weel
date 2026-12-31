# 0025: Downloads only pause when nothing else is left

**Reported by the project owner on 2026-12-30.** After some days of use, many downloads of videos and music paused by themselves and did not go on. The report does not name the sites, or whether the screen was off. So every way in which a download could end up as "Paused" was looked for, and each one below was first shown in a test or a trial.

| What happened | What it does now |
| --- | --- |
| After five failed tries, about five minutes, a download paused for good. A long tunnel, a tired router or a battery saver that takes the network away was enough, and it hit the whole queue | Up to 40 tries, about three hours, as long as the connection or the server is the problem and not the file |
| After the phone had ended the app three times, a download paused, even when it had got further each time | Every megabyte that arrives starts the count again |
| When the phone stopped the app, for example with its cleaner, the download said "Paused" as if the user had done it, and stayed that way (found on the owner's phone on 2026-12-31) | It stays in the queue and goes on when the app is opened, or by itself when the app is still there after ten seconds |
| A paused download stayed paused | Opening the app continues what a problem has paused. What the user has paused stays that way |
| A wait of minutes went on when another network was there already | A new network, or internet that is back on the old one, ends the wait. So does opening the app, and the button "Try now" |
| Three broken connections sent a YouTube download to the other address of the phone, which YouTube may refuse with "not a bot" | The address that worked is kept. After each piece that arrives there are new tries |
| yt-dlp reads up to 4 MB at once. On a connection that had become very slow, nothing moved and nothing ended | It reads small pieces, and replaces a connection that brings less than 50 KB/s for 20 seconds, twice at most in a run |
| Every broken connection of a direct download cost ten seconds and more | It is picked up after one second, as long as something arrives in between |
| Android ended the program for posts, and the download failed | It is tried again and goes on where it was |
| A song was downloaded with the screen off, and became an MP3 when somebody took the phone in the hand | The transfer that downloaded it also converts it (Android 14 and later) |

**This changes [0009](0009-job-system.md) and [0012](0012-direct-downloads.md),** and the blueprint's five tries. Five still holds for everything that says nothing about the connection: a sign-in page of a hotel, a server that has never given a piece of the file, and every conversion. A site that names a time itself with `Retry-After` is left alone until then, whatever the network does. Only "Try now" goes before that, because then the user has decided.

**The waits** still grow from 10 seconds to five minutes. The app keeps its background time during all of them, because Android 14 and later give a download no such time again until the app is opened.

**A server without resume** no longer counts as progress when it sends the same beginning again and again, and gets the usual five tries. Otherwise a large file could be loaded for hours over mobile data.

**The tunnel for yt-dlp** tries a second server of a site when the first does not answer, and one bad moment no longer switches IPv6 off for the whole download.

**Who is "the user"?** Android gives the reason `STOP_REASON_USER` when an app is force-stopped. Ta7weel took that for the user's own pause. But [the button in Android's list of active apps ends the process without telling the app](https://developer.android.com/develop/background-work/background-tasks/uidt#stop-user), so a stop that the app hears of never comes from there. Only the buttons in Ta7weel pause a download now. That Xiaomi's cleaner stops apps in this way is reported by many developers, and is not written down by Xiaomi. A download that an older version has paused like this looks the same as one paused by the user, so it has to be continued by hand once.

**What Ta7weel cannot change.** A phone can forbid an app to work in the background. On Xiaomi that is "Battery saver" with "No restrictions" and "Autostart", on Samsung "Never sleeping apps". The help screen names both. A download then waits, and goes on when the app is opened.

**What was tested where**

| | Unit tests | Trial with the real yt-dlp and a server of our own | Emulators, API 29, 33, 34, 35 and 37 | Real phone |
| --- | --- | --- | --- | --- |
| Tries for hours, another network, opening the app, the user's own pause | Yes | | | |
| Ended five times by the phone | Yes | | Yes, `download_drills.py kills` | |
| Force-stopped twice, then only its work taken away | Yes | | Yes, `stopped` | |
| Every connection breaks after 3 MB | Yes | Yes | Yes, `cuts` | |
| Asleep, the server away for 100 seconds, then an MP3 | In parts | | Yes, `asleep` | |
| Silent and very slow connections | Yes | Yes | | |
| YouTube, TikTok, Instagram, X and SoundCloud themselves | | | | Waiting for the owner |

An emulator can be put into Android's deepest sleep, but it does not have the battery rules of a phone maker. Nothing here has run on a Samsung phone.
