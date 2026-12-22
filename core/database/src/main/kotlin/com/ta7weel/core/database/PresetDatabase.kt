package com.ta7weel.core.database

import android.content.Context
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Upsert
import androidx.room3.migration.Migration
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.ta7weel.core.model.FileFormat
import kotlinx.coroutines.flow.Flow

/** A saved choice of format and options, such as "WhatsApp-size video". */
@Entity(tableName = "preset")
data class PresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "target_format") val targetFormat: FileFormat,
    /** JSON with its own version number, written and read by the engine. */
    val options: String,
    @ColumnInfo(name = "built_in") val builtIn: Boolean = false,
    @ColumnInfo(name = "last_used_at") val lastUsedAt: Long? = null
)

@Dao
interface PresetDao {
    @Upsert
    suspend fun save(preset: PresetEntity)

    /** The most recently used first, then those never used. */
    @Query("SELECT * FROM preset ORDER BY last_used_at IS NULL, last_used_at DESC, name")
    fun observeAll(): Flow<List<PresetEntity>>

    @Query("UPDATE preset SET last_used_at = :now WHERE id = :id")
    suspend fun markUsed(id: String, now: Long)

    /** Built-in presets stay. */
    @Query("DELETE FROM preset WHERE id = :id AND built_in = 0")
    suspend fun delete(id: String)
}

/**
 * The presets, in a file of their own.
 *
 * Android backs up whole files. Presets are backed up and the history must not be, so they cannot share one.
 */
@Database(entities = [PresetEntity::class], version = 1)
abstract class PresetDatabase : RoomDatabase() {
    abstract fun presets(): PresetDao

    companion object {
        const val FILE_NAME = "presets.db"

        /** One for every version after the first. */
        internal val migrations = emptyList<Migration>()

        fun open(context: Context): PresetDatabase = Room
            .databaseBuilder<PresetDatabase>(context, FILE_NAME)
            .setDriver(AndroidSQLiteDriver())
            // Keeps everything in the one file that is backed up, with no second file beside it.
            .setJournalMode(JournalMode.TRUNCATE)
            .addMigrations(*migrations.toTypedArray())
            .build()
    }
}
