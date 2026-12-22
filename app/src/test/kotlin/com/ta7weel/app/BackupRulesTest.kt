package com.ta7weel.app

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.BatchEntity
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.PresetDatabase
import com.ta7weel.core.database.PresetEntity
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.settings.AppearanceSettings
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.core.settings.ThemeMode
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * Compares the backup rules with the files the app really writes, so neither can move without the other.
 *
 * It runs without the real application, which opens the settings too. Two stores of one file are not allowed.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class BackupRulesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Maps each part of the rules, such as `cloud-backup`, to the files it includes. */
    private fun included(rules: Int): Map<String, Set<File>> = buildMap<String, MutableSet<File>> {
        val parser = context.resources.getXml(rules)
        var part = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name != "include") {
                assertTrue("Only includes are expected", parser.name != "exclude")
                part = parser.name
                continue
            }
            val folder = when (val domain = parser.getAttributeValue(null, "domain")) {
                "sharedpref" -> File(context.dataDir, "shared_prefs")
                "file" -> context.filesDir
                "database" -> checkNotNull(context.getDatabasePath("x").parentFile)
                else -> error("Unexpected domain $domain")
            }
            getOrPut(part) { mutableSetOf() } += File(folder, parser.getAttributeValue(null, "path"))
        }
    }

    @Test
    fun onlySettingsAndPresetsAreBackedUp() = runBlocking {
        AppearanceSettings(context).setTheme(ThemeMode.Dark)
        SettingsStore(context).update { it.copy(wifiOnly = true) }
        PresetDatabase.open(context).apply {
            presets().save(PresetEntity("p", "Small", FileFormat.Mp4, "{}"))
            close()
        }
        HistoryDatabase.open(context).apply {
            jobs().insert(BatchEntity("b", "Private", createdAt = 0))
            close()
        }
        StagingArea(context).folder("job").newFile(FileFormat.Mp4)

        val new = included(R.xml.data_extraction_rules)
        assertEquals(setOf("cloud-backup", "device-transfer"), new.keys)
        val old = included(R.xml.backup_rules)
        assertEquals(setOf("full-backup-content"), old.keys)

        val written = context.dataDir.walkTopDown().filter { it.isFile && it.length() > 0 }.toSet()
        (new.values + old.values).forEach { files ->
            assertEquals(listOf("appearance.xml", "presets.db", "settings.json"), files.map { it.name }.sorted())
            assertTrue("The rules name a file the app does not write: ${files - written}", written.containsAll(files))
        }
        assertTrue("The history was not written", written.any { it.name == HistoryDatabase.FILE_NAME })
    }

    @Test
    fun theManifestUsesBothLists() {
        val flags = context.applicationInfo.flags
        assertTrue(flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("android:dataExtractionRules=\"@xml/data_extraction_rules\"" in manifest)
        assertTrue("android:fullBackupContent=\"@xml/backup_rules\"" in manifest)
    }
}
