# 0008: Choices made while building storage

**Presets have a database file of their own.** The blueprint puts every table in one database, and also says that presets are backed up and the history is not. Android's backup copies whole files, so both cannot be true. `history.db` holds the jobs, results and encoder list and is never backed up. `presets.db` holds the presets and is.

**What is backed up:** `appearance.xml`, `datastore/settings.json` and `presets.db`, and nothing else. The same goes for moving to a new phone, because the addresses in the history only work on the old one. `BackupRulesTest` compares the rules with the files the app writes. The address of a picked folder is restored too, but Android does not restore its permission. Saving then falls back and says why.

**A result outlives its job.** Deleting a job keeps its rows in `output`, so clearing the history leaves the library complete. `output` therefore has its own date.

**Extra columns.** `job.input_name` is there to be shown and searched. The `search_…` columns hold names as `SearchText` normalises them.

**Staging has no fixed size limit.** One long video can need many gigabytes. The limit is the free space less the 200 MB the blueprint reserves. It is checked before the work and again during every copy, because the size another app reports can be wrong.

**Names are limited to 225 bytes as well as 120 characters.** Android allows 255 bytes and puts up to 20 in front while a file is pending. An Arabic letter takes 2 bytes, an emoji 4 or more.

**Unfinished files**

| Where | While it is written | If the app is killed |
| --- | --- | --- |
| Shared folders, Android 11 and later | Android hides it from apps and gives it a hidden name | `Publisher.removeUnfinished` deletes it at the next start |
| Shared folders, Android 10 | Android hides it from apps, but the name on the storage is the real one. An old file manager that reads the storage directly could show it | Same |
| A picked folder | Ta7weel gives it a hidden name and renames it when complete | Same |
| A picked folder in storage that cannot rename, such as some online storage | It has its final name from the start | A partial file can stay |

**Settings defaults:** shared folders, any network, 2 downloads at once, location removed, links kept for 30 days. They are stored as JSON, read with the parser that is part of Android. The typed DataStore library is the one in the version catalogue, and this way it needs no further dependency or build plugin.

**Room.** It uses the SQLite that is part of Android, through Room's own `AndroidSQLiteDriver`. The schemas are exported to `core/database/schemas`. CI fails when a table changed and its schema was not committed. To change a table: raise the version, add the migration to `migrations`, build, and commit the new schema file. `MigrationTest` then covers it by itself.

**Left for Stage 3:** calling `StagingArea.deleteOlderThan` and `Publisher.removeUnfinished`, and the texts for each `ErrorCode` and `FolderProblem`. Nothing shows them before there are jobs.
