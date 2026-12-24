# 0021: How a release is built, signed and tested, and the crash report

Guide: [docs/release/](../release/README.md).

## The crash report

The blueprint promises it, and decision 0020 left it open. It came in with this stage.

- **What it holds:** version, phone, time, and the places in the code. Never the text of the error, because Android and libraries put names of files and links into it.
- **What it sees:** faults in the Kotlin and Java code of the main process. A fault in native code or an app that hangs leaves no report. FFmpeg and LibreOffice crash in processes of their own, and there the job says what happened.
- **One report, the last one,** in a private file that backups leave out. After a crash the app asks once, and the settings show it from then on. Sharing uses Android's share sheet with text. Nothing is sent by the app.

## Building and signing

- **Version 1.0.0 has the code 100.** The gap to 16 leaves room for repairs of 0.15 while 1.0.0 waits.
- **Gradle makes the release without a signature.** `sign_release.sh` adds it with the tools of Android and Java alone. So no plugin, library or test of the build runs where the key is.
- **`release.yml` runs only by hand, on `main`, for a commit whose tests passed.** It stops when the environment `release` has no required reviewer, because GitHub makes a missing environment by itself, without any protection. It ends with a draft.
- **One APK for all phones, as before.** Everything native is for 64 bits. Google Play gets the bundle, and the key of both should be the same.
- **The pictures for the stores are screenshots of a test.** They fail with every other screenshot when the app changes, and can't show what it does not do.

## Testing the release app

- **`release_check.py` tests the app that people get, from outside.** It may not change it: tools inside would make it another app. It shares files from the second app of the emulator tests, taps what is on the screen, and looks at the saved files. It installs the version before, fills it, updates it, and compares settings, history and files.
- **A fourth build type, `rehearsal`,** is the release build with the test jobs of the debug build inside, `app/src/tools/`. The failure drills need them, and this way they run on the code as R8 leaves it. It installs beside the others and never leaves the tests.
- **`connectedCheck` stays with the debug app.** Its tests call the code by its real names, which a release does not have. `release-check.yml` covers the same jobs from outside.
- **It found two faults.** When the connection is lost, Android can stop a download a moment before the app hears of it. The download then stood in the queue without saying that it waits for a connection. `QueueRunner` now watches for the reason for five seconds after a stop.
- Just after the phone was restarted, Android's shared storage is not there for a moment. A conversion that went on in that moment took its input for deleted, and paused until the user came. The job system now waits for the storage, for at most a minute, before it looks at any job.

## What would change this

- Google Play refuses a base of more than 200 MB. Then LibreOffice becomes a module that is loaded when needed, as Stage 12 planned it.
- A second person who may release: then **Prevent self-review** should be on.
