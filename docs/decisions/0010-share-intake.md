# 0010: Choices made while building the share intake

**Shared files are always copied first.** The permission for a shared file ends when the share sheet closes, so a job that starts later could not read it. `JobSystem.submit` opens every file while the sheet is still there. `InputCopies` then copies them one after the other into the staging folder of their job, and the job waits for its copy. While a job runs, a large file therefore takes its space twice. If the copy is lost, for example because the app was killed in the middle of it, the job pauses with "file unreadable" and the file has to be shared again.

**One kind and one target at a time.** The sheet offers the formats that every shared file can become. Photos together with documents have none in common, so the sheet says so and starts nothing. Files that cannot be opened or used are left out, and the sheet says how many.

**Content decides, not the name.** The other app's type and name are only a hint for the share menu. The first bytes decide what the sheet offers.

**The share menu uses `image/*`, `video/*` and `audio/*`.** Apps share with those wildcards themselves, so a list of exact types would hide Ta7weel from ordinary photos. The price is that it also shows for a few rare types, such as Photoshop files, and the sheet then says that it cannot use them. Documents are listed one by one. Ta7weel does not show for apps, archives, contacts, calendar files, fonts or unknown files, and it never offers to open web links.

**When files and a text arrive together,** the files count. The text is usually a caption.

**The platform list** is `platforms.json` in `:source:api`. Besides the seven restricted platforms, it sends Threads, Telegram and WhatsApp links to the hand-off, because their links open an app or a sign-in and not a file. Discord and Wikimedia file addresses count as direct links. Other pages of those sites do not. Unknown sites count as direct links too, and Stage 9 finds out what is behind them.

**Some links are refused without a look:** user names or passwords in the address, addresses written as odd numbers or as IPv6, and everything in a private network. Stage 9 must check the address again after the name is resolved, because a public name can lead to a private address.

**No permission for the internet.** The app still has none, so in this stage no link can be opened, whatever the code does. `NoNetworkRule` proves the same for the code: it fails a test on any connection, and it stays in place for the rest of that test process.

**A separate button for photos.** "Choose files" opens Android's file picker. "Photos and videos" under it opens the photo picker, which needs no permission. Android has no single picker for both.

**The clipboard is only read after a tap on Paste,** because Android tells the user each time an app reads it.

**The sheet over another app has one window.** Material's modal sheet opens a second window over the activity. The share screen is nothing but a sheet, so `Ta7weelSheetWindow` draws it in the activity itself. That saves the time to open the second window. Inside the app, sheets stay modal.

**What Convert does until Stage 5.** In debug builds `SampleConversion` reads the whole file and saves its size and checksum as a text. The sheet says that nothing is converted yet. In release builds there is nothing to run the job, and it fails as unsupported.

**For Stage 5.** A job finds its file in `JobTask.input`. The chosen quality is in the options of the job, under `conversion`.

**What was tested where**

| | Unit tests | Emulators, API 29, 34 and 37 | Real phone |
| --- | --- | --- | --- |
| One photo, 50 photos, a PDF, a link in a sentence, a broken address | Yes | Yes, shared by a second app through Android | |
| Every byte arrives although the permission has ended | Copying only | Yes, with 50 photos and with one of 40 MB | |
| A restricted link contacts nothing | Yes, with the whole app | | |
| Sheet in under 500 ms | | Yes, the median of five with a warm app. `ShareOnDeviceTest` writes the times to the log. With 50 photos the sheet first says that it is opening them, and the choices follow after 0.5 to 0.8 s. CI runs without animations | |
| Where Ta7weel shows in the share menu | Yes | Yes | |
| Shares from WhatsApp, Telegram, Gallery and Files | | No, the emulators do not have these apps | Waiting for the Xiaomi check |

Nothing here has run on a Samsung phone. Samsung's Gallery and My Files, and the share menus of both makers, may behave differently from Android's own.
