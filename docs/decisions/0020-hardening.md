# 0020: How Stage 13 measures, and what it leaves open

Reports: [security](../hardening/security.md), [speed](../hardening/speed.md), [devices](../hardening/devices.md).

- **No target was changed.** The report says for each one what was measured, and on what. An emulator has no video chip and borrows the processor of a server, so it proves that a phone target is reachable, and never that it is met. The Xiaomi check decides.
- **A third build type, `benchmark`.** It is the release build with three additions: the shared debug key, permission for the measuring tools to look inside, and a screen that runs the three timed conversions. It installs beside the normal app as `com.ta7weel.app.benchmark`. The release build has none of this.
- **The baseline profile is a file in the repository,** `app/src/main/baseline-prof.txt`. The plugin of AndroidX would make it during a build, but that needs an emulator in every release build, and one more plugin. `speed.yml` makes the file, and a person puts it in place.
- **Random inputs without a library.** A fuzzer such as Jazzer would be a new dependency. `RandomInputs` in `:testing` makes each input from its number, so that a failure can be repeated. A normal build tries a few thousand, `random-inputs.yml` millions.
- **Coverage without a plugin.** It was measured once with JaCoCo from outside of the build, and is not part of `ciCheck`. A number that must not fall invites tests that only touch lines.
- **What TalkBack reads is written down.** Each screenshot test in English and Arabic also writes `build/spoken/<name>.txt`, and fails when a stop has no name. The lists were read once in full. The voice and the gestures need a phone.
- **Android 13 and 15** joined the emulators, as the brief of this stage asks. They run with every pull request, because the drills found differences between versions more than once.
- **Emulator images have their own colours.** Videos with ten bits and HEIC pictures come out with other colours on some of them, without Ta7weel too. The tests measure what the device alone does, and allow the app no more than that.

**Left open: the crash report.** The Privacy section of the blueprint promises that a crash report is saved on the phone, and that the user can choose to share it. No stage built it, and this stage may not add features. Until it exists, the privacy text of Stage 14 must not mention it. **Built in Stage 14, see [0021](0021-release.md).**

**LibreOffice** (Stage 12, part B) joined before this stage ended, so everything was measured with it inside. The goal of 40 MB for the APK leaves it out, as the blueprint says. `RandomPagesTest` gives it damaged files. It may crash on them, which ends its own process and one job, and the test counts how often.
