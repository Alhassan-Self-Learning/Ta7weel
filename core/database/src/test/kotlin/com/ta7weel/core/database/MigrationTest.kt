package com.ta7weel.core.database

import android.content.Context
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.FileFormat
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Builds each old version of a database from its exported schema and upgrades it to the newest.
 *
 * A new version is covered as soon as its schema is exported. Add a check of its data here when it moves any.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun everyVersionOfTheHistoryUpgrades() =
        upgradeEveryVersion(HistoryDatabase::class, HistoryDatabase.FILE_NAME, HistoryDatabase.migrations)

    @Test
    fun everyVersionOfThePresetsUpgrades() =
        upgradeEveryVersion(PresetDatabase::class, PresetDatabase.FILE_NAME, PresetDatabase.migrations)

    @Test
    fun historyFromTheFirstVersionIsKept() = runBlocking {
        val helper = helper(HistoryDatabase::class, HistoryDatabase.FILE_NAME)
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO batch VALUES ('b', 'رحلة', 1, 'رحله')")
            execSQL(
                "INSERT INTO job (id, batch_id, kind, state, priority, input_name, options, attempt, created_at, " +
                    "search_name) VALUES ('j', 'b', 'Conversion', 'Done', 0, 'a.heic', '{}', 1, 2, 'a.heic')"
            )
            execSQL(
                "INSERT INTO output (id, job_id, uri, name, mime_type, size, missing, created_at, search_name) " +
                    "VALUES ('o', 'j', 'content://media/1', 'a.jpg', 'image/jpeg', 9, 0, 3, 'a.jpg')"
            )
            close()
        }

        val database = HistoryDatabase.open(context)
        val job = checkNotNull(database.jobs().find("j"))
        assertEquals("a.heic", job.inputName)
        assertEquals(false to 0, job.anyNetwork to job.interruptions)
        assertEquals(false to false, job.isPrivate to job.restarted)
        val output = database.outputs().observeAll().first().single()
        assertEquals("a.jpg" to null, output.name to output.note)
        database.close()
    }

    /** The history can be cleared later, and the library still has to say what a file was made from. */
    @Test
    fun filesFromBeforeTheLibraryLearnWhatTheyWereMadeFrom() = runBlocking {
        val helper = helper(HistoryDatabase::class, HistoryDatabase.FILE_NAME)
        helper.createDatabase(3).apply {
            listOf("made" to "Conversion", "loaded" to "Download").forEach { (id, kind) ->
                execSQL(
                    "INSERT INTO job (id, kind, state, priority, input_name, options, attempt, created_at, " +
                        "search_name, source_format) VALUES ('$id', '$kind', 'Done', 0, 'a', '{}', 0, 2, 'a', 'Heic')"
                )
                execSQL(
                    "INSERT INTO output (id, job_id, uri, name, mime_type, size, missing, created_at, search_name) " +
                        "VALUES ('$id', '$id', 'content://media/1', 'a.jpg', 'image/jpeg', 9, 0, 3, 'a.jpg')"
                )
            }
            execSQL(
                "INSERT INTO output (id, uri, name, mime_type, size, missing, created_at, search_name) " +
                    "VALUES ('alone', 'content://media/2', 'b.jpg', 'image/jpeg', 9, 0, 1, 'b.jpg')"
            )
            close()
        }

        val database = HistoryDatabase.open(context)
        val sources = database.outputs().observeAll().first().associate { it.id to it.sourceFormat }
        assertEquals(mapOf("made" to FileFormat.Heic, "loaded" to null, "alone" to null), sources)
        assertEquals(null, database.jobs().find("made")?.follows)
        database.close()
    }

    private fun upgradeEveryVersion(database: KClass<out RoomDatabase>, file: String, migrations: List<Migration>) =
        runBlocking {
            val versions = context.assets.list(checkNotNull(database.qualifiedName)).orEmpty()
                .map { it.removeSuffix(".json").toInt() }
                .sorted()
            assertTrue("No exported schema for ${database.simpleName}", versions.isNotEmpty())
            assertEquals("A schema is missing", (1..versions.last()).toList(), versions)
            versions.forEach { version ->
                context.deleteDatabase(file)
                val helper = helper(database, file)
                helper.createDatabase(version).close()
                helper.runMigrationsAndValidate(versions.last(), migrations).close()
            }
        }

    private fun helper(database: KClass<out RoomDatabase>, file: String) = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        file = context.getDatabasePath(file).also { it.parentFile?.mkdirs() },
        driver = AndroidSQLiteDriver(),
        databaseClass = database
    )
}
