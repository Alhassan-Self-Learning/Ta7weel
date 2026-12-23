# Ta7weel (تحويل)

An Android app that converts photos, video, audio and documents on the phone, and downloads from links that allow it. No ads, no accounts, no tracking.

The app is at Stage 4: files and links can be shared with it, picked or pasted, and each opens a sheet with the choices for it. There is nothing real to convert or download yet. In debug builds, **Convert** reads each file and saves a short text about it, to test the way there. The presets and Library still show examples. The plan is in [docs/blueprint.md](docs/blueprint.md).

## Build

You need JDK 21 and the Android SDK, with `ANDROID_HOME` pointing to it.

```bash
./gradlew :app:assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
./gradlew ciCheck              # every check that needs no device
./gradlew connectedCheck       # tests on a connected phone or emulator
```

Every push also builds the debug APK. Open the run under **Actions**, then **Check**, and download `app-debug.apk`.
