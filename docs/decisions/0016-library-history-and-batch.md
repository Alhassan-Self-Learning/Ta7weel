# 0016: Choices made while building the library, history and batch

Number 0013 belongs to Stage 6, 0014 to Stage 8 and 0015 to Stage 10, which were built at the same time.

**The library is the app's own list, not a scan of the phone.** After a reinstall it starts empty. The old files are still on the phone, but Android hides them from a new installation unless the app may read all media, and the blueprint rules that permission out. When Ta7weel does meet a file that Android counts as somebody else's, Android asks the user, once for a group, from Android 11 on. **Android 10 does not ask.** It refuses, because it only has a question for apps that may read all media. The blueprint expected a question for each file there. Getting it would take the storage permission that the blueprint rules out, so on Android 10 Ta7weel says that it cannot delete the file and offers to remove the entry. This can only happen to files from before a reinstall, and those are not in the list.

**No Coil.** The blueprint lists it for thumbnails. Android makes and stores the small pictures of photos and videos itself, so a class of 70 lines that asks for them and cancels what has left the screen does the same. Coil would add a library to every build for that.

**The newest 60 files show first.** Reading 5,000 entries takes a moment on a slow phone, and nearly all of that time is Android handing over each value. So the newest come first and the others follow behind them. This happens once, when the library opens. The check for missing files reads only the addresses.

**Missing means certainly missing.** The check runs each time the library comes to view. A file in Android's trash counts as missing, and stops being so when it is restored. When the storage or the folder does not answer, such as a memory card that was taken out, nothing is marked and nothing is taken for deleted.

**What Android will not let Ta7weel delete** is named, and only its entry can be removed. That happens for files in Download after a reinstall, because Android has no question for those, and for every such file on Android 10.

**Moving copies first.** The new address is written down before the old file goes, so a crash leaves two copies and never none. Moving goes to a folder the user picks. If the old file cannot be deleted, the message says that it is still there.

**Renaming keeps the ending,** because it says what is in the file. A name that is taken gets a number.

**A linked job is two rows and one entry.** "Download then convert" is a download and a conversion that points to it. The conversion keeps nothing awake while it waits. The file changes hands by being renamed inside the private folder, so a crash in between loses nothing and nothing is loaded twice.

- Only the converted file is saved. If the conversion fails for good, the original is saved instead, and Activity says so.
- Cancel stops both halves and deletes both private folders. Trying again after that starts with the download, because its file is gone.
- Trying again after a failed conversion does not download again while the file is still there.
- It is offered when the name in the link says what the file is and this phone can convert it. Asking the site first would contact it before the user has agreed. The conversion uses high quality and the location setting.

**Clearing the history** removes finished jobs, all of them or those older than 7 or 30 days. Files and the library stay, and the dialog says so. The two halves of a linked job always go together.

**Access to a picked folder** is given back only when no file of the library is in it.

**The database is at version 4,** with the link between two jobs and the format a file was made from.

**What was tested where**

| | Unit tests | Emulators, API 29, 34 and 37 | Real phone |
| --- | --- | --- | --- |
| 5,000 files: open, search, sort | Yes, search in about 10 ms and sorting in about 70 ms on the build machine | `LibraryOnDeviceTest`. Opened in 128 ms on Android 10 and 182 ms on Android 14, about as fast as with 60 files | Waiting for the Xiaomi check |
| Under 1% slow frames | | The app's own work took too long in 1 of 1,316 frames on Android 10 and 1 of 1,070 on Android 14. Whole frames say nothing there, because an emulator has no graphics chip. The Android 17 image draws nothing | Waiting for the Xiaomi check |
| Files deleted in another app | Yes | `LibraryOnDeviceTest`, `SavedFilesOnDeviceTest` | Waiting for the Xiaomi check |
| Android's own question before deleting | | `SavedFilesOnDeviceTest`. On Android 10 it proves the refusal | |
| Moving to a picked folder | Yes | `RealFolderTest`, not on Android 17, whose image has no folder picker | Waiting for the Xiaomi check |
| Arabic spellings | Yes | | |
| Cancelling either half of a linked job | Yes, `LinkedJobsTest` | The download, `DownloadOnDeviceTest` | |
| Clearing the history keeps the files | Yes, also through the screen | | |

The cold start target of 800 ms and the exact share of slow frames are measured with Macrobenchmark in Stage 13, as the blueprint plans.

Nothing here has run on a Samsung phone. Its Gallery has a trash of its own, and files in it should show as missing.
