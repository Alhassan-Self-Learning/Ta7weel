# How the official apps share media

Ta7weel sends nothing to Facebook, Snapchat, Reddit, Threads, Telegram and WhatsApp. Its hand-off sheet explains how to save a file with the official app instead. Public posts on YouTube, TikTok, Instagram and X are downloaded ([0022](decisions/0022-link-downloads.md)), and songs on SoundCloud ([0023](decisions/0023-soundcloud.md)). There the sheet is for links that are no posts, and for posts that Ta7weel cannot get. The steps are in `source/api/src/main/assets/platforms.json`, in English and Arabic. Change them there and here together, with a new date.

**No row has been followed in the real app yet.** The steps come from the pages below, read on the date in the table. The menus in Arabic are translations and may have other names in the app. After a check on a phone, write the app's version into the last column, and as `testedVersion` into the list.

| Platform | What the official app gives | What it does not give | Read on | Source | Checked in the app |
| --- | --- | --- | --- | --- | --- |
| YouTube | Your own videos, in YouTube Studio: Content, menu, Download. MP4 with 720p or 360p. | Videos of others. Downloads in the YouTube app stay in that app. | 2026-12-23 | [YouTube Help](https://support.google.com/youtube/answer/56100) | Not yet |
| TikTok | Videos: Share, Save video | Videos whose author has turned saving off | 2026-12-23 | Guides of others | Not yet |
| Instagram | Reels of public accounts: paper plane, Download | Reels whose author has turned it off. Photos and carousels are unclear. | 2026-12-23 | [Instagram Help](https://help.instagram.com/1392551434468488), guides of others | Not yet |
| Threads | A copy of your own data: Settings, Account, Download your information | Posts of others. There is no such button. | 2026-12-23 | Guides of others | Not yet |
| Facebook | Photos: three dots, Save to phone | Videos are unclear, so the sheet speaks of photos only | 2026-12-23 | Guides of others | Not yet |
| Snapchat | Your own Snaps: Memories, three dots, Export Snap, Download | Snaps of others | 2026-12-23 | Guides of others | Not yet |
| X | Photos: three dots, Save. This one is a guess from how it was before. | Videos, except for paying members and when the author allows it | 2026-12-23 | Guides of others | Not yet |
| Reddit | Photos and videos in full screen: three dots, Download | Posts where the button is missing | 2026-12-23 | Guides of others | Not yet |
| Telegram | Photos and videos: three dots, Save to Gallery | Chats and channels that do not allow saving | 2026-12-23 | Guides of others | Not yet |
| WhatsApp | Anything in a chat: press and hold, three dots, Share. Goes straight to Ta7weel. | What can be viewed only once | 2026-12-23 | Known behaviour, not found on an official page | Not yet |
| SoundCloud | On its website, signed in: Download file below the track | Tracks whose artist has not turned downloads on. The app gives no files, and what is saved there for offline listening stays in it. | 2026-12-25 | [SoundCloud Help](https://help.soundcloud.com/hc/en-us/articles/115003448787), read through a search and not opened | Not yet |

"Guides of others" are articles on technology sites, not pages of the platform. The help pages of most platforms could not be opened where this was written.
