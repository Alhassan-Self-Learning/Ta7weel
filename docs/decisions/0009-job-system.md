# 0009: Choices made while building the job system

**Conversions run in a service of our own on Android 16 and later.** The blueprint puts them in WorkManager. Since Android 16, a foreground worker counts against the app's [background quota](https://developer.android.com/about/versions/16/behavior-changes-all), about 20 minutes in an hour, even while its notification is visible. A half-hour video would stop in the middle. Google's own advice for this case is to [start the foreground service directly](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running). `ConversionService` does that, and has the six hours a day the blueprint counts on. Everything else is as planned:

| Work | Host |
| --- | --- |
| Downloads, Android 14 and later | One user-initiated transfer job |
| Downloads, Android 10 to 13 | WorkManager, as a foreground service |
| Conversions, Android 16 and later | `ConversionService` |
| Conversions, Android 10 to 15 | WorkManager, as a foreground service |
| Anything that has to start while the app is in the background | WorkManager, in pieces of up to ten minutes where Android refuses a foreground service |

`AndroidHosts` is the only file that knows this table. If Google lifts the quota for foreground workers, delete the service and its line there.

**Two permissions the blueprint does not list,** approved on 2026-12-22. Android grants both at install without asking, and the user is never shown a question for them.

- `WAKE_LOCK` keeps the processor going while the screen is off. WorkManager needs it, and so does `ConversionService`. Without it a conversion stops when the screen does.
- `RECEIVE_BOOT_COMPLETED` brings the queue back after the phone restarts. WorkManager and persisted transfer jobs both need it. Without it, waiting jobs only continue when the app is opened.

WorkManager's library adds both by itself. To drop one, remove it in the manifest of `:core:jobs` with `tools:node="remove"` and from `app/approved-permissions.txt`.

**The database is at version 2.** `job` has the size and formats to be shown, `retry_at`, `any_network` and `interruptions`. `output` has the folder it was saved in, and why that is not the chosen one. `FolderProblem` moved to `:core:model`, because it is stored now.

**Waiting and paused are different.** A waiting job goes on by itself: the network, a cooler phone, or the time of the next try. A paused one needs the user, for example because its original file is gone or Android's daily limit is reached. Reaching that limit is the exception that also ends when the app is opened.

**A job that was cut off** goes back into the queue. After the third time in a row it is paused as `StoppedByPhone`, because a file that brings the app down would otherwise do so for ever. A download that got further starts this count again ([0025](0025-steady-downloads.md)). Being stopped by Android in an orderly way does not count.

**Every transfer run has a name of its own** (added in Stage 4). When a download is added, the app can ask for the transfer job two or three times within a second, and each request replaces the one before. While the app is still starting, Android can start the new run before it stops the old one, and both arrive at the same service. The service used to stop its latest run whichever one Android meant. The download then went on without background time and froze, or stayed in the queue. The emulator for Android 17 showed it now and then, and `TransferServiceTest` shows it every time.

**After a lost connection the app asks for a new transfer run** (added in Stage 14). Android stops the transfer when Wi-Fi goes off. The same job then has to wait at least 30 seconds, twice as long after each further loss, even when mobile data is there. On the emulator for Android 14 the wait was once over for 90 seconds and the job had still not started. A new job has no such wait, so the service asks for one. Android only takes it while the app is visible. Otherwise the old job comes back as before, now after 10 seconds, the shortest wait Android allows. How long that takes on a phone with the screen off is not measured.

**Limits.** One video or document at a time, or two light conversions (pictures and sound). One at a time on phones Android calls low-memory. Downloads follow the setting. The queue is strict: a large job at the front is not overtaken for ever by small ones behind it.

**Trying again.** Only when the work says that it can help. Five times, after about 10 s, 20 s, 40 s, 80 s and 160 s, each a little random. After that the user decides. Downloads have more patience since [0025](0025-steady-downloads.md).

**Heat.** Conversions wait from Android's level "severe" until the phone is back at "light". Downloads go on.

**How an engine plugs in.** It implements `JobWork` in `:core:jobs`, writes to the staging folder it is given and reports progress. It never changes the state of a job. `CountingWork`, in debug builds only, is the smallest example. The map in the blueprint lets engines use `:engine:api` but not `:core:jobs`, so Stage 5 connects the two in `:app`.

**Test tasks.** Debug builds have a screen under Settings that starts jobs that only count. It can also be started with `adb`, which the failure drills do. The manifest protects it with a permission that no other app can get.

**The help screen** names the settings of Xiaomi and Samsung phones. Neither maker documents how to open them, so each button falls back to Android's own page for the app. The Xiaomi steps come from guides by others. The Samsung steps follow Samsung's support pages. The Arabic names of the settings are translations and may differ from what the phone shows.

**What was tested where**

| | Unit tests | Emulators, API 29, 34 and 37 | Real phone |
| --- | --- | --- | --- |
| State changes, limits, order, retries | Yes | | |
| The six failure drills | Yes | Yes, `.github/scripts/job_drills.py`. The six-hour limit is shortened, on API 37 only | |
| Cancel within two seconds, jobs without the notification permission | Yes | Yes | |
| 30 minutes with the screen off | | No, an emulator does not sleep | Waiting for the Xiaomi check |
| The buttons of the help screen | Only that they have a fallback | | Xiaomi: waiting. Samsung: nobody has one |

Nothing here has run on a Samsung phone. Samsung puts apps that are not used for some days to sleep, and what that does to a waiting queue is unknown.
