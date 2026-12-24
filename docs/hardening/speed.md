# Speed, Stage 13

Measured on 2026-12-24 with the `benchmark` build, which is the release build with the measuring tools let in. The emulator is Android 14 on a server of GitHub with 4 processors. It has no chip for video and draws with the processor.

**Read the last column as the verdict.** An emulator can show that a goal is far away or close. Whether it is met is decided on a phone, and that is waiting for the person.

| What | Goal | On the emulator | Verdict |
| --- | --- | --- | --- |
| Cold start to usable screen | Under 800 ms | 0.77 to 1.10 s | Phone: waiting |
| Share menu to visible sheet | Under 500 ms | 0.27 to 0.33 s for the window, 0.55 to 0.70 s until the sheet has read the link. 0.06 s when the app is open | Phone: waiting |
| APK for one processor type, without LibreOffice | Under 40 MB | 14.5 MB for arm64-v8a | Met |
| LibreOffice in it | None | 74.0 MB | |
| 48-megapixel photo to JPEG | Under 3 s, no memory failure | 1.1 to 1.8 s | Phone: waiting |
| One minute of 1080p video to 720p | Under 60 s | 65 to 97 s, without a chip for video | Phone: waiting |
| New container for a 1 GB video | Under 20 s | 13.0 to 15.4 s | Phone: waiting |
| Scrolling a library with 5,000 files | Under 1% slow frames | 1.8 to 2.3%. The settings of Android: 3.6% | Phone: waiting |
| Download after a crash | Repeats 1 MB at most | The drill `crash` fails above it, on five versions of Android | Met |
| Lines of the core modules that tests run | 80% at least | 90.8% | Met |

No goal was changed.

The numbers are the range of eight runs. GitHub gives every run another server, and a slow one is slow in all of them at once.

## Why frames are late on the emulator

The goal for the library is missed on the emulator, so the reason matters. The same finger movements went over the list in Android's own settings and over the library, and Android counted (`dumpsys gfxinfo`):

| | Late | Because of the app's code | Because of handing over pictures | Because of drawing |
| --- | --- | --- | --- | --- |
| Android's settings | 10 of 274, 3.6% | 0 | 0 | 10 |
| Library, first time | 16 of 736, 2.2% | 0 | 0 | 16 |
| Library, pictures loaded | 15 of 739, 2.0% | 0 | 0 | 15 |

The emulator's drawing takes 14 of the 16 milliseconds that a frame has, for a simple list too. A phone has a chip for that. Android never named slow code of Ta7weel as the reason.

Macrobenchmark counts more strictly: a frame also counts when it only waits for the one before. For it, 46% of the library's frames are late, and none of 392 in a list of words (`aListOfWords`), which has little to draw. Use these numbers to compare two versions of the app, not as the goal.

## Tested lines

Measured with JaCoCo 0.8.14 over all unit tests, without generated code and without the emulator tests.

| Module | Lines | Module | Lines |
| --- | --- | --- | --- |
| `:core:model` | 100% | `:engine:api` | 96.9% |
| `:core:designsystem` | 97.9% | `:engine:download` | 93.8% |
| `:core:network` | 97.6% | `:engine:office` | 93.6% |
| `:core:jobs` | 90.6% | `:engine:media` | 77.4% |
| `:core:database` | 90.1% | `:engine:document` | 75.8% |
| `:core:settings` | 82.5% | `:engine:image` | 68.3% |
| `:core:files` | 79.7% | `:engine:ffmpeg` | 44.0% |
| **Core together** | **90.8%** | `:source:api` | 98.0% |
| | | `:source:open` | 93.7% |

`:core:files` alone is just below 80%. What is missing there is saving into the shared folders of Android, which does not exist in these tests. The emulator tests run it on five versions of Android. The same is true for the engines: codecs, PDF pages and FFmpeg only exist on a device.

## How to measure again

- On GitHub: the workflow **Speed**. It also makes the baseline profile.
- On a phone: install the `benchmark` build. Settings, **Start test tasks**, then follow the screen.
- With a cable: `./gradlew :benchmark:connectedBenchmarkAndroidTest` and `.github/scripts/speed.py`.
