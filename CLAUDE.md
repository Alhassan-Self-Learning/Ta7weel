# Ta7weel

Android converter and permitted-source downloader. Kotlin, Compose, min API 29, target API 37.

Read `docs/blueprint.md` (the plan) and `docs/decisions/` (what changed since) before any work. Implement one stage at a time, and only the stage asked for.

## Commands

- `./gradlew ciCheck`: formatting, lint, module map, permissions, unit tests, screenshot tests.
- `./gradlew connectedCheck`: emulator tests. The cloud container has no emulator, so CI runs these on pull requests.
- `./gradlew spotlessApply`: fix formatting.
- `./gradlew recordRoborazziDebug`: update screenshots. Look at every changed image before committing it.
- After changing a dependency, refresh the checksums from an empty Gradle cache, because Gradle leaves out files it already has. Then review the diff:
  `mkdir -p /tmp/gh && cp -r ~/.gradle/init.d /tmp/gh/ 2>/dev/null; GRADLE_USER_HOME=/tmp/gh ./gradlew --no-build-cache --write-verification-metadata sha256 ciCheck :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest :core:files:assembleDebugAndroidTest :engine:image:assembleDebugAndroidTest :engine:media:assembleDebugAndroidTest :engine:document:assembleDebugAndroidTest :engine:office:assembleDebugAndroidTest :engine:ffmpeg:assembleDebugAndroidTest :source:social:assembleDebugAndroidTest`

## Rules

- Engines never touch shared storage or notifications. They write to the staging file they are given.
- Only the job system changes job state.
- Every text appears in both `values` and `values-ar`. Numbers go in as text from `ValueFormatter`, never as `%d`.
- Public posts on YouTube, TikTok, Instagram and X, and songs on SoundCloud, go through `:source:social` and nothing else (decisions 0022 and 0023): no accounts, no cookies of the user, nothing private or protected.
- No code contacts the other restricted platforms: Facebook, Snapchat, Reddit, Threads, Telegram, WhatsApp. Those links get the guided hand-off with no network request, also in the browser.
- Never weaken, skip or delete a test to make a build pass.
- Do not add a permission, dependency, network host or module the blueprint does not list. Stop and explain why it is needed.
- No analytics, ads, crash upload or remote configuration.

## Where things are

