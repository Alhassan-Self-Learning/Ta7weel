# 0005: Formatter, shared debug key and CI actions

- **Formatter.** `ciCheck` has to check formatting, and the blueprint names no tool. Spotless runs ktlint with the Android Studio style. Neither ends up in the app.
- **Debug key.** `app/debug.keystore` is committed, with Android's standard debug password. Without it every CI run would sign with a new key, and each APK would have to be uninstalled before the next one could be installed. It protects nothing and must never sign a release. Release keys stay outside the repository.
- **CI actions.** Every action is pinned to a commit. The only one not published by GitHub or Gradle is `reactivecircus/android-emulator-runner`, which starts the emulators.
- **Emulators.** Tests run on API 29, 34 and 37, as in the blueprint's test layers. Stage 0 itself only requires 29 and 37.
