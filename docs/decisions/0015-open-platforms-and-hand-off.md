# 0015: Choices made while building the open platforms and the hand-off

What is written here about YouTube, TikTok, Instagram and X was replaced by [0022](0022-link-downloads.md).

**One place to switch a platform off.** In `source/api/src/main/assets/platforms.json`, write `off` instead of `open` as its route. Its links then get a message, and nothing is sent to it, not even for a link to a plain page. Nothing else has to change, and a test does this for each platform.

**Opening the sheet asks the platform.** The picker cannot show what is in a post otherwise. This differs from links to files, where the site is contacted only after a tap on Download. The preview pictures come from the platform too, through the same `WebClient`.

**Other servers.** Everyone can run a Mastodon or PeerTube server, so a list of hosts is never complete. An address with the shape of a post is asked through NodeInfo which program runs there. If it is another one, the link is treated like any link to a file.

**PeerTube has the strictest reading.** Unless the server says that downloads are on, they are off. A copy of a video on another server is checked at the server it came from. Addresses of the player's own files are refused, because only the page of the video says what its author wants. The app offers the files of the video as a choice, and suggests the best up to 1080p.

**What counts as private.** Bluesky's label for "only for people with an account" is respected, although the interface gives the post anyway. Ta7weel never signs in anywhere. Media that a platform covers until a tap gets no preview.

**Quoted posts.** What a quoted post shows belongs to its author, so it is not in the list.

**A platform that wants a break gets it.** After "too many requests", nothing is sent to that server until the time it names, or for one minute.

**Long lists** end after 300 items, and nothing in them is chosen beforehand.

**Author and licence** are shown before the download, and stay with the job in Activity. They are in the job's options, so the database did not change. Where a platform names no licence, the sheet says so. Mastodon and Bluesky have no field for one.

**The job keeps the address of the file and not of the post.** "Forget links" therefore still forgets every address. The name of the author stays with the job, like the name of the file. A file whose address has expired needs the post to be shared again.

**Bluesky videos are streams.** They use the same code as other streams, with the best quality up to 1080p. 0012 left the choice of quality for streams to this stage. The brief does not ask for it, and no platform here needs it, so it is still open.

**Which test answers are real.** One answer of each platform was recorded on 2026-12-23, after the hosts were allowed where this was built. It showed two faults that are fixed: Commons adds marks for its statistics to file addresses, and names in the Archive have commas of their own. The answers for private posts, covered posts and downloads turned off are written after the documentation, because no real example was looked for. `LivePlatformsTest` got real files from PeerTube, the Internet Archive and a PeerTube podcast feed. For Mastodon, Bluesky and Commons it read the posts, but the servers with the files could not be reached from there, and neither could the NPR feed.

**The weekly check** runs every Monday and by hand. It keeps one issue: opened on a failure, changed when others fail, and closed when all work. Weekly and not daily, because each run costs some minutes of the Actions allowance. It uses each platform's own account or a famous old item. GitHub only starts it from the main branch.

**Wikimedia asks apps to give a contact address** in the name they send. Ta7weel sends only its own name and version, because there is no public address yet. One should be added before the release in Stage 14.

**The hand-off** opens the official app when it is installed, and otherwise the browser. The steps carry a date, and `docs/handoff-apps.md` says where each came from.

**What was tested where**

| | Unit tests | Emulators | Real phone |
| --- | --- | --- | --- |
| Posts of each platform, deleted, private and busy ones | Yes, with written answers | | |
| PeerTube with downloads off | Yes | | |
| Links to restricted platforms send nothing | Yes, also with the whole app | | |
| Switching each platform off | Yes | | |
| A chosen file is downloaded under its name | | `DownloadOnDeviceTest` | |
| The steps in the official apps | | | Waiting for the Xiaomi check |

Nothing here has run on a Samsung phone. Its gallery may have other names for sharing a file.
