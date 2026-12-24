# 0018: FFmpeg built from source, and the licence of Ta7weel

**Ta7weel is under the GPL 3.0.** The owner of the project chose that on 2026-12-23. FFmpeg would have allowed any licence, because it is built under the LGPL.

**The trial passed.** The plan allows 20 MB for one kind of processor. FFmpeg adds 12.0 MB for phones (arm64), 5.1 MB of it to download, and 15.2 MB for emulators (x86_64). The library calls itself "LGPL version 3 or later" and all of it is aligned for memory pages of 16 KB. `ffmpeg/package.sh` checks all four each time it is built. It also refuses a library that can open a connection. `.github/scripts/native-libraries.sh` checks the alignment again in the finished app, for the libraries of others too.

**Where the library lives.** GitHub Actions builds it from pinned commits (`ffmpeg/`, `ffmpeg.yml`) and puts it on the repository's page of releases as `ffmpeg-<version>`, together with the complete source, the build script and the checksums. That is the source offer that the LGPL asks for, and the licences screen links to it. Gradle loads the library from there, and only with the checksum in `gradle/verification-metadata.xml`. A package registry would need a password even for reading. Two builds on different days gave the same file, byte for byte.

**Only processors with 64 bits.** Phones with 32 bits keep everything Android can do by itself, and are not offered MP3, GIF and the other formats of this stage. A library for them would add 10 MB for very few phones.

**A process of its own.** FFmpeg runs in `:engine`. The app sends it a command and open files, never a path of the user's file. If a damaged file ends that process, its job fails and the app and all other jobs go on. Cancelling asks FFmpeg to stop, and ends the process if it does not within 1.2 seconds. An `isolatedProcess`, with no access to the app's files at all, would be stricter. Android's encoders cannot be reached from one, so older videos could not become MP4. FFmpeg has no network code instead, and rare formats are left out.

**Android's encoder is asked in its asynchronous way** (`-ndk_async`). FFmpeg's usual way first encodes an empty picture and then waits 8 milliseconds at most for each answer. On a slow emulator that gave a video without any pictures, and FFmpeg called it a success. So the result is opened again, and if it has no picture, Android's own software encoder gets a try. A patch of one line in `ffmpeg/patches/ffmpeg/` keeps FFmpeg from describing the same video twice in the MP4, which few players know.

**Two more patches repair what FFmpeg reads.** Phones leave out the pauses in AMR recordings, and FFmpeg stops at such a frame, so the recording got shorter or failed. Now a pause is silence of the right length. And a TIFF with labels that FFmpeg does not know was refused as soon as damage had to be an error. Both are read now, and a damaged TIFF still is an error.

**No words of a file in a command.** Commands are built from typed options. Names of files never appear in them, because files are passed as open descriptors. Titles go in through a small file. So quotes, spaces, Arabic, line breaks and leading dashes mean nothing to FFmpeg.

**Who does what.** Media3 stays first for everything it can do, because it uses the hardware of the phone. If it meets something in a file that it does not know, such as AC-3 in an MKV, the job goes to FFmpeg. For a song, the engine that keeps its title and cover comes first, so M4A from an MP3 is made by FFmpeg.

**What comes out**

- MP3 with variable bitrate and tags that old players read too, Opus, Ogg Vorbis, FLAC, M4A and WAV. Title, artist, album and similar tags stay, and so does the cover where the format has a place for it. Everything else that a file says about itself, such as its encoder or a comment, is left behind.
- Older videos (AVI, FLV, WMV, MPEG, TS) become MP4 with H.264, from the encoder of the phone. A picture that is already H.264 is copied.
- GIF and animated WebP from a video or from several pictures. A GIF has 480 pixels on its longer side and 15 pictures per second at most, unless the user chooses otherwise, because its size grows out of hand quickly. The colours are chosen in a first pass over the video.
- A GIF becomes MP4. A GIF that does not move is an error there, and is offered the picture formats.

**Left out:** animated WebP to MP4, which the plan does not ask for. HDR that has to go through FFmpeg gets standard colours in a simple way, and Media3 does it better for the files it reads.

**TIFF** is read by FFmpeg, first page only. TIFF with JPEG inside would come out black or in wrong colours, so it is recognised and refused with "this kind of file does not work here".

**SVG** is drawn by [AndroidSVG](https://github.com/BigBadaboom/androidsvg) 1.4, which the plan allows as "SVG renderer". It is small, reads no files from outside, and runs in the app. A drawing without a size gets 1024 pixels.

**The licences screen** is made of plain text files in `feature/settings/src/main/assets/licenses/`. `ciCheck` compares its list with the libraries in the release build, so a new dependency without its licence fails the build.

**What was tested where**

| | Unit tests | Emulators, API 29, 34 and 37 | Real phone |
| --- | --- | --- | --- |
| Voice note to MP3, with length and title | Commands | Yes, Android reads both and the sound is measured | Waiting for the Xiaomi check |
| Strange names | | Yes | |
| Older videos to MP4 | Commands | Yes, pictures and sound are compared | |
| GIF and animated WebP | Commands | Yes, drawn by Android and compared | |
| Crash of FFmpeg | Which errors get another try | Yes, alone and with the real app (`job_drills.py engine`) | |
| Cancelling within two seconds | | Yes | |
| The library for arm64 | Licence, size, alignment | No, emulators use the one for x86_64 | Waiting for the Xiaomi check |

Nothing here has run on a Samsung phone.
