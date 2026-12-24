# 0019: Choices made while building Office to PDF with LibreOffice

The yes to LibreOffice and its conditions are in [0017](0017-office-documents.md).

**Our own build.** The LibreOffice project publishes no Android library, only a viewer app, and the known wrappers contain binaries of single persons. So `libreoffice/` builds release 26.8.3.1 from the official source, on GitHub, with every setting in this repository. The finished files are in a release of this repository, and Gradle checks them with a fixed checksum like every other library.

**What is switched off:** the code for the internet (curl), macros and scripts, Java, extensions, databases, the import of PDF, and the readers of rare formats. A document cannot open links to other files or addresses. A test on the emulators gives LibreOffice a document that tries both.

**Speed on the emulators of GitHub:** the samples take 0.3 to 0.8 seconds each, 2.5 for the first one after an installation, and up to 340 MB of memory.

**The trial on a phone, passed on 2026-12-24.** The owner of the project converted 20 public documents, 5 of them with Arabic, on a Xiaomi 2201122G with Android 15, and judged each PDF. LibreOffice had to get 18 of 20 right, each in less than 30 seconds.

- 18 of 20 look right. All 20 became a PDF.
- 0.7 to 17.0 seconds each, half of them in less than 2.5 seconds.
- 240 to 657 MB of memory. The two longest presentations need the most.
- Wrong: a presentation whose diagrams are stored without their finished picture, so that LibreOffice lays them out itself, and an Excel file with 3D pie charts whose labels were placed by hand.
- No Samsung phone was tested.

**A process of its own, `:office`,** and not the `:engine` that FFmpeg has. LibreOffice cannot be stopped in the middle of a document, so cancelling ends its process, and a video that FFmpeg converts at that moment must not end with it. The process takes one document and ends. Nothing a document did to it reaches the next one. One document runs at a time, for ten minutes at most.

**The user's settings stay out.** Every document gets a fresh LibreOffice. Where a document leaves it open, dates have the day first and the paper is A4.

**Arabic letters.** Many Arabic documents ask for Traditional Arabic or fonts like it, which no phone has. The free font Scheherazade 2.100 stands in for them, because it is as wide, and the pages break where they should. It adds 0.4 MB. Arabic in all other fonts, such as Arial, takes Noto Naskh Arabic, which Android has.

**Comments stay out of the PDF.** By default LibreOffice puts a mark for each comment on the page, and in tables the marks cover the cells beside them. `LibreOffice.kt` switches that off. Patch 0003 leaves out the comments that their author left open in Excel, which came as boxes over the cells. A field with the name of the file shows a neutral name such as `document.xlsx`, because LibreOffice gets a copy.

**Excel sheets stay on their pages.** On the phone, one document of the trial had nearly empty pages, because its sheets needed a little more than the paper. Patch 0003 makes such a sheet smaller, to 86% of its size at the least, when that saves a page whose content fills about a sixth of it or less. A wide sheet keeps its size and takes more pages, because smaller letters would be hard to read. Page breaks of the author stay.

**Labels of charts.** Some files give the place of a label from the edge of the chart, and LibreOffice reads it as a shift from the usual place. The label left the chart, and the whole chart became smaller to fit both. With patch 0004 such a label takes the usual place, not exactly the one of Excel.

**A trap on emulators:** `strncmp` in the emulator image of Android 14 for Intel processors can read past its limit into the next memory page, and LibreOffice ends when that page is closed. It showed with one presentation of 45 slides, on some runs only. The same test with Android's code for ARM processors found nothing, so phones are not affected.

**DOC, XLS and PPT** can be converted now, to PDF only. Text and tables still come from our own readers, and those read the new formats only.

**One kind of processor for each APK.** LibreOffice takes about 80 MB for each, so it is packed for `arm64-v8a`, which all test phones and nearly all phones with Android 10 or later have. On another phone the app works and offers no PDF for Office files. The library is packed inside of the APK. Android unpacks it at the installation, so the installed app takes about 190 MB more.

**Not done yet:** Google Play can hand out LibreOffice only to those who want it, as a module on demand. That needs Google's library for it, which is not in the plan so far, and an account. It belongs to the store stage. Until then every APK has LibreOffice inside.
