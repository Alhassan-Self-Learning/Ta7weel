# What stores and the law ask

**Google Play would refuse this version**, because it downloads from platforms whose terms forbid it, and because yt-dlp renews itself ([0022](../decisions/0022-link-downloads.md)). The answers below stay for a version without both.

Answers for the forms of Google Play, taken from the code. The route chosen for 1.0 has no forms, so there only the points for a lawyer count. The owner of the account sends them, and answers for them.

## Permissions

`app/approved-permissions.txt` is the whole list, and a test compares it with the app.

| Permission | Why, in the words of a store |
| --- | --- |
| `POST_NOTIFICATIONS` | Shows the progress and the end of a task that the user started. The app works without it |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Downloads a file from a link that the user gives, and waits for Wi-Fi if the user wants that |
| `RUN_USER_INITIATED_JOBS` | Runs downloads that the user started, on Android 14 and later |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Runs the same downloads on older versions |
| `FOREGROUND_SERVICE_MEDIA_PROCESSING` | Converts photos, video, audio and documents that the user chose |
| `WAKE_LOCK` | Finishes a conversion when the screen is off |
| `RECEIVE_BOOT_COMPLETED` | Goes on with tasks that a restart of the phone cut off |

The app asks for no access to all files, photos, location, contacts, camera or microphone, and it does not list the other apps.

### Foreground services

Google Play asks for a text and a short video for each type. Record the video on the phone, with the notification in sight.

- **Data sync.** "The user gives a link and taps Download. The file is saved to the phone. The notification shows the progress and stops the task with one tap. If the download were delayed or cut off, the user would not get the file they are waiting for." Video: paste a link, tap Download, pull down the notifications, cancel.
- **Media processing.** "The user chooses a video and taps Convert. The conversion takes minutes and goes on while the user does something else. The notification shows the progress and stops the task with one tap." Video: share a video to Ta7weel, tap Convert, lock and unlock the phone, open the result.

## Data safety

| Question | Answer | Why |
| --- | --- | --- |
| Does the app collect or share data? | No | Nothing goes to the developer. Links go only to the server that the user names, because the user asked for it. GitHub is asked for a newer yt-dlp, and learns nothing about links |
| Is data encrypted on its way? | Asked only if data is collected | HTTPS is the rule. For a link without it the app warns and asks first |
| Can users ask to delete their data? | Asked only if data is collected | Everything is on the phone, and goes away with the app |
| Crash reports | Not collected | They stay on the phone. The user may share one by hand |

Address of the privacy policy: `https://github.com/Alhassan-Self-Learning/Ta7weel/blob/main/docs/privacy/privacy-en.md`, and `privacy-ar.md` for Arabic.

## Content

- Category: Tools. No ads, nothing to buy, no account, so no login for the reviewers.
- Age: 13 and older. The app is not made for children, and a younger target group brings more rules.
- Content rating: no violence, no chat, no user content shared inside the app. The app opens links that the user gives, and since 1.5 it has a browser for the open internet. So a store that asks about unrestricted web access gets a yes, and the rating may become higher.
- The store texts name no site and promise no "any video". `store_check.py` refuses such words, in both languages.

## Points for a lawyer in Oman

The downloader is what needs a look. Converting own files is not disputed.

1. **Copying.** The English text of Oman's copyright law has [no general exception for private copies](https://www.wipo.int/wipolex/en/text/589897). Is the notice in the app enough: "Only download files that are yours or that you have permission to save"?
2. **Closed platforms.** Public posts on YouTube, TikTok, Instagram and X, and songs on SoundCloud, are downloaded with yt-dlp. Their terms forbid that. For YouTube, yt-dlp also solves the puzzles that its player gets, which a US court has let a claim about circumvention go ahead for, and Oman's law forbids tools for circumvention in Article 40. Nobody signs in, and files with DRM are refused. Is that acceptable for an app that is given to others, and does it differ from one that only its owner uses? Facebook, Snapchat and Reddit get no request.
3. **Open platforms.** It uses the public interfaces of Mastodon, Bluesky, PeerTube, Wikimedia Commons, the Internet Archive and podcasts, and shows author and licence when they name them. Does that need more?
4. **Who answers for it.** What does the person who publishes the app under their name owe to users and holders of rights, and which law counts, when the app is free and without an account?
5. **Privacy.** Does the policy cover Oman's law on personal data, given that nothing is collected?
6. **Licences.** Ta7weel is under the GPL 3.0, with FFmpeg under the LGPL and LibreOffice under the MPL inside. Google Play's terms allow this today. Is anything missing in the notices?
7. **Patents.** H.264, HEVC and AAC are written by the phone's own encoders, not by the app. Is that enough for a free app?

If there is no lawyer, the owner can accept the risk in writing, as the plan allows. This sentence is enough: *"I have read docs/release/declarations.md, I know that no lawyer looked at the download features, and I accept the risk of releasing Ta7weel 1.0.0."* With the chosen route 2 of [routes.md](routes.md) anyone can get the app. Route 1 would keep the risk smaller, because at most 50 known devices get it.
