# 0022: Links to Instagram, TikTok, X and YouTube are downloaded, with yt-dlp

**Decided by the project owner on 2026-12-24**, after hearing that it breaks the terms of these platforms, that a claim about copy protection is possible, and that it stops working whenever a site changes. It replaces 0001 for these four, and the part of the blueprint "Why there is no yt-dlp option". Facebook, Snapchat, Reddit, Threads, Telegram and WhatsApp keep the guided hand-off, and nothing is sent to them.

**What it does.** A link to one post opens the sheet for posts, with the versions of the video, the sound alone, or the parts of the post to choose from. Only what the site gives to every visitor is loaded: nobody signs in, no cookies are taken from a browser, and there is no way to give a password. Files with a DRM mark, private posts, live videos, and posts that ask for an account get a message instead. It offers the platform's own app, with the steps of the hand-off. Links to channels, profiles, stories and lists get the hand-off at once.

**Why yt-dlp.** None of the four has an interface that gives files. yt-dlp is free (Unlicense), is repaired within days when a site changes, and has no part that has to stay secret. The ready packages for Android were looked at and left out. youtubedl-android ships programs that others have built, in versions that lag behind. Chaquopy brings a build plugin of its own for a whole Python in the app's process.

**Our own Python.** yt-dlp needs CPython, and YouTube needs a JavaScript engine. `python/` builds CPython 3.14.9 and QuickJS-ng 0.19.0 from their official sources, on GitHub, only when a file there changes. The result is a release like the one of FFmpeg (0018), with its source, and Gradle takes it only with the checksum in `gradle/verification-metadata.xml`. It adds about 10 MB for each kind of processor. Phones with 32 bits get no Python. The app says so there, and offers the platform's own app.

**A process for every link.** `fetch.py` gets one order, answers in lines of JSON, and ends. It also ends when the app does. It starts from the folder of the app's own libraries, the only place where Android lets an app start a program. A fault in Python or in the JavaScript of a site ends that process and not the app.

**One door to the internet.** The process gets no other way out than `WebTunnel` in `:core:network`: a door on the phone itself, with a password made for each run. It checks what `WebClient` checks for every connection, so only port 443, only public addresses, and none of the platforms with a hand-off. The content stays encrypted from yt-dlp to the site, and yt-dlp checks the certificates with the list of the phone. This is a limit for mistakes and for hostile answers. It is no jail, because Android gives the process the same rights as the app.

**yt-dlp does not say that it is Ta7weel.** The blueprint wants that of every request. These sites answer browsers only, and yt-dlp asks like one. The privacy policy says so. All other requests of the app keep its name.

**yt-dlp renews itself.** An app that has to be installed by hand cannot keep up with four sites. After a link to one of them was used, Ta7weel asks GitHub for the latest release of yt-dlp, once a day at most, and at once when a site was not understood. It takes the official file only over HTTPS from github.com, compares it with the checksum of the same release, starts it once, and keeps the old one if that fails. **This is code that arrives after the installation.** Whoever takes over the releases of yt-dlp could run code with the rights of the app. The checksum does not help against that, because it comes from the same place. yt-dlp also signs its checksums with GPG, which is not checked: that needs another library. The settings have a switch, and without it yt-dlp only changes with the app. Google Play forbids such code.

**Google Play is out** for this version, for this reason and for the terms of the platforms. The route chosen on the same day, an APK from GitHub, needs no store.

**The job keeps the address of the post**, unlike 0015, because the addresses of the files are good for some hours only. It keeps the choice as "part/version", such as `0/1080`. When that version is gone, the next smaller one is taken.

**Picture and sound come apart** for most of YouTube and Instagram. `PartsJoiner` puts them into one MP4 with Media3, without encoding again, so the quality stays and it takes seconds. H.264 is preferred where it exists, because every app can open it. YouTube has it up to 1080p. Above that it is VP9 or AV1, which older phones may not play. Up to 1080p is chosen beforehand.

**TikTok keeps picture and sound together**, and lists the song of the post beside them. Somebody may speak over that song, so it is never taken for the sound of the video. "Only the sound" loads the smallest video with sound and takes the sound out of it. Versions without sound are left out when others have it.

**TikTok names two servers for each file**, and one can close connections while the other answers. The script tries four times, each time with the next server. After that the job waits and tries again, like every download.

**YouTube is asked twice at most.** It answers one of its own apps without a riddle in JavaScript, with the same qualities. That way comes first. Only when it gives nothing does QuickJS solve the riddle, which takes seconds on a PC and longer on a phone. A file that YouTube refuses with 403 is asked for up to three times with new addresses.

**Photos of X** are not known to yt-dlp. The script reads them from the same answer, in the size that was uploaded. It uses an inner function of yt-dlp for that. If a newer yt-dlp loses it, photos of X stop and videos go on. **Photos of Instagram** come without their sizes, the best one last.

**Pausing** ends the process and keeps the parts. yt-dlp continues them where they stopped.

**One failure at a time.** The faults of yt-dlp are sentences in English. `fetch.py` sorts them into kinds, and the app shows its own text. What it does not know counts as "the site has changed", which looks for a newer yt-dlp.

**To switch one off**, write `handoff` as its route in `platforms.json`. `SocialPlatform.kt` knows which addresses are posts.

**Tried with real links** on 2026-12-24, with this script and yt-dlp 2026.12.12 on a PC at home, not in the app. GitHub and the cloud container cannot do that, because these sites turn away their addresses or are not reachable there.

- YouTube: two of three downloaded, picture and sound. The third is gone.
- X: a video downloaded in the first trial. In the second, two more opened, and the one that was loaded was too large for the time limit of the trial.
- Instagram: five of seven posts opened. The four that were loaded all downloaded, two with picture and sound apart, and two that Instagram itself marks as silent. It gave nothing for the other two without an account, and the script says so.
- TikTok: all five of the last run downloaded, four videos with sound and one song. An hour before, most connections to its two servers were closed for some minutes, whatever program asked. In that run three posts were refused for the address of the PC.

X names only the highest rate of a video, which made one three times as large as it was. So the app shows no size for these before the download.

**The first check on a phone**, 1.1.0 on a Xiaomi on 2026-12-25: videos of X and Instagram downloaded. A photo of Instagram came as a copy of 150 x 150, because the script took the first of several without a size. A video of YouTube got the answer "Nothing is there". The same link works on a PC at the same place. The script had covered what YouTube said with a sentence of yt-dlp, so the true reason is not known. 1.1.1 repairs the photo and the sentence, adds photos of X, and asks YouTube in the way that worked on the PC. On that PC the repaired script loaded photos of two posts of X and two of Instagram in full size, and the video of YouTube with its sound. Asked for the sound alone, YouTube refused once with 403.

Photos on TikTok were not tried with real posts. QuickJS was not part of these trials, because Windows blocks the unsigned program there. The same version, built for Linux, solved both tasks of YouTube's player of that day in 6 seconds. A phone takes longer, and yt-dlp keeps the result for the next link.
