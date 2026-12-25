# Ta7weel (تحويل)

An Android app that converts photos, video, audio and documents on the phone, and downloads from links. No ads, no accounts, no tracking.

The app converts photos, video, audio, PDF and text files, makes GIFs, takes the text and tables out of Office documents, downloads from direct links, and keeps what it made in a library. It also saves public posts from open platforms and, with [yt-dlp](https://github.com/yt-dlp/yt-dlp), from Instagram, TikTok, X and YouTube and songs from SoundCloud as MP3, and shows how to share from the other closed ones. The terms of those five forbid it, so read [decision 0022](docs/decisions/0022-link-downloads.md) and [0023](docs/decisions/0023-soundcloud.md) first. The plan is in [docs/blueprint.md](docs/blueprint.md).

## Build

You need JDK 21 and the Android SDK, with `ANDROID_HOME` pointing to it.

```bash
./gradlew :app:assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
./gradlew ciCheck              # every check that needs no device
./gradlew connectedCheck       # tests on a connected phone or emulator
```

Every push also builds the debug APK. Open the run under **Actions**, then **Check**, and download `app-debug.apk`.

## Release

[docs/release/](docs/release/README.md) says how a version is made, signed and published, and what to do when one is bad. The [privacy policy](docs/privacy/privacy-en.md) is also in the app ([in Arabic](docs/privacy/privacy-ar.md)).

Something does not work? [Report it](https://github.com/Alhassan-Self-Learning/Ta7weel/issues/new/choose), in English or Arabic.

## Licence

Ta7weel is free software under the [GNU General Public License 3.0](LICENSE). The libraries it uses keep their own licences, which the app lists under **Settings**, **Licenses**. FFmpeg is built from source in [ffmpeg/](ffmpeg/README.md) under the LGPL 3.0, and Python in [python/](python/README.md).
