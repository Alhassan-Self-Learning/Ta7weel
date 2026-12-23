# 0013: Choices made while building video and audio conversion

**What goes in and comes out.** MP4, MOV, MKV, WebM and 3GP go in, and so do MP3, M4A, AAC, Opus, Ogg, FLAC, WAV and AMR. MP4, M4A and WAV come out. AVI, WMV and FLV, and every other result such as MP3, wait for FFmpeg in Stage 7, and the sheet says so. A file whose format is known but whose codec the phone cannot read, such as an MKV with AC-3 sound, ends with "this kind of file does not work here".

**Copied, unless there is a reason.** H.264, HEVC in standard colours and AAC go into the new file as they are. That takes seconds and loses nothing. A video is encoded again when it has to become smaller, when another codec or a lower quality was chosen, when it is HDR and standard colours are wanted, or when few phones play its codec (VP9, MPEG-4, and AV1 unless it was asked for). The sheet says which of the two will happen, with the expected size. The estimate comes from the same plan that the conversion follows.

**Trims.** A video can only be copied from a keyframe on. When there is one up to a quarter of a second after the chosen start, the part starts there and is copied. It never starts before the chosen point, because that would show what was cut away. Any other start means encoding the part again. Nothing is offered to be cut when the file cannot be read from the middle or does not say how long it is, such as raw AAC and AMR.

**Resolution means the shorter side,** so 1080p is 1080p for a video held upright too. Nothing is made larger.

**HDR becomes standard by default,** because an HDR video looks pale and grey wherever HDR is not supported. There are three ways, tried in this order: Media3's own with OpenGL, the phone's decoder from Android 12 on, and a small shader of our own for phones without the OpenGL extension the first one needs. "Keep HDR" keeps the colours with HEVC. When the phone cannot do that, the result has standard colours and says so.

**When an encoder fails,** the next one is tried: HEVC or AV1 first if one of them was chosen, then H.264 with the phone's encoder, and at last H.264 with Android's own software encoder. The entry in the history then says that the video was saved as H.264. HEVC and AV1 are offered only when the phone has a hardware encoder for them, because without one they take many times longer than the video lasts.

**When a decoder fails,** Android's own software decoder takes over, and what was asked for stays the same. Some decoders say that they can read a video and then fail at its first picture. The emulators do that: the one of Android 14 with HEVC in 10 bits, the one of Android 17 with every video. When both decoders fail, the file is damaged, or for HDR the message says that this kind of file does not work here. Android's own HEVC decoder reads 10 bits only from some version on.

**A largest size** divides the bits over the length. The picture gets smaller before it falls apart, and a video that cannot fit ends with a message. Encoders miss the number now and then, so the result is measured and the work repeated with less if needed.

**Every result is checked** before it counts as done: the tracks that should be there are, and the length is right.

**Location, date and tags.** The place and the time of recording are removed unless their switch is on, as with photos. Title, artist and cover are not carried over yet, and the sheet says so. That needs Stage 7.

**An interrupted conversion starts over.** Media3 can only add to a half-written MP4 in some cases, and a wrong join would be worse than the lost minutes. What the first run wrote is deleted before the second starts.

**The time line of the trim control runs from left to right in Arabic too,** like the one of every video player. Everything around it is mirrored.

**Trim and "without sound" belong to one video,** so they are neither kept as the last choice nor part of a preset.

**Media3 modules.** Transformer, Inspector and ExoPlayer, which the blueprint names, and nothing else of Media3. The preview draws into a plain `TextureView`, so its UI library is not needed.

**The index of an MP4 is at its end.** Media3 can put it at the start, which helps only a player that reads the file from a web server while it loads. For that it adds 400 KB to every file, more than many short clips and voice messages have in total.

**FLAC never ended.** Media3 1.11 hands out the last piece of a FLAC file again and again when it is read piece by piece, as for a WAV. `moveOn` in `MediaReader.kt` stops there. It can go once Media3 has a fix.

**Every encoded sound gets 2048 samples of silence at its end.** The AAC encoder of Android 14 forgets the last two packets it was given, a quarter of a second in a voice recording with 8 kHz. Now it forgets silence. Other versions keep it, which is 43 ms in ordinary sound.

**WAV is written by our own code.** Media3 writes no WAV. It is Android's decoder and a 44-byte header. Files over 4 GB do not fit the format and end with a message.

**Samples.** `testing/samples/make_media_samples.py` drew every video and calculated every sound, with ffmpeg. It is not part of the build or of the app. The AMR sample holds only silence, because nothing here can write AMR, so real speech in AMR is untested. The HDR samples exist three times. HEVC with 10 bits is what phones record, but emulators cannot decode it. AV1 with 10 bits they can decode, but the graphics of newer ones show every such picture as plain grey, also without any of our code. So `AndroidAlone.kt` first asks Android alone whether 10 bits can be shown, and only then are those colours compared. H.264 with the same colours in 8 bits is compared everywhere. HDR as phones record it waits for a real phone. Emulators also draw HD video with the colour rules of older video, which shifts a colour by up to 17 of 255. So a result that was encoded again is compared with how the device draws the sample without the engine.

**What was tested where**

| | Unit tests | Emulators, API 29, 34 and 37 | Real phone |
| --- | --- | --- | --- |
| MKV with H.264 to MP4 encodes nothing | Yes. Every picture and sound is the same bytes, and an encoder would fail the test | | |
| Length within 1% or 0.5 s | Copies | Yes, copies and encoded ones | |
| Turned, silent, uneven and HDR videos play correctly | Copies | Yes, frames are read back and compared | |
| Killing the app in the middle of a video | | Yes, with the real app (`job_drills.py video`) | |
| A failing encoder falls back to H.264 | | Yes, with an encoder that is made to fail | |
| A failing decoder is replaced | | Yes, on Android 14 and 17, whose emulators have one that fails | |
| Hardware encoders and HEVC | | No, emulators only have Android's software encoders | |
| Faster than real time from 1080p to 720p, and 1 GB copied within 20 s | | No, an emulator says nothing about a phone's speed | |
| 10 minutes of 1080p with the screen off | | | Waiting for the Xiaomi check |

Nothing here has run on a Samsung phone. Samsung's encoders, its HDR10+ recordings and its limits for work in the background are unproven until someone tries them there.
