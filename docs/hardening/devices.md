# Devices, Stage 13

What has run where on 2026-12-24. "Yes" means that it ran and passed, on the emulators of `emulator.yml`.

## Emulators

| | Android 10 (API 29) | Android 13 (33) | Android 14 (34) | Android 15 (35) | Android 17 (37) |
| --- | --- | --- | --- | --- | --- |
| Emulator tests: saving, sharing, pictures, video, sound, PDF, Office, downloads | Yes | Yes | Yes | Yes | Yes |
| Office to PDF with LibreOffice: every sample, a crash, cancelling, and 40 damaged files | Yes | Yes | Yes | Yes | Yes |
| `kill`: closed at 10%, 50% and 99% | Yes | Yes | Yes | Yes | Yes |
| `video`: closed while a real video is encoded | Yes | Yes | Yes | Yes | Yes |
| `video-storage`: storage full during a video | Yes | Yes | Yes | Yes | Yes |
| `video-files`: original deleted during a video | Yes | Yes | Yes | Yes | Yes |
| `video-limit`: the six hours of Android are over | No limit there | No limit there | No limit there | Yes | Yes |
| `video-restart`: phone restarted during a video | Yes | Yes | Yes | Yes | Yes |
| `engine`: FFmpeg crashes | Yes | Yes | Yes | Yes | Yes |
| `network`: Wi-Fi, mobile data, flight mode | Yes | Yes | Yes | Yes | Yes |
| `storage`, `files`, `limit`, `restart` with test jobs | Yes | Yes | Yes | Yes | Yes |
| Downloads: `crash`, `changed`, `network`, `restart` | Yes | Yes | Yes | Yes | Yes |

After a crash, a download may repeat 1 MB at most. The drill fails when it repeats more.

## An hour of mixed jobs

`stress.py 60` on Android 14. Each round has 20 conversions (photos, videos, sounds, PDF, text and Office files, three of them to PDF with LibreOffice) and one download.

79 rounds with 1,659 jobs ran in 60 minutes, in one process, without a crash. Two jobs of each round are meant to fail: a damaged video, and text from a document that has none.

| | At first | In the end |
| --- | --- | --- |
| Java memory | 17.8 MB | 17.9 MB |
| Native memory | 26.0 MB | 28.3 MB |
| All memory of the app | 149.5 MB | 160.4 MB |
| Open files | 219 | 218 |
| Threads | 74 | 77 |
| Screens in memory | 1 | 1 |

Memory rises slowly the whole time, by 11 MB in the hour, which is about 7 kB for each job. Android counts more than half of it as code that it compiles while the app runs (`Dalvik Other`, 7.6 MB of 13.4 MB since round 4), and 2.9 MB as native memory. `stress.py each` looked for a job that keeps the rest: it repeats every kind 16 times and measures before and after. It ran twice. No conversion added more than 0.3 MB of native memory, and none was among the highest both times. Downloads (0.2 and 0.3 MB) and turning the phone with the share sheet (0.2 and 0.5 MB) were. The objects of the app itself stay at 18 MB.

`stress.py screens` therefore repeats these two for longer, and turns the settings of Android as a comparison. Native memory:

| | After 16 times | After 64 | After 128 |
| --- | --- | --- | --- |
| Opening the share sheet | 13.2 MB | 13.1 MB | 13.2 MB |
| Downloads | 20.8 MB | 21.9 MB | 22.2 MB |
| Turning Ta7weel there and back | 18.3 MB | 19.4 MB | 19.8 MB |
| Turning the settings of Android there and back | 17.3 MB | 17.4 MB | 17.1 MB |

The share sheet keeps nothing, and downloads level off. Turning Ta7weel keeps about 4 kB each time, also after a hundred times. Where that comes from is not known. It would take 2,500 turns to reach 10 MB, so it is left as it is.

One thing is not in "open files": the emulator keeps one connection to its graphics (`/dev/goldfish_pipe`) for every encoded video. It does so without Ta7weel's engine too, which `aVideoLeavesNothingOpenThatAndroidWouldNot` shows on each version of Android. Phones do not have this device.

Seen once and never again: on Android 13 the test process crashed while the emulator's own video decoder reported an error. In the app this would close it during a conversion. The cause is not proven.

Seen once in the release tests: Android 10 closed the app when a conversion began about a second after all data of the app was deleted. The fault is in Android 10: it forgets an app that starts again while it still clears up the old process, and then fails itself (`ActiveServices.setServiceForegroundInnerLocked`). Ta7weel can't prevent it. Android started the app again and the conversion went on. The tests now wait two seconds after deleting the data.

## The network while offline features are used

`offline_capture.py` records every packet of the emulator, while the network is on, and converts pictures, video, sound, documents and Office files, one of which asks for pictures and a template on a server.

- The app sent 0 packets.
- Only Android itself looked up names: `clientservices.googleapis.com` and `update.googleapis.com`.
- To prove that the recording sees the app, one download follows: 7,223 packets.

## TalkBack

The screenshot tests write down what TalkBack is told on every screen, 99 states in English and 99 in Arabic, in the order of swiping. All of it was read once. Five things were wrong and are repaired:

- Every file and every task said "not selected", although nothing was being chosen.
- The two handles for cutting said a number of milliseconds. They say their time now, and the volume keys move them.
- A wrong password only said "invalid input". It says what is wrong now.
- While several files are being chosen, each one still offered to choose several.
- The question before deleting several files spoke of one.

A stop without a name fails the build from now on. How the voice pronounces it, and how swiping feels, needs a phone.

## Phones

| Phone | Result |
| --- | --- |
| Xiaomi | Waiting for the person. The steps are with the APK of this stage |
| Samsung | Nobody has one. Nothing has ever run on a Samsung phone |
| A third make | Open |

Only a phone can show: the encoders and decoders of its maker, the arm64 builds of FFmpeg and LibreOffice, what its battery manager stops, the share menus of the real apps, and whether the speed targets are met.

On Samsung, these are written from its documentation and unproven: the steps against "sleeping apps" in the help screen, sharing from its Gallery and My Files, and its trash, whose files should show as "Moved or deleted".
