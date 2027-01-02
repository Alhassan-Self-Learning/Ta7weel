<!-- Copy of the reviewed plan, saved in Stage 0 on 2026-12-22. Diagrams appear as text. Changes since then are recorded in docs/decisions/. -->

# Ta7weel technical blueprint and roadmap

Dec 22, 2026 · @IX\_Special

## Summary

Ta7weel can be an excellent offline converter and a dependable downloader for shared files, direct links and open platforms. It cannot lawfully be a paste-any-link downloader for YouTube, TikTok, Instagram, Facebook, Snapchat or X: their terms prohibit automated extraction, and Google Play policy bars apps that break a service’s terms.

**Changed on 24 December 2026.** The owner of the project decided that public posts on Instagram, TikTok, X and YouTube are downloaded all the same, knowing these limits. How that works, what stays out and what it costs is in [0022](decisions/0022-link-downloads.md). Where this plan says otherwise about these four, that decision counts. Since 25 December songs on SoundCloud are downloaded as well, see [0023](decisions/0023-soundcloud.md).

The plan therefore gets media into the app by four routes, and conversion is the centre of the product:

1. **Shared files.** Any app that can share a photo, video, voice note or document can send it to Ta7weel. This covers WhatsApp, Telegram, Discord and most galleries and file managers.
2. **Direct links.** A link that points straight at a file downloads with progress, pause and resume.
3. **Open platforms.** Mastodon, PeerTube, Bluesky, Wikimedia Commons, the Internet Archive and podcast feeds publish media through documented public interfaces.
4. **Guided hand-off.** For a restricted platform, which now means Facebook, Snapchat, Reddit, Threads, Telegram and WhatsApp, Ta7weel recognises the link, makes no request to that site, and shows how to save with the platform’s own button and share the file back.

### Key decisions

| Decision | Choice | Why |
| --- | --- | --- |
| Language and UI | Kotlin, Jetpack Compose, Material 3 | Current Android default, and one toolkit for English and Arabic layouts |
| Android versions | Minimum Android 10 (API 29), target Android 17 (API 37) | From API 29 the app can save to shared storage with no storage permission |
| Media conversion | Media3 Transformer first, FFmpeg second | Media3 uses the phone’s video hardware. FFmpeg covers MP3, GIF and older containers |
| FFmpeg licence | LGPL build made from source, no x264 or x265 | Keeps the choice of app licence open |
| Office to PDF | Text and CSV extraction first, LibreOffice engine only if it passes a trial | The engine adds about 78 MB for one processor type |
| Social extraction (yt-dlp) | Instagram, TikTok, X and YouTube, public posts only, since [0022](decisions/0022-link-downloads.md) | Breaks platform terms, risks anti-circumvention law, and fails often. The owner accepted that |
| Backend | None | No server means no accounts, no logs and no running cost |

### Decisions needed from you

Work can start on the recommended defaults. Each choice can change until the stage named.

| Question | Recommended default | Needed by |
| --- | --- | --- |
| Where will the app be released? | Test privately first, then Google Play and a signed APK from the same policy-safe code | Stage 14 |
| Will the source code be public? | Decided on 2026-12-23: public, under the GPL 3.0 | Stage 7 |
| Is high-fidelity Office to PDF worth a larger download? | Decide on the results of the Stage 12 trial | Stage 12 |
| Which phones will you test on? | At least one Samsung or Xiaomi phone, because their battery managers stop background work | Stage 3 |

## Platform feasibility

The messaging apps work well through file sharing. The large video and photo networks are limited to files the user saves with the platform’s own tools.

*Diagram: Every share is classified on the phone before any network request (intake flow · 4 routes)*

Share, paste or pick · from any app, or inside Ta7weel\
Classify on the device · file type, or link against the bundled platform list\
Shared file · WhatsApp, Telegram, · Discord, gallery\
Direct link · the server answers · with a media file\
Open platform · documented public · interface\
Restricted platform · no request is made · to the site\
Convert offline\
Download, then · offer to convert\
List media, pick, · then download\
Show how to save · and share it back

### Platform by platform

