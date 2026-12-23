# 0007: Choices made while building the design system

**Digits in Arabic are 0 to 9.** The blueprint asks for fixed-width digits so progress does not jitter. In IBM Plex Sans Arabic, ٠ to ٩ have different widths (263 to 630 units), while 0 to 9 all have 600. They also match format names such as MP4. To change this, edit `ValueFormatter`. Text must receive numbers as ready-made text (`%1$s`), never as `%1$d`.

**Fonts.** Both families come from IBM's npm packages, `@ibm/plex-sans` 2.0.0 and `@ibm/plex-sans-arabic` 1.1.0. They were unpacked from WOFF to TTF with nothing else changed, because the licence does not allow a changed font to keep the name Plex. The two are joined in code, so an Arabic file name in an English screen is in Plex too. They add about 1.3 MB before compression.

**Icons.** Material Symbols, outlined, copied as drawables from `@material-symbols/svg-400` 0.51.0. The icon library itself is not a dependency. Both licences are in `core/designsystem/src/main/assets/licenses`. The app must show them before the first public release.

**Two panes from 600 dp.** The scene layouts for two panes and for the bottom sheet are our own, in `app/navigation`. Google's ready-made ones are separate libraries that the blueprint does not list. Navigation 3 keeps a screen's content for as long as the back stack is unchanged, so `AppScreens` passes changing values as functions.

**Accessibility test.** `assertAccessible` in `:testing` checks every screenshot for touch size, names for TalkBack and text contrast. It measures contrast from the drawn pixels. Google's checker would be another dependency. Ours does not check reading order, and it cannot see the text inside the format capsule and the progress line, which are read aloud as one phrase. `ColorContrastTest` covers their colours. A pass with TalkBack on a real phone is still needed.

**Empty screenshots.** Robolectric draws no frames, and a picture reuses what each view recorded last. Around a scrolling area that recording can be out of date, and the picture is then an empty window. It failed a few checks on GitHub, always with short scrolling messages. `assertLooksLike` and `assertScreenLooksLike` make every view record again first. With 225 pictures each, 50 were empty without that and none with it.

**Which screens have which states**

| Screen | Empty | Loading | Error | Offline |
| --- | --- | --- | --- | --- |
| Convert | Yes | Yes | Yes | Yes |
| Activity | Yes | Yes | Yes | Yes |
| Library | Yes | Yes | Yes | No, it only shows files on the phone |
| Settings | No, it always has content | No, read before the first frame | No | No |

**Sample content.** `ConvertSamples`, `ActivitySamples` and `LibrarySamples` fill the screens in every build until Stages 3, 5 and 11 bring real data. Buttons that need a real file say so. Delete each file when its stage arrives.
