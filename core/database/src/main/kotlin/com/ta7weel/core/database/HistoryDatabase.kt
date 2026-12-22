package com.ta7weel.core.database

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.driver.AndroidSQLiteDriver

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
    version = 1
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun jobs(): JobDao

    abstract fun outputs(): OutputDao

    abstract fun encoderCapabilities(): EncoderCapabilityDao

    companion object {
        const val FILE_NAME = "history.db"

        /** One for every version after the first. A missing one stops the app instead of deleting the history. */
        internal val migrations = emptyList<Migration>()

        fun open(context: Context): HistoryDatabase = Room
            .databaseBuilder<HistoryDatabase>(context, FILE_NAME)
            .setDriver(AndroidSQLiteDriver())
            .addMigrations(*migrations.toTypedArray())
            .build()
    }
}
