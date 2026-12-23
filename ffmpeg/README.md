# FFmpeg for Ta7weel

Builds the FFmpeg that the app uses for MP3, GIF and older videos, with
[FFmpegKitNext](https://github.com/arthenica/ffmpeg-kit-next), which connects it to Android. Why it is here:
[`docs/decisions/0018`](../docs/decisions/0018-ffmpeg.md).

- `versions.env`: every source, as the commit of its release, and the Android tools.
- `configure.options`: the formats that are in. Everything else is off, and so is the network.
- `patches/`: our changes to FFmpegKitNext, and in `patches/ffmpeg/` those to FFmpeg, each with its reason.
- `build.sh`: does everything, `build.sh <folder>`. It needs Linux, the NDK named in `versions.env`, `nasm`,
  5 GB of free disk and about half an hour.
- `package.sh`: packs the result. It refuses one that is not under the LGPL, is not aligned to 16 KB, can open a
  connection, or adds more than 20 MB for one kind of processor.

Nobody needs to run it by hand. `.github/workflows/ffmpeg.yml` does when a file in this folder changes. When
`PACKAGE_VERSION` is new, it also puts the result on the page of releases, as `ffmpeg-<version>`, with the source of
everything in it, the build script and the checksums. The app loads the library from there, and only when its checksum is
the one in `gradle/verification-metadata.xml`.

## Licence

FFmpeg and FFmpegKitNext are under the GNU Lesser General Public License 3.0 as they are built here. LAME is under the
LGPL 2.0. Opus, Vorbis, Ogg and WebP have BSD licences, and `cpu-features` the Apache License 2.0. The app loads them as
separate files, so anyone can build their own with this folder and put them in the place of ours.

## A new release

Watch [FFmpeg's security page](https://ffmpeg.org/security.html). Then change the tag and the commit in `versions.env`,
raise `PACKAGE_VERSION`, let the workflow build it, and change `ffmpeg` in `gradle/libs.versions.toml` and the checksum.
A published version is never replaced.
