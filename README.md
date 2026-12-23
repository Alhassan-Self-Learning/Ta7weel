# Ta7weel (تحويل)

An Android app that converts photos, video, audio and documents on the phone, and downloads from links that allow it. No ads, no accounts, no tracking.

The app converts photos, PDF and text files, takes the text and tables out of Office documents, downloads from direct links, and keeps what it made in a library. It also saves from open platforms, and shows how to share from the closed ones. Video and audio follow. The plan is in [docs/blueprint.md](docs/blueprint.md).

## Build

You need JDK 21 and the Android SDK, with `ANDROID_HOME` pointing to it.

```bash
./gradlew :app:assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
./gradlew ciCheck              # every check that needs no device
./gradlew connectedCheck       # tests on a connected phone or emulator
```

Every push also builds the debug APK. Open the run under **Actions**, then **Check**, and download `app-debug.apk`.
