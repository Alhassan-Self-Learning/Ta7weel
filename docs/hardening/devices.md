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

STRESS

## The network while offline features are used

CAPTURE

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
