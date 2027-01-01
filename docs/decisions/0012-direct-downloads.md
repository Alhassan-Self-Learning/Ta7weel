# 0012: Choices made while building direct downloads

**More parts of Media3.** Streams need its HLS, DASH and OkHttp modules, which belong to the Media3 the blueprint names. Its downloader loads the parts, and its Transformer joins them into one MP4 or M4A without encoding them again.

**Links without encryption.** Android has one switch for the whole app, so the manifest allows them. The engine still refuses each one, unless the user agreed to that link on the sheet. A redirect from an encrypted to an unencrypted address is refused without that yes.

**Addresses are checked after the name is resolved,** and the connection uses exactly the address that was checked. That covers every redirect and every part of a stream. The range 198.18.0.0/15 counts as private. Some VPN apps give every name an address from it, and downloads fail while such a VPN is on.

**A proxy of the phone** resolves names by itself, so only the name can be checked there.

**Progress is saved every second.** After a crash the engine trusts the length of the partial file, and asks for the rest with the ETag or the date of the first answer. If the server has neither, or the file has changed, the download starts again, and Activity says so.

**A web page in the middle of a download does not end it.** A hotel Wi-Fi answers every request with its sign-in page. While resuming, such an answer pauses the job after five tries, and the first part stays.

**No network costs no try.** The job waits, and Android starts it again. A try that got further than the one before resets the count. Since [0025](0025-steady-downloads.md) a broken connection is picked up at once, and tried for hours.

**Only formats that Ta7weel recognises are saved.** The first bytes decide. A web page is only accepted when the server says that it is an attachment. Apps and other programs are refused.

**Streams stop at 1080p.** Choosing the quality belongs to Stage 10. Live streams are refused, because they have no end.

**Private downloads** never appear in the history after they end. One that failed stays for up to a day, so that it can be tried again.

**Link history** starts at 30 days. With "Not at all", a finished download loses its link at once, and a failed one after a day, because Retry needs it.

**Open platforms** still say that they come in a later version. Stage 10 adds them.

**The database is at version 3,** with two new columns: private, and restarted.

**What was tested where**

| | Unit tests | Emulators, API 29, 34 and 37 | Real phone |
| --- | --- | --- | --- |
| Resume after a crash, a network change and a restart, with the same checksum | Broken connections | Yes, `download_drills.py` with 40 MB | |
| A file that changes during a pause | Yes | Yes | |
| Expired links, sign-in pages, endless redirects, wrong types, no length, slow servers | Yes | | |
| Redirects to private addresses and restricted platforms | Yes | Yes | |
| An encrypted stream is refused before any part is asked for | Yes | Yes | |
| HLS and DASH become one file | Yes | Yes, read by Android's own media code | |
| 2 GB, from Wi-Fi to mobile data, with the screen off | | | Waiting for the Xiaomi check |

The tests use a server name that only debug builds know, because a test server has a private address and the engine refuses those. Release builds have no such exception.

On API 37 the test server is reached through adb, because apps there need a permission for addresses in the home network. That connection does not break when Wi-Fi goes off, so on API 37 the network drill proves only the waiting and the resuming, and not the move from Wi-Fi to mobile data itself. API 29 and 34 prove that too.

Nothing here has run on a Samsung phone. Its battery settings may stop a long download while the screen is off.
