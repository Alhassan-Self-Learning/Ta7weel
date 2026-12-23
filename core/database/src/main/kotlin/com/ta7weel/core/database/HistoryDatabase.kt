package com.ta7weel.core.database

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL

/**
 * Jobs, their results and what the phone can encode. The single source of truth for what is running.
 *
 * Never backed up, because it holds the user's history and links. Presets are in [PresetDatabase].
 */
@Database(
    entities = [
        BatchEntity::class,
        JobEntity::class,
        JobProgressEntity::class,
        TransferEntity::class,
        OutputEntity::class,
        EncoderCapabilityEntity::class
    ],
    version = 5
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun jobs(): JobDao

    abstract fun outputs(): OutputDao

    abstract fun encoderCapabilities(): EncoderCapabilityDao

    companion object {
        const val FILE_NAME = "history.db"

        /** One for every version after the first. A missing one stops the app instead of deleting the history. */
        internal val migrations = listOf(jobSystemColumns, downloadColumns, libraryColumns, noteColumn)

        fun open(context: Context): HistoryDatabase = Room
            .databaseBuilder<HistoryDatabase>(context, FILE_NAME)
            .setDriver(AndroidSQLiteDriver())
            .addMigrations(*migrations.toTypedArray())
            .build()
    }
}

/** What the job system of Stage 3 has to remember. */
private val jobSystemColumns = object : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        listOf(
            "job ADD COLUMN input_size INTEGER",
            "job ADD COLUMN source_format TEXT",
            "job ADD COLUMN target_format TEXT",
            "job ADD COLUMN retry_at INTEGER",
            "job ADD COLUMN any_network INTEGER NOT NULL DEFAULT 0",
            "job ADD COLUMN interruptions INTEGER NOT NULL DEFAULT 0",
            "output ADD COLUMN folder TEXT",
            "output ADD COLUMN folder_problem TEXT"
        ).forEach { connection.execSQL("ALTER TABLE $it") }
    }
}

/** What the downloads of Stage 9 have to remember. */
private val downloadColumns = object : Migration(2, 3) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE job ADD COLUMN is_private INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE job ADD COLUMN restarted INTEGER NOT NULL DEFAULT 0")
    }
}

/** What the library and the linked jobs of Stage 11 have to remember. */
private val libraryColumns = object : Migration(3, 4) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE job ADD COLUMN follows TEXT")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_job_follows ON job (follows)")
        connection.execSQL("ALTER TABLE output ADD COLUMN source_format TEXT")
        connection.execSQL(
            "UPDATE output SET source_format = (SELECT source_format FROM job WHERE job.id = output.job_id " +
                "AND job.kind = 'Conversion')"
        )
    }
}

/** What an engine has to say about its result. */
private val noteColumn = object : Migration(4, 5) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE output ADD COLUMN note TEXT")
    }
}