- `build-logic/`: shared build setup. `ModuleRules.kt` is the module map as code. A new module goes there, in the blueprint and in `settings.gradle.kts`.
- `app/approved-permissions.txt`: must match the merged manifest exactly.
- `gradle/libs.versions.toml`: the only place versions are declared. Updating Robolectric also means updating `robolectricSdk37`.
- `src/test/screenshots/`: approved screenshots, one folder per module.
- `core/designsystem/src/debug/`: the component gallery. A new component goes in its `specimens` list, which also gives it screenshots and an accessibility check.
- `core/database/schemas/`: one file per database version, written by the build. Changing a table means a new version, a migration and its schema file.
- `core/files/src/androidTest/`: emulator tests for saving files. Robolectric has no media provider, so changes to `Publisher` are only proven there.
- `core/jobs/`: `JobTransitions.kt` is the table of allowed state changes. `background/AndroidHosts.kt` picks what runs a queue. An engine plugs in as a `JobWork`.
- `.github/scripts/job_drills.py`: the failure drills with the real app. CI runs them on each emulator after the emulator tests.
- `source/api/src/main/assets/platforms.json`: which sites get the hand-off and with which steps, which are open platforms. `LinkClassifier` reads it, offline. Writing `off` as the route of an open platform switches it off.
- `source/open/`: one resolver for each open platform. `OpenPlatforms.kt` lists them, and `OpenWeb.kt` asks the documented interfaces. Its tests read answers written after the documentation and one real one of each platform, see `src/test/resources/answers/README.md`.
- `source/social/`: yt-dlp for the five platforms. `fetch.py` runs in a process of its own, takes one order and answers in lines of JSON, `FetchProgram.kt` starts it, `YtDlp.kt` keeps yt-dlp up to date, `SocialPlatform.kt` knows which addresses are posts. Test the script with `python3 source/social/src/test/python/test_fetch.py`. Python itself only runs on emulators and phones, see `PythonOnDeviceTest`.
- `python/`: builds the Python and QuickJS for it, on GitHub, when a file there changes. It works like `ffmpeg/`: a new `PACKAGE_VERSION` publishes it, then change `libs.versions.toml`, the licences and the checksum. yt-dlp is packed by `YtDlp.kt` in `build-logic/`, its version is `ytdlp` in `libs.versions.toml`.
- `core/network/.../WebTunnel.kt`: the only way out for that process, with the same checks as `WebClient`.
- `engine/download/.../PartsJoiner.kt`: puts picture and sound into one file without encoding.
- `docs/handoff-apps.md`: how each official app shares media, and when that was checked. Change it together with the steps.
- `.github/workflows/platforms.yml`: weekly check of the resolvers against the real platforms (`LivePlatformsTest`). It keeps one issue.
- `app/.../ShareActivity.kt`: the sheet over other apps. A type it accepts goes in the manifest twice (share, open) and in `usableTypes` in `:feature:intake`. `ShareMenuTest` checks them.
- `engine/api/`: what an engine promises (`Converter`), and `ConversionPlanner`, which knows what this phone can do.
- `engine/image/`: `TiledWriter.kt` writes HEIC and AVIF itself, `PictureMemory.kt` shares out memory. Neither format can be written outside an emulator or phone, so changes are only proven in `PictureFormatsTest`.
- `engine/media/`: `MediaPlan.kt` decides what is copied and what is encoded again, `MediaConverter.kt` tries one way after the other, `Exporter.kt` drives Media3. Robolectric has no codecs, so only copies are proven in `CopyTest`, and the rest in `MediaFormatsTest` on emulators.
- `ffmpeg/`: builds the FFmpeg library from source, on GitHub, when a file there changes. A new `PACKAGE_VERSION` publishes it as a release, and the app takes it from there: change `libs.versions.toml`, the two texts in `licenses/` and the checksum with it.
- `engine/ffmpeg/`: `Recipes.kt` writes every command, `EngineProcess.kt` talks to the process `:engine`, where FFmpeg runs. Unit tests see only the commands, so a missing part of the library shows in `FfmpegFormatsTest` on emulators.
- `feature/settings/src/main/assets/licenses/`: what the licences screen shows. `:app:checkReleaseLicences` fails when a library of the app is not in `libraries.txt`.
- `engine/document/`: `PdfFiles` opens and saves with PdfBox, `PagePictures` draws with Android, `text/` lays out text, `HtmlPages` is the closed WebView. Android's PDF classes do not exist in Robolectric, so changes there are only proven in its emulator tests.
- `engine/document/src/test/pages/`: approved pages. New ones of each run are in `engine/document/build/pages/`. Look at the Arabic before you replace one.
- `app/.../ConversionWork.kt` and `EngineModule.kt`: connect the engines to the jobs. A new engine goes there.
- `feature/convert/.../PresetStore.kt`: built-in presets, own ones, and the last choice for each kind of file.
- `engine/office/`: own readers for Word, PowerPoint, Excel and OpenDocument. `OfficeArchive` and `XmlPart` hold the limits against hostile files. Approved results are in `src/test/expected/`, new ones of each run in `build/results/`.
- `libreoffice/`: builds LibreOffice from its official source, in `libreoffice.yml` on GitHub, only when these files change. A run takes hours, so change them rarely. Its README says how a build gets into the app.
- `engine/office/.../pages/`: Office to PDF. `OfficeProcess` asks `OfficePageService`, which runs LibreOffice in the process `:office`, one document each. For the emulators build with `-PlibreOfficeProcessor=x86_64`. It never runs in Robolectric, so changes are only proven in `OfficePagesOnDeviceTest`.
- `testing/samples/`: `make_samples.py` makes every sample picture, `make_media_samples.py` every video and sound (ffmpeg), `make_documents.py` every document and `make_office.py` every Office file. They need Python packages, which the build does not.
- `app/src/androidTest/java/org/example/sharing/`: the second app of the emulator tests. Java, because its process has no Kotlin.
- `core/network/`: the only way to the internet. `WebClient` checks every address, redirect and resolved name. Nothing else builds an HTTP client. The pages of the browser are the one exception, see below.
- `engine/download/`: `FileTransfer` for files, `StreamDownload` for HLS and DASH. `app/.../DownloadWork.kt` connects it to the jobs.
- `app/src/tools/.../TestServer.kt`: the one server name that may have a private address. Only in the debug build and the rehearsal.
- `.github/scripts/download_drills.py`: crash, repeated kills, broken connections, a sleeping phone, changed file, network and restart, with a real download and checksums.
- Problems of the connection are `isPassing` (`WebProblem`, `RetryLater`) and get hours of tries, all others five. See `docs/decisions/0025-steady-downloads.md`.
- `feature/library/`: `LibraryViewModel` holds the list, the ticked files and the open question. `LibraryQuestions` shows the dialogs, once for the whole app.
- `core/files/.../SavedFiles.kt`: finds, deletes, renames and moves files that are saved already. It never asks the user, it returns what to ask.
- `core/files/src/sharedTest/`: stand-ins for Android's media storage and a storage app, for the tests of several modules.
- Linked jobs ("download then convert"): `NewJob.then` makes them, `JobSnapshot.current` is the half that counts now. See `docs/decisions/0016-library-history-and-batch.md`.
- `feature/intake/.../browser/`: the browser (decision 0026). `BrowserTab` is the WebView and the only way to the internet beside `:core:network`, `PageRules` decides what it may open, `PageWatcher` finds the videos. Robolectric has no pages, so changes are only proven in `BrowserOnDeviceTest` in `:app`, where a proxy sees every request. `BlockedSites` reads the list of advertisements, `PopUps` judges new windows, `FullScreen` shows a video over everything (decision 0027).
- `feature/intake/blocklist/make_list.py`: makes `blocked-sites.txt` from EasyList. Run it before a release. The app never asks for a newer list.
- `NoNetworkRule` in `:testing`: fails a test on any connection.
- `:testing`: `SampleJobs` fills the history and `SampleFiles` the library for screenshots. `ScreenVariant`, `VariantRule`, `assertLooksLike`, `assertScreenLooksLike` and `assertAccessible`. Every new screen state gets a screenshot test with them.
- `docs/hardening/`: what Stage 13 found and measured: security, speed, devices.
- `testing/.../RandomInputs.kt`: random input for every reader. `-PrandomInputs=2000000` tries more, `-PrandomInputs=1 -PrandomStart=<number>` repeats one. A new reader gets a `Random…Test` and a line in `random-inputs.yml`.
- `testing/.../SpokenScreen.kt`: every screenshot test in English and Arabic writes what TalkBack reads to `build/spoken/`. Read it after changing a screen.
- `app/src/benchmark/`: the `benchmark` build type, a release build with the speed test inside. `app/src/shipped/` belongs to it and to release. `:benchmark` and `.github/scripts/speed.py` measure it in `speed.yml`, which also makes `app/src/main/baseline-prof.txt`.
- `docs/release/`: how a release is made, the key, the routes, and what stores ask. Claude Code never publishes and never handles the key.
- `docs/privacy/`: the privacy policy, one file for each language with the same parts. The app shows these files. Change them when the app does something new with data.
- `fastlane/metadata/android/`: texts and pictures for the stores. `store_check.py` checks them, `StorePicturesTest` makes the pictures. After recording them, run `store_check.py --flatten`.
- `app/src/tools/`: the test jobs and test server of the drills, in the debug build and in `rehearsal`, a release build for the drills. `release-check.yml` runs them, and `release_check.py` tests the real release from outside. `.github/previous-release.env` names the version it updates from.
- `make_release.sh` and `sign_release.sh`: everything that belongs to a release. Only the second sees the key.
- `core/files/.../CrashReports.kt`: saves the last crash. It never writes the text of an error, because that can name a file.
- `.github/scripts/stress.py` and `offline_capture.py`: an hour of mixed jobs with a look at the memory, and a recording of the network. `endurance.yml` runs them weekly, and `RandomPagesTest` with more damaged files for LibreOffice.

## Finishing a stage

List each "Done when" item with its evidence. Mark phone checks as "waiting for you", and never claim one passed. The phone checks run on a Xiaomi. Samsung behaviour must be handled too, but there is no Samsung phone to test on, so say what is unproven.
