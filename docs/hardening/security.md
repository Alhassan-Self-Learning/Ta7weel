# Security review, Stage 13

The review of 2026-12-24 went through the threat table of the blueprint, line by line, and then through every place where the app reads something that others have written. Each fault below is repaired in the same pull request as this file, and has a test.

## Faults that were found

"Closed the app" is the worst that any of them did. None of them let a file or a site read private files, or run code of its own.

| # | Where | What a hostile link, file or server could do | Now |
| --- | --- | --- | --- |
| 1 | `:source:api`, `Link` | A shared link such as `https://xn--fb.com/` closed the app. `straße.de` opened a different site than the one shown | The host is read by the same code that opens the connection, and shown as it reads it |
| 2 | `:engine:office` | A document of a few kilobytes, with tables or lists that repeat each other, filled the storage and could not be cancelled | The size is known before anything is written. Above 300 million characters the file is refused |
| 3 | `:engine:office` | A paragraph in very many pieces, or very many footnotes, took hours | Both take as long as the file is large |
| 4 | `:core:network`, `WebAnswer` | A server that sent a very long file name closed the app | The name is read without a regular expression |
| 5 | `:source:open` | A server that sent deeply nested JSON, or a feed with an undeclared prefix, closed the app | Both are "not the documented answer" |
| 6 | `:engine:api`, `ConversionPlanner` | A file that broke the look into it closed the sheet, and the app with it | The sheet says that it knows nothing about the file |
| 7 | `:engine:document`, page viewer | A PDF nested without an end closed the app while its pages were shown | "This file is damaged" |
| 8 | `:engine:document`, web pages | A page with a hundred thousand open tags took hours | Hidden parts are found in one pass |
| 9 | `:engine:image`, SVG | A small drawing that repeats itself without an end ran for ever, and cancelling did nothing | It stops when it is cancelled, and after one minute |
| 10 | `:engine:download`, DASH | A list that was cut off kept a job busy for ever, because Media3 never comes to an end with it | The list has to be complete before Media3 sees it |
| 11 | `:engine:download`, HLS | A line that opened the list looked like no key at all when it was written in an unusual way, so a protected video was loaded and then failed | Every key has to say that it is none |
| 12 | `:core:files`, `SafeName` | A name with a very long ending could not be saved a second time | Such an ending is part of the name |
| 13 | `:engine:image`, SVG | A drawing with an unknown prefix ended as "something went wrong" and not as damaged | "This file is damaged" |
| 14 | `:engine:document`, web pages | Two web pages at the same time could fail, because Android's own reader shares a table between them | One after the other |

The emulators of Android 13 found one more thing, which is not about security: that Android can say that it does not open AVIF, and open it. Ta7weel believed it and turned those photos away. It tries a small one now.

## The threat table

| Threat | What stands against it | Evidence |
| --- | --- | --- |
| A crafted file attacks a parser | FFmpeg runs in the process `:engine`. All other readers, except for LibreOffice, are Java or Android's own | Drill "engine" on five versions of Android. Random files, see below |
| A crafted document attacks LibreOffice | It runs in the process `:office`, which ends after each document. It has no code for the internet, no macros, and opens no links | `OfficePagesOnDeviceTest`, `RandomPagesTest`, and the recording of the network |
| A small file becomes a huge one | Limits for the size, the number and the nesting of parts | `HostileFilesTest`, faults 2 and 3 |
| XML loads files from outside | No DTD in Office files, entities are not resolved in drawings, feeds and lists | `HostileFilesTest`, `SvgOpenerTest`, and the recording of the network |
| A shared name such as `../../file` | It is text to show. `SafeName` makes the name on the storage | 500,000 random names never leave the folder and never get too long |
| Odd input to the screens other apps can open | `Incoming.from` reads every extra, and nothing else does | 2,000,000 random texts and `IncomingTest` |
| Sharing Ta7weel's own private files | `InputReader` refuses its own folders and providers | `InputReaderTest`, `ShareOnDeviceTest` |
| A link into the home network | Checked before each connection, after each redirect, and for each address a name leads to | `PublicAddressTest`, `WebClientTest` |
| A changed FFmpeg or library | Every file has a pinned checksum, every action of GitHub a pinned commit | `gradle/verification-metadata.xml` |
| A stolen signing key | There is none yet. `app/debug.keystore` is public on purpose and never signs a release | Stage 14 |

## Random input

`.github/workflows/random-inputs.yml` runs this with each change of a reader, and with new numbers every week. A normal build tries a few of each. Every input comes from its number, so a failure can be repeated with `-PrandomInputs=1 -PrandomStart=<number>`.

| What | Random inputs | Unhandled |
| --- | --- | --- |
| Links and shared texts, in the classifier | 2,000,000 | 0 |
| Office files, 1,000,000 archives and 1,000,000 parts | 2,000,000 | 0 |
| Beginnings of files, in the format check | 200,000 | 0 |
| File names | 500,000 | 0 |
| Names in the answer of a server | 500,000 | 0 |
| Feeds, and answers of open platforms | 220,000 | 0 |
| Lists of HLS and DASH | 100,000 | 0 |
| Text and web pages | 100,000 | 0 |
| TIFF, and what FFmpeg says about a file | 250,000 | 0 |
| Drawings (SVG) | 20,000 | 0 |
| PDF files | 10,000 | 0 |
| Damaged Word, Excel, PowerPoint and OpenDocument files, in LibreOffice | 500 | 0 |

The last column counts what is left after the repairs above.

A run counts as failed when an input closes the reader, takes longer than 30 seconds, or ends in anything but a result or a named problem. LibreOffice may crash, because that ends its own process and one job. Of the 500 damaged files, 306 became a PDF and 124 were named as damaged. 63 reached the time limit of the test, which is one minute (ten in the app, where the job can be cancelled). 7 ended with LibreOffice's process gone or without a PDF. The app stayed open each time, and the next document worked.

## Libraries

All 177 libraries inside of the app were compared with the [OSV](https://osv.dev) list of known faults on 2026-12-24. One entry fits: Guava 33.3.1, which Media3 brings along, can be made to use too much memory by a stored Java object ([GHSA-xxph-c9ww-hj94](https://github.com/advisories/GHSA-xxph-c9ww-hj94)). Ta7weel never reads stored Java objects from a file or a server, so it cannot be reached.

PdfBox for Android is a copy of PDFBox 2.0.27, which is newer than the last known fault of that line. AndroidSVG 1.4 has the repair of its only known one.

All libraries are at their newest stable version. One licence was wrong on the licences screen: the annotations of the Checker Framework are under the MIT licence.

## What is still open

- FFmpeg and LibreOffice have processes of their own, and that keeps a crash away from the app. It is no wall: Android gives these processes the same rights as the app, so a fault that lets a file run its own code would reach the private files. Android has a stricter kind of process without rights. Neither library can work in it as it is, because both open their files by name. Keeping both up to date is what counts.
- The privacy page of the blueprint promises that a crash report is saved on the phone and can be shared. Nothing does that yet. It is a feature, so it is not part of this stage. See decision 0020.
- Phone makers write their own decoders for pictures and video. A crafted file can attack those from any app, and Ta7weel hands them the file as every gallery does. Android runs them in a process of their own.
