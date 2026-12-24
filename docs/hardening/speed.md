# Speed, Stage 13

Measured on 2026-12-24 with the `benchmark` build, which is the release build with the measuring tools let in. The emulator is Android 14 on a server of GitHub with 4 processors. It has no chip for video and draws with the processor.

**Read the last column as the verdict.** An emulator can show that a goal is far away or close. Whether it is met is decided on a phone, and that is waiting for the person.

| What | Goal | On the emulator | Verdict |
| --- | --- | --- | --- |
| Cold start to usable screen | Under 800 ms | COLD | Phone: waiting |
| Share menu to visible sheet | Under 500 ms | SHARE | Phone: waiting |
| APK for one processor type, without LibreOffice | Under 40 MB | APK | Met |
| LibreOffice in it | None | OFFICEAPK | |
| 48-megapixel photo to JPEG | Under 3 s, no memory failure | PHOTO | Phone: waiting |
| One minute of 1080p video to 720p | Under 60 s | VIDEO | Phone: waiting |
| New container for a 1 GB video | Under 20 s | CONTAINER | Phone: waiting |
| Scrolling a library with 5,000 files | Under 1% slow frames | LIBRARY | Phone: waiting |
| Download after a crash | Repeats 1 MB at most | The drill `crash` fails above it, on five versions of Android | Met |
| Lines of the core modules that tests run | 80% at least | 90.8% | Met |

No goal was changed.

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