| Platform | Sharing a file to Ta7weel | Sharing a link to Ta7weel | What limits it |
| --- | --- | --- | --- |
| WhatsApp | Yes: photos, videos, voice notes, documents | Not applicable | End-to-end encrypted, so the user must share each item. Status folders are covered below |
| Telegram | Yes, unless the chat blocks saving | Guided hand-off | A full client is possible under the [Telegram API terms](https://core.telegram.org/api/terms), but needs the user’s login and is out of scope |
| Discord | Yes | Yes, for attachment links until they expire | Attachment links are [signed and carry an expiry time](https://docs.discord.com/developers/reference.md). Automating a user account is out |
| YouTube | Only the user’s own exported files | Public posts, with yt-dlp ([0022](decisions/0022-link-downloads.md)). Otherwise the hand-off, or Google Takeout for own uploads | [Terms](https://www.youtube.com/static?template=terms) bar downloading and automated access. The [API policies](https://developers.google.com/youtube/terms/developer-policies) also bar storing video or separating its audio |
| TikTok | Yes, after the user saves a video in TikTok | Public posts, with yt-dlp ([0022](decisions/0022-link-downloads.md)). Otherwise the hand-off | Its [US terms](https://oag.ca.gov/sites/default/files/TikTok%20California%20AB%20587%20Report%20%28Q3%20%26%20Q4%202025%29.pdf/TikTok%20California%20AB%20587%20Report%20%28Q3%20%26%20Q4%202025%29.pdf) bar automated extraction. The [Display API](https://developers.tiktok.com/doc/display-api-overview/) returns metadata for the signed-in user’s own videos |
| Instagram | Yes, after the user downloads a public reel in Instagram | Public posts, with yt-dlp ([0022](decisions/0022-link-downloads.md)). Otherwise the hand-off | [Meta bars automated access](https://developers.facebook.com/docs/development/terms-and-policies/automated-data-collection/) outside its APIs. Its [oEmbed endpoints](https://developers.facebook.com/blog/post/2026/06/15/tokenless-access-to-meta-oembed-apis/) return embed code, not files |
| Facebook | Yes, for photos the user saves | Guided hand-off, or the user’s own account export | Same Meta rules as Instagram |
| Snapchat | Own Memories exported by the user | Guided hand-off | [Snap’s terms](https://www.snap.com/terms) bar downloading content and unapproved third-party apps |
| X | Yes, for images the user saves | Public posts, with yt-dlp ([0022](decisions/0022-link-downloads.md)). Otherwise the hand-off | [Terms](https://ag.ny.gov/sites/default/files/social-media-policy-report/2026-q1q2-x-corp-policy-1.pdf) bar scraping. The API is paid per use, [about $0.005 a post](https://postproxy.dev/blog/x-api-pricing-2026/), and would need a server to protect the key |
| SoundCloud | Yes, after the user downloads a track on its website | Songs as MP3, with yt-dlp ([0023](decisions/0023-soundcloud.md)). Otherwise the hand-off | [Terms](https://soundcloud.com/terms-of-use) bar saving streams, unless the artist offers the file |
| Spotify | No | Nothing | Every song is copy-protected ([0023](decisions/0023-soundcloud.md)) |
| Reddit | Yes, after the user saves media in Reddit | Guided hand-off | Reddit stopped taking new API requests on 31 October 2026 and [ends public API access in March 2027](https://www.techrepublic.com/article/news-reddit-rss-public-api-shutdown/) |
| Mastodon, PeerTube, Bluesky | Yes | Yes | Public interfaces: [Mastodon media](https://docs.joinmastodon.org/entities/MediaAttachment/), [PeerTube](https://docs.joinpeertube.org/api-rest-getting-started), [Bluesky blobs](https://atproto.com/specs/blob). Author and instance settings still apply |
| Wikimedia, Internet Archive, podcasts | Yes | Yes | Open catalogues and feeds. The licence is shown before download |

How each official app shares or saves changes with its version. Stage 10 checks every row on a real phone before the in-app instructions are written.

### Own-account exports

Most of these networks let people download their own data as an archive. A later importer can open that archive offline and sort or convert the media, which gives creators their own content without scraping.

### WhatsApp statuses

Android blocks apps from [picking `Android/data`](https://developer.android.com/training/data-storage/shared/documents-files), but its documentation does not list `Android/media`, where WhatsApp keeps media. A user-chosen folder could therefore expose viewed statuses. This stays an optional experiment, because statuses belong to contacts who expect them to disappear.

### Why there was no yt-dlp option

These reasons are still true. The owner weighed them on 24 December 2026 and decided for it, see [0022](decisions/0022-link-downloads.md).

- **Law.** In January 2026 a US federal court [let a claim proceed](https://torrentfreak.com/ripping-clips-for-youtube-reaction-videos-can-violate-the-dmca-court-rules/) that bypassing YouTube’s rolling cipher is circumvention. It is an early ruling, not a final one. Oman’s copyright law also [prohibits circumvention and tools made for it](https://www.wipo.int/wipolex/en/text/589897) in Article 40.
- **Store policy.** Google Play bars apps that [use a service against its terms](https://support.google.com/googleplay/android-developer/answer/16559646?hl=en), and lists [unauthorised copying of copyrighted media](https://support.google.com/googleplay/android-developer/answer/9888072?hl=en) as infringement.
- **Reliability.** YouTube support in yt-dlp now needs [a JavaScript engine](https://github.com/yt-dlp/yt-dlp/wiki/ejs) and, for many clients, [proof-of-origin tokens](https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide). An embedded copy breaks whenever the site changes.

## Scope and feature specifications

Version 1.0 converts and organises media offline and downloads from permitted sources. Everything below ships in 1.0 unless it is marked later.

### Features

| Feature | What the user gets | Rules it must follow |
| --- | --- | --- |
| Share target | Ta7weel appears in the share menu for media, documents and links, for one item or many | The sheet opens over the calling app. Files are read before access expires |
| Smart classification | The right action is offered first: convert, download, choose media or hand-off | File content decides the type, not only its name |
| Image conversion | JPEG, PNG, WebP, HEIC and AVIF, with resize, quality and target file size | Location data is removed by default. A clear switch keeps it |
| Video conversion | MP4 or WebM output, resolution, quality, trim, mute, extract audio | Copy streams without re-encoding whenever settings allow |
| Audio conversion | MP3, M4A, Opus, FLAC, WAV, with bitrate, trim and tags | Voice notes convert in one tap |
| GIF tools | Video to GIF or animated WebP, GIF to MP4 | Show the estimated size before starting |
| PDF tools | Images to PDF, PDF to images, merge, split, reorder, rotate, extract text | Password-protected files ask for the password and never store it |
| Text documents | TXT, Markdown, CSV and HTML to PDF | Arabic and mixed-direction text must render correctly |
| Office documents | DOCX and PPTX to text, XLSX to CSV. Office to PDF depends on the Stage 12 trial | Label text-only results as text-only |
| Downloads | Progress, speed, pause, resume, cancel, retry | Verify size and type before a file appears in shared storage |
| Batch | One preset for many files, with per-file results | One failure never stops the rest |
| Activity | Live queue and full history, searchable, with retry, clear and deleting single tasks | History stays on the phone |
| Library | Everything Ta7weel made, by type and date, with open, share, rename, delete, convert again | Files the user moved or deleted elsewhere are shown as missing |
| Presets | Built-in choices such as “WhatsApp-size video”, plus the user’s own | The last choice for each file type is remembered |
| Settings | Save locations, Wi-Fi only, concurrency, metadata, theme, language, link history | Every setting takes effect without a restart |

### Conversion coverage

| From | To | Engine | Stage |
| --- | --- | --- | --- |
| JPEG, PNG, WebP, HEIC, AVIF, BMP, still GIF | JPEG, PNG, WebP, HEIC, AVIF | Android codecs | 5 |
| MP4, MOV, MKV, WebM, 3GP and audio that the phone can decode | MP4 (H.264, HEVC or AV1), M4A, WAV | Media3 | 6 |
| AVI, FLV, WMV, MPEG and other older video | MP4 | FFmpeg | 7 |
| Any supported audio | MP3, Opus, FLAC, OGG | FFmpeg | 7 |
| Video, or a set of images | GIF, animated WebP | FFmpeg | 7 |
| SVG, TIFF | PNG, JPEG, WebP | SVG renderer, FFmpeg | 7 |
| Images | PDF | Android PDF writer | 8 |
| PDF | JPEG, PNG, TXT, merged or split PDF | Android PDF renderer, PdfBox | 8 |
| TXT, Markdown, CSV, HTML | PDF | Android text layout, print renderer | 8 |
| DOCX, PPTX, ODT | TXT, HTML | Own parser | 12 |
| XLSX, ODS | CSV | Own parser | 12 |
| DOC, DOCX, XLS, XLSX, PPT, PPTX | PDF | LibreOffice, if approved | 12 |

### Not in version 1.0

- PDF to editable DOCX. On-device results are poor, so the app offers text extraction and says so.
- Reading text in scanned pages (OCR), cloud sync, and video editing beyond trim and mute.
- A built-in browser. It came later, for finding videos ([0026](decisions/0026-browser.md)), and then got tabs and a block list ([0027](decisions/0027-better-browser.md)).
- Anything protected by DRM. The app says the file is protected and stops.

## Technology stack and architecture

Ta7weel is a single-activity Compose app split into Gradle modules, with one job system between the screens and the engines. A new format or source is a new module, not a change to existing screens.

*Diagram: Screens talk to one job system, and engines plug in behind it (architecture · 4 layers)*

Feature modules: Compose screens and view models · Share intake · Convert · Activity · Library · Settings\
Job system: the only way work starts, stops or reports progress · Queue and state machine · limits on parallel work · retry rules · notifications · crash recovery · Runs on user-initiated transfer jobs (Android 14 and later) or WorkManager\
Engines: each one knows how to do a kind of work · Image · Android · Media · Media3 · Fallback · FFmpeg · Document · PDF, text · Download · OkHttp · Sources · resolvers\
Core modules: no screens, no engine code · Model · database (Room) · settings (DataStore) · file staging and publishing · network · design system · Every layer above may use core. Core never depends on a layer above it\
start, cancel\
observe state\
run\
progress, result, error

### Stack

Versions are the latest stable releases found on 22 December 2026. Stage 0 confirms them against the Maven repositories and pins them in one version catalogue.

| Area | Library | Version |
| --- | --- | --- |
| Build | [Android Gradle Plugin](https://developer.android.com/build/releases/agp-9-5-0-release-notes), Gradle, Kotlin, KSP | 9.5.0, 9.9.4, 2.5.0, 2.3.16 |
| UI | [Compose BOM](https://developer.android.com/develop/ui/compose/bom), [Material 3, Activity, Lifecycle](https://developer.android.com/jetpack/androidx/versions) | 2026.12.00, 1.5.0, 1.13.1, 2.11.1 |
| Navigation | [Navigation 3](https://developer.android.com/jetpack/androidx/versions) | 1.2.2 |
| Dependency injection | Hilt, with the [AndroidX Hilt extensions](https://developer.android.com/jetpack/androidx/versions) | 2.61, 1.4.0 |
| Database | [Room 3](https://developer.android.com/jetpack/androidx/releases/room3) | 3.0.3 |
| Settings | [DataStore](https://developer.android.com/jetpack/androidx/versions) | 1.3.0 |
| Background work | [WorkManager](https://github.com/KR1901/court-pace-index/pull/59), plus the platform JobScheduler | 2.12.0 |
| Media | [Media3](https://developer.android.com/jetpack/androidx/versions) Transformer, ExoPlayer, Inspector | 1.11.1 |
| Older formats | [FFmpegKitNext](https://github.com/arthenica/ffmpeg-kit-next), LGPL build from source | 9.x |
| HEIC and AVIF output | [HeifWriter, ExifInterface](https://developer.android.com/jetpack/androidx/versions) | 1.2.0, 1.4.2 |
| SVG and Markdown input | AndroidSVG, commonmark-java | 1.4, 0.33.0 |
| PDF | Android PdfRenderer and PdfDocument, PdfBox-Android | 2.0.27.0 |
| Network | OkHttp, kotlinx.serialization, jsoup | 5.5.1, 1.13.0, 1.24.1 |
| Links to five platforms ([0022](decisions/0022-link-downloads.md), [0023](decisions/0023-soundcloud.md)) | [yt-dlp](https://github.com/yt-dlp/yt-dlp), run by [CPython](https://www.python.org/) with [QuickJS-ng](https://github.com/quickjs-ng/quickjs), both built from source | 2026.12.12, 3.14.9, 0.19.0 |
| Images in the UI | Coil | 3.7.0 |
| Tests | JUnit 4, Robolectric, Roborazzi, Turbine, MockWebServer | 4.13.2, 4.18.1, 1.82.0, 1.2.1, 5.5.1 |
| Device tests | [UI Automator, Macrobenchmark](https://developer.android.com/jetpack/androidx/versions) | 2.4.1, 1.5.0 |

- **Room 3 over Room 2.** It is the current line, generates Kotlin only and has no kapt cost. WorkManager’s own Room 2 copy can sit beside it.
- **OkHttp over Ktor.** The app is Android only and needs precise control of ranges, redirects and cancellation.
- **FFmpegKitNext over the forks.** The original FFmpegKit is retired. The author’s successor publishes source only, so the project builds and hosts its own pinned binary.

### Module map

| Module | Holds | May depend on |
| --- | --- | --- |
| `:app` | Activity, navigation, dependency wiring | Everything |
| `:feature:intake`, `:convert`, `:activity`, `:library`, `:settings` | One user area each | Core modules and engine contracts. `:feature:intake` also uses `:source:api` |
| `:core:model` | Plain Kotlin types: job, format, preset, error | Nothing |
| `:core:jobs` | Queue, state machine, runners, notifications | Model, database, files, engine contracts |
| `:core:database`, `:core:settings`, `:core:files`, `:core:network` | Storage and I/O | Model |
| `:core:designsystem` | Theme, components, icons, strings | Nothing |
| `:engine:api` | `Converter`, `ConversionPlanner`, `Capability` contracts | Model |
| `:engine:image`, `:media`, `:ffmpeg`, `:document`, `:office` | One engine each | Engine contracts, files |
| `:engine:download` | Resumable transfer | Network, files, engine contracts |
| `:source:api`, `:source:direct`, `:source:open` | Link classification and resolvers | Network, model |
| `:source:social` | yt-dlp for Instagram, SoundCloud, TikTok, X and YouTube, and the Python that runs it | `:source:api`, network, model |
| `:testing`, `:benchmark`, `build-logic` | Fakes, sample files, performance tests, build conventions | As needed |

### Core contracts

```kotlin
interface Converter {
    val id: EngineId
    suspend fun capabilities(): Set<Capability>          // checked on this phone, then cached
    suspend fun probe(input: InputRef): MediaInfo
    fun convert(request: ConvertRequest): Flow<EngineEvent>  // Progress, Output, Failed
}

interface SourceResolver {
    fun matches(link: Link): Boolean                     // offline, host rules only
    suspend fun resolve(link: Link): Resolution          // Items, NeedsHandoff, Unsupported
}
```

- State flows one way: a screen sends an intent, the view model calls a use case, and the database emits the new state.
- Engines write only to a staging file they are given. They never touch shared storage or notifications.
- Cancellation is coroutine cancellation. Every engine must stop within two seconds of it.
- The planner picks the cheapest route: copy streams, then hardware encoding, then FFmpeg.

## Android implementation details

The hard limits are background time, temporary file access and phone-maker battery managers. The design treats each as normal behaviour, not an edge case.

### Share intent

- Register a separate, translucent `ShareActivity` for `ACTION_SEND` and `ACTION_SEND_MULTIPLE`, with explicit types: `image/*`, `video/*`, `audio/*`, `text/plain`, PDF, and the Office types. Avoid `*/*`, which would show Ta7weel for files it cannot use.
- Register `ACTION_VIEW` for documents and media only. Do not claim web links from other sites.
- Read text shares by extracting the first valid web address, because many apps add a caption around the link.
- A shared file’s permission can end with the activity. Copy small files to staging at once. For large files, start the copy job while the sheet is still visible.
- When Ta7weel shares a file out, set the read-permission flag explicitly. Android plans to [stop granting it automatically in Android 18](https://developer.android.com/about/versions/17/behavior-changes-all).
- Treat every incoming name, type and address as hostile. Never build a file path from a shared name.

### Background work

| Work | Android 14 and later | Android 10 to 13 |
| --- | --- | --- |
| Downloads | [User-initiated data transfer job](https://developer.android.com/develop/background-work/background-tasks/uidt) | WorkManager foreground work, type `dataSync` |
| Conversions | WorkManager foreground work, type `mediaProcessing` on Android 15 and later, `dataSync` on Android 14 | WorkManager foreground work, type `dataSync` |
| Clean-up of old staging files | WorkManager periodic work | Same |

- User-initiated jobs must be scheduled while the app is visible. The share sheet meets this. A retry from a notification must open the app first.
- One transfer job drains the whole download queue, so the user sees one notification for a batch.
- `dataSync` and `mediaProcessing` services each get [6 hours in 24](https://developer.android.com/develop/background-work/services/fgs/timeout), reset when the user opens the app. On timeout the job saves its state, pauses, and posts “Open Ta7weel to continue”.
- Android 17 [caps app memory](https://developer.android.com/about/versions/17/behavior-changes-all). FFmpeg and LibreOffice therefore run in a separate `:engine` process, so a crash or kill there never takes down the app.
- The screen shows live help for phones known to stop background work. Asking to ignore battery optimisation is a last resort, offered only after a job was killed.

### Permissions

| Permission | Why | When asked |
| --- | --- | --- |
| Internet, network state | Downloads, Wi-Fi-only rule | Granted at install |
| Notifications | Progress and results | Before the first background job. Work continues if refused |
| Foreground service types, user-initiated jobs | Background work above | Granted at install |

No storage, media library, contacts, location, account or all-files permission is requested. Files come from the share menu, the photo picker or the system file picker.

### Android 17 specifics

- Native libraries loaded by path [must be read-only](https://developer.android.com/about/versions/17/behavior-changes-17). Keep them inside the APK and load them by name.
- Screens at least 600 dp wide ignore orientation locks, so every screen needs a two-pane or centred layout.
- Home-network addresses need a new permission. Ta7weel does not request it, and refuses links to private addresses.
- Native code must support [16 KB memory pages](https://developer.android.com/guide/practices/page-sizes). From 1 February 2027, Google Play blocks updates that do not.

## Conversion engine

Every conversion follows one path: probe the input, check what this phone can do, plan the cheapest route, write to staging, verify, then publish.

### Choosing a route

1. **Copy.** If only the container or length changes, copy the streams. A long video finishes in seconds with no quality loss.
2. **Hardware.** If the picture or sound must change, use Media3 with the phone’s encoder.
3. **FFmpeg.** If Media3 cannot read the input or write the output, use FFmpeg to decode, with the phone’s own H.264 encoder for output.
4. **Refuse clearly.** If none apply, say which part is unsupported and suggest the nearest format that works.

### What phones can encode

Android [requires AAC encoding everywhere and AV1 encoding from Android 14](https://developer.android.com/media/platform/supported-formats). It lists no MP3 encoder at all. HEVC, HEIC and AVIF output depend on the phone.

- Query encoders at first run, cache the result per system update, and hide formats that would fail.
- H.264 in MP4 is the default video output and the fallback when another encoder fails midway.
- Convert HDR video to standard range by default, because many apps show HDR incorrectly. An advanced switch keeps it.

### FFmpeg build

- Build [FFmpegKitNext](https://github.com/arthenica/ffmpeg-kit-next) from a pinned commit in its own CI workflow. It publishes no ready-made packages.
- Turn off networking, devices and every unused encoder and decoder. This cuts size and attack surface.
- Include LAME for MP3, Opus, Vorbis, WebP and the Android hardware codecs. Exclude GPL parts.
- Default licence is LGPL 3.0. Ship the notices, the exact source and the build script with each release, and keep the library as a separate, replaceable file.
- Never pass user text into a command string. Build the argument list from typed options.

### Images

- Decode at the needed size, never full size into memory. For very large images, process in tiles or refuse above a tested pixel limit.
- Always apply the stored rotation. Preserve wide colour where the output supports it, otherwise convert to sRGB.
- “Target file size” searches quality in at most seven attempts, then reduces dimensions.

### Documents

- **Text to PDF** uses Android’s own text layout, which shapes Arabic and handles mixed direction. PdfBox cannot do that when writing text.
- **PDF changes** use PdfBox with a disk-backed buffer, so a large file does not fill memory.
- **DOCX, PPTX, XLSX** are zipped XML. A small read-only parser extracts text and cell values without the size and desktop dependencies of Apache POI.
- **HTML to PDF** renders in a WebView with JavaScript, network and file access all off.
- **Office to PDF** at good fidelity needs LibreOffice. One existing Android wrapper reports [about 78 MB for arm64](https://github.com/ibrahimGhailani/office2pdf-libreoffice), but it is very young. Stage 12 measures it before any commitment.

### Verification before publishing

The output must open, have the expected type, contain at least one track or page, and match the expected duration within 1% or 0.5 seconds, whichever is larger. A file that fails is deleted and reported.

## Download engine

Downloads run through one OkHttp-based engine that can stop at any byte and continue later. Only links cleared by the classifier reach it.

### Transfer rules

- Ask for the headers first. Some servers reject that, so fall back to a one-byte range request.
- Resume with a range request guarded by the file’s `ETag` or modified date. If the file changed, start again and say so.
- Save progress to the database every second or every 1 MB, whichever comes later. The staging file’s length is the truth after a crash.
- Run 2 downloads at once by default and at most 4. Never split one file across connections, which strains small servers.
- Retry timeouts and 5xx errors up to 5 times with growing, randomised delays, and for about three hours when the file was fine before or the connection is the problem ([0025](decisions/0025-steady-downloads.md)). Obey `Retry-After`. Never retry 401, 403, 404 or 410.
- Check free space before starting and while running. Keep 200 MB free.
- Identify honestly as Ta7weel. Do not imitate a browser or another app. yt-dlp is the exception, because these platforms answer nothing else ([0022](decisions/0022-link-downloads.md)). The browser of the app is Android's WebView and says so ([0026](decisions/0026-browser.md)).
- Hosts that the app contacts by itself: only `github.com` and the servers it leads to, for a newer yt-dlp, after a link to one of the five platforms was used. The user can switch it off.

### Link rules

- Accept `https`. Accept `http` only after a warning for that link.
- Re-check the address after every redirect. Refuse private, loopback and link-local addresses, and redirects that land on a restricted platform.
- Read the first bytes to decide the real type. A web page returned in place of a video is an error, not a download.
- Refuse executable types, including APK files.
- For a direct HLS or DASH link, download only unencrypted streams. Any key or DRM tag stops the job with “This stream is protected”.

### Platform list

A JSON file inside the app maps host names to a route: direct, open resolver, or hand-off. Each hand-off entry carries English and Arabic steps, a last-checked date and the official app version tested. Changes ship with app updates, so the app never needs to contact a server for rules.

### Errors the user can act on

| Error | Message | Action offered |
| --- | --- | --- |
| No connection | Waiting for a connection | Continues by itself |
| Wi-Fi only is on | Waiting for Wi-Fi | Download now anyway |
| Link expired | This link has expired | Copy a new link from the app |
| Login needed | This file needs a sign-in | How to share the file instead |
| Restricted platform | Save it in the official app, then share it here | Open the app, show steps |
| Protected stream | This stream is protected | None |
| Not enough space | Needs 420 MB, 180 MB free | Free up space, retry |
| Unsupported format | This phone cannot write AVIF | Use WebP instead |
| Damaged file | The file ends early or is damaged | Retry, keep the original |
| Stopped by the phone | Your phone stopped this task | Continue, show battery help |

## Data and file storage

The database is the single source of truth for jobs, and finished files live in normal shared folders the user can see without Ta7weel.

### Database

| Table | Main columns | Notes |
| --- | --- | --- |
| `job` | id, batch id, kind, state, priority, input reference, source link, options, attempt, error code, created, started, finished | One row per conversion or download. History is finished jobs, not a second table |
| `job_progress` | job id, bytes done, bytes total, percent, speed, updated | Separate, so frequent writes do not refresh the whole list |
| `transfer` | job id, staging path, `ETag`, modified date, resolved address | Resume data, deleted when the job ends |
| `batch` | id, title, created | Groups shared or picked items |
| `output` | id, job id, content address, name, type, size, dimensions, duration, missing flag | One job can create several files |
| `preset` | id, name, target format, options, built-in flag, last used | Options are versioned JSON |
| `encoder_capability` | codec, limits, system build | Rebuilt after a system update |

- Job states: queued, waiting, running, paused, verifying, done, failed, cancelled. Only the job system changes them, through one tested transition function.
- On start, any job still marked running with no live worker returns to queued, or paused if its input can no longer be read.
- Every schema change ships with an exported schema and a migration test. Destructive migration is never enabled.
- Text search covers file names and titles. Names are normalised so Arabic letter variants match.

### Files

| Location | Holds | Life |
| --- | --- | --- |
| App-private `files/staging/<job id>/` | Copied inputs and unfinished outputs | Deleted when the job ends, or after 7 days |
| `Pictures/Ta7weel`, `Movies/Ta7weel`, `Music/Ta7weel` | Finished media | Belongs to the user, and survives uninstall |
| `Download/Ta7weel` | Documents and other files | Same |
| A folder the user picks | All finished files, if chosen | Permission is kept across restarts and checked before each job |

1. The engine writes to staging.
2. The job verifies the result.
3. The publisher creates a pending MediaStore entry, copies the bytes, then marks it ready. Other apps never see a half-written file.
4. The database records the output, and staging is deleted.

- Names follow `original name (preset).ext`. Clean illegal characters, limit to 120 characters, keep Arabic, and add a number on conflict.
- Android 10 and later let an app edit its own files freely. After a reinstall those files count as someone else’s, so delete uses the system confirmation dialog.
- Exclude staging, history and source links from Android cloud backup. Back up only settings and presets.

## Security, privacy and legal

Ta7weel collects nothing, sends nothing to its developer, and makes a network request only for something the user asked to download. This section is planning guidance, not legal advice.

### Security

| Threat | Defence |
| --- | --- |
| A crafted media or document file attacks a parser | FFmpeg and LibreOffice run in a separate process with rare formats switched off. Track security releases, and patch before each release |
| A small archive expands to fill the phone | Limit expanded size, entry count and nesting when reading DOCX, XLSX and PPTX |
| XML that loads outside files | External entities and document type declarations are off |
| A shared name such as `../../file` | Names are display text only. Staging paths use generated ids |
| Another app sends odd input to exported screens | Only the share screen and launcher are exported. Every extra is validated |
| Ta7weel is tricked into sharing its own private files | Refuse incoming addresses that point to Ta7weel’s own files |
| A link leads into the home network | Private addresses are refused before and after redirects |
| A tampered FFmpeg binary or library | Pinned checksums, dependency verification, and builds only in CI |
| A stolen signing key | Key kept outside the repository, with an offline backup |

### Privacy

- No analytics, advertising id, crash upload or remote configuration. A crash report is saved on the phone, and the user can choose to share it.
- Location is removed from converted photos by default. The app says so on the result screen.
- Link history can be switched off or cleared after 1, 7 or 30 days. A private download leaves no history.
- Clipboard is read only when the user taps Paste.
- A CI check fails the build if a new permission or a known tracking library appears.

### Copyright and platform terms

- Describe the app as a converter and file manager. Never advertise it with platform names, logos or phrases such as “download any video”.
- The first download shows one short notice: save only what you own, have permission to save, or may use under its licence. Do not repeat it.
- Show the author and licence for Wikimedia, Internet Archive and other sources that provide them, and keep them in the job details.
- Do not remove watermarks, bypass DRM, reuse login cookies or work around a disabled download button.
- Oman’s law has [no general private-copy exception](https://www.wipo.int/wipolex/en/text/589897) in the English text. Have a lawyer in Oman review the download features and wording before a public release.

### Release rules

| Route | Requirement | Fit |
| --- | --- | --- |
| Install by cable (ADB) | [Stays open](https://developer.android.com/blog/posts/android-developer-verification-rolling-out-to-all-developers-on-play-console-and-android-developer-console) for unregistered apps | Development |
| Limited distribution account | [Free, no ID, up to 50 authorised devices](https://developer.android.com/developer-verification/guides/limited-distribution), for non-commercial use | Friends and early testers |
| Signed APK for anyone | Developer verification, which began in four countries on 30 September 2026 and goes [worldwide in 2027](https://developer.android.com/developer-verification) | Public release outside Play |
| Google Play | Target [API 36 or higher](https://developer.android.com/google/play/requirements/target-sdk), foreground service declarations, data safety form, and [12 testers for 14 days](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en) on a new personal account | Widest reach |

## UI and UX direction

The whole common task should fit in two taps: share to Ta7weel, then confirm the suggested format. Everything else is a refinement of that sheet.

*Diagram: One sheet starts the work, one screen shows it, one screen keeps the results (main screens · wireframe)*

calling app stays behind · 3 photos, 14.2 MB · HEIC from Gallery · Convert to · JPEG · PDF · WebP · High quality · Change · Location will be removed · Convert 3 photos\
Activity · Lecture 4.mkv to MP4 · 62%, about 1 min left · Cancel · episode-12.mp3 · Waiting for Wi-Fi · Use mobile data · 3 photos to JPEG · Done, 71% smaller · Share\
Library · All · Photos · Videos · Today · This week · Contract merged.pdf · Voice note.mp3\
Convert · Activity · Library\
Convert · Activity · Library\
Share sheet\
Activity\
Library

### Structure

- Three destinations: **Convert** (home), **Activity** and **Library**. Settings sits in the top bar.
- Convert opens with one large “Choose files” area, a paste-link field and recent presets. It shows no feature grid.
- The share sheet and the in-app converter are the same component, so users learn one thing.
- Tablets and foldables show the list and the detail side by side.

### Visual identity

- **Idea.** تحويل means change from one form to another. The signature element is a paired “from and to” capsule showing the source and target format, used in the icon, the sheet, job rows and notifications.
- **Direction.** The capsule’s arrow follows reading direction, so it points left in Arabic.
- **Colour.** Copper turns green as it changes, so copper marks the source format and verdigris green marks the target, on cool neutral greys. Running progress moves from one to the other. Errors keep their own red. Android’s wallpaper-based colour is an option, off by default.
- **Type.** IBM Plex Sans and IBM Plex Sans Arabic, which are drawn as one family and are open source. File sizes and times use fixed-width digits so progress does not jitter.
- **Motion.** One meaningful movement: the source label slides into the target label when a job finishes. It respects the system’s reduced-motion setting.

### Behaviour

- Show the expected size and whether quality will drop before the user confirms.
- Never block the screen. The sheet closes at once and the job continues in Activity.
- Progress shows a percentage only when it is real. Otherwise it shows what the step is doing.
- Errors use plain words and offer one action, as in the table under Download engine.
- Ask for notification permission when the first job starts, with one sentence of reason.

### Language and accessibility

- English and Arabic from the first screen, with full right-to-left layout and correct plurals. Users can switch language inside the app.
- Touch targets of at least 48 dp, text contrast of at least 4.5 to 1, and layouts that work at 200% font size.
- TalkBack announces progress at 25% steps, not on every change. Every icon button has a label.
- Every screen has defined empty, loading, error and offline states, each covered by a screenshot test.

## Testing, performance and reliability

Most logic is tested without a phone, so Claude Code can check its own work. Codecs, background limits and share menus need real devices, and each stage says which checks those are.

### Test layers

| Layer | Covers | Tool | Runs on |
| --- | --- | --- | --- |
| Unit | Planner, state machine, link rules, names, parsers | JUnit 4, Turbine | Every push |
| Android on the desktop | Database, migrations, view models, intents | Robolectric | Every push |
| Screenshots | Every screen in English and Arabic, light and dark, 200% text | Roborazzi | Every push |
| Network | Resume, redirects, expiry, slow and broken servers | MockWebServer | Every push |
| Emulator | MediaStore, WorkManager, share intents, real conversions | AndroidX Test, UI Automator | Pull requests, API 29, 34 and 37 |
| Real phone | Hardware encoders, battery managers, official app sharing | Written checklist | End of each stage marked “phone check” |
| Performance | Start-up, scrolling, memory | Macrobenchmark | Stage 13, then each release |

A GitHub-hosted Linux runner can [accelerate Android emulators](https://github.blog/changelog/2024-04-02-github-actions-hardware-accelerated-android-virtualization-now-available/). The current Claude Code cloud environment cannot, so emulator tests run in CI.

### Sample files

A script generates about 60 small test files with FFmpeg and Android tools, so there is no copyright question. They include rotated and wide-colour photos, HDR video, variable frame rate, missing audio, Arabic names, zero-byte files, cut-off files, wrong extensions and archive bombs. Conversions are judged on type, size, duration and visual similarity, not on exact bytes, because encoders differ between phones.

### Failure drills

Each of these must end in a correct state with no lost or half-written file:

- Kill the app at 10%, 50% and 99% of a job.
- Switch from Wi-Fi to mobile data, then turn on flight mode.
- Fill the storage during a job.
- Restart the phone with jobs in the queue.
- Remove access to the chosen folder, or delete the input, during a job.
- Reach the six-hour background limit, simulated with system test commands.

### Targets

These are starting targets for a mid-range phone. Stage 13 measures them and records any change.

| Measure | Target |
| --- | --- |
| Cold start to usable screen | Under 800 ms |
| Share menu to visible sheet | Under 500 ms |
| APK size for one processor type, without LibreOffice | Under 40 MB |
| 48-megapixel photo to JPEG | Under 3 seconds, no memory failure |
| One-minute 1080p video to 720p | Faster than real time |
| Change of container only, 1 GB video | Under 20 seconds |
| Library scrolling with 5,000 items | Under 1% slow frames |
| Download restart after a crash | Repeats at most 1 MB |
| Automated test coverage of core modules | At least 80% of lines |

### Limits on parallel work

- One video conversion at a time, because phones have few hardware encoders. Up to two images or audio files run together.
- Pause conversions when the phone reports severe heat, and tell the user.
- Keep one bitmap per worker, and lower the number of workers on phones with little memory.

## Roadmap

Fifteen stages in five phases take the app from an empty repository to version 1.0. The app is first useful after Stage 5, when shared photos can be converted.

*Diagram: Convert and Download can run in parallel once the foundation passes its gate (roadmap · 5 phases, 5 gates)*

Foundation · 0 Project setup · 1 Design system · 2 Storage core · 3 Job system · 4 Share intake\
Gate A: a job survives every failure drill\
Convert · 5 Images · 6 Video and audio · 7 FFmpeg formats · 8 PDF and text\
Download · 9 Direct links · 10 Open platforms, hand-off\
Gate B: converts offline on two real phones\
Gate C: every download resumes\
Complete · 11 Library, history and batch · 12 Office documents\
Gate D: every 1.0 feature works in English and Arabic, then features freeze\
Ship · 13 Hardening · 14 Release\
Gate E: you approve the release

Each stage has its own brief with what to build, deliverables, tests and tickable acceptance criteria in Stage briefs.

| Stage | Result you can see | Depends on | Size |
| --- | --- | --- | --- |
| 0 Project setup | An empty app built and checked by CI | None | Medium |
| 1 Design system | All screens with sample data, in English and Arabic | 0 | Medium |
| 2 Storage core | Files save safely to shared folders | 0 | Medium |
| 3 Job system | Fake jobs run, pause, resume and survive a crash | 1, 2 | Large |
| 4 Share intake | Ta7weel appears in the share menu | 3 | Medium |
| 5 Images | Shared photos convert | 1, 3, 4 | Medium |
| 6 Video and audio | Common videos convert with phone hardware | 5 | Large |
| 7 FFmpeg formats | MP3, GIF and older formats | 6 | Large |
| 8 PDF and text | PDF tools and text to PDF | 5 | Medium |
| 9 Direct links | File links download and resume | 4 | Large |
| 10 Open platforms, hand-off | Open posts download, restricted links are guided | 9 | Medium |
| 11 Library and batch | Find and reuse every result | 5, 9 | Medium |
| 12 Office documents | Text and CSV from Office files, LibreOffice decision | 8 | Medium to large |
| 13 Hardening | Targets measured and met | 1 to 12 | Large |
| 14 Release | Signed version 1.0 | 13 | Medium |

### Working with Claude Code

1. **Prepare the environment once.** Allow `dl.google.com` in the cloud environment’s network settings, because Google’s Android libraries and SDK download from there. It is blocked today. Install the Android SDK in the setup script.
2. **Run one stage at a time,** in a fresh session, on its own branch. Split a large stage into several pull requests, each with passing tests.
3. **Write the tests from “Done when” first,** then the code.
4. **Do the phone checks yourself,** using the APK from CI. Claude Code cannot confirm them.
5. **Move on only when** every box is ticked, CI is green, the pull request is merged and the decision log is up to date.

Prompt to start any stage:

```text
Read CLAUDE.md, docs/blueprint.md and docs/decisions/. Implement Stage N only.

1. Confirm the stages it depends on are merged and ciCheck passes. If not, stop and tell me.
2. Post a short plan: modules touched, pull requests, tests, and open questions.
3. Write tests for each "Done when" item first, then implement.
4. Do not add a permission, dependency, network host or module the blueprint does not list.
   If you need one, stop and explain why.
5. Finish by running ciCheck and listing each "Done when" item with its evidence.
   Mark phone checks as "waiting for you". Never claim one passed.
```

Rules for `CLAUDE.md`: engines never touch shared storage, only the job system changes job state, every text appears in both languages, no code contacts a restricted platform other than those of decisions 0022 and 0023, and no test is weakened to make a build pass.

If a stage fails its acceptance criteria twice for the same reason, stop. Record what was learned, change the design in the blueprint, then try again. The place to look first is the stage’s brief in Stage briefs.

## Risks and mitigations

The two risks most likely to hurt the project are social downloads that stop working and phones stopping background work. Likelihood and impact are my judgement.

| Risk | Likelihood | Impact | Mitigation | Stage |
| --- | --- | --- | --- | --- |
| One of the five platforms changes, and its links stop working | High | High | yt-dlp renews itself, the sheet says what is wrong, and the hand-off stays ([0022](decisions/0022-link-downloads.md)) | After 14 |
| A platform or an owner of rights objects to the downloads | Medium | High | Public posts only, no accounts, nothing protected, never advertised by name. Each platform can be switched off in one place | After 14 |
| Phone makers stop long jobs | High | High | Save state often, resume cleanly, test on Samsung or Xiaomi early | 3 |
| Encoders behave differently between phones | High | Medium | Check at run time, fall back to H.264, verify every output | 5, 6 |
| Official apps change their share or save buttons | High | Low | Dated hand-off steps, rechecked at each release | 10 |
| FFmpeg build is hard to maintain | Medium | High | Trial first, pinned commit, automated build. Media3 still works without it | 7 |
| A media file exploits a native library | Low | High | Separate process, few formats, prompt updates | 7, 13 |
| Google Play rejects the app | Medium | Medium | Policy-safe code, honest listing, accurate declarations, APK as second route | 14 |
| Worldwide developer verification in 2027 blocks APK installs | High | Medium | Register before public release | 14 |
| LibreOffice is too large or inaccurate | High | Low | Optional from the start, with text extraction as the base | 12 |
| Open platform interfaces change | Medium | Low | Daily automated check, separate resolvers | 10 |
| Scope grows before 1.0 | High | Medium | Feature freeze at Gate D, new ideas go to the list below | All |
| Large AI-written changes hide defects | Medium | High | Small pull requests, tests first, module rules in CI, phone checks by a person | All |

## Future expansion

The best first addition after 1.0 is the own-data importer, because it gives creators their social media content by a permitted route.

| Idea | Value | What it needs |
| --- | --- | --- |
| Import account archives from Google Takeout, Instagram, Facebook, TikTok and Snapchat | Own content from restricted platforms, offline | One parser per archive, and sample archives |
| Read text in scans and images | Searchable PDFs, Arabic included if quality allows | On-device recognition trial, larger download |
| Subtitles: extract, convert, add to video | Useful for lectures and learners | Mostly in FFmpeg already |
| On-device transcription of voice notes | Text from audio with no upload | Model download of its own, speed trial |
| Watched folder that converts new files | No taps for repeated work | Background limits make this best effort |
| Home screen widget and quick settings tile | Faster start | Small |
| WhatsApp status folder | Often requested | Privacy decision, and a test on current phones |
| User-supplied API keys, for example X | Official access at the user’s own cost | Terms review, key storage in Android Keystore |
| Optional self-hosted conversion server | Heavy Office and video work | Breaks the no-server promise unless the user runs it |
| Desktop version | Shared engines on a computer | Kotlin Multiplatform for the core modules |

## Sources and limits

- Policy, platform and library facts link to the page they came from, and were checked on 22 December 2026.
- **From third parties:** the WorkManager version comes from a public project’s update, and X pricing from a vendor blog. Stage 0 and any future X work must confirm them.
- **Not tested:** nothing was run on a phone. Official app behaviour, encoder support and size targets are to be proven in the stages named.
- **Terms vary by country.** The TikTok wording is from its US terms, and Oman’s law was read in English translation.

# Stage briefs

Each brief is complete enough to hand to Claude Code on its own. A stage is finished only when every box under “Done when” is ticked and CI is green. Size compares stages with each other: small, medium or large.

Two commands are created in Stage 0 and used everywhere. `./gradlew ciCheck` runs formatting, lint, module rules, unit tests, screenshot tests and the permission check. `./gradlew connectedCheck` runs emulator tests, in CI.

## Stage 0: Project setup

An empty app that builds, tests and installs from CI, with the rules later stages rely on.

**Depends on:** nothing. **Size:** medium.

**Build**

- Gradle project with a version catalogue, a `build-logic` module of shared conventions, and the module skeleton from the module map.
- Minimum API 29, target and compile API 37, R8 on for release builds, dependency checksums on.
- GitHub Actions: `ciCheck` on every push, emulator tests on pull requests, and a debug APK attached to each run.
- A rule check that fails if a module depends on something the module map does not allow.
- A permission check that compares the merged manifest with an approved list.
- `CLAUDE.md`, the decision log in `docs/decisions/`, and this blueprint saved as `docs/blueprint.md`.

**Deliver:** repository skeleton, CI, project guide, installable empty app.

**Done when**

- [ ] A fresh clone builds with one command, and `ciCheck` passes.
- [ ] CI produces an APK that opens on API 29 and API 37 emulators.
- [ ] A deliberate bad dependency and a deliberate extra permission each fail CI, shown in the pull request.
- [ ] Every library version in the blueprint is confirmed or its change is recorded in the decision log.

**Not in this stage:** any screen beyond a blank one.

## Stage 1: Design system and app shell

The look, the navigation and both languages, using sample data.

**Depends on:** Stage 0. **Size:** medium.

**Build**

- Colour, type, spacing and shape tokens for light and dark, with IBM Plex Sans in Latin and Arabic.
- Components: format capsule, job row, file tile, option chip, bottom sheet, empty state, error state.
- Navigation between Convert, Activity, Library and Settings, with two-pane layouts on wide screens.
- English and Arabic strings, a language switch inside the app, and the adaptive icon.
- A component gallery in debug builds.

**Deliver:** `:core:designsystem`, app shell, screenshot baselines.

**Done when**

- [ ] Every component has screenshots in both languages, both themes and at 200% text.
- [ ] Arabic mirrors correctly, including the capsule arrow.
- [ ] All text and controls meet the contrast and touch-size rules, checked by an automated accessibility test.
- [ ] You approve the look from the screenshots. This is the cheapest point to change it.

**Not in this stage:** real files or jobs.

## Stage 2: Storage core

Safe handling of files and data, proven before any engine uses it.

**Depends on:** Stage 0. It can run beside Stage 1. **Size:** medium.

**Build**

- The Room database from the blueprint, exported schemas and migration tests.
- Settings in DataStore, with defaults.
- Staging area: create, size limit, clean-up by age.
- Publisher for MediaStore and for a folder the user picks, with pending state, safe names and conflict numbering.
- Input reader that takes a content address and returns name, size, type by content, and a stream.
- Backup rules that exclude history and staging.

**Deliver:** `:core:model`, `:core:database`, `:core:settings`, `:core:files`.

**Done when**

- [ ] A file published on API 29, 34 and 37 appears in the right folder with the right type.
- [ ] Killing the process during publishing leaves no visible partial file.
- [ ] Names with Arabic text, emoji, `../`, 300 characters and duplicates are all handled, in tests.
- [ ] Losing access to the chosen folder gives a clear error and falls back to the default folder.

**Not in this stage:** screens.

## Stage 3: Job system

A queue that survives anything Android does to it, tested with a fake job that only counts.

**Depends on:** Stage 2, and Stage 1 for the Activity screen. **Size:** large. This is the riskiest foundation.

**Build**

- The state machine, written as one pure function with a full table of allowed changes.
- Runners: user-initiated transfer jobs on Android 14 and later, WorkManager elsewhere, chosen behind one interface.
- Limits on parallel work by job type, priorities, retry with delay, and recovery at start-up.
- Notifications: one progress notice per queue with cancel, one result notice per batch.
- Handling of the six-hour limit, heat warnings, and the background help screen.
- The Activity screen connected to real data.

**Deliver:** `:core:jobs`, `:feature:activity`, a debug screen that starts fake jobs of any length.

**Done when**

- [ ] Tests cover every allowed and every forbidden state change.
- [ ] All six failure drills in the blueprint pass with fake jobs.
- [ ] Cancel stops work within two seconds and leaves staging empty.
- [ ] Refusing the notification permission does not stop jobs.
- [ ] **Phone check:** a 30-minute fake job finishes with the screen off on a Samsung or Xiaomi phone, or the help screen explains the stop.

**Not in this stage:** real conversion or download.

## Stage 4: Share intake

Ta7weel appears in the share menu and correctly understands what it receives.

**Depends on:** Stage 3. **Size:** medium.

**Build**

- The translucent share screen for one or many items, and for text that contains a link.
- The photo picker, the file picker and the paste field.
- The offline classifier: type by content, or link route from the platform list. Start the list with the platforms in the blueprint.
- The convert sheet with sample formats that starts a fake job.
- Protection against hostile input, as in the security table.

**Deliver:** `:feature:intake`, `:source:api`, the first platform list.

**Done when**

- [ ] A test app shares one image, 50 images, a PDF, a link inside a sentence, and a broken address. Each gives the right sheet or message.
- [ ] A restricted link makes zero network requests, proven by a test that fails on any connection.
- [ ] The sheet appears in under 500 ms on the CI emulator with a warm app.
- [ ] Ta7weel does not appear for file types it cannot use.
- [ ] **Phone check:** shares from WhatsApp, Telegram, Gallery and Files all arrive.

**Not in this stage:** opening any network link.

## Stage 5: Image conversion

The first complete feature: share photos, get converted photos back. It proves every layer together.

**Depends on:** Stages 1, 3 and 4. **Size:** medium.

**Build**

- The engine contracts, the capability check and the conversion planner.
- JPEG, PNG, WebP, HEIC and AVIF output, with resize, quality, target size and rotation.
- Metadata rules: remove location by default, keep date and camera when asked.
- Batch conversion with a result for each file, and saved presets.
- The sample-file generator and the visual similarity check.
- Result actions: open, share, convert again.

**Deliver:** `:engine:api`, `:engine:image`, `:feature:convert`, `:testing` with image samples.

**Done when**

- [ ] Every supported input and output pair passes on the sample files.
- [ ] A test proves location is gone by default and kept when switched on.
- [ ] A 48-megapixel photo converts without a memory failure on an emulator with 2 GB of memory.
- [ ] A batch of 50 files with one damaged file gives 49 results and one clear error.
- [ ] Formats the phone cannot write are not offered.
- [ ] **Phone check:** share three HEIC photos and send the JPEGs back to WhatsApp, in flight mode apart from sending.

**Not in this stage:** GIF, SVG, TIFF or PDF.

## Stage 6: Video and audio with Media3

Common video and audio conversion using the phone’s own hardware.

**Depends on:** Stage 5. **Size:** large.

**Build**

- Probe for tracks, codecs, duration, HDR and rotation.
- Copy streams for container changes and for trims that start on a keyframe. Re-encode only when needed.
- Resolution, quality, trim, mute, extract audio to M4A or WAV, and a size estimate.
- Fallback to H.264 when a chosen encoder fails, with a note in the result.
- Presets: messaging size, 1080p, 720p, audio only.
- A preview player and trim control that also work in Arabic layout.

**Deliver:** `:engine:media`, video and audio options in the convert sheet, media samples.

**Done when**

- [ ] Copying an MKV with H.264 to MP4 does no encoding, proven in a test.
- [ ] Output duration is within 1% or 0.5 seconds of the input or trim, whichever is larger.
- [ ] Rotated, silent, variable frame rate and HDR samples all play correctly.
- [ ] Killing the app mid-conversion returns the job to the queue and leaves no broken file.
- [ ] Android’s MP3 gap is explained in the sheet until Stage 7 adds it.
- [ ] **Phone check:** convert a 10-minute 1080p video with the screen off, on two phones of different makes.

**Not in this stage:** FFmpeg formats.

## Stage 7: FFmpeg formats

MP3, GIF and older containers, from a library the project builds itself.

**Depends on:** Stage 6. **Size:** large. Start with a trial and stop if it fails.

**Build**

1. **Trial.** Build FFmpegKitNext as LGPL for arm64 and x86\_64 in its own CI workflow. Record size, licence output and 16 KB page alignment.
2. **Engine.** A separate process, typed options, progress, two-second cancellation and a crash report to the job system.
3. **Formats.** MP3, Opus, Vorbis, FLAC, video to GIF or animated WebP, GIF to MP4, and older video to MP4.
4. **Still images.** SVG and TIFF input.
5. **Licences.** An in-app notices screen, plus the source offer and build script attached to each release.

**Deliver:** pinned FFmpeg package with checksum, `:engine:ffmpeg`, notices screen.

**Done when**

- [ ] The trial adds at most 20 MB to the APK for one processor type. If it does not, reduce the codec list before going on.
- [ ] The licence text built into the binary says LGPL, checked in CI.
- [ ] All native libraries pass the 16 KB alignment check.
- [ ] Crashing the FFmpeg process on purpose fails one job, and the app stays open.
- [ ] A WhatsApp voice note becomes an MP3 with the right length and tags.
- [ ] Names containing quotes, spaces, Arabic and leading dashes work.

**Not in this stage:** downloading streams.

## Stage 8: PDF and text documents

The everyday PDF jobs, offline.

**Depends on:** Stage 5. It can run beside Stages 6 and 7. **Size:** medium.

**Build**

- Images to PDF with page size, order and margins. PDF to images with a chosen resolution.
- Merge, split, reorder, rotate, and extract text.
- TXT, Markdown, CSV and HTML to PDF with a bundled Arabic font.
- Password prompts, held in memory only.
- Page thumbnails that load as the user scrolls.

**Deliver:** `:engine:document`, PDF tools, document samples.

**Done when**

- [ ] A mixed Arabic and English text file gives a PDF with joined letters and correct order, compared with an approved image.
- [ ] Merging three PDFs of 100 pages each stays under 256 MB of memory.
- [ ] HTML that tries to load a script, a remote image and a local file loads none of them, in a test.
- [ ] A damaged or locked PDF gives a specific message.
- [ ] A scanned PDF is reported as having no text, instead of an empty file.

**Not in this stage:** Office files or reading scanned text.

## Stage 9: Direct downloads

Reliable downloads for links that point at a file.

**Depends on:** Stage 4. It can run beside Stages 5 to 8. **Size:** large.

**Build**

- The transfer engine, with every rule in the blueprint’s Download engine section.
- Pause, resume, cancel, retry, Wi-Fi only, and use mobile data for one item.
- The first-download notice about permission to save.
- Unencrypted HLS and DASH for direct stream links, using Media3’s downloader.
- Private downloads, link history settings and clean-up.

**Deliver:** `:engine:download`, `:source:direct`, `:core:network`, the MockWebServer test suite.

**Done when**

- [ ] Resume works after a crash, a network change and a restart, and the final file’s checksum matches.
- [ ] A file that changes on the server during a pause restarts cleanly.
- [ ] Tests cover expired links, sign-in pages, endless redirects, wrong types, no length, and slow servers.
- [ ] Redirects to private addresses and restricted platforms are refused.
- [ ] An encrypted stream is refused before any media is fetched.
- [ ] **Phone check:** a 2 GB download finishes across a Wi-Fi to mobile switch with the screen off.

**Not in this stage:** any platform-specific code.

## Stage 10: Open platforms and guided hand-off

Post links from open platforms download, and restricted links lead to a useful next step.

**Depends on:** Stage 9. **Size:** medium.

**Build**

- One resolver each for Mastodon, PeerTube, Bluesky, Wikimedia Commons, the Internet Archive and podcast feeds, using only documented interfaces.
- A media picker for posts with several items, showing author and licence.
- Respect for each platform’s signals: download disabled, private, deleted, rate limited.
- Hand-off sheets in English and Arabic for YouTube, TikTok, Instagram, Facebook, Snapchat, X, Reddit, Telegram links and WhatsApp.
- A scheduled CI job that tests each resolver against a stable public item and opens an issue if it breaks.

**Deliver:** `:source:open`, the completed platform list, a dated table of how each official app shares media.

**Done when**

- [ ] Each resolver passes tests with recorded responses, including deleted and private posts.
- [ ] A PeerTube video with downloads turned off is not downloaded.
- [ ] Network tests prove hand-off links make zero requests.
- [ ] Each resolver can be switched off in one place without breaking the build.
- [ ] **Phone check:** follow every hand-off guide in the current official app, and correct the text where it differs.

**Not in this stage:** any resolver for a restricted platform. Four of them got one later, see [0022](decisions/0022-link-downloads.md).

## Stage 11: Library, history and batch

Finding, reusing and managing everything the app made.

**Depends on:** Stages 5 and 9. **Size:** medium.

**Build**

- The library by type and date, with search, sort, multi-select and a detail view.
- Open, share, rename, move, delete and convert again, including the system delete dialog after a reinstall. Android 10 has no group dialog, so ask for each file there.
- Missing-file detection and storage used by the app.
- History filters, clear by age, and retry all failed.
- “Download then convert” as one linked job.
- Settings completed.

**Deliver:** `:feature:library`, finished `:feature:settings`, linked jobs.

**Done when**

- [ ] With 5,000 items, the library opens and scrolls within the blueprint’s targets.
- [ ] Files deleted in another app show as missing and can be removed from the list.
- [ ] Searching with one Arabic letter variant finds the others.
- [ ] Cancelling a linked job stops whichever half is running and removes both sets of temporary files.
- [ ] Clearing history never deletes the user’s files, and the dialog says so.

**Not in this stage:** cloud sync or folders inside the app.

## Stage 12: Office documents

Useful text and table extraction for certain, and a tested decision on full Office to PDF.

**Depends on:** Stage 8. **Size:** medium for part A, large for part B.

**Build**

- **Part A.** Read-only parsers for DOCX, PPTX and ODT to text or HTML, and XLSX and ODS to CSV, with archive and XML limits.
- **Part B trial.** Convert 20 real documents, 5 of them Arabic, with LibreOffice on a phone. Measure size, time, memory and visual match.
- **Part B build, only if you approve.** A separate process, delivered as an on-demand module on Google Play and as a larger APK elsewhere.

**Deliver:** part A in the app, and a one-page trial report with a recommendation.

**Done when**

- [ ] Text and tables from the samples match expected files, including Arabic, merged cells and dates.
- [ ] A ZIP bomb and an XML external entity sample are both refused.
- [ ] Results are labelled “text only” before the user starts.
- [ ] You have chosen yes or no on LibreOffice, and the choice is in the decision log.
- [ ] If yes: at least 18 of 20 documents are visually acceptable, and each converts in under 30 seconds.

**Not in this stage:** editing Office files.

## Stage 13: Hardening

No new features. Measure, fix and prove quality.

**Depends on:** Stages 1 to 12. **Size:** large.

**Build**

- Benchmarks for every target in the blueprint, with a baseline profile.
- Every failure drill repeated with real jobs on API 29, 33, 34, 35 and 37.
- A security review against the threat table, plus random-input tests on parsers and the classifier.
- A full TalkBack pass in both languages.
- Dependency updates, licence audit, unused code and string removal.
- A one-hour stress run with mixed jobs, checked for memory leaks.

**Deliver:** benchmark report, device test record, security findings with fixes.

**Done when**

- [ ] Every target is met, or a changed target is explained in the decision log.
- [ ] No open defect can lose data, crash the app or expose private files.
- [ ] Two million random inputs cause no crash in the classifier or Office parsers.
- [ ] A network capture during offline use shows zero traffic.
- [ ] **Phone check:** the full checklist passes on three phones of different makes.

**Not in this stage:** new formats or platforms.

## Stage 14: Release

A signed, documented app that people can install and update.

**Depends on:** Stage 13. **Size:** medium.

**Build**

- Signing key creation with you, stored outside the repository, and a protected release workflow.
- A release build that produces the Play bundle, APKs with checksums, notices and FFmpeg source.
- Privacy policy, permission explanations, store text and screenshots in both languages.
- Developer verification or a limited distribution account, which needs your identity and choices.
- Closed testing, a way to report problems, and a written update and rollback procedure.

**Deliver:** version 1.0, release guide, store listing.

**Done when**

- [ ] A new install and an update from the previous build both keep settings, history and files.
- [ ] The release APK passes the emulator suite, not only the debug build.
- [ ] The store text and app contain no platform logo or claim that it downloads from restricted sites.
- [ ] The legal review of download features is complete, or you have accepted the risk in writing.
- [ ] You approve the release. Claude Code never publishes on its own.

**Not in this stage:** anything that was not tested in Stage 13.
