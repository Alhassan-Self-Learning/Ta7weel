# 0011: Choices made while building image conversion

**What goes in and comes out.** JPEG, PNG, WebP, HEIC, AVIF, GIF and BMP go in. JPEG, PNG and WebP come out on every phone, HEIC and AVIF where the phone can write them. Android reads AVIF from version 12 and writes it from version 14. Of a moving GIF or WebP the first picture is taken. TIFF, SVG and PDF belong to later stages, and the sheet says so.

**Formats are offered only after a try.** A list of codecs says what a phone claims. HEIC and AVIF depend on the maker, so Ta7weel writes a small picture in four colours, reads it back and compares the colours. It tries twice, because an encoder can be busy. The answer is stored until Android or Ta7weel is updated.

**Own writer for HEIC and AVIF, in place of `androidx.heifwriter`.** The blueprint names that library. It keeps several copies of the whole picture, and its faster way is limited by the largest texture of the graphics chip, which 48 megapixels can exceed. `TiledWriter` cuts the picture into tiles, gives them to Android's own encoder one at a time, and writes the file around them. That needs memory for one tile. The library also passes the number of tiles as frames per second, and the encoder on the Android 14 emulator does not start with the 192 of a 48 megapixel photo. The price is about 400 lines of our own that have to be right. Should they cause trouble on real phones, the library can come back behind the same interface.

**Memory.** Android's decoder needs four bytes for each pixel, and twice that when the camera was held upright. Conversions share a budget of a quarter of the phone's memory, at most 850 MB, or 400 MB in a 32-bit process. Small pictures run side by side and large ones wait for each other. A picture that can never fit ends with "too large" and does not take the app down. With 2 GB, 48 megapixels work. 200 megapixels work from about 4 GB, but not to WebP, which needs more.

**Photo details.** Results start without any details, and only the values in the list in `PictureDetails` are copied, and only when their switch is on. Location, and date and camera, have one switch each. Both are off. Names, serial numbers, previews and the notes of the camera makers are never copied, because they can hold a place too.

**Location and Android.** Android's photo picker takes the location out before Ta7weel gets the photo, and some apps do the same. Only the permission `ACCESS_MEDIA_LOCATION` would change part of that. It is not in the blueprint, so it was not added, and the text at the switch says that the location may already be gone.

**The last choice** is remembered for each kind of file, with two exceptions: keeping the location and turning. Someone who once kept a location should not go on sharing places without noticing.

**Presets need no new database version.** They use the table of Stage 2. The last choice is a row in it that is not shown.

**A largest file size** is reached by trying qualities first, and then by making the picture smaller. PNG has no quality, so it only gets smaller. The sheet shows no expected size, because a guess would often be wrong.

**Colours.** JPEG, PNG and WebP keep the colour profile of the photo. HEIC and AVIF get sRGB, and so do pictures made for very bright screens. Transparent parts become white in formats that have no transparency.

**HEIC on Android 10.** Android's software decoder there reads the brightness range of a HEIC file wrongly, which gives a little too much contrast. The emulator shows it, and the error is the same in every app. A phone with a decoder of its own may not have it, so Ta7weel does not try to correct it. The emulator test allows for it in this one case.

**Cancelling.** Writing stops within a tile or a buffer. Android's WebP encoder cannot be interrupted, so a very large WebP can go on for some seconds after Cancel. Its result is thrown away.

**"Convert again"** opens the sheet with the finished file. The original is not kept, because the permission for it has ended.

**"Share all"** appears in Activity for the last batch that has finished with more than one result.

**Samples.** `testing/samples/make_samples.py` made every sample picture, with Pillow and pillow-heif. They are not part of the build or of the app.

**What was tested where**

| | Unit tests | Emulators, API 29, 34 and 37 | Real phone |
| --- | --- | --- | --- |
| Every pair of input and output | JPEG, PNG and WebP out | Yes, with what each version offers | |
| Location gone by default, kept when switched on | Yes | Yes | |
| 48 megapixels | The sums only | Yes. API 29 has 2 GB | |
| 50 photos with one damaged | | Yes, shared by a second app through Android | |
| A format that cannot be written is not offered | Yes | Yes | |
| Three HEIC photos from WhatsApp and back | | No, the emulators do not have WhatsApp | Waiting for the Xiaomi check |

Nothing here has run on a Samsung phone. HEIC and AVIF use the encoder of the phone's maker, which the emulators do not have, so writing those two is unproven on both Xiaomi and Samsung until someone tries it there.
