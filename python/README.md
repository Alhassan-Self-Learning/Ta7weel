# Python for Ta7weel

Builds the Python that runs [yt-dlp](https://github.com/yt-dlp/yt-dlp) inside the app, and
[QuickJS-ng](https://github.com/quickjs-ng/quickjs), which yt-dlp needs for YouTube. Why they are here:
[`docs/decisions/0022`](../docs/decisions/0022-link-downloads.md). yt-dlp itself is not in this package, because it
changes much more often.

- `versions.env`: every source, as the commit of its release, and the checksum of every library that the Python project
  builds for its own Android releases (OpenSSL and the packers).
- `launcher.c`: starts Python as a process of its own, with everything out of the app's folder of native libraries.
- `build.sh`: does everything, `build.sh <folder>`. It needs Linux, the NDK named in `versions.env`, a C compiler, 3 GB
  of free disk and about ten minutes.
- `package.sh`: packs the result. It refuses one that is not aligned to 16 KB, needs a library that is not there, or has
  more than 30 MB for one kind of processor.

`.github/workflows/python.yml` runs it when a file in this folder changes. When `PACKAGE_VERSION` is new, it also puts
the result on the page of releases, as `python-<version>`, with the source, the build script and the checksums. The app
loads the library from there, and only when its checksum is the one in `gradle/verification-metadata.xml`.

## A new release

Watch [Python's security releases](https://www.python.org/downloads/) and those of OpenSSL. Change the tag and the commit
in `versions.env`, and the list of libraries when `Android/android.py` in the source of Python names others. Raise
`PACKAGE_VERSION`, let the workflow build it, and change `python` in `gradle/libs.versions.toml` and the checksum. A
published version is never replaced.
